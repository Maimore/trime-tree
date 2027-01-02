/*
 * SPDX-FileCopyrightText: 2015 - 2026 Rime community
 *
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.osfans.trime.data.sync

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.JsonNull
import java.net.HttpURLConnection
import java.net.URL
import java.util.Base64

/**
 * GitHub 私有仓库后端：走 Git Data API，一次请求建完所有 blob，
 * 再用一个 commit 提交，避免逐文件 PUT 打满限流。
 */
class GitHubSyncBackend(
    private val owner: String,
    private val repo: String,
    private val branch: String,
    private val token: String,
) : SyncBackend {
    private val json = Json { ignoreUnknownKeys = true }
    private val base = "https://api.github.com/repos/$owner/$repo"

    override suspend fun test(): String =
        withContext(Dispatchers.IO) {
            val sha = headSha()
            if (sha == null) {
                "仓库可达，分支 $branch 还没有提交（首次上传会创建）"
            } else {
                "仓库可达，分支 $branch @ ${sha.take(7)}"
            }
        }

    override suspend fun upload(
        files: List<SyncFile>,
        allowDeletion: Boolean,
        onProgress: ((done: Int, total: Int) -> Unit)?,
    ): String =
        withContext(Dispatchers.IO) {
            if (files.isEmpty()) throw SyncException("没有可同步的文件")
            val head = headSha()
            val baseTree = head?.let { commitTree(it) }
            val remoteManaged = baseTree?.let { managedBlobs(it) }.orEmpty()
            val localPaths = files.mapTo(HashSet()) { it.path }
            val deleted = remoteManaged.keys.filter { it !in localPaths }
            // 删除一律先确认，不做静默清理
            if (!allowDeletion && deleted.isNotEmpty()) throw SyncDeletionRequired(deleted)
            onProgress?.invoke(0, files.size)

            val entries =
                buildJsonArray {
                    files.forEachIndexed { index, file ->
                        val blobSha = createBlob(file.bytes)
                        onProgress?.invoke(index + 1, files.size)
                        add(
                            buildJsonObject {
                                put("path", file.path)
                                put("mode", "100644")
                                put("type", "blob")
                                put("sha", blobSha)
                            },
                        )
                    }
                    // 本地已删除的受管文件，远端一并删掉；不动仓库里的其他内容。
                    remoteManaged.keys.filter { it !in localPaths }.forEach { path ->
                        add(
                            buildJsonObject {
                                put("path", path)
                                put("mode", "100644")
                                put("type", "blob")
                                put("sha", JsonNull)
                            },
                        )
                    }
                }

            val treeSha =
                post("/git/trees", buildJsonObject {
                    if (baseTree != null) put("base_tree", baseTree)
                    put("tree", entries)
                })["sha"]!!.jsonPrimitive.content

            val parents = buildJsonArray { if (head != null) add(head) }
            val commitSha =
                post("/git/commits", buildJsonObject {
                    put("message", "sync: ${files.size} files from Trime")
                    put("tree", treeSha)
                    put("parents", parents)
                })["sha"]!!.jsonPrimitive.content

            if (head == null) {
                post("/git/refs", buildJsonObject {
                    put("ref", "refs/heads/$branch")
                    put("sha", commitSha)
                })
            } else {
                request(
                    "PATCH",
                    "/git/refs/heads/$branch",
                    buildJsonObject {
                        put("sha", commitSha)
                        put("force", false)
                    },
                )
            }
            commitSha
        }

    override suspend fun download(): List<SyncFile> =
        withContext(Dispatchers.IO) {
            val head = headSha() ?: throw SyncException("远端分支为空，没有可恢复的内容")
            val blobs = managedBlobs(commitTree(head))
            if (blobs.isEmpty()) throw SyncException("远端没有受管的配置文件")
            blobs.map { (path, sha) ->
                val obj = request("GET", "/git/blobs/$sha", null)
                if (obj?.get("truncated")?.jsonPrimitive?.content == "true") {
                    throw SyncException("$path 太大，无法通过 API 读取")
                }
                val content = obj!!["content"]!!.jsonPrimitive.content.replace("\n", "")
                SyncFile(path, Base64.getDecoder().decode(content))
            }
        }

    private fun headSha(): String? {
        val ref = request("GET", "/git/ref/heads/$branch", null, allowNotFound = true) ?: return null
        return ref["object"]?.jsonObject?.get("sha")?.jsonPrimitive?.content
    }

    private fun commitTree(commitSha: String): String {
        val commit = request("GET", "/git/commits/$commitSha", null)
        return commit!!["tree"]!!.jsonObject["sha"]!!.jsonPrimitive.content
    }

    /** 远端当前树里受管文件的 path -> blob sha。 */
    private fun managedBlobs(treeSha: String): Map<String, String> {
        val tree = request("GET", "/git/trees/$treeSha?recursive=1", null) ?: return emptyMap()
        val out = LinkedHashMap<String, String>()
        tree["tree"]?.jsonArray?.forEach { node ->
            val obj = node.jsonObject
            if (obj["type"]?.jsonPrimitive?.content != "blob") return@forEach
            val path = obj["path"]?.jsonPrimitive?.content ?: return@forEach
            if (!RimeSyncFiles.isManaged(path)) return@forEach
            out[path] = obj["sha"]!!.jsonPrimitive.content
        }
        return out
    }

    private fun createBlob(bytes: ByteArray): String {
        val encoded = Base64.getEncoder().encodeToString(bytes)
        val body =
            buildJsonObject {
                put("content", encoded)
                put("encoding", "base64")
            }
        return post("/git/blobs", body)["sha"]!!.jsonPrimitive.content
    }

    private fun post(
        path: String,
        body: JsonObject,
    ): JsonObject = request("POST", path, body)!!

    private fun request(
        method: String,
        path: String,
        body: JsonObject?,
        allowNotFound: Boolean = false,
    ): JsonObject? {
        val conn = (URL(base + path)).openConnection() as HttpURLConnection
        return try {
            conn.requestMethod = method
            conn.connectTimeout = 15_000
            conn.readTimeout = 30_000
            conn.setRequestProperty("Accept", "application/vnd.github+json")
            conn.setRequestProperty("X-GitHub-Api-Version", "2022-11-28")
            conn.setRequestProperty("User-Agent", "trime-sync")
            if (token.isNotBlank()) conn.setRequestProperty("Authorization", "Bearer $token")
            if (body != null) {
                conn.doOutput = true
                conn.setRequestProperty("Content-Type", "application/json; charset=utf-8")
                conn.outputStream.use { it.write(body.toString().toByteArray()) }
            }
            val code = conn.responseCode
            if (code == HttpURLConnection.HTTP_NOT_FOUND && allowNotFound) return null
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val text = stream?.bufferedReader()?.use { it.readText() }.orEmpty()
            if (code !in 200..299) {
                val message =
                    runCatching {
                        json.parseToJsonElement(text).jsonObject["message"]!!.jsonPrimitive.content
                    }.getOrNull() ?: text.take(200)
                throw SyncException("GitHub 返回 $code：$message")
            }
            if (text.isBlank()) JsonObject(emptyMap()) else json.parseToJsonElement(text).jsonObject
        } catch (e: SyncException) {
            throw e
        } catch (e: Exception) {
            throw SyncException("网络请求失败：${e.message}", e)
        } finally {
            conn.disconnect()
        }
    }
}
