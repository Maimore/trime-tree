/*
 * SPDX-FileCopyrightText: 2015 - 2026 Rime community
 *
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.osfans.trime.data.sync

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.ProtocolException
import java.net.URL
import java.net.URLDecoder
import java.util.Base64

/**
 * WebDAV 后端：PUT 上传、PROPFIND 枚举后 GET 拉取。
 * PROPFIND 不是 HttpURLConnection 的标准方法，先试着直接设置，
 * 不行再反射改内部 method 字段（Android 的实现里存在该字段）。
 */
class WebDavSyncBackend(
    baseUrl: String,
    private val userName: String,
    private val password: String,
) : SyncBackend {
    private val root = baseUrl.trimEnd('/')

    override suspend fun test(): String =
        withContext(Dispatchers.IO) {
            val (code, _) = request("PROPFIND", "", null, depth = "0")
            if (code !in 200..299 && code != 207) throw SyncException("WebDAV 返回 $code")
            "服务器可达：$root"
        }

    override suspend fun upload(
        files: List<SyncFile>,
        @Suppress("UNUSED_PARAMETER") allowDeletion: Boolean,
        onProgress: ((done: Int, total: Int) -> Unit)?,
    ): String =
        withContext(Dispatchers.IO) {
            if (files.isEmpty()) throw SyncException("没有可同步的文件")
            onProgress?.invoke(0, files.size)
            files.forEachIndexed { index, file ->
                ensureDirectories(file.path)
                val (code, text) = request("PUT", file.path, file.bytes)
                if (code !in 200..299 && code != 201 && code != 204) {
                    throw SyncException("上传 ${file.path} 失败：$code ${text.take(120)}")
                }
                onProgress?.invoke(index + 1, files.size)
            }
            "$root（${files.size} 个文件）"
        }

    override suspend fun download(): List<SyncFile> =
        withContext(Dispatchers.IO) {
            val paths = listRemoteFiles()
            if (paths.isEmpty()) throw SyncException("远端没有受管的配置文件")
            paths.map { path ->
                val (code, bytes) = requestBytes("GET", path)
                if (code !in 200..299) throw SyncException("下载 $path 失败：$code")
                SyncFile(path, bytes)
            }
        }

    private fun listRemoteFiles(): List<String> {
        var (code, text) = request("PROPFIND", "", null, depth = "infinity")
        if (code !in 200..299 && code != 207) {
            val fallback = request("PROPFIND", "", null, depth = "1")
            code = fallback.first
            text = fallback.second
        }
        if (code !in 200..299 && code != 207) throw SyncException("列目录失败：$code")
        val basePath = URL("$root/").path.trimEnd('/')
        return hrefRegex
            .findAll(text)
            .mapNotNull { match ->
                val decoded = runCatching { URLDecoder.decode(match.groupValues[1], "UTF-8") }.getOrNull()
                    ?: return@mapNotNull null
                if (!decoded.startsWith(basePath)) return@mapNotNull null
                val rel = decoded.removePrefix(basePath).trimStart('/')
                if (rel.isEmpty() || decoded.endsWith("/")) return@mapNotNull null
                rel.takeIf { RimeSyncFiles.isManaged(it) }
            }.distinct()
            .toList()
    }

    private fun ensureDirectories(path: String) {
        val parts = path.split('/').dropLast(1)
        var current = ""
        parts.forEach { part ->
            current = "$current/$part"
            // 已存在时服务器通常返回 405，忽略即可
            request("MKCOL", current)
        }
    }

    private fun request(
        method: String,
        path: String,
        body: ByteArray? = null,
        depth: String? = null,
    ): Pair<Int, String> {
        val (code, bytes) = requestBytes(method, path, body, depth)
        return code to bytes.toString(Charsets.UTF_8)
    }

    private fun requestBytes(
        method: String,
        path: String,
        body: ByteArray? = null,
        depth: String? = null,
    ): Pair<Int, ByteArray> {
        val url = URL("$root/${path.trimStart('/')}")
        val conn = url.openConnection() as HttpURLConnection
        return try {
            applyMethod(conn, method)
            conn.connectTimeout = 15_000
            conn.readTimeout = 30_000
            if (userName.isNotBlank() || password.isNotBlank()) {
                val raw = "$userName:$password".toByteArray()
                conn.setRequestProperty("Authorization", "Basic ${Base64.getEncoder().encodeToString(raw)}")
            }
            if (depth != null) conn.setRequestProperty("Depth", depth)
            if (body != null) {
                conn.doOutput = true
                conn.setRequestProperty("Content-Type", "application/octet-stream")
                conn.outputStream.use { it.write(body) }
            }
            val code = conn.responseCode
            val stream = if (code in 200..299 || code == 207) conn.inputStream else conn.errorStream
            val bytes = stream?.use { it.readBytes() } ?: ByteArray(0)
            code to bytes
        } catch (e: SyncException) {
            throw e
        } catch (e: Exception) {
            throw SyncException("网络请求失败：${e.message}", e)
        } finally {
            conn.disconnect()
        }
    }

    private fun applyMethod(
        conn: HttpURLConnection,
        method: String,
    ) {
        try {
            conn.requestMethod = method
        } catch (_: ProtocolException) {
            var field: java.lang.reflect.Field? = null
            var clazz: Class<*>? = conn.javaClass
            while (clazz != null && field == null) {
                field = clazz.declaredFields.firstOrNull { it.name == "method" }
                clazz = clazz.superclass
            }
            val target = field ?: throw SyncException("当前系统不支持 WebDAV 的 $method 请求")
            target.isAccessible = true
            target.set(conn, method)
        }
    }

    private companion object {
        val hrefRegex = Regex("<(?:\\w+:)?href>(.*?)</(?:\\w+:)?href>", RegexOption.DOT_MATCHES_ALL)
    }
}
