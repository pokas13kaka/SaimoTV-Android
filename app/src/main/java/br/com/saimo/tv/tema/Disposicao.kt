package br.com.saimo.tv.tema

/**
 * Lugar do menu, medidas das grades e barras de progresso já calculados.
 * Porte de saimo-tema/src/layout.ts e de `resolverBarra` (resolver.ts): os
 * números precisam ser os mesmos, o teste de paridade confere.
 */
internal object Disposicao {
    private val LUGARES = listOf("topo", "baixo", "esquerda", "direita", "canto-cima-esquerda", "canto-cima-direita",
        "canto-baixo-esquerda", "canto-baixo-direita")
    private val RAZAO = mapOf("poster" to 2.0 / 3, "paisagem" to 16.0 / 9, "quadrado" to 1.0, "circulo" to 1.0)
    private val LARGURA = mapOf("poster" to 136.0, "paisagem" to 220.0, "quadrado" to 136.0, "circulo" to 136.0)
    private val MEXE = listOf("formato", "proporcao", "tamanho", "largura", "colunas", "espacamento", "espacamentoLinhas",
        "cantos", "mostrarTitulo", "alinharTitulo", "cartao")

    private fun corta(v: Any?, min: Double, max: Double, padrao: Double) = v.num()?.coerceIn(min, max) ?: padrao
    private fun um(v: Any?, opcoes: Collection<String>, padrao: String) = (v as? String)?.takeIf { it in opcoes } ?: padrao
    private fun casas(n: Double) = Math.round(n * 1000) / 1000.0
    fun lisa(v: Any?, padrao: String = "#FFFFFFFF"): String = when (v) { is String -> v; is Gradiente -> v.cores.first(); else -> padrao }

    fun menu(menu: Map<String, Any?>, tv: Boolean, gradiente: Boolean, cor: (Any?, String) -> Any): Map<String, Any?>? {
        val lugar = (menu["lugar"] as? String)?.takeIf { it in LUGARES } ?: return null
        val canto = lugar.startsWith("canto")
        val eixo = when (lugar) {
            "topo", "baixo" -> "horizontal"
            "esquerda", "direita" -> "vertical"
            else -> um(menu["direcao"], listOf("horizontal", "vertical"), "vertical")
        }
        val partes = lugar.split("-") // canto, cima|baixo, esquerda|direita
        val beirada = when { !canto -> lugar; eixo == "horizontal" -> if (partes[1] == "cima") "topo" else "baixo"; else -> partes[2] }
        val doCanto = canto && (if (eixo == "horizontal") partes[2] == "esquerda" else partes[1] == "cima")
        val flutuante = canto || menu["flutuante"] == true
        val borda = menu["borda"].obj().orEmpty()
        val margem = corta(menu["margem"], 0.0, 64.0, if (flutuante) 16.0 else 0.0)
        val fundo = menu["fundo"]?.let { cor(it, "@superficie") }
        return linkedMapOf(
            "lugar" to lugar, "beirada" to beirada, "eixo" to eixo, "flutuante" to flutuante,
            "alinhamento" to if (canto) (if (doCanto) "inicio" else "fim") else um(menu["alinhamento"], listOf("inicio", "centro", "fim"), if (lugar == "topo" || lugar == "baixo") "centro" else "inicio"),
            "margem" to if (tv && flutuante) maxOf(margem, 12.0) else margem,
            "espacamento" to corta(menu["espacamento"], 0.0, 32.0, 4.0),
            "cantos" to corta(menu["cantos"], 0.0, 40.0, if (flutuante) 24.0 else 0.0),
            "escala" to when (menu["tamanho"]) { "pequeno" -> 0.85; "grande" -> 1.25; else -> 1.0 },
            "estilo" to um(menu["estilo"], listOf("icones", "texto", "icones-e-texto"), "icones-e-texto"),
            "fundo" to if (fundo != null && !gradiente) lisa(fundo) else fundo,
            "borda" to linkedMapOf("largura" to corta(borda["largura"], 0.0, 4.0, 0.0), "cor" to lisa(cor(borda["cor"], "@borda"))),
        )
    }

    fun medida(s: Map<String, Any?>, escrito: Any?, maxColunas: Double, sombra: Boolean, gradiente: Boolean, cor: (Any?, String) -> Any): Map<String, Any?> {
        val formato = um(s["formato"], listOf("poster", "paisagem", "quadrado", "circulo"), "poster")
        val c = s["cartao"].obj().orEmpty()
        val borda = c["borda"].obj().orEmpty()
        val k = when (s["tamanho"]) { "pequeno" -> 0.75; "grande" -> 1.3; else -> 1.0 }
        val largura = corta(s["largura"], 80.0, 480.0, LARGURA.getValue(formato) * k)
        fun talvez(v: Any?, min: Double, max: Double) = v.num()?.coerceIn(min, max)
        val fundo = c["fundo"]?.let { cor(it, "@superficie") }
        return linkedMapOf(
            "personalizada" to (escrito.obj()?.keys?.any { it in MEXE } == true),
            "razao" to casas(corta(s["proporcao"], 0.4, 3.0, RAZAO.getValue(formato))),
            "fator" to casas(largura / 136),
            "colunas" to (s["colunas"].num()?.let { Math.round(corta(it, 1.0, maxColunas, 4.0)).toDouble() } ?: 0.0),
            "espacoH" to talvez(s["espacamento"], 0.0, 48.0),
            "espacoV" to talvez(s["espacamentoLinhas"] ?: s["espacamento"], 0.0, 64.0),
            "cantos" to talvez(s["cantos"], 0.0, 32.0),
            "circulo" to (formato == "circulo"),
            "titulo" to um(s["mostrarTitulo"], listOf("embaixo", "sobre", "ao-focar", "nunca"), "embaixo"),
            "alinharTitulo" to um(s["alinharTitulo"], listOf("inicio", "centro", "fim"), "inicio"),
            "cartao" to linkedMapOf(
                "fundo" to if (fundo != null && !gradiente) lisa(fundo) else fundo,
                "borda" to linkedMapOf("largura" to corta(borda["largura"], 0.0, 6.0, 0.0), "cor" to lisa(cor(borda["cor"], "@borda"))),
                "preenchimento" to corta(c["preenchimento"], 0.0, 24.0, 0.0),
                "sombra" to if (sombra) (c["sombra"] as? String)?.takeIf { it in listOf("nenhuma", "leve", "media", "forte") } else null,
            ),
        )
    }

    fun barra(def: Map<String, Any?>, rica: Boolean, reduzir: Boolean, aoVivo: Boolean, personalizada: Boolean,
              materiais: Set<String>, compat: MutableSet<String>, cor: (Any?, String) -> Any): Map<String, Any?> {
        fun num(o: Map<String, Any?>, k: String, min: Double, max: Double, p: Double) = corta(o[k], min, max, p)
        val altura = num(def, "altura", 2.0, 40.0, 6.0)
        val movimento = rica && !reduzir
        val cantos = when (val c = def["cantos"]) { "reto" -> 0.0; is Number -> corta(c, 0.0, 24.0, 0.0); else -> 99.0 }
        val brilho = def["brilho"].obj().orEmpty(); val borda = def["borda"].obj().orEmpty()
        val mar = def["marcador"].obj().orEmpty(); val marBorda = mar["borda"].obj().orEmpty(); val marBrilho = mar["brilho"].obj().orEmpty()
        val tem = def["tempo"].obj().orEmpty(); val esp = def["espaco"].obj().orEmpty(); val pai = def["painel"].obj().orEmpty()
        val pon = def["ponta"].obj().orEmpty(); val sel = def["selo"].obj().orEmpty()
        val formato = um(mar["formato"], listOf("nenhum", "circulo", "quadrado", "losango", "estrela", "coracao", "imagem"), "circulo")
        val imagemMarcador = mar["imagem"] as? String
        val efeito = um(pon["efeito"], listOf("nenhum", "faiscas", "neve", "estrelas", "coracoes", "imagem"), "nenhum")
        val todos = def["acompanhantes"].lista().orEmpty()
        val apagado = linkedMapOf<String, Any?>("cor" to "#FFFFFFFF", "raio" to 0.0, "intensidade" to 0.0)
        fun luz(b: Map<String, Any?>) = if (!rica) apagado else linkedMapOf<String, Any?>("cor" to lisa(cor(b["cor"], "@primaria")),
            "raio" to num(b, "raio", 0.0, 30.0, 0.0), "intensidade" to num(b, "intensidade", 0.0, 1.0, 0.0))
        val animacao = def["animacao"] as? String
        if (!rica && (num(brilho, "intensidade", 0.0, 1.0, 0.0) > 0 || (!animacao.isNullOrEmpty() && animacao != "nenhuma") || efeito != "nenhum" || todos.size > 1)) compat += "barra-simples"
        return linkedMapOf(
            "personalizada" to personalizada, "altura" to altura,
            "alturaFoco" to num(def, "alturaFoco", 2.0, 48.0, minOf(48.0, Math.round(altura * 1.5).toDouble())), "cantos" to cantos,
            "trilho" to cor(def["trilho"], "@progressoFundo"), "trilhoImagem" to def["trilhoImagem"] as? String,
            "carregado" to cor(def["carregado"], "#FFFFFF33"),
            "preenchimento" to cor(def["preenchimento"], "@progresso"), "preenchimentoImagem" to def["preenchimentoImagem"] as? String,
            "imagemModo" to if (def["imagemModo"] == "repetir") "repetir" else "esticar",
            "borda" to linkedMapOf("largura" to num(borda, "largura", 0.0, 4.0, 0.0), "cor" to lisa(cor(borda["cor"], "#FFFFFF55"))),
            "brilho" to luz(brilho),
            "animacao" to if (movimento) um(animacao, listOf("listras", "brilhoCorrendo", "pulso"), "nenhuma") else "nenhuma",
            "marcador" to linkedMapOf(
                "formato" to if (formato == "imagem" && imagemMarcador == null) "circulo" else formato, "imagem" to imagemMarcador,
                "tamanho" to num(mar, "tamanho", 0.0, 64.0, 14.0), "cor" to lisa(cor(mar["cor"], "#FFFFFF")),
                "borda" to linkedMapOf("largura" to num(marBorda, "largura", 0.0, 4.0, 0.0), "cor" to lisa(cor(marBorda["cor"], "#FFFFFF"))),
                "brilho" to luz(marBrilho), "girar" to if (movimento) num(mar, "girar", 0.0, 360.0, 0.0) else 0.0, "soAoFocar" to (mar["soAoFocar"] == true),
            ),
            "tempo" to linkedMapOf(
                "posicao" to um(tem["posicao"], listOf("abaixo", "acima", "lados", "escondido"), "abaixo"),
                "cor" to lisa(cor(tem["cor"], "@textoSecundario")), "tamanho" to num(tem, "tamanho", 9.0, 28.0, 12.0),
                "formato" to um(tem["formato"], listOf("relogio", "restante", "porcentagem"), "relogio"),
                "fonte" to um(tem["fonte"], listOf("titulo", "texto", "destaque"), "texto"),
            ),
            "espaco" to linkedMapOf("margemLateral" to num(esp, "margemLateral", 0.0, 120.0, 0.0),
                "margemInferior" to num(esp, "margemInferior", 0.0, 120.0, 0.0), "distanciaTempo" to num(esp, "distanciaTempo", 0.0, 24.0, 4.0)),
            "painel" to linkedMapOf("cor" to pai["cor"]?.let { cor(it, "#00000000") }, "imagem" to pai["imagem"] as? String,
                "material" to (pai["material"] as? String)?.takeIf { it in materiais },
                "cantos" to num(pai, "cantos", 0.0, 40.0, 0.0), "preenchimento" to num(pai, "preenchimento", 0.0, 40.0, 0.0)),
            "ponta" to linkedMapOf("efeito" to if (rica) efeito else "nenhum", "cor" to lisa(cor(pon["cor"], "@primaria")),
                "cores" to pon["cores"].lista().orEmpty().take(4).map { lisa(cor(it, "#FFFFFF")) },
                "quantidade" to num(pon, "quantidade", 0.0, 24.0, 8.0), "imagem" to pon["imagem"] as? String),
            "acompanhantes" to todos.mapNotNull { it.obj() }.filter { it["imagem"] is String }.take(if (rica) 4 else 1).map { a ->
                linkedMapOf<String, Any?>("imagem" to a["imagem"], "tamanho" to num(a, "tamanho", 8.0, 96.0, 32.0),
                    "ancora" to um(a["ancora"], listOf("marcador", "inicio", "fim", "centro"), "marcador"),
                    "deslocamentoX" to num(a, "deslocamentoX", -60.0, 60.0, 0.0), "deslocamentoY" to num(a, "deslocamentoY", -60.0, 60.0, 0.0),
                    "girar" to num(a, "girar", -360.0, 360.0, 0.0), "balancar" to (movimento && a["balancar"] == true))
            },
            "selo" to linkedMapOf("forma" to if (aoVivo) um(sel["forma"], listOf("pilula", "ponto", "nenhum"), "pilula") else "pilula",
                "cor" to lisa(cor(sel["cor"], "#E53935")), "pulsar" to (movimento && sel["pulsar"] == true)),
            "botoes" to def["botoes"].obj()?.let { botoes(it, rica, cor) },
            "pular" to pular(def, rica, movimento, cor),
        )
    }

    /** "Pular abertura" (seção 13.5 do guia): veste o mesmo dos botões, com lugar e movimento próprios. */
    private fun pular(def: Map<String, Any?>, rica: Boolean, movimento: Boolean, cor: (Any?, String) -> Any): Map<String, Any?>? {
        val dele = def["pular"].obj()
        val dos = def["botoes"].obj()
        if (dele == null && dos == null) return null
        val veste = linkedMapOf<String, Any?>()
        for (k in listOf("cor", "imagem", "icone", "cantos", "borda", "brilho", "foco")) {
            val v = dele?.get(k) ?: dos?.get(k).takeUnless { k == "imagem" && dele?.get("cor") != null }
            if (v != null) veste[k] = v
        }
        dele?.get("tamanho")?.let { veste["tamanho"] = it }
        val p = dele.orEmpty()
        return botoes(veste, rica, cor) + linkedMapOf(
            "mostrarIcone" to (p["mostrarIcone"] != false),
            "lugar" to um(p["lugar"], listOf("baixo-esquerda", "baixo-centro", "baixo-direita", "cima-esquerda", "cima-centro", "cima-direita"), "padrao"),
            "margemLateral" to p["margemLateral"]?.let { corta(it, 0.0, 200.0, 48.0) },
            "margemVertical" to p["margemVertical"]?.let { corta(it, 0.0, 300.0, 48.0) },
            "animacao" to if (movimento) um(p["animacao"], listOf("pulsar", "respirar"), "nenhuma") else "nenhuma",
        )
    }

    /** Botões do player (seção 13.4 do guia); null num campo = o app mantém o que já usa. */
    private fun botoes(def: Map<String, Any?>, rica: Boolean, cor: (Any?, String) -> Any): Map<String, Any?> {
        fun contorno(v: Any?, padrao: String = "#FFFFFF55") = v.obj().orEmpty().let {
            linkedMapOf<String, Any?>("largura" to corta(it["largura"], 0.0, 4.0, 0.0), "cor" to lisa(cor(it["cor"], padrao))) }
        fun solida(v: Any?) = v?.let { lisa(cor(it, "#FFFFFF")) }
        val br = def["brilho"].obj().orEmpty(); val fo = def["foco"].obj().orEmpty(); val pr = def["principal"].obj().orEmpty()
        val tamanho = corta(def["tamanho"], 0.7, 1.6, 1.0)
        return linkedMapOf(
            "cor" to def["cor"]?.let { cor(it, "#FFFFFF26") }, "imagem" to def["imagem"] as? String, "icone" to solida(def["icone"]),
            "cantos" to when (val c = def["cantos"]) { null -> null; "reto" -> 0.0; is Number -> corta(c, 0.0, 40.0, 0.0); else -> 99.0 },
            "tamanho" to tamanho, "espaco" to def["espaco"]?.let { corta(it, 0.0, 40.0, 12.0) }, "borda" to contorno(def["borda"]),
            "brilho" to if (!rica) linkedMapOf<String, Any?>("cor" to "#FFFFFFFF", "raio" to 0.0, "intensidade" to 0.0)
                else linkedMapOf<String, Any?>("cor" to lisa(cor(br["cor"], "@primaria")), "raio" to corta(br["raio"], 0.0, 30.0, 0.0), "intensidade" to corta(br["intensidade"], 0.0, 1.0, 0.0)),
            "rotulo" to um(def["rotulo"], listOf("nunca"), "padrao"), "alinhar" to um(def["alinhar"], listOf("inicio", "centro", "fim"), "padrao"),
            "foco" to linkedMapOf("cor" to cor(fo["cor"], "@primaria"), "icone" to lisa(cor(fo["icone"], "@primariaTexto")), "borda" to contorno(fo["borda"], "#FFFFFF")),
            // Tocar/pausar herda o resto; com cor própria, a imagem dos outros não passa por cima dela.
            "principal" to linkedMapOf("cor" to (pr["cor"]?.let { cor(it, "@primaria") } ?: def["cor"]?.let { cor(it, "#FFFFFF26") }),
                "imagem" to (pr["imagem"] as? String ?: (def["imagem"] as? String).takeIf { pr["cor"] == null }),
                "icone" to (solida(pr["icone"]) ?: solida(def["icone"])), "tamanho" to corta(pr["tamanho"], 0.7, 2.0, tamanho),
                "borda" to contorno(pr["borda"] ?: def["borda"])),
        )
    }
}
