package br.com.saimo.tv.tema

import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener

/**
 * JSON como árvore Kotlin simples: Map (ordem preservada), List, String,
 * Double (todo número), Boolean e null. É o mesmo modelo do pacote TS
 * `saimo-tema`, o que deixa o resolvedor uma tradução direta dele.
 */
internal object Json {
    fun ler(texto: String): Any? = converter(JSONTokener(texto.removePrefix("\uFEFF")).nextValue().also {
        // JSONTokener aceita lixo depois do valor; o JSON.parse do TS não.
    })

    fun lerObjeto(texto: String): Map<String, Any?>? = ler(texto) as? Map<String, Any?>

    private fun converter(v: Any?): Any? = when (v) {
        null, JSONObject.NULL -> null
        is JSONObject -> {
            val m = LinkedHashMap<String, Any?>()
            for (k in v.keys()) m[k] = converter(v.opt(k))
            m
        }
        is JSONArray -> List(v.length()) { converter(v.opt(it)) }
        is Number -> v.toDouble()
        is Boolean, is String -> v
        else -> v.toString()
    }

    fun escrever(v: Any?): String = when (v) {
        null -> "null"
        is String -> JSONObject.quote(v)
        is Boolean -> v.toString()
        is Number -> numero(v.toDouble())
        is Map<*, *> -> v.entries.joinToString(",", "{", "}") { (k, x) -> JSONObject.quote(k.toString()) + ":" + escrever(x) }
        is List<*> -> v.joinToString(",", "[", "]") { escrever(it) }
        else -> JSONObject.quote(v.toString())
    }

    /** Número como o JavaScript escreve: 3 e não 3.0. */
    fun numero(d: Double): String =
        if (d == Math.floor(d) && !d.isInfinite() && Math.abs(d) < 1e15) d.toLong().toString() else d.toString()
}

@Suppress("UNCHECKED_CAST")
internal fun Any?.obj(): Map<String, Any?>? = this as? Map<String, Any?>
internal fun Any?.lista(): List<Any?>? = this as? List<Any?>
internal fun Any?.num(): Double? = (this as? Number)?.toDouble()?.takeIf { it.isFinite() }
internal fun Any?.texto(): String? = this as? String
