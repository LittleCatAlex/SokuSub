package com.sokusub.app.translation

import com.github.houbb.opencc4j.util.ZhTwConverterUtil

/**
 * Fast local Simplified-to-Traditional (Taiwan phrasing, s2twp-style) converter.
 * Combines OpenCC4J Taiwanese character conversion with curated TW livestream/tech terms.
 */
object TraditionalChineseConverter {

    private val taiwanPhrases: List<Pair<String, String>> = listOf(
        "软件" to "軟體",
        "硬件" to "硬體",
        "视频" to "影片",
        "音频" to "音訊",
        "网络" to "網路",
        "信息" to "資訊",
        "屏幕" to "螢幕",
        "程序" to "程式",
        "质量" to "品質",
        "默认" to "預設",
        "服务器" to "伺服器",
        "麦克风" to "麥克風",
        "缓存" to "快取",
        "画质" to "畫質",
        "卡顿" to "卡頓",
        "延迟" to "延遲",
        "流畅" to "流暢",
        "评论" to "留言",
        "弹幕" to "彈幕",
        "文件" to "檔案",
        "设置" to "設定",
        "支持" to "支援",
        "优化" to "最佳化",
        "加载" to "載入",
        "登录" to "登入",
        "账号" to "帳號",
        "链接" to "連結",
        "刷新" to "重新整理",
        "崩溃" to "閃退",
        "切换" to "切換",
        "项目" to "專案",
        "打印" to "列印",
        "鼠标" to "滑鼠",
        "键盘" to "鍵盤",
        "内存" to "記憶體",
        "直播间" to "直播間",
        "软件" to "軟體",
        // Also normalize already-converted OpenCC literal terms into Taiwan usage
        "軟件" to "軟體",
        "硬件" to "硬體",
        "視頻" to "影片",
        "音頻" to "音訊",
        "網絡" to "網路",
        "信息" to "資訊",
        "屏幕" to "螢幕",
        "程序" to "程式",
        "質量" to "品質",
        "默認" to "預設",
        "服務器" to "伺服器",
        "緩存" to "快取",
        "刷新" to "重新整理",
        "崩潰" to "閃退",
        "鼠標" to "滑鼠",
        "內存" to "記憶體",
        "評論" to "留言",
        "優化" to "最佳化",
        "登錄" to "登入"
    ).distinctBy { it.first }
        .sortedByDescending { it.first.length }

    private val phraseLookup: Map<String, String> = taiwanPhrases.toMap()
    private val phraseRegex: Regex = Regex(taiwanPhrases.joinToString("|") { Regex.escape(it.first) })

    fun toTaiwanTraditional(input: String): String {
        if (input.isEmpty()) return input
        // Apply Taiwan phrase mapping first for multi-char accuracy, then OpenCC4J TW char pass, then normalize again
        val preMapped = phraseRegex.replace(input) { phraseLookup[it.value] ?: it.value }
        val converted = runCatching { ZhTwConverterUtil.toTraditional(preMapped) }.getOrDefault(preMapped)
        return phraseRegex.replace(converted) { phraseLookup[it.value] ?: it.value }
    }
}
