package com.sokusub.app.data

enum class GlossaryStage(val label: String) {
    PRE("譯前（原文）"),
    POST("譯後（譯文）")
}

data class GlossaryRule(
    val id: String,
    val source: String,
    val target: String,
    val stage: GlossaryStage = GlossaryStage.PRE,
    val enabled: Boolean = true
)

object DefaultGlossary {
    val rules: List<GlossaryRule> = listOf(
        GlossaryRule("vt_01", "配信", "直播", GlossaryStage.PRE, true),
        GlossaryRule("vt_02", "スーパーチャット", "SC", GlossaryStage.PRE, true),
        GlossaryRule("vt_03", "スパチャ", "SC", GlossaryStage.PRE, true),
        GlossaryRule("vt_04", "アーカイブ", "存檔", GlossaryStage.PRE, true),
        GlossaryRule("vt_05", "切り抜き", "精華剪輯", GlossaryStage.PRE, true),
        GlossaryRule("vt_06", "初見", "初次見面", GlossaryStage.PRE, true),
        GlossaryRule("vt_07", "てぇてぇ", "好尊", GlossaryStage.PRE, true),
        GlossaryRule("vt_08", "メン限", "會員限定", GlossaryStage.PRE, true),
        GlossaryRule("vt_09", "歌枠", "歌回", GlossaryStage.PRE, true),
        GlossaryRule("vt_10", "雑談", "雜談", GlossaryStage.PRE, true),
        GlossaryRule("vt_11", "案件", "工商", GlossaryStage.PRE, true),
        GlossaryRule("vt_12", "コラボ", "聯動", GlossaryStage.PRE, true),
        GlossaryRule("vt_13", "待機", "待機", GlossaryStage.PRE, true),
        GlossaryRule("vt_14", "限界化", "極限化", GlossaryStage.PRE, true),
        GlossaryRule("vt_15", "推し", "主推", GlossaryStage.PRE, true),
        GlossaryRule("vt_16", "草", "笑死", GlossaryStage.PRE, true),
        GlossaryRule("post_01", "配送", "直播", GlossaryStage.POST, true),
        GlossaryRule("post_02", "超级聊天", "SC", GlossaryStage.POST, true),
        GlossaryRule("post_03", "超級聊天", "SC", GlossaryStage.POST, true),
        GlossaryRule("post_04", "档案", "存檔", GlossaryStage.POST, true),
        GlossaryRule("post_05", "檔案", "存檔", GlossaryStage.POST, false)
    )
}
