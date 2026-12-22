/*
 * SPDX-FileCopyrightText: 2015 - 2024 Rime community
 *
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.osfans.trime.util

import android.icu.text.DateFormat
import android.icu.util.ChineseCalendar
import android.icu.util.ULocale
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import kotlin.math.PI
import kotlin.math.floor
import kotlin.math.roundToInt
import kotlin.math.sin

fun formatDateTime(timeMillis: Long? = null): String = SimpleDateFormat.getDateTimeInstance().format(timeMillis?.let { Date(it) } ?: Date())

private val iso8601DateFormat by lazy {
    SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US).apply {
        timeZone = TimeZone.getTimeZone("UTC")
    }
}

fun iso8601UTCDateTime(timeMillis: Long? = null): String = iso8601DateFormat.format(timeMillis?.let { Date(it) } ?: Date())

fun customFormatTimeInDefault(
    pattern: String,
    timeMillis: Long? = null,
): String = SimpleDateFormat(pattern, Locale.getDefault()).format(timeMillis?.let { Date(it) } ?: Date())

/** 农历日的中文写法：初一…初十、十一…十九、二十、廿一…廿九、三十。 */
private fun chineseDayOfMonth(day: Int): String {
    val digits = arrayOf("一", "二", "三", "四", "五", "六", "七", "八", "九", "十")
    return when {
        day in 1..10 -> "初" + digits[day - 1]
        day in 11..19 -> "十" + digits[day - 11]
        day == 20 -> "二十"
        day in 21..29 -> "廿" + digits[day - 21]
        day == 30 -> "三十"
        else -> day.toString()
    }
}

/** 农历月名，索引为 0 起的月份（正月、冬月、腊月按民间写法）。 */
private val lunarMonthNames = arrayOf("正月", "二月", "三月", "四月", "五月", "六月", "七月", "八月", "九月", "十月", "冬月", "腊月")

/**
 * 农历模板：ICU 没有“闰月”“冬月/腊月”和中文日序的符号，这里按字段重写一遍。
 * M/MM 出数字月、MMM 及以上出月名，前面补“闰”；d 出中文日序，其余字段仍交给 ICU。
 */
private fun formatChineseCalendar(
    pattern: String,
    locale: ULocale,
    date: Date,
): String {
    val lunar = lunarDateOf(date, TimeZone.getDefault(), locale)
    val leap = lunar.leap
    val month = lunar.month
    val day = lunar.day
    val out = StringBuilder()
    var i = 0
    while (i < pattern.length) {
        val c = pattern[i]
        if (c == '\'') {
            var j = i + 1
            while (j < pattern.length) {
                if (pattern[j] == '\'') {
                    if (j + 1 < pattern.length && pattern[j + 1] == '\'') {
                        out.append('\'')
                        j += 2
                        continue
                    }
                    j++
                    break
                }
                out.append(pattern[j])
                j++
            }
            i = j
            continue
        }
        if (c == '\\') {
            if (i + 1 < pattern.length) {
                when (pattern[++i]) {
                    'n' -> out.append('\n')
                    't' -> out.append('\t')
                    else -> out.append(pattern[i])
                }
            }
            i++
            continue
        }
        if (!c.isLetter()) {
            out.append(c)
            i++
            continue
        }
        var j = i
        while (j < pattern.length && pattern[j] == c) j++
        val run = pattern.substring(i, j)
        when (c) {
            'd' -> out.append(chineseDayOfMonth(day))

            'M' -> {
                if (leap) out.append('闰')
                if (run.length >= 3) {
                    out.append(lunarMonthNames.getOrElse(month - 1) { month.toString() })
                } else {
                    out.append(if (run.length == 2) month.toString().padStart(2, '0') else month.toString())
                }
            }

            else -> out.append(
                runCatching { android.icu.text.SimpleDateFormat(run, locale).format(date) }
                    .getOrDefault(run),
            )
        }
        i = j
    }
    return out.toString()
}

private val solarTermNames = arrayOf(
    "小寒", "大寒", "立春", "雨水", "惊蛰", "春分", "清明", "谷雨",
    "立夏", "小满", "芒种", "夏至", "小暑", "大暑", "立秋", "处暑",
    "白露", "秋分", "寒露", "霜降", "立冬", "小雪", "大雪", "冬至",
)
private val jiuNames = arrayOf("一", "二", "三", "四", "五", "六", "七", "八", "九")
private val shichenNames = arrayOf("子", "丑", "寅", "卯", "辰", "巳", "午", "未", "申", "酉", "戌", "亥")
private val keNames = arrayOf("初刻", "一刻", "二刻", "三刻", "四刻", "五刻", "六刻", "七刻")
private val gengNames = arrayOf("一更", "二更", "三更", "四更", "五更")
private val dianNames = arrayOf("一点", "二点", "三点", "四点", "五点")
private val zodiacNames = arrayOf("鼠", "牛", "虎", "兔", "龙", "蛇", "马", "羊", "猴", "鸡", "狗", "猪")
private val solarTermCache = HashMap<Int, IntArray>()

/** 太阳视黄经（度），Meeus 低精度公式，误差约 0.01°，约合 15 分钟。 */
private fun sunApparentLongitude(jd: Double): Double {
    val t = (jd - 2451545.0) / 36525.0
    val l0 = 280.46646 + 36000.76983 * t + 0.0003032 * t * t
    val m = (357.52911 + 35999.05029 * t - 0.0001537 * t * t) * PI / 180
    val c = (1.914602 - 0.004817 * t - 0.000014 * t * t) * sin(m) +
        (0.019993 - 0.000101 * t) * sin(2 * m) + 0.000289 * sin(3 * m)
    val omega = (125.04 - 1934.136 * t) * PI / 180
    val lon = l0 + c - 0.00569 - 0.00478 * sin(omega)
    return (lon % 360 + 360) % 360
}

/** 公历日期（0h UT）的儒略日。 */
private fun julianDay(
    year: Int,
    month: Int,
    day: Int,
): Double {
    val y = if (month <= 2) year - 1 else year
    val m = if (month <= 2) month + 12 else month
    val a = y / 100
    val b = 2 - a + a / 4
    return floor(365.25 * (y + 4716)) + floor(30.6001 * (m + 1)) + day + b - 1524.5
}

private fun icuZone(zone: TimeZone): android.icu.util.TimeZone = android.icu.util.TimeZone.getTimeZone(zone.id)

private fun ymdOfJd(jd: Double, zone: TimeZone): Int {
    val cal = Calendar.getInstance(zone, Locale.US)
    cal.timeInMillis = ((jd - 2440587.5) * 86400000.0).toLong()
    return cal.get(Calendar.YEAR) * 10000 + (cal.get(Calendar.MONTH) + 1) * 100 + cal.get(Calendar.DAY_OF_MONTH)
}

private fun ymdOfDate(date: Date, zone: TimeZone): Int {
    val cal = Calendar.getInstance(zone, Locale.US)
    cal.time = date
    return cal.get(Calendar.YEAR) * 10000 + (cal.get(Calendar.MONTH) + 1) * 100 + cal.get(Calendar.DAY_OF_MONTH)
}

/** 某年 24 个节气所在的本地日期，格式 yyyyMMdd，索引 0 为小寒。 */
private fun solarTermsOfYear(
    year: Int,
    zone: TimeZone,
): IntArray = solarTermCache.getOrPut(year) {
    IntArray(solarTermNames.size) { k ->
        val target = (285.0 + 15.0 * k) % 360.0
        var jd = julianDay(year, 1, 1) + 3.0 + k * 15.22
        repeat(6) {
            val diff = ((target - sunApparentLongitude(jd) + 540.0) % 360.0) - 180.0
            jd += diff / 0.9856
        }
        ymdOfJd(jd, zone)
    }
}

private fun solarTermOfDay(date: Date, zone: TimeZone): String {
    val today = ymdOfDate(date, zone)
    val index = solarTermsOfYear(today / 10000, zone).indexOf(today)
    return if (index >= 0) solarTermNames[index] else ""
}

/** 数九：冬至当天为一九第 1 天，九天一进，共八十一天。 */
private fun jiuOfDay(date: Date, zone: TimeZone): String {
    val today = ymdOfDate(date, zone)
    val year = today / 10000
    val starts = intArrayOf(solarTermsOfYear(year, zone)[23], solarTermsOfYear(year - 1, zone)[23])
    for (start in starts) {
        val offset =
            (julianDay(today / 10000, today / 100 % 100, today % 100) -
                julianDay(start / 10000, start / 100 % 100, start % 100)).roundToInt()
        if (offset in 0..80) return jiuNames[offset / 9] + "九第" + (offset % 9 + 1) + "天"
    }
    return ""
}

/** 时辰与刻：一时辰八刻，初刻为第 0 刻，刻长 15 分钟。 */
private fun shichenAndKe(
    date: Date,
    zone: TimeZone,
): Pair<String, String> {
    val cal = Calendar.getInstance(zone, Locale.US)
    cal.time = date
    val hour = cal.get(Calendar.HOUR_OF_DAY)
    val minute = cal.get(Calendar.MINUTE)
    val index = ((hour + 1) / 2) % 12
    val offset = ((hour + 1) % 2) * 60 + minute
    return shichenNames[index] to keNames[(offset / 15).coerceIn(0, 7)]
}

/** 更与点：19:00 起一更，一更两小时、五点、一点二十四分钟，只到次日 05:00。 */
private fun gengAndDian(
    date: Date,
    zone: TimeZone,
): Pair<String, String> {
    val cal = Calendar.getInstance(zone, Locale.US)
    cal.time = date
    val total = ((cal.get(Calendar.HOUR_OF_DAY) - 19 + 24) % 24) * 60 + cal.get(Calendar.MINUTE)
    if (total >= 600) return "" to ""
    return gengNames[total / 120] to dianNames[(total % 120) / 24]
}

/** 农历月份、日与闰月标记。闰月的月号与前一月相同，故看本月第一天前一天是否同月号。 */
private class LunarDate(
    val month: Int,
    val day: Int,
    val leap: Boolean,
)

private fun lunarDateOf(
    date: Date,
    zone: TimeZone,
    loc: ULocale = ULocale("zh_CN@calendar=chinese"),
): LunarDate {
    val z = icuZone(zone)
    val cal = ChineseCalendar(z, loc).apply { time = date }
    val month = cal.get(android.icu.util.Calendar.MONTH) + 1
    val day = cal.get(android.icu.util.Calendar.DAY_OF_MONTH)
    val monthStart = date.time - (day - 1) * 86400000L
    val prevMonth = ChineseCalendar(z, loc).apply { time = Date(monthStart - 86400000L) }
        .get(android.icu.util.Calendar.MONTH) + 1
    return LunarDate(month, day, prevMonth == month)
}

/** 生肖按农历年走：优先取干支名的地支，取不到再用循环年推算。 */
private fun zodiacOf(date: Date): String {
    val loc = ULocale("zh_CN@calendar=chinese")
    val ganzhi = android.icu.text.SimpleDateFormat("U", loc).format(date)
    val branch = shichenNames.indexOf(ganzhi.takeLast(1))
    if (branch >= 0) return zodiacNames[branch]
    val cycle = ChineseCalendar(android.icu.util.TimeZone.getDefault(), loc).apply { time = date }.get(android.icu.util.Calendar.YEAR)
    return zodiacNames[(cycle - 1).mod(12)]
}

private val wrapperPairs = listOf(
    "（" to "）", "(" to ")", "【" to "】", "[" to "]", "「" to "」", "『" to "』", "〔" to "〕", "《" to "》",
)

private val cnSolarFestivals = mapOf(
    312 to "植树节",
    504 to "青年节",
    701 to "建党节",
    801 to "建军节",
    910 to "教师节",
    1001 to "国庆节",
)

private val intlSolarFestivals = mapOf(
    101 to "元旦",
    214 to "情人节",
    308 to "妇女节",
    401 to "愚人节",
    501 to "劳动节",
    601 to "儿童节",
    1224 to "平安夜",
    1225 to "圣诞节",
)

/** 公历节日：固定日期的查表，母亲节/父亲节/感恩节按「第几个周几」推算。 */
/** 节日口径：ALL 中外全收，CN 中国（含农历节日与除夕），INTL 国际/西方。 */
private enum class FestivalScope { ALL, CN, INTL }

private fun solarFestivalOf(
    date: Date,
    zone: TimeZone,
    scope: FestivalScope,
): String {
    val cal = Calendar.getInstance(zone, Locale.US)
    cal.time = date
    val month = cal.get(Calendar.MONTH) + 1
    val day = cal.get(Calendar.DAY_OF_MONTH)
    val key = month * 100 + day
    if (scope != FestivalScope.INTL) cnSolarFestivals[key]?.let { return it }
    if (scope != FestivalScope.CN) {
        intlSolarFestivals[key]?.let { return it }
        val weekday = cal.get(Calendar.DAY_OF_WEEK)
        val ordinal = (day - 1) / 7 + 1
        val intl = when {
            month == 5 && weekday == Calendar.SUNDAY && ordinal == 2 -> "母亲节"
            month == 6 && weekday == Calendar.SUNDAY && ordinal == 3 -> "父亲节"
            month == 11 && weekday == Calendar.THURSDAY && ordinal == 4 -> "感恩节"
            else -> ""
        }
        if (intl.isNotEmpty()) return intl
    }
    return ""
}

/** 阳历命中优先，农历节日一律算中国。 */
private fun festivalOf(
    date: Date,
    zone: TimeZone,
    scope: FestivalScope,
): String {
    solarFestivalOf(date, zone, scope).takeIf { it.isNotEmpty() }?.let { return it }
    if (scope == FestivalScope.INTL) return ""
    return lunarFestivalOf(date, zone)
}

private val lunarFestivals = mapOf(
    101 to "春节",
    115 to "元宵节",
    202 to "龙抬头",
    505 to "端午节",
    707 to "七夕",
    715 to "中元节",
    815 to "中秋节",
    909 to "重阳节",
    1208 to "腊八节",
    1223 to "小年",
)

/** 农历节日：查表，闰月不算节日；除夕按「腊月最后一天」判定（廿九或三十）。 */
private fun lunarFestivalOf(
    date: Date,
    zone: TimeZone,
): String {
    val loc = ULocale("zh_CN@calendar=chinese")
    val lunar = lunarDateOf(date, zone, loc)
    if (!lunar.leap) lunarFestivals[lunar.month * 100 + lunar.day]?.let { return it }
    if (lunar.month == 12 && lunarDateOf(Date(date.time + 86400000L), zone, loc).month != 12) return "除夕"
    return ""
}

private val sanfuCache = HashMap<Int, IntArray>()
private val countdownCache = HashMap<String, String>()

private fun ymdToJd(ymd: Int): Double = julianDay(ymd / 10000, ymd / 100 % 100, ymd % 100)

private fun dateOfYmd(
    ymd: Int,
    zone: TimeZone,
): Date {
    val cal = Calendar.getInstance(zone, Locale.US)
    cal.clear()
    cal.set(ymd / 10000, ymd / 100 % 100 - 1, ymd % 100)
    return cal.time
}

private fun addDays(
    ymd: Int,
    days: Int,
    zone: TimeZone,
): Int {
    val cal = Calendar.getInstance(zone, Locale.US)
    cal.clear()
    cal.set(ymd / 10000, ymd / 100 % 100 - 1, ymd % 100)
    cal.add(Calendar.DAY_OF_MONTH, days)
    return cal.get(Calendar.YEAR) * 10000 + (cal.get(Calendar.MONTH) + 1) * 100 + cal.get(Calendar.DAY_OF_MONTH)
}

/** 日干支序号：儒略日数 +49 取 60 余，0 为甲子。 */
private fun dayCycleIndex(ymd: Int): Int = ((ymdToJd(ymd) + 0.5).toInt() + 49) % 60

/** 三伏：夏至后第三个庚日入初伏，第四个庚日入中伏，立秋后第一个庚日入末伏。 */
private fun sanfuOfYear(
    year: Int,
    zone: TimeZone,
): IntArray = sanfuCache.getOrPut(year) {
    val terms = solarTermsOfYear(year, zone)
    var ymd = terms[11]
    var count = 0
    var chufu = 0
    var zhongfu = 0
    while (count < 4) {
        if (dayCycleIndex(ymd) % 10 == 6) {
            count++
            if (count == 3) chufu = ymd
            if (count == 4) zhongfu = ymd
        }
        ymd = addDays(ymd, 1, zone)
    }
    var mofu = terms[14]
    while (dayCycleIndex(mofu) % 10 != 6) mofu = addDays(mofu, 1, zone)
    intArrayOf(chufu, zhongfu, mofu)
}

private fun fuOfDay(
    date: Date,
    zone: TimeZone,
): String {
    val today = ymdOfDate(date, zone)
    val sanfu = sanfuOfYear(today / 10000, zone)
    val fromStart = (ymdToJd(today) - ymdToJd(sanfu[0])).roundToInt()
    val fromMid = (ymdToJd(today) - ymdToJd(sanfu[1])).roundToInt()
    val fromLast = (ymdToJd(today) - ymdToJd(sanfu[2])).roundToInt()
    return when {
        fromStart >= 0 && fromStart < fromMid -> "初伏第" + (fromStart + 1) + "天"
        fromMid >= 0 && fromMid < fromLast -> "中伏第" + (fromMid + 1) + "天"
        fromLast >= 0 && fromLast <= 9 -> "末伏第" + (fromLast + 1) + "天"
        else -> ""
    }
}


/** 倒计时口径：ALL 全量；CN 节气 > 入伏 > 中国节日；INTL 只认国际节日。 */
private enum class CountdownScope { ALL, CN, INTL }

private fun countdownNodeName(
    target: Date,
    zone: TimeZone,
    scope: CountdownScope,
): String {
    if (scope != CountdownScope.INTL) {
        solarTermOfDay(target, zone).takeIf { it.isNotEmpty() }?.let { return it }
        val ymd = ymdOfDate(target, zone)
        if (ymd == sanfuOfYear(ymd / 10000, zone)[0]) return "入伏"
    }
    val festivals = when (scope) {
        CountdownScope.ALL -> FestivalScope.ALL
        CountdownScope.CN -> FestivalScope.CN
        CountdownScope.INTL -> FestivalScope.INTL
    }
    return festivalOf(target, zone, festivals)
}

/** 倒计时：往后找最近的节气、节日或入伏，节气间隔不超过 16 天，扫 17 天必命中。 */
private fun countdownOf(
    date: Date,
    zone: TimeZone,
    scope: CountdownScope = CountdownScope.ALL,
): String {
    val today = ymdOfDate(date, zone)
    return countdownCache.getOrPut("$today-$scope") {
        var ymd = today
        var result = ""
        for (offset in 1..17) {
            ymd = addDays(ymd, 1, zone)
            val name = countdownNodeName(dateOfYmd(ymd, zone), zone, scope)
            if (name.isNotEmpty()) {
                result = "距" + name + " " + offset + " 天"
                break
            }
        }
        result
    }
}

/** 展开模板里的花括号占位；取值为空时连同空格、紧邻的成对括号一起去掉，长名排在短名前避免被拆。 */
private fun applyDateTokens(
    template: String,
    date: Date,
): String {
    if ('{' !in template) return template
    val zone = TimeZone.getDefault()
    val shichen = shichenAndKe(date, zone)
    val geng = gengAndDian(date, zone)
    var out = template
    val tokens = listOf(
        "{更点}" to (geng.first + geng.second),
        "{节气}" to solarTermOfDay(date, zone),
        "{中国节日}" to festivalOf(date, zone, FestivalScope.CN),
        "{外国节日}" to festivalOf(date, zone, FestivalScope.INTL),
        "{节日}" to festivalOf(date, zone, FestivalScope.ALL),
        "{倒计时中国}" to countdownOf(date, zone, CountdownScope.CN),
        "{倒计时外国}" to countdownOf(date, zone, CountdownScope.INTL),
        "{倒计时}" to countdownOf(date, zone),
        "{三伏}" to fuOfDay(date, zone),
        "{数九}" to jiuOfDay(date, zone),
        "{时辰}" to shichen.first,
        "{刻}" to shichen.second,
        "{生肖}" to zodiacOf(date),
        "{更}" to geng.first,
        "{点}" to geng.second,
    )
    tokens.forEach { (token, value) ->
        out = if (value.isNotEmpty()) {
            out.replace(token, value)
        } else {
            var s = out
            wrapperPairs.forEach { (l, r) -> s = s.replace(l + token + r, "") }
            for (sep in listOf("\n", " ")) {
                s = s.replace("$sep$token", "").replace("$token$sep", "")
            }
            for (sep in listOf("|", "·")) {
                s = s.replace("$sep $token", "").replace("$token $sep", "")
                s = s.replace("$sep$token", "").replace("$token$sep", "")
            }
            s.replace(token, "")
        }
    }
    var cleaned = out
    while (true) {
        val next = wrapperPairs.fold(cleaned) { acc, (l, r) -> acc.replace(l + r, "") }
            .replace("\n\n", "\n")
            .replace(" | ", " ").replace(" · ", " ")
            .replace(" |", "").replace("| ", "")
            .replace(" ·", "").replace("· ", "")
        if (next == cleaned) break
        cleaned = next
    }
    return cleaned.trimEnd().trimStart().trimEnd('|', '·').trimStart('|', '·')
}

fun customFormatDateTime(
    pattern: String,
    timeMillis: Long? = null,
): String {
    val (locale, option) =
        if ("@" in pattern) {
            val parts = pattern.split(" ", limit = 2)
            when (parts.size) {
                2 -> if ("@" in parts[0]) parts[0] to parts[1] else parts[0] to ""
                1 -> parts[0] to ""
                else -> "" to ""
            }
        } else {
            "" to pattern
        }
    val date = timeMillis?.let { Date(it) } ?: Date()
    val loc = ULocale(locale)
    val base = runCatching {
        if (option.isEmpty()) {
            DateFormat.getDateInstance(DateFormat.LONG, loc).format(date)
        } else if (loc.getKeywordValue("calendar") == "chinese") {
            formatChineseCalendar(option, loc, date)
        } else {
            android.icu.text.SimpleDateFormat(option, loc).format(date)
        }
    }.getOrDefault(option)
    return applyDateTokens(base, date)
}
