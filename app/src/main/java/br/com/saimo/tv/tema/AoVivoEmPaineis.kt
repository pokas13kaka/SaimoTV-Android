package br.com.saimo.tv.tema

import kotlin.math.floor

/**
 * A tela Ao vivo montada em painéis (`layout.aoVivo`, seção 9.11 do guia).
 * Porte de saimo-tema/src/aovivo.ts: retângulos numa tela de 1920×1080, os mesmos em
 * todos os apps; o teste de paridade confere.
 */
class AoVivoEmPaineis(
    val ordem: List<String>, val paineis: Map<String, Painel?>, val janela: Janela, val categoria: Categoria, val canal: Canal,
    val titulo: String, val secundario: String, val destaque: String,
    val titulos: Boolean, val contador: Boolean, val dicas: Boolean,
) {
    data class Borda(val largura: Int, val cor: String)
    data class Painel(val x: Int, val y: Int, val w: Int, val h: Int, val fundo: Any, val brilho: Int, val borda: Borda, val cantos: Int)
    /** Onde a imagem (16:9) fica dentro do painel "video", livre da borda e dos cantos. */
    data class Janela(val x: Int, val y: Int, val w: Int, val h: Int)
    data class Estado(val fundo: Any, val texto: String, val borda: Borda)
    class Categoria(val parado: Estado, val altura: Int, val espaco: Int, val tamanho: Int, val cantos: Int, val alinhar: String, val atual: Estado, val foco: Estado)
    class Canal(val parado: Estado, val altura: Int, val espaco: Int, val tamanho: Int, val cantos: Int, val logoFundo: Any, val logoCantos: Int,
        val ocultar: List<String>, val atual: Estado, val foco: Estado)

    companion object {
        private val COLUNAS = listOf("menu", "categorias", "canais", "video")
        private val PARTES = listOf("numero", "logo", "programa", "progresso", "grupo")
        private val LARGURA = mapOf("menu" to Triple(3.0, 20.0, 5.0), "categorias" to Triple(10.0, 32.0, 18.0), "canais" to Triple(20.0, 55.0, 34.0))

        private fun corta(v: Any?, min: Double, max: Double, padrao: Double) = v.num()?.coerceIn(min, max) ?: padrao
        private fun int(n: Double) = floor(n + 0.5).toInt()
        private fun lisa(v: Any) = Disposicao.lisa(v)

        internal fun resolver(bruto: Any?, cor: (Any?, String) -> Any): AoVivoEmPaineis? {
            val v = bruto.obj()?.takeIf { it["formato"] == "paineis" } ?: return null
            fun borda(b: Any?, larg: Double, c: String): Borda {
                val o = b.obj().orEmpty()
                return Borda(int(corta(o["largura"], 0.0, 6.0, larg) * 2), lisa(cor(o["cor"], c)))
            }
            fun estado(e: Any?, fundo: String, texto: String, larg: Double, corBorda: String, pai: Estado? = null): Estado {
                val o = e.obj().orEmpty()
                return Estado(
                    if ("fundo" !in o && pai != null) pai.fundo else cor(o["fundo"], fundo),
                    if ("texto" !in o && pai != null) pai.texto else lisa(cor(o["texto"], texto)),
                    if ("borda" !in o && pai != null) pai.borda else borda(o["borda"], larg, corBorda))
            }

            val ordem = (v["ordem"].lista() ?: COLUNAS).filterIsInstance<String>().filter { it in COLUNAS }.distinct().toMutableList()
            for (c in listOf("canais", "video")) if (c !in ordem) ordem += c
            val margem = int(corta(v["margem"], 0.0, 48.0, 10.0) * 2); val espaco = int(corta(v["espaco"], 0.0, 32.0, 8.0) * 2)
            val larg = v["larguras"].obj().orEmpty()
            val util = 1920 - margem * 2 - espaco * (ordem.size - 1)
            val w = LinkedHashMap<String, Int>()
            for (c in ordem) LARGURA[c]?.let { (min, max, padrao) -> w[c] = int(corta(larg[c], min, max, padrao) * 19.2) }
            var fixas = w.values.sum()
            val teto = util - 576
            if (fixas > teto) {
                for (c in w.keys.toList()) w[c] = floor(w.getValue(c).toDouble() * teto / fixas).toInt()
                fixas = w.values.sum()
            }
            w["video"] = util - fixas

            val base = v["painel"].obj().orEmpty(); val proprios = v["paineis"].obj().orEmpty()
            fun caixa(nome: String, x: Int, y: Int, larg: Int, alt: Int): Painel {
                val o = base + proprios[nome].obj().orEmpty()
                return Painel(x, y, larg, alt, cor(o["fundo"], "@superficie"), int(corta(o["brilho"], 0.0, 100.0, 0.0)),
                    borda(o["borda"], 1.0, "@borda"), int(corta(o["cantos"], 0.0, 40.0, 14.0) * 2))
            }
            val paineis = linkedMapOf<String, Painel?>("menu" to null, "categorias" to null, "canais" to null, "video" to null, "programa" to null)
            val alto = 1080 - margem * 2
            var x = margem
            for (c in ordem) {
                val lc = w.getValue(c)
                if (c != "video") paineis[c] = caixa(c, x, margem, lc, alto)
                else {
                    var hv = v["alturaVideo"].num()?.let { int(corta(it, 25.0, 100.0, 50.0) * alto / 100) } ?: int(lc * 9 / 16.0)
                    if (v["programa"] == "oculto") {
                        paineis["video"] = caixa("video", x, margem, lc, minOf(hv, alto))
                    } else {
                        hv = minOf(hv, alto - espaco - 230)
                        val hp = alto - espaco - hv; val cima = v["programa"] == "em-cima"
                        paineis["video"] = caixa("video", x, if (cima) margem + hp + espaco else margem, lc, hv)
                        paineis["programa"] = caixa("programa", x, if (cima) margem else margem + hv + espaco, lc, hp)
                    }
                }
                x += lc + espaco
            }

            val pv = paineis.getValue("video")!!; val dentro = maxOf(pv.borda.largura, int(pv.cantos * 0.3))
            val jw = minOf(pv.w - dentro * 2, floor((pv.h - dentro * 2) * 16 / 9.0).toInt()); val jh = floor(jw * 9 / 16.0).toInt()
            val janela = Janela(pv.x + (pv.w - jw) / 2, pv.y + (pv.h - jh) / 2, jw, jh)

            val cat = v["categoria"].obj().orEmpty(); val can = v["canal"].obj().orEmpty(); val logo = can["logo"].obj().orEmpty(); val tx = v["textos"].obj().orEmpty()
            val catBase = estado(cat, "@texto/8", "@texto", 0.0, "@borda"); val canBase = estado(can, "@texto/0", "@texto", 0.0, "@borda")
            val altCat = int(corta(cat["altura"], 20.0, 60.0, 30.0) * 2); val altCan = int(corta(can["altura"], 40.0, 120.0, 62.0) * 2)
            val ocultar = can["ocultar"].lista().orEmpty()
            return AoVivoEmPaineis(ordem, paineis, janela,
                Categoria(catBase, altCat, int(corta(cat["espaco"], 0.0, 20.0, 6.0) * 2), int(corta(cat["tamanho"], 10.0, 24.0, 14.0) * 2),
                    int(minOf(corta(cat["cantos"], 0.0, 40.0, 15.0) * 2, altCat / 2.0)), (cat["alinhar"] as? String)?.takeIf { it in listOf("inicio", "centro", "fim") } ?: "inicio",
                    estado(cat["atual"], "@primaria/18", "@primaria", 0.0, "@borda", catBase.takeIf { "atual" in cat }), estado(cat["foco"], "@texto/16", "@texto", 2.0, "@foco")),
                Canal(canBase, altCan, int(corta(can["espaco"], 0.0, 20.0, 3.0) * 2), int(corta(can["tamanho"], 12.0, 28.0, 18.0) * 2),
                    int(minOf(corta(can["cantos"], 0.0, 40.0, 12.0) * 2, altCan / 2.0)), cor(logo["fundo"], "@texto/8"), int(corta(logo["cantos"], 0.0, 40.0, 9.0) * 2),
                    PARTES.filter { it in ocultar }, estado(can["atual"], "@texto/8", "@texto", 0.0, "@borda", canBase.takeIf { "atual" in can }),
                    estado(can["foco"], "@texto/16", "@texto", 2.0, "@foco")),
                lisa(cor(tx["titulo"], "@texto")), lisa(cor(tx["secundario"], "@textoSecundario")), lisa(cor(tx["destaque"], "@primaria")),
                v["titulos"] != false, v["contador"] != false, v["dicas"] != false)
        }
    }
}
