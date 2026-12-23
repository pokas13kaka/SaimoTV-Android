package br.com.saimo.tv.tema

import android.content.Context
import java.text.Normalizer

/**
 * Ordem das fileiras do Início e do On Demand (seção 9.9 do guia).
 * Porte de saimo-tema/src/fileiras.ts: a regra que tira o grupo do título é a mesma em todos os apps.
 */
object Fileiras {
    private val GRUPOS = listOf("continuar", "favoritos", "aoVivo", "categorias", "filtros", "explorar", "colecoes", "emAlta",
        "lancamentos", "filmes", "series", "animes", "doramas", "novelas", "kids", "generos")
    private val PRONTAS = mapOf(
        "tipo" to listOf("continuar", "favoritos", "aoVivo", "categorias", "filmes", "series", "animes", "doramas", "novelas", "kids", "emAlta", "lancamentos", "colecoes", "generos"),
        "genero" to listOf("continuar", "favoritos", "categorias", "generos", "emAlta", "lancamentos", "filmes", "series", "animes", "doramas", "novelas", "kids", "colecoes"),
        "novidades" to listOf("continuar", "lancamentos", "emAlta", "favoritos", "aoVivo", "categorias"),
    )
    private val ACENTOS = Regex("[\\u0300-\\u036f]")
    private fun normal(s: String) = Normalizer.normalize(s, Normalizer.Form.NFD).replace(ACENTOS, "").lowercase().trim()

    fun grupo(titulo: String): String {
        val t = normal(titulo)
        fun comeca(vararg p: String) = p.any { t.startsWith(it) }
        return when {
            comeca("continu") -> "continuar"
            "favorit" in t || comeca("minha lista") -> "favoritos"
            comeca("ao vivo", "canais") -> "aoVivo"
            comeca("categoria") -> "categorias"
            comeca("filtr") -> "filtros"
            comeca("explorar") -> "explorar"
            comeca("colec") -> "colecoes"
            "em alta" in t || "popular" in t || comeca("top ") -> "emAlta"
            "lancamento" in t || "novos" in t || "novas" in t -> "lancamentos"
            comeca("anime") -> "animes"
            comeca("dorama") -> "doramas"
            comeca("novela", "novelinha") -> "novelas"
            comeca("kids", "infantil") -> "kids"
            t == "filmes" -> "filmes"
            t == "series" -> "series"
            else -> "generos"
        }
    }

    internal fun resolver(v: Any?): Map<String, Any?>? {
        val o = v.obj() ?: return null
        fun textos(x: Any?) = x.lista().orEmpty().filterIsInstance<String>().filter { it.isNotBlank() && it.length <= 60 }.take(40)
            .map { if (it in GRUPOS) it else normal(it) }
        val escrita = textos(o["ordem"])
        val ordem = escrita + PRONTAS[o["organizar"]].orEmpty().filter { it !in escrita }
        // Categorias e filtros são o caminho para o acervo inteiro: ficam sempre.
        val ocultar = textos(o["ocultar"]).filter { (if (it in GRUPOS) it else grupo(it)) !in setOf("categorias", "filtros", "explorar") }
        return if (ordem.isEmpty() && ocultar.isEmpty()) null else linkedMapOf("ordem" to ordem, "ocultar" to ocultar)
    }

    /** "terror" vale para "Terror" e para "Filmes de terror". */
    private fun eh(t: String, nome: Any?) = t == nome || t.endsWith(" de $nome")

    internal fun <T> ordenar(lista: List<T>, regra: Map<String, Any?>?, titulo: (T) -> String): List<T> {
        val ordem = regra?.get("ordem").lista().orEmpty()
        val ocultar = regra?.get("ocultar").lista().orEmpty()
        if (ordem.isEmpty() && ocultar.isEmpty()) return lista
        fun lugar(t: String): Int {
            val n = normal(t)
            ordem.indexOfFirst { eh(n, it) }.takeIf { it >= 0 }?.let { return it }
            val g = grupo(t)
            return ordem.indexOf(g).takeIf { it >= 0 } ?: if (g == "filtros") -1 else ordem.size
        }
        // sortedBy é estável: quem empata fica na ordem de sempre.
        return lista.filter { val t = titulo(it); val n = normal(t); ocultar.none { o -> eh(n, o) } && grupo(t) !in ocultar }.sortedBy { lugar(titulo(it)) }
    }

    /** As fileiras na ordem do tema em uso. */
    fun <T> doTema(c: Context, lista: List<T>, titulo: (T) -> String): List<T> =
        ordenar(lista, Temas.resolvido(c, "inicio")?.layout?.get("fileiras").obj(), titulo)
}
