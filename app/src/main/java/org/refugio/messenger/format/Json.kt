package org.refugio.messenger.format

/**
 * Escritor JSON canónico con ORDEN DE CAMPOS fijo (RMP §2) y analizador sobre
 * org.json (acepta cualquier orden). El orden exacto garantiza que los bytes
 * coincidan con la implementación de referencia y los vectores de prueba.
 */
object Json {

    /** Escritor incremental: inserta campos en el orden en que se añaden. */
    class Obj {
        private val sb = StringBuilder()
        private var first = true

        init {
            sb.append('{')
        }

        private fun sep(key: String) {
            if (!first) sb.append(',')
            first = false
            sb.append('"').append(escape(key)).append("\":")
        }

        fun str(key: String, value: String): Obj {
            sep(key)
            sb.append('"').append(escape(value)).append('"')
            return this
        }

        fun int(key: String, value: Long): Obj {
            sep(key)
            sb.append(value)
            return this
        }

        fun bool(key: String, value: Boolean): Obj {
            sep(key)
            sb.append(if (value) "true" else "false")
            return this
        }

        fun obj(key: String, value: Obj): Obj {
            sep(key)
            sb.append(value.render())
            return this
        }

        fun strList(key: String, values: List<String>): Obj {
            sep(key)
            sb.append('[')
            values.forEachIndexed { i, v ->
                if (i > 0) sb.append(',')
                sb.append('"').append(escape(v)).append('"')
            }
            sb.append(']')
            return this
        }

        fun render(): String = sb.toString() + "}"
    }

    fun obj(): Obj = Obj()

    fun escape(s: String): String {
        val out = StringBuilder(s.length + 8)
        for (c in s) {
            when {
                c == '"' -> out.append("\\\"")
                c == '\\' -> out.append("\\\\")
                c == '\n' -> out.append("\\n")
                c == '\r' -> out.append("\\r")
                c == '\t' -> out.append("\\t")
                c < ' ' -> out.append("\\u%04x".format(c.code))
                else -> out.append(c)
            }
        }
        return out.toString()
    }

    /** Analiza JSON (cualquier orden de campos) usando org.json. */
    fun parse(text: String): org.json.JSONObject = org.json.JSONObject(text)
}
