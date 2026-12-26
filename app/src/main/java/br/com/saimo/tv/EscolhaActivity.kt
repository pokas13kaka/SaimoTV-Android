package br.com.saimo.tv

import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Color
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
import android.widget.FrameLayout
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * A tela inicial: "Continuar assistindo" compacto e os quatro cards.
 * Também atende os links `saimo://` e a busca por voz.
 */
@UnstableApi
class EscolhaActivity : TelaComMenu(), Connect.Listener {

    override val aba = Aba.INICIO
    override val aoMenuInicio: (() -> Unit) = { focarPrimeiro() }


    private val tv = BuildConfig.FLAVOR != "celular"
    private var filmesMostrados = emptyList<String>()
    private val itensDoMenu = mutableListOf<Pair<TextView, CharSequence>>()
    private var menuRecolhido = false
    private var animacaoMenu: android.animation.ValueAnimator? = null
    private var sombraMenu: View? = null
    private var canaisDoPainel: List<Channel?> = emptyList()
    private var larguraDoCartao = 0
    private val relogioDoGuia = object : Runnable {
        override fun run() {
            mostrarDestaque()
            handler.postDelayed(this, 60_000)
        }
    }
    /* Os canais do painel grande passam sozinhos; qualquer tecla reinicia a contagem. */
    private var indiceDoPainel = 0
    private val girarCanais = object : Runnable {
        override fun run() {
            proximoCanal()
            handler.postDelayed(this, TEMPO_DO_CANAL)
        }
    }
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
        setContentView(if (tv) R.layout.activity_home_tv else R.layout.activity_escolha)
        status = findViewById(R.id.escolhaStatus)
        conteudo = findViewById(R.id.inicioConteudo)
        secaoContinuar = findViewById(R.id.inicioContinuar)
        window.setBackgroundDrawable(GradientDrawable(GradientDrawable.Orientation.TL_BR,
            intArrayOf(0xFF0E1A22.toInt(), 0xFF14262E.toInt(), 0xFF17181C.toInt())))
        if (tv) {
            window.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(0xFF050507.toInt()))
            montarDestaque()
            lifecycleScope.launch(semDerrubar) {
                kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                    if (Remote.channels.isEmpty()) Remote.loadCached(this@EscolhaActivity)
                }
                Epg.carregarCache(applicationContext)
                mostrarDestaque()
                Epg.load(applicationContext) { runOnUiThread { mostrarDestaque() } }
            }
        } else montarCards()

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
        if (tv) {
            val i = itensDoMenu.indexOfFirst { it.first.tag == Aba.PERFIL }
            if (i >= 0) {
                val (v, _) = itensDoMenu[i]
                itensDoMenu[i] = v to Perfis.ativo().nome
                if (!menuRecolhido) v.text = Perfis.ativo().nome
                v.contentDescription = Perfis.ativo().nome
                fotoDoPerfilNoMenu(v, (resources.displayMetrics.heightPixels * 0.047f).toInt())
            }
            handler.removeCallbacks(relogioDoGuia)
            handler.post(relogioDoGuia)
            handler.removeCallbacks(girarCanais)
            handler.postDelayed(girarCanais, TEMPO_DO_CANAL)
        }
        // Favoritos e "continuar" podem ter mudado em outra tela.
        lifecycleScope.launch(semDerrubar) { atualizarTela() }
        Conta.assinar(aoSincronizar)
    }

    override fun onPause() {
        super.onPause()
        Conta.cancelar(aoSincronizar)
        handler.removeCallbacks(relogioDoGuia)
        handler.removeCallbacks(girarCanais)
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
                if (tv && MenuGlobal.temFoco(barraMenu)) {
                    focado?.focusSearch(View.FOCUS_UP)?.requestFocus()
                    return true
                }
                if (focado == null || (!conteudo.hasFocus() && painelCatalogo?.hasFocus() != true)) {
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
                if (tv && MenuGlobal.temFoco(barraMenu)) {
                    focado?.focusSearch(View.FOCUS_DOWN)?.requestFocus()
                    return true
                }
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
        if (catalogoAberto) { painelCatalogo?.post { painelCatalogo?.requestFocus(View.FOCUS_DOWN) }; return }
        if (vazioVisivel()) focarBotaoDoVazio()
        else cardTv.post { cardTv.requestFocus() }
    }

    // MARK: - Conteúdo

    private var primeiraVez = true

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    /** Vidro escuro; no foco, contorno turquesa. */
    private fun fundoDoCard() = StateListDrawable().apply {
        fun forma(cima: Long, baixo: Long, borda: Long, largura: Int) =
            GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(cima.toInt(), baixo.toInt())).apply {
                cornerRadius = dp(10).toFloat()
                setStroke(dp(largura), borda.toInt())
            }
        addState(intArrayOf(android.R.attr.state_focused), forma(0x40FFFFFF, 0x404FE3D1, 0xFF4FE3D1, 3))
        addState(intArrayOf(android.R.attr.state_pressed), forma(0x40FFFFFF, 0x404FE3D1, 0xFF4FE3D1, 2))
        addState(intArrayOf(), forma(0x22FFFFFF, 0x0DFFFFFF, 0x33FFFFFF, 1))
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
            gravity = Gravity.BOTTOM or Gravity.START
            setPadding(dp(18), dp(18), dp(18), dp(18))
            background = fundoDoCard()
            setOnFocusChangeListener { v, foco ->
                val escala = if (foco) 1.06f else 1f
                v.animate().scaleX(escala).scaleY(escala).setDuration(120).start()
            }
            isFocusable = true
            isClickable = true
            setOnClickListener { aoClicar() }
            addView(ImageView(this@EscolhaActivity).apply {
                setImageResource(icone)
                imageTintList = ColorStateList.valueOf(Color.WHITE)
            }, LinearLayout.LayoutParams(dp(48), dp(48)).apply { bottomMargin = dp(14) })
            addView(texto(nome, 22f).apply { gravity = Gravity.START })
            addView(detalhe.apply { gravity = Gravity.START })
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
        if (tv) {
            mostrarDestaque()
            lifecycleScope.launch(semDerrubar) { mostrarFilmes() }
        } else {
            canaisTv.text = if (canais.isEmpty()) "" else "${canais.size} canais"
            val favoritos = canais.count { Favorites.contains(it.name) } + VodFavoritos.lista(this).size
            totalFavoritos.text = favoritos.toString()
        }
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

    /** Fileira compacta: só o nome e a barra de progresso, sem capa. */
    private fun mostrarContinuar() {
        val linha = findViewById<LinearLayout>(R.id.inicioContinuarLista)
        val tinhaFoco = linha.hasFocus()
        linha.removeAllViews()
        val cartoes = continuar()?.cartoes.orEmpty()
        secaoContinuar.visibility = if (cartoes.isEmpty()) View.GONE else View.VISIBLE
        if (tv) {
            for (cartao in cartoes) {
                val serie = cartao.procurarCapa == true
                val capa = cartaoDeCapa(cartao.titulo, cartao.nomeDaCapa ?: cartao.titulo, "", serie, cartao.aoEscolher)
                capa.setOnLongClickListener { cartao.aoMenu?.invoke(); true }
                capa.setOnKeyListener { _, codigo, evento ->
                    if (codigo == KeyEvent.KEYCODE_MENU && evento.action == KeyEvent.ACTION_DOWN) {
                        cartao.aoMenu?.invoke()
                        true
                    } else false
                }
                capa.addView(ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
                    max = 1000
                    progress = ((cartao.progresso ?: 0f) * 1000).toInt()
                    progressTintList = ColorStateList.valueOf(0xFFB51225.toInt())
                }, FrameLayout.LayoutParams(-1, dp(4), Gravity.BOTTOM))
                linha.addView(capa, LinearLayout.LayoutParams(dp(118), dp(172)).apply { marginEnd = dp(10) })
            }
        } else for (cartao in cartoes) {
            val item = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(12), dp(4), dp(12), dp(4))
                if (tv) setBackgroundResource(R.drawable.home_menu_item) else background = fundoDoCard()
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
                addView(texto("▶  " + cartao.titulo, 14f).apply {
                    gravity = Gravity.START
                    maxLines = 1
                    ellipsize = TextUtils.TruncateAt.END
                })
                addView(ProgressBar(this@EscolhaActivity, null, android.R.attr.progressBarStyleHorizontal).apply {
                    max = 1000
                    progress = ((cartao.progresso ?: 0f) * 1000).toInt()
                    progressTintList = ColorStateList.valueOf(if (tv) 0xFFB51225.toInt() else getColor(R.color.accent))
                }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(4))
                    .apply { topMargin = dp(6) })
            }
            linha.addView(item, LinearLayout.LayoutParams(dp(180), dp(56))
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

    // MARK: - Inicial da TV

    override fun criarMenuLateral(): View? {
        if (!tv) return null
        val lista = LinearLayout(this).apply {
            id = R.id.menuGlobalAbas
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), dp(20), dp(4), dp(8))
        }
        itensDoMenu.clear()
        val altura = resources.displayMetrics.heightPixels
        val icone_ = (altura * 0.047f).toInt()
        fun item(aba: Aba, nome: CharSequence, icone: Int, cor: Int = Color.WHITE, aoClicar: () -> Unit) {
            lista.addView(TextView(this).apply {
                tag = aba
                text = nome
                contentDescription = nome
                itensDoMenu += this to nome
                setTextColor(Color.WHITE)
                setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, altura * 0.033f)
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(12), 0, dp(4), 0)
                setCompoundDrawablesRelative(getDrawable(icone)?.mutate()?.apply {
                    setTint(cor)
                    setBounds(0, 0, icone_, icone_)
                }, null, null, null)
                compoundDrawablePadding = dp(12)
                background = fundoDoItem()
                isSelected = aba == Aba.INICIO
                isFocusable = true
                isClickable = true
                setOnClickListener { aoClicar() }
            }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, (altura * 0.095f).toInt())
                .apply { bottomMargin = (altura * 0.008f).toInt() })
        }
        fun ir(aba: Aba) = MenuGlobal.ir(this, aba, Aba.INICIO)
        item(Aba.BUSCAR, "Busca", R.drawable.ic_menu_busca) { ir(Aba.BUSCAR) }
        item(Aba.INICIO, "Início", R.drawable.ic_menu_inicio) { if (catalogoAberto) fecharCatalogo(); focarPrimeiro() }
        item(Aba.AO_VIVO, "Agora na TV", R.drawable.ic_menu_tv) { ir(Aba.AO_VIVO) }
        item(Aba.ON_DEMAND, "Catálogo", R.drawable.ic_menu_lista) { escolherNoCatalogo() }
        if (!BuildConfig.LOJA) {
            val planos = android.text.SpannableString("Conheça os planos  TV").apply {
                setSpan(android.text.style.BackgroundColorSpan(0xFFB51225.toInt()), length - 2, length, 0)
                setSpan(android.text.style.RelativeSizeSpan(0.75f), length - 2, length, 0)
            }
            item(Aba.APOIE, planos, R.drawable.ic_menu_planos) { ir(Aba.APOIE) }
        }
        item(Aba.PERFIL, Perfis.ativo().nome, R.drawable.ic_info, 0xFF535353.toInt()) { ir(Aba.PERFIL) }
        fotoDoPerfilNoMenu(lista.findViewWithTag(Aba.PERFIL), icone_)
        item(Aba.AJUSTES, "Configurações", R.drawable.ic_menu_ajustes) { ir(Aba.AJUSTES) }
        return ScrollView(this).apply {
            isFocusable = false
            isVerticalScrollBarEnabled = false
            layoutParams = LinearLayout.LayoutParams(dp(MENU_ABERTO), LinearLayout.LayoutParams.MATCH_PARENT)
            addView(lista)
        }
    }

    /** No item do perfil, a foto escolhida no lugar do ícone. */
    private fun fotoDoPerfilNoMenu(v: TextView, lado: Int) {
        val foto = PerfisActivity.avatarDrawable(this, Perfis.ativo(), lado) ?: return
        v.setCompoundDrawablesRelative(foto, null, null, null)
    }

    private var painelCatalogo: View? = null
    private val catalogoAberto get() = painelCatalogo?.visibility == View.VISIBLE

    private fun escolherNoCatalogo() {
        val painel = painelCatalogo ?: PainelCatalogo.criar(this).also {
            (conteudo.parent as android.view.ViewGroup).addView(it, FrameLayout.LayoutParams(-1, -1))
            painelCatalogo = it
        }
        painel.visibility = View.VISIBLE
        desfocarFundo(true)
        marcarNoMenu(Aba.ON_DEMAND)
        painel.post { painel.requestFocus(View.FOCUS_DOWN) }
    }

    private fun fecharCatalogo() {
        painelCatalogo?.visibility = View.GONE
        desfocarFundo(false)
        marcarNoMenu(Aba.INICIO)
    }

    /** Com o Catálogo aberto a tela inicial some: o fundo fica todo preto. */
    private fun desfocarFundo(sim: Boolean) {
        conteudo.alpha = if (sim) 0f else 1f
        (conteudo as android.view.ViewGroup).descendantFocusability =
            if (sim) android.view.ViewGroup.FOCUS_BLOCK_DESCENDANTS else android.view.ViewGroup.FOCUS_AFTER_DESCENDANTS
    }

    private fun marcarNoMenu(aba: Aba) = itensDoMenu.forEach { (v, _) -> v.isSelected = v.tag == aba }

    private fun montarDestaque() {
        montarFundo()
        sobreporMenu()
        // Sem relógio: o painel sobe para o lugar dele.
        findViewById<View>(R.id.homeRelogio).visibility = View.GONE
        (findViewById<View>(R.id.inicioCards).layoutParams as LinearLayout.LayoutParams).topMargin = dp(20)
        // Proporcional à altura da tela, para as faixas aparecerem embaixo.
        findViewById<View>(R.id.inicioCards).layoutParams.height = (resources.displayMetrics.heightPixels * 0.52f).toInt()
        // O painel acompanha a largura: cresce quando o menu recolhe.
        findViewById<View>(R.id.homeCarrossel).addOnLayoutChangeListener { v, esq, _, dir, _, _, _, _, _ ->
            val nova = dir - esq - dp(80)
            if (nova > 0 && nova != larguraDoCartao) {
                larguraDoCartao = nova
                v.post { ajustarCartoes() }
            }
        }
        // Andar para os lados recolhe o menu. Ele fica recolhido ao subir ou
        // descer e só abre quando o foco volta para ele.
        window.decorView.viewTreeObserver.addOnGlobalFocusChangeListener { antigo, novo ->
            if (antigo == null || novo == null || antigo === novo) return@addOnGlobalFocusChangeListener
            if (novo.rootView !== window.decorView) return@addOnGlobalFocusChangeListener
            val faixa = novo.parent as? View
            // Aberto só enquanto o controle está no menu.
            recolherMenu(faixa?.id != R.id.menuGlobalAbas)
        }
        recolherMenu(true)
        mostrarDestaque()
        montarLigas()
    }

    /**
     * O menu passa a flutuar sobre a tela: o conteúdo reserva só a faixa dos
     * ícones e não muda de tamanho quando os nomes aparecem por cima dele.
     */
    private fun sobreporMenu() {
        val menu = barraMenu ?: return
        val pai = menu.parent as? LinearLayout ?: return
        val moldura = pai.getChildAt(1) ?: return
        pai.removeAllViews()
        val sombra = View(this).apply {
            background = GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, intArrayOf(
                0xFF000000.toInt(), 0xF2000000.toInt(), 0xCC000000.toInt(), 0x66000000, 0x00000000))
            alpha = 0f
        }
        sombraMenu = sombra
        val camadas = FrameLayout(this).apply {
            addView(moldura, FrameLayout.LayoutParams(-1, -1).apply { marginStart = dp(MENU_RECOLHIDO) })
            // A sombra é só desenho: não recebe foco nem toque.
            addView(sombra, FrameLayout.LayoutParams((resources.displayMetrics.widthPixels * 0.5f).toInt(), -1))
            addView(menu, FrameLayout.LayoutParams(dp(MENU_ABERTO), -1))
        }
        pai.addView(camadas, LinearLayout.LayoutParams(-1, -1))
    }

    /** Fundo preto da tela inicial. */
    private fun montarFundo() {
        (findViewById<View>(R.id.inicioConteudo).parent as View).background = null
        val fundo = View(this).apply { setBackgroundColor(Color.BLACK) }
        findViewById<android.view.ViewGroup>(android.R.id.content).addView(fundo, 0, FrameLayout.LayoutParams(-1, -1))
    }

    /** Vidro cinza-azulado com borda branca e cantos de 14dp. */
    private fun fundoDoItem() = StateListDrawable().apply {
        fun forma(cor: Long, borda: Long, largura: Int) = GradientDrawable().apply {
            setColor(cor.toInt())
            cornerRadius = dp(14).toFloat()
            setStroke(dp(largura), borda.toInt())
        }
        addState(intArrayOf(android.R.attr.state_focused), forma(0x99282828, 0xFFF5F5FA, 2))
        addState(intArrayOf(android.R.attr.state_selected), forma(0x66282828, 0x66F5F5FA, 1))
        addState(intArrayOf(), GradientDrawable())
    }

    private fun proximoCanal() {
        if (catalogoAberto) return
        val linha = findViewById<LinearLayout>(R.id.homeHeroLista)
        if (linha.childCount < 2) return
        val focado = linha.indexOfChild(linha.focusedChild)
        indiceDoPainel = ((if (focado >= 0) focado else indiceDoPainel) + 1) % linha.childCount
        val cartao = linha.getChildAt(indiceDoPainel)
        // Com o foco no painel, ele anda junto (o cartão focado é o que abre).
        if (focado >= 0) cartao.requestFocus()
        findViewById<android.widget.HorizontalScrollView>(R.id.homeCarrossel).smoothScrollTo(cartao.left, 0)
    }

    override fun onUserInteraction() {
        super.onUserInteraction()
        if (!tv) return
        handler.removeCallbacks(girarCanais)
        handler.postDelayed(girarCanais, TEMPO_DO_CANAL)
    }

    private fun ajustarCartoes() {
        val linha = findViewById<LinearLayout>(R.id.homeHeroLista)
        for (i in 0 until linha.childCount) {
            val v = linha.getChildAt(i)
            v.layoutParams = v.layoutParams.apply { width = larguraDoCartao }
        }
        val focado = linha.focusedChild ?: return
        linha.post { findViewById<android.widget.HorizontalScrollView>(R.id.homeCarrossel).scrollTo(focado.left, 0) }
    }

    /** Canais de esportes da fonte; sem nenhum, o último canal visto. */
    private fun canaisParaOPainel(): List<Channel?> {
        val canais = MinhasListas.somar(Remote.channels, false)
        val ultimo = canais.firstOrNull { it.name == Preferencias.ultimoCanal }
        if (Kids.ativo()) return listOf(ultimo)
        // Só os canais escolhidos, na ordem de PRINCIPAIS.
        val ordenados = canais.sortedBy { it.name.lowercase() }
        val escolhidos = PRINCIPAIS.mapNotNull { (chave, _) ->
            // Nome sem a qualidade ("HBO FHD" conta como "HBO").
            fun nome(c: Channel) = simples(c.name).removeSuffix("fhd").removeSuffix("hd").removeSuffix("sd")
            ordenados.firstOrNull { nome(it) == chave || nome(it) == chave + "1" }
                // TNT, HBO e afins têm irmãos ("TNT Sports", "HBO 2"): só o nome exato.
                ?: if (chave in SO_NOME_EXATO) null else ordenados.firstOrNull { nome(it).startsWith(chave) }
        }.distinctBy { it.name }
        return escolhidos.ifEmpty { listOf(ultimo ?: canais.firstOrNull()) }
    }

    /** "CazéTV" e "Disney+ 1" viram "cazetv" e "disney1". */
    private fun simples(nome: String) = java.text.Normalizer.normalize(nome, java.text.Normalizer.Form.NFD)
        .lowercase().filter { it in 'a'..'z' || it in '0'..'9' }

    private fun imagemDoCanal(nome: String?): Int? {
        val chave = simples(nome.orEmpty())
        return PRINCIPAIS.firstOrNull { chave.startsWith(it.first) }?.second
    }

    private fun mostrarDestaque() {
        if (!tv || isFinishing || isDestroyed) return
        val canais = canaisParaOPainel()
        val linha = findViewById<LinearLayout>(R.id.homeHeroLista)
        if (canais.map { it?.name } != canaisDoPainel.map { it?.name } || linha.childCount == 0) {
            val focado = linha.indexOfChild(linha.focusedChild)
            linha.removeAllViews()
            canais.forEach { canal ->
                linha.addView(cartaoGrande(canal), LinearLayout.LayoutParams(
                    if (larguraDoCartao > 0) larguraDoCartao else dp(600),
                    LinearLayout.LayoutParams.MATCH_PARENT).apply { marginEnd = dp(12) })
            }
            cardTv = linha.getChildAt(0)
            if (focado >= 0) linha.getChildAt(focado.coerceAtMost(linha.childCount - 1))?.requestFocus()
        }
        canaisDoPainel = canais
        val hora = SimpleDateFormat("HH:mm", Locale("pt", "BR"))
        canais.forEachIndexed { i, canal -> preencherCartao(linha.getChildAt(i), canal, hora) }
    }

    private class Partes(val arte: ImageView, val logo: ImageView, val hora: TextView, val programa: TextView, val nome: TextView)

    private fun cartaoGrande(canal: Channel?): View {
        fun borda(cor: Int, largura: Int) = GradientDrawable().apply {
            cornerRadius = dp(18).toFloat()
            setStroke(dp(largura), cor)
        }
        val arte = ImageView(this).apply { scaleType = ImageView.ScaleType.CENTER_CROP }
        val logo = ImageView(this)
        fun etiqueta(fundo: Int) = texto("", 13f).apply {
            setBackgroundResource(fundo)
            setPadding(dp(10), dp(4), dp(10), dp(4))
        }
        val agora = etiqueta(R.drawable.home_tag_vermelha).apply { text = "Agora na TV" }
        val hora = etiqueta(R.drawable.home_tag_hora)
        fun linhaDeTexto(tamanho: Float) = texto("", tamanho).apply {
            gravity = Gravity.START
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            setShadowLayer(8f, 0f, 2f, Color.BLACK)
        }
        val programa = linhaDeTexto(24f)
        val nome = linhaDeTexto(15f)
        val textos = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(20), dp(20), dp(20))
            addView(LinearLayout(this@EscolhaActivity).apply {
                addView(agora)
                addView(hora, LinearLayout.LayoutParams(-2, -2).apply { marginStart = dp(8) })
            })
            addView(programa, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(10) })
            addView(nome)
        }
        return FrameLayout(this).apply {
            tag = Partes(arte, logo, hora, programa, nome)
            setBackgroundResource(R.drawable.home_hero)
            clipToOutline = true
            foreground = StateListDrawable().apply {
                addState(intArrayOf(android.R.attr.state_focused), borda(0xFFF5F5FA.toInt(), 3))
                addState(intArrayOf(), borda(0x66F5F5FA, 1))
            }
            isFocusable = true
            isClickable = true
            addView(arte, FrameLayout.LayoutParams(-1, -1))
            addView(logo, FrameLayout.LayoutParams(dp(200), dp(120), Gravity.END or Gravity.CENTER_VERTICAL)
                .apply { marginEnd = dp(40) })
            addView(textos, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM))
            setOnClickListener { if (canal == null) abrirAoVivo() else sintonizarCanal(canal.name, null) }
            setOnFocusChangeListener { v, foco ->
                // O focado fica à esquerda e o próximo aparece pela metade à direita.
                if (foco) v.post { this@EscolhaActivity.findViewById<android.widget.HorizontalScrollView>(R.id.homeCarrossel).smoothScrollTo(v.left, 0) }
            }
        }
    }

    private fun preencherCartao(cartao: View, canal: Channel?, hora: SimpleDateFormat) {
        val p = cartao.tag as Partes
        val atual = canal?.let { Epg.nowNext(it.name) }?.first
        p.nome.text = canal?.name.orEmpty()
        p.programa.text = atual?.title ?: canal?.name ?: "TV ao vivo"
        p.hora.text = atual?.let { "${hora.format(Date(it.start))} - ${hora.format(Date(it.stop))}" }.orEmpty()
        p.hora.visibility = if (atual == null) View.GONE else View.VISIBLE
        // Cada um dos cinco canais tem a própria imagem.
        val imagem = imagemDoCanal(canal?.name)
        if (p.arte.tag != imagem) {
            p.arte.tag = imagem
            if (imagem == null) p.arte.setImageDrawable(null) else p.arte.load(imagem)
        }
        // A imagem do canal já traz a marca; o logo pequeno só entra sem ela.
        p.logo.visibility = if (imagem == null) View.VISIBLE else View.GONE
        if (p.logo.tag != canal?.logo) {
            p.logo.tag = canal?.logo
            p.logo.load(canal?.logo)
        }
    }

    private fun recolherMenu(recolher: Boolean) {
        if (recolher == menuRecolhido) return
        val menu = barraMenu ?: return
        val sombra = sombraMenu ?: return
        menuRecolhido = recolher
        itensDoMenu.forEach { (v, nome) -> v.text = if (recolher) "" else nome }
        animacaoMenu?.cancel()
        val de = menu.layoutParams.width
        animacaoMenu = android.animation.ValueAnimator.ofInt(de, dp(if (recolher) MENU_RECOLHIDO else MENU_ABERTO)).apply {
            duration = 180
            addUpdateListener {
                menu.layoutParams = menu.layoutParams.apply { width = it.animatedValue as Int }
            }
            start()
        }
        sombra.animate().alpha(if (recolher) 0f else 1f).setDuration(180).start()
    }

    /** Os círculos dos campeonatos, com o nome embaixo; o último junta os demais. */
    private fun montarLigas() {
        val linha = findViewById<LinearLayout>(R.id.homeLigas)
        linha.removeAllViews()
        for (liga in List<Campeonatos.Liga?>(Campeonatos.LIGAS.size + 1) { Campeonatos.LIGAS.getOrNull(it) }) {
            val nome = liga?.nome ?: "Outros"
            val logo = ImageView(this).apply {
                setPadding(dp(14), dp(14), dp(14), dp(14))
                if (liga == null) setImageResource(R.drawable.ic_football)
                else if (liga.arte != 0) setImageResource(liga.arte)
            }
            fun circulo(borda: Int, largura: Int) = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(0xFF0E0E10.toInt())
                setStroke(dp(largura), borda)
            }
            val bola = FrameLayout(this).apply {
                background = StateListDrawable().apply {
                    addState(intArrayOf(android.R.attr.state_focused), circulo(0xFFFFFFFF.toInt(), 3))
                    addState(intArrayOf(), circulo(0x55FFFFFF, 1))
                }
                isDuplicateParentStateEnabled = true
                addView(logo, FrameLayout.LayoutParams(-1, -1))
            }
            linha.addView(LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL
                contentDescription = nome
                isFocusable = true
                isClickable = true
                addView(bola, LinearLayout.LayoutParams(dp(76), dp(76)))
                addView(texto(nome, 11f).apply { maxLines = 1 }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(6) })
                setOnFocusChangeListener { v, foco ->
                    val escala = if (foco) 1.08f else 1f
                    v.animate().scaleX(escala).scaleY(escala).setDuration(120).start()
                }
                setOnClickListener { CampeonatoActivity.abrir(this@EscolhaActivity, liga) }
            }, LinearLayout.LayoutParams(dp(88), -2).apply { marginEnd = dp(8) })
            if (liga != null && liga.arte == 0) lifecycleScope.launch(semDerrubar) { Campeonatos.logo(liga)?.let { logo.load(it) } }
        }
    }

    private fun cartaoDeCapa(titulo: String, nomeDaCapa: String, endereco: String, serie: Boolean,
                             aoEscolher: () -> Unit): FrameLayout {
        val capa = ImageView(this).apply { scaleType = ImageView.ScaleType.CENTER_CROP }
        val nome = texto(titulo, 12f, 0xFFC9C9C9.toInt()).apply { setPadding(dp(6), 0, dp(6), 0) }
        val cartao = FrameLayout(this).apply {
            setBackgroundResource(R.drawable.home_capa_fundo)
            clipToOutline = true
            foreground = getDrawable(R.drawable.home_capa_foco)
            isFocusable = true
            isClickable = true
            contentDescription = titulo
            addView(nome, FrameLayout.LayoutParams(-1, -1))
            addView(capa, FrameLayout.LayoutParams(-1, -1))
            setOnFocusChangeListener { v, foco ->
                val escala = if (foco) 1.06f else 1f
                v.animate().scaleX(escala).scaleY(escala).setDuration(120).start()
            }
            setOnClickListener { aoEscolher() }
        }
        if (endereco.isNotEmpty()) capa.load(endereco)
        else lifecycleScope.launch(semDerrubar) { Capas.capa(nomeDaCapa, serie)?.let { capa.load(it) } }
        return cartao
    }

    private suspend fun mostrarFilmes() {
        val filas = Destaques.filas(this)
        val filmes = filas.firstOrNull { f -> f.itens.any { !it.serie } }
        val series = filas.firstOrNull { f -> f.itens.any { it.tipo == 's' } }
        val listaDeFilmes = filmes?.itens?.filter { !it.serie }?.take(15).orEmpty()
        val listaDeSeries = series?.itens?.filter { it.tipo == 's' }?.take(15).orEmpty()
        val chaves = (listaDeFilmes + listaDeSeries).map { it.titulo + it.capa }
        // Só refaz quando a lista muda, para o foco não pular ao voltar.
        if (chaves == filmesMostrados) return
        filmesMostrados = chaves
        findViewById<TextView>(R.id.homeFilmesTitulo).text = filmes?.titulo.orEmpty()
        preencherFaixa(R.id.homeFilmesGrupo, R.id.homeFilmes, listaDeFilmes)
        preencherFaixa(R.id.homeSeriesGrupo, R.id.homeSeries, listaDeSeries)
    }

    private fun preencherFaixa(grupo: Int, faixa: Int, itens: List<Destaques.Item>) {
        findViewById<View>(grupo).visibility = if (itens.isEmpty()) View.GONE else View.VISIBLE
        val linha = findViewById<LinearLayout>(faixa)
        val tinhaFoco = linha.hasFocus()
        linha.removeAllViews()
        for (item in itens) {
            val cartao = cartaoDeCapa(item.titulo, item.titulo, item.capa, item.serie) {
                FichaActivity.abrir(this, Alvo(item.titulo, item.serie, item.letra, item.ano))
            }
            linha.addView(cartao, LinearLayout.LayoutParams(dp(118), dp(172)).apply { marginEnd = dp(10) })
        }
        if (tinhaFoco) linha.getChildAt(0)?.requestFocus()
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
                if (catalogoAberto) {
                    fecharCatalogo()
                    MenuGlobal.focar(barraMenu, Aba.ON_DEMAND)
                    return true
                }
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
        private val PRINCIPAIS = listOf(
            "premiereclubes" to R.drawable.fundo_premiere,
            "sportv" to R.drawable.fundo_sportv,
            "espn" to R.drawable.fundo_espn,
            "disney" to R.drawable.fundo_disney,
            "cazetv" to R.drawable.fundo_caze,
            "hbo" to R.drawable.fundo_hbo,
            "telecinepremium" to R.drawable.fundo_telecine,
            "cinemax" to R.drawable.fundo_cinemax,
            "megapix" to R.drawable.fundo_megapix,
            "tnt" to R.drawable.fundo_tnt,
        )
        private const val TEMPO_DO_CANAL = 4_000L
        private val SO_NOME_EXATO = setOf("hbo", "cinemax", "megapix", "tnt")
        /// Larguras do menu lateral, em dp: com os nomes e só com os ícones.
        private const val MENU_ABERTO = 260
        private const val MENU_RECOLHIDO = 68
        private val COR_FUNDO = 0xFF17181C.toInt()

        /** Volta à tela inicial, fechando o que estiver por cima dela. */
        fun voltar(context: Context) = context.startActivity(Intent(context, EscolhaActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP))
    }
}
