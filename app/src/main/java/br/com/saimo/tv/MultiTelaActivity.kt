package br.com.saimo.tv

import android.app.AlertDialog
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.*
import android.widget.*
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.lifecycle.lifecycleScope
import androidx.media3.ui.PlayerView
import kotlinx.coroutines.*

/** Multitela de futebol: até 4 jogos, um player (SegundaTela) por quadro. */
class MultiTelaActivity : ComponentActivity() {
    private class Quadro(val caixa: FrameLayout, val mais: TextView) {
        lateinit var player: SegundaTela
        var canal: Channel? = null
    }
    private val verde = Color.parseColor("#B6FF1A")
    private val quadros = mutableListOf<Quadro>()
    private var total = 4
    private var alvo = 0
    private var cheia = false
    private var busca: Job? = null

    private lateinit var raiz: LinearLayout
    private lateinit var grade: LinearLayout
    private lateinit var lado: LinearLayout
    private lateinit var baixo: LinearLayout
    private lateinit var jogos: LinearLayout
    private lateinit var botaoCheia: Button

    private val voltar = object : OnBackPressedCallback(false) {
        override fun handleOnBackPressed() = telaCheia(false)
    }

    override fun onCreate(estado: Bundle?) {
        super.onCreate(estado)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        onBackPressedDispatcher.addCallback(this, voltar)
        raiz = coluna().apply {
            background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(Color.BLACK, Color.parseColor("#07140A"), Color.parseColor("#1E4D12")))
        }
        grade = coluna()
        lado = coluna().apply { addView(texto("Opções de tamanho")) }
        for (n in 2..4) lado.addView(botao("$n Jogos") { total = n; arrumar() })
        botaoCheia = botao("⛶ Tela cheia") { telaCheia(true) }
        lado.addView(botaoCheia)
        val topo = LinearLayout(this).apply {
            addView(grade, LinearLayout.LayoutParams(0, -1, 1f))
            addView(lado, LinearLayout.LayoutParams(dp(170), -1))
        }
        val ligas = LinearLayout(this)
        Campeonatos.LIGAS.forEach { l ->
            ligas.addView(botao("🏆 ${l.nome}") { mostrar(l) })
        }
        jogos = LinearLayout(this)
        baixo = coluna().apply {
            addView(HorizontalScrollView(context).apply { addView(ligas) })
            addView(HorizontalScrollView(context).apply { addView(jogos) })
            addView(botao("Escolher outro canal") { todosOsCanais() }, LinearLayout.LayoutParams(-2, -2))
        }
        raiz.addView(topo, LinearLayout.LayoutParams(-1, 0, 1f))
        raiz.addView(baixo)
        setContentView(raiz)
        repeat(4) { criarQuadro(it) }
        telaCheia(false)
        arrumar()
        lifecycleScope.launch {
            withContext(Dispatchers.IO) { runCatching { if (Remote.channels.isEmpty()) Remote.loadCached(this@MultiTelaActivity) } }
            mostrar(Campeonatos.LIGAS.first())
        }
    }

    private fun criarQuadro(i: Int) {
        val caixa = FrameLayout(this).apply {
            isFocusable = true
            descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS
            setPadding(dp(2), dp(2), dp(2), dp(2))
        }
        val vista = PlayerView(this).apply { useController = false }
        val mais = texto("+", 40f).apply { gravity = Gravity.CENTER }
        val nome = texto("", 12f)
        val logo = ImageView(this)
        val inicial = texto("", 12f)
        val aviso = texto("", 13f).apply { gravity = Gravity.CENTER; visibility = View.GONE }
        val rotulo = LinearLayout(this).apply {
            setBackgroundColor(0x99000000.toInt())
            visibility = View.GONE
            addView(logo, dp(24), dp(18)); addView(inicial); addView(nome)
        }
        caixa.addView(vista); caixa.addView(mais); caixa.addView(aviso)
        caixa.addView(rotulo, FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM))
        val q = Quadro(caixa, mais)
        q.player = SegundaTela(this, vista, rotulo, nome, logo, inicial, aviso, { 0 }) {
            caixa.post {
                q.player.soltar(); q.canal = null; rotulo.visibility = View.GONE; atualizar()
                Toast.makeText(this, "Este aparelho não aguenta mais um vídeo", Toast.LENGTH_LONG).show()
            }
        }
        caixa.setOnClickListener { alvo = i; atualizar() }
        caixa.setOnFocusChangeListener { _, f -> if (f) { quadros.forEachIndexed { j, o -> o.player.comSom = i == j }; atualizar() } }
        quadros += q
    }

    /** 2 lado a lado; 3 = dois em cima e um embaixo; 4 = 2x2. */
    private fun arrumar() {
        quadros.forEach { (it.caixa.parent as? ViewGroup)?.removeView(it.caixa) }
        grade.removeAllViews()
        quadros.drop(total).forEach { it.player.soltar(); it.canal = null }
        quadros.take(total).chunked(2).forEach { par ->
            val linha = LinearLayout(this).apply { gravity = Gravity.CENTER }
            val largura = if (par.size == 2) 0 else (resources.displayMetrics.widthPixels - dp(170)) / 2
            par.forEach { linha.addView(it.caixa, LinearLayout.LayoutParams(largura, -1, if (par.size == 2) 1f else 0f)) }
            grade.addView(linha, LinearLayout.LayoutParams(-1, 0, 1f))
        }
        alvo = alvo.coerceAtMost(total - 1)
        atualizar()
    }

    private fun atualizar() {
        quadros.forEachIndexed { i, q ->
            q.mais.visibility = if (q.canal == null) View.VISIBLE else View.GONE
            q.caixa.background = GradientDrawable().apply {
                setColor(Color.parseColor("#111A14"))
                val marcado = if (cheia) q.caixa.isFocused else i == alvo || q.caixa.isFocused
                setStroke(dp(2), if (marcado) verde else if (cheia) Color.BLACK else Color.GRAY)
            }
        }
        botaoCheia.visibility = if (quadros.take(total).all { it.canal != null }) View.VISIBLE else View.GONE
    }

    private fun tocar(canal: Channel) {
        val q = quadros[alvo]
        if (!q.player.ligar()) return Toast.makeText(this, "Sem suporte para mais um vídeo", Toast.LENGTH_LONG).show()
        q.canal = canal
        q.player.tocar(canal)
        q.player.comSom = quadros.none { it !== q && it.canal != null }
        alvo = quadros.take(total).indexOfFirst { it.canal == null }.takeIf { it >= 0 } ?: alvo
        atualizar()
    }

    private fun mostrar(liga: Campeonatos.Liga) {
        busca?.cancel()
        jogos.removeAllViews()
        jogos.addView(texto("Carregando…"))
        busca = lifecycleScope.launch {
            val agenda = withContext(Dispatchers.IO) { runCatching { AgendaDeJogos.buscar(true) }.getOrNull().orEmpty() }
            val partidas = runCatching { Campeonatos.placar(liga)?.partidas }.getOrNull().orEmpty()
            jogos.removeAllViews()
            if (partidas.isEmpty()) jogos.addView(texto("Nenhum jogo encontrado"))
            val formato = java.text.SimpleDateFormat("dd/MM HH:mm", java.util.Locale("pt", "BR"))
            partidas.forEach { p ->
                val canal = agenda.firstOrNull {
                    kotlin.math.abs(p.inicio - it.inicio) < 4 * 3_600_000L &&
                        (AgendaDeJogos.mesmoTime(p.casa.nome, it.casa) || AgendaDeJogos.mesmoTime(p.fora.nome, it.fora))
                }?.canal
                val quando = when (p.estado) { "in" -> "AO VIVO"; "post" -> "Encerrado"; else -> formato.format(p.inicio) }
                jogos.addView(botao("${p.casa.nome} X ${p.fora.nome}\n$quando") {
                    if (canal != null) tocar(canal) else todosOsCanais()
                })
            }
        }
    }

    private fun todosOsCanais() {
        val canais = Remote.channels.toList()
        AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle("Escolha o canal do jogo")
            .setItems(canais.map { it.name }.toTypedArray()) { _, i -> tocar(canais[i]) }
            .show()
    }

    private fun telaCheia(ligar: Boolean) {
        cheia = ligar
        voltar.isEnabled = ligar
        lado.visibility = if (ligar) View.GONE else View.VISIBLE
        baixo.visibility = lado.visibility
        val m = if (ligar) 0 else dp(16)
        raiz.setPadding(m, m, m, m)
        @Suppress("DEPRECATION")
        window.decorView.systemUiVisibility = if (ligar) View.SYSTEM_UI_FLAG_FULLSCREEN or
            View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY else 0
        if (quadros.isNotEmpty()) { quadros[0].caixa.requestFocus(); atualizar() }
    }

    override fun onStop() { super.onStop(); quadros.forEach { it.player.soltar() } }

    override fun onStart() {
        super.onStart()
        quadros.forEach { q -> q.canal?.let { if (q.player.ligar()) q.player.tocar(it) } }
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
    private fun coluna() = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
    private fun texto(t: String, tam: Float = 14f) = TextView(this).apply { text = t; textSize = tam; setTextColor(Color.WHITE) }
    private fun botao(t: String, acao: () -> Unit) = Button(this).apply {
        text = t; isAllCaps = false; setTextColor(Color.WHITE)
        fun fundo(f: Boolean) = GradientDrawable().apply {
            setColor(Color.parseColor("#CC101510")); cornerRadius = dp(8).toFloat()
            setStroke(dp(2), if (f) verde else Color.DKGRAY)
        }
        background = fundo(false)
        setOnFocusChangeListener { _, f -> background = fundo(f) }
        setOnClickListener { acao() }
    }
}
