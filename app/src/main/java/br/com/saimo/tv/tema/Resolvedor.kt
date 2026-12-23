package br.com.saimo.tv.tema

/**
 * Tema resolvido para um aparelho e uma tela (seção 15 do guia):
 *   base → blocos gerais → aparelhos[grupos] → telas[tela] → aparelhos[grupos].telas[tela]
 * com cores resolvidas, valores cortados nos limites e o que o aparelho não
 * aceita trocado pela alternativa da seção 2.2.
 *
 * Tradução direta de saimo-tema/src/resolver.ts. Os testes de paridade
 * (TemaParidadeTest) conferem os dois contra docs/temas/casos/.
 */
data class EfeitoFundo(
    val efeito: String, val quantidade: Int, val velocidade: Double,
    val tamanho: Pair<Double, Double>, val opacidade: Pair<Double, Double>,
    val cor: Any?, val cores: List<String>, val camada: String, val brilho: Double,
    val imagem: String?, val extra: Map<String, Any?>,
)

data class EfeitoBotao(
    val botoes: List<String>, val gatilho: String, val efeito: String, val intensidade: Double,
    val quantidade: Int, val duracao: Double, val alcance: String, val cor: Any?, val cores: List<String>,
    val imagem: String?, val extra: Map<String, Any?>,
)

/** Neve (etc.) acumulada em cima dos itens (seção 12.6 do guia). */
data class Acumulo(
    val efeito: String, val em: List<String>, val cor: Any?, val alturaMax: Double, val tempo: Double,
    val pousar: Double, val cairAo: List<String>, val brilho: Double, val imagem: String?,
)

data class Material(
    val tipo: String, val modo: String, val desfoque: Double, val tom: String, val saturacao: Double,
    val refracao: Double, val brilhoBorda: Double, val reflexo: String, val granulado: Double,
)

data class TemaResolvido(
    val id: String, val nome: String, val versao: String, val base: String, val app: String, val tela: String,
    val cores: Map<String, Any>,
    val fontes: Map<String, String>,
    val escala: Double,
    val estilos: Map<String, Map<String, Any?>>,
    val textos: Map<String, Any>,
    val estiloIcone: String,
    val icones: Map<String, Any?>,
    val fundo: Map<String, Any?>,
    val marca: Map<String, Any?>,
    val layout: Map<String, Any?>,
    val materiais: Map<String, Material>,
    val efeitosFundo: List<EfeitoFundo>,
    val efeitosBotao: List<EfeitoBotao>,
    val acumulo: Acumulo?,
    /** Enfeite das fotos do elenco (seção 12.7), ou null. */
    val elenco: Map<String, Any?>? = null,
    val foco: Map<String, Any?>,
    val animacoes: Map<String, Any?>,
    val sons: Map<String, Any?>,
    val controleRemoto: Map<String, Any?>,
    /** Barras de progresso: "aoVivo" e "filmes" (seção 13.3 do guia). */
    val barras: Map<String, Map<String, Any?>>,
    val compat: List<String>,
) {
    /** Lugar do menu (seção 9.5); null = o de sempre. */
    /** A tela Ao vivo em painéis; null = a de sempre. */
    val aoVivo: AoVivoEmPaineis? get() = layout["aoVivo"] as? AoVivoEmPaineis
    val disposicao: Map<String, Any?>? get() = layout["menu"].obj()?.get("disposicao").obj()

    /** Medidas da grade de uma seção; null se o tema não mexeu nela. */
    fun medida(secao: String): Map<String, Any?>? =
        layout["secoes"].obj()?.get(secao).obj()?.get("medida").obj()?.takeIf { it["personalizada"] == true }

    /** Cor sólida (gradiente: a primeira parada) como int ARGB. */
    fun argb(nome: String): Int? = when (val c = cores[nome]) {
        is String -> Cores.argb(c)
        is Gradiente -> Cores.argb(c.cores.first())
        else -> null
    }
}

object Resolvedor {
    private val ALVOS = listOf("menu", "barraSuperior", "barraInferior", "cartoes", "listas", "botoes", "janelas",
        "controlesPlayer", "painelDetalhes", "guia", "teclado", "chips", "selos", "notificacoes", "controleRemoto")
    private val TIPOS = listOf("liso", "vidroLiquido", "fosco", "metal", "transparente")
    private val EFEITOS_PLAYER = listOf("onda", "brilho", "pulso")
    private val SOLIDAS = setOf("texto", "textoSecundario", "textoDesativado", "primariaTexto", "foco")
    private val IDIOMA = Regex("^[a-z]{2}(-[A-Z]{2})?$")

    fun misturar(a: Any?, b: Any?): Any? {
        val ma = a.obj(); val mb = b.obj()
        if (ma != null && mb != null) {
            val s = LinkedHashMap(ma)
            for ((k, v) in mb) s[k] = misturar(ma[k], v)
            return s
        }
        return b ?: a
    }

    // `misturar(x, null)` do TS só ignora `undefined`; aqui null de chave ausente
    // e null explícito se confundem, o que não acontece em tema válido.

    private fun corta(v: Any?, min: Double, max: Double, padrao: Double): Double = v.num()?.coerceIn(min, max) ?: padrao

    private fun faixa(v: Any?, min: Double, max: Double, padrao: Pair<Double, Double>): Pair<Double, Double> {
        v.num()?.let { val x = it.coerceIn(min, max); return x to x }
        val l = v.lista()
        if (l != null && l.size == 2) {
            val a = corta(l[0], min, max, padrao.first); val b = corta(l[1], min, max, padrao.second)
            return minOf(a, b) to maxOf(a, b)
        }
        return padrao
    }

    private fun escolha(v: Any?, opcoes: Collection<String>, padrao: String): String = (v as? String)?.takeIf { it in opcoes } ?: padrao

    fun frequenciaPisca(e: Map<String, Any?>): Double {
        val vel = corta(e["velocidade"], 0.1, 3.0, 1.0)
        return when (e["efeito"]) {
            "estrelas", "vagalumes" -> 0.4 + 1.2 * corta(e["piscar"], 0.0, 1.0, 0.5) * vel
            "fogosArtificio" -> { val iv = faixa(e["intervalo"], 0.0, 60.0, 1.0 to 3.0); if (iv.first > 0) 1 / iv.first else 99.0 }
            "gradienteVivo" -> 1 / corta(e["ciclo"], 0.01, 600.0, 8.0)
            else -> 0.0
        }
    }

    private fun naEpoca(e: Map<String, Any?>, hoje: String?): Boolean {
        val ini = e["inicio"] as? String; val fim = e["fim"] as? String
        if (hoje == null || ini == null || fim == null) return true
        return if (ini <= fim) hoje in ini..fim else hoje >= ini || hoje <= fim
    }

    private fun blocos(o: Map<String, Any?>): Map<String, Any?> = o - "telas" - "aparelhos"

    fun resolver(temaBruto: Any?, ctx: Contexto, contrato: Contrato? = Contrato.atual()): TemaResolvido {
        val tema = temaBruto.obj() ?: emptyMap()
        val tela = ctx.tela
        val gs = ctx.grupos()
        val cap = ctx.capacidades()
        val compat = sortedSetOf<String>()

        var m: Map<String, Any?> = blocos(tema)
        val aparelhos = tema["aparelhos"].obj().orEmpty()
        for (g in gs) aparelhos[g].obj()?.let { m = misturar(m, blocos(it)).obj()!! }
        val telas = tema["telas"].obj().orEmpty()
        telas[tela].obj()?.let { m = misturar(m, blocos(it)).obj()!! }
        for (g in gs) aparelhos[g].obj()?.get("telas").obj()?.get(tela).obj()?.let { m = misturar(m, blocos(it)).obj()!! }

        val base = if (ctx.altoContraste) "alto-contraste" else escolha(m["base"], Padrao.PALETAS.keys, "escuro")

        // Cores
        val paleta: Map<String, Any?> = Padrao.PALETAS.getValue(base) + (if (ctx.altoContraste) emptyMap() else m["cores"].obj().orEmpty())
        val cores = LinkedHashMap<String, Any>()
        for (k in paleta.keys) {
            val c = Cores.resolver(paleta[k], paleta)
            if (c != null && !(k in SOLIDAS && c !is String)) cores[k] = c
            else Cores.resolver(Padrao.PALETAS.getValue(base)[k] ?: "#FF00FF", paleta)?.let { cores[k] = it }
        }
        if (!cap.gradienteAoVivo) for ((k, v) in cores.toList()) {
            if (v is Gradiente && v.cores.size > 3) cores[k] = v.copy(cores = listOf(v.cores.first(), v.cores.last()))
        }
        // Referência quebrada (ex.: "@naoExiste") cai no padrão do tema base, nunca derruba.
        fun cor(v: Any?, padrao: String): Any = Cores.resolver(v, paleta) ?: Cores.resolver(padrao, paleta)
            ?: Cores.resolver(padrao, Padrao.PALETAS.getValue(base)) ?: "#FF00FFFF"
        fun corOuNull(v: Any?): Any? = if (v == null) null else Cores.resolver(v, paleta)
        fun listaCores(v: Any?, max: Int = 99): List<String> =
            v.lista().orEmpty().mapNotNull { Cores.resolver(it, paleta) as? String }.take(max)

        // Tipografia
        val tip = m["tipografia"].obj().orEmpty()
        val estilosTema = tip["estilos"].obj().orEmpty()
        val estilos = LinkedHashMap<String, Map<String, Any?>>()
        for ((k, padrao) in Padrao.ESTILOS) {
            val e = padrao + estilosTema[k].obj().orEmpty()
            estilos[k] = linkedMapOf(
                "fonte" to escolha(e["fonte"], listOf("titulo", "texto", "destaque"), padrao["fonte"] as String),
                "tamanho" to corta(e["tamanho"], 10.0, 64.0, padrao["tamanho"] as Double),
                "peso" to (e["peso"].num()?.takeIf { it in listOf(300.0, 400.0, 500.0, 600.0, 700.0, 800.0) } ?: padrao["peso"]),
                "espacamento" to corta(e["espacamento"], -1.0, 4.0, 0.0),
                "maiusculas" to (k in setOf("botao", "titulo", "cartao", "tituloGrande") && e["maiusculas"] == true),
            )
        }
        val fontes = (Padrao.FONTES + tip["fontes"].obj().orEmpty()).mapNotNull { (k, v) -> (v as? String)?.let { k to it } }.toMap()

        // Textos
        val textos = LinkedHashMap<String, Any>()
        m["textos"].obj()?.let { todos ->
            val idiomaTema = m["idioma"] as? String ?: "pt-BR"
            val porIdioma = todos.keys.all { IDIOMA.matches(it) }
            val fonte = if (porIdioma) {
                val pedido = ctx.idioma ?: idiomaTema
                (todos[pedido] ?: todos[pedido.take(2)] ?: todos[idiomaTema]).obj().orEmpty()
            } else todos
            for ((k, v) in fonte) {
                if (contrato?.ehProtegido(k) == true) continue
                when {
                    v is String -> textos[k] = v.take(200)
                    v.obj()?.let { it["um"] is String && it["outros"] is String } == true ->
                        textos[k] = linkedMapOf("um" to v.obj()!!["um"], "outros" to v.obj()!!["outros"])
                }
            }
        }

        // Ícones
        val ic = LinkedHashMap(m["icones"].obj().orEmpty())
        val estiloIcone = escolha(ic["estilo"], listOf("preenchido", "contorno", "arredondado", "agudo", "duotom"), "preenchido")
        ic.remove("estilo")
        if (ctx.app == "roku" && estiloIcone !in setOf("preenchido", "contorno")) compat += "icones-estilo"

        // Fundo
        val fundos = m["fundos"].obj().orEmpty()
        val f = misturar(misturar(Padrao.FUNDO, fundos["padrao"]), fundos[tela]).obj()!!
        val fundo = linkedMapOf<String, Any?>(
            "cor" to cor(f["cor"], "@fundo"),
            "ajuste" to escolha(f["ajuste"], listOf("cobrir", "conter", "repetir"), "cobrir"),
            "posicao" to escolha(f["posicao"], listOf("centro", "topo", "base", "esquerda", "direita"), "centro"),
            "desfoque" to corta(f["desfoque"], 0.0, 30.0, 0.0),
            "escurecer" to corta(f["escurecer"], 0.0, 0.9, 0.0),
            "movimento" to if (ctx.reduzirMovimento) "nenhum" else escolha(f["movimento"], listOf("nenhum", "paralaxe", "zoomLento"), "nenhum"),
        )
        (f["imagem"] as? String)?.let { fundo["imagem"] = it }
        (f["imagemEmPe"] as? String)?.let { fundo["imagemEmPe"] = it }
        (f["video"] as? String)?.let { video ->
            val pode = !ctx.reduzirMovimento && tela != "player" &&
                (cap.videoFundo == "sempre" || (cap.videoFundo == "inicio" && tela == "inicio"))
            if (pode && fundo["imagem"] != null) fundo["video"] = video else compat += "video-fundo"
        }

        // Layout
        val lay = misturar(Padrao.LAYOUT, m["layout"]).obj()!!
        val forma = lay["formaPadrao"].obj().orEmpty()
        val cantos = corta(forma["cantos"], 0.0, 32.0, 12.0)
        val formaPadrao = linkedMapOf<String, Any?>(
            "cantos" to cantos,
            "borda" to linkedMapOf("largura" to corta(forma["borda"].obj()?.get("largura"), 0.0, 4.0, 0.0), "cor" to cor(forma["borda"].obj()?.get("cor"), "@borda")),
            "sombra" to if (cap.sombra) escolha(forma["sombra"], listOf("nenhuma", "leve", "media", "forte"), "leve") else "nenhuma",
            "espacamento" to corta(forma["espacamento"], 4.0, 32.0, 12.0),
        )
        val secoes = LinkedHashMap<String, Map<String, Any?>>()
        val escritas = m["layout"].obj()?.get("secoes").obj().orEmpty()
        val maxColunas = if (ctx.app == "celular" || ctx.app == "iphone") 4.0 else 10.0
        for ((k, v) in lay["secoes"].obj().orEmpty()) {
            val s = LinkedHashMap(v.obj() ?: continue)
            s["modo"] = escolha(s["modo"], listOf("cartoes", "lista", "fileiras", "compacto"), "cartoes")
            if (s.containsKey("formato") && s["formato"] !in listOf("poster", "paisagem", "quadrado", "circulo")) s.remove("formato")
            s["medida"] = Disposicao.medida(s, escritas[k], maxColunas, cap.sombra, cap.gradienteAoVivo, ::cor)
            if (s.containsKey("colunas")) s["colunas"] = Math.round(corta(s["colunas"], 1.0, maxColunas, 4.0)).toDouble()
            if (s.containsKey("cantos")) s["cantos"] = corta(s["cantos"], 0.0, 32.0, cantos)
            secoes[k] = s
        }
        val menu = LinkedHashMap(lay["menu"].obj().orEmpty())
        if (menu["posicao"] == "inferior" && ("tv" in gs || "computador" in gs)) menu["posicao"] = "lateral"
        menu["disposicao"] = Disposicao.menu(menu, "tv" in gs, cap.gradienteAoVivo, ::cor)
        menu["ocultar"] = menu["ocultar"].lista().orEmpty().filter { it != "ajustes" && it != "temas" }
        val layout = linkedMapOf<String, Any?>("formaPadrao" to formaPadrao, "secoes" to secoes, "menu" to menu, "fileiras" to Fileiras.resolver(lay["fileiras"]),
            "aoVivo" to AoVivoEmPaineis.resolver(lay["aoVivo"], ::cor),
            "densidade" to escolha(lay["densidade"], listOf("compacta", "confortavel", "espacosa"), "confortavel"))

        // Materiais
        val mat = m["materiais"].obj().orEmpty()
        val aplicar = mat["aplicar"].obj().orEmpty()
        val materiais = LinkedHashMap<String, Material>()
        for (alvo in ALVOS) {
            var nome = (aplicar[alvo] as? String) ?: (aplicar["tudo"] as? String) ?: "liso"
            if (alvo == "controleRemoto") (m["controleRemoto"].obj()?.get("material") as? String)?.let { nome = it }
            if (ctx.altoContraste) nome = "liso"
            var r = material(nome, mat, cap.vidro, paleta, compat)
            if (alvo == "controlesPlayer" && r.modo == "real" && ctx.app in setOf("tvbox", "fireos", "celular") && (ctx.memoriaMb ?: 4096) < 3072) {
                r = r.copy(modo = "simulado", granulado = maxOf(r.granulado, 0.03))
            }
            materiais[alvo] = r
        }

        // Efeitos de fundo
        val efeitosFundo = mutableListOf<EfeitoFundo>()
        if (!ctx.reduzirMovimento && tela != "player") {
            var restante = cap.maxParticulas
            for (bruto in m["efeitosFundo"].lista().orEmpty().take(3)) {
                val e = bruto.obj() ?: continue
                var efeito = e["efeito"] as? String ?: continue
                val ts = e["telas"]
                val naTela = ts == "todas" || (ts.lista()?.contains(tela) ?: (tela == "inicio"))
                if (!naTela || !naEpoca(e, ctx.hoje) || frequenciaPisca(e) > 3) continue
                if (ctx.app == "roku" && efeito == "matrix") efeito = "chuva"
                // A figura que passa (Papai Noel, avião…) é uma só por vez.
                var qtd = if (efeito == "passante") 1 else Math.round(corta(e["quantidade"], 1.0, 120.0, 40.0) * cap.fatorParticulas).toInt()
                if (efeito != "passante") qtd = minOf(qtd, restante) // a figura que passa não conta no limite
                if (qtd <= 0) { compat += "particulas-reduzidas"; continue }
                if (efeito != "passante" && qtd < (e["quantidade"].num() ?: 40.0)) compat += "particulas-reduzidas"
                restante -= qtd
                val extra = LinkedHashMap<String, Any?>()
                for (k in listOf("vento", "balanco", "angulo", "respingos", "intervalo", "rastro", "piscar", "giro", "amplitude",
                    "densidade", "ciclo", "altura", "caracteres", "direcao", "inicio", "fim", "hora", "texto")) if (e.containsKey(k)) extra[k] = e[k]
                if (cap.movimentoReto) { extra.remove("giro"); extra.remove("vento"); extra.remove("balanco") }
                efeitosFundo += EfeitoFundo(
                    efeito = efeito, quantidade = qtd,
                    velocidade = corta(e["velocidade"], 0.1, 3.0, 1.0),
                    tamanho = faixa(e["tamanho"], 1.0, 64.0, 2.0 to 6.0),
                    opacidade = faixa(e["opacidade"], 0.0, 1.0, 0.5 to 1.0),
                    cor = corOuNull(e["cor"]),
                    cores = listaCores(e["cores"], 6),
                    camada = if (e["camada"] == "frente") "frente" else "atras",
                    brilho = if (cap.brilhoParticula) corta(e["brilho"], 0.0, 1.0, 0.0) else 0.0,
                    imagem = e["imagem"] as? String, extra = extra,
                )
            }
        }

        // Efeitos de botão
        val efeitosBotao = mutableListOf<EfeitoBotao>()
        for (bruto in m["efeitosBotao"].lista().orEmpty().take(12)) {
            val e = bruto.obj() ?: continue
            var efeito = e["efeito"] as? String ?: continue
            if (!cap.efeitosBotao) { efeito = "pulso"; compat += "efeitos-botao" }
            if (ctx.reduzirMovimento) efeito = "brilho"
            if (tela == "player" && efeito !in EFEITOS_PLAYER) continue
            val extra = LinkedHashMap<String, Any?>()
            for (k in listOf("crescer", "altura", "escala", "direcao", "som")) if (e.containsKey(k)) extra[k] = e[k]
            val dur = corta(e["duracao"], 0.3, 3.0, 1.0)
            efeitosBotao += EfeitoBotao(
                botoes = e["botoes"].lista()?.filterIsInstance<String>() ?: listOf("principais"),
                gatilho = escolha(e["gatilho"], listOf("clique", "foco", "segurar"), "clique"),
                efeito = efeito,
                intensidade = corta(e["intensidade"], 0.1, 1.0, 0.6),
                quantidade = Math.round(corta(e["quantidade"], 5.0, 60.0, 20.0) * cap.fatorParticulas).toInt(),
                duracao = if (ctx.reduzirMovimento) minOf(0.4, dur) else dur,
                alcance = if (e["alcance"] == "tela") "tela" else "botao",
                cor = if (!cap.efeitosBotao) cores["primaria"] else corOuNull(e["cor"]),
                cores = listaCores(e["cores"]),
                imagem = if (cap.efeitosBotao) e["imagem"] as? String else null,
                extra = extra,
            )
        }

        // Acúmulo
        var acumulo: Acumulo? = null
        m["acumulo"].obj()?.let { a ->
            val ts = a["telas"]
            val naTela = ts == null || ts == "todas" || (ts.lista()?.contains(tela) == true)
            if (ctx.app == "roku") compat += "acumulo-sem-pousar"
            if (tela != "player" && naTela) {
                val semPousar = ctx.app in setOf("vega", "windows", "linux", "roku") || ((ctx.app == "samsung" || ctx.app == "lg") && (ctx.anoTv ?: 2022) < 2020)
                val pousar = corta(a["pousar"], 0.0, 1.0, 0.5)
                if (semPousar && pousar > 0) compat += "acumulo-sem-pousar"
                val em = a["em"].lista()?.filterIsInstance<String>()?.filter { it in setOf("cartoes", "botoes", "menu", "linhas") } ?: listOf("cartoes", "botoes")
                val cairAo = a["cairAo"].lista()?.filterIsInstance<String>()?.filter { it in setOf("clique", "abrir", "foco") } ?: listOf("clique", "abrir")
                acumulo = Acumulo(
                    efeito = escolha(a["efeito"], listOf("neve", "areia", "folhas", "petalas", "confete", "personalizado"), "neve"),
                    em = em.ifEmpty { listOf("cartoes", "botoes") },
                    cor = Cores.resolver(a["cor"] ?: "#FFFFFF", paleta),
                    alturaMax = corta(a["alturaMax"], 2.0, 24.0, 10.0),
                    tempo = corta(a["tempo"], 5.0, 600.0, 45.0),
                    pousar = if (semPousar || ctx.reduzirMovimento) 0.0 else pousar,
                    cairAo = if (ctx.reduzirMovimento || ctx.app == "roku") emptyList() else cairAo,
                    brilho = if (cap.brilhoParticula) corta(a["brilho"], 0.0, 1.0, 0.0) else 0.0,
                    imagem = a["imagem"] as? String,
                )
            }
        }

        // Foco
        val fo = misturar(Padrao.FOCO, m["foco"]).obj()!!
        val borda = fo["borda"].obj(); val brilho = fo["brilho"].obj()
        val temaFoco = m["foco"].obj()
        val foco = linkedMapOf<String, Any?>(
            "escala" to corta(fo["escala"], 1.0, 1.2, 1.06),
            "borda" to linkedMapOf("largura" to corta(borda?.get("largura"), 0.0, 6.0, 2.0), "cor" to cor(borda?.get("cor"), "@foco"),
                "animada" to if (cap.focoAnimado && borda?.get("animada") == "girar") "girar" else "nao"),
            "brilho" to if (cap.focoAnimado) linkedMapOf("cor" to cor(brilho?.get("cor"), "@primaria"),
                "raio" to corta(brilho?.get("raio"), 0.0, 40.0, 0.0), "intensidade" to corta(brilho?.get("intensidade"), 0.0, 1.0, 0.0))
            else linkedMapOf("cor" to cor("@primaria", "@primaria"), "raio" to 0.0, "intensidade" to 0.0),
            "animacao" to if (cap.focoAnimado && !ctx.reduzirMovimento) escolha(fo["animacao"], listOf("pulsar", "respirar", "brilhoCorrendo"), "nenhuma") else "nenhuma",
            "fundo" to fo["fundo"]?.let { cor(it, "@selecao") },
            "elevar" to (fo["elevar"] != false && cap.sombra),
        )
        if (!cap.focoAnimado && temaFoco != null && ((temaFoco["animacao"] as? String).isNullOrEmpty().not() || temaFoco["brilho"].obj() != null)) compat += "foco-simples"

        // Barras de progresso (ao vivo x filmes e séries)
        val bruto = m["barras"].obj().orEmpty()
        val basePadrao = misturar(Padrao.BARRAS["padrao"], bruto["padrao"])
        val elenco = m["enfeites"].obj()?.get("elenco").obj()?.let { e ->
            val b = e["borda"].obj().orEmpty()
            linkedMapOf<String, Any?>("imagem" to e["imagem"] as? String, "tamanho" to corta(e["tamanho"], 0.2, 1.5, 0.7),
                "deslocamentoX" to corta(e["deslocamentoX"], -1.0, 1.0, 0.0), "deslocamentoY" to corta(e["deslocamentoY"], -1.0, 1.0, 0.0),
                "girar" to corta(e["girar"], -180.0, 180.0, 0.0),
                "borda" to linkedMapOf("largura" to corta(b["largura"], 0.0, 6.0, 0.0), "cor" to Disposicao.lisa(cor(b["cor"], "@primaria"))))
        }
        fun barra(nome: String) = Disposicao.barra(misturar(misturar(basePadrao, Padrao.BARRAS[nome]), bruto[nome]).obj()!!,
            cap.barraRica, ctx.reduzirMovimento, nome == "aoVivo", bruto["padrao"].obj() != null || bruto[nome].obj() != null, materiais.keys, compat, ::cor)
        val barras = linkedMapOf("aoVivo" to barra("aoVivo"), "filmes" to barra("filmes"))

        // Animações
        val an = misturar(Padrao.ANIMACOES, m["animacoes"]).obj()!!
        var transicao = escolha(an["transicaoTela"], listOf("nenhuma", "esmaecer", "deslizar", "zoom", "vidro"), "esmaecer")
        if ((!cap.transicoes || ctx.reduzirMovimento) && transicao != "nenhuma") {
            if (transicao != "esmaecer") compat += "transicoes"
            transicao = "esmaecer"
        }
        val animacoes = linkedMapOf<String, Any?>(
            "velocidade" to corta(an["velocidade"], 0.0, 2.0, 1.0),
            "transicaoTela" to transicao,
            "entradaCartoes" to if (ctx.reduzirMovimento) "nenhuma" else escolha(an["entradaCartoes"], listOf("nenhuma", "esmaecer", "cascata", "subir"), "nenhuma"),
            "curva" to escolha(an["curva"], listOf("linear", "suave", "mola"), "suave"),
        )

        val sons = LinkedHashMap(misturar(Padrao.SONS, m["sons"]).obj()!!)
        sons["volume"] = corta(sons["volume"], 0.0, 1.0, 0.5)

        val cr = misturar(Padrao.CONTROLE, m["controleRemoto"]).obj()!!
        val controleRemoto = linkedMapOf<String, Any?>(
            "estilo" to escolha(cr["estilo"], listOf("redondo", "quadrado", "minimal"), "redondo"),
            "tamanhoBotoes" to escolha(cr["tamanhoBotoes"], listOf("pequeno", "medio", "grande"), "medio"),
            "direcional" to escolha(cr["direcional"], listOf("anel", "cruz", "touchpad"), "anel"),
            "vibrar" to (cr["vibrar"] != false),
            "mostrarTeclado" to (cr["mostrarTeclado"] != false),
        )

        val marca = LinkedHashMap<String, Any?>()
        m["marca"].obj()?.let { mc ->
            mc["abertura"].obj()?.let { ab ->
                marca["abertura"] = linkedMapOf<String, Any?>().apply {
                    (ab["imagem"] as? String)?.let { put("imagem", it) }
                    put("fundo", cor(ab["fundo"], "@fundo"))
                    put("duracao", corta(ab["duracao"], 0.5, 2.0, 1.0))
                }
            }
        }

        return TemaResolvido(
            id = tema["id"]?.toString() ?: "", nome = tema["nome"]?.toString() ?: "", versao = tema["versao"]?.toString() ?: "",
            base = base, app = ctx.app, tela = tela, cores = cores, fontes = fontes,
            escala = corta(tip["escala"], 0.85, 1.3, 1.0), estilos = estilos, textos = textos,
            estiloIcone = estiloIcone, icones = ic, fundo = fundo, marca = marca, layout = layout, materiais = materiais,
            efeitosFundo = efeitosFundo, efeitosBotao = efeitosBotao, acumulo = acumulo, elenco = elenco, foco = foco, animacoes = animacoes,
            sons = sons, controleRemoto = controleRemoto, barras = barras, compat = compat.toList(),
        )
    }

    private fun material(nome: String, defs: Map<String, Any?>, modoVidro: String, paleta: Map<String, Any?>, compat: MutableSet<String>): Material {
        val def = defs[nome].obj().orEmpty()
        val proprio = def["tipo"] as? String
        val tipo = when {
            proprio != null && proprio in TIPOS -> proprio
            nome in TIPOS -> nome
            else -> "liso"
        }
        val vidro = tipo == "vidroLiquido" || tipo == "fosco"
        val tom = Cores.resolver(def["tom"] ?: "#FFFFFF14", paleta) as? String ?: "#FFFFFF14"
        var modo = if (vidro) modoVidro else "nenhum"
        if (vidro && modoVidro == "apple" && tipo == "fosco") modo = "real"
        if (vidro && modo == "simulado") compat += "vidro-simulado"
        return Material(
            tipo = tipo, modo = modo,
            desfoque = corta(def["desfoque"], 0.0, 40.0, 24.0), tom = tom,
            saturacao = corta(def["saturacao"], 1.0, 2.0, 1.3),
            refracao = if (tipo == "vidroLiquido") corta(def["refracao"], 0.0, 1.0, 0.5) else 0.0,
            brilhoBorda = corta(def["brilhoBorda"], 0.0, 1.0, if (tipo == "vidroLiquido") 0.5 else 0.2),
            reflexo = escolha(def["reflexo"], listOf("nenhum", "suave", "forte"), "suave"),
            granulado = corta(def["granulado"], 0.0, 0.1, if (modo == "simulado") 0.03 else 0.0),
        )
    }
}
