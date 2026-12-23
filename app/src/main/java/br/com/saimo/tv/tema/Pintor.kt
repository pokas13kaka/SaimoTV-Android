package br.com.saimo.tv.tema

import android.animation.ValueAnimator
import android.app.Activity
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.DrawableContainer
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.os.Build
import android.os.SystemClock
import android.util.TypedValue
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.view.Window
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.recyclerview.widget.RecyclerView
import br.com.saimo.tv.R
import br.com.saimo.tv.TamanhoDaTela
import kotlin.math.max

/**
 * Aplica o tema do perfil às telas já existentes, sem reescrever os layouts:
 *
 * - **Cores:** troca as cores do tema padrão do Saimo (colors.xml) pelas do tema,
 *   em textos, fundos (cor e forma), ícones e barras de progresso.
 * - **Textos:** quem mostra um texto do catálogo (docs/temas/textos.json) com o
 *   texto padrão passa a mostrar o do tema (com os marcadores preenchidos).
 * - **Fontes e escala** do tema.
 * - **Fundo** (cor, gradiente, imagem, escurecer) na janela; **efeitos de fundo**
 *   atrás e na frente do conteúdo; **efeitos de botão** por cima de tudo.
 * - **Foco** (TV): contorno com cor, largura, brilho e animação do tema.
 * - **Saída de emergência**: segurar Voltar 5 s em Ajustes ou Temas volta ao padrão.
 *
 * Telas novas da RecyclerView são pintadas a cada layout (no máximo uma vez
 * por quadro). Nada disso roda com o tema padrão.
 */
object Pintor {
    private const val TAG_ATRAS = "saimo-tema-atras"
    private const val TAG_FRENTE = "saimo-tema-frente"
    private val SOLIDAS = setOf("fundo", "superficie", "superficieAlta")
    private const val TAG_FOCO = "saimo-tema-foco"
    private const val TAG_ACUMULO = "saimo-tema-acumulo"
    private const val TAG_VIDEO = "saimo-tema-video"
    private const val NADA = 1 // cor que nunca é pedida: "ainda não pintei"

    /** Atividade → tela do guia (seção 8.2). */
    fun tela(a: Activity): String = when (a.javaClass.simpleName) {
        "PerfisActivity" -> "perfis"
        "EscolhaActivity", "CelularActivity" -> "inicio"
        "GradeActivity", "GuideActivity" -> "guia"
        "OnDemandActivity", "PaginaActivity" -> "filmes"
        "NovelinhasActivity" -> "series"
        "RadiosActivity", "CelularRadioActivity" -> "radios"
        "EventosActivity", "CelularEventosActivity" -> "eventos"
        "BuscaActivity" -> "busca"
        "FichaActivity", "CelularFichaActivity", "AtorActivity" -> "detalhes"
        "AjustesActivity", "AcessibilidadeActivity", "AddonsTela" -> "ajustes"
        "TemasActivity" -> "temas"
        "CelularContaActivity" -> "conta"
        // Ao vivo (MainActivity) é tela de vídeo: nada do tema fica em cima.
        "MainActivity", "PlayerActivity", "CelularPlayerActivity", "NovelinhaPlayerActivity" -> "player"
        "RemotoActivity" -> "controleRemoto"
        else -> "inicio"
    }

    // ---- ganchos do SaimoApp ----

    fun aoCriar(a: Activity) {
        runCatching { Temas.resolvido(a, tela(a))?.let { Arranjo.transicao(a, it) } }
        val janela = a.window ?: return
        val atual = janela.callback ?: return
        if (atual !is Interceptador) janela.callback = Interceptador(atual, a)
    }

    fun aoRetomar(a: Activity) {
        runCatching { pintar(a) }.onFailure { android.util.Log.w("SaimoTema", "falhou ao pintar ${a.javaClass.simpleName}", it) }
    }

    // ---- cores do tema padrão → papel no tema ----

    private val TEXTO = mapOf(
        0xFFFFFFFF.toInt() to "texto", 0xFFA8B4C0.toInt() to "textoSecundario", 0x66FFFFFF to "textoDesativado",
        0xFF4FE3D0.toInt() to "primaria", 0xFFFF4D4F.toInt() to "aoVivo", 0xFF0B0E14.toInt() to "primariaTexto",
        0xFF8E7CF4.toInt() to "primaria", 0xFF7FF0E2.toInt() to "primaria", 0xFF2BB8A6.toInt() to "primaria",
    )
    private val FUNDO = mapOf(
        0xFF0B0E14.toInt() to "fundo", 0xD90B0E14.toInt() to "superficie", 0xF00B0E14.toInt() to "superficie",
        0xE60B0E14.toInt() to "superficie", 0xB80E131C.toInt() to "superficie", 0xD9121824.toInt() to "superficie",
        0xFF7FF0E2.toInt() to "primaria", 0xFF2BB8A6.toInt() to "primaria", 0x2E6366F1 to "selecao", 0x616366F1 to "borda",
        0x14FFFFFF to "superficieAlta", 0xFF4FE3D0.toInt() to "primaria", 0x334FE3D0 to "selecao",
        0x664FE3D0 to "borda", 0x594FE3D0 to "borda", 0xFFFF4D4F.toInt() to "aoVivo", 0xFF0B0F2A.toInt() to "fundo",
    )
    private val ICONE = mapOf(0xFFFFFFFF.toInt() to "texto", 0xFFA8B4C0.toInt() to "textoSecundario", 0xFF4FE3D0.toInt() to "primaria",
        0xFF7FF0E2.toInt() to "primaria", 0xFF2BB8A6.toInt() to "primaria", 0xFF8E7CF4.toInt() to "primaria")

    private fun quaseBranco(c: Int) = (c ushr 24) > 0 && ((c shr 16) and 0xFF) >= 0xE6 && ((c shr 8) and 0xFF) >= 0xE6 && (c and 0xFF) >= 0xE6

    /** Cor de texto do padrão → a do tema. Branco com transparência vira o texto do tema com a mesma transparência. */
    private fun textoDoTema(c: Int, p: Pintura): Int? {
        TEXTO[c]?.let { return p.cor(it) }
        if (quaseBranco(c)) {
            // Em tema claro, texto esmaecido do padrão (alfa baixo) some no fundo claro: piso de 60%.
            val alfa = if (p.r.base == "claro") maxOf(c ushr 24, 0x99) else c ushr 24
            return p.cor("texto")?.let { (alfa shl 24) or (it and 0xFFFFFF) }
        }
        return null
    }

    /** Branco sólido de item focado (aba, botão) → cor do texto do tema: no claro vira escuro, no escuro continua branco. */
    private fun preenchimentoFoco(c: Int, emEstados: Boolean, p: Pintura): Int? =
        if (emEstados && c == 0xFFFFFFFF.toInt()) p.cor("texto") else null

    /** Véu branco translúcido (botões, chips, cartões) → véu da cor do texto do tema. */
    private fun veuDoTema(c: Int, p: Pintura): Int? {
        if (!quaseBranco(c) || (c ushr 24) >= 0xB0) return null
        return p.cor("texto")?.let { ((c ushr 24) shl 24) or (it and 0xFFFFFF) }
    }

    private class Pintura(val r: TemaResolvido, val c: Context, private val janela: Boolean = false) {
        var secao = "filmes"
        /** A TV desenha o foco com o contorno do tema (ver FocoDoTema). */
        val anelDoTema = Temas.app(c) != "celular" && !TamanhoDaTela.atual(c).focoForte && ((r.foco["borda"].obj()?.get("largura") as? Double) ?: 2.0) > 0
        val textos = Textos.de(r, Contrato.doApp(c))
        val fonteTitulo: Typeface? = Temas.fonte(c, r.fontes["titulo"])
        val fonteTexto: Typeface? = Temas.fonte(c, r.fontes["texto"])
        fun cor(nome: String, alfaOriginal: Int? = null): Int? {
            val v = r.argb(nome) ?: return null
            // Janela é para ler: o fundo dela não deixa ver a tela de trás, mesmo com a superfície do tema translúcida.
            if (janela && nome in SOLIDAS && (alfaOriginal ?: 0) >= 0xE0) return v or (0xFF shl 24)
            // Superfícies translúcidas do padrão (cartões por cima de imagens) mantêm a transparência.
            return if (alfaOriginal != null && (v ushr 24) == 0xFF && alfaOriginal < 0xFF) (alfaOriginal shl 24) or (v and 0xFFFFFF) else v
        }
        fun gradiente(nome: String): Gradiente? = r.cores[nome] as? Gradiente
    }

    private fun pintar(a: Activity) {
        val conteudo = a.findViewById<ViewGroup>(android.R.id.content) ?: return
        val tela = tela(a)
        val r = Temas.resolvido(a, tela)
        val decor = a.window?.decorView as? ViewGroup
        if (r == null) {
            // Tema padrão: some com as camadas que um tema anterior deixou.
            conteudo.findViewWithTag<View>(TAG_ATRAS)?.let { conteudo.removeView(it) }
            conteudo.findViewWithTag<View>(TAG_FRENTE)?.let { conteudo.removeView(it) }
            conteudo.findViewWithTag<View>(TAG_ACUMULO)?.let { conteudo.removeView(it) }
            conteudo.findViewWithTag<View>(TAG_VIDEO)?.let { conteudo.removeView(it) }
            decor?.findViewWithTag<View>(TAG_FOCO)?.let { decor.removeView(it) }
            return
        }
        // Nada em cima de vídeo: nas telas de vídeo (e em qualquer uma que esteja
        // tocando um) não entra neve, partículas, acúmulo, vídeo de fundo nem brilho.
        if (tela == "player" || temVideo(conteudo)) {
            tirarCamadas(conteudo, decor)
            // Fora do player, o menu de cima continua com a neve acumulada (não fica em cima do vídeo).
            val ac = r.acumulo
            if (tela != "player" && ac != null && "menu" in ac.em) {
                val acc = NeveAcumulada(a, conteudo).also {
                    it.tag = TAG_ACUMULO; it.somenteMenu = true
                    conteudo.addView(it, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
                }
                acc.configurar(ac, ac.imagem?.let { Temas.bitmap(a, it) })
                acc.bringToFront()
            }
            pintarTela(a, Pintura(r, a), conteudo)
            return
        }
        val p = Pintura(r, a).also { it.secao = Arranjo.secaoDe(a, r) }
        val raiz = (0 until conteudo.childCount).map { conteudo.getChildAt(it) }.firstOrNull { it.tag != TAG_ATRAS && it.tag != TAG_FRENTE && it.tag != TAG_ACUMULO && it.tag != TAG_VIDEO }
        val player = tela == "player"

        if (!player) {
            a.window?.setBackgroundDrawable(FundoDoTema(a, r))
            conteudo.background = null
        }

        // Vídeo de fundo, atrás de tudo (o resolvedor só deixa onde o aparelho aguenta).
        val video = if (player) null else (r.fundo["video"] as? String)?.let { Temas.arquivo(a, it) }
        val videoAtual = conteudo.findViewWithTag<VideoDeFundo>(TAG_VIDEO)
        if (videoAtual != null && videoAtual.arquivo != video) conteudo.removeView(videoAtual)
        if (video != null && videoAtual?.arquivo != video) {
            val escurecer = (r.fundo["escurecer"] as? Double ?: 0.0).coerceIn(0.0, 0.9)
            val veu = ((escurecer * 255).toInt() shl 24) or ((r.argb("sobreposicao") ?: 0) and 0xFFFFFF)
            conteudo.addView(VideoDeFundo(a, video, veu).also { it.tag = TAG_VIDEO }, 0,
                FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        }

        // Camadas de efeitos
        val tv = Temas.app(a) != "celular"
        val atras = r.efeitosFundo.filter { it.camada == "atras" }
        val frente = r.efeitosFundo.filter { it.camada == "frente" }
        val nivel = Temas.nivelPeso(a)
        fun camada(tag: String, indice: Int?): Particulas {
            (conteudo.findViewWithTag<View>(tag) as? Particulas)?.let { return it }
            val v = Particulas(a, tv) { Temas.bitmap(a, it) }
            v.tag = tag
            v.isClickable = false; v.isFocusable = false
            v.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            val lp = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
            if (indice != null) conteudo.addView(v, indice, lp) else conteudo.addView(v, lp)
            v.aoPesar = { n ->
                Temas.guardarPeso(a, n)
                if (n == 2) Toast.makeText(a, "Efeitos reduzidos para manter o app rápido", Toast.LENGTH_SHORT).show()
            }
            return v
        }
        if (!player && atras.isNotEmpty()) camada(TAG_ATRAS, if (video != null) 1 else 0).definirFundo(atras, nivel)
        else conteudo.findViewWithTag<View>(TAG_ATRAS)?.let { conteudo.removeView(it) }
        // Neve acumulada em cima dos itens (acima do conteúdo, abaixo dos flocos da frente).
        val acumulo = r.acumulo
        if (!player && acumulo != null) {
            val acc = conteudo.findViewWithTag<NeveAcumulada>(TAG_ACUMULO) ?: NeveAcumulada(a, conteudo).also {
                it.tag = TAG_ACUMULO
                conteudo.addView(it, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
            }
            acc.configurar(acumulo, acumulo.imagem?.let { Temas.bitmap(a, it) })
            acc.bringToFront()
        } else conteudo.findViewWithTag<View>(TAG_ACUMULO)?.let { conteudo.removeView(it) }
        if (frente.isNotEmpty() || r.efeitosBotao.isNotEmpty() || acumulo != null) {
            val f = camada(TAG_FRENTE, null)
            f.definirFundo(if (player) emptyList() else frente, nivel)
            f.bringToFront()
        } else conteudo.findViewWithTag<View>(TAG_FRENTE)?.let { conteudo.removeView(it) }

        // Foco do tema (TV), menos quando o "foco reforçado" de acessibilidade está ligado.
        if (decor != null) {
            val existente = decor.findViewWithTag<FocoDoTema>(TAG_FOCO)
            if (tv && !TamanhoDaTela.atual(a).focoForte) {
                val f = existente ?: FocoDoTema(a).also {
                    it.tag = TAG_FOCO
                    decor.addView(it, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
                }
                f.configurar(r)
                f.bringToFront()
            } else existente?.let { decor.removeView(it) }
        }

        // Janelas que a tela abre (diálogos, menus): quando a tela perde o foco da
        // janela, alguma abriu por cima — pinta as janelas novas desta tela.
        if (decor != null && decor.getTag(R.id.temaVigia) == null) {
            decor.setTag(R.id.temaVigia, true)
            decor.viewTreeObserver.addOnWindowFocusChangeListener { temFoco ->
                if (!temFoco) decor.postDelayed({ runCatching { pintarJanelas(a) } }, 80)
            }
            // Acúmulo que cai ao focar (cairAo: foco).
            decor.viewTreeObserver.addOnGlobalFocusChangeListener { _, novo ->
                if (novo != null) conteudo.findViewWithTag<NeveAcumulada>(TAG_ACUMULO)?.derrubar(novo, "foco")
            }
        }

        // Cores, textos e fontes agora e a cada layout (itens novos de listas).
        if (raiz != null) {
            percorrer(raiz, p, conteudo.width, conteudo.height, !player)
            val vigia = raiz.getTag(R.id.temaVigia) as? Vigia
            if (vigia == null || vigia.r !== r) {
                vigia?.let { raiz.viewTreeObserver.removeOnGlobalLayoutListener(it) }
                val novo = Vigia(raiz, p, conteudo, !player)
                raiz.setTag(R.id.temaVigia, novo)
                raiz.viewTreeObserver.addOnGlobalLayoutListener(novo)
            }
        }
    }

    /** Raízes de todas as janelas do app (WindowManagerGlobal; métodos que o Android deixa usar). */
    private fun raizes(): List<View> = runCatching {
        val c = Class.forName("android.view.WindowManagerGlobal")
        val g = c.getMethod("getInstance").invoke(null)
        @Suppress("UNCHECKED_CAST") val nomes = c.getMethod("getViewRootNames").invoke(g) as Array<String>
        val m = c.getMethod("getRootView", String::class.java)
        nomes.mapNotNull { m.invoke(g, it) as? View }
    }.getOrDefault(emptyList())

    private fun dona(v: View): Activity? {
        var c: Context? = v.context
        while (c is android.content.ContextWrapper) { if (c is Activity) return c; c = c.baseContext }
        return null
    }

    private fun pintarJanelas(a: Activity) {
        val r = Temas.resolvido(a, tela(a)) ?: return
        val p = Pintura(r, a, janela = true)
        val tv = Temas.app(a) != "celular" && tela(a) != "player"
        for (raiz in raizes()) {
            if (raiz === a.window?.decorView || dona(raiz) !== a || !raiz.isAttachedToWindow) continue
            percorrer(raiz, p, 0, 0, false)
            if (r.materiais["janelas"]?.tipo != "liso") {
                // O painel da janela: o primeiro filho com fundo.
                var painel: View? = raiz
                repeat(5) { if (painel?.background == null || painel === raiz) painel = (painel as? ViewGroup)?.getChildAt(0) ?: painel }
                painel?.takeIf { it !== raiz && it.getTag(R.id.temaArranjo) == null }?.let { Arranjo.material(r, "janelas", it); it.setTag(R.id.temaArranjo, r) }
            }
            if (raiz.getTag(R.id.temaVigia) !is Vigia) {
                val v = Vigia(raiz, p, raiz as? ViewGroup ?: continue, false)
                raiz.setTag(R.id.temaVigia, v)
                raiz.viewTreeObserver.addOnGlobalLayoutListener(v)
                if (tv && raiz is FrameLayout && !TamanhoDaTela.atual(a).focoForte) {
                    raiz.addView(FocoDoTema(a).also { it.tag = TAG_FOCO; it.configurar(r) },
                        FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
                }
            }
        }
    }

    /** Há um player (ou trailer) na tela? O vídeo de fundo do próprio tema não conta. */
    private fun temVideo(v: View): Boolean {
        if (v is VideoDeFundo) return false
        if (v is androidx.media3.ui.PlayerView) return v.isShown && v.player != null
        if (v is ViewGroup) for (i in 0 until v.childCount) if (temVideo(v.getChildAt(i))) return true
        return false
    }

    private fun tirarCamadas(conteudo: ViewGroup, decor: ViewGroup?) {
        for (tag in listOf(TAG_ATRAS, TAG_FRENTE, TAG_ACUMULO, TAG_VIDEO)) conteudo.findViewWithTag<View>(tag)?.let { conteudo.removeView(it) }
        decor?.findViewWithTag<View>(TAG_FOCO)?.let { decor.removeView(it) }
    }

    /** Só cores, textos e fontes (painéis do player continuam no tema, sem efeitos). */
    private fun pintarTela(a: Activity, p: Pintura, conteudo: ViewGroup) {
        val raiz = (0 until conteudo.childCount).map { conteudo.getChildAt(it) }.firstOrNull() ?: return
        percorrer(raiz, p, conteudo.width, conteudo.height, false)
        val vigia = raiz.getTag(R.id.temaVigia) as? Vigia
        if (vigia == null || vigia.r !== p.r) {
            vigia?.let { raiz.viewTreeObserver.removeOnGlobalLayoutListener(it) }
            val novo = Vigia(raiz, p, conteudo, false)
            raiz.setTag(R.id.temaVigia, novo)
            raiz.viewTreeObserver.addOnGlobalLayoutListener(novo)
        }
    }

    private class Vigia(val raiz: View, val p: Pintura, val conteudo: ViewGroup, val fundoLivre: Boolean) : ViewTreeObserver.OnGlobalLayoutListener {
        val r get() = p.r
        private var marcado = false
        override fun onGlobalLayout() {
            if (marcado) return
            marcado = true
            raiz.post {
                marcado = false
                runCatching {
                    // Um trailer começou depois de pintar: as camadas saem.
                    if (fundoLivre && temVideo(conteudo)) tirarCamadas(conteudo, conteudo.rootView as? ViewGroup)
                    percorrer(raiz, p, conteudo.width, conteudo.height, fundoLivre)
                }
            }
        }
    }

    /** O que o Pintor pôs em cada vista: [texto, fundo, ícone, progresso, tamanho do texto*100]. */
    private fun marcas(v: View): IntArray =
        (v.getTag(R.id.temaPintado) as? IntArray) ?: IntArray(6) { NADA }.also { if (v.getTag(R.id.temaPintado) == null) v.setTag(R.id.temaPintado, it) }

    private fun percorrer(v: View, p: Pintura, lw: Int, lh: Int, fundoLivre: Boolean) {
        if (v is Particulas || v is NeveAcumulada || v is VideoDeFundo || v.tag == TAG_FOCO || v.getTag(R.id.temaBotao) != null) return
        val m = marcas(v)
        // Organização pedida pelo tema (menu, capas em cartões ou lista, vidro, entrada).
        if (v.id == R.id.menuGlobalAbas && v is android.widget.LinearLayout) {
            Arranjo.menu(p.c, p.r, v)
            (v.parent?.parent as? View)?.takeIf { it.getTag(R.id.temaArranjo) == null }?.let {
                if (p.r.materiais["menu"]?.tipo != "liso" && p.r.disposicao?.get("fundo") == null) { Arranjo.material(p.r, "menu", it); it.setTag(R.id.temaArranjo, p.r) }
            }
        }
        if (v.id == R.id.capaNome) (v.parent as? android.widget.LinearLayout)?.let { Arranjo.capa(p.r, p.secao, it) }
        if (v is RecyclerView) {
            Arranjo.grade(p.r, p.secao, v)
            Arranjo.entrada(p.r, v)
        }
        if ((v.parent as? View)?.id == R.id.playerBotoes && v.getTag(R.id.temaArranjo) !== p.r) { v.setTag(R.id.temaArranjo, p.r); Arranjo.botaoDoPlayer(p.r, v) }
        // Fundo
        v.background?.let { bg ->
            val grande = fundoLivre && lw > 0 && v.width >= lw * 0.85f && v.height >= lh * 0.85f
            // Fundo de tela inteira do app (cor lisa do TV Box ou a imagem "aurora" do celular): sai, para o fundo do tema aparecer.
            val fundoDoApp = bg is ColorDrawable && (FUNDO[bg.color] == "fundo" || bg.color == p.cor("fundo")) ||
                bg is android.graphics.drawable.BitmapDrawable || bg is LayerDrawable && (0 until bg.numberOfLayers).any { bg.getDrawable(it) is android.graphics.drawable.BitmapDrawable }
            if (grande && fundoDoApp) {
                v.background = null // deixa ver o fundo do tema e as partículas de trás
            } else if (m[1] == NADA || m[1] != corDe(bg)) {
                if (recolorir(bg, p)) m[1] = corDe(v.background) ?: NADA
            }
            if (p.anelDoTema && v.getTag(R.id.temaSemContorno) !== bg) { v.setTag(R.id.temaSemContorno, bg); tirarContornoDeFoco(bg) }
        }
        when (v) {
            is TextView -> {
                val cs = v.textColors
                if (!cs.isStateful && cs.defaultColor != m[0]) {
                    textoDoTema(cs.defaultColor, p)?.let { v.setTextColor(it); m[0] = it }
                } else if (cs.isStateful && cs.defaultColor != m[0]) {
                    // Com estados (foco): cada cor passa pelo mesmo mapa.
                    val foco = intArrayOf(android.R.attr.state_focused)
                    val sel = intArrayOf(android.R.attr.state_selected)
                    val lista = listOf(foco, sel).map { it to cs.getColorForState(it, cs.defaultColor) }
                    val novoPadrao = textoDoTema(cs.defaultColor, p)
                    if (novoPadrao != null) {
                        val estados = lista.map { (s, c) -> s to (textoDoTema(c, p) ?: c) }
                        val nova = ColorStateList(
                            (estados.map { it.first } + listOf(intArrayOf())).toTypedArray(),
                            (estados.map { it.second } + novoPadrao).toIntArray())
                        v.setTextColor(nova); m[0] = nova.defaultColor
                    }
                }
                // Ícones embutidos no texto (botões, abas do menu).
                if (Build.VERSION.SDK_INT >= 23) v.compoundDrawableTintList?.let { ct ->
                    if (ct.defaultColor != m[5] && (quaseBranco(ct.defaultColor) || TEXTO.containsKey(ct.defaultColor))) {
                        val estados = listOf(intArrayOf(android.R.attr.state_focused), intArrayOf(android.R.attr.state_selected))
                        fun mapa(c: Int) = textoDoTema(c, p) ?: c
                        val nova = ColorStateList((estados + listOf(intArrayOf())).toTypedArray(),
                            (estados.map { mapa(ct.getColorForState(it, ct.defaultColor)) } + mapa(ct.defaultColor)).toIntArray())
                        v.compoundDrawableTintList = nova; m[5] = nova.defaultColor
                    }
                }
                // Vetores brancos do padrão sem tinta (ícone ao lado do texto): no claro, tingem com o texto do tema.
                if (p.r.base == "claro" && m[5] == NADA) {
                    val ds = v.compoundDrawablesRelative.filterNotNull() + v.compoundDrawables.filterNotNull()
                    if (ds.isNotEmpty() && (Build.VERSION.SDK_INT < 23 || v.compoundDrawableTintList == null)) {
                        p.cor("texto")?.let { c ->
                            val foco = p.cor("fundo") ?: c
                            val lista = ColorStateList(arrayOf(intArrayOf(android.R.attr.state_focused), intArrayOf()), intArrayOf(foco, c))
                            ds.forEach { it.mutate().setTintList(lista) }; m[5] = c
                        }
                    }
                }
                p.textos.aplicar(v)
                val titulo = v.typeface?.isBold == true || v.textSize >= 20 * v.resources.displayMetrics.scaledDensity
                val f = if (titulo) p.fonteTitulo ?: p.fonteTexto else p.fonteTexto
                if (f != null) {
                    // Typeface.create guarda em cache: mesma fonte e estilo = mesmo objeto.
                    val novo = Typeface.create(f, v.typeface?.style ?: Typeface.NORMAL)
                    if (v.typeface !== novo) v.typeface = novo
                }
                val escala = p.r.escala.toFloat()
                if (escala != 1f && (v.textSize * 100).toInt() != m[4]) {
                    v.setTextSize(TypedValue.COMPLEX_UNIT_PX, v.textSize * escala)
                    m[4] = (v.textSize * 100).toInt()
                }
            }
            is ImageView -> {
                val t = v.imageTintList
                if (t != null && t.isStateful && t.defaultColor != m[2] && quaseBranco(t.defaultColor)) {
                    val estados = listOf(intArrayOf(android.R.attr.state_focused), intArrayOf(android.R.attr.state_selected))
                    val cores = estados.map { textoDoTema(t.getColorForState(it, t.defaultColor), p) ?: t.getColorForState(it, t.defaultColor) }
                    val padrao = textoDoTema(t.defaultColor, p)
                    if (padrao != null) {
                        val nova = ColorStateList((estados + listOf(intArrayOf())).toTypedArray(), (cores + padrao).toIntArray())
                        v.imageTintList = nova; m[2] = nova.defaultColor
                    }
                } else if (t != null && !t.isStateful && t.defaultColor != m[2]) {
                    (ICONE[t.defaultColor]?.let { p.cor(it) } ?: if (quaseBranco(t.defaultColor)) textoDoTema(t.defaultColor, p) else null)
                        ?.let { v.imageTintList = ColorStateList.valueOf(it); m[2] = it }
                }
            }
            is ProgressBar -> {
                BarraDoTema.aplicar(p.r, v)
                // A rodinha de carregando também é da cor do tema.
                v.indeterminateTintList?.takeIf { v.isIndeterminate && FUNDO[it.defaultColor] == "primaria" }
                    ?.let { p.cor("primaria")?.let { c -> v.indeterminateTintList = ColorStateList.valueOf(c) } }
                val t = v.progressTintList
                if (t != null && !t.isStateful && t.defaultColor != m[3] && FUNDO[t.defaultColor] == "primaria") {
                    p.cor("progresso")?.let { v.progressTintList = ColorStateList.valueOf(it); m[3] = it }
                }
            }
        }
        if (v is ViewGroup) {
            // O próprio tema pode tirar ou mudar filhos de lugar no caminho (nome sobre a capa, tempo embaixo da barra).
            var i = 0
            while (i < v.childCount) { v.getChildAt(i)?.let { percorrer(it, p, lw, lh, fundoLivre) }; i++ }
        }
    }

    /** O anel do tema já marca o foco: o contorno de sempre, por dentro dele, faria dois anéis. */
    private fun tirarContornoDeFoco(d: Drawable) {
        if (d !is android.graphics.drawable.StateListDrawable) return
        d.mutate()
        val antes = d.state
        d.state = intArrayOf(android.R.attr.state_focused, android.R.attr.state_enabled)
        val focado = d.current
        d.state = antes
        if (focado !== d.current || android.R.attr.state_focused in antes) (focado as? GradientDrawable)?.setStroke(0, 0)
    }

    private fun corDe(d: Drawable?): Int? = when (d) {
        is ColorDrawable -> d.color
        is GradientDrawable -> if (Build.VERSION.SDK_INT >= 24) d.color?.defaultColor else null
        else -> null
    }

    /** Troca as cores do padrão dentro de um Drawable (cor, forma, camadas e estados). */
    private fun recolorir(d: Drawable, p: Pintura, emEstados: Boolean = false): Boolean {
        var mudou = false
        when (d) {
            is ColorDrawable -> {
                val nome = FUNDO[d.color]
                val nova = if (nome != null) p.cor(nome, d.color ushr 24) else veuDoTema(d.color, p) ?: preenchimentoFoco(d.color, emEstados, p)
                if (nova != null) { d.mutate(); d.color = nova; mudou = true }
            }
            is GradientDrawable -> if (Build.VERSION.SDK_INT >= 24) {
                val atual = d.color?.takeIf { !it.isStateful }?.defaultColor
                val nome = atual?.let { FUNDO[it] }
                val veu = if (nome == null && atual != null) veuDoTema(atual, p) ?: preenchimentoFoco(atual, emEstados, p) else null
                if (veu != null) { d.mutate(); d.setColor(veu); mudou = true }
                if (nome != null) {
                    d.mutate()
                    val g = p.gradiente(nome)
                    if (g != null) {
                        d.colors = g.cores.map { Cores.argb(it) }.toIntArray()
                        d.orientation = orientacao(g.angulo)
                    } else p.cor(nome, atual ushr 24)?.let { d.setColor(it) }
                    mudou = true
                }
                // Degradê com cores do padrão (o botão redondo do celular).
                d.colors?.takeIf { atual == null && it.any { c -> FUNDO[c] == "primaria" } }?.let { cs ->
                    d.mutate(); d.colors = IntArray(cs.size) { i -> FUNDO[cs[i]]?.let { n -> p.cor(n, cs[i] ushr 24) } ?: cs[i] }; mudou = true
                }
            }
            is LayerDrawable -> for (i in 0 until d.numberOfLayers) d.getDrawable(i)?.let { mudou = recolorir(it, p, emEstados) || mudou }
            is DrawableContainer -> {
                d.mutate()
                (d.constantState as? DrawableContainer.DrawableContainerState)?.children?.filterNotNull()?.forEach { mudou = recolorir(it, p, true) || mudou }
            }
        }
        return mudou
    }

    private fun orientacao(angulo: Double): GradientDrawable.Orientation = when (((angulo + 22.5) % 360 / 45).toInt()) {
        0 -> GradientDrawable.Orientation.BOTTOM_TOP
        1 -> GradientDrawable.Orientation.BL_TR
        2 -> GradientDrawable.Orientation.LEFT_RIGHT
        3 -> GradientDrawable.Orientation.TL_BR
        4 -> GradientDrawable.Orientation.TOP_BOTTOM
        5 -> GradientDrawable.Orientation.TR_BL
        6 -> GradientDrawable.Orientation.RIGHT_LEFT
        else -> GradientDrawable.Orientation.BR_TL
    }

    // ---- efeitos de botão e saída de emergência ----

    private class Interceptador(private val original: Window.Callback, private val a: Activity) : Window.Callback by original {
        private var voltarDesde = 0L
        override fun dispatchKeyEvent(e: KeyEvent): Boolean {
            if (e.keyCode == KeyEvent.KEYCODE_BACK && tela(a) in setOf("ajustes", "temas")) {
                if (e.action == KeyEvent.ACTION_DOWN && e.repeatCount == 0) voltarDesde = SystemClock.uptimeMillis()
                if (e.action == KeyEvent.ACTION_DOWN && voltarDesde > 0 && SystemClock.uptimeMillis() - voltarDesde >= 5000) {
                    voltarDesde = 0
                    emergencia(a)
                    return true
                }
                // Sem repetição da tecla (alguns controles): conta pelo tempo que ficou apertada.
                if (e.action == KeyEvent.ACTION_UP && e.eventTime - e.downTime >= 5000) {
                    voltarDesde = 0
                    emergencia(a)
                    return true
                }
                if (e.action == KeyEvent.ACTION_UP) voltarDesde = 0
            }
            val ok = e.keyCode == KeyEvent.KEYCODE_DPAD_CENTER || e.keyCode == KeyEvent.KEYCODE_ENTER ||
                e.keyCode == KeyEvent.KEYCODE_NUMPAD_ENTER || e.keyCode == KeyEvent.KEYCODE_BUTTON_A
            if (e.action == KeyEvent.ACTION_DOWN && e.repeatCount == 0) {
                val nome = when {
                    ok -> "clique"
                    e.keyCode == KeyEvent.KEYCODE_BACK -> "voltar"
                    e.keyCode in KeyEvent.KEYCODE_DPAD_UP..KeyEvent.KEYCODE_DPAD_RIGHT -> "foco"
                    else -> null
                }
                if (nome != null) runCatching { Arranjo.som(a, Temas.resolvido(a, tela(a)), nome) }
            }
            if (ok && e.action == KeyEvent.ACTION_DOWN && e.repeatCount == 0) {
                a.currentFocus?.let { runCatching { efeito(a, it, "clique") } }
            }
            return original.dispatchKeyEvent(e)
        }

        override fun dispatchTouchEvent(e: MotionEvent): Boolean {
            if (e.actionMasked == MotionEvent.ACTION_UP) {
                val raiz = a.window?.decorView
                if (raiz != null) clicavelEm(raiz, e.rawX.toInt(), e.rawY.toInt())?.let { runCatching { efeito(a, it, "clique") } }
            }
            return original.dispatchTouchEvent(e)
        }
    }

    fun emergencia(a: Activity) {
        Temas.definir(a, "")
        Toast.makeText(a, "Tema padrão do Saimo de volta", Toast.LENGTH_LONG).show()
        br.com.saimo.tv.SaimoApp.recriarTodas()
        a.recreate()
    }

    private fun clicavelEm(v: View, x: Int, y: Int): View? {
        if (v.visibility != View.VISIBLE || v is Particulas) return null
        val r = Rect()
        if (!v.getGlobalVisibleRect(r) || !r.contains(x, y)) return null
        if (v is ViewGroup) for (i in v.childCount - 1 downTo 0) clicavelEm(v.getChildAt(i), x, y)?.let { return it }
        return v.takeIf { it.isClickable }
    }

    private fun efeito(a: Activity, v: View, gatilho: String) {
        val r = Temas.resolvido(a, tela(a)) ?: return
        val conteudo = a.findViewById<ViewGroup>(android.R.id.content) ?: return
        // O que acumulou em cima do item cai (clicar e abrir são o mesmo toque aqui).
        conteudo.findViewWithTag<NeveAcumulada>(TAG_ACUMULO)?.let { acc ->
            acc.derrubar(v, "clique")
            acc.derrubar(v, "abrir")
        }
        if (r.efeitosBotao.isEmpty()) return
        val camada = conteudo.findViewWithTag<Particulas>(TAG_FRENTE) ?: return
        val textos = Textos.de(r, Contrato.doApp(a))
        val e = r.efeitosBotao.firstOrNull { it.gatilho == gatilho && casa(it.botoes, v, r, textos) } ?: return
        when (e.efeito) {
            "pulso" -> pulso(v, ((e.extra["escala"] as? Double) ?: 1.08).toFloat(), e.duracao)
            "tremer" -> tremer(v, e.duracao)
            else -> {
                val pos = IntArray(2); v.getLocationInWindow(pos)
                val base = IntArray(2); camada.getLocationInWindow(base)
                val x = (pos[0] - base[0]).toFloat(); val y = (pos[1] - base[1]).toFloat()
                camada.explodir(e, RectF(x, y, x + v.width, y + v.height))
            }
        }
    }

    private fun casa(botoes: List<String>, v: View, r: TemaResolvido, textos: Textos): Boolean {
        val texto = textoDe(v)
        for (b in botoes) when (b) {
            "todos" -> return true
            "principais" -> if (texto != null && textos.ehUm(texto, listOf("botao.assistir", "botao.continuar", "ficha.assistir"))) return true
            "menu" -> if (temAncestral(v) { it.id == R.id.menuGlobalAbas }) return true
            "cartao" -> if (v.parent is RecyclerView) return true
            "player" -> if (r.tela == "player") return true
            "controle" -> if (r.tela == "controleRemoto") return true
            else -> if (texto != null && textos.ehUm(texto, listOf(b))) return true
        }
        return false
    }

    private fun temAncestral(v: View, teste: (View) -> Boolean): Boolean {
        var p: Any? = v
        while (p is View) { if (teste(p)) return true; p = p.parent }
        return false
    }

    private fun textoDe(v: View): String? {
        if (v is TextView) return v.text?.toString()
        v.contentDescription?.let { return it.toString() }
        if (v is ViewGroup) for (i in 0 until v.childCount) textoDe(v.getChildAt(i))?.let { return it }
        return null
    }

    private fun pulso(v: View, escala: Float, duracao: Double) {
        val ms = (duracao * 1000 / 2).toLong().coerceIn(120, 600)
        v.animate().scaleX(escala).scaleY(escala).setDuration(ms).withEndAction {
            v.animate().scaleX(1f).scaleY(1f).setDuration(ms).start()
        }.start()
    }

    private fun tremer(v: View, duracao: Double) {
        val d = v.resources.displayMetrics.density
        ValueAnimator.ofFloat(0f, 1f).apply {
            this.duration = (duracao * 1000).toLong().coerceIn(200, 900)
            addUpdateListener { v.translationX = (Math.sin(it.animatedFraction * 30.0) * 6 * d * (1 - it.animatedFraction)).toFloat() }
            start()
        }
    }

    // ---- fundo da janela ----

    fun fundoDaTela(c: Context, r: TemaResolvido): Drawable = FundoDoTema(c, r)

    private class FundoDoTema(c: Context, private val r: TemaResolvido) : Drawable() {
        private val tinta = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        private val emPe = c.resources.displayMetrics.let { it.heightPixels > it.widthPixels }
        private val imagem: Bitmap? = ((if (emPe) r.fundo["imagemEmPe"] else null) ?: r.fundo["imagem"])
            ?.let { Temas.bitmap(c, it as String) }?.let { original ->
                // Desfoque: reduzir e ampliar com filtro funciona em qualquer Android.
                val forca = (r.fundo["desfoque"] as? Double ?: 0.0).toFloat()
                if (forca < 1f) original else Bitmap.createScaledBitmap(original,
                    (original.width / (1 + forca / 2)).toInt().coerceAtLeast(16),
                    (original.height / (1 + forca / 2)).toInt().coerceAtLeast(16), true)
            }
        private val zoom = r.fundo["movimento"] == "zoomLento"
        private val origem = Rect(); private val destino = RectF()

        override fun draw(cv: Canvas) {
            val b = bounds
            when (val cor = r.fundo["cor"]) {
                is Gradiente -> {
                    val ang = Math.toRadians(cor.angulo)
                    val cx = b.exactCenterX(); val cy = b.exactCenterY()
                    val dx = (Math.sin(ang) * b.width() / 2).toFloat(); val dy = (-Math.cos(ang) * b.height() / 2).toFloat()
                    tinta.shader = LinearGradient(cx - dx, cy - dy, cx + dx, cy + dy, cor.cores.map { Cores.argb(it) }.toIntArray(), null, Shader.TileMode.CLAMP)
                    cv.drawRect(b, tinta); tinta.shader = null
                }
                is String -> cv.drawColor(Cores.argb(cor))
            }
            imagem?.let { bmp ->
                val ajuste = r.fundo["ajuste"]
                if (ajuste == "repetir") {
                    tinta.shader = android.graphics.BitmapShader(bmp, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT)
                    cv.drawRect(b, tinta); tinta.shader = null
                } else {
                    val escala = if (ajuste == "conter") minOf(b.width() / bmp.width.toFloat(), b.height() / bmp.height.toFloat())
                    else max(b.width() / bmp.width.toFloat(), b.height() / bmp.height.toFloat())
                    val w = bmp.width * escala; val h = bmp.height * escala
                    val x = when (r.fundo["posicao"]) { "esquerda" -> 0f; "direita" -> b.width() - w; else -> (b.width() - w) / 2 }
                    val y = when (r.fundo["posicao"]) { "topo" -> 0f; "base" -> b.height() - h; else -> (b.height() - h) / 2 }
                    origem.set(0, 0, bmp.width, bmp.height); destino.set(x, y, x + w, y + h)
                    if (zoom) {
                        val f = 0.03f + 0.03f * Math.sin(SystemClock.uptimeMillis() / 9000.0).toFloat()
                        destino.inset(-w * f, -h * f)
                        scheduleSelf({ invalidateSelf() }, SystemClock.uptimeMillis() + 66)
                    }
                    cv.drawBitmap(bmp, origem, destino, tinta)
                }
            }
            val escurecer = (r.fundo["escurecer"] as? Double ?: 0.0).toFloat()
            // Com imagem, um mínimo de escurecimento garante a leitura (seção 5.3).
            val minimo = if (imagem != null) 0.25f else 0f
            val alfa = max(escurecer, minimo)
            if (alfa > 0f) {
                val sob = r.argb("sobreposicao") ?: 0xFF000000.toInt()
                cv.drawColor(((alfa * 255).toInt() shl 24) or (sob and 0xFFFFFF))
            }
        }
        override fun setAlpha(alpha: Int) {}
        override fun setColorFilter(colorFilter: ColorFilter?) {}
        @Deprecated("Deprecated in Java")
        override fun getOpacity() = PixelFormat.OPAQUE
    }

    // ---- foco (TV) ----

    private class FocoDoTema(c: Context) : View(c) {
        private val d = resources.displayMetrics.density
        private val borda = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
        private val halo = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
        private val area = Rect(); private val ultimo = Rect(); private val caixa = RectF()
        private var cantos = 12f; private var largura = 2f; private var animacao = "nenhuma"; private var raio = 0f; private var intensidade = 0f
        private var corBorda = 0; private var corHalo = 0; private var inicio = SystemClock.uptimeMillis()

        init { isClickable = false; isFocusable = false; importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO }

        // Numa janela que se ajusta ao texto, o anel não pede altura: antes ela ia até o pé da tela.
        override fun onMeasure(l: Int, a: Int) = setMeasuredDimension(
            if (MeasureSpec.getMode(l) == MeasureSpec.EXACTLY) MeasureSpec.getSize(l) else 0,
            if (MeasureSpec.getMode(a) == MeasureSpec.EXACTLY) MeasureSpec.getSize(a) else 0)

        fun configurar(r: TemaResolvido) {
            val b = r.foco["borda"].obj().orEmpty(); val h = r.foco["brilho"].obj().orEmpty()
            largura = ((b["largura"] as? Double) ?: 2.0).toFloat() * d
            corBorda = (b["cor"] as? String)?.let { Cores.argb(it) } ?: 0xFF4FE3D0.toInt()
            raio = ((h["raio"] as? Double) ?: 0.0).toFloat() * d
            intensidade = ((h["intensidade"] as? Double) ?: 0.0).toFloat()
            corHalo = (h["cor"] as? String)?.let { Cores.argb(it) } ?: corBorda
            animacao = r.foco["animacao"] as? String ?: "nenhuma"
            cantos = ((r.layout["formaPadrao"].obj()?.get("cantos") as? Double) ?: 12.0).toFloat() * d
            invalidate()
        }

        private val aoDesenhar = ViewTreeObserver.OnPreDrawListener {
            val foco = rootView?.findFocus()
            if (foco == null || foco === this || foco is Particulas) area.setEmpty() else {
                foco.getGlobalVisibleRect(area)
                val minha = Rect(); getGlobalVisibleRect(minha)
                area.offset(-minha.left, -minha.top)
            }
            if (area != ultimo || animacao != "nenhuma") { ultimo.set(area); invalidate() }
            true
        }

        override fun onAttachedToWindow() { super.onAttachedToWindow(); viewTreeObserver.addOnPreDrawListener(aoDesenhar) }
        override fun onDetachedFromWindow() { viewTreeObserver.removeOnPreDrawListener(aoDesenhar); super.onDetachedFromWindow() }

        override fun onDraw(cv: Canvas) {
            if (area.isEmpty || largura <= 0f && intensidade <= 0f) return
            val t = (SystemClock.uptimeMillis() - inicio) / 1000f
            val pulso = when (animacao) {
                "pulsar" -> 0.5f + 0.5f * Math.sin(t * 6.0).toFloat()
                "respirar" -> 0.5f + 0.5f * Math.sin(t * 2.2).toFloat()
                else -> 1f
            }
            caixa.set(area); caixa.inset(-largura / 2, -largura / 2)
            if (intensidade > 0f && raio > 0f) {
                val a = (intensidade * (0.55f + 0.45f * pulso) * 255).toInt().coerceIn(0, 255)
                halo.color = (a shl 24) or (corHalo and 0xFFFFFF)
                halo.strokeWidth = raio
                halo.maskFilter = android.graphics.BlurMaskFilter(raio, android.graphics.BlurMaskFilter.Blur.NORMAL)
                cv.drawRoundRect(caixa, cantos, cantos, halo)
            }
            if (largura > 0f) {
                borda.strokeWidth = largura
                borda.color = if (animacao == "nenhuma") corBorda else (((0.6f + 0.4f * pulso) * (corBorda ushr 24)).toInt() shl 24) or (corBorda and 0xFFFFFF)
                if (animacao == "brilhoCorrendo") {
                    val x = caixa.left + (t * 0.8f % 1f) * caixa.width()
                    borda.shader = LinearGradient(x - caixa.width() * 0.3f, 0f, x + caixa.width() * 0.3f, 0f,
                        intArrayOf(corBorda, 0xFFFFFFFF.toInt(), corBorda), null, Shader.TileMode.CLAMP)
                }
                cv.drawRoundRect(caixa, cantos, cantos, borda)
                borda.shader = null
            }
            if (animacao != "nenhuma") postInvalidateOnAnimation()
        }
    }
}
