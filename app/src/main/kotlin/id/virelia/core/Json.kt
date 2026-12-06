package id.virelia.core

/** JSON minimal (tanpa dependensi) untuk project.json / berkas .scene. Tipe: Map, List, String, Double, Boolean, null. */
object Json {
    fun parse(s: String): Any? { val p = Pr(s); val v = p.value(); p.ws(); if (p.i < s.length) throw IllegalArgumentException("JSON: sisa teks"); return v }
    private class Pr(val s: String) { var i = 0
        fun ws() { while (i < s.length && s[i].isWhitespace()) i++ }
        fun value(): Any? { ws(); if (i >= s.length) throw IllegalArgumentException("JSON: berakhir mendadak")
            return when (val c = s[i]) {
                '{' -> { i++; val m = LinkedHashMap<String, Any?>(); ws(); if (s[i] == '}') { i++; return m }
                    while (true) { ws(); val k = str(); ws(); expect(':'); m[k] = value(); ws(); if (s[i] == ',') { i++; continue }; expect('}'); return m } ; @Suppress("UNREACHABLE_CODE") m }
                '[' -> { i++; val l = ArrayList<Any?>(); ws(); if (s[i] == ']') { i++; return l }
                    while (true) { l.add(value()); ws(); if (s[i] == ',') { i++; continue }; expect(']'); return l } ; @Suppress("UNREACHABLE_CODE") l }
                '"' -> str()
                't' -> { i += 4; true }; 'f' -> { i += 5; false }; 'n' -> { i += 4; null }
                else -> { val st = i; while (i < s.length && (s[i].isDigit() || s[i] in "+-.eE")) i++; if (st == i) throw IllegalArgumentException("JSON: karakter '$c' tidak valid"); s.substring(st, i).toDouble() } } }
        fun expect(c: Char) { if (i >= s.length || s[i] != c) throw IllegalArgumentException("JSON: diharapkan '$c'"); i++ }
        fun str(): String { expect('"'); val sb = StringBuilder()
            while (s[i] != '"') { if (s[i] == '\\') { i++; when (val e = s[i]) { 'n' -> sb.append('\n'); 't' -> sb.append('\t'); 'r' -> sb.append('\r'); 'u' -> { sb.append(s.substring(i + 1, i + 5).toInt(16).toChar()); i += 4 }; else -> sb.append(e) } } else sb.append(s[i]); i++ }
            i++; return sb.toString() } }
    fun write(v: Any?, ind: String = ""): String = when (v) {
        null -> "null"; is Boolean -> v.toString(); is Number -> fmt(v.toDouble())
        is String -> "\"" + v.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n").replace("\r", "\\r").replace("\t", "\\t") + "\""
        is Map<*, *> -> if (v.isEmpty()) "{}" else "{\n" + v.entries.joinToString(",\n") { "$ind  ${write(it.key.toString())}: ${write(it.value, "$ind  ")}" } + "\n$ind}"
        is List<*> -> if (v.isEmpty()) "[]" else "[\n" + v.joinToString(",\n") { "$ind  ${write(it, "$ind  ")}" } + "\n$ind]"
        else -> write(v.toString()) }
}
