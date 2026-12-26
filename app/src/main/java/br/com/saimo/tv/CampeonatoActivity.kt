package br.com.saimo.tv

import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.StateListDrawable
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.lifecycle.lifecycleScope
import androidx.media3.common.util.UnstableApi
import br.com.saimo.tv.Campeonatos.Partida
import coil3.load
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * A página de um campeonato: jogo em destaque, jogos da rodada e tabela.
 * Sem campeonato escolhido, mostra os jogos da agenda que não são dos sete.
 */
@UnstableApi
class CampeonatoActivity : TelaComMenu() {

    private var liga: Campeonatos.Liga? = null
    private var placar: Campeonatos.Placar? = null
    private var tabela: List<Campeonatos.Grupo> = emptyList()
    private var agenda: List<AgendaDeJogos.Jogo> = emptyList()
    private var abaAtual = 0
    private lateinit var corpo: LinearLayout
    private val abas = mutableListOf<TextView>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        liga = Campeonatos.LIGAS.firstOrNull { it.espn == intent.getStringExtra(LIGA) }
        setContentView(R.layout.activity_campeonato)
        barraMenu?.visibility = View.GONE
        findViewById<View>(R.id.campeonatoInicio).setOnClickListener { MenuGlobal.ir(this, Aba.INICIO, Aba.NENHUMA) }
        findViewById<View>(R.id.campeonatoAgenda).visibility = View.GONE
        findViewById<View>(R.id.campeonatoAgenda).setOnClickListener { MenuGlobal.ir(this, Aba.EVENTOS, Aba.NENHUMA) }
        montarTopo()
        carregar()
    }

    private fun montarTopo() {
        val raiz = findViewById<LinearLayout>(R.id.campeonatoRaiz)
        val logo = ImageView(this)
        val titulos = coluna().apply {
            addView(texto(liga?.nome ?: "Outros campeonatos", 26f, negrito = true))
            addView(texto(liga?.frase ?: "Jogos de hoje e dos próximos dias", 13f, CINZA))
        }
        raiz.addView(linha().apply {
            if (liga != null) addView(logo, LinearLayout.LayoutParams(dp(72), dp(64)).apply { marginEnd = dp(20) })
            addView(titulos)
        })
        liga?.let { l ->
            if (l.arte != 0) logo.setImageResource(l.arte)
            else lifecycleScope.launch(semDerrubar) { Campeonatos.logo(l)?.let { logo.load(it) } }
        }
        if (liga != null) {
            val barra = linha()
            listOf("Rodada atual", "Próximas rodadas", "Classificação").forEachIndexed { i, nome ->
                val botao = pilula(nome) { trocarAba(i) }
                abas += botao
                barra.addView(botao, LinearLayout.LayoutParams(-2, dp(34)).apply { marginEnd = dp(10) })
            }
            raiz.addView(barra, margem(topo = 12))
        }
        corpo = coluna()
        raiz.addView(corpo, margem(topo = 12))
    }

    private fun carregar() {
        corpo.removeAllViews()
        corpo.addView(texto("Carregando…", 15f, CINZA))
        lifecycleScope.launch(semDerrubar) {
            // A agenda do Saimo é quem diz em que canal cada jogo passa.
            val daAgenda = async(Dispatchers.IO) {
                runCatching {
                    if (Remote.channels.isEmpty()) Remote.loadCached(this@CampeonatoActivity)
                    AgendaDeJogos.buscar(true)
                }.getOrNull().orEmpty()
            }
            val l = liga
            if (l == null) {
                val dosSete = Campeonatos.LIGAS.map { async { Campeonatos.placar(it) } }.flatMap { it.await()?.partidas.orEmpty() }
                val agora = System.currentTimeMillis()
                agenda = daAgenda.await().filter { j -> !j.acabou(agora) && dosSete.none { mesmo(it, j) } }.sortedBy { it.inicio }
                mostrarOutros()
            } else {
                val daTabela = async { Campeonatos.tabela(l) }
                placar = Campeonatos.placar(l)
                agenda = daAgenda.await()
                tabela = daTabela.await()
                if (!isFinishing && !isDestroyed) trocarAba(abaAtual)
                abas.getOrNull(abaAtual)?.requestFocus()
            }
        }
    }

    private fun trocarAba(qual: Int) {
        abaAtual = qual
        abas.forEachIndexed { i, v -> v.isSelected = i == qual }
        corpo.removeAllViews()
        if (qual == 2) { mostrarTabela(); return }
        val dados = placar
        if (dados == null) {
            corpo.addView(texto("Não foi possível carregar os jogos.", 15f, CINZA))
            corpo.addView(pilula("Tentar de novo") { carregar() }, LinearLayout.LayoutParams(-2, dp(34)).apply { topMargin = dp(10) })
            return
        }
        // A rodada atual: do primeiro jogo que não acabou até quatro dias depois dele.
        val abertos = dados.partidas.filter { it.estado != "post" }
        val limite = (abertos.firstOrNull()?.inicio ?: 0L) + 4 * 86_400_000L
        val (rodada, depois) = abertos.partition { it.inicio < limite }
        if (abertos.isEmpty()) {
            corpo.addView(texto("Nenhum jogo marcado para os próximos 45 dias.", 15f, CINZA))
            return
        }
        if (qual == 1) {
            if (depois.isEmpty()) corpo.addView(texto("As próximas rodadas ainda não foram divulgadas.", 15f, CINZA))
            else depois.take(40).chunked(5).forEach { corpo.addView(fileira(it.map { p -> cartao(p) }), margem(topo = 8)) }
            return
        }
        val principal = rodada.firstOrNull { it.estado == "in" } ?: rodada.firstOrNull { canal(it) != null } ?: rodada.first()
        corpo.addView(destaque(principal))
        corpo.addView(secao("Jogos desta rodada"), margem(topo = 14))
        corpo.addView(fileira(rodada.map { cartao(it) }), margem(topo = 6))
        if (tabela.size == 1) {
            corpo.addView(secao("Classificação - Top 5"), margem(topo = 12))
            val cartoes = tabela[0].times.take(5).mapIndexed { i, t -> posicao(i + 1, t) }
            corpo.addView(fileira(cartoes + pilula("Ver classificação") { trocarAba(2); abas[2].requestFocus() }), margem(topo = 6))
        }
    }

    private fun destaque(p: Partida): View = linha().apply {
        background = fundo()
        isFocusable = true
        setPadding(dp(18), dp(12), dp(18), dp(12))
        foreground = contorno()
        setOnClickListener { assistir(p) }
        fun lado(t: Campeonatos.Time) = coluna().apply {
            gravity = Gravity.CENTER_HORIZONTAL
            addView(escudo(t.escudo), LinearLayout.LayoutParams(dp(54), dp(54)))
            addView(texto(t.nome, 14f).apply { gravity = Gravity.CENTER })
        }
        addView(lado(p.casa), LinearLayout.LayoutParams(0, -2, 1f))
        addView(coluna().apply {
            gravity = Gravity.CENTER_HORIZONTAL
            addView(texto(if (p.estado == "in") "Ao vivo" else quando(p.inicio), 13f, CINZA))
            addView(texto(if (p.estado == "pre") "X" else "${p.casa.gols} X ${p.fora.gols}", 28f, negrito = true))
            addView(texto(if (canal(p) != null) "▶ Assistir" else "Sem canal", 13f))
        }, LinearLayout.LayoutParams(0, -2, 1f))
        addView(lado(p.fora), LinearLayout.LayoutParams(0, -2, 1f))
        addView(coluna().apply {
            addView(texto(SimpleDateFormat("EEE, dd/MM", BR).format(Date(p.inicio)), 13f))
            if (p.estadio.isNotEmpty()) addView(texto(p.estadio, 12f, CINZA))
            canal(p)?.let { addView(texto(it.name, 12f, CINZA)) }
        }, LinearLayout.LayoutParams(dp(170), -2).apply { marginStart = dp(16) })
    }

    private fun cartao(p: Partida): View = coluna().apply {
        gravity = Gravity.CENTER_HORIZONTAL
        background = fundo()
        foreground = contorno()
        isFocusable = true
        setPadding(dp(8), dp(8), dp(8), dp(8))
        setOnClickListener { assistir(p) }
        addView(texto(if (p.estado == "in") "Ao vivo" else quando(p.inicio), 11f, CINZA))
        addView(linha().apply {
            addView(escudo(p.casa.escudo), LinearLayout.LayoutParams(dp(34), dp(34)))
            addView(texto(if (p.estado == "pre") "x" else "${p.casa.gols} x ${p.fora.gols}", 14f, negrito = true)
                .apply { setPadding(dp(8), 0, dp(8), 0) })
            addView(escudo(p.fora.escudo), LinearLayout.LayoutParams(dp(34), dp(34)))
        }, margem(topo = 4, largura = -2))
        addView(texto("${p.casa.nome} x ${p.fora.nome}", 10f, CINZA).apply { gravity = Gravity.CENTER }, margem(topo = 4))
        layoutParams = LinearLayout.LayoutParams(dp(156), -2)
    }

    private fun posicao(numero: Int, t: Campeonatos.Posicao): View = linha().apply {
        background = fundo()
        foreground = contorno()
        isFocusable = true
        setPadding(dp(10), dp(6), dp(10), dp(6))
        addView(texto("$numero", 16f, negrito = true))
        addView(escudo(t.escudo), LinearLayout.LayoutParams(dp(26), dp(26)).apply { marginStart = dp(8); marginEnd = dp(8) })
        addView(coluna().apply {
            addView(texto(t.nome, 11f))
            addView(texto("${t.pontos} pts", 10f, CINZA))
        })
        layoutParams = LinearLayout.LayoutParams(dp(136), -2)
    }

    private fun mostrarTabela() {
        if (tabela.isEmpty()) { corpo.addView(texto("Classificação indisponível.", 15f, CINZA)); return }
        for (grupo in tabela) {
            if (tabela.size > 1) corpo.addView(secao(grupo.nome), margem(topo = 10))
            grupo.times.forEachIndexed { i, t ->
                corpo.addView(linha().apply {
                    background = fundo()
                    foreground = contorno()
                    isFocusable = true
                    setPadding(dp(14), dp(6), dp(14), dp(6))
                    addView(texto("${i + 1}", 14f, negrito = true), LinearLayout.LayoutParams(dp(30), -2))
                    addView(escudo(t.escudo), LinearLayout.LayoutParams(dp(24), dp(24)).apply { marginEnd = dp(10) })
                    addView(texto(t.nome, 14f), LinearLayout.LayoutParams(0, -2, 1f))
                    addView(texto("${t.pontos} pts", 14f))
                }, margem(topo = 4))
            }
        }
    }

    private fun mostrarOutros() {
        if (isFinishing || isDestroyed) return
        corpo.removeAllViews()
        if (agenda.isEmpty()) {
            corpo.addView(texto("Nenhum jogo de outros campeonatos agora.", 15f, CINZA))
            corpo.addView(pilula("Tentar de novo") { carregar() }, LinearLayout.LayoutParams(-2, dp(34)).apply { topMargin = dp(10) })
            return
        }
        val agora = System.currentTimeMillis()
        agenda.groupBy { it.liga.ifEmpty { "Outros" } }.forEach { (nome, jogos) ->
            corpo.addView(secao(nome), margem(topo = 10))
            corpo.addView(fileira(jogos.map { j ->
                coluna().apply {
                    gravity = Gravity.CENTER_HORIZONTAL
                    background = fundo()
                    foreground = contorno()
                    isFocusable = true
                    setPadding(dp(8), dp(8), dp(8), dp(8))
                    setOnClickListener { sintonizar(j.canal) }
                    addView(texto(if (j.aoVivo(agora)) "Ao vivo" else AgendaDeJogos.quando(context, j.inicio, agora), 11f, CINZA))
                    addView(linha().apply {
                        addView(escudo(j.casaLogo), LinearLayout.LayoutParams(dp(34), dp(34)))
                        addView(texto("x", 14f, negrito = true).apply { setPadding(dp(8), 0, dp(8), 0) })
                        addView(escudo(j.foraLogo), LinearLayout.LayoutParams(dp(34), dp(34)))
                    }, margem(topo = 4, largura = -2))
                    addView(texto(j.titulo, 10f, CINZA), margem(topo = 4, largura = -2))
                    addView(texto(j.canal?.name ?: "Sem canal", 10f))
                    layoutParams = LinearLayout.LayoutParams(dp(170), -2)
                }
            }), margem(topo = 6))
        }
        corpo.post { if (corpo.childCount > 1) corpo.getChildAt(1).requestFocus() }
    }

    // MARK: - Canal

    private fun mesmo(p: Partida, j: AgendaDeJogos.Jogo) =
        kotlin.math.abs(p.inicio - j.inicio) < 4 * 3_600_000L &&
            (AgendaDeJogos.mesmoTime(p.casa.nome, j.casa) || AgendaDeJogos.mesmoTime(p.fora.nome, j.fora))

    private fun canal(p: Partida): Channel? = agenda.firstOrNull { mesmo(p, it) }?.canal

    private fun assistir(p: Partida) = sintonizar(canal(p))

    private fun sintonizar(canal: Channel?) {
        if (canal == null) Toast.makeText(this, "Sem canal na sua lista para este jogo", Toast.LENGTH_SHORT).show()
        else startActivity(Intent(this, MainActivity::class.java).putExtra(MainActivity.EXTRA_CANAL, canal.name))
    }

    // MARK: - Peças

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
    private fun linha() = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
    private fun coluna() = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
    private fun margem(topo: Int = 0, largura: Int = -1) =
        LinearLayout.LayoutParams(largura, -2).apply { topMargin = dp(topo) }
    private fun texto(t: String, tamanho: Float, cor: Int = Color.WHITE, negrito: Boolean = false) = TextView(this).apply {
        text = t; textSize = tamanho; setTextColor(cor); maxLines = 1
        ellipsize = android.text.TextUtils.TruncateAt.END
        if (negrito) typeface = Typeface.DEFAULT_BOLD
    }
    private fun secao(nome: String) = texto(nome, 14f, negrito = true)
    private fun escudo(url: String) = ImageView(this).apply { if (url.isNotEmpty()) load(url) }
    private fun forma(cor: Int, borda: Int, largura: Int) = GradientDrawable().apply {
        setColor(cor); cornerRadius = dp(12).toFloat(); setStroke(dp(largura), borda)
    }
    private fun fundo() = forma(0xFF0E0E10.toInt(), 0x33FFFFFF, 1)
    private fun contorno() = StateListDrawable().apply {
        addState(intArrayOf(android.R.attr.state_focused), forma(0, Color.WHITE, 2))
        addState(intArrayOf(), GradientDrawable())
    }
    private fun pilula(nome: String, acao: () -> Unit) = texto(nome, 12f).apply {
        gravity = Gravity.CENTER
        setPadding(dp(16), 0, dp(16), 0)
        isFocusable = true
        background = StateListDrawable().apply {
            addState(intArrayOf(android.R.attr.state_focused), forma(0x44FFFFFF, Color.WHITE, 2))
            addState(intArrayOf(android.R.attr.state_selected), forma(0x22FFFFFF, Color.WHITE, 1))
            addState(intArrayOf(), forma(0, 0x44FFFFFF, 1))
        }
        setOnClickListener { acao() }
    }
    private fun fileira(itens: List<View>) = HorizontalScrollView(this).apply {
        isHorizontalScrollBarEnabled = false
        isFocusable = false
        addView(linha().apply {
            itens.forEach { v ->
                val p = (v.layoutParams as? LinearLayout.LayoutParams) ?: LinearLayout.LayoutParams(-2, dp(40))
                p.marginEnd = dp(10)
                addView(v, p)
            }
        })
    }
    private fun quando(inicio: Long) = SimpleDateFormat("EEE dd/MM · HH:mm", BR).format(Date(inicio))

    companion object {
        private const val LIGA = "campeonato.liga"
        private val CINZA = 0xFFB8B8BE.toInt()
        private val BR = Locale("pt", "BR")

        /** [liga] nula abre "Outros campeonatos". */
        fun abrir(context: Context, liga: Campeonatos.Liga?) =
            context.startActivity(Intent(context, CampeonatoActivity::class.java).putExtra(LIGA, liga?.espn))
    }
}
