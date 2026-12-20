package br.com.saimo.tv.tema

/**
 * O contrato dos temas, gerado de SaimoPlayer/docs/temas.md por
 * scripts/temas/gerar_contrato.py e copiado para assets/tema/contrato.json:
 * esquema JSON, catálogo de textos (com o id Android de cada um), textos
 * protegidos e catálogo de ícones.
 */
class Contrato private constructor(
    val esquema: Map<String, Any?>,
    val protegidos: List<String>,
    /** chave → texto do catálogo */
    val textos: Map<String, Texto>,
    val icones: Map<String, String?>,
) {
    data class Texto(val max: Int, val marcadores: List<String>, val protegido: Boolean, val padrao: Any?, val android: String?)

    fun ehProtegido(chave: String): Boolean =
        textos[chave]?.protegido == true || protegidos.any { chave == it || chave.startsWith(it) }

    companion object {
        @Volatile private var carregado: Contrato? = null

        fun de(texto: String): Contrato {
            val raiz = Json.lerObjeto(texto) ?: error("contrato inválido")
            val textos = LinkedHashMap<String, Texto>()
            for ((k, v) in raiz["textos"].obj().orEmpty()) {
                val l = v.lista() ?: continue
                textos[k] = Texto(
                    max = l[0].num()?.toInt() ?: 40,
                    marcadores = l[1].lista().orEmpty().mapNotNull { it.texto() },
                    protegido = l[2].num() == 1.0,
                    padrao = l[3],
                    android = l.getOrNull(4).texto(),
                )
            }
            return Contrato(
                esquema = raiz["esquema"].obj().orEmpty(),
                protegidos = raiz["protegidos"].lista().orEmpty().mapNotNull { it.texto() },
                textos = textos,
                icones = raiz["icones"].obj().orEmpty().mapValues { it.value.texto() },
            )
        }

        /** O do app (assets). */
        fun doApp(context: android.content.Context): Contrato = carregado ?: synchronized(this) {
            carregado ?: de(context.assets.open("tema/contrato.json").bufferedReader().use { it.readText() }).also { carregado = it }
        }

        /** Para testes e para quem já carregou de outro lugar. */
        fun usar(c: Contrato) { carregado = c }
        fun atual(): Contrato? = carregado
    }
}
