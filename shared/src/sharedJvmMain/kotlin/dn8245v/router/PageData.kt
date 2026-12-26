package dn8245v.router

/**
 * The router's pages carry their data as JavaScript: `new Ctor("a","b")` and `var x = 'y';` with \xNN escapes.
 * Everything here reads that as text and never runs it.
 */
internal object PageData {
    private val ESCAPE = Regex("""\\(x[0-9a-fA-F]{2}|u[0-9a-fA-F]{4}|.)""")
    private val NEW = Regex("""new\s+(\w+)\s*\(""")
    private val VAR = Regex("""var\s+(\w+)\s*=\s*(?:'((?:[^'\\\n]|\\.)*)'|"((?:[^"\\\n]|\\.)*)"|(-?\d+))\s*;""")

    fun unescape(text: String): String {
        val out = ESCAPE.replace(text) { m ->
            val e = m.groupValues[1]
            when {
                e.length > 1 -> e.drop(1).toInt(16).toChar().toString()
                e == "n" -> "\n"
                e == "t" -> "\t"
                e == "r" -> "\r"
                else -> e
            }
        }
        // Arabic and other names arrive as one \xNN for each UTF-8 byte.
        if (out.any { it in '\u0080'..'\u00ff' } && out.none { it > '\u00ff' }) {
            val decoded = String(out.toByteArray(Charsets.ISO_8859_1), Charsets.UTF_8)
            if ('\uFFFD' !in decoded) return decoded
        }
        return out
    }

    private fun arguments(text: String, start: Int): List<String>? {
        val out = mutableListOf<String>()
        var i = start
        while (i < text.length) {
            val c = text[i]
            when {
                c.isWhitespace() || c == ',' -> i++
                c == ')' -> return out
                c == '"' || c == '\'' -> {
                    var j = i + 1
                    while (j < text.length && text[j] != c) j += if (text[j] == '\\') 2 else 1
                    out += unescape(text.substring(i + 1, minOf(j, text.length)))
                    i = j + 1
                }
                else -> {
                    var j = i
                    while (j < text.length && text[j] != ',' && text[j] != ')') j++
                    out += text.substring(i, j).trim()
                    i = j
                }
            }
        }
        return null
    }

    /** The arguments of each `new ctor(...)` on the page. */
    fun objects(text: String, vararg ctors: String): List<List<String>> =
        NEW.findAll(text).filter { it.groupValues[1] in ctors }.mapNotNull { arguments(text, it.range.last + 1) }.toList()

    /** Like [objects], keyed by the page's own parameter names, because their order differs between firmwares. */
    fun records(text: String, ctor: String, fallback: List<String> = emptyList()): List<Map<String, String>> {
        val declared = Regex("""function\s+$ctor\s*\(([^)]*)\)""").find(text)?.groupValues?.get(1)
            ?.split(',')?.map { it.trim() }?.filter { it.isNotEmpty() }.orEmpty()
        val names = declared.ifEmpty { fallback }
        return objects(text, ctor).map { args -> names.mapIndexed { i, n -> n to args.getOrElse(i) { "" } }.toMap() }
    }

    /** `var name = 'value';` pairs. The first non-empty value wins. */
    fun vars(text: String): Map<String, String> {
        val out = mutableMapOf<String, String>()
        for (m in VAR.findAll(text)) {
            val (name, single, double, number) = m.destructured
            if (out[name].isNullOrEmpty()) out[name] = number.ifEmpty { unescape(single.ifEmpty { double }) }
        }
        return out
    }
}
