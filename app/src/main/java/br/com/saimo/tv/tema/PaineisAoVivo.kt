package br.com.saimo.tv.tema

import android.app.Activity
import android.content.res.ColorStateList
import android.graphics.*
import android.graphics.drawable.Drawable
import android.graphics.drawable.StateListDrawable
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.*
import br.com.saimo.tv.Aba
import br.com.saimo.tv.R
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

/**
 * A lista do Ao vivo montada em painéis pelo tema (`layout.aoVivo`, seção 9.11 do guia): as
 * mesmas vistas de sempre, postas nos retângulos que o resolvedor calculou. A MainActivity
 * continua cuidando do foco da lista e do vídeo; aqui só há aparência e as setas entre painéis.
 */
class PaineisAoVivo private constructor(private val tela: Activity, private val r: TemaResolvido, val t: AoVivoEmPaineis) {
    private val escala = tela.resources.displayMetrics.widthPixels / 1920f
    private fun px(n: Int) = (n * escala + 0.5f).toInt()
    private val fonteTexto = Temas.fonte(tela, r.fontes["texto"])
    private val fonteTitulo = Temas.fonte(tela, r.fontes["titulo"]) ?: fonteTexto
    private val fundo = View(tela).apply { background = Pintor.fundoDaTela(tela, r) }
    private val desenho = View(tela)
    private lateinit var conta: TextView
    private lateinit var total: TextView
    lateinit var progresso: ProgressBar
        private set
    private var menu: View? = null
    private var categorias: ScrollView? = null

    private fun argb(c: String) = Cores.argb(c)
    private fun nome(chave: String, padrao: String) = r.textos[chave] as? String ?: padrao

    /** Escrito nas cores do painel; o Pintor não mexe nele (marca temaBotao). */
    private fun escrever(v: TextView, cor: String, tamanho: Int, forte: Boolean = false, linhas: Int = 1) = v.apply {
        setTag(R.id.temaBotao, true)
        setTextColor(argb(cor)); setTextSize(TypedValue.COMPLEX_UNIT_PX, tamanho * escala * this@PaineisAoVivo.r.escala.toFloat())
        typeface = (if (forte) fonteTitulo else fonteTexto)?.let { Typeface.create(it, Typeface.NORMAL) } ?: Typeface.create(if (forte) "sans-serif-medium" else "sans-serif", Typeface.NORMAL)
        maxLines = linhas; ellipsize = TextUtils.TruncateAt.END; includeFontPadding = false
    }
    private fun novo(texto: String, cor: String, tamanho: Int, forte: Boolean = false, linhas: Int = 1) = escrever(TextView(tela), cor, tamanho, forte, linhas).apply { text = texto }

    private fun estados(parado: AoVivoEmPaineis.Estado, atual: AoVivoEmPaineis.Estado, foco: AoVivoEmPaineis.Estado, cantos: Int): Drawable = StateListDrawable().apply {
        fun caixa(e: AoVivoEmPaineis.Estado) = Caixa(e.fundo, 0, e.borda, cantos, escala)
        addState(intArrayOf(android.R.attr.state_focused), caixa(foco))
        addState(intArrayOf(android.R.attr.state_selected), caixa(atual))
        addState(intArrayOf(), caixa(parado))
    }
    private fun textos(parado: AoVivoEmPaineis.Estado, atual: AoVivoEmPaineis.Estado, foco: AoVivoEmPaineis.Estado) = ColorStateList(
        arrayOf(intArrayOf(android.R.attr.state_focused), intArrayOf(android.R.attr.state_selected), intArrayOf()),
        intArrayOf(argb(foco.texto), argb(atual.texto), argb(parado.texto)))

    private fun lugar(p: AoVivoEmPaineis.Painel) = FrameLayout.LayoutParams(px(p.w), px(p.h), Gravity.TOP or Gravity.LEFT).apply { leftMargin = px(p.x); topMargin = px(p.y) }

    private fun montar(raiz: FrameLayout, barra: View?) {
        val cheio = ViewGroup.LayoutParams.MATCH_PARENT; val justo = ViewGroup.LayoutParams.WRAP_CONTENT
        desenho.background = Paineis(t, escala)
        for (v in listOf(desenho, fundo)) {
            v.setTag(R.id.temaBotao, true); v.visibility = View.GONE
            raiz.addView(v, 0, FrameLayout.LayoutParams(cheio, cheio))
        }

        // Menu: o mesmo de todas as telas, em pé dentro do painel dele.
        val pm = t.paineis["menu"]
        if (barra != null && pm != null) {
            menu = barra
            barra.setTag(R.id.temaArranjo, r)
            barra.background = null
            raiz.addView(barra, lugar(pm))
            val folga = px(maxOf(pm.borda.largura, 6) + 6)
            barra.setPadding(folga, px(24), folga, px(20))
            val dentro = px(pm.w) - folga * 2; val icone = (20 * tela.resources.displayMetrics.density).toInt()
            val abas = barra.findViewById<LinearLayout>(R.id.menuGlobalAbas)
            if (trilho(t)) {
                // Relógio não cabe em pé num trilho de ícones.
                (barra as ViewGroup).getChildAt(barra.childCount - 1).visibility = View.GONE
                for (i in 0 until abas.childCount) abas.getChildAt(i).let { it.setPadding(((dentro - icone) / 2).coerceAtLeast(0), it.paddingTop, 0, it.paddingBottom) }
            }
            // Ajustes no pé do painel.
            val ajustes = abas.findViewWithTag<View>(Aba.AJUSTES)
            abas.addView(Space(tela).apply { visibility = View.INVISIBLE }, abas.indexOfChild(ajustes), LinearLayout.LayoutParams(cheio, 0, 1f)) // com largura fixa a coluna encolheria até ela
        } else if (barra != null) { raiz.addView(barra, FrameLayout.LayoutParams(1, 1)); }

        // Categorias: as mesmas pílulas, em coluna.
        val pc = t.paineis["categorias"]
        val itens = tela.findViewById<LinearLayout>(R.id.listSecoesItens)
        val faixa = tela.findViewById<View>(R.id.listSecoes)
        faixa.visibility = View.GONE
        if (pc != null) {
            (itens.parent as ViewGroup).removeView(itens)
            itens.orientation = LinearLayout.VERTICAL
            val rolagem = ScrollView(tela).apply { isVerticalScrollBarEnabled = false; isFocusable = false; addView(itens, FrameLayout.LayoutParams(cheio, justo)) }
            categorias = rolagem
            raiz.addView(LinearLayout(tela).apply {
                id = R.id.paineisCategorias; orientation = LinearLayout.VERTICAL; visibility = View.GONE
                val f = px(26); setPadding(f, px(30), f, px(20))
                if (t.titulos) {
                    addView(novo(nome("aovivo.painel", "TV AO VIVO"), t.titulo, 34, true))
                    addView(novo(nome("aovivo.categorias", "Categorias"), t.destaque, 26), LinearLayout.LayoutParams(cheio, justo).apply { topMargin = px(6); bottomMargin = px(20) })
                }
                addView(rolagem, LinearLayout.LayoutParams(cheio, 0, 1f))
                if (t.dicas) addView(novo(nome("aovivo.dicaCategorias", "OK selecionar · VOLTAR fechar"), t.secundario, 20, linhas = 2), LinearLayout.LayoutParams(cheio, justo).apply { topMargin = px(14) })
            }, lugar(pc))
        }

        // Canais.
        val lista = tela.findViewById<LinearLayout>(R.id.listPanel); val pl = t.paineis.getValue("canais")!!
        lista.layoutParams = lugar(pl); lista.background = null
        val f = px(maxOf(18, pl.borda.largura + 8))
        lista.setPadding(f, px(24), f, px(18))
        val alto = tela.findViewById<LinearLayout>(R.id.listHeader)
        alto.background = estados(AoVivoEmPaineis.Estado("#00000000", t.titulo, AoVivoEmPaineis.Borda(0, "#00000000")), t.canal.atual, t.canal.foco, t.canal.cantos)
        (alto.layoutParams as LinearLayout.LayoutParams).setMargins(0, 0, 0, px(8))
        alto.setPadding(px(20), px(10), px(20), px(10))
        conta = escrever(alto.getChildAt(1) as TextView, t.destaque, 30, true); total = escrever(alto.getChildAt(2) as TextView, t.secundario, 28)
        escrever(alto.getChildAt(0) as TextView, t.titulo, 36, true).text = nome("aovivo.todosOsCanais", "Todos os canais")
        if (!t.titulos) (alto.getChildAt(0) as TextView).text = ""
        if (!t.contador) { conta.visibility = View.GONE; total.visibility = View.GONE }
        if (!t.titulos && !t.contador) alto.visibility = View.GONE
        tela.findViewById<View>(R.id.channels).setPadding(0, 0, 0, px(8))
        tela.findViewById<TextView>(R.id.listLegenda).let {
            escrever(it, t.secundario, 20, linhas = 2).text = nome("aovivo.dicaCanais", "OK assistir · MENU favorita · DIREITA tela cheia")
            it.setPadding(px(12), px(10), px(12), 0)
            if (!t.dicas) it.visibility = View.GONE
        }

        // Programação.
        val previa = tela.findViewById<LinearLayout>(R.id.previa)
        previa.background = null
        progresso = ProgressBar(tela, null, android.R.attr.progressBarStyleHorizontal).apply {
            tag = "barra"; max = 1000; progressDrawable = tela.getDrawable(R.drawable.progress_track)?.mutate(); progressTintList = ColorStateList.valueOf(argb(t.destaque))
        }
        t.paineis["programa"]?.let { p ->
            previa.layoutParams = lugar(p)
            previa.setPadding(px(36), px(28), px(36), px(20))
            previa.gravity = Gravity.TOP
            escrever(previa.getChildAt(0) as TextView, t.destaque, 28, true)
            escrever(previa.getChildAt(1) as TextView, t.titulo, 38, true, if (p.h > 330) 2 else 1)
            escrever(previa.getChildAt(2) as TextView, t.secundario, 26, linhas = 3).setLineSpacing(px(8).toFloat(), 1f)
            previa.addView(progresso, 2, LinearLayout.LayoutParams(cheio, px(8)).apply { topMargin = px(14); bottomMargin = px(6) })
            if (t.dicas) {
                previa.addView(Space(tela), LinearLayout.LayoutParams(1, 0, 1f))
                if (p.h > 330) previa.addView(novo(nome("aovivo.guiaDaTela", "GUIA DE PROGRAMAÇÃO · EPG"), t.titulo, 22, true))
                previa.addView(novo(nome("aovivo.dicaPrograma", "OK reproduzir · VOLTAR tela cheia"), t.secundario, 20), LinearLayout.LayoutParams(cheio, justo).apply { topMargin = px(8) })
            }
            previa.setTag(R.id.temaBotao, true)
            BarraDoTema.aplicar(r, progresso)
        } ?: run { previa.layoutParams = FrameLayout.LayoutParams(1, 1); previa.alpha = 0f }
    }

    /** Mostra ou esconde o que não é da MainActivity. */
    fun aberta(sim: Boolean) {
        val v = if (sim) View.VISIBLE else View.GONE
        fundo.visibility = v; desenho.visibility = v
        tela.findViewById<View>(R.id.paineisCategorias)?.visibility = v
    }

    fun contar(naSecao: Int, todos: Int) { conta.text = "$naSecao"; total.text = "$todos" }

    /** Pílula de categoria. */
    fun categoria(v: TextView) {
        val c = t.categoria
        escrever(v, c.parado.texto, c.tamanho, true)
        v.setTextColor(textos(c.parado, c.atual, c.foco)); v.background = estados(c.parado, c.atual, c.foco, c.cantos)
        v.gravity = Gravity.CENTER_VERTICAL or when (c.alinhar) { "centro" -> Gravity.CENTER_HORIZONTAL; "fim" -> Gravity.END; else -> Gravity.START }
        v.setPadding(px(24), 0, px(24), 0)
        v.layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, px(c.altura)).apply { bottomMargin = px(c.espaco) }
    }
    fun mostrarCategoria(v: View) { categorias?.let { it.smoothScrollTo(0, (v.top - it.height / 3).coerceAtLeast(0)) } }

    /** Linha de canal: medidas e cores do tema. */
    fun canal(linha: LinearLayout) {
        val c = t.canal
        linha.setTag(R.id.temaBotao, true)
        linha.background = estados(c.parado, c.atual, c.foco, c.cantos)
        linha.minimumHeight = 0
        linha.layoutParams = ViewGroup.MarginLayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, px(c.altura)).apply { bottomMargin = px(c.espaco) }
        linha.setPadding(px(14), 0, px(20), 0)
        val numero = linha.findViewById<TextView>(R.id.number); val nome = linha.findViewById<TextView>(R.id.name)
        escrever(numero, t.secundario, c.tamanho * 3 / 4).layoutParams = LinearLayout.LayoutParams(px(c.tamanho * 2), ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginEnd = px(14) }
        escrever(nome, c.parado.texto, c.tamanho, true).setTextColor(textos(c.parado, c.atual, c.foco))
        escrever(linha.findViewById(R.id.secao), t.destaque, c.tamanho / 2, true).let { (it.layoutParams as ViewGroup.MarginLayoutParams).bottomMargin = 0 }
        escrever(linha.findViewById(R.id.programme), t.secundario, c.tamanho * 7 / 10).let { (it.layoutParams as ViewGroup.MarginLayoutParams).topMargin = px(2) }
        val barra = linha.findViewById<ProgressBar>(R.id.rowProgress)
        barra.progressTintList = ColorStateList.valueOf(argb(t.destaque)); BarraDoTema.aplicar(r, barra)
        (barra.layoutParams as LinearLayout.LayoutParams).apply { topMargin = px(6); height = px(6) }
        val caixa = linha.findViewById<View>(R.id.logo).parent as FrameLayout; val lado = c.altura - 28
        caixa.layoutParams = LinearLayout.LayoutParams(px(lado * 5 / 4), px(lado)).apply { marginEnd = px(20) }
        caixa.background = Caixa(c.logoFundo, 0, AoVivoEmPaineis.Borda(0, "#00000000"), minOf(c.logoCantos, lado / 2), escala)
        linha.findViewById<TextView>(R.id.star).compoundDrawableTintList = ColorStateList.valueOf(argb(t.destaque))
        if ("numero" in c.ocultar) numero.visibility = View.GONE
        if ("logo" in c.ocultar) caixa.visibility = View.GONE
        if ("programa" in c.ocultar) linha.findViewById<View>(R.id.programme).layoutParams = LinearLayout.LayoutParams(0, 0)
        if ("progresso" in c.ocultar) barra.layoutParams = LinearLayout.LayoutParams(0, 0)
    }

    /**
     * As setas entre os painéis, na ordem do tema. Devolve o painel para onde ir ("video" = fechar a
     * lista), "" quando a seta morre na ponta, null quando ela é do próprio painel.
     */
    fun paraOnde(atual: String, sentido: Int): String {
        val andar = t.ordem.filter { it != "video" }
        val i = andar.indexOf(atual)
        andar.getOrNull(i + sentido)?.let { return it }
        // Além da ponta: do lado em que o vídeo está, volta à tela cheia.
        val doVideo = if (t.ordem.last() == "video") 1 else if (t.ordem.first() == "video") -1 else 1
        return if (sentido == doVideo) "video" else ""
    }

    companion object {
        /** O tema pede o Ao vivo em painéis? */
        fun de(tela: Activity): PaineisAoVivo? {
            if (Temas.app(tela) == "celular") return null
            val r = Temas.resolvido(tela, "inicio") ?: return null // a mesma tela que o servidor resolve para os outros aparelhos
            return PaineisAoVivo(tela, r, r.aoVivo ?: return null)
        }
        /** Painel estreito demais para nomes: só os ícones. */
        fun trilho(t: AoVivoEmPaineis) = (t.paineis["menu"]?.w ?: 0) < 220
    }

    fun montarEm(raiz: FrameLayout, barra: View?) = montar(raiz, barra)

    // ---------------------------------------------------------------- desenho

    private class Paineis(private val t: AoVivoEmPaineis, private val e: Float) : Drawable() {
        private val caixas = t.paineis.values.filterNotNull().map { p -> p to Caixa(p.fundo, p.brilho, p.borda, p.cantos, e) }
        override fun draw(cv: Canvas) {
            for ((p, c) in caixas) { c.setBounds((p.x * e).toInt(), (p.y * e).toInt(), ((p.x + p.w) * e).toInt(), ((p.y + p.h) * e).toInt()); c.draw(cv) }
        }
        override fun setAlpha(alpha: Int) {}
        override fun setColorFilter(f: ColorFilter?) {}
        @Deprecated("Deprecated in Java") override fun getOpacity() = PixelFormat.TRANSLUCENT
    }

    /** Fundo liso ou em gradiente, brilho diagonal, borda e cantos. Medidas em pixels de 1920. */
    internal class Caixa(private val fundo: Any, private val brilho: Int, private val borda: AoVivoEmPaineis.Borda, cantos: Int, e: Float) : Drawable() {
        private val raio = cantos * e; private val largura = borda.largura * e
        private val tinta = Paint(Paint.ANTI_ALIAS_FLAG); private val luz = Paint(Paint.ANTI_ALIAS_FLAG)
        private val traco = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = largura; color = Cores.argb(borda.cor) }
        private val area = RectF()

        /** Mesma conta em todos os apps: 0 = da esquerda para a direita, 90 = de cima para baixo, de canto a canto. */
        private fun linear(b: RectF, angulo: Double, cores: IntArray, onde: FloatArray?): Shader {
            val a = Math.toRadians(angulo); val dx = cos(a); val dy = sin(a)
            val meio = (abs(b.width() * dx) + abs(b.height() * dy)) / 2
            return LinearGradient((b.centerX() - dx * meio).toFloat(), (b.centerY() - dy * meio).toFloat(), (b.centerX() + dx * meio).toFloat(), (b.centerY() + dy * meio).toFloat(), cores, onde, Shader.TileMode.CLAMP)
        }
        override fun onBoundsChange(b: Rect) {
            area.set(b)
            when (fundo) {
                is Gradiente -> { val c = fundo.cores.map { Cores.argb(it) }.toIntArray()
                    tinta.shader = if (fundo.tipo == "radial") RadialGradient(area.centerX(), area.centerY(), maxOf(area.width(), area.height()) / 2 + 1, c, null, Shader.TileMode.CLAMP) else linear(area, fundo.angulo, c, null) }
                is String -> tinta.color = Cores.argb(fundo)
            }
            if (brilho > 0) {
                val a = brilho * 255 / 200; fun branco(x: Int) = (x shl 24) or 0xFFFFFF
                luz.shader = linear(area, 60.0, intArrayOf(branco(a), branco(a / 4), branco(0), branco(0)), floatArrayOf(0f, 0.42f, 0.43f, 1f))
            }
        }
        override fun draw(cv: Canvas) {
            cv.drawRoundRect(area, raio, raio, tinta)
            if (brilho > 0) cv.drawRoundRect(area, raio, raio, luz)
            if (largura > 0) { val m = largura / 2; cv.drawRoundRect(area.left + m, area.top + m, area.right - m, area.bottom - m, (raio - m).coerceAtLeast(0f), (raio - m).coerceAtLeast(0f), traco) }
        }
        override fun setAlpha(alpha: Int) {}
        override fun setColorFilter(f: ColorFilter?) {}
        @Deprecated("Deprecated in Java") override fun getOpacity() = PixelFormat.TRANSLUCENT
    }
}
