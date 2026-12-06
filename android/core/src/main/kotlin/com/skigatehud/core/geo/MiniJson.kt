package com.skigatehud.core.geo

/**
 * Small, strict JSON reader (RFC 8259) for the OpenStreetMap Overpass responses the map uses.
 * Objects become [Map]s, arrays [List]s, numbers [Double]s. No dependencies, so it runs in the
 * pure-JVM core and its tests.
 */
object MiniJson {
    class ParseException(msg: String) : IllegalArgumentException(msg)

    fun parse(text: String): Any? {
        val p = P(text)
        p.ws(); val v = p.value(); p.ws()
        if (p.i != text.length) throw ParseException("Unexpected data at ${p.i}")
        return v
    }

    private class P(val s: String) {
        var i = 0
        fun ws() { while (i < s.length && s[i].isWhitespace()) i++ }
        fun fail(m: String): Nothing = throw ParseException("$m at $i")
        fun value(): Any? {
            if (i >= s.length) fail("Unexpected end")
            return when (val c = s[i]) {
                '{' -> obj()
                '[' -> arr()
                '"' -> str()
                't' -> lit("true", true)
                'f' -> lit("false", false)
                'n' -> lit("null", null)
                else -> if (c == '-' || c.isDigit()) num() else fail("Unexpected '$c'")
            }
        }
        fun lit(w: String, v: Any?): Any? { if (!s.startsWith(w, i)) fail("Bad literal"); i += w.length; return v }
        fun num(): Double {
            val st = i
            if (s[i] == '-') i++
            while (i < s.length && (s[i].isDigit() || s[i] in ".eE+-")) i++
            return s.substring(st, i).toDoubleOrNull() ?: fail("Bad number")
        }
        fun str(): String {
            i++ // opening quote
            val sb = StringBuilder()
            while (true) {
                if (i >= s.length) fail("Unterminated string")
                val c = s[i++]
                when (c) {
                    '"' -> return sb.toString()
                    '\\' -> {
                        if (i >= s.length) fail("Bad escape")
                        when (val e = s[i++]) {
                            '"' -> sb.append('"'); '\\' -> sb.append('\\'); '/' -> sb.append('/')
                            'b' -> sb.append('\b'); 'f' -> sb.append('\u000C'); 'n' -> sb.append('\n')
                            'r' -> sb.append('\r'); 't' -> sb.append('\t')
                            'u' -> { if (i + 4 > s.length) fail("Bad \\u"); sb.append(s.substring(i, i + 4).toInt(16).toChar()); i += 4 }
                            else -> fail("Bad escape '$e'")
                        }
                    }
                    else -> sb.append(c)
                }
            }
        }
        fun arr(): List<Any?> {
            i++; val out = ArrayList<Any?>(); ws()
            if (i < s.length && s[i] == ']') { i++; return out }
            while (true) {
                ws(); out += value(); ws()
                if (i >= s.length) fail("Unterminated array")
                when (s[i++]) { ',' -> continue; ']' -> return out; else -> fail("Expected , or ]") }
            }
        }
        fun obj(): Map<String, Any?> {
            i++; val out = LinkedHashMap<String, Any?>(); ws()
            if (i < s.length && s[i] == '}') { i++; return out }
            while (true) {
                ws(); if (i >= s.length || s[i] != '"') fail("Expected key")
                val k = str(); ws()
                if (i >= s.length || s[i++] != ':') fail("Expected :")
                ws(); out[k] = value(); ws()
                if (i >= s.length) fail("Unterminated object")
                when (s[i++]) { ',' -> continue; '}' -> return out; else -> fail("Expected , or }") }
            }
        }
    }
}
