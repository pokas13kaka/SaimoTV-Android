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
    private var buscaDoHeroi: kotlinx.coroutines.Job? = null
    private var acaoDoHeroi: (() -> Unit)? = null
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
        }
        // Favoritos e "continuar" podem ter mudado em outra tela.
        lifecycleScope.launch(semDerrubar) { atualizarTela() }
        reiniciarGiro()
        Conta.assinar(aoSincronizar)
    }

    override fun onPause() {
        super.onPause()
        Conta.cancelar(aoSincronizar)
        handler.removeCallbacks(girarAlta)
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
                if (focado == null || (!conteudo.hasFocus() && !(tv && findViewById<View>(R.id.homeHeroi).hasFocus()) && painelCatalogo?.hasFocus() != true)) {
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
        alternarModo(false)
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
            lifecycleScope.launch(semDerrubar) { mostrarFilmes() }
            lifecycleScope.launch(semDerrubar) { mostrarAoVivo() }
            lifecycleScope.launch(semDerrubar) { mostrarJogos() }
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
            if (tv) findViewById<View>(R.id.homeHeroi).visibility = View.INVISIBLE
            mostrarVazio(getString(R.string.vazio_inicio))
            quandoAberturaAcabar { focarBotaoDoVazio() }
        } else {
            esconderVazio()
            conteudo.visibility = View.VISIBLE
            if (tv) findViewById<View>(R.id.homeHeroi).visibility = View.VISIBLE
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
                linha.addView(capa, LinearLayout.LayoutParams(larguraDaCapa(), alturaDaCapa()).apply { marginEnd = dp(10) })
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
            setPadding(dp(12), (resources.displayMetrics.heightPixels * 0.13f).toInt(), dp(4), dp(8))
        }
        itensDoMenu.clear()
        val altura = resources.displayMetrics.heightPixels
        val icone_ = (altura * 0.040f).toInt()
        fun item(aba: Aba, nome: CharSequence, icone: Int, cor: Int = Color.WHITE, aoClicar: () -> Unit) {
            lista.addView(TextView(this).apply {
                tag = aba
                text = nome
                contentDescription = nome
                itensDoMenu += this to nome
                setTextColor(Color.WHITE)
                setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, altura * 0.030f)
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
            }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, (altura * 0.082f).toInt())
                .apply { bottomMargin = (altura * 0.008f).toInt() })
        }
        fun ir(aba: Aba) = MenuGlobal.ir(this, aba, Aba.INICIO)
        item(Aba.PERFIL, Perfis.ativo().nome, R.drawable.ic_info, 0xFF535353.toInt()) { ir(Aba.PERFIL) }
        fotoDoPerfilNoMenu(lista.findViewWithTag(Aba.PERFIL), icone_)
        // O perfil só aparece com o menu aberto.
        fun espaco() = lista.addView(View(this), LinearLayout.LayoutParams(1, (altura * 0.045f).toInt()))
        lista.findViewWithTag<View>(Aba.PERFIL).visibility = View.INVISIBLE
        espaco()
        item(Aba.BUSCAR, "Pesquisar", R.drawable.ic_menu_busca) { ir(Aba.BUSCAR) }
        item(Aba.INICIO, "Início", R.drawable.ic_menu_inicio) { if (catalogoAberto) fecharCatalogo(); focarPrimeiro() }
        item(Aba.AO_VIVO, "Canais de TV", R.drawable.ic_menu_tv) { ir(Aba.AO_VIVO) }
        item(Aba.ON_DEMAND, "Filmes", R.drawable.ic_menu_filmes) { GradeActivity.abrir(this, GradeActivity.FILMES) }
        item(Aba.FAVORITOS, "Séries", R.drawable.ic_menu_series) { GradeActivity.abrir(this, GradeActivity.SERIES) }
        espaco()
        item(Aba.AJUSTES, "Configurações", R.drawable.ic_menu_ajustes) { ir(Aba.AJUSTES) }
        return ScrollView(this).apply {
            isFocusable = false
            isVerticalScrollBarEnabled = false
            layoutParams = LinearLayout.LayoutParams(dp(MENU_ABERTO), LinearLayout.LayoutParams.MATCH_PARENT)
            isFillViewport = true
            addView(lista, FrameLayout.LayoutParams(-1, -1))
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
        if (tv) {
            val heroi = findViewById<android.view.ViewGroup>(R.id.homeHeroi)
            heroi.alpha = if (sim) 0f else 1f
            heroi.descendantFocusability = if (sim) android.view.ViewGroup.FOCUS_BLOCK_DESCENDANTS else android.view.ViewGroup.FOCUS_AFTER_DESCENDANTS
            fundoDoTitulo.alpha = if (sim) 0f else 1f
        }
        (conteudo as android.view.ViewGroup).descendantFocusability =
            if (sim) android.view.ViewGroup.FOCUS_BLOCK_DESCENDANTS else android.view.ViewGroup.FOCUS_AFTER_DESCENDANTS
    }

    private fun marcarNoMenu(aba: Aba) = itensDoMenu.forEach { (v, _) -> v.isSelected = v.tag == aba }

    private fun montarDestaque() {
        montarFundo()
        sobreporMenu()
        // O destaque ocupa 60% da altura; as fileiras rolam no que sobra.
        val altura = (resources.displayMetrics.heightPixels * 0.60f).toInt()
        findViewById<View>(R.id.homeHeroi).layoutParams.height = altura
        (conteudo.layoutParams as FrameLayout.LayoutParams).topMargin = altura
        cardTv = findViewById(R.id.homeAssistir)
        cardTv.setOnClickListener { acaoDoHeroi?.invoke() }
        for (id in listOf(R.id.homeNome, R.id.homeInfo, R.id.homeSinopse, R.id.homeElenco))
            findViewById<TextView>(id).setShadowLayer(6f, 0f, 1f, Color.BLACK)
        // Andar para os lados recolhe o menu. Ele fica recolhido ao subir ou
        // descer e só abre quando o foco volta para ele.
        window.decorView.viewTreeObserver.addOnGlobalFocusChangeListener { antigo, novo ->
            if (antigo == null || novo == null || antigo === novo) return@addOnGlobalFocusChangeListener
            if (novo.rootView !== window.decorView) return@addOnGlobalFocusChangeListener
            if (dentro(novo, conteudo)) {
                alternarModo(true)
                conteudo.postDelayed({ if (novo.isFocused) alinharFileira(novo) }, 60)
            } else if (dentro(novo, findViewById(R.id.homeHeroi))) {
                alternarModo(false)
                conteudo.scrollTo(0, 0)
            }
            val faixa = novo.parent as? View
            // Aberto só enquanto o controle está no menu.
            recolherMenu(faixa?.id != R.id.menuGlobalAbas)
        }
        recolherMenu(true)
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

    private lateinit var fundoDoTitulo: FrameLayout
    private lateinit var imagemDeFundo: ImageView
    private lateinit var arte: FrameLayout
    private lateinit var sombraDoTexto: View
    private var modoLista = false

    /** A imagem do título em foco, atrás de tudo, inclusive do menu. */
    private fun montarFundo() {
        (findViewById<View>(R.id.inicioConteudo).parent as View).background = null
        imagemDeFundo = ImageView(this).apply { scaleType = ImageView.ScaleType.CENTER_CROP }
        sombraDoTexto = View(this)
        arte = FrameLayout(this).apply {
            addView(imagemDeFundo, FrameLayout.LayoutParams(-1, -1))
            addView(sombraDoTexto, FrameLayout.LayoutParams(-1, -1))
            addView(View(this@EscolhaActivity).apply {
                background = GradientDrawable(GradientDrawable.Orientation.BOTTOM_TOP,
                    intArrayOf(0xFF000000.toInt(), 0x99000000.toInt(), 0x00000000))
            }, FrameLayout.LayoutParams(-1, -1))
        }
        fundoDoTitulo = FrameLayout(this).apply {
            setBackgroundColor(Color.BLACK)
            addView(arte, FrameLayout.LayoutParams(-1, -1, Gravity.TOP or Gravity.END))
        }
        findViewById<android.view.ViewGroup>(android.R.id.content).addView(fundoDoTitulo, 0, FrameLayout.LayoutParams(-1, -1))
        pintarSombra()
    }

    /** No alto a arte aparece atrás do menu; nas fileiras ela se apaga no preto. */
    private fun pintarSombra() {
        sombraDoTexto.background = GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT,
            if (modoLista) intArrayOf(0xFF000000.toInt(), 0x66000000, 0x00000000)
            else intArrayOf(0x66000000, 0x80000000.toInt(), 0x00000000))
    }

    private fun alternarModo(lista: Boolean) {
        if (!tv || modoLista == lista) return
        modoLista = lista
        val tela = resources.displayMetrics
        arte.layoutParams = FrameLayout.LayoutParams(
            if (lista) (tela.widthPixels * 0.66f).toInt() else -1,
            if (lista) (tela.heightPixels * 0.66f).toInt() else -1, Gravity.TOP or Gravity.END)
        pintarSombra()
        val altura = (tela.heightPixels * if (lista) 0.50f else 0.60f).toInt()
        findViewById<View>(R.id.homeHeroi).apply { layoutParams = layoutParams.apply { height = altura } }
        conteudo.layoutParams = (conteudo.layoutParams as FrameLayout.LayoutParams).apply { topMargin = altura }
        val visivel = if (lista) View.GONE else View.VISIBLE
        // Folga no fim para a última fileira também chegar ao alto.
        conteudo.getChildAt(0).apply { setPadding(paddingLeft, paddingTop, paddingRight, (tela.heightPixels * 0.40f).toInt()) }
        if (!lista) conteudo.scrollTo(0, 0)
        for (id in listOf(R.id.homeAssistir, R.id.homeAltaRolagem, R.id.homeElenco))
            findViewById<View>(id).visibility = visivel
    }

    private fun dentro(v: View, pai: View): Boolean {
        var atual: Any? = v
        while (atual is View) {
            if (atual === pai) return true
            atual = atual.parent
        }
        return false
    }

    /** Troca o nome grande, os dados e o fundo pelo título em que o controle está. */
    private fun destacar(titulo: String, serie: Boolean, abrir: () -> Unit) {
        acaoDoHeroi = abrir
        val nome = findViewById<TextView>(R.id.homeNome)
        val limpo = Generos.semAno(titulo)
        if (nome.text.toString() == limpo) return
        nome.text = limpo
        val info = findViewById<TextView>(R.id.homeInfo)
        val sinopse = findViewById<TextView>(R.id.homeSinopse)
        val elenco = findViewById<TextView>(R.id.homeElenco)
        info.text = ""; sinopse.text = ""; elenco.text = ""
        buscaDoHeroi?.cancel()
        buscaDoHeroi = lifecycleScope.launch(semDerrubar) {
            // Quem passa direto pelos cartazes não gera pedido.
            kotlinx.coroutines.delay(300)
            val ficha = Detalhes.de(titulo, serie)
            val fundo = ficha?.fundo?.replace("/w780", "/w1280")
            if (fundo == null) imagemDeFundo.setImageDrawable(null) else imagemDeFundo.load(fundo)
            if (ficha == null) return@launch
            info.text = listOfNotNull(ficha.generos.firstOrNull(), ficha.classificacao,
                ficha.duracao?.let { "$it min" }, ficha.ano.ifBlank { null }).joinToString("   •   ")
            sinopse.text = ficha.sinopse
            if (ficha.elenco.isNotEmpty())
                elenco.text = "Estrelando: " + ficha.elenco.take(3).joinToString(", ") { it.nome }
        }
    }

    private fun abrirFicha(item: Destaques.Item) = FichaActivity.abrir(this,
        Alvo(item.titulo, item.serie, item.letra, item.ano, if (item.daColecao) item.colecao else ""))

    /** Os "em alta" ao lado do nome: o que ficou para trás some, e reaparece ao voltar. */
    private fun preencherAlta(itens: List<Destaques.Item>) {
        val linha = findViewById<LinearLayout>(R.id.homeAlta)
        val rolagem = findViewById<android.widget.HorizontalScrollView>(R.id.homeAltaRolagem)
        val tinhaFoco = linha.hasFocus()
        linha.removeAllViews()
        for (item in itens) {
            val arte = ImageView(this).apply { scaleType = ImageView.ScaleType.CENTER_CROP }
            val logo = ImageView(this).apply { scaleType = ImageView.ScaleType.FIT_START }
            val nome = texto(item.titulo, 12f).apply { gravity = Gravity.CENTER; maxLines = 2 }
            val cartao = FrameLayout(this).apply {
                setBackgroundResource(R.drawable.home_capa_fundo)
                clipToOutline = true
                foreground = getDrawable(R.drawable.home_capa_foco)
                isFocusable = true
                isClickable = true
                contentDescription = item.titulo
                addView(nome, FrameLayout.LayoutParams(-1, -1))
                addView(arte, FrameLayout.LayoutParams(-1, -1))
                addView(logo, FrameLayout.LayoutParams(dp(100), dp(36), Gravity.BOTTOM or Gravity.START)
                    .apply { leftMargin = dp(8); bottomMargin = dp(6) })
                setOnClickListener { abrirFicha(item) }
            }
            val mostrar = { v: View ->
                val posicao = linha.indexOfChild(v)
                for (i in 0 until linha.childCount)
                    linha.getChildAt(i).animate().alpha(if (i < posicao) 0f else 1f).setDuration(180).start()
                v.post { rolagem.smoothScrollTo(v.left, 0) }
                indiceDaAlta = posicao
                destacar(item.titulo, item.serie) { abrirFicha(item) }
            }
            cartao.tag = mostrar
            cartao.setOnFocusChangeListener { v, foco -> if (foco) mostrar(v) }
            linha.addView(cartao, LinearLayout.LayoutParams(dp(168), dp(96)).apply { marginEnd = dp(10) })
            lifecycleScope.launch(semDerrubar) {
                val ficha = Detalhes.de(item.titulo, item.serie)
                (ficha?.fundo ?: item.capa.ifEmpty { null })?.let { arte.load(it) }
                ficha?.logo?.let { logo.load(it) }
            }
        }
        // Espaço no fim para até o último cartão chegar ao começo da fileira.
        rolagem.post { linha.setPadding(0, dp(8), (rolagem.width - dp(178)).coerceAtLeast(0), dp(8)) }
        if (tinhaFoco) linha.getChildAt(0)?.requestFocus()
    }

    /** Vidro cinza-azulado com borda branca e cantos de 14dp. */
    private var indiceDaAlta = 0
    private var recomendados = emptyList<Destaques.Item>()
    private var jogosMostrados = ""

    private class JogoGrande(val casa: String, val fora: String, val casaLogo: String, val foraLogo: String,
                             val quando: String, val canal: String?)

    private val grandes = listOf("arsenal", "chelsea", "liverpool", "manchester city", "man city",
        "manchester united", "man united", "man utd", "tottenham", "newcastle")

    private fun ehGrande(time: String) = grandes.any { time.lowercase().contains(it) }

    private suspend fun jogosDoDia(): List<JogoGrande> {
        if (JOGOS_DE_TESTE) {
            fun escudo(id: Int) = "https://a.espncdn.com/i/teamlogos/soccer/500/$id.png"
            return listOf(
                JogoGrande("Arsenal", "Liverpool", escudo(359), escudo(364), "TESTE • Hoje 16:00", null),
                JogoGrande("Manchester City", "Manchester United", escudo(382), escudo(360), "TESTE • Hoje 18:30", null),
                JogoGrande("Chelsea", "Tottenham", escudo(363), escudo(367), "TESTE • Hoje 21:00", null))
        }
        val agora = System.currentTimeMillis()
        return AgendaDeJogos.buscar(false).orEmpty().filter {
            val liga = it.liga.lowercase()
            (liga.contains("premier league") || liga.contains("inglês")) && !it.acabou(agora) &&
                AgendaDeJogos.diaDe(it.inicio) == AgendaDeJogos.diaDe(agora) &&
                (ehGrande(it.casa) || ehGrande(it.fora))
        }.sortedWith(compareBy<AgendaDeJogos.Jogo> { !(ehGrande(it.casa) && ehGrande(it.fora)) }.thenBy { it.inicio })
            .map {
                JogoGrande(it.casa, it.fora, it.casaLogo, it.foraLogo,
                    if (it.aoVivo(agora)) "AO VIVO" else "Hoje " + AgendaDeJogos.quando(this, it.inicio, agora),
                    it.canal?.name)
            }
    }

    /** Com jogo grande no dia, ele ocupa o lugar dos recomendados. */
    private suspend fun mostrarJogos() {
        val jogos = jogosDoDia()
        val chave = jogos.joinToString { it.casa + it.fora + it.quando }
        if (chave == jogosMostrados) return
        val tinhaJogos = jogosMostrados.isNotEmpty()
        jogosMostrados = chave
        if (jogos.isEmpty()) {
            if (tinhaJogos) preencherAlta(recomendados)
            return
        }
        val linha = findViewById<LinearLayout>(R.id.homeAlta)
        val rolagem = findViewById<android.widget.HorizontalScrollView>(R.id.homeAltaRolagem)
        val tinhaFoco = linha.hasFocus()
        linha.removeAllViews()
        for (jogo in jogos) {
            val cartao = FrameLayout(this).apply {
                setBackgroundResource(R.drawable.home_capa_fundo)
                clipToOutline = true
                foreground = getDrawable(R.drawable.home_capa_foco)
                isFocusable = true
                isClickable = true
                contentDescription = jogo.casa + " x " + jogo.fora
            }
            for ((url, lado) in listOf(jogo.casaLogo to Gravity.START, jogo.foraLogo to Gravity.END)) {
                val escudo = ImageView(this)
                if (url.isNotBlank()) escudo.load(url)
                cartao.addView(escudo, FrameLayout.LayoutParams(dp(48), dp(48), lado or Gravity.CENTER_VERTICAL)
                    .apply { marginStart = dp(20); marginEnd = dp(20) })
            }
            cartao.addView(texto("x", 18f), FrameLayout.LayoutParams(-2, -2, Gravity.CENTER))
            cartao.addView(texto(jogo.quando, 10f).apply { setPadding(0, 0, 0, dp(6)) },
                FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM))
            val abrir = {
                val canal = jogo.canal
                if (canal != null) sintonizarCanal(canal, null)
                else CampeonatoActivity.abrir(this, Campeonatos.LIGAS.first { it.espn == "eng.1" })
            }
            val mostrar = { v: View ->
                val posicao = linha.indexOfChild(v)
                for (i in 0 until linha.childCount)
                    linha.getChildAt(i).animate().alpha(if (i < posicao) 0f else 1f).setDuration(180).start()
                v.post { rolagem.smoothScrollTo(v.left, 0) }
                indiceDaAlta = posicao
                destacarJogo(jogo, abrir)
            }
            cartao.tag = mostrar
            cartao.setOnClickListener { abrir() }
            cartao.setOnFocusChangeListener { v, foco -> if (foco) mostrar(v) }
            linha.addView(cartao, LinearLayout.LayoutParams(dp(168), dp(96)).apply { marginEnd = dp(10) })
        }
        indiceDaAlta = 0
        rolagem.scrollTo(0, 0)
        rolagem.post { linha.setPadding(0, dp(8), (rolagem.width - dp(178)).coerceAtLeast(0), dp(8)) }
        if (tinhaFoco) linha.getChildAt(0)?.requestFocus()
        destacarJogo(jogos[0]) {
            (linha.getChildAt(0))?.performClick()
        }
    }

    private fun destacarJogo(jogo: JogoGrande, abrir: () -> Unit) {
        acaoDoHeroi = abrir
        buscaDoHeroi?.cancel()
        findViewById<TextView>(R.id.homeNome).text = jogo.casa + " x " + jogo.fora
        findViewById<TextView>(R.id.homeInfo).text = "Premier League   •   " + jogo.quando
        findViewById<TextView>(R.id.homeSinopse).text = "Jogo grande do futebol inglês."
        findViewById<TextView>(R.id.homeElenco).text = ""
        imagemDeFundo.setImageDrawable(GradientDrawable(GradientDrawable.Orientation.TL_BR,
            intArrayOf(0xFF05130B.toInt(), 0xFF0F4D2A.toInt(), 0xFF2A0A45.toInt())))
    }

    private val girarAlta = object : Runnable {
        override fun run() {
            passarAlta()
            handler.postDelayed(this, 4_000L)
        }
    }

    private fun passarAlta() {
        if (modoLista || catalogoAberto || vazioVisivel() || MenuGlobal.temFoco(barraMenu)) return
        val linha = findViewById<LinearLayout>(R.id.homeAlta)
        if (linha.childCount < 2) return
        indiceDaAlta = (indiceDaAlta + 1) % linha.childCount
        val cartao = linha.getChildAt(indiceDaAlta)
        @Suppress("UNCHECKED_CAST")
        if (linha.hasFocus()) cartao.requestFocus() else (cartao.tag as? ((View) -> Unit))?.invoke(cartao)
    }

    /** Qualquer tecla pausa a passagem; parado, ela volta. */
    private fun reiniciarGiro() {
        handler.removeCallbacks(girarAlta)
        if (tv) handler.postDelayed(girarAlta, 6_000L)
    }

    override fun onUserInteraction() {
        super.onUserInteraction()
        reiniciarGiro()
    }

    /** Esquerda e direita ficam dentro da fileira: no fim dela, o foco para. */
    private fun andarNaFileira(passo: Int): Boolean {
        val atual = currentFocus ?: return false
        val linha = atual.parent as? LinearLayout ?: return false
        if (linha.parent !is android.widget.HorizontalScrollView) return false
        val emAlta = linha.id == R.id.homeAlta
        if (!emAlta && !dentro(atual, conteudo)) return false
        val alvo = linha.getChildAt(linha.indexOfChild(atual) + passo)
        when {
            alvo != null -> alvo.requestFocus()
            passo < 0 && emAlta -> cardTv.requestFocus()
            passo < 0 -> MenuGlobal.focar(barraMenu, Aba.INICIO)
        }
        return true
    }

    /** A fileira em foco sobe para o alto, sem sobras da anterior por cima do nome. */
    private fun alinharFileira(foco: View) {
        val coluna = conteudo.getChildAt(0) as android.view.ViewGroup
        var grupo = foco
        while (true) {
            val pai = grupo.parent as? View ?: return
            if (pai === coluna || (pai as? View)?.id == R.id.homeOutras) break
            grupo = pai
        }
        val area = android.graphics.Rect(0, 0, grupo.width, grupo.height)
        coluna.offsetDescendantRectToMyCoords(grupo, area)
        conteudo.smoothScrollTo(0, area.top)
    }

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

    /** Abre ou recolhe os nomes do menu. */
    private fun recolherMenu(recolher: Boolean) {
        if (recolher == menuRecolhido) return
        val menu = barraMenu ?: return
        val sombra = sombraMenu ?: return
        menuRecolhido = recolher
        itensDoMenu.firstOrNull { it.first.tag == Aba.PERFIL }?.first?.visibility =
            if (recolher) View.INVISIBLE else View.VISIBLE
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
                if (foco) destacar(nomeDaCapa, serie, aoEscolher)
                v.animate().scaleX(escala).scaleY(escala).setDuration(120).start()
            }
            setOnClickListener { aoEscolher() }
        }
        if (endereco.isNotEmpty()) capa.load(endereco)
        else lifecycleScope.launch(semDerrubar) { Capas.capa(nomeDaCapa, serie)?.let { capa.load(it) } }
        return cartao
    }

    private fun alturaDaCapa() = (resources.displayMetrics.heightPixels * 0.30f).toInt()
    private fun larguraDaCapa() = (alturaDaCapa() * 0.68f).toInt()

    private var aoVivoMostrado = emptyList<String>()

    private class NoAr(val canal: String, val programa: Programme, val imagem: String?, val genero: String)

    /** "O melhor da noite": até 10 filmes no ar agora, alternando os gêneros. */
    private suspend fun mostrarAoVivo() {
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            if (Remote.channels.isEmpty()) Remote.loadCached(this@EscolhaActivity)
        }
        Epg.carregarCache(applicationContext)
        montarAoVivo()
        Epg.load(applicationContext) { runOnUiThread { lifecycleScope.launch(semDerrubar) { montarAoVivo() } } }
    }

    private suspend fun montarAoVivo() {
        val deFilmes = Regex("telecine|hbo|cinemax|megapix|tnt|space|amc|cinecanal|paramount|universal|warner|sony|studio universal|filme|cine")
        val candidatos = MinhasListas.somar(Remote.channels, false).mapNotNull { canal ->
            val atual = Epg.nowNext(canal.name)?.first ?: return@mapNotNull null
            val tipo = atual.category.lowercase()
            val ehFilme = tipo.contains("film") || tipo.contains("movie") ||
                (deFilmes.containsMatchIn((canal.name + " " + canal.categoria.orEmpty()).lowercase()) &&
                    atual.stop - atual.start >= 70 * 60_000L && atual.episode == null)
            if (ehFilme) canal.name to atual else null
        }.distinctBy { it.second.title }.take(30)
        val comFicha = candidatos.map { (canal, programa) ->
            val ficha = Detalhes.de(programa.title, false)
            NoAr(canal, programa, ficha?.fundo ?: programa.poster, ficha?.generos?.firstOrNull() ?: programa.category)
        }
        // Um de cada gênero por vez, para misturar terror, infantil, drama etc.
        val escolhidos = comFicha.groupBy { it.genero }.values
            .flatMap { grupo -> grupo.mapIndexed { i, n -> i to n } }
            .sortedBy { it.first }.map { it.second }.take(10)
        val chaves = escolhidos.map { it.canal + it.programa.title }
        if (chaves == aoVivoMostrado) return
        aoVivoMostrado = chaves
        findViewById<View>(R.id.homeNoiteGrupo).visibility = if (escolhidos.isEmpty()) View.GONE else View.VISIBLE
        val linha = findViewById<LinearLayout>(R.id.homeNoite)
        val tinhaFoco = linha.hasFocus()
        linha.removeAllViews()
        val altura = (resources.displayMetrics.heightPixels * 0.20f).toInt()
        for (n in escolhidos) linha.addView(cartaoAoVivo(n),
            LinearLayout.LayoutParams((altura * 1.75f).toInt(), altura).apply { marginEnd = dp(10) })
        if (tinhaFoco) linha.getChildAt(0)?.requestFocus()
    }

    private fun cartaoAoVivo(n: NoAr) = FrameLayout(this).apply {
        setBackgroundResource(R.drawable.home_capa_fundo)
        clipToOutline = true
        foreground = getDrawable(R.drawable.home_capa_foco)
        isFocusable = true
        isClickable = true
        contentDescription = n.programa.title + ", " + n.canal
        val foto = ImageView(this@EscolhaActivity).apply { scaleType = ImageView.ScaleType.CENTER_CROP }
        n.imagem?.let { foto.load(it) }
        addView(foto, FrameLayout.LayoutParams(-1, -1))
        addView(texto(n.programa.title + "\n" + n.canal, 11f).apply {
            maxLines = 2
            setPadding(dp(8), dp(12), dp(8), dp(5))
            background = GradientDrawable(GradientDrawable.Orientation.BOTTOM_TOP, intArrayOf(0xEE000000.toInt(), 0))
        }, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM))
        addView(texto("● AO VIVO", 10f).apply {
            setPadding(dp(6), dp(2), dp(6), dp(2))
            setBackgroundColor(0xFFB51225.toInt())
        }, FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.START).apply { leftMargin = dp(6); topMargin = dp(6) })
        val assistir = { sintonizarCanal(n.canal, null) }
        setOnClickListener { assistir() }
        setOnFocusChangeListener { _, foco -> if (foco) destacar(n.programa.title, false, assistir) }
    }

    private suspend fun mostrarFilmes() {
        val filas = Destaques.filas(this)
        val todos = filas.flatMap { it.itens }.distinctBy { it.tipo + it.titulo }
        val filmes = todos.filter { it.tipo == 'f' }.take(10)
        val series = todos.filter { it.tipo == 's' }.take(10)
        val chaves = todos.map { it.titulo + it.capa }
        // Só refaz quando a lista muda, para o foco não pular ao voltar.
        if (chaves == filmesMostrados) return
        filmesMostrados = chaves
        // Em alta ao lado do nome, alternando filme e série.
        val alta = (0 until 6).flatMap { listOfNotNull(filmes.getOrNull(it), series.getOrNull(it)) }
        recomendados = alta
        preencherAlta(alta)
        preencherFaixa(R.id.homeSeriesGrupo, R.id.homeSeries, series)
        preencherFaixa(R.id.homeFilmesGrupo, R.id.homeFilmes, filmes)
        // As demais fileiras da fonte (lançamentos, animes, doramas...), sem repetir os Top 10.
        val outras = findViewById<LinearLayout>(R.id.homeOutras)
        outras.removeAllViews()
        val usados = (filmes + series).map { it.tipo + it.titulo }.toSet()
        for (fila in filas) {
            val itens = fila.itens.filter { it.tipo + it.titulo !in usados }.take(20)
            if (itens.size < 3) continue
            val grupo = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
            outras.addView(grupo, LinearLayout.LayoutParams(-1, -2))
            grupo.addView(texto(fila.titulo, 16f).apply { gravity = Gravity.START },
                LinearLayout.LayoutParams(-2, -2).apply { topMargin = dp(10) })
            val linha = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            for (item in itens) linha.addView(cartaoDeCapa(item.titulo, item.titulo, item.capa, item.serie) { abrirFicha(item) },
                LinearLayout.LayoutParams(larguraDaCapa(), alturaDaCapa()).apply { marginEnd = dp(10) })
            grupo.addView(android.widget.HorizontalScrollView(this).apply {
                isHorizontalScrollBarEnabled = false
                clipToPadding = false
                setPadding(dp(6), dp(6), dp(6), dp(6))
                addView(linha)
            })
        }
        alta.firstOrNull()?.let { primeiro -> destacar(primeiro.titulo, primeiro.serie) { abrirFicha(primeiro) } }
        jogosMostrados = ""
        mostrarJogos()
    }

    private fun preencherFaixa(grupo: Int, faixa: Int, itens: List<Destaques.Item>) {
        findViewById<View>(grupo).visibility = if (itens.isEmpty()) View.GONE else View.VISIBLE
        val linha = findViewById<LinearLayout>(faixa)
        val tinhaFoco = linha.hasFocus()
        linha.removeAllViews()
        for (item in itens) {
            val cartao = cartaoDeCapa(item.titulo, item.titulo, item.capa, item.serie) {
                abrirFicha(item)
            }
            linha.addView(cartao, LinearLayout.LayoutParams(larguraDaCapa(), alturaDaCapa()).apply { marginEnd = dp(10) })
        }
        if (tinhaFoco) linha.getChildAt(0)?.requestFocus()
    }

    // MARK: - Teclas

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        // Durante a abertura qualquer tecla pula, e nenhuma chega às fileiras.
        if (abertura?.tecla(event) == true) return true
        if (tv && !catalogoAberto && event.action == KeyEvent.ACTION_DOWN) {
            val passo = when (event.keyCode) {
                KeyEvent.KEYCODE_DPAD_LEFT -> -1
                KeyEvent.KEYCODE_DPAD_RIGHT -> 1
                else -> 0
            }
            if (passo != 0 && andarNaFileira(passo)) return true
        }
        // Subir da primeira fileira volta para o destaque grande.
        if (tv && modoLista && event.action == KeyEvent.ACTION_DOWN && event.keyCode == KeyEvent.KEYCODE_DPAD_UP) {
            val atual = currentFocus
            if (atual != null && dentro(atual, conteudo)) {
                val acima = atual.focusSearch(View.FOCUS_UP)
                if (acima == null || !dentro(acima, conteudo)) {
                    alternarModo(false)
                    conteudo.scrollTo(0, 0)
                    cardTv.post { cardTv.requestFocus() }
                    return true
                }
            }
        }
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
        /** TROQUE para false depois de ver como os jogos ficam: aí só aparecem jogos reais. */
        private const val JOGOS_DE_TESTE = true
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
        private val SO_NOME_EXATO = setOf("hbo", "cinemax", "megapix", "tnt")
        /// Larguras do menu lateral, em dp: com os nomes e só com os ícones.
        private const val MENU_ABERTO = 200
        private const val MENU_RECOLHIDO = 56
        private val COR_FUNDO = 0xFF17181C.toInt()

        /** Volta à tela inicial, fechando o que estiver por cima dela. */
        fun voltar(context: Context) = context.startActivity(Intent(context, EscolhaActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP))
    }
}
