package br.com.saimo.tv.tema

import android.widget.TextView

/**
 * Textos do tema (seção 6 do guia). As telas do Saimo ainda mostram textos
 * prontos (strings.xml ou direto no código); aqui, quem mostra o texto padrão
 * de uma chave do catálogo passa a mostrar o do tema. Textos com marcadores
 * ("{n} resultados") são reconhecidos por padrão e o valor é levado junto.
 *
 * Duas chaves com o mesmo texto padrão mudam juntas — o catálogo não diz qual
 * das duas a tela está mostrando.
 */
class Textos private constructor(private val exatos: Map<String, String>, private val modelos: List<Pair<Regex, String>>, private val padroes: Map<String, List<String>>) {

    /** Troca o texto da vista se ele for o padrão de uma chave que o tema mudou. */
    fun aplicar(v: TextView) {
        if (exatos.isEmpty() && modelos.isEmpty()) return
        val t = v.text?.toString() ?: return
        if (t.isEmpty()) return
        exatos[t]?.let { if (it != t) v.text = it; return }
        for ((re, troca) in modelos) {
            val m = re.matchEntire(t) ?: continue
            var novo = troca
            for ((i, nome) in nomes(re).withIndex()) novo = novo.replace(nome, m.groupValues[i + 1])
            if (novo != t) v.text = novo
            return
        }
        v.hint?.toString()?.let { h -> exatos[h]?.let { v.hint = it } }
    }

    /** O texto é o padrão (ou o do tema) de alguma das chaves? */
    fun ehUm(texto: String, chaves: List<String>): Boolean = chaves.any { k -> padroes[k]?.contains(texto) == true }

    private val cacheNomes = HashMap<Regex, List<String>>()
    private fun nomes(re: Regex) = cacheNomes[re].orEmpty()

    companion object {
        private val MARCADOR = Regex("\\{[a-zA-Z0-9]+\\}")
        private val cache = java.util.WeakHashMap<TemaResolvido, Textos>()

        fun de(r: TemaResolvido, contrato: Contrato): Textos = synchronized(cache) {
            cache.getOrPut(r) { montar(r, contrato) }
        }

        private fun formas(v: Any?): List<String> = when (v) {
            is String -> listOf(v)
            is Map<*, *> -> listOfNotNull(v["um"] as? String, v["outros"] as? String)
            else -> emptyList()
        }

        private fun montar(r: TemaResolvido, contrato: Contrato): Textos {
            val exatos = HashMap<String, String>()
            val modelos = mutableListOf<Pair<Regex, String>>()
            val nomesPorModelo = HashMap<Regex, List<String>>()
            val padroes = HashMap<String, List<String>>()
            for ((chave, cat) in contrato.textos) padroes[chave] = formas(cat.padrao)
            for ((chave, valor) in r.textos) {
                val cat = contrato.textos[chave] ?: continue
                val de = formas(cat.padrao); val para = formas(valor)
                padroes[chave] = de + para
                for ((i, origem) in de.withIndex()) {
                    val destino = para.getOrElse(i) { para.lastOrNull() } ?: continue
                    val marcas = MARCADOR.findAll(origem).map { it.value }.toList()
                    if (marcas.isEmpty()) { exatos[origem] = destino; continue }
                    val partes = MARCADOR.split(origem).map { Regex.escape(it) }
                    val re = Regex(partes.joinToString("(.+?)"))
                    modelos += re to destino
                    nomesPorModelo[re] = marcas
                }
            }
            return Textos(exatos, modelos, padroes).also { it.cacheNomes.putAll(nomesPorModelo) }
        }
    }
}
