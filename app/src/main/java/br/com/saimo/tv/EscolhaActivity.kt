package br.com.saimo.tv

import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.StateListDrawable
import android.text.TextUtils
import android.view.Gravity
import android.widget.ProgressBar
import android.widget.ScrollView
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.KeyEvent
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.lifecycle.lifecycleScope
import androidx.media3.common.util.UnstableApi
import kotlinx.coroutines.launch
import coil3.load

/**
 * A tela inicial: "Continuar assistindo" compacto e os quatro cards.
 * Também atende os links `saimo://` e a busca por voz.
 */
@UnstableApi
class EscolhaActivity : TelaComMenu(), Connect.Listener {

    override val aba = Aba.INICIO
    override val aoMenuInicio: (() -> Unit) = { focarPrimeiro() }


    private lateinit var status: TextView
    private lateinit var conteudo: ScrollView
    private lateinit var secaoContinuar: LinearLayout
    private lateinit var cardTv: View
    private lateinit var canaisTv: TextView
    private lateinit var totalFavoritos: TextView
    private val atualizacao by lazy { OfertaDeAtualizacao(this) { mostrarStatus(it) } }
    private var jaIniciou = false
    private val handler = Handler(Looper.getMainLooper())
    private var ultimoVoltar = 0L
    private var abertura: Abertura? = null
    private val depoisDaAbertura = mutableListOf<() -> Unit>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_escolha)
        status = findViewById(R.id.escolhaStatus)
        conteudo = findViewById(R.id.inicioConteudo)
        secaoContinuar = findViewById(R.id.inicioContinuar)
        window.setBackgroundDrawable(ColorDrawable(COR_FUNDO))
        montarCards()

        // A abertura entra antes de tudo e a tela carrega por baixo dela.
        if (Abertura.deveMostrar(intent, savedInstanceState)) {
            // Fica guardada depois de acabar: a soltura da tecla que pulou
            // ainda passa por ela.
            abertura = Abertura(this) {
                depoisDaAbertura.toList().forEach { it() }
                depoisDaAbertura.clear()
            }.also { it.mostrar() }
        }

        lifecycleScope.launch(semDerrubar) {
            // Ler 990 canais do disco leva segundos num TV Box fraco: fora da
            // linha da tela, para ela aparecer já.
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                if (Remote.channels.isEmpty()) Remote.loadCached(this@EscolhaActivity)
            }
            atualizarTela()
            // Primeira abertura (ou cache apagado): os endereços já estão ativos,
            // então baixa as listas sem a pessoa digitar nada.
            if (Remote.channels.isEmpty() && Enderecos.canais != null) {
                Listas.recarregar(this@EscolhaActivity.applicationContext)
                aoMudarListas()
            }
        }

        // A versão nova é oferecida aqui, antes de qualquer vídeo começar.
        conteudo.postDelayed({
            quandoAberturaAcabar { if (!isFinishing && Painel.dialogVisivel() == null) atualizacao.ofertar() }
        }, 2_500)
        lifecycleScope.launch(semDerrubar) { CanalNaTv.publicar(applicationContext) }

        val veioDeLink = intent?.action == Intent.ACTION_VIEW || intent?.action == Intent.ACTION_SEARCH
        atenderLink(intent)
        // "Ir direto ao último canal", escolhido em Ajustes: esta tela fica por
        // baixo, e VOLTAR do canal cai nela.
        // Com 2 ou mais perfis, a partida pergunta quem está assistindo; escolhido o
        // perfil, esta tela recomeça (com o extra) e segue para o último canal se for o caso.
        val depoisDoPerfil = intent?.getBooleanExtra(PerfisActivity.EXTRA_DEPOIS_DO_PERFIL, false) == true
        // Sem conta e sem ter escolhido "entrar sem login": primeiro as boas-vindas.
        fun seguirPartida() {
            if (savedInstanceState == null && !veioDeLink && !depoisDoPerfil && Perfis.deveEscolherAoAbrir()) {
                quandoAberturaAcabar {
                    if (!isFinishing) startActivity(Intent(this, PerfisActivity::class.java)
                        .putExtra(PerfisActivity.EXTRA_OBRIGATORIA, true))
                }
            } else if (savedInstanceState == null && !veioDeLink && Preferencias.abrirEm == "canal" &&
                Preferencias.ultimoCanal != null) {
                quandoAberturaAcabar { if (!isFinishing) startActivity(Intent(this, MainActivity::class.java)) }
            }
        }
        if (savedInstanceState == null && !veioDeLink && !depoisDoPerfil && BoasVindas.precisa(this)) {
            quandoAberturaAcabar { if (!isFinishing) BoasVindas.mostrar(this) { seguirPartida() } }
        } else {
            seguirPartida()
        }
    }

    override fun aoMudarListas() {
        lifecycleScope.launch(semDerrubar) {
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { Remote.loadCached(this@EscolhaActivity) }
            atualizarTela()
        }
    }

    /** Roda já, ou assim que a abertura sair de cena. */
    private fun quandoAberturaAcabar(acao: () -> Unit) {
        if (abertura?.ativa == true) depoisDaAbertura += acao else acao()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        atenderLink(intent)
    }

    override fun onStart() {
        super.onStart()
        if (jaIniciou) {
            atualizacao.retomarSePendente()
            // Voltando do player ou da ficha: o "continuar" mudou. O guia pode
            // ter saído da memória com o app em segundo plano.
            lifecycleScope.launch(semDerrubar) {
                atualizarTela()
            }
        }
        jaIniciou = true
    }

    // A sincronia da Conta Saimo terminou: o "Continuar assistindo" e os
    // favoritos trazidos de outro aparelho aparecem sem precisar sair da tela.
    private var sincronizadaVista = Conta.estado.sincronizadaEm
    private val aoSincronizar: (Conta.Estado) -> Unit = { e ->
        if (!e.sincronizando && e.erro == null && e.sincronizadaEm > sincronizadaVista) {
            sincronizadaVista = e.sincronizadaEm
            runOnUiThread { lifecycleScope.launch(semDerrubar) { atualizarTela() } }
        }
    }

    override fun onResume() {
        super.onResume()
        Connect.listener = this
        Connect.notificarMudancaDeEstado()
        // Favoritos e "continuar" podem ter mudado em outra tela.
        lifecycleScope.launch(semDerrubar) { atualizarTela() }
        Conta.assinar(aoSincronizar)
    }

    override fun onPause() {
        super.onPause()
        Conta.cancelar(aoSincronizar)
        if (Connect.listener === this) Connect.listener = null
    }

    override fun obterEstado(): org.json.JSONObject = org.json.JSONObject().apply {
        put("t", "state")
        put("mode", "idle")
        put("screen", "home")
        put("channel", "")
        put("playing", false)
        put("multi", false)
        put("active", 0)
        put("screens", org.json.JSONArray())
    }

    override fun sintonizarCanal(nome: String, metade: Int?) {
        startActivity(Intent(this, MainActivity::class.java).putExtra(MainActivity.EXTRA_CANAL, nome))
    }

    override fun simularTecla(keyCode: Int): Boolean {
        when (keyCode) {
            KeyEvent.KEYCODE_DPAD_UP -> {
                val focado = currentFocus
                if (focado == null || !conteudo.hasFocus()) {
                    MenuGlobal.focar(barraMenu, Aba.INICIO)
                    return true
                }
                val proximo = focado.focusSearch(View.FOCUS_UP)
                if (proximo != null && proximo !== focado) {
                    proximo.requestFocus(View.FOCUS_UP)
                    return true
                }
                MenuGlobal.focar(barraMenu, Aba.INICIO)
                return true
            }
            KeyEvent.KEYCODE_DPAD_DOWN -> {
                val focado = currentFocus
                if (focado == null || MenuGlobal.temFoco(barraMenu)) {
                    focarPrimeiro()
                    return true
                }
                val proximo = focado.focusSearch(View.FOCUS_DOWN)
                if (proximo != null && proximo !== focado) {
                    proximo.requestFocus(View.FOCUS_DOWN)
                    return true
                }
                conteudo.smoothScrollBy(0, 250)
                return true
            }
            KeyEvent.KEYCODE_DPAD_LEFT -> {
                val focado = currentFocus ?: return false
                val proximo = focado.focusSearch(View.FOCUS_LEFT)
                if (proximo != null && proximo !== focado) {
                    proximo.requestFocus(View.FOCUS_LEFT)
                    return true
                }
                return false
            }
            KeyEvent.KEYCODE_DPAD_RIGHT -> {
                val focado = currentFocus ?: return false
                val proximo = focado.focusSearch(View.FOCUS_RIGHT)
                if (proximo != null && proximo !== focado) {
                    proximo.requestFocus(View.FOCUS_RIGHT)
                    return true
                }
                return false
            }
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> {
                val focado = currentFocus
                if (focado != null) {
                    focado.performClick()
                    return true
                }
                return false
            }
            KeyEvent.KEYCODE_BACK, KeyEvent.KEYCODE_ESCAPE -> {
                val now = android.os.SystemClock.uptimeMillis()
                val event = KeyEvent(now, now, KeyEvent.ACTION_DOWN, keyCode, 0)
                onKeyDown(keyCode, event)
                return true
            }
        }
        val now = android.os.SystemClock.uptimeMillis()
        dispatchKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_DOWN, keyCode, 0))
        dispatchKeyEvent(KeyEvent(now, now + 10, KeyEvent.ACTION_UP, keyCode, 0))
        return true
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        abertura?.liberar()
        super.onDestroy()
    }

    private fun abrirAoVivo() {
        startActivity(Intent(this, MainActivity::class.java))
    }

    private fun focarPrimeiro() {
        if (vazioVisivel()) focarBotaoDoVazio()
        else cardTv.post { cardTv.requestFocus() }
    }

    // MARK: - Conteúdo

    private var primeiraVez = true

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    /** Contorno discreto; no foco, borda branca grossa. */
    private fun fundoDoCard() = StateListDrawable().apply {
        fun forma(cor: Int, borda: Int, largura: Int) = GradientDrawable().apply {
            setColor(cor)
            cornerRadius = dp(14).toFloat()
            setStroke(dp(largura), borda)
        }
        addState(intArrayOf(android.R.attr.state_focused), forma(0xFF2C2E36.toInt(), Color.WHITE, 3))
        addState(intArrayOf(android.R.attr.state_pressed), forma(0xFF2C2E36.toInt(), Color.WHITE, 2))
        addState(intArrayOf(), forma(COR_FUNDO, 0xFF5A5D66.toInt(), 1))
    }

    private fun texto(valor: String, tamanho: Float, cor: Int = Color.WHITE) = TextView(this).apply {
        text = valor
        textSize = tamanho
        setTextColor(cor)
        gravity = Gravity.CENTER
    }

    /** Monta um card e devolve a linha de baixo, para a contagem. */
    private fun card(nome: String, icone: Int, aoClicar: () -> Unit): Pair<View, TextView> {
        val detalhe = texto("", 14f, 0xFFB4B7C2.toInt())
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            background = fundoDoCard()
            isFocusable = true
            isClickable = true
            setOnClickListener { aoClicar() }
            addView(ImageView(this@EscolhaActivity).apply {
                setImageResource(icone)
                imageTintList = ColorStateList.valueOf(Color.WHITE)
            }, LinearLayout.LayoutParams(dp(40), dp(40)))
            addView(texto(nome, 20f))
            addView(detalhe)
        }
        val linha = findViewById<LinearLayout>(R.id.inicioCards)
        linha.addView(card, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f)
            .apply { marginStart = dp(6); marginEnd = dp(6) })
        return card to detalhe
    }

    private fun montarCards() {
        val (tv, canais) = card("TV ao vivo", R.drawable.ic_live_tv) { abrirAoVivo() }
        cardTv = tv
        canaisTv = canais
        card("Filmes", R.drawable.ic_movie) { startActivity(PaginaActivity.intent(this, "filmes")) }
        card("Séries", R.drawable.ic_list) { startActivity(PaginaActivity.intent(this, "series")) }
        totalFavoritos = card(getString(R.string.vod_favoritos), R.drawable.ic_star) {
            startActivity(GradeActivity.intent(this, GradeActivity.FAVORITOS))
        }.second
    }

    private fun atualizarTela() {
        if (isFinishing || isDestroyed) return
        val canais = MinhasListas.somar(Remote.channels, false)
        canaisTv.text = if (canais.isEmpty()) "" else "${canais.size} canais"
        val favoritos = canais.count { Favorites.contains(it.name) } + VodFavoritos.lista(this).size
        totalFavoritos.text = favoritos.toString()
        mostrarContinuar()

        val temFonte = Enderecos.temAlgum || MinhasListas.todas().isNotEmpty() || AddonsStore.temAtivo()
        if (!temFonte) {
            // Esconde o conteúdo para o aviso não ficar por cima dos cards.
            conteudo.visibility = View.INVISIBLE
            mostrarVazio(getString(R.string.vazio_inicio))
            quandoAberturaAcabar { focarBotaoDoVazio() }
        } else {
            esconderVazio()
            conteudo.visibility = View.VISIBLE
            if (primeiraVez) {
                primeiraVez = false
                quandoAberturaAcabar { focarPrimeiro() }
            }
        }
    }

    /** Miniaturas horizontais no "Continuar assistindo", sem alterar a ação original. */
    private fun mostrarContinuar() {
        val linha = findViewById<LinearLayout>(R.id.inicioContinuarLista)
        val tinhaFoco = linha.hasFocus()
        linha.removeAllViews()
        val cartoes = continuar()?.cartoes.orEmpty()
        secaoContinuar.visibility = if (cartoes.isEmpty()) View.GONE else View.VISIBLE

        for (cartao in cartoes) {
            val item = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(4), dp(4), dp(4), dp(4))
                background = fundoDoCard()
                isFocusable = true
                isClickable = true
                setOnClickListener { cartao.aoEscolher() }
                setOnLongClickListener { cartao.aoMenu?.invoke(); true }
                setOnKeyListener { _, codigo, evento ->
                    if (codigo == KeyEvent.KEYCODE_MENU && evento.action == KeyEvent.ACTION_DOWN) {
                        cartao.aoMenu?.invoke()
                        true
                    } else false
                }
            }

            val quadro = android.widget.FrameLayout(this).apply {
                background = fundoDoCard()
                clipToOutline = true
            }
            val imagem = ImageView(this).apply {
                scaleType = ImageView.ScaleType.CENTER_CROP
                contentDescription = cartao.titulo
                val url = Generos.capa(
                    cartao.nomeDaCapa ?: cartao.titulo,
                    cartao.procurarCapa ?: false
                )
                if (!url.isNullOrBlank()) load(url)
            }
            quadro.addView(imagem, android.widget.FrameLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.MATCH_PARENT
            ))

            val progresso = ProgressBar(
                this, null, android.R.attr.progressBarStyleHorizontal
            ).apply {
                max = 1000
                progress = ((cartao.progresso ?: 0f) * 1000).toInt()
                progressTintList = ColorStateList.valueOf(getColor(R.color.accent))
                progressBackgroundTintList = ColorStateList.valueOf(0x99000000.toInt())
            }
            quadro.addView(progresso, android.widget.FrameLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(4), Gravity.BOTTOM
            ))

            item.addView(quadro, LinearLayout.LayoutParams(dp(196), dp(110)))
            item.addView(texto(cartao.titulo, 12f).apply {
                gravity = Gravity.START
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
                setPadding(dp(3), dp(5), dp(3), 0)
            }, LinearLayout.LayoutParams(dp(196), LinearLayout.LayoutParams.WRAP_CONTENT))

            linha.addView(item, LinearLayout.LayoutParams(dp(204), dp(146))
                .apply { marginStart = dp(6); marginEnd = dp(6) })
        }
        if (tinhaFoco) linha.getChildAt(0)?.requestFocus() ?: focarPrimeiro()
    }

    private fun continuar(): Inicio.Fila? {
        val itens = Progresso.emAndamento(this).take(40)
        if (itens.isEmpty()) return null
        return Inicio.Fila(getString(R.string.vod_continuar), itens.map { a ->
            val alvo = a.endereco?.alvo
            Inicio.Cartao(
                titulo = a.rotulo,
                capa = "",
                inicial = a.titulo.take(1).uppercase(),
                progresso = a.fracao,
                procurarCapa = a.serie,
                nomeDaCapa = a.titulo,
                alvo = alvo,
                aoMenu = {
                    Painel.mostrar(this, a.rotulo, listOfNotNull(
                        alvo?.let { Painel.Item(getString(R.string.inicio_abrir_ficha), icone = R.drawable.ic_info) { FichaActivity.abrir(this, it) } },
                        Painel.Item(getString(R.string.inicio_remover_continuar)) {
                            Progresso.esquecer(this, a)
                            lifecycleScope.launch(semDerrubar) { atualizarTela() }
                        }))
                },
                aoRemover = {
                    Progresso.esquecer(this, a)
                    lifecycleScope.launch(semDerrubar) { atualizarTela() }
                },
            ) {
                if (alvo != null) {
                    val (t, e) = if (a.terminado) a.temporada to a.episodio + 1 else a.temporada to a.episodio
                    PlayerActivity.abrir(this, alvo, t, e)
                } else {
                    BuscaActivity.abrir(this, Generos.semAno(a.titulo))
                }
            }
        })
    }

    // MARK: - Teclas

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        // Durante a abertura qualquer tecla pula, e nenhuma chega às fileiras.
        if (abertura?.tecla(event) == true) return true
        return super.dispatchKeyEvent(event)
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        when (keyCode) {
            KeyEvent.KEYCODE_GUIDE, KeyEvent.KEYCODE_CHANNEL_UP,
            KeyEvent.KEYCODE_CHANNEL_DOWN, KeyEvent.KEYCODE_TV -> { abrirAoVivo(); return true }
            KeyEvent.KEYCODE_SEARCH -> { BuscaActivity.abrir(this); return true }
            KeyEvent.KEYCODE_BACK, KeyEvent.KEYCODE_ESCAPE -> {
                // Primeiro VOLTAR sobe para o menu; o segundo, de lá, pede
                // confirmação — sair do app sem querer é o erro mais comum.
                if (!MenuGlobal.temFoco(barraMenu)) {
                    conteudo.scrollTo(0, 0)
                    MenuGlobal.focar(barraMenu, Aba.INICIO)
                    return true
                }
                val agora = System.currentTimeMillis()
                if (agora - ultimoVoltar > 2_500) {
                    ultimoVoltar = agora
                    Toast.makeText(this, R.string.inicio_sair, Toast.LENGTH_SHORT).show()
                    return true
                }
            }
        }
        return super.onKeyDown(keyCode, event)
    }

    /**
     * Link vindo de fora do app: o "Continuar assistindo" e a fileira do
     * Saimo na tela inicial, e a busca por voz do sistema.
     */
    private fun atenderLink(intent: Intent?) {
        when (intent?.action) {
            Intent.ACTION_VIEW -> {
                if (intent.data?.host == "inicio") return
                Links.abrir(this, intent.data)
                intent.data = null
            }
            Intent.ACTION_SEARCH -> {
                val termo = intent.getStringExtra(android.app.SearchManager.QUERY)?.trim().orEmpty()
                if (termo.isNotEmpty()) BuscaActivity.abrir(this, termo)
                intent.action = null
            }
        }
    }

    private fun mostrarStatus(texto: String) {
        status.text = texto
        status.visibility = View.VISIBLE
    }

    companion object {
        private val COR_FUNDO = 0xFF17181C.toInt()

        /** Volta à tela inicial, fechando o que estiver por cima dela. */
        fun voltar(context: Context) = context.startActivity(Intent(context, EscolhaActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP))
    }
}
