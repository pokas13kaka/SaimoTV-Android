package br.com.saimo.tv

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.speech.RecognizerIntent
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.widget.GridLayout
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import androidx.media3.common.util.UnstableApi
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * A busca, uma só para tudo: canais, filmes, séries, animes, doramas e atores.
 *
 * Antes: digitar tudo, apertar "Buscar", esperar uma lista de nomes — e anime
 * e dorama nem entravam. Agora os resultados mudam a cada letra, em fileiras de
 * capa, com o microfone para quem tem e o teclado físico para quem tem.
 */
@UnstableApi
class BuscaActivity : TelaComMenu(), Connect.Listener {

    override val aba = Aba.BUSCAR


    companion object {
        private const val TERMO = "busca.termo"
        private var vigiando = false

        fun abrir(context: Context, termo: String? = null) =
            context.startActivity(Intent(context, BuscaActivity::class.java).putExtra(TERMO, termo))
    }

    private lateinit var campo: TextView
    private lateinit var estado: TextView
    private lateinit var resultados: RecyclerView
    private val digitado = StringBuilder()
    private var trabalho: Job? = null
    private val adaptador by lazy { Inicio.Adapter(escopo = lifecycleScope, capaDe = { t, s -> Generos.capa(t, s) }) }

    /* TV: a tela abre com a barra e as recomendações; o painel (teclado +
       resultados) só aparece quando a barra é escolhida. No celular o painel é fixo. */
    private val tv = BuildConfig.FLAVOR != "celular"
    private var tecladoAberto = false
    private var recomendados: RecyclerView? = null
    private var destaques: List<Destaques.Item> = emptyList()
    private val adaptadorRecomendados by lazy { Inicio.Adapter(escopo = lifecycleScope, capaDe = { t, s -> Generos.capa(t, s) }) }
    private val voltar = object : androidx.activity.OnBackPressedCallback(false) {
        override fun handleOnBackPressed() = fecharTeclado()
    }

    private val voz = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        val dito = r.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull() ?: return@registerForActivityResult
        digitado.clear(); digitado.append(dito)
        abrirTeclado()
        atualizar(imediato = true)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_busca)
        registrarErro()
        campo = findViewById(R.id.buscaTermo)
        estado = findViewById(R.id.buscaEstado)
        resultados = findViewById(R.id.buscaResultados)
        resultados.layoutManager = Inicio.Filas(this)
        resultados.adapter = adaptador
        montarTeclado()
        intent.getStringExtra(TERMO)?.let { digitado.append(it) }
        // Celular: o campo é de verdade (teclado do aparelho); cada mudança busca.
        (campo as? android.widget.EditText)?.let { e ->
            e.setText(digitado); e.setSelection(e.text.length)
            e.addTextChangedListener(object : android.text.TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun afterTextChanged(s: android.text.Editable?) {
                    val novo = s?.toString().orEmpty()
                    if (novo == digitado.toString()) return
                    digitado.clear(); digitado.append(novo.take(40))
                }
            })
            e.setOnEditorActionListener { v, _, _ ->
                atualizar(true)
                (getSystemService(INPUT_METHOD_SERVICE) as android.view.inputmethod.InputMethodManager).hideSoftInputFromWindow(v.windowToken, 0); true
            }
            if (digitado.isEmpty()) e.post { e.requestFocus()
                (getSystemService(INPUT_METHOD_SERVICE) as android.view.inputmethod.InputMethodManager).showSoftInput(e, 0) }
        }

        if (tv) montarTelaDaTv()

        // Prepara o índice enquanto a pessoa ainda procura a primeira letra.
        lifecycleScope.launch(semDerrubar) { Generos.carregar(this@BuscaActivity); Vod.entradas(this@BuscaActivity) }
        atualizar(imediato = true)
    }

    override fun onResume() {
        super.onResume()
        Connect.listener = this
        Connect.notificarMudancaDeEstado()
    }

    override fun onPause() {
        super.onPause()
        if (Connect.listener === this) Connect.listener = null
        Connect.notificarMudancaDeEstado()
    }

    override fun obterEstado(): org.json.JSONObject = org.json.JSONObject().apply {
        put("t", "state")
        put("mode", "idle")
        put("screen", "search")
        put("channel", "")
        put("playing", false)
        put("multi", false)
        put("active", 0)
        put("screens", org.json.JSONArray())
        put("searchText", digitado.toString())
    }

    override fun preencherTexto(texto: String) {
        digitado.clear()
        digitado.append(texto)
        abrirTeclado()
        atualizar(imediato = true)
        Connect.notificarMudancaDeEstado()
    }

    override fun sintonizarCanal(nome: String, metade: Int?) {
        startActivity(Intent(this, MainActivity::class.java).putExtra(MainActivity.EXTRA_CANAL, nome))
    }

    override fun simularTecla(keyCode: Int): Boolean {
        if (keyCode == KeyEvent.KEYCODE_DEL) {
            apagar()
            Connect.notificarMudancaDeEstado()
            return true
        }
        val now = android.os.SystemClock.uptimeMillis()
        val down = KeyEvent(now, now, KeyEvent.ACTION_DOWN, keyCode, 0)
        val up = KeyEvent(now, now + 10, KeyEvent.ACTION_UP, keyCode, 0)
        val consumed = dispatchKeyEvent(down)
        dispatchKeyEvent(up)
        if (!consumed) {
            val direction = when (keyCode) {
                KeyEvent.KEYCODE_DPAD_UP -> View.FOCUS_UP
                KeyEvent.KEYCODE_DPAD_DOWN -> View.FOCUS_DOWN
                KeyEvent.KEYCODE_DPAD_LEFT -> View.FOCUS_LEFT
                KeyEvent.KEYCODE_DPAD_RIGHT -> View.FOCUS_RIGHT
                else -> 0
            }
            if (direction != 0) {
                val current = currentFocus ?: window.decorView.findFocus()
                val next = current?.focusSearch(direction) ?: (window.decorView as? android.view.ViewGroup)?.let {
                    android.view.FocusFinder.getInstance().findNextFocus(it, current, direction)
                }
                next?.requestFocus(direction)
            }
        }
        return true
    }

    private fun montarTeclado() {
        val grade = findViewById<GridLayout>(R.id.buscaTeclas)
        if (tv) { montarTecladoDaTv(grade); return }
        val teclas = ('A'..'Z').map { it.toString() } + (0..9).map { it.toString() }
        for (t in teclas) grade.addView(tecla(t, 1) { digitar(t.lowercase()) })
        grade.addView(tecla(getString(R.string.busca_espaco), 1) { digitar(" ") })
        grade.addView(tecla(getString(R.string.busca_apagar), 1) { apagar() }.also { Icones.so(it as TextView, R.drawable.ic_backspace, 1.2f) })
        grade.addView(tecla(getString(R.string.busca_limpar), 1) { digitado.clear(); atualizar(true) })
        grade.addView(tecla("buscar", 2) { atualizar(true) })
        val temVoz = packageManager.queryIntentActivities(Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH), 0).isNotEmpty()
        if (temVoz) grade.addView(tecla(getString(R.string.busca_voz), 1) { ouvir() }.also { Icones.so(it as TextView, R.drawable.ic_mic, 1.2f) })
    }

    /** 7 letras por linha, ações à direita e a barra de espaço embaixo. */
    private fun montarTecladoDaTv(grade: GridLayout) {
        val d = resources.displayMetrics.density
        fun px(v: Int) = (v * d).toInt()
        val letras = ('A'..'Z').map { it.toString() } + listOf("-", "'")
        val numeros = (1..9).map { it.toString() } + listOf("0", "&", ".", ",", ":", "!", "?", "(", ")", "+", "/", "@", "#", "$", "%", "*", "=", "_", "-")
        var emNumeros = false
        val teclas = mutableListOf<TextView>()
        grade.columnCount = 9
        fun por(v: TextView, linha: Int, coluna: Int, largura: Int) {
            v.setBackgroundResource(R.drawable.busca_tecla_foco)
            grade.addView(v, GridLayout.LayoutParams(GridLayout.spec(linha), GridLayout.spec(coluna, largura, largura.toFloat())).apply {
                width = 0; height = px(38); setMargins(px(3), px(3), px(3), px(3))
            })
        }
        fun nova(t: String, sp: Float, acao: (TextView) -> Unit) = TextView(this).apply {
            text = t; textSize = sp; gravity = Gravity.CENTER; isFocusable = true
            setTextColor(ContextCompat.getColorStateList(context, R.color.texto_botao_ficha))
            setOnClickListener { acao(this) }
        }
        for (linha in 0..3) {
            for (coluna in 0..6) {
                val tecla = nova(letras[linha * 7 + coluna], 21f) { digitar(it.text.toString().lowercase()) }
                teclas += tecla
                por(tecla, linha, coluna, 1)
            }
            val acao = when (linha) {
                0 -> nova("", 16f) { apagar() }.also { Icones.so(it, R.drawable.ic_backspace, 1.2f) }
                1 -> nova("LIMPAR", 15f) { digitado.clear(); atualizar(true) }
                2 -> nova("&123", 17f) { v ->
                    emNumeros = !emNumeros
                    v.text = if (emNumeros) "ABC" else "&123"
                    teclas.forEachIndexed { i, t -> t.text = (if (emNumeros) numeros else letras)[i] }
                }
                else -> nova("buscar", 13f) { atualizar(true) }
            }
            por(acao, linha, 7, 2)
        }
        val espaco = nova("", 16f) { digitar(" ") }
        espaco.contentDescription = getString(R.string.busca_espaco)
        val traco = android.graphics.Paint().apply { color = android.graphics.Color.WHITE; strokeWidth = 2 * d }
        espaco.foreground = object : android.graphics.drawable.Drawable() {
            override fun draw(c: android.graphics.Canvas) {
                val b = bounds
                val base = b.exactCenterY() + 4 * d
                val ini = b.left + 12 * d
                val fim = b.right - 12 * d
                c.drawLine(ini, base, fim, base, traco)
                c.drawLine(ini, base - 9 * d, ini, base, traco)
                c.drawLine(fim, base - 9 * d, fim, base, traco)
            }
            override fun setAlpha(alpha: Int) {}
            override fun setColorFilter(filtro: android.graphics.ColorFilter?) {}
            @Deprecated("Deprecated in Java")
            override fun getOpacity() = android.graphics.PixelFormat.TRANSLUCENT
        }
        espaco.setOnFocusChangeListener { v, foco ->
            traco.color = if (foco) android.graphics.Color.BLACK else android.graphics.Color.WHITE
            v.invalidate()
        }
        por(espaco, 4, 1, 4)
    }

    private fun tecla(texto: String, colunas: Int, acao: () -> Unit): View = TextView(this).apply {
        text = texto
        gravity = Gravity.CENTER
        textSize = if (texto.length > 1) 15f else 20f
        typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL)
        setTextColor(ContextCompat.getColorStateList(context, R.color.texto_botao_ficha))
        setBackgroundResource(if (tv && texto.length > 1) R.drawable.busca_tecla_acao else R.drawable.item_painel)
        isFocusable = true
        setOnClickListener { acao() }
        val d = resources.displayMetrics.density
        layoutParams = GridLayout.LayoutParams().apply {
            width = 0
            height = ((if (tv) 38 else 46) * d).toInt()
            columnSpec = GridLayout.spec(GridLayout.UNDEFINED, colunas, 1f)
            setMargins((2 * d).toInt(), (2 * d).toInt(), (2 * d).toInt(), (2 * d).toInt())
        }
    }

    private fun ouvir() {
        runCatching {
            voz.launch(Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE, "pt-BR")
                .putExtra(RecognizerIntent.EXTRA_PROMPT, getString(R.string.busca_dica)))
        }
    }

    /** Esconde o menu global, liga o cabeçalho e a barra e deixa o foco nela. */
    private fun montarTelaDaTv() {
        barraMenu?.visibility = View.GONE
        findViewById<View>(R.id.buscaInicio).setOnClickListener { MenuGlobal.ir(this, Aba.INICIO, Aba.BUSCAR) }
        recomendados = findViewById<RecyclerView>(R.id.buscaRecomendados).also {
            it.layoutManager = Inicio.Filas(this)
            it.adapter = adaptadorRecomendados
        }
        campo.setOnClickListener { abrirTeclado() }
        onBackPressedDispatcher.addCallback(this, voltar)
        lifecycleScope.launch(semDerrubar) {
            destaques = Destaques.filas(this@BuscaActivity).flatMap { it.itens }.distinctBy { it.titulo }.take(20)
            montarRecomendados()
        }
        // Sem o cabeçalho (o Voltar do controle sai) e já com o teclado aberto.
        (findViewById<View>(R.id.buscaInicio).parent as View).visibility = View.GONE
        val d = resources.displayMetrics.density
        val alto = resources.displayMetrics.heightPixels
        (campo.layoutParams as android.view.ViewGroup.MarginLayoutParams).topMargin = (alto * 0.13f).toInt()
        val painel = findViewById<View>(R.id.buscaPainel)
        (painel.layoutParams as android.view.ViewGroup.MarginLayoutParams).bottomMargin = (alto * 0.17f).toInt()
        findViewById<View>(R.id.buscaPainelTeclado).layoutParams.width =
            ((resources.displayMetrics.widthPixels - 112 * d) * 0.49f).toInt()
        abrirTeclado()
    }

    private fun abrirTeclado() {
        if (!tv) return
        if (!tecladoAberto) {
            tecladoAberto = true
            voltar.isEnabled = true
            findViewById<View>(R.id.buscaPainel).visibility = View.VISIBLE
            recomendados?.visibility = View.GONE
        }
        val painel = findViewById<View>(R.id.buscaPainel)
        val atual = currentFocus
        if (atual == null || !estaDentroDe(atual, painel)) {
            val grade = findViewById<GridLayout>(R.id.buscaTeclas)
            focarQuandoPronto { grade.getChildAt(0) }
        }
    }

    private fun fecharTeclado() {
        if (!tecladoAberto) return
        tecladoAberto = false
        voltar.isEnabled = false
        // O foco sai do painel antes de ele sumir, para não cair no vazio.
        campo.requestFocus()
        findViewById<View>(R.id.buscaPainel).visibility = View.GONE
        montarRecomendados()
        recomendados?.visibility = View.VISIBLE
    }

    /** Os destaques do catálogo e, abaixo, as buscas recentes. */
    private fun montarRecomendados() {
        if (!tv) return
        val filas = mutableListOf<Inicio.Fila>()
        if (destaques.isNotEmpty()) filas += Inicio.Fila(getString(R.string.busca_recomendados), destaques.map { item ->
            val alvo = Alvo(item.titulo, item.serie, item.letra, item.ano,
                colecao = if (item.daColecao) item.colecao else "")
            Inicio.Cartao(item.titulo, item.capa, item.titulo.take(1).uppercase(),
                procurarCapa = item.serie, alvo = alvo) { FichaActivity.abrir(this, alvo) }
        })
        filaDeRecentes()?.let { filas += it }
        adaptadorRecomendados.trocar(filas)
    }

    private fun focarResultados(): Boolean {
        val holder = resultados.findViewHolderForAdapterPosition(0) as? Inicio.Adapter.Holder
        val primeiraCapa = holder?.capas?.layoutManager?.findViewByPosition(0)
        if (primeiraCapa != null && primeiraCapa.requestFocus()) {
            return true
        }
        val foco = resultados.focusSearch(View.FOCUS_DOWN) ?: resultados.focusSearch(View.FOCUS_RIGHT)
        if (foco != null && foco !== resultados && estaDentroDe(foco, resultados)) {
            return foco.requestFocus()
        }
        return false
    }

    private fun estaDentroDe(vista: View, container: View): Boolean {
        var atual: View? = vista
        while (atual != null) {
            if (atual === container) return true
            atual = atual.parent as? View
        }
        return false
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (tv && tecladoAberto && event.action == KeyEvent.ACTION_DOWN) {
            val foco = currentFocus
            val grade = findViewById<GridLayout>(R.id.buscaTeclas)
            if (foco != null && foco.parent === grade) {
                // Descer da última linha do teclado sai dele.
                if (event.keyCode == KeyEvent.KEYCODE_DPAD_DOWN && grade.indexOfChild(foco) == grade.childCount - 1) {
                    fecharTeclado(); return true
                }
                if (event.keyCode == KeyEvent.KEYCODE_DPAD_RIGHT) {
                    val proximo = foco.focusSearch(View.FOCUS_RIGHT)
                    if ((proximo == null || proximo.parent !== grade) && focarResultados()) return true
                }
            } else if (foco != null && event.keyCode == KeyEvent.KEYCODE_DPAD_LEFT && estaDentroDe(foco, resultados)) {
                // Da primeira capa da fileira, volta ao teclado.
                val fileira = foco.parent as? RecyclerView
                if (fileira != null && fileira.getChildAdapterPosition(foco) == 0) {
                    grade.getChildAt(0)?.requestFocus(); return true
                }
            }
        }
        return super.dispatchKeyEvent(event)
    }

    private fun digitar(t: String) {
        if (digitado.length >= 40) return
        digitado.append(t)
        abrirTeclado()
        mostrarDigitado()
    }

    /** Só mostra o que foi digitado; a busca espera a tecla "buscar". */
    private fun mostrarDigitado() {
        trabalho?.cancel()
        val e = campo as? android.widget.EditText
        if (e == null) campo.text = digitado
        else if (e.text.toString() != digitado.toString()) { e.setText(digitado); e.setSelection(e.text.length) }
    }

    private fun apagar() {
        if (digitado.isNotEmpty()) digitado.deleteCharAt(digitado.length - 1)
        abrirTeclado()
        mostrarDigitado()
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        // Teclado de verdade (USB, Bluetooth, o do celular): digita direto.
        val ch = event?.unicodeChar ?: 0
        if (ch > 0 && (Character.isLetterOrDigit(ch) || ch == ' '.code) &&
            keyCode != KeyEvent.KEYCODE_DPAD_CENTER && keyCode != KeyEvent.KEYCODE_ENTER) {
            digitar(ch.toChar().lowercase())
            return true
        }
        if (keyCode == KeyEvent.KEYCODE_DEL) { apagar(); return true }
        if (keyCode == KeyEvent.KEYCODE_SEARCH || keyCode == KeyEvent.KEYCODE_VOICE_ASSIST) { ouvir(); return true }
        return super.onKeyDown(keyCode, event)
    }

    /**
     * Refaz os resultados.
     *
     * Espera a pessoa parar de digitar um instante — uma busca por letra em
     * cinquenta mil títulos travaria um TV Box — e cancela a anterior.
     */
    /** Diagnóstico temporário: guarda o erro que fechou o app e mostra ao voltar à busca. */
    private fun registrarErro() {
        val guardado = applicationContext.getSharedPreferences("erro_busca", Context.MODE_PRIVATE)
        guardado.getString("texto", null)?.let { texto ->
            android.app.AlertDialog.Builder(this)
                .setTitle("Erro anterior (tire uma foto)")
                .setMessage(texto)
                .setPositiveButton("OK", null)
                .show()
            guardado.edit().remove("texto").apply()
        }
        if (vigiando) return
        vigiando = true
        val anterior = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { linha, erro ->
            var causa: Throwable = erro
            while (true) causa = causa.cause ?: break
            val texto = causa.toString().take(300) + "\n\n" + causa.stackTrace.take(12).joinToString("\n")
            guardado.edit().putString("texto", texto).commit()
            anterior?.uncaughtException(linha, erro)
        }
    }

    private fun atualizar(imediato: Boolean = false) {
        val e = campo as? android.widget.EditText
        if (e == null) campo.text = digitado
        else if (e.text.toString() != digitado.toString()) { e.setText(digitado); e.setSelection(e.text.length) }
        trabalho?.cancel()
        val termo = digitado.toString().trim()
        trabalho = lifecycleScope.launch(semDerrubar) {
            if (!imediato) delay(500)
            if (termo.isEmpty()) { mostrarInicio(); return@launch }
            val filas = mutableListOf<Inicio.Fila>()

            val alvoNorm = Vod.normalizar(termo)
            val canais = MinhasListas.somar(Unlock.channels(), Unlock.unlocked).filter { Vod.normalizar(it.name).contains(alvoNorm) }.take(20)
            if (canais.isNotEmpty()) filas += Inicio.Fila(getString(R.string.busca_canais), canais.map { c ->
                Inicio.Cartao(c.name, c.logo.orEmpty(), c.name.take(1).uppercase()) {
                    startActivity(Intent(this@BuscaActivity, MainActivity::class.java).putExtra(MainActivity.EXTRA_CANAL, c.name))
                }
            }, Inicio.Tipo.LARGO)

            val achados = if (termo.length >= 2) Vod.buscar(this@BuscaActivity, termo, 40) else emptyList()
            val filmes = achados.filter { !it.serie }
            val series = achados.filter { it.serie }
            if (filmes.isNotEmpty()) filas += Inicio.Fila(getString(R.string.vod_filmes), filmes.map { cartao(it) })
            if (series.isNotEmpty()) filas += Inicio.Fila(getString(R.string.vod_series), series.map { cartao(it) })

            val colecoes = if (termo.length >= 2) Vod.buscarColecoes(this@BuscaActivity, termo).take(30) else emptyList()
            if (colecoes.isNotEmpty()) filas += Inicio.Fila(getString(R.string.busca_colecoes), colecoes.map { (tipo, c) ->
                val alvo = Alvo(c.titulo, true, "", c.ano, tipo, c.tmdbId.toIntOrNull() ?: 0)
                Inicio.Cartao(c.nomeCompleto, "", c.titulo.take(1).uppercase(), procurarCapa = true,
                    nomeDaCapa = c.titulo, alvo = alvo) { lembrar(); FichaActivity.abrir(this@BuscaActivity, alvo) }
            })

            mostrar(filas, termo)
            if (achados.isEmpty() && colecoes.isEmpty() && termo.length >= 3) Telemetria.buscouSemAchar("vod", termo)

            // Lançamentos, catálogos de addons e TMDB: busca fora do catálogo local
            if (termo.length >= 3) {
                delay(300)
                val addonsTitulos = AddonsService.buscarCatalogos(termo).filter { OnDemandFiltro.permite(this@BuscaActivity, it.titulo, it.paraAlvo().serie) }
                if (addonsTitulos.isNotEmpty() && digitado.toString().trim() == termo) {
                    filas += Inicio.Fila("Nos Addons", addonsTitulos.map { item ->
                        val alvo = item.paraAlvo()
                        Inicio.Cartao(
                            titulo = item.titulo,
                            capa = item.capa.orEmpty(),
                            inicial = item.titulo.take(1).uppercase(),
                            subtitulo = item.ano.takeIf { it.isNotBlank() },
                            alvo = alvo,
                            aoEscolher = {
                                lembrar()
                                FichaActivity.abrir(this@BuscaActivity, alvo)
                            }
                        )
                    })
                    mostrar(filas, termo)
                }

                val tmdbTitulos = Detalhes.buscarTitulos(termo).filter { OnDemandFiltro.permite(this@BuscaActivity, it.titulo, it.serie) }
                if (tmdbTitulos.isNotEmpty() && digitado.toString().trim() == termo) {
                    val conhecidosIds = achados.mapNotNull { Generos.id(it.nomeCompleto, it.serie) ?: Generos.id(it.titulo, it.serie) }.toSet()
                    val novos = tmdbTitulos.filter { it.tmdbId !in conhecidosIds }
                    if (novos.isNotEmpty()) {
                        filas += Inicio.Fila(getString(R.string.pagina_lancamentos), novos.map { t ->
                            val alvo = Alvo(t.titulo, t.serie, "", t.ano, tmdbId = t.tmdbId)
                            Inicio.Cartao(
                                titulo = t.titulo,
                                capa = t.capa.orEmpty(),
                                inicial = t.titulo.take(1).uppercase(),
                                subtitulo = t.ano.takeIf { it.isNotBlank() },
                                alvo = alvo,
                                aoEscolher = {
                                    lembrar()
                                    FichaActivity.abrir(this@BuscaActivity, alvo)
                                }
                            )
                        })
                        mostrar(filas, termo)
                    }
                }
            }

            // Atores vêm do TMDB: por último, e só com o termo parado.
            if (termo.length >= 3) {
                delay(200)
                val pessoas = Detalhes.pessoas(termo)
                if (pessoas.isNotEmpty() && digitado.toString().trim() == termo) {
                    filas += Inicio.Fila(getString(R.string.busca_atores), pessoas.map { p ->
                        Inicio.Cartao(p.nome, p.foto.orEmpty(), p.nome.take(1).uppercase()) {
                            lembrar(); AtorActivity.abrir(this@BuscaActivity, p)
                        }
                    })
                    mostrar(filas, termo)
                }
            }
        }
    }

    private fun cartao(a: Vod.Achado): Inicio.Cartao {
        val alvo = Alvo(a.titulo, a.serie, a.letra, a.ano)
        return Inicio.Cartao(a.nomeCompleto, "", a.titulo.take(1).uppercase(), procurarCapa = a.serie,
            nomeDaCapa = a.nomeCompleto, alvo = alvo,
            progresso = if (a.serie) null else Progresso.fracao(this, Progresso.chaveFilme(a.titulo))) {
            lembrar(); FichaActivity.abrir(this, alvo)
        }
    }

    private fun lembrar() = Preferencias.lembrarBusca(digitado.toString())

    private fun mostrar(filas: List<Inicio.Fila>, termo: String) {
        // Cópia: `filas` segue crescendo na busca, e o adaptador compara a lista
        // nova com a anterior. Com a mesma lista nas duas mãos nada era
        // notificado e o RecyclerView caía em "Inconsistency detected".
        adaptador.trocar(filas.toList())
        estado.visibility = if (filas.isEmpty()) View.VISIBLE else View.GONE
        estado.setCompoundDrawablesRelativeWithIntrinsicBounds(0, 0, 0, 0)
        val pronto = Enderecos.temAlgum || AddonsStore.temAtivo()
        estado.text = if (pronto) getString(R.string.busca_nada, termo) else getString(R.string.vazio_inicio)
    }

    /** Sem nada digitado: na TV, o convite a digitar (as recentes ficam nas recomendações); no celular, as recentes. */
    private fun mostrarInicio() {
        val recentes = if (tv) null else filaDeRecentes()
        adaptador.trocar(listOfNotNull(recentes))
        estado.visibility = if (recentes == null) View.VISIBLE else View.GONE
        val pronto = Enderecos.temAlgum || AddonsStore.temAtivo()
        estado.text = getString(if (pronto) R.string.busca_comece else R.string.vazio_inicio)
        if (tv && pronto) {
            estado.text = "Os resultados aparecem aqui\napós você digitar."
            estado.setCompoundDrawablesRelativeWithIntrinsicBounds(0, R.drawable.ilustracao_busca, 0, 0)
        }
        montarRecomendados()
    }

    private fun filaDeRecentes(): Inicio.Fila? {
        val recentes = Preferencias.historicoBusca
        if (recentes.isEmpty()) return null
        return Inicio.Fila(getString(R.string.busca_recentes), recentes.map { t ->
            Inicio.Cartao(t, "", t.take(1).uppercase(), subtitulo = null) {
                digitado.clear(); digitado.append(t); abrirTeclado(); atualizar(true)
            }
        } + Inicio.Cartao("Limpar buscas", "", "×", subtitulo = null) {
            Preferencias.historicoBusca = emptyList()
            campo.requestFocus()
            mostrarInicio()
        }, Inicio.Tipo.LARGO)
    }
}
