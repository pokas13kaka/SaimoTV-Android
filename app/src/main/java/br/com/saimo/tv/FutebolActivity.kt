package br.com.saimo.tv

import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.StateListDrawable
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import androidx.media3.common.util.UnstableApi
import coil3.load
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Futebol: os campeonatos em cima; jogos do dia e próximos jogos embaixo. */
@UnstableApi
class FutebolActivity : AppCompatActivity() {

    private lateinit var corpo: LinearLayout
    private var busca: Job? = null
    private var escolhida: Campeonatos.Liga = Campeonatos.LIGAS.first()
    private var agenda: List<AgendaDeJogos.Jogo> = emptyList()

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    private fun texto(valor: String, tamanho: Float, cor: Int = Color.WHITE) = TextView(this).apply {
        text = valor
        textSize = tamanho
        setTextColor(cor)
        maxLines = 1
        gravity = Gravity.CENTER
    }

    private fun caixa(raio: Int = 14) = StateListDrawable().apply {
        fun forma(cor: Int, borda: Int, largura: Int) = GradientDrawable().apply {
            setColor(cor)
            cornerRadius = dp(raio).toFloat()
            setStroke(dp(largura), borda)
        }
        addState(intArrayOf(android.R.attr.state_focused), forma(0xFF1C1C20.toInt(), Color.WHITE, 2))
        addState(intArrayOf(android.R.attr.state_selected), forma(0xFF141417.toInt(), 0xAAFFFFFF.toInt(), 1))
        addState(intArrayOf(), forma(0xE60C0C0E.toInt(), 0x33FFFFFF, 1))
    }

    private fun clicavel(v: View, aoClicar: () -> Unit) {
        v.isFocusable = true
        v.isClickable = true
        v.setOnClickListener { aoClicar() }
    }

    private fun imagem(url: String, arte: Int = 0) = ImageView(this).apply {
        if (arte != 0) setImageResource(arte) else if (url.isNotBlank()) load(url)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        corpo = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val ligas = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        var primeira: View? = null
        for (liga in Campeonatos.LIGAS) {
            val logo = imagem("", liga.arte)
            if (liga.arte == 0) lifecycleScope.launch(semDerrubar) { Campeonatos.logo(liga)?.let { logo.load(it) } }
            val cartao = cartaoDeLiga(logo, liga.nome)
            clicavel(cartao) { escolher(liga, ligas, cartao) }
            // Passar o controle por um campeonato já mostra os jogos dele.
            cartao.setOnFocusChangeListener { v, foco -> if (foco) escolher(liga, ligas, v) }
            ligas.addView(cartao, LinearLayout.LayoutParams(dp(82), dp(74)).apply { marginEnd = dp(8) })
            if (primeira == null) primeira = cartao
        }
        val mais = cartaoDeLiga(imagem("", R.drawable.ic_football), "Ver mais")
        clicavel(mais) { startActivity(Intent(this, EventosActivity::class.java)) }
        ligas.addView(mais, LinearLayout.LayoutParams(dp(82), dp(74)))

        val coluna = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(18), dp(20), dp(24))
            addView(HorizontalScrollView(this@FutebolActivity).apply {
                isHorizontalScrollBarEnabled = false
                addView(ligas)
            })
            addView(corpo)
        }
        setContentView(ScrollView(this).apply {
            background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(0xFF1D1E22.toInt(), 0xFF000000.toInt(), 0xFF000000.toInt()))
            isVerticalScrollBarEnabled = false
            addView(coluna)
        })
        // Voltar mostra o menu; o segundo Voltar sai da tela.
        onBackPressedDispatcher.addCallback(this, object : androidx.activity.OnBackPressedCallback(true) {
            override fun handleOnBackPressed() = MenuRapido.mostrar(this@FutebolActivity) { finish() }
        })
        primeira?.requestFocus()
        escolher(escolhida, ligas, primeira)
        // Sem a lista de canais carregada, a agenda vem sem canal em todos os jogos.
        lifecycleScope.launch(semDerrubar) {
            agenda = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                if (Remote.channels.isEmpty()) Remote.loadCached(this@FutebolActivity)
                AgendaDeJogos.buscar(true).orEmpty()
            }
        }
    }

    private fun cartaoDeLiga(logo: ImageView, nome: String) = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.CENTER
        background = caixa()
        addView(logo, LinearLayout.LayoutParams(dp(38), dp(38)))
        addView(texto(nome, 10f), LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(4) })
    }

    private var carregada: Campeonatos.Liga? = null

    private fun escolher(liga: Campeonatos.Liga, ligas: LinearLayout, cartao: View?) {
        for (i in 0 until ligas.childCount) ligas.getChildAt(i).isSelected = ligas.getChildAt(i) === cartao
        if (carregada == liga) return
        carregada = liga
        escolhida = liga
        busca?.cancel()
        aviso("Carregando jogos…")
        busca = lifecycleScope.launch(semDerrubar) {
            kotlinx.coroutines.delay(250)
            val placar = Campeonatos.placar(liga)
            if (placar == null) {
                carregada = null
                aviso("Não foi possível carregar os jogos. Confira a internet.")
            } else mostrar(liga, placar.partidas)
        }
    }

    private fun aviso(mensagem: String) {
        corpo.removeAllViews()
        corpo.addView(texto(mensagem, 14f, 0xFFBBBBBB.toInt()),
            LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(40) })
    }

    private fun titulo(nome: String) = texto(nome, 18f).apply {
        gravity = Gravity.START
        setTypeface(typeface, android.graphics.Typeface.BOLD)
    }

    private fun mostrar(liga: Campeonatos.Liga, partidas: List<Campeonatos.Partida>) {
        corpo.removeAllViews()
        val agora = System.currentTimeMillis()
        val hoje = AgendaDeJogos.diaDe(agora)
        val doDia = partidas.filter { AgendaDeJogos.diaDe(it.inicio) == hoje }
        val futuros = partidas.filter { AgendaDeJogos.diaDe(it.inicio) > hoje && it.estado != "post" }

        corpo.addView(titulo("🏆  Jogos do Dia"), LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(16); bottomMargin = dp(8) })
        if (doDia.isEmpty()) corpo.addView(texto("Nenhum jogo hoje neste campeonato.", 13f, 0xFFBBBBBB.toInt()).apply { gravity = Gravity.START })
        else {
            val linha = LinearLayout(this)
            for (p in doDia) linha.addView(cartaoDoJogo(liga, p, agora),
                LinearLayout.LayoutParams(dp(180), dp(118)).apply { marginEnd = dp(10) })
            corpo.addView(HorizontalScrollView(this).apply {
                isHorizontalScrollBarEnabled = false
                addView(linha)
            })
        }

        val cabecalho = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        cabecalho.addView(titulo("📅  Próximos Jogos"), LinearLayout.LayoutParams(0, -2, 1f))
        val tabela = texto("Ver tabela  ›", 13f).apply {
            setPadding(dp(12), dp(6), dp(12), dp(6))
            background = caixa(20)
        }
        clicavel(tabela) { CampeonatoActivity.abrir(this, liga) }
        cabecalho.addView(tabela)
        corpo.addView(cabecalho, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(18); bottomMargin = dp(8) })

        // Os da semana; se não houver, os próximos que existirem.
        val semana = futuros.filter { it.inicio - agora <= 7 * 24 * 3_600_000L }
        val lista = if (semana.isNotEmpty()) semana else futuros.take(8)
        if (lista.isEmpty()) corpo.addView(texto("Sem próximos jogos marcados.", 13f, 0xFFBBBBBB.toInt()).apply { gravity = Gravity.START })
        val data = SimpleDateFormat("EEE • dd/MM  HH:mm", Locale.forLanguageTag("pt-BR"))
        for (p in lista) corpo.addView(linhaDoJogo(liga, p, data.format(Date(p.inicio))),
            LinearLayout.LayoutParams(-1, dp(42)).apply { bottomMargin = dp(6) })
    }

    private fun cartaoDoJogo(liga: Campeonatos.Liga, p: Campeonatos.Partida, agora: Long) = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.CENTER
        background = caixa()
        setPadding(dp(8), dp(6), dp(8), dp(6))
        addView(texto(liga.nome, 10f, 0xFFDDDDDD.toInt()))
        val times = LinearLayout(this@FutebolActivity).apply { gravity = Gravity.CENTER_VERTICAL }
        fun time(t: Campeonatos.Time) = LinearLayout(this@FutebolActivity).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            addView(imagem(t.escudo), LinearLayout.LayoutParams(dp(44), dp(44)))
            addView(texto(t.nome, 11f), LinearLayout.LayoutParams(-1, -2))
        }
        times.addView(time(p.casa), LinearLayout.LayoutParams(0, -2, 1f))
        times.addView(texto(if (p.estado == "pre") "X" else p.casa.gols + " - " + p.fora.gols, 16f))
        times.addView(time(p.fora), LinearLayout.LayoutParams(0, -2, 1f))
        addView(times, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(6); bottomMargin = dp(6) })
        val quando = when (p.estado) {
            "in" -> "● AO VIVO"
            "post" -> "Encerrado"
            else -> "Hoje • " + AgendaDeJogos.quando(this@FutebolActivity, p.inicio, agora)
        }
        addView(texto(quando, 11f, 0xFFBBBBBB.toInt()))
        clicavel(this) { assistir(p) }
    }

    private fun linhaDoJogo(liga: Campeonatos.Liga, p: Campeonatos.Partida, quando: String) = LinearLayout(this).apply {
        gravity = Gravity.CENTER_VERTICAL
        background = caixa(10)
        setPadding(dp(12), 0, dp(12), 0)
        addView(texto(quando, 12f, 0xFFBBBBBB.toInt()).apply { gravity = Gravity.START }, LinearLayout.LayoutParams(dp(150), -2))
        addView(texto(p.casa.nome, 12f).apply { gravity = Gravity.END }, LinearLayout.LayoutParams(0, -2, 1f))
        addView(imagem(p.casa.escudo), LinearLayout.LayoutParams(dp(28), dp(28)).apply { marginStart = dp(10) })
        addView(texto("X", 14f), LinearLayout.LayoutParams(dp(50), -2))
        addView(imagem(p.fora.escudo), LinearLayout.LayoutParams(dp(28), dp(28)).apply { marginEnd = dp(10) })
        addView(texto(p.fora.nome, 12f).apply { gravity = Gravity.START }, LinearLayout.LayoutParams(0, -2, 1f))
        addView(texto(liga.nome + "  ›", 10f, 0xFFDDDDDD.toInt()))
        clicavel(this) { assistir(p) }
    }

    /** Abre o canal do jogo, quando a agenda informa qual é. */
    private fun assistir(p: Campeonatos.Partida) {
        // A ESPN abrevia alguns nomes; a agenda escreve por extenso.
        fun extenso(s: String) = s.replace("Man Utd", "Manchester United").replace("Man City", "Manchester City")
            .replace("Nottm", "Nottingham").replace("C Palace", "Crystal Palace")
        fun igual(a: String, b: String) = AgendaDeJogos.mesmoTime(extenso(a), extenso(b))
        // Mesmo horário (até 4 h de diferença) e pelo menos um dos times.
        val jogo = agenda.filter {
            it.canal != null && kotlin.math.abs(p.inicio - it.inicio) < 4 * 3_600_000L &&
                (igual(p.casa.nome, it.casa) || igual(p.fora.nome, it.fora))
        }.minByOrNull { kotlin.math.abs(p.inicio - it.inicio) }
        val canal = jogo?.canal
        if (canal != null) startActivity(Intent(this, MainActivity::class.java).putExtra(MainActivity.EXTRA_CANAL, canal.name))
        else Toast.makeText(this, "Ainda não há canal informado para este jogo.", Toast.LENGTH_SHORT).show()
    }
}
