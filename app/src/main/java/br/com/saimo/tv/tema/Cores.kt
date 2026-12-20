package br.com.saimo.tv.tema

/**
 * Cores do tema (seção 5 do guia): "#RRGGBB", "#RRGGBBAA", "@nome", "@nome/40"
 * e gradientes. Saem como "#RRGGBBAA" maiúsculo ou [Gradiente].
 * Tradução de saimo-tema/src/cor.ts.
 */
data class Gradiente(val cores: List<String>, val angulo: Double, val tipo: String)

internal object Cores {
    private val HEX = Regex("^#([0-9a-fA-F]{6})([0-9a-fA-F]{2})?$")
    private val REF = Regex("^@([a-zA-Z]+)(?:/(\\d{1,3}))?$")

    fun hex8(c: String): String? = HEX.find(c)?.let { ("#" + it.groupValues[1] + it.groupValues[2].ifEmpty { "FF" }).uppercase() }

    private fun comOpacidade(h: String, pct: Int): String {
        val a = Math.round(h.substring(7, 9).toInt(16) * pct.coerceIn(0, 100) / 100.0).toInt()
        return h.substring(0, 7) + "%02X".format(a)
    }

    /** Devolve String (hex8), Gradiente ou null. */
    fun resolver(valor: Any?, paleta: Map<String, Any?>, visitados: List<String> = emptyList()): Any? {
        when (valor) {
            is String -> {
                hex8(valor)?.let { return it }
                val m = REF.find(valor) ?: return null
                val nome = m.groupValues[1]
                if (nome in visitados || !paleta.containsKey(nome)) return null
                val alvo = resolver(paleta[nome], paleta, visitados + nome) ?: return null
                val pct = m.groupValues[2].ifEmpty { null }?.toInt() ?: return alvo
                return when (alvo) {
                    is String -> comOpacidade(alvo, pct)
                    is Gradiente -> alvo.copy(cores = alvo.cores.map { comOpacidade(it, pct) })
                    else -> null
                }
            }
            is Map<*, *> -> {
                val lista = (valor["gradiente"] as? List<*>) ?: return null
                val cores = lista.map { resolver(it, paleta, visitados) }
                if (cores.size !in 2..4 || cores.any { it !is String }) return null
                val ang = (valor["angulo"] as? Number)?.toDouble()
                return Gradiente(
                    cores.map { it as String },
                    if (ang != null) ((ang % 360) + 360) % 360 else 180.0,
                    if (valor["tipo"] == "radial") "radial" else "linear",
                )
            }
        }
        return null
    }

    fun media(c: Any): String {
        if (c is String) return c
        val g = c as Gradiente
        val somas = IntArray(4)
        for (h in g.cores) for (i in 0 until 4) somas[i] += h.substring(1 + i * 2, 3 + i * 2).toInt(16)
        return "#" + somas.joinToString("") { "%02X".format(Math.round(it.toDouble() / g.cores.size).toInt()) }
    }

    private fun canais(cor: String): IntArray {
        val h = hex8(cor) ?: "#000000FF"
        return intArrayOf(1, 3, 5, 7).map { h.substring(it, it + 2).toInt(16) }.toIntArray()
    }

    fun compor(cima: String, baixo: String): String {
        val c = canais(cima); val b = canais(baixo)
        val a = c[3] / 255.0
        fun mix(x: Int, y: Int) = "%02X".format(Math.round(x * a + y * (1 - a)).toInt())
        return "#" + mix(c[0], b[0]) + mix(c[1], b[1]) + mix(c[2], b[2]) + "FF"
    }

    private fun luminancia(h: String): Double {
        val c = canais(h)
        val l = (0 until 3).map {
            val s = c[it] / 255.0
            if (s <= 0.03928) s / 12.92 else Math.pow((s + 0.055) / 1.055, 2.4)
        }
        return 0.2126 * l[0] + 0.7152 * l[1] + 0.0722 * l[2]
    }

    fun contraste(texto: Any, fundo: Any, base: String = "#000000FF"): Double {
        val fs = compor(media(fundo), compor(base, "#000000FF"))
        val ts = compor(media(texto), fs)
        val l1 = luminancia(ts); val l2 = luminancia(fs)
        return (maxOf(l1, l2) + 0.05) / (minOf(l1, l2) + 0.05)
    }

    fun piorContraste(texto: Any, fundo: Any, base: String = "#000000FF"): Double {
        val fs = if (fundo is Gradiente) fundo.cores else listOf(fundo as String)
        val ts = if (texto is Gradiente) texto.cores else listOf(texto as String)
        var pior = Double.MAX_VALUE
        for (f in fs) for (t in ts) pior = minOf(pior, contraste(t, f, base))
        return pior
    }

    /** "#RRGGBBAA" para o int ARGB do Android. */
    fun argb(h: String): Int {
        val c = canais(h)
        return (c[3] shl 24) or (c[0] shl 16) or (c[1] shl 8) or c[2]
    }
}
