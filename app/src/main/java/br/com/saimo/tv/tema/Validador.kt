package br.com.saimo.tv.tema

/**
 * Validador do `.saimo` (seções 3, 5.3, 6, 13.1, 17.4, 18 e 25 do guia).
 * Tradução de saimo-tema/src/validar.ts e esquema.ts: mesmos códigos e mesmas
 * mensagens, conferidos pelos testes de paridade.
 */
data class Problema(val codigo: String, val msg: String, val onde: String? = null)

data class Validacao(
    val erros: List<Problema>,
    val avisos: List<Problema>,
    val tema: Map<String, Any?>?,
    val arquivos: Map<String, ByteArray>?,
) {
    val ok get() = erros.isEmpty()
}

object Validador {
    private val PASTAS = mapOf(
        "imagens" to listOf("jpg", "png", "webp"), "previa" to listOf("jpg", "png", "webp"), "icones" to listOf("png"),
        "particulas" to listOf("png"), "fontes" to listOf("ttf", "otf"), "sons" to listOf("ogg", "m4a"), "videos" to listOf("mp4"),
    )
    private val LIMITE = mapOf(
        "imagens" to 600 * 1024, "previa" to 600 * 1024, "icones" to 24 * 1024, "particulas" to 16 * 1024,
        "fontes" to 1024 * 1024, "sons" to 60 * 1024, "videos" to 4 * 1024 * 1024,
    )
    val TELAS = listOf("perfis", "inicio", "aoVivo", "guia", "filmes", "series", "radios", "eventos", "busca", "detalhes",
        "episodios", "favoritos", "kids", "ajustes", "temas", "conta", "player", "abertura", "connect", "controleRemoto")
    private val APP_DO_GRUPO = mapOf(
        "tv" to "tvbox", "celular" to "celular", "tablet" to "ipad", "computador" to "windows", "android" to "tvbox", "apple" to "iphone",
        "web" to "site", "fraco" to "tvbox", "tvbox" to "tvbox", "fireos" to "fireos", "vega" to "vega", "iphone" to "iphone", "mac" to "mac",
        "windows" to "windows", "linux" to "linux", "roku" to "roku", "samsung" to "samsung", "lg" to "lg", "site" to "site",
    )
    private val CITADO = Regex("^(imagens|icones|particulas|fontes|sons|videos|previa)/")
    private val NOME = Regex("^[a-z0-9_-]{1,40}(@2x)?\\.[a-z0-9]+$")
    private val PROIBIDA = Regex("(?i)\\.(js|mjs|html?|svg|exe|apk|dll|so|sh|bat|jar|dex|zip|wasm)$")
    private val MARCADOR = Regex("\\{[a-zA-Z0-9]+\\}")
    private val IDIOMA = Regex("^[a-z]{2}(-[A-Z]{2})?$")
    private val EMOJI = Regex("[\\x{1F000}-\\x{1FAFF}\\x{2600}-\\x{27BF}\\x{1F900}-\\x{1F9FF}]")

    private fun kb(n: Int) = "${Math.round(n / 1024.0)} KB"

    private fun versaoMenor(a: String, b: String): Boolean {
        val x = a.split('.').map { it.toIntOrNull() ?: 0 }; val y = b.split('.').map { it.toIntOrNull() ?: 0 }
        for (i in 0 until 3) { val p = x.getOrElse(i) { 0 }; val q = y.getOrElse(i) { 0 }; if (p != q) return p < q }
        return false
    }

    private fun citados(v: Any?, saida: MutableSet<String> = linkedSetOf()): MutableSet<String> {
        when (v) {
            is String -> if (CITADO.containsMatchIn(v)) saida += v
            is List<*> -> v.forEach { citados(it, saida) }
            is Map<*, *> -> v.values.forEach { citados(it, saida) }
        }
        return saida
    }

    fun validarBytes(bytes: ByteArray, contrato: Contrato, appVersao: String? = null, galeria: Boolean = false): Validacao {
        val arquivos = try { ZipSeguro.ler(bytes) } catch (e: ErroTema) {
            return Validacao(listOf(Problema(e.codigo, e.message ?: e.codigo)), emptyList(), null, null)
        }
        return validar(arquivos, contrato, appVersao, galeria)
    }

    fun validar(arquivos: Map<String, ByteArray>, contrato: Contrato, appVersao: String? = null, galeria: Boolean = false): Validacao {
        val erros = mutableListOf<Problema>(); val avisos = mutableListOf<Problema>()
        fun erro(c: String, m: String, o: String? = null) { erros += Problema(c, m, o) }
        fun aviso(c: String, m: String, o: String? = null) { avisos += Problema(c, m, o) }

        val bruto = arquivos["tema.json"]
        if (bruto == null) {
            val dentro = arquivos.keys.firstOrNull { Regex("^[^/]+/tema\\.json$").matches(it) }
            if (dentro != null) erro("ZIP_PASTA", "Não achei o tema.json na raiz: ele está em \"$dentro\". Zipe o conteúdo da pasta, não a pasta")
            else erro("SEM_TEMA_JSON", "Não achei o tema.json")
            return Validacao(erros, avisos, null, arquivos)
        }
        if (bruto.size > 256 * 1024) erro("TAMANHO", "tema.json com ${kb(bruto.size)}; o máximo é 256 KB", "tema.json")
        val tema = try {
            val t = org.json.JSONTokener(String(bruto, Charsets.UTF_8).removePrefix("\uFEFF"))
            val v = t.nextValue()
            if (t.nextClean() != 0.toChar()) throw org.json.JSONException("sobra")
            Json.ler(v.toString().let { if (v is org.json.JSONObject || v is org.json.JSONArray) it else "null" }).obj()
        } catch (e: Exception) {
            val linha = Regex("character (\\d+)").find(e.message ?: "")?.groupValues?.get(1)?.toIntOrNull()?.let { pos ->
                " (linha ${String(bruto, Charsets.UTF_8).take(pos).count { it == '\n' } + 1})"
            } ?: ""
            erro("JSON_INVALIDO", "tema.json com erro$linha: confira vírgulas e aspas", "tema.json")
            return Validacao(erros, avisos, null, arquivos)
        }
        if (tema == null) {
            erro("JSON_INVALIDO", "tema.json precisa ser um objeto { … }", "tema.json")
            return Validacao(erros, avisos, null, arquivos)
        }
        val formato = tema["formato"].num()
        if (formato != null && formato > 1) {
            erro("FORMATO_NOVO", "Tema no formato ${Json.numero(formato)}: atualize o Saimo para usar")
            return Validacao(erros, avisos, tema, arquivos)
        }
        for (f in Esquema.validar(tema, contrato.esquema)) erro("ESQUEMA", "${f.first}: ${f.second}", f.first)
        val minimo = tema["appMinimo"] as? String
        if (appVersao != null && minimo != null && versaoMenor(appVersao, minimo)) erro("APP_ANTIGO", "Tema pede o Saimo $minimo")

        // Arquivos
        val cit = citados(tema)
        var fontes = 0; var fundos = 0
        for ((nome, dados) in arquivos) {
            if (nome == "tema.json") continue
            val partes = nome.split('/')
            val ext = nome.substringAfterLast('.', "").lowercase()
            if (partes.size != 2 || PASTAS[partes[0]] == null) {
                if (PROIBIDA.containsMatchIn(nome)) erro("ARQUIVO_PROIBIDO", "Arquivo proibido: $nome", nome)
                else erro("ARQUIVO_PASTA", "Arquivo fora das pastas aceitas: $nome", nome)
                continue
            }
            val (pasta, arq) = partes
            if (ext !in PASTAS.getValue(pasta)) {
                erro("ARQUIVO_PROIBIDO", "Arquivo proibido: $nome (em $pasta/ só ${PASTAS.getValue(pasta).joinToString(", ")})", nome); continue
            }
            if (!NOME.matches(arq)) erro("ARQUIVO_NOME", "Nome inválido: $nome (só minúsculas sem acento, números, - e _)", nome)
            if (nome !in cit && pasta != "previa" && !(arq.contains("@2x") && nome.replace("@2x", "") in cit) && !(ext == "m4a" && nome.removeSuffix(".m4a") + ".ogg" in cit)) {
                aviso("ARQUIVO_SOBRANDO", "Arquivo não usado no tema.json: $nome", nome)
            }
            val real = Midia.tipoReal(dados)
            val extReal = if (ext == "jpeg") "jpg" else ext
            if (real != extReal && !(extReal == "otf" && real == "ttf") && !(extReal == "ttf" && real == "otf") && !(extReal == "m4a" && real == "mp4")) {
                erro("ARQUIVO_TIPO", "$nome não é um ${ext.uppercase()} de verdade${real?.let { " (é ${it.uppercase()})" } ?: ""}", nome); continue
            }
            if (dados.size > LIMITE.getValue(pasta)) erro("TAMANHO", "$nome com ${kb(dados.size)}; o máximo é ${kb(LIMITE.getValue(pasta))}", nome)
            Midia.dimensoes(dados)?.let { d ->
                val dim = "${d.largura}×${d.altura}"
                when (pasta) {
                    "icones" -> { val quer = if (arq.contains("@2x")) 192 else 96
                        if (d.largura != quer || d.altura != quer) erro("DIMENSAO", "$nome com $dim; precisa ser $quer×$quer", nome) }
                    "particulas" -> if (d.largura > 64 || d.altura > 64) erro("DIMENSAO", "$nome com $dim; o máximo é 64×64", nome)
                    "previa" -> if (arq.startsWith("capa") && (d.largura != 1280 || d.altura != 720)) aviso("DIMENSAO", "$nome com $dim; o ideal é 1280×720", nome)
                    else -> if (maxOf(d.largura, d.altura) > 1920 || d.largura.toLong() * d.altura > 1920L * 1080) {
                        erro("DIMENSAO", "$nome com $dim; o máximo é 1920×1080 (ou 1080×1920 em pé)", nome)
                    }
                }
            }
            if (pasta == "fontes") {
                fontes++
                when (val falta = Midia.faltandoNaFonte(dados)) {
                    null -> erro("FONTE_INVALIDA", "$nome não pôde ser lida como fonte", nome)
                    "" -> {}
                    else -> erro("FONTE_ACENTOS", "$nome sem acentos do português (faltam: $falta)", nome)
                }
            }
            if (pasta == "imagens" && arq.contains("fundo")) fundos++
        }
        if (fontes > 3) erro("FONTES_DEMAIS", "$fontes fontes; o máximo é 3")
        if (fundos > 6) aviso("TEMA_PESADO", "$fundos imagens de fundo: tema pesado")
        for (c in cit) if (c !in arquivos) erro("ARQUIVO_FALTA", "Arquivo citado não existe: $c", c)
        if (galeria && arquivos.keys.none { Regex("^previa/capa\\.(jpg|png|webp)$").matches(it) }) {
            erro("PREVIA_FALTA", "Falta previa/capa.jpg (1280×720) para a galeria")
        }

        // Textos
        tema["textos"].obj()?.let { textos ->
            val porIdioma = textos.isNotEmpty() && textos.keys.all { IDIOMA.matches(it) }
            val grupos = if (porIdioma) textos.map { it.key to it.value.obj().orEmpty() } else listOf("" to textos)
            for ((idioma, mapa) in grupos) for ((chave, valor) in mapa) {
                val onde = "textos.${if (idioma.isNotEmpty()) "$idioma." else ""}$chave"
                if (contrato.ehProtegido(chave)) { aviso("TEXTO_PROTEGIDO", "Texto protegido ignorado: $chave", onde); continue }
                val cat = contrato.textos[chave]
                if (cat == null) { aviso("TEXTO_DESCONHECIDO", "Chave de texto desconhecida (ignorada): $chave", onde); continue }
                val formas: Map<String, Any?> = if (valor is String) mapOf("" to valor) else valor.obj().orEmpty()
                for ((forma, t) in formas) {
                    if (t !is String) continue
                    val tem = MARCADOR.findAll(t).map { it.value }.toSortedSet().toList()
                    val precisa = if (forma == "um") emptyList() else cat.marcadores
                    val faltam = precisa.filter { it !in tem }
                    val sobram = tem.filter { it !in cat.marcadores }
                    if (faltam.isNotEmpty()) erro("MARCADOR", "Marcador ${faltam.joinToString(", ")} faltando em $chave", onde)
                    if (sobram.isNotEmpty()) erro("MARCADOR", "Marcador ${sobram.joinToString(", ")} não existe em $chave", onde)
                    val maior = t.split('\n').maxOf { it.length }
                    if (maior > cat.max) aviso("TEXTO_LONGO", "$chave com $maior caracteres; cabe ${cat.max} (será cortado com …)", onde)
                    if (Regex("(?i)<[a-z/][^>]*>").containsMatchIn(t)) erro("TEXTO_HTML", "$chave com HTML; use só texto", onde)
                    if (EMOJI.containsMatchIn(t)) aviso("EMOJI_ROKU", "$chave tem emoji: no Roku e em TVs antigas pode aparecer como quadrado", onde)
                    if (Regex("(?i)https?://|www\\.").containsMatchIn(t)) erro("TEXTO_LINK", "$chave com link; temas não podem ter endereços", onde)
                }
            }
        }

        // Ícones
        tema["icones"].obj()?.keys?.forEach { k ->
            if (k != "estilo" && !contrato.icones.containsKey(k)) aviso("ICONE_DESCONHECIDO", "Ícone desconhecido (ignorado): $k", "icones.$k")
        }

        // Referências de cor
        val nomesCor = tema["cores"].obj().orEmpty().keys + Padrao.PALETAS.getValue("escuro").keys
        for (r in Regex("\"@([a-zA-Z]+)(/\\d+)?\"").findAll(Json.escrever(tema))) {
            if (r.groupValues[1] !in nomesCor) erro("REF_COR", "Cor @${r.groupValues[1]} não existe")
        }

        // Contraste e foco
        val cenarios = mutableListOf(Contexto("tvbox", "inicio") to "geral")
        val telas = tema["telas"].obj().orEmpty()
        for (t in telas.keys) cenarios += Contexto("tvbox", t) to "telas.$t"
        val aparelhos = tema["aparelhos"].obj().orEmpty()
        for (g in aparelhos.keys) APP_DO_GRUPO[g]?.let { cenarios += Contexto(it, "inicio", fraco = g == "fraco") to "aparelhos.$g" }
        val vistos = mutableSetOf<String>()
        for ((ctx, onde) in cenarios) {
            val r = Resolvedor.resolver(tema, ctx, contrato)
            val c = r.cores
            val base = when (val f = c["fundo"]) { is Gradiente -> f.cores.first(); else -> f as String }
            fun checar(txt: String, sobre: String, min: Double, msg: String) {
                val a = c[txt] ?: return; val b = c[sobre] ?: return
                val v = Cores.piorContraste(a, b, base)
                val chave = "$txt/$sobre/$a/$b"
                if (v < min && vistos.add(chave)) {
                    erro("CONTRASTE", "$msg ($onde): contraste ${"%.1f".format(java.util.Locale.ROOT, v)}:1, mínimo ${Json.numero(min)}:1", onde)
                }
            }
            checar("texto", "fundo", 4.5, "Texto pouco legível sobre o fundo")
            checar("texto", "superficie", 4.5, "Texto pouco legível nos cartões")
            checar("primariaTexto", "primaria", 4.5, "Texto dos botões pouco legível")
            checar("foco", "fundo", 3.0, "Foco pouco visível")
            fun legivel(nome: String, texto: String, sobre: Any?, min: Double, msg: String) {
                val v = Cores.piorContraste(texto, sobre ?: return, base)
                if (v < min && vistos.add("$nome/$texto/$sobre")) {
                    erro("CONTRASTE", "$msg ($onde): contraste ${"%.1f".format(java.util.Locale.ROOT, v)}:1, mínimo ${Json.numero(min)}:1", nome)
                }
            }
            for ((nome, b) in r.barras) {
                val tempo = b["tempo"].obj()!!
                if (tempo["posicao"] != "escondido") legivel("barras.$nome.tempo.cor", tempo["cor"] as String,
                    b["painel"].obj()?.get("cor") ?: c["fundo"], 3.0, "Tempo da barra de progresso pouco legível")
                val bt = b["botoes"].obj() ?: continue
                for ((parte, o) in listOf("botoes" to bt, "botoes.foco" to bt["foco"].obj()!!, "botoes.principal" to bt["principal"].obj()!!))
                    (o["icone"] as? String)?.let { legivel("barras.$nome.$parte.icone", it, o["cor"], 3.0, "Ícone dos botões do player pouco visível") }
            }
            // Pular abertura: é texto, então pede o mesmo contraste dos nomes. O herdado de `botoes` já foi conferido acima.
            if (listOf("padrao", "filmes").any { tema["barras"].obj()?.get(it).obj()?.containsKey("pular") == true }) {
                r.barras["filmes"]?.get("pular").obj()?.let { p ->
                    for ((parte, o) in listOf("pular" to p, "pular.foco" to p["foco"].obj()!!))
                        (o["icone"] as? String)?.let { legivel("barras.filmes.$parte.icone", it, o["cor"], 4.5, "Nome do botão de pular pouco legível") }
                }
            }
            r.disposicao?.get("fundo")?.let { f -> (c["texto"] as? String)?.let { legivel("layout.menu.fundo", it, f, 4.5, "Nomes do menu pouco legíveis") } }
            // Ao vivo em painéis: o que se lê precisa aparecer sobre cada caixa.
            r.aoVivo?.let { av ->
                fun conferir(q: String, texto: String, atras: Any, chao: String) {
                    val v = Cores.piorContraste(texto, atras, chao)
                    if (v < 4.5 && vistos.add("aoVivo/$q/$texto/$atras"))
                        erro("CONTRASTE", "Ao vivo: $q pouco legível ($onde): contraste ${"%.1f".format(java.util.Locale.ROOT, v)}:1, mínimo 4.5:1", "layout.aoVivo")
                }
                fun sobre(caixa: Any, fundo: Any) = Cores.compor(Cores.media(caixa), Cores.compor(Cores.media(fundo), Cores.compor(base, "#000000FF")))
                for (nome in listOf("categorias", "canais", "programa")) av.paineis[nome]?.let { p ->
                    conferir("título do painel $nome", av.titulo, p.fundo, base)
                    conferir("texto secundário do painel $nome", av.secundario, p.fundo, base)
                    conferir("destaque do painel $nome", av.destaque, p.fundo, base)
                }
                val g = av.categoria; val k = av.canal
                av.paineis["categorias"]?.let { p -> for ((q, e) in listOf("categoria" to g.parado, "categoria.atual" to g.atual, "categoria.foco" to g.foco)) conferir(q, e.texto, sobre(e.fundo, p.fundo), "#000000FF") }
                av.paineis["canais"]?.let { p -> for ((q, e) in listOf("canal" to k.parado, "canal.atual" to k.atual, "canal.foco" to k.foco)) conferir(q, e.texto, sobre(e.fundo, p.fundo), "#000000FF") }
                for ((q, par) in listOf("categoria" to (g.parado to g.foco), "canal" to (k.parado to k.foco)))
                    if (par.first.fundo == par.second.fundo && par.first.borda == par.second.borda && vistos.add("foco/$q"))
                        erro("FOCO_INVISIVEL", "Ao vivo: $q em foco fica igual a parada; mude fundo ou borda de $q.foco", "layout.aoVivo.$q.foco")
            }
            val escala = r.foco["escala"].num() ?: 1.0
            val borda = r.foco["borda"].obj()?.get("largura").num() ?: 0.0
            val brilho = r.foco["brilho"].obj()?.get("intensidade").num() ?: 0.0
            if (!(borda >= 2 || escala >= 1.05 || brilho >= 0.4)) {
                erro("FOCO_INVISIVEL", "Foco invisível ($onde): use borda ≥ 2, escala ≥ 1,05 ou brilho ≥ 0,4", onde)
            }
        }

        // `posicao` é do formato antigo: nunca mudou o menu de lugar.
        tema["layout"].obj()?.get("menu").obj()?.let {
            if ("posicao" in it && "lugar" !in it) aviso("MENU_POSICAO", "layout.menu.posicao não muda nada; para mudar o menu de lugar use layout.menu.lugar", "layout.menu.posicao")
        }

        // Partículas, piscar, vídeo
        val listas = mutableListOf<Pair<String, Any?>>("efeitosFundo" to tema["efeitosFundo"])
        for ((t, v) in telas) listas += "telas.$t.efeitosFundo" to v.obj()?.get("efeitosFundo")
        for ((g, v) in aparelhos) listas += "aparelhos.$g.efeitosFundo" to v.obj()?.get("efeitosFundo")
        for ((onde, lista) in listas) {
            val l = lista.lista() ?: continue
            val porTela = LinkedHashMap<String, Double>()
            for (item in l) {
                val e = item.obj() ?: continue
                if (Resolvedor.frequenciaPisca(e) > 3) erro("PISCA", "$onde: ${e["efeito"]} pisca rápido demais (mais de 3 vezes por segundo)", onde)
                val ts = when (val t = e["telas"]) { "todas" -> TELAS; is List<*> -> t.filterIsInstance<String>(); else -> listOf("inicio") }
                val n = if (e["efeito"] == "passante") 1.0 else e["quantidade"].num() ?: 40.0
                for (t in ts) porTela[t] = (porTela[t] ?: 0.0) + n
            }
            for ((t, n) in porTela) if (n > 120) erro("PARTICULAS", "Partículas demais em $t (${Json.numero(n)}); some até 120", onde)
        }
        val fundosTema = tema["fundos"].obj().orEmpty()
        for ((t, fv) in fundosTema) {
            val f = fv.obj() ?: continue
            if (f["video"] is String) {
                if (f["imagem"] !is String && fundosTema["padrao"].obj()?.get("imagem") !is String) {
                    erro("VIDEO_SEM_IMAGEM", "fundos.$t: vídeo precisa de uma imagem também (aparelhos sem vídeo usam a imagem)", "fundos.$t")
                }
                val n = tema["efeitosFundo"].lista().orEmpty().sumOf { it.obj()?.get("quantidade").num() ?: 40.0 }
                if (n > 40) aviso("VIDEO_PARTICULAS", "Vídeo de fundo com ${Json.numero(n)} partículas: pode pesar em TV Box", "fundos.$t")
            }
        }
        return Validacao(erros, avisos, tema, arquivos)
    }
}

/** Validador de JSON Schema enxuto (as palavras usadas em tema.schema.json). Tradução de esquema.ts. */
object Esquema {
    fun validar(valor: Any?, esq: Map<String, Any?>, raiz: Map<String, Any?> = esq, caminho: String = ""): List<Pair<String, String>> {
        val f = mutableListOf<Pair<String, String>>()
        fun add(msg: String) { f += (caminho.ifEmpty { "(raiz)" }) to msg }
        (esq["\$ref"] as? String)?.let { ref ->
            var alvo: Any? = raiz
            for (k in ref.removePrefix("#/").split('/')) alvo = alvo.obj()?.get(k)
            return validar(valor, alvo.obj().orEmpty(), raiz, caminho)
        }
        esq["anyOf"].lista()?.let { opcoes ->
            if (opcoes.none { validar(valor, it.obj().orEmpty(), raiz, caminho).isEmpty() }) add("valor fora do formato aceito")
            return f
        }
        esq["not"].obj()?.let { if (validar(valor, it, raiz, caminho).isEmpty()) add("valor não permitido") }
        if (esq.containsKey("const") && valor != esq["const"]) add("precisa ser ${Json.escrever(esq["const"])}")
        esq["enum"].lista()?.let { en ->
            if (en.none { it == valor }) add("valor ${Json.escrever(valor)} não aceito; use: ${en.joinToString(", ") { Json.escrever(it) }}")
        }
        val tipo = when (valor) {
            null -> "null"; is List<*> -> "array"; is Map<*, *> -> "object"; is String -> "string"; is Boolean -> "boolean"
            is Double -> if (valor == Math.floor(valor) && !valor.isInfinite()) "integer" else "number"
            else -> "?"
        }
        (esq["type"] as? String)?.let { t ->
            if (!(t == tipo || (t == "number" && tipo == "integer"))) { add("precisa ser $t"); return f }
        }
        when (valor) {
            is String -> {
                esq["minLength"].num()?.let { if (valor.length < it) add("mínimo de ${Json.numero(it)} caracteres") }
                esq["maxLength"].num()?.let { if (valor.length > it) add("máximo de ${Json.numero(it)} caracteres") }
                (esq["pattern"] as? String)?.let { if (!Regex(it).containsMatchIn(valor)) add("formato inválido: ${Json.escrever(valor)}") }
            }
            is Double -> {
                esq["minimum"].num()?.let { if (valor < it) add("mínimo ${Json.numero(it)}") }
                esq["maximum"].num()?.let { if (valor > it) add("máximo ${Json.numero(it)}") }
            }
            is List<*> -> {
                esq["minItems"].num()?.let { if (valor.size < it) add("mínimo de ${Json.numero(it)} itens") }
                esq["maxItems"].num()?.let { if (valor.size > it) add("máximo de ${Json.numero(it)} itens") }
                if (esq["uniqueItems"] == true && valor.map { Json.escrever(it) }.toSet().size != valor.size) add("itens repetidos")
                esq["items"].obj()?.let { s -> valor.forEachIndexed { i, x -> f += validar(x, s, raiz, "$caminho[$i]") } }
            }
            is Map<*, *> -> {
                for (r in esq["required"].lista().orEmpty()) if (!valor.containsKey(r)) add("campo obrigatório \"$r\" faltando")
                esq["maxProperties"].num()?.let { if (valor.size > it) add("máximo de ${Json.numero(it)} itens") }
                val props = esq["properties"].obj().orEmpty()
                for ((k, v) in valor) {
                    val c = if (caminho.isEmpty()) "$k" else "$caminho.$k"
                    val p = props[k.toString()].obj()
                    if (p != null) f += validar(v, p, raiz, c)
                    else esq["additionalProperties"].obj()?.let { f += validar(v, it, raiz, c) }
                }
            }
        }
        return f
    }
}
