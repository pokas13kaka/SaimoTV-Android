package br.com.saimo.tv

import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.*
import android.view.*
import android.widget.*
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.*
import coil3.dispose
import coil3.load
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.*

/** Guia em grade: canais à esquerda, horários no topo, botões coloridos filtram. */
@androidx.media3.common.util.UnstableApi
class GuideActivity : TelaComMenu() {
    override val aba = Aba.AO_VIVO

    private var todos: List<Channel> = emptyList()
    private var lista: List<Channel> = emptyList()
    private var numeros: Map<String, Int> = emptyMap()
    private var secao: String? = null
    private var sub: String? = null
    private var linha = 0
    private var inicio = 0L
    private var noBotao = false
    private var opcao = 0

    private val meiaHora = 30 * 60_000L
    private val janela = 4 * meiaHora
    private val handler = Handler(Looper.getMainLooper())
    private val br = Locale("pt", "BR")
    private val hora = SimpleDateFormat("HH:mm", br)
    private val data = SimpleDateFormat("HH:mm:ss, EEE dd/MM/yyyy", br)
    private lateinit var relogio: TextView
    private lateinit var botao: TextView
    private lateinit var horarios: LinearLayout
    private lateinit var grade: RecyclerView
    private lateinit var menu: LinearLayout

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
    private fun caixa(cor: String, borda: Boolean = false) = GradientDrawable().apply {
        setColor(Color.parseColor(cor)); cornerRadius = dp(6).toFloat()
        if (borda) setStroke(dp(2), Color.parseColor("#E50914"))
    }
    private fun texto(t: String, tam: Float = 14f) = TextView(this).apply {
        text = t; textSize = tam; setTextColor(Color.WHITE); maxLines = 2
        gravity = Gravity.CENTER_VERTICAL; setPadding(dp(10), 0, dp(10), 0)
    }
    private fun larg(w: Int, h: Int = -1, peso: Float = 0f) = LinearLayout.LayoutParams(w, h, peso)

    private val tick = object : Runnable {
        override fun run() {
            relogio.text = data.format(Date())
            val agora = System.currentTimeMillis()
            if (agora / 1000 % 60 == 0L) grade.adapter?.notifyDataSetChanged()
            handler.postDelayed(this, 1000)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        todos = FiltroDeLista.aplicar(this, FontesDesativadas.peneirarCanais(Categorias.ordenar(MinhasListas.canaisDaTela())))
        if (todos.isEmpty()) { finish(); return }
        numeros = Categorias.ordenarFixo(todos).mapIndexed { i, c -> c.name to i + 1 }.toMap()
        lista = todos
        linha = todos.indexOfFirst { it.name == intent.getStringExtra(EXTRA_CHANNEL) }.coerceAtLeast(0)
        inicio = System.currentTimeMillis() / meiaHora * meiaHora

        val tela = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(Color.BLACK) }
        val topo = LinearLayout(this)
        relogio = texto("")
        topo.addView(texto("📺  Guia de Programação", 20f), larg(0, -1, 1f))
        topo.addView(relogio, larg(-2))
        tela.addView(topo, larg(-1, dp(52)))
        val regua = LinearLayout(this)
        botao = texto("Categoria  ▾").apply { setOnClickListener { abrirMenu() } }
        horarios = LinearLayout(this)
        regua.addView(botao, larg(dp(220), dp(36)))
        regua.addView(horarios, larg(0, -1, 1f))
        tela.addView(regua, larg(-1, dp(40)))
        grade = RecyclerView(this).apply {
            layoutManager = LinearLayoutManager(context); adapter = Linhas(); itemAnimator = null; isFocusable = false
            descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS
        }
        tela.addView(grade, larg(-1, 0, 1f))
        val legenda = LinearLayout(this)
        listOf("#E50914" to "Filmes", "#FFC107" to "Séries", "#1565C0" to "Variedades", "#2EAD33" to "Esportes").forEach { (cor, nome) ->
            val item = texto("").apply {
                text = android.text.SpannableString("▬  $nome").apply { setSpan(android.text.style.ForegroundColorSpan(Color.parseColor(cor)), 0, 1, 0) }
                setOnClickListener { filtrar(nome, null) }
            }
            legenda.addView(item, larg(0, -1, 1f))
        }
        tela.addView(legenda, larg(-1, dp(44)))

        menu = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; background = caixa("#F00B0B0D", true)
            setPadding(dp(8), dp(8), dp(8), dp(8)); visibility = View.GONE
        }
        setContentView(FrameLayout(this).apply {
            addView(tela)
            addView(menu, FrameLayout.LayoutParams(dp(260), -2, Gravity.CENTER))
        })
        barraMenu?.visibility = View.GONE
        atualizar()
        lifecycleScope.launch(semDerrubar) { if (Epg.channelsWithGuide == 0 && Epg.carregarCache(this@GuideActivity)) atualizar() }
    }

    override fun onStart() { super.onStart(); if (::relogio.isInitialized) handler.post(tick) }
    override fun onStop() { super.onStop(); handler.removeCallbacks(tick) }

    private fun atualizar() {
        botao.background = caixa(if (noBotao) "#8B0000" else "#111113", true)
        horarios.removeAllViews()
        for (i in 0 until 4) horarios.addView(texto(hora.format(Date(inicio + i * meiaHora))), larg(0, -1, 1f))
        grade.adapter?.notifyDataSetChanged()
        grade.scrollToPosition(linha)
    }

    private fun opcoes() = when (secao) {
        "Esportes" -> listOf("Tradicionais", "Premiere", "Streaming", "Lutas")
        null -> emptyList()
        else -> listOf("Canais 24 horas")
    }

    private fun filtrar(novaSecao: String?, novaSub: String?) {
        val nova = todos.filter { c ->
            val cat = Categorias.de(c)
            val grupos = ListaNexa.gruposDe(c.name)
            val h24 = c.name.startsWith("24H", true) || cat == "24 Horas"
            when {
                novaSecao == null -> true
                novaSub == "Canais 24 horas" -> h24 && (cat.contains(novaSecao, true) || (cat == "24 Horas" && novaSecao != "Variedades"))
                novaSecao == "Esportes" -> if (novaSub == null) grupos.any { it in ListaNexa.ESPORTES } else novaSub in grupos
                else -> novaSecao in grupos
            }
        }
        if (nova.isEmpty()) { Toast.makeText(this, "Nenhum canal nesta categoria", Toast.LENGTH_SHORT).show(); return }
        secao = novaSecao; sub = novaSub; lista = nova; linha = 0; noBotao = false
        menu.visibility = View.GONE
        atualizar()
    }

    private fun abrirMenu() {
        if (opcoes().isEmpty()) { Toast.makeText(this, "Escolha antes uma cor", Toast.LENGTH_SHORT).show(); return }
        opcao = 0; pintarMenu()
        menu.alpha = 0f; menu.translationY = -dp(12).toFloat(); menu.visibility = View.VISIBLE
        menu.animate().alpha(1f).translationY(0f).setDuration(150).withEndAction(null).start()
    }

    private fun pintarMenu() {
        menu.removeAllViews()
        val icones = if (secao == "Esportes") listOf("🎬", "📺", "★", "🏆") else listOf("◷")
        opcoes().forEachIndexed { i, nome ->
            menu.addView(texto("${icones[i]}   $nome", 16f).apply {
                if (i == opcao) background = caixa("#B00710")
                setOnClickListener { filtrar(secao, nome) }
            }, larg(-1, dp(48)))
        }
    }

    private fun fecharMenu() { menu.animate().alpha(0f).setDuration(120).withEndAction { menu.visibility = View.GONE }.start() }

    private fun sintonizar(c: Channel) {
        setResult(Activity.RESULT_OK, Intent().putExtra(EXTRA_CHANNEL, c.name)); finish()
    }

    override fun dispatchKeyEvent(e: KeyEvent): Boolean {
        val k = e.keyCode
        val ok = k == KeyEvent.KEYCODE_DPAD_CENTER || k == KeyEvent.KEYCODE_ENTER
        val cor = when (k) {
            KeyEvent.KEYCODE_PROG_RED -> "Filmes"; KeyEvent.KEYCODE_PROG_YELLOW -> "Séries"
            KeyEvent.KEYCODE_PROG_BLUE -> "Variedades"; KeyEvent.KEYCODE_PROG_GREEN -> "Esportes"; else -> null
        }
        val seta = k in KeyEvent.KEYCODE_DPAD_UP..KeyEvent.KEYCODE_DPAD_RIGHT
        if (!ok && !seta && cor == null && k != KeyEvent.KEYCODE_BACK) return super.dispatchKeyEvent(e)
        // OK e Voltar agem ao soltar, para o evento não vazar para o player.
        if (e.action != (if (ok || k == KeyEvent.KEYCODE_BACK) KeyEvent.ACTION_UP else KeyEvent.ACTION_DOWN)) return true
        if (menu.visibility == View.VISIBLE) {
            when {
                k == KeyEvent.KEYCODE_BACK -> fecharMenu()
                ok -> filtrar(secao, opcoes()[opcao])
                k == KeyEvent.KEYCODE_DPAD_UP -> { opcao = (opcao - 1).coerceAtLeast(0); pintarMenu() }
                k == KeyEvent.KEYCODE_DPAD_DOWN -> { opcao = (opcao + 1).coerceAtMost(opcoes().lastIndex); pintarMenu() }
                cor != null -> filtrar(cor, null)
            }
            return true
        }
        when {
            cor != null -> filtrar(cor, null)
            k == KeyEvent.KEYCODE_BACK -> if (secao != null) filtrar(null, null) else finish()
            ok -> if (noBotao) abrirMenu() else sintonizar(lista[linha])
            k == KeyEvent.KEYCODE_DPAD_UP -> { if (linha == 0) noBotao = true else linha--; atualizar() }
            k == KeyEvent.KEYCODE_DPAD_DOWN -> { if (noBotao) noBotao = false else linha = (linha + 1).coerceAtMost(lista.lastIndex); atualizar() }
            k == KeyEvent.KEYCODE_DPAD_LEFT -> { inicio -= meiaHora; atualizar() }
            else -> { inicio += meiaHora; atualizar() }
        }
        return true
    }

    private inner class Linhas : RecyclerView.Adapter<Item>() {
        override fun getItemCount() = lista.size
        override fun onCreateViewHolder(p: ViewGroup, t: Int) = Item(LinearLayout(p.context).apply {
            layoutParams = RecyclerView.LayoutParams(-1, dp(62)); setPadding(0, 0, 0, dp(2))
        })
        override fun onBindViewHolder(h: Item, pos: Int) {
            val c = lista[pos]
            val foco = pos == linha && !noBotao
            h.canal.background = caixa(if (foco) "#2A0306" else "#141418", foco)
            h.numero.text = numeros[c.name].toString()
            h.nome.text = c.name
            h.logo.dispose(); h.logo.setImageDrawable(null)
            c.logo?.let { h.logo.load(it) }
            h.programas.removeAllViews()
            val fim = inicio + janela
            var t = inicio
            fun bloco(titulo: String, ate: Long) {
                h.programas.addView(texto(titulo, 13f).apply { background = caixa(if (foco) "#8B0A10" else "#141418"); maxLines = 1 },
                    larg(0, -1, (ate - t).toFloat()).apply { marginStart = dp(2) })
                t = ate
            }
            for (p in Epg.schedule(c.name)) {
                if (p.stop <= t || p.start >= fim) continue
                if (p.start > t) bloco("Nenhuma informação", p.start)
                bloco(p.title, minOf(p.stop, fim))
            }
            if (t < fim) bloco("Nenhuma informação", fim)
            h.itemView.setOnClickListener { sintonizar(c) }
        }
    }

    private inner class Item(raiz: LinearLayout) : RecyclerView.ViewHolder(raiz) {
        val canal = LinearLayout(raiz.context)
        val numero = texto("")
        val logo = ImageView(raiz.context)
        val nome = texto("")
        val programas = LinearLayout(raiz.context)
        init {
            canal.gravity = Gravity.CENTER_VERTICAL
            canal.addView(numero, larg(dp(52)))
            canal.addView(logo, larg(dp(48), dp(40)))
            canal.addView(nome, larg(0, -1, 1f))
            raiz.addView(canal, larg(dp(220)))
            raiz.addView(programas, larg(0, -1, 1f))
        }
    }

    companion object { const val EXTRA_CHANNEL = "channel" }
}
