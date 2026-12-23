package br.com.saimo.tv.tema

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.BeforeClass
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * Paridade com o pacote TS `saimo-tema`: os temas de SaimoPlayer/docs/temas/casos/
 * precisam dar a mesma validação e o mesmo tema resolvido (esperado.json) aqui.
 */
class TemaParidadeTest {
    companion object {
        lateinit var contrato: Contrato
        val casos: File = File(System.getenv("SAIMO_PLAYER") ?: "../../SaimoPlayer", "docs/temas/casos")

        @BeforeClass @JvmStatic fun carregar() {
            contrato = Contrato.de(File("src/main/assets/tema/contrato.json").readText())
            Contrato.usar(contrato)
        }

        val CENARIOS = linkedMapOf(
            "tvbox-fraco" to Contexto("tvbox", "inicio", memoriaMb = 1024, android = 28, hoje = "12-20"),
            "tvbox-forte" to Contexto("tvbox", "inicio", memoriaMb = 4096, android = 31, hoje = "12-20"),
            "tvbox-reduzir" to Contexto("tvbox", "inicio", memoriaMb = 4096, android = 31, reduzirMovimento = true, hoje = "12-20"),
            "celular-controle" to Contexto("celular", "controleRemoto", memoriaMb = 6144, android = 34, hoje = "12-20"),
            "celular-player" to Contexto("celular", "player", memoriaMb = 6144, android = 34, hoje = "12-20"),
            "roku" to Contexto("roku", "inicio", hoje = "12-20"),
            "iphone-kids-julho" to Contexto("iphone", "kids", sistema = 26, hoje = "07-01"),
        )

        fun zipar(pasta: File, deflate: Boolean = true): ByteArray {
            val saida = ByteArrayOutputStream()
            ZipOutputStream(saida).use { z ->
                if (!deflate) z.setLevel(0)
                pasta.walkTopDown().filter { it.isFile && it.name != "esperado.json" && it.name != ".DS_Store" }.sortedBy { it.path }.forEach {
                    z.putNextEntry(ZipEntry(it.relativeTo(pasta).invariantSeparatorsPath))
                    z.write(it.readBytes())
                    z.closeEntry()
                }
            }
            return saida.toByteArray()
        }

        private fun cor(c: Any?): Any? = when (c) {
            is Gradiente -> linkedMapOf("gradiente" to c.cores, "angulo" to c.angulo, "tipo" to c.tipo)
            else -> c
        }

        private fun t(v: Any?): String = when (v) {
            null -> "-"; is Double -> Json.numero(v); is Gradiente -> v.cores.joinToString(">"); else -> v.toString()
        }
        private fun Map<*, *>.em(vararg k: String): Any? = k.fold(this as Any?) { o, x -> (o as? Map<*, *>)?.get(x) }
        private fun junta(m: Map<*, *>, vararg k: String) = k.joinToString("/") { t(m.em(*it.split(".").toTypedArray())) }

        private fun botoes(b: Map<*, *>) = junta(b, "cor", "imagem", "icone", "cantos", "tamanho", "espaco", "borda.largura", "borda.cor", "brilho.raio", "rotulo",
            "alinhar", "foco.cor", "foco.icone", "foco.borda.largura", "principal.cor", "principal.imagem", "principal.icone", "principal.tamanho",
            "principal.borda.largura", "principal.borda.cor").replace("/", "|").replace("imagens|", "imagens/")

        /** O mesmo resumo de saimo-tema/src/resumo.ts. */
        fun resumo(r: TemaResolvido): Any? {
            val secoes = (r.layout["secoes"] as Map<*, *>).entries.associate { it.key.toString() to (it.value as Map<*, *>)["modo"].toString() }
            val f = r.foco
            val cr = r.controleRemoto
            val mapa = linkedMapOf(
                "base" to r.base,
                "cores" to r.cores.mapValues { cor(it.value) },
                "fundo" to linkedMapOf("imagem" to r.fundo["imagem"], "video" to r.fundo["video"], "escurecer" to r.fundo["escurecer"], "movimento" to r.fundo["movimento"]),
                "secoes" to secoes,
                "menu" to (r.layout["menu"] as Map<*, *>)["posicao"],
                "medidas" to (r.layout["secoes"] as Map<*, *>).entries.associate { (k, v) ->
                    k.toString() to junta((v as Map<*, *>)["medida"] as Map<*, *>, "personalizada", "razao", "fator", "colunas", "espacoH", "espacoV", "cantos",
                        "circulo", "titulo", "alinharTitulo", "cartao.fundo", "cartao.borda.largura", "cartao.borda.cor", "cartao.preenchimento", "cartao.sombra")
                },
                "fileiras" to (r.layout["fileiras"] as? Map<*, *>)?.let { f ->
                    (f["ordem"] as List<*>).joinToString("+") + "/" + (f["ocultar"] as List<*>).joinToString("+")
                },
                "aoVivo" to r.aoVivo?.let { a ->
                    fun p(x: AoVivoEmPaineis.Painel?) = x?.let { listOf(it.x, it.y, it.w, it.h, t(it.fundo), it.brilho, it.borda.largura, it.borda.cor, it.cantos).joinToString("/") } ?: "-"
                    fun e(x: AoVivoEmPaineis.Estado) = listOf(t(x.fundo), x.texto, x.borda.largura, x.borda.cor).joinToString("/")
                    val g = a.categoria; val k = a.canal
                    linkedMapOf<String, Any?>("ordem" to a.ordem.joinToString("+"), "janela" to a.janela.run { "$x/$y/$w/$h" }) + a.paineis.mapValues { p(it.value) } + linkedMapOf(
                        "categoria" to listOf(e(g.parado), g.altura, g.espaco, g.tamanho, g.cantos, g.alinhar, e(g.atual), e(g.foco)).joinToString("|"),
                        "canal" to listOf(e(k.parado), k.altura, k.espaco, k.tamanho, k.cantos, t(k.logoFundo), k.logoCantos, k.ocultar.joinToString("+"), e(k.atual), e(k.foco)).joinToString("|"),
                        "textos" to listOf(a.titulo, a.secundario, a.destaque, a.titulos, a.contador, a.dicas).joinToString("/"))
                },
                "disposicao" to r.disposicao?.let {
                    junta(it, "lugar", "beirada", "eixo", "flutuante", "alinhamento", "margem", "espacamento", "cantos", "escala", "estilo", "fundo", "borda.largura", "borda.cor")
                },
                "barras" to r.barras.mapValues { (_, b) ->
                    junta(b, "personalizada", "altura", "alturaFoco", "cantos", "trilho", "carregado", "preenchimento", "imagemModo", "borda.largura",
                        "brilho.raio", "brilho.intensidade", "animacao", "marcador.formato", "marcador.tamanho", "marcador.cor", "marcador.girar",
                        "tempo.posicao", "tempo.cor", "tempo.tamanho", "tempo.formato", "espaco.margemLateral", "espaco.margemInferior", "espaco.distanciaTempo",
                        "painel.cor", "painel.cantos", "painel.preenchimento", "ponta.efeito", "ponta.quantidade") + "/" +
                        (b["acompanhantes"] as List<*>).joinToString("+") { a ->
                            listOf("imagem", "tamanho", "ancora", "deslocamentoX", "deslocamentoY", "balancar").joinToString(":") { t((a as Map<*, *>)[it]) }
                        } + "/" + junta(b, "selo.forma", "selo.cor", "selo.pulsar") + "/" + ((b["botoes"] as? Map<String, Any?>)?.let { botoes(it) } ?: "-") + "/" +
                        ((b["pular"] as? Map<String, Any?>)?.let { botoes(it) + "|" + junta(it, "mostrarIcone", "lugar", "margemLateral", "margemVertical", "animacao").replace("/", "|") } ?: "-")
                },
                "elenco" to r.elenco?.let { junta(it, "imagem", "tamanho", "deslocamentoX", "deslocamentoY", "girar", "borda.largura", "borda.cor") },
                "materiais" to r.materiais.mapValues { "${it.value.tipo}/${it.value.modo}" },
                "efeitosFundo" to r.efeitosFundo.map { "${it.efeito}:${it.quantidade}" },
                "efeitosBotao" to r.efeitosBotao.map { "${it.efeito}:${it.gatilho}:${it.botoes.joinToString("+")}" },
                "acumulo" to r.acumulo?.let { "${it.efeito}/${it.em.joinToString("+")}/${Json.numero(it.alturaMax)}/${Json.numero(it.pousar)}/${it.cairAo.joinToString("+")}" },
                "foco" to "${Json.numero(f["escala"] as Double)}/${Json.numero((f["borda"] as Map<*, *>)["largura"] as Double)}/${f["animacao"]}",
                "transicao" to r.animacoes["transicaoTela"],
                "controleRemoto" to "${cr["estilo"]}/${cr["direcional"]}/${cr["tamanhoBotoes"]}/${cr["vibrar"]}",
                "textos" to r.textos,
                "compat" to r.compat,
            )
            return Json.ler(Json.escrever(mapa))
        }
    }

    private fun pastas(): List<File> {
        assumeTrue("sem SaimoPlayer/docs/temas/casos ao lado do projeto", casos.isDirectory)
        return casos.listFiles()!!.filter { it.isDirectory }.sortedBy { it.name }
    }

    @Test fun casosBatemComOTs() {
        val pastas = pastas()
        assertTrue(pastas.size >= 5)
        for (pasta in pastas) {
            val esperado = Json.lerObjeto(File(pasta, "esperado.json").readText())!!
            for (deflate in listOf(true, false)) {
                val v = Validador.validarBytes(zipar(pasta, deflate), contrato)
                val validacao = linkedMapOf("ok" to v.ok, "erros" to v.erros.map { it.codigo }.sorted(), "avisos" to v.avisos.map { it.codigo }.sorted())
                assertEquals("validação de ${pasta.name}: ${v.erros}", esperado["validacao"], Json.ler(Json.escrever(validacao)))
            }
            val tema = Validador.validarBytes(zipar(pasta), contrato).tema
            val resolvidos = esperado["resolvido"].obj()!!
            for ((nome, ctx) in CENARIOS) {
                assertEquals("${pasta.name} em $nome", resolvidos[nome], resumo(Resolvedor.resolver(tema, ctx, contrato)))
            }
        }
    }

    @Test fun zipSlipERecusado() {
        val saida = ByteArrayOutputStream()
        ZipOutputStream(saida).use { it.putNextEntry(ZipEntry("../fora.txt")); it.write(1); it.closeEntry() }
        val v = Validador.validarBytes(saida.toByteArray(), contrato)
        assertEquals("ZIP_CAMINHO", v.erros.single().codigo)
    }

    @Test fun naoZipERecusado() {
        assertEquals("ZIP_INVALIDO", Validador.validarBytes("oi".toByteArray(), contrato).erros.single().codigo)
    }

    @Test fun textoProtegidoNuncaChegaAoApp() {
        val r = Resolvedor.resolver(mapOf("textos" to mapOf("conta.senha" to "x", "menu.filmes" to "Cinema", "connect.permitir" to "Sim")),
            Contexto("tvbox"), contrato)
        assertEquals(mapOf("menu.filmes" to "Cinema"), r.textos)
    }

    @Test fun fonteDoCasoTemAcentos() {
        val f = File(casos, "natal-azul/fontes/natal.ttf")
        assumeTrue(f.exists())
        assertEquals("", Midia.faltandoNaFonte(f.readBytes()))
    }
}
