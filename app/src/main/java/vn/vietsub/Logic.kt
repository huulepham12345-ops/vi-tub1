package vn.vietsub

object Logic {
    /** Cắt câu dài thành đoạn ngắn để dịch nhanh và dễ đọc */
    fun chunk(text: String, max: Int = 120): List<String> {
        var s = text.trim().replace(Regex("\\s+"), " ")
        val out = mutableListOf<String>()
        while (s.length > max) {
            var cut = s.take(max).lastIndexOfAny(charArrayOf('.', '?', '!', '。', '？', '！', '、', ','))
            if (cut < max / 3) cut = s.lastIndexOf(' ', max - 1)
            if (cut < max / 3) cut = max - 1
            out += s.substring(0, cut + 1).trim()
            s = s.substring(cut + 1).trim()
        }
        if (s.isNotEmpty()) out += s
        return out
    }
    /** Tiếng Nhật: gửi dịch ngay phần đã chắc chắn, không đợi hết đoạn */
    class Early(private val min: Int = 18) {
        private var last = ""
        private var sent = 0
        fun partial(t: String): String? {
            val same = t.commonPrefixWith(last)
            last = t
            if (same.length <= sent) return null
            var end = same.indexOfLast { it in "。？！.?!" } + 1
            if (end <= sent && same.length - sent >= min) {
                val comma = same.lastIndexOf('、') + 1
                end = if (comma - sent >= min / 2) comma else same.length
            }
            if (end <= sent) return null
            return t.substring(sent, end).also { sent = end }
        }
        fun final(t: String): String {
            val rest = if (t.length > sent) t.substring(sent) else ""
            last = ""; sent = 0
            return rest
        }
    }
    /** Đọc nhanh hơn khi bị tụt lại sau video */
    fun rate(backlog: Int) = (1.1f + 0.2f * backlog).coerceAtMost(1.8f)
}
