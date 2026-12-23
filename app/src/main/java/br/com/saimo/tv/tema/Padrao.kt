package br.com.saimo.tv.tema

/**
 * Tema padrão do Saimo e o que cada aparelho aceita (seções 2.2, 16 e 17 do guia).
 * Tradução de saimo-tema/src/padrao.ts — os dois precisam dar o mesmo resultado
 * (testes de paridade com docs/temas/casos/).
 */
internal object Padrao {
    private val ESCURO = linkedMapOf<String, Any?>(
        "primaria" to "#4FE3D0", "primariaTexto" to "#0B0E14", "secundaria" to "#A78BFA",
        "fundo" to "#0B0E14", "superficie" to "#0B0E14D9", "superficieAlta" to "#FFFFFF14",
        "texto" to "#FFFFFF", "textoSecundario" to "#A8B4C0", "textoDesativado" to "#FFFFFF66",
        "borda" to "@primaria/40", "foco" to "@primaria", "selecao" to "@primaria/20",
        "sucesso" to "#22C55E", "aviso" to "#F59E0B", "erro" to "#EF4444", "aoVivo" to "#FF4D4F",
        "progresso" to "@primaria", "progressoFundo" to "#FFFFFF33", "sobreposicao" to "#000000B3", "estrela" to "#FACC15",
    )

    val PALETAS: Map<String, Map<String, Any?>> = mapOf(
        "escuro" to ESCURO,
        "amoled" to ESCURO + mapOf("fundo" to "#000000", "superficie" to "#0A0A0A", "superficieAlta" to "#161616"),
        "claro" to ESCURO + mapOf(
            "primaria" to "#0E7C70", "primariaTexto" to "#FFFFFF", "fundo" to "#F5F7FA", "superficie" to "#FFFFFF",
            "superficieAlta" to "#E8EDF2", "texto" to "#0B0E14", "textoSecundario" to "#475569", "textoDesativado" to "#94A3B8",
            "borda" to "#0B0E1426", "selecao" to "#0E7C7026", "sobreposicao" to "#0B0E1499", "progressoFundo" to "#0B0E1426",
        ),
        "alto-contraste" to ESCURO + mapOf(
            "primaria" to "#FFE600", "primariaTexto" to "#000000", "fundo" to "#000000", "superficie" to "#000000",
            "superficieAlta" to "#1A1A1A", "texto" to "#FFFFFF", "textoSecundario" to "#FFFFFF", "borda" to "#FFFFFF", "foco" to "#FFE600",
        ),
    )

    private fun estilo(fonte: String, tamanho: Int, peso: Int) =
        linkedMapOf<String, Any?>("fonte" to fonte, "tamanho" to tamanho.toDouble(), "peso" to peso.toDouble())

    val ESTILOS: Map<String, Map<String, Any?>> = linkedMapOf(
        "tituloGrande" to estilo("titulo", 34, 700), "titulo" to estilo("titulo", 24, 700),
        "subtitulo" to estilo("texto", 18, 600), "corpo" to estilo("texto", 15, 400),
        "legenda" to estilo("texto", 12, 400), "botao" to estilo("texto", 15, 600), "cartao" to estilo("texto", 13, 500),
    )
    val FONTES = linkedMapOf<String, Any?>("titulo" to "embutida:inter", "texto" to "embutida:inter")

    val FUNDO = linkedMapOf<String, Any?>("cor" to "@fundo", "ajuste" to "cobrir", "posicao" to "centro",
        "desfoque" to 0.0, "escurecer" to 0.0, "movimento" to "nenhum")

    private fun secao(vararg p: Pair<String, Any?>) = linkedMapOf(*p)
    val LAYOUT = linkedMapOf<String, Any?>(
        "formaPadrao" to linkedMapOf("cantos" to 12.0, "borda" to linkedMapOf("largura" to 0.0, "cor" to "@borda"), "sombra" to "leve", "espacamento" to 12.0),
        "secoes" to linkedMapOf<String, Any?>(
            "aoVivo" to secao("modo" to "lista", "formato" to "paisagem"),
            "filmes" to secao("modo" to "cartoes", "formato" to "poster", "tamanho" to "medio"),
            "series" to secao("modo" to "cartoes", "formato" to "poster", "tamanho" to "medio"),
            "radios" to secao("modo" to "cartoes", "formato" to "quadrado", "tamanho" to "pequeno"),
            "eventos" to secao("modo" to "cartoes", "formato" to "paisagem", "tamanho" to "medio"),
            "busca" to secao("modo" to "cartoes", "formato" to "poster", "tamanho" to "pequeno"),
            "favoritos" to secao("modo" to "cartoes", "formato" to "poster", "tamanho" to "medio"),
        ),
        "menu" to linkedMapOf("posicao" to "lateral", "estilo" to "icones-e-texto", "recolhido" to true),
        "densidade" to "confortavel",
    )
    val FOCO = linkedMapOf<String, Any?>("escala" to 1.06, "borda" to linkedMapOf("largura" to 2.0, "cor" to "@foco"),
        "brilho" to linkedMapOf("cor" to "@primaria", "raio" to 0.0, "intensidade" to 0.0), "animacao" to "nenhuma", "elevar" to true)
    val BARRAS = linkedMapOf<String, Any?>(
        "padrao" to linkedMapOf("altura" to 6.0, "cantos" to "redondo", "trilho" to "@progressoFundo", "carregado" to "#FFFFFF33",
            "preenchimento" to "@progresso", "animacao" to "nenhuma",
            "marcador" to linkedMapOf("formato" to "circulo", "tamanho" to 14.0, "cor" to "#FFFFFF"),
            "tempo" to linkedMapOf("posicao" to "abaixo", "cor" to "@textoSecundario", "tamanho" to 12.0, "formato" to "relogio", "fonte" to "texto")),
        "aoVivo" to linkedMapOf("selo" to linkedMapOf("forma" to "pilula", "cor" to "#E53935", "pulsar" to false)),
    )
    val ANIMACOES = linkedMapOf<String, Any?>("velocidade" to 1.0, "transicaoTela" to "esmaecer", "entradaCartoes" to "nenhuma", "curva" to "suave")
    val SONS = linkedMapOf<String, Any?>("volume" to 0.5)
    val CONTROLE = linkedMapOf<String, Any?>("estilo" to "redondo", "tamanhoBotoes" to "medio", "direcional" to "anel",
        "material" to "liso", "vibrar" to true, "mostrarTeclado" to true)
}

/** Como o app está rodando agora (igual ao `Contexto` do TS). */
data class Contexto(
    val app: String,
    val tela: String = "inicio",
    val memoriaMb: Int? = null,
    val android: Int? = null,
    val sistema: Int? = null,
    val anoTv: Int? = null,
    val rokuEntrada: Boolean = false,
    val fraco: Boolean = false,
    val reduzirMovimento: Boolean = false,
    val altoContraste: Boolean = false,
    val idioma: String? = null,
    val hoje: String? = null,
    val tablet: Boolean = false,
) {
    fun ehFraco() = fraco || (memoriaMb != null && memoriaMb < 2048 && app != "roku")

    fun grupos(): List<String> {
        val g = mutableListOf<String>()
        if (app in setOf("tvbox", "celular", "fireos")) g += "android"
        if (app in setOf("iphone", "ipad", "mac")) g += "apple"
        if (app in setOf("site", "samsung", "lg")) g += "web"
        when {
            app in setOf("tvbox", "fireos", "vega", "roku", "samsung", "lg") -> g += "tv"
            app == "ipad" || (app == "celular" && tablet) -> g += "tablet"
            app == "celular" || app == "iphone" -> g += "celular"
            else -> g += "computador"
        }
        g += if (app == "ipad") "iphone" else app
        if (ehFraco()) g += "fraco"
        return g
    }

    fun capacidades(): Capacidades {
        val mem = memoriaMb ?: 4096
        val tvAntiga = (app == "samsung" || app == "lg") && (anoTv ?: 2022) < 2020
        val vidro = when (app) {
            "iphone", "ipad", "mac" -> if ((sistema ?: 26) >= 26) "apple" else "real"
            "tvbox", "celular", "fireos" -> if ((android ?: 31) >= 31) "real" else "simulado"
            "site" -> "real"
            "samsung", "lg" -> if ((anoTv ?: 2022) >= 2021) "real" else "simulado"
            else -> "simulado"
        }
        val video = when {
            app in setOf("celular", "iphone", "ipad", "mac", "site", "windows", "linux") -> "sempre"
            app in setOf("tvbox", "fireos", "samsung", "lg") && mem >= 2048 -> "inicio"
            else -> "nunca"
        }
        val max = when (app) {
            "tvbox", "fireos" -> if (mem <= 2048) 60 else 100
            "vega" -> 60
            "samsung", "lg" -> if (tvAntiga) 30 else 60
            "roku" -> if (rokuEntrada) 8 else 15
            else -> 120
        }
        return Capacidades(
            vidro = vidro, videoFundo = video, maxParticulas = max,
            efeitosBotao = app != "roku", fatorParticulas = if (tvAntiga) 0.5 else 1.0,
            brilhoParticula = !tvAntiga && app != "roku", transicoes = app !in setOf("windows", "linux", "roku"),
            focoAnimado = app != "roku", sombra = app != "roku", gradienteAoVivo = app != "roku",
            movimentoReto = app == "roku", barraRica = app != "roku",
        )
    }
}

data class Capacidades(
    val vidro: String,
    val videoFundo: String,
    val maxParticulas: Int,
    val efeitosBotao: Boolean,
    val fatorParticulas: Double,
    val brilhoParticula: Boolean,
    val transicoes: Boolean,
    val focoAnimado: Boolean,
    val sombra: Boolean,
    val gradienteAoVivo: Boolean,
    val movimentoReto: Boolean,
    val barraRica: Boolean,
)
