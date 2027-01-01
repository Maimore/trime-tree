/*
 * SPDX-FileCopyrightText: 2015 - 2026 Rime community
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.osfans.trime.ime.keyboard

import com.osfans.trime.core.CompositionProto
import com.osfans.trime.ime.core.TrimeInputMethodService

/**
 * 九宫格左列音节选择：按当前编码段的数字串给出候选音节，
 * 点选音节键把该段定型为具体拼写，长按整组翻页。
 */
object T9SyllableSelector {
    const val PAGE_SIZE = 3

    private val SYLLABLES =
        (
            "a ai an ang ao " +
                "ba bai ban bang bao bei ben beng bi bian biao bie bin bing bo bu " +
                "ca cai can cang cao ce cen ceng cha chai chan chang chao che chen cheng chi chong chou " +
                "chu chua chuai chuan chuang chui chun chuo ci cong cou cu cuan cui cun cuo " +
                "da dai dan dang dao de dei den deng di dia dian diao die ding diu dong dou du duan dui dun duo " +
                "e ei en eng er " +
                "fa fan fang fei fen feng fo fou fu " +
                "ga gai gan gang gao ge gei gen geng gong gou gu gua guai guan guang gui gun guo " +
                "ha hai han hang hao he hei hen heng hong hou hu hua huai huan huang hui hun huo " +
                "ji jia jian jiang jiao jie jin jing jiong jiu ju juan jue jun " +
                "ka kai kan kang kao ke kei ken keng kong kou ku kua kuai kuan kuang kui kun kuo " +
                "la lai lan lang lao le lei leng li lia lian liang liao lie lin ling liu long lou lu lv luan lue lve lun luo " +
                "ma mai man mang mao me mei men meng mi mian miao mie min ming miu mo mou mu " +
                "na nai nan nang nao ne nei nen neng ni nian niang niao nie nin ning niu nong nou nu nv nuan nue nve nuo " +
                "o ou " +
                "pa pai pan pang pao pei pen peng pi pian piao pie pin ping po pou pu " +
                "qi qia qian qiang qiao qie qin qing qiong qiu qu quan que qun " +
                "ran rang rao re ren reng ri rong rou ru rua ruan rui run ruo " +
                "sa sai san sang sao se sen seng sha shai shan shang shao she shei shen sheng shi shou " +
                "shu shua shuai shuan shuang shui shun shuo si song sou su suan sui sun suo " +
                "ta tai tan tang tao te teng ti tian tiao tie ting tong tou tu tuan tui tun tuo " +
                "wa wai wan wang wei wen weng wo wu " +
                "xi xia xian xiang xiao xie xin xing xiong xiu xu xuan xue xun " +
                "ya yan yang yao ye yi yin ying yo yong you yu yuan yue yun " +
                "za zai zan zang zao ze zei zen zeng zha zhai zhan zhang zhao zhe zhei zhen zheng zhi " +
                "zhong zhou zhu zhua zhuai zhuan zhuang zhui zhun zhuo zi zong zou zu zuan zui zun zuo"
            ).split(' ').filter { it.isNotEmpty() }

    private val codeOf: Map<String, String> =
        SYLLABLES.associateWith { syllable -> syllable.map { t9Digit(it) }.joinToString("") }

    private var page = 0
    private var segment: String? = null
    private var head = ""
    private var items: List<String> = emptyList()

    /** 编码段变化后重算音节组并刷新按键文字，返回是否有可见变化。 */
    fun refresh(
        composition: CompositionProto,
        keyboard: Keyboard?,
    ): Boolean {
        val keys = syllableKeys(keyboard)
        if (keys.isEmpty()) return false
        val parsed = parse(composition.preedit) ?: return clear(keys)
        val (seg, prefix) = parsed
        if (seg != segment) {
            segment = seg
            head = prefix
            items = candidates(seg)
            page = 0
        }
        return apply(keys)
    }

    /** 退出编码态或切换键盘时清掉动态文字。 */
    fun reset(keyboard: Keyboard?) {
        val keys = syllableKeys(keyboard)
        if (keys.isNotEmpty()) clear(keys)
    }

    /** 点选音节；返回 true 表示该键按下已被音节选择消费。 */
    fun handleClick(
        service: TrimeInputMethodService,
        key: Key,
    ): Boolean {
        if (!key.isSyllableActive) return false
        val syllable = key.syllableLabel ?: return false
        val seg = segment ?: return false
        val prefix = head
        // 点选即确认该音节并切断这一段，后续数字进入下一段
        service.postRimeJob {
            if (codeOf[syllable] == seg) {
                simulateKeySequence("'")
                return@postRimeJob
            }
            clearComposition()
            if (prefix.isNotEmpty()) simulateKeySequence(prefix)
            simulateKeySequence(syllable)
            simulateKeySequence("'")
            if (!getRawInput().contains(syllable)) {
                // 方案 speller 不收字母时退化为按原数字分段确认
                clearComposition()
                if (prefix.isNotEmpty()) simulateKeySequence(prefix)
                simulateKeySequence("$seg'")
            }
        }
        return true
    }

    /** 长按音节键整组翻页；返回 true 表示已消费。 */
    fun handleLongPress(
        keyboard: Keyboard?,
        host: KeyViewHost,
    ): Boolean {
        if (segment == null || pageCount() <= 1) return false
        page = (page + 1) % pageCount()
        if (apply(syllableKeys(keyboard))) host.invalidateAllKeys()
        return true
    }

    private fun syllableKeys(keyboard: Keyboard?): List<Key> =
        keyboard?.keys?.filter { it.isSyllableKey }?.sortedBy { it.syllableSlot } ?: emptyList()

    private fun pageCount(): Int = maxOf(1, (items.size + PAGE_SIZE - 1) / PAGE_SIZE)

    /** preedit 只接受「数字 + 分隔符」组成的串，取最后一段与它之前的部分。单数字还看不出音节，不显示。 */
    private fun parse(preedit: String?): Pair<String, String>? {
        val text = preedit ?: return null
        if (text.isEmpty() || !text.all { it.isDigit() || it == '\'' || it == ' ' }) return null
        val cut = text.indexOfLast { it == '\'' || it == ' ' }
        val seg = text.substring(cut + 1)
        if (seg.length < 2 || seg.any { !it.isDigit() }) return null
        return seg to text.substring(0, cut + 1)
    }

    /** 等长的完整音节优先，其次是数字串更长的音节。 */
    private fun candidates(seg: String): List<String> {
        val exact = mutableListOf<String>()
        val longer = mutableListOf<String>()
        codeOf.forEach { (syllable, code) ->
            when {
                code == seg -> exact += syllable
                code.length > seg.length && code.startsWith(seg) -> longer += syllable
            }
        }
        return exact.sorted() + longer.sorted()
    }

    private fun apply(keys: List<Key>): Boolean {
        if (page >= pageCount()) page = 0
        var changed = false
        keys.forEachIndexed { index, key ->
            val label = items.getOrNull(page * PAGE_SIZE + index)
            if (key.syllableLabel != label) {
                key.syllableLabel = label
                changed = true
            }
        }
        return changed
    }

    private fun clear(keys: List<Key>): Boolean {
        segment = null
        head = ""
        items = emptyList()
        page = 0
        var changed = false
        keys.forEach { key ->
            if (key.syllableLabel != null) {
                key.syllableLabel = null
                changed = true
            }
        }
        return changed
    }

    private fun t9Digit(c: Char): Char = when (c) {
        in 'a'..'c' -> '2'
        in 'd'..'f' -> '3'
        in 'g'..'i' -> '4'
        in 'j'..'l' -> '5'
        in 'm'..'o' -> '6'
        in 'p'..'s' -> '7'
        in 't'..'v' -> '8'
        else -> '9'
    }
}
