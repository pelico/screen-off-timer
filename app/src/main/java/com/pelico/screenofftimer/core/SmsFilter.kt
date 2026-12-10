package com.pelico.screenofftimer.core

/**
 * 短信转发过滤规则：号码白名单 + 内容关键词。
 * 两个列表都留空 = 全部转发（向后兼容旧配置）；
 * 任一启用即生效，两者都填 = 必须同时满足（AND）。
 */
object SmsFilter {

    /** 支持换行 / 英文逗号 / 中文逗号 / 顿号分隔。 */
    fun split(rules: String): List<String> =
        rules.split('\n', ',', '，', '、')
            .map { it.trim() }
            .filter { it.isNotEmpty() }

    private fun normalize(s: String) = s.replace(" ", "").replace("-", "")

    /** 是否放行该短信。 */
    fun matches(sender: String, body: String, numbers: String, keywords: String): Boolean {
        // 号码过滤：双向 contains，兼容 +86 前缀与只记后几位的情况
        val numberList = split(numbers)
        if (numberList.isNotEmpty()) {
            val s = normalize(sender)
            val ok = numberList.any { n ->
                val nn = normalize(n)
                s.contains(nn) || nn.contains(s)
            }
            if (!ok) return false
        }
        // 关键词过滤：内容包含任一关键词即放行，忽略大小写
        val keywordList = split(keywords)
        if (keywordList.isNotEmpty()) {
            val ok = keywordList.any { body.contains(it, ignoreCase = true) }
            if (!ok) return false
        }
        return true
    }
}
