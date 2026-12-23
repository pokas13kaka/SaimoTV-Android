package br.com.saimo.tv.celular

import android.app.Activity
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.StateListDrawable
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import br.com.saimo.tv.AjustesActivity
import br.com.saimo.tv.Categorias
import br.com.saimo.tv.Channel
import br.com.saimo.tv.Epg
import br.com.saimo.tv.R
import br.com.saimo.tv.tema.AoVivoEmPaineis
import br.com.saimo.tv.tema.Arranjo
import br.com.saimo.tv.tema.Cores
import br.com.saimo.tv.tema.PaineisAoVivo
import br.com.saimo.tv.tema.Pintor
import br.com.saimo.tv.tema.TemaResolvido
import br.com.saimo.tv.tema.Temas
import coil3.load
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** A lista de canais por cima do player: a gaveta de sempre ou os painéis do tema. */
internal interface ListaDoPlayer {
    val vista: FrameLayout
    val aberta: Boolean
    fun abrir(canalAtual: Channel?, categoriaAtual: String?)
    fun fechar()
    fun canalMudou(canal: Channel?)
}

/** As cores e caixas de `layout.aoVivo` (seção 9.11 do guia) para as telas do celular. */
internal class EstiloAoVivo private constructor(private val c: Activity, private val r: TemaResolvido, val t: AoVivoEmPaineis) {
    private val normal = Temas.fonte(c, r.fontes["texto"])
    private val forte = Temas.fonte(c, r.fontes["titulo"]) ?: normal

    fun cor(v: String) = Cores.argb(v)
    fun nome(chave: String, padrao: String) = r.textos[chave] as? String ?: padrao
    fun fundoDaTela(): Drawable = Pintor.fundoDaTela(c, r)
    fun painel(p: AoVivoEmPaineis.Painel, escala: Float): Drawable = PaineisAoVivo.Caixa(p.fundo, p.brilho, p.borda, p.cantos, escala)
    fun logo(escala: Float, lado: Int): Drawable = PaineisAoVivo.Caixa(t.canal.logoFundo, 0, SEM_BORDA, minOf(t.canal.logoCantos, lado / 2), escala)

    /** Parado, escolhido (`isSelected`) e com o dedo em cima. */
    fun estados(parado: AoVivoEmPaineis.Estado, atual: AoVivoEmPaineis.Estado, foco: AoVivoEmPaineis.Estado, cantos: Int, escala: Float): Drawable = StateListDrawable().apply {
        fun caixa(e: AoVivoEmPaineis.Estado) = PaineisAoVivo.Caixa(e.fundo, 0, e.borda, cantos, escala)
        addState(intArrayOf(android.R.attr.state_pressed), caixa(foco))
        addState(intArrayOf(android.R.attr.state_selected), caixa(atual))
        addState(intArrayOf(), caixa(parado))
    }
    fun textos(parado: AoVivoEmPaineis.Estado, atual: AoVivoEmPaineis.Estado, foco: AoVivoEmPaineis.Estado) = ColorStateList(
        arrayOf(intArrayOf(android.R.attr.state_pressed), intArrayOf(android.R.attr.state_selected), intArrayOf()),
        intArrayOf(cor(foco.texto), cor(atual.texto), cor(parado.texto)))

    fun texto(cor: String, px: Float, negrito: Boolean = false, linhas: Int = 1) = TextView(c).apply {
        setTextColor(cor(cor)); setTextSize(TypedValue.COMPLEX_UNIT_PX, px)
        typeface = (if (negrito) forte else normal) ?: Typeface.create(if (negrito) "sans-serif-medium" else "sans-serif", Typeface.NORMAL)
        maxLines = linhas; ellipsize = TextUtils.TruncateAt.END; includeFontPadding = false
    }

    /** Pílula de categoria nas telas em pé: a pintura do tema com as medidas do celular. */
    fun pilula(v: TextView, escolhida: Boolean) {
        val k = t.categoria; v.setTag(R.id.temaBotao, true); v.isSelected = escolhida
        v.background = estados(k.parado, k.atual, k.foco, k.cantos, meioDp()); v.setTextColor(textos(k.parado, k.atual, k.foco))
    }
    /** Linha de canal nas telas em pé. */
    fun linha(v: View, noAr: Boolean) {
        val k = t.canal; v.setTag(R.id.temaBotao, true); v.isSelected = noAr
        v.background = estados(k.parado, k.atual, k.foco, k.cantos, meioDp())
        fun parte(tag: String, nome: String): View? = v.findViewWithTag<View>(tag)?.also { if (nome in k.ocultar) it.visibility = View.GONE }
        (v.findViewWithTag<View>("nome") as? TextView)?.setTextColor(textos(k.parado, k.atual, k.foco))
        (parte("numero", "numero") as? TextView)?.setTextColor(cor(t.secundario))
        (parte("agora", "programa") as? TextView)?.setTextColor(cor(t.secundario))
        (parte("barra", "progresso") as? android.widget.ProgressBar)?.progressTintList = ColorStateList.valueOf(cor(t.destaque))
        (v.findViewWithTag<View>("logo")?.parent as? View)?.let { it.background = logo(meioDp(), k.altura); if ("logo" in k.ocultar) it.visibility = View.GONE }
        (v.layoutParams as? ViewGroup.MarginLayoutParams)?.let { m -> val lado = c.resources.displayMetrics.density.times(8).toInt(); m.leftMargin = lado; m.rightMargin = lado }
    }
    fun meioDp() = c.resources.displayMetrics.density / 2

    companion object {
        val SEM_BORDA = AoVivoEmPaineis.Borda(0, "#00000000")
        fun de(c: Activity): EstiloAoVivo? {
            val r = Temas.resolvido(c, "inicio") ?: return null
            return EstiloAoVivo(c, r, r.aoVivo ?: return null)
        }
    }
}

/**
 * O Ao vivo em painéis no celular deitado, igual ao da TV: menu, categorias, canais, vídeo e
 * programação nos retângulos do tema. O vídeo não recomeça: a mesma vista muda de tamanho.
 */
internal class PaineisDoPlayer(
    private val tela: Activity,
    private val s: EstiloAoVivo,
    private val video: View,
    /** O fundo do tema e a moldura, atrás do vídeo. */
    val atras: View,
    private val todos: () -> List<Channel>,
    private val numero: (Channel) -> Int?,
    private val aoEscolher: (lista: List<Channel>, indice: Int) -> Unit,
) : ListaDoPlayer {
    private val t = s.t
    override val vista = FrameLayout(tela).apply { visibility = View.GONE; setTag(R.id.temaBotao, true); isClickable = true; setOnClickListener { fechar() } }
    override val aberta get() = vista.visibility == View.VISIBLE

    private var medida = 0 to 0
    private var ex = 1f; private var ey = 1f
    /** Escritos e caixas acompanham a altura; o que se toca ganha 15% para o dedo. */
    private fun px(n: Number) = (n.toFloat() * ey + 0.5f).toInt()
    private fun toque(n: Number) = (n.toFloat() * ey * 1.15f + 0.5f).toInt()

    private var categoria = GavetaDeCanais.TODOS
    private var tocando: Channel? = null
    private var naTela: List<Channel> = emptyList()
    private val adaptador = Adaptador()
    private var pilulas: LinearLayout? = null
    private lateinit var lista: RecyclerView
    private var conta: TextView? = null; private var total: TextView? = null
    private var programa: Array<TextView>? = null; private var barra: View? = null; private var trilho: View? = null
    private val relogio = object : Runnable { override fun run() { if (aberta) { adaptador.notifyDataSetChanged(); escreverPrograma(); vista.postDelayed(this, 30_000) } } }

    init {
        atras.visibility = View.GONE; atras.setTag(R.id.temaBotao, true)
        // Girar, dobrar ou dividir a tela: os retângulos são refeitos.
        vista.addOnLayoutChangeListener { v, l, a, r, b, _, _, _, _ -> if (aberta && (r - l to b - a) != medida) v.post { if (aberta) { montar(); preencher(false) } } }
    }

    override fun abrir(canalAtual: Channel?, categoriaAtual: String?) {
        tocando = canalAtual; categoria = categoriaAtual ?: GavetaDeCanais.TODOS
        vista.visibility = View.VISIBLE; atras.visibility = View.VISIBLE
        montar(); preencher(true)
        vista.removeCallbacks(relogio); vista.postDelayed(relogio, 30_000)
    }

    override fun fechar() {
        if (!aberta) return
        vista.visibility = View.GONE; atras.visibility = View.GONE; vista.removeCallbacks(relogio)
        video.layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
    }

    override fun canalMudou(canal: Channel?) { tocando = canal; if (aberta) { adaptador.notifyDataSetChanged(); escreverPrograma() } }

    private fun lugar(x: Int, y: Int, w: Int, h: Int) = FrameLayout.LayoutParams((w * ex).toInt(), (h * ey).toInt(), Gravity.TOP or Gravity.LEFT).apply { leftMargin = (x * ex).toInt(); topMargin = (y * ey).toInt() }
    private fun coluna(p: AoVivoEmPaineis.Painel, fh: Int, cima: Int, baixo: Int) = LinearLayout(tela).apply {
        orientation = LinearLayout.VERTICAL; isClickable = true
        background = s.painel(p, ey); clipToOutline = false
        setPadding(px(fh), px(cima), px(fh), px(baixo)); vista.addView(this, lugar(p.x, p.y, p.w, p.h))
    }
    private val cheio = ViewGroup.LayoutParams.MATCH_PARENT; private val justo = ViewGroup.LayoutParams.WRAP_CONTENT

    private fun montar() {
        val pai = video.parent as View
        medida = pai.width to pai.height
        ex = pai.width / 1920f; ey = pai.height / 1080f
        vista.removeAllViews(); pilulas = null; programa = null; conta = null; total = null
        atras.background = android.graphics.drawable.LayerDrawable(arrayOf(s.fundoDaTela(), s.painel(t.paineis.getValue("video")!!, ey))).apply {
            val v = t.paineis.getValue("video")!!
            setLayerInset(1, (v.x * ex).toInt(), (v.y * ey).toInt(), pai.width - ((v.x + v.w) * ex).toInt(), pai.height - ((v.y + v.h) * ey).toInt())
        }
        video.layoutParams = t.janela.let { lugar(it.x, it.y, it.w, it.h) }

        t.paineis["menu"]?.let { p -> menu(coluna(p, 6, 24, 18), p.w >= 220) }
        t.paineis["categorias"]?.let { p ->
            val c = coluna(p, 26, 28, 18)
            if (t.titulos) {
                c.addView(s.texto(t.titulo, px(34).toFloat(), true).apply { text = s.nome("aovivo.painel", "TV AO VIVO") })
                c.addView(s.texto(t.destaque, px(26).toFloat()).apply { text = s.nome("aovivo.categorias", "Categorias") }, LinearLayout.LayoutParams(cheio, justo).apply { topMargin = px(6); bottomMargin = px(16) })
            }
            pilulas = LinearLayout(tela).apply { orientation = LinearLayout.VERTICAL }
            c.addView(ScrollView(tela).apply { isVerticalScrollBarEnabled = false; addView(pilulas) }, LinearLayout.LayoutParams(cheio, 0, 1f))
        }
        t.paineis.getValue("canais")!!.let { p ->
            val c = coluna(p, 18, 24, 14)
            if (t.titulos || t.contador) c.addView(LinearLayout(tela).apply {
                gravity = Gravity.CENTER_VERTICAL; setPadding(px(18), 0, px(18), px(14))
                addView(s.texto(t.titulo, px(36).toFloat(), true).apply { text = if (t.titulos) s.nome("aovivo.todosOsCanais", "Todos os canais") else "" }, LinearLayout.LayoutParams(0, justo, 1f))
                if (t.contador) {
                    conta = s.texto(t.destaque, px(30).toFloat(), true).also { addView(it, LinearLayout.LayoutParams(justo, justo).apply { marginEnd = px(24) }) }
                    total = s.texto(t.secundario, px(28).toFloat()).also { addView(it) }
                }
            })
            lista = RecyclerView(tela).apply { layoutManager = LinearLayoutManager(tela); adapter = adaptador; itemAnimator = null }
            lista.recycledViewPool.clear()
            c.addView(lista, LinearLayout.LayoutParams(cheio, 0, 1f))
        }
        t.paineis["programa"]?.let { p ->
            val c = coluna(p, 36, 26, 20)
            val canal = s.texto(t.destaque, px(28).toFloat(), true); val titulo = s.texto(t.titulo, px(38).toFloat(), true, if (p.h > 330) 2 else 1)
            val hora = s.texto(t.secundario, px(26).toFloat()); val depois = s.texto(t.secundario, px(26).toFloat())
            c.addView(canal); c.addView(titulo, LinearLayout.LayoutParams(cheio, justo).apply { topMargin = px(6); bottomMargin = px(14) })
            trilho = FrameLayout(tela).apply {
                background = PaineisAoVivo.Caixa("#FFFFFF33", 0, EstiloAoVivo.SEM_BORDA, 4, ey)
                barra = View(tela).apply { background = PaineisAoVivo.Caixa(t.destaque, 0, EstiloAoVivo.SEM_BORDA, 4, ey) }
                addView(barra, FrameLayout.LayoutParams(0, cheio))
            }
            c.addView(trilho, LinearLayout.LayoutParams(cheio, px(8)))
            c.addView(hora, LinearLayout.LayoutParams(cheio, justo).apply { topMargin = px(16) }); c.addView(depois, LinearLayout.LayoutParams(cheio, justo).apply { topMargin = px(8) })
            if (t.dicas && p.h > 330) {
                c.addView(View(tela), LinearLayout.LayoutParams(1, 0, 1f))
                c.addView(s.texto(t.titulo, px(22).toFloat(), true).apply { text = s.nome("aovivo.guiaDaTela", "GUIA DE PROGRAMAÇÃO · EPG") })
            }
            programa = arrayOf(canal, titulo, hora, depois)
        }
    }

    /** As abas do app; Ajustes no pé, como na TV. */
    private fun menu(c: LinearLayout, comNome: Boolean) {
        fun item(icone: Int, nome: Int, chave: String?, atual: Boolean, acao: () -> Unit) = LinearLayout(tela).apply {
            gravity = if (comNome) Gravity.CENTER_VERTICAL else Gravity.CENTER
            isSelected = atual; contentDescription = tela.getString(nome); setPadding(if (comNome) px(18) else 0, 0, 0, 0)
            background = s.estados(AoVivoEmPaineis.Estado("#00000000", t.titulo, EstiloAoVivo.SEM_BORDA), t.categoria.atual, t.categoria.foco, 24, ey)
            addView(ImageView(tela).apply {
                val doTema = chave?.let { Arranjo.iconeDoMenu(tela, it) }
                if (doTema != null) setImageDrawable(doTema.first) else setImageResource(icone)
                if (doTema?.second != true) imageTintList = ColorStateList.valueOf(s.cor(if (atual) t.categoria.atual.texto else t.titulo))
            }, LinearLayout.LayoutParams(px(46), px(46)))
            if (comNome) addView(s.texto(t.titulo, px(28).toFloat()).apply { text = tela.getString(nome) }, LinearLayout.LayoutParams(0, justo, 1f).apply { marginStart = px(16) })
            setOnClickListener { acao() }
        }
        val altura = LinearLayout.LayoutParams(cheio, px(104))
        fun aba(i: Int) = { CelularActivity.abrirNaAba(tela, i) }
        c.addView(item(R.drawable.ic_live_tv, R.string.celular_aba_tv, "menu.aoVivo", true) { fechar() }, altura)
        c.addView(item(R.drawable.ic_movie, R.string.menu_on_demand, "menu.filmes", false, aba(1)), altura)
        c.addView(item(R.drawable.ic_arrow_down, R.string.celular_downloads, null, false, aba(2)), altura)
        c.addView(item(R.drawable.ic_star, R.string.celular_favoritos, "menu.favoritos", false, aba(3)), altura)
        c.addView(item(R.drawable.ic_more, R.string.celular_mais, null, false, aba(4)), altura)
        c.addView(View(tela), LinearLayout.LayoutParams(1, 0, 1f))
        c.addView(item(R.drawable.ic_settings, R.string.celular_ajustes, "menu.ajustes", false) { tela.startActivity(Intent(tela, AjustesActivity::class.java)) }, altura)
    }

    private fun preencher(irAoAtual: Boolean) {
        val canais = todos(); val nomes = GavetaDeCanais.nomesDasCategorias(canais)
        if (categoria !in nomes) categoria = GavetaDeCanais.TODOS
        val k = t.categoria
        pilulas?.let { col ->
            col.removeAllViews()
            for (nome in nomes) col.addView(s.texto(k.parado.texto, px(k.tamanho).toFloat(), true).apply {
                text = if (nome == GavetaDeCanais.TODOS) tela.getString(R.string.celular_todos) else nome
                isSelected = nome == categoria; isClickable = true
                background = s.estados(k.parado, k.atual, k.foco, k.cantos, ey * 1.15f); setTextColor(s.textos(k.parado, k.atual, k.foco))
                gravity = Gravity.CENTER_VERTICAL or when (k.alinhar) { "centro" -> Gravity.CENTER_HORIZONTAL; "fim" -> Gravity.END; else -> Gravity.START }
                setPadding(px(24), 0, px(24), 0)
                setOnClickListener { categoria = nome; for (i in 0 until col.childCount) col.getChildAt(i).isSelected = nomes[i] == nome; listar(canais, false) }
            }, LinearLayout.LayoutParams(cheio, toque(k.altura)).apply { bottomMargin = toque(k.espaco) })
        }
        listar(canais, irAoAtual); escreverPrograma()
    }

    private fun listar(canais: List<Channel>, irAoAtual: Boolean) {
        naTela = GavetaDeCanais.canaisDa(categoria, canais); adaptador.notifyDataSetChanged()
        conta?.text = "${naTela.size}"; total?.text = "${canais.size}"
        val i = naTela.indexOfFirst { it.name == tocando?.name }
        (lista.layoutManager as LinearLayoutManager).scrollToPositionWithOffset(if (irAoAtual && i >= 0) i else 0, if (irAoAtual && i > 0) px(120) else 0)
    }

    private val hora = SimpleDateFormat("HH:mm", Locale.getDefault())
    private fun escreverPrograma() {
        val (canal, titulo, quando, depois) = programa ?: return
        val c = tocando ?: return
        val agora = System.currentTimeMillis(); val nn = Epg.nowNext(c.name, agora); val atual = nn?.first?.takeIf { it.isOnAir(agora) }
        canal.text = listOfNotNull(numero(c)?.toString(), c.name).joinToString(" ")
        titulo.text = atual?.title ?: tela.getString(R.string.celular_sem_programacao)
        quando.text = atual?.let { "${hora.format(Date(it.start))} – ${hora.format(Date(it.stop))} · faltam ${((it.stop - agora) / 60_000).coerceAtLeast(1)} min" }.orEmpty()
        depois.text = nn?.second?.let { "A seguir: ${it.title}" }.orEmpty()
        trilho?.visibility = if (atual == null) View.GONE else View.VISIBLE
        if (atual != null) trilho?.post { barra?.let { b -> b.layoutParams = b.layoutParams.apply { width = ((trilho?.width ?: 0) * atual.progress(agora).coerceIn(0f, 1f)).toInt() } } }
    }

    private inner class Linha(v: LinearLayout, val num: TextView, val logo: ImageView, val grupo: TextView, val nome: TextView, val prog: TextView, val trilho: FrameLayout, val barra: View) : RecyclerView.ViewHolder(v)

    private inner class Adaptador : RecyclerView.Adapter<Linha>() {
        override fun getItemCount() = naTela.size
        override fun onCreateViewHolder(pai: ViewGroup, tipo: Int): Linha {
            val k = t.canal; val lado = k.altura - 28
            val v = LinearLayout(tela).apply {
                gravity = Gravity.CENTER_VERTICAL; isClickable = true; setPadding(px(14), 0, px(20), 0)
                background = s.estados(k.parado, k.atual, k.foco, k.cantos, ey)
                layoutParams = RecyclerView.LayoutParams(cheio, px(k.altura)).apply { bottomMargin = px(k.espaco) }
            }
            fun some(parte: String, w: View) { if (parte in k.ocultar) w.visibility = View.GONE }
            val num = s.texto(t.secundario, px(k.tamanho * 3 / 4).toFloat()).apply { gravity = Gravity.END }
            v.addView(num, LinearLayout.LayoutParams(px(k.tamanho * 2), justo).apply { marginEnd = px(14) }); some("numero", num)
            val logo = ImageView(tela).apply { scaleType = ImageView.ScaleType.FIT_CENTER; val f = px(lado / 10); setPadding(f, f, f, f); background = s.logo(ey, lado) }
            v.addView(logo, LinearLayout.LayoutParams(px(lado * 5 / 4), px(lado)).apply { marginEnd = px(20) }); some("logo", logo)
            val col = LinearLayout(tela).apply { orientation = LinearLayout.VERTICAL }
            val grupo = s.texto(t.destaque, px(k.tamanho / 2).toFloat(), true); col.addView(grupo)
            val nome = s.texto(k.parado.texto, px(k.tamanho).toFloat(), true).apply { setTextColor(s.textos(k.parado, k.atual, k.foco)) }; col.addView(nome)
            val prog = s.texto(t.secundario, px(k.tamanho * 7 / 10).toFloat()); col.addView(prog, LinearLayout.LayoutParams(cheio, justo).apply { topMargin = px(2) })
            val barra = View(tela).apply { background = PaineisAoVivo.Caixa(t.destaque, 0, EstiloAoVivo.SEM_BORDA, 3, ey) }
            val trilho = FrameLayout(tela).apply { background = PaineisAoVivo.Caixa("#FFFFFF33", 0, EstiloAoVivo.SEM_BORDA, 3, ey); addView(barra, FrameLayout.LayoutParams(0, cheio)) }
            col.addView(trilho, LinearLayout.LayoutParams(cheio, px(6)).apply { topMargin = px(6) })
            v.addView(col, LinearLayout.LayoutParams(0, justo, 1f))
            return Linha(v, num, logo, grupo, nome, prog, trilho, barra)
        }
        override fun onBindViewHolder(h: Linha, i: Int) {
            val c = naTela[i]; val k = t.canal; val noAr = c.name == tocando?.name
            h.itemView.isSelected = noAr
            h.num.text = numero(c)?.toString().orEmpty(); h.nome.text = c.name
            // Sem foco no celular: o grupo aparece no canal que está no ar.
            h.grupo.text = Categorias.de(c).uppercase(); h.grupo.visibility = if (noAr && "grupo" !in k.ocultar) View.VISIBLE else View.GONE
            if (c.logo.isNullOrBlank()) h.logo.setImageDrawable(null) else h.logo.load(c.logo)
            val agora = System.currentTimeMillis(); val p = Epg.nowNext(c.name, agora)?.first?.takeIf { it.isOnAir(agora) }
            h.prog.text = p?.title.orEmpty(); h.prog.visibility = if (p != null && "programa" !in k.ocultar) View.VISIBLE else View.GONE
            h.trilho.visibility = if (p != null && "progresso" !in k.ocultar) View.VISIBLE else View.GONE
            if (p != null) h.trilho.post { h.barra.layoutParams = h.barra.layoutParams.apply { width = (h.trilho.width * p.progress(agora).coerceIn(0f, 1f)).toInt() } }
            h.itemView.setOnClickListener { fechar(); aoEscolher(naTela, i) }
        }
    }
}
