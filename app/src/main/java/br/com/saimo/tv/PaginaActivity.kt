package br.com.saimo.tv

import coil3.load
import android.widget.LinearLayout
import android.view.Gravity
import android.view.View
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.widget.ImageView
import android.widget.TextView
import android.widget.Toast
import androidx.lifecycle.lifecycleScope
import androidx.media3.common.util.UnstableApi
import androidx.recyclerview.widget.RecyclerView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Calendar
import java.util.Locale

/**
 * A página de um tipo — filmes, séries, animes, doramas — em fileiras.
 *
 * Como a tela inicial: o que a pessoa estava vendo daquele tipo, os destaques,
 * os lançamentos, e uma fileira por gênero. O acervo inteiro de A a Z fica na
 * última fileira, para quem quer procurar sem saber o nome.
 *
 * Com o tipo [TODOS] é o On Demand: abre com os cartões das quatro categorias
 * e mistura os tipos nas fileiras de baixo.
 */
@UnstableApi
open class PaginaActivity : TelaComMenu() {

    override val aba: Aba get() = Aba.ON_DEMAND

    companion object {
        private const val TIPO = "pagina.tipo"
        private const val COMPLETA = "pagina.completa"
        /// O On Demand: as quatro categorias juntas.
        const val TODOS = "todos"

        fun intent(context: Context, tipo: String): Intent =
            Intent(context, PaginaActivity::class.java).putExtra(TIPO, tipo)

        fun abrir(context: Context, tipo: String) = context.startActivity(intent(context, tipo))

        /// Os gêneros mais procurados primeiro; o resto entra depois, em ordem.
        val ORDEM_GENEROS = listOf(
            "Ação", "Comédia", "Drama", "Terror", "Thriller", "Suspense", "Ficção científica",
            "Animação", "Romance", "Aventura", "Crime", "Família", "Fantasia", "Mistério",
            "Documentário", "Guerra", "Faroeste", "História", "Música", "Action & Adventure",
            "Sci-Fi & Fantasy", "Kids", "Reality", "Soap", "Talk", "War & Politics")

        /// No On Demand, só os gêneros que leem bem como "Filmes de ...".
        private val GENEROS_ON_DEMAND = listOf(
            "Ação", "Comédia", "Terror", "Ficção científica", "Romance", "Suspense",
            "Animação", "Aventura", "Drama", "Crime", "Fantasia")

        private val ANO = Regex("\\((\\d{4})\\)\\s*$")

        /// A cor de cada categoria nos cartões do On Demand.
        private const val COR_FILMES = 0xFF4FE3D0.toInt()
        private const val COR_SERIES = 0xFF7AA2FF.toInt()
        private const val COR_ANIMES = 0xFFFFB454.toInt()
        private const val COR_DORAMAS = 0xFFFF7EB6.toInt()
        private const val COR_NOVELAS = 0xFFC792EA.toInt()
        private const val COR_KIDS = 0xFF7EE787.toInt()
        private const val COR_NOVELINHAS = 0xFFFF7EB6.toInt()

        /**
         * A última página montada de cada tipo (e perfil), enquanto o app está
         * aberto: voltar ao On Demand ou trocar de aba mostra na hora o que já
         * estava pronto; a montagem nova roda por trás e só troca o que mudou.
         */
        private val guardadas = HashMap<String, List<Inicio.Fila>>()

        /** Memória apertada ou app em segundo plano: a próxima visita monta de novo. */
        fun esquecerGuardadas() = guardadas.clear()

        /// Os cartões do topo do On Demand, na ordem em que aparecem.
        private val CATEGORIAS = listOf(
            GradeActivity.FILMES, GradeActivity.SERIES, GradeActivity.ANIMES, GradeActivity.DORAMAS,
            GradeActivity.NOVELAS, GradeActivity.NOVELINHAS, GradeActivity.KIDS)
    }

    /// O tipo da página; o On Demand responde [TODOS].
    protected open fun tipoDaPagina(): String = intent.getStringExtra(TIPO) ?: GradeActivity.FILMES

    private lateinit var tipo: String
    /// Na TV, Filmes e Séries abrem na vitrine; a página completa fica no menu ≡.
    private var vitrine = false
    private lateinit var filas: RecyclerView
    private val adaptador by lazy {
        Inicio.Adapter(escopo = lifecycleScope, capaDe = { t, s -> Generos.capa(t, s) },
            aoFocar = { destaque.mostrar(it) })
    }
    private lateinit var destaque: Destaque
    private var montou = false
    /// Os cartões das categorias do topo; o "Explorar" do fim usa o mesmo desenho.
    private var categoriasProntas: Inicio.Fila? = null
    /// O tipo de cada cartão do topo (categoria vazia não ganha cartão).
    private var tiposDosCartoes: List<String> = CATEGORIAS

    private val todos get() = tipo == TODOS
    private val serie get() = tipo != GradeActivity.FILMES
    private val colecao get() = tipo == GradeActivity.ANIMES || tipo == GradeActivity.DORAMAS
    /// Novelas e Kids misturam filmes e séries.
    private val categoria get() = GradeActivity.categoriaDe(tipo)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        tipo = tipoDaPagina()
        vitrine = false
        // Filmes e Séries usam a mesma grade das outras categorias (carrega mais rápido).
        if (vitrine) { GradeActivity.abrir(this, tipo); finish(); return }
        setContentView(R.layout.activity_pagina)
        // Filmes e Séries na TV: sem o menu do topo, o destaque ocupa a tela.
        if (BuildConfig.FLAVOR != "celular" && (tipo == GradeActivity.FILMES || tipo == GradeActivity.SERIES))
            barraMenu?.visibility = android.view.View.GONE
        filas = findViewById(R.id.inicioFilas)
        filas.layoutManager = Inicio.Filas(this)
        filas.adapter = adaptador
        destaque = Destaque(this, lifecycleScope, findViewById<ImageView>(R.id.inicioFundo),
            findViewById(R.id.inicioTitulo), findViewById(R.id.inicioMeta), findViewById(R.id.inicioSinopse)) { it.aoEscolher() }
        val nome = getString(when (tipo) {
            TODOS -> R.string.menu_on_demand
            GradeActivity.SERIES -> R.string.vod_series
            GradeActivity.ANIMES -> R.string.vod_animes
            GradeActivity.DORAMAS -> R.string.vod_doramas
            GradeActivity.NOVELAS -> R.string.vod_novelas
            GradeActivity.KIDS -> R.string.vod_kids
            else -> R.string.vod_filmes
        })
        // O menu do topo já diz em que página se está.
        findViewById<TextView>(R.id.paginaNome).visibility = android.view.View.GONE
        // Só no celular: o botão Filtrar leva à grade do tipo, que tem todos os filtros.
        findViewById<android.view.View>(R.id.paginaFiltrar)?.setOnClickListener { GradeActivity.abrir(this, tipo) }
        destaque.padrao(nome, getString(R.string.vod_carregando))
        // Página já guardada aparece na hora; sem ela, a arte cobre a espera.
        if (BuildConfig.FLAVOR != "celular" && guardadas[chaveDaPagina()] == null &&
            (tipo == GradeActivity.FILMES || tipo == GradeActivity.SERIES)) mostrarEspera()
        // Depois que a janela já está na tela: antes disso o foco pedido no
        // primeiro cartão era trocado pelo avatar do perfil.
        guardadas[chaveDaPagina()]?.let { guardada -> filas.post { if (!montou) mostrar(guardada) } }
        lifecycleScope.launch(semDerrubar) {
            // Abre com o que já está guardado; depois confere a novidade e só
            // remonta a página se o arquivo mudou.
            // O finally tira a espera mesmo se a lista vier vazia ou falhar.
            try { montar() } finally { esconderEspera() }
            if (Destaques.novidades(this@PaginaActivity) != null) montar()
        }
    }

    private var espera: TelaCarregando? = null

    private fun mostrarEspera() {
        espera = TelaCarregando(this, tipo == GradeActivity.SERIES).also {
            it.alpha = 0f
            addContentView(it, android.view.ViewGroup.LayoutParams(-1, -1))
            it.animate().alpha(1f).setDuration(220).start()
        }
    }

    /** Some devagar, revelando o catálogo já montado por baixo. */
    private fun esconderEspera() {
        val tela = espera ?: return
        espera = null
        tela.animate().alpha(0f).setStartDelay(150).setDuration(450)
            .withEndAction { (tela.parent as? android.view.ViewGroup)?.removeView(tela) }.start()
    }

    override fun onRestart() {
        super.onRestart()
        if (vitrine) { aoVoltarNaVitrine?.invoke(); return }
        // Voltar de um filme não refaz a página (era o que a deixava lenta e
        // perdia o lugar): só o "continuar assistindo", que muda depois de assistir.
        val atual = ultimaLista
        if (atual == null) { lifecycleScope.launch(semDerrubar) { montar() }; return }
        val titulo = getString(R.string.vod_continuar)
        val novo = continuar()
        val i = atual.indexOfFirst { it.titulo == titulo }
        val lista = atual.toMutableList()
        when {
            i >= 0 && novo != null -> lista[i] = novo
            i >= 0 -> lista.removeAt(i)
            novo != null -> lista.add(if (todos) minOf(1, lista.size) else 0, novo)
            else -> return
        }
        mostrar(lista)
    }

    /**
     * Tira do "continuar assistindo" e refaz a página aberta agora: o cartão pode
     * ter vindo da memória (guardadas), montado por uma tela que já fechou.
     */
    private fun tirarDoContinuar(a: Progresso.Andamento) {
        val tela = (atual() as? PaginaActivity) ?: this
        Progresso.esquecer(tela, a)
        tela.lifecycleScope.launch(semDerrubar) { tela.montar() }
    }

    override fun onDestroy() {
        // Os cartões guardados seguram esta tela até a próxima visita ao mesmo
        // tipo de página: sem as vistas e as imagens, ela fica leve (só os dados).
        if (!vitrine) {
            filas.adapter = null
            filas.recycledViewPool.clear()
        }
        findViewById<ImageView>(R.id.inicioFundo)?.setImageDrawable(null)
        super.onDestroy()
    }

    // MARK: - Vitrine de Filmes e Séries (TV)

    override fun criarMenuLateral(): View? =
        if (vitrine) View(this).apply { layoutParams = LinearLayout.LayoutParams(0, 0, 0f) } else null

    private fun px(v: Int) = (v * resources.displayMetrics.density).toInt()

    private fun forma(cor: Long, raio: Int, borda: Long = 0, largura: Int = 0) =
        android.graphics.drawable.GradientDrawable().apply {
            setColor(cor.toInt())
            cornerRadius = px(raio).toFloat()
            if (largura > 0) setStroke(px(largura), borda.toInt())
        }

    private fun foco(raio: Int) = android.graphics.drawable.StateListDrawable().apply {
        addState(intArrayOf(android.R.attr.state_focused), forma(0, raio, 0xFFFFFFFF, 3))
        addState(intArrayOf(), forma(0, raio, 0x22FFFFFF, 1))
    }

    private fun rotulo(t: String, sp: Float, cor: Long = 0xFFFFFFFF) = TextView(this).apply {
        text = t
        textSize = sp
        setTextColor(cor.toInt())
        maxLines = 1
        ellipsize = android.text.TextUtils.TruncateAt.END
    }

    private fun caixa(vertical: Boolean = false) = LinearLayout(this).apply {
        orientation = if (vertical) LinearLayout.VERTICAL else LinearLayout.HORIZONTAL
        gravity = if (vertical) Gravity.NO_GRAVITY else Gravity.CENTER_VERTICAL
    }

    private fun View.clicavel(raio: Int, acao: () -> Unit) {
        isFocusable = true
        isClickable = true
        foreground = foco(raio)
        setOnClickListener { acao() }
    }

    private fun montarVitrine() {
        val largura = resources.displayMetrics.widthPixels
        val altura = resources.displayMetrics.heightPixels
        val margem = (largura * 0.07f).toInt()
        val raiz = caixa(true)

        val cabecalho = android.widget.FrameLayout(this).apply { setBackgroundColor(0xFF191919.toInt()) }
        val esquerda = caixa()
        esquerda.addView(rotulo("≡", 26f).apply {
            setPadding(px(10), 0, px(10), px(4))
            clicavel(8) { menuDaVitrine() }
        })
        esquerda.addView(rotulo(if (tipo == GradeActivity.SERIES) "Series" else "Movies", 18f).apply {
            setPadding(px(20), 0, 0, 0)
        })
        cabecalho.addView(esquerda, android.widget.FrameLayout.LayoutParams(-2, -1).apply { marginStart = margem })
        val busca = caixa().apply {
            background = forma(0, 20, 0x88FFFFFF, 1)
            setPadding(px(16), 0, px(14), 0)
            addView(rotulo("Search...", 13f, 0xFFBBBBBB), LinearLayout.LayoutParams(0, -2, 1f))
            addView(ImageView(this@PaginaActivity).apply { setImageResource(R.drawable.ic_search) },
                LinearLayout.LayoutParams(px(18), px(18)))
            clicavel(20) { MenuGlobal.ir(this@PaginaActivity, Aba.BUSCAR, Aba.ON_DEMAND) }
        }
        cabecalho.addView(busca, android.widget.FrameLayout.LayoutParams((largura * 0.34f).toInt(), px(38), Gravity.CENTER))
        raiz.addView(cabecalho, LinearLayout.LayoutParams(-1, (altura * 0.12f).toInt()))
        val lista = RecyclerView(this).apply {
            setBackgroundColor(0xFF202020.toInt())
            clipChildren = false
            itemAnimator = null
        }
        setContentView(lista)
        lifecycleScope.launch(semDerrubar) {
            Generos.carregar(this@PaginaActivity)
            ColecoesVod.carregar(this@PaginaActivity)
            val letra = if (tipo == GradeActivity.SERIES) 's' else 'f'
            val todosOsItens = Destaques.filas(this@PaginaActivity).flatMap { it.itens }
                .filter { it.tipo == letra }.distinctBy { it.titulo }
            // Sem destaques (lista só com addons), vale a página completa.
            if (todosOsItens.isEmpty()) { abrirCompleta(); finish(); return@launch }
            val destaques = todosOsItens.take(5)
            montarCarrossel(raiz, destaques, largura, (altura * 0.46f).toInt())
            montarCatalogo(lista, raiz, todosOsItens, margem, altura)
        }
    }

    private fun abrirCompleta() = startActivity(intent(this, tipo).putExtra(COMPLETA, true))

    private fun menuDaVitrine() {
        Painel.mostrar(this, "Menu", listOf(
            Painel.Item("Início") { MenuGlobal.ir(this, Aba.INICIO, Aba.ON_DEMAND) },
            Painel.Item("Filmes", icone = R.drawable.ic_movie) { abrir(this, GradeActivity.FILMES); finish() },
            Painel.Item("Séries", icone = R.drawable.ic_list) { abrir(this, GradeActivity.SERIES); finish() },
            Painel.Item("Agora na TV", icone = R.drawable.ic_radio) { MenuGlobal.ir(this, Aba.AO_VIVO, Aba.ON_DEMAND) },
            Painel.Item("Continuar assistindo e coleções", icone = R.drawable.ic_grid) { abrirCompleta() },
        ))
    }

    private fun abrirItem(item: Destaques.Item) =
        FichaActivity.abrir(this, Alvo(item.titulo, item.serie, item.letra, item.ano))

    private fun imagem(endereco: String?) = ImageView(this).apply {
        scaleType = ImageView.ScaleType.CENTER_CROP
        if (!endereco.isNullOrBlank()) load(endereco)
    }

    private fun montarCarrossel(raiz: LinearLayout, itens: List<Destaques.Item>, largura: Int, altura: Int) {
        val larguraDoCard = (largura * 0.68f).toInt()
        val sobra = (largura - larguraDoCard) / 2
        val linha = caixa().apply { setPadding(sobra, px(10), sobra, px(10)) }
        val rolagem = android.widget.HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            addView(linha)
        }
        raiz.addView(rolagem, LinearLayout.LayoutParams(-1, altura))
        for (item in itens) {
            val fundo = imagem(item.capa)
            val nome = rotulo(Generos.semAno(item.titulo), 18f)
            val estrelas = rotulo("", 14f, 0xFFFFC107)
            val sinopse = rotulo("", 11f, 0xFFCCCCCC).apply { maxLines = 2 }
            val genero = rotulo("", 12f, 0xFFCCCCCC)
            val ids = ColecoesVod.ids(item.titulo, item.serie)
            val canais = ColecoesVod.filtros.filter { it.id in ids && it.grupo == "Estúdios e canais" }
            val plataforma = canais.firstOrNull { f ->
                listOf("Netflix", "Disney", "HBO", "Max", "Prime", "Amazon", "Apple", "Paramount", "Globoplay")
                    .any { f.rotulo.contains(it, ignoreCase = true) }
            } ?: canais.firstOrNull()
            val textos = caixa(true).apply {
                addView(caixa().apply {
                    addView(nome)
                    addView(estrelas, LinearLayout.LayoutParams(-2, -2).apply { marginStart = px(10) })
                })
                addView(sinopse)
            }
            val faixa = caixa().apply {
                setBackgroundColor(0xA6000000.toInt())
                setPadding(px(20), px(10), px(20), px(12))
                addView(textos, LinearLayout.LayoutParams(0, -2, 1f))
                addView(genero, LinearLayout.LayoutParams(-2, -2).apply { marginStart = px(16) })
            }
            val card = android.widget.FrameLayout(this).apply {
                background = forma(0xFF2B2B2B, 14)
                clipToOutline = true
                addView(fundo, android.widget.FrameLayout.LayoutParams(-1, -1))
                addView(faixa, android.widget.FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM))
                plataforma?.let {
                    addView(rotulo(it.rotulo, 13f).apply { setShadowLayer(6f, 0f, 1f, 0xFF000000.toInt()) },
                        android.widget.FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.END)
                            .apply { setMargins(0, px(16), px(20), 0) })
                }
                clicavel(14) { abrirItem(item) }
                setOnFocusChangeListener { v, tem -> if (tem) v.post { rolagem.smoothScrollTo(v.left - sobra, 0) } }
            }
            linha.addView(card, LinearLayout.LayoutParams(larguraDoCard, -1).apply { marginEnd = px(18) })
            lifecycleScope.launch(semDerrubar) {
                val ficha = Detalhes.de(item.titulo, item.serie, null) ?: return@launch
                ficha.fundo?.takeIf { it.isNotBlank() }?.let { fundo.load(it) }
                if (ficha.nota > 0) {
                    val cheias = Math.round(ficha.nota.toFloat() / 2).coerceIn(0, 5)
                    estrelas.text = "★".repeat(cheias) + "☆".repeat(5 - cheias)
                }
                sinopse.text = ficha.sinopse
                genero.text = ficha.generos.firstOrNull().orEmpty()
            }
        }
        linha.post { linha.getChildAt(0)?.requestFocus() }
    }

    private var aoVoltarNaVitrine: (() -> Unit)? = null

    private class Titulo(val alvo: Alvo, val ano: Int, val capa: String?)

    /** "Continuar assistindo", o botão Category com os filtros e o catálogo inteiro em grade. */
    private suspend fun montarCatalogo(
        lista: RecyclerView, topo: LinearLayout, reserva: List<Destaques.Item>, margem: Int, altura: Int,
    ) {
        InfoDosTitulos.carregar(this)
        val serie = tipo == GradeActivity.SERIES
        fun anoDe(titulo: String, ano: String) =
            ano.toIntOrNull() ?: ANO.find(titulo)?.groupValues?.get(1)?.toIntOrNull() ?: 0
        val acervo = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
            Vod.entradas(this@PaginaActivity)
                .filter { it.serie == serie && Generos.capa(it.achado.titulo, it.achado.serie) != null }
                .map { val a = it.achado; Titulo(Alvo(a.titulo, a.serie, a.letra, a.ano), anoDe(a.titulo, a.ano), null) }
                .ifEmpty { reserva.map { Titulo(Alvo(it.titulo, it.serie, it.letra, it.ano), anoDe(it.titulo, it.ano), it.capa) } }
        }

        var genero: String? = null
        var ano: IntRange? = null
        var idade: Int? = null
        var nota = 0
        var colecao: String? = null
        var pais: String? = null
        var ordem = 0 // 0 mais novos, 1 A–Z, 2 melhor nota, 3 populares
        var emLista = false
        var visiveis = emptyList<Titulo>()

        val larguraDaTela = resources.displayMetrics.widthPixels
        val vao = px(14)
        val colunas = ((larguraDaTela - 2 * margem) / (altura * 0.2f + vao).toInt()).coerceAtLeast(2)
        val larguraDoCartaz = (larguraDaTela - 2 * margem - (colunas - 1) * vao) / colunas
        val alturaDoCartaz = larguraDoCartaz * 3 / 2

        fun cartaz(titulo: String, serieDoItem: Boolean, capaPronta: String?, imagem: ImageView) {
            val capa = capaPronta?.takeIf { it.isNotBlank() } ?: Generos.capa(titulo, serieDoItem)
            imagem.load(capa)
        }

        val adaptadorDaGrade = object : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
            override fun getItemCount() = visiveis.size + 1
            override fun getItemViewType(position: Int) = if (position == 0) 0 else if (emLista) 2 else 1
            override fun onCreateViewHolder(parent: android.view.ViewGroup, viewType: Int): RecyclerView.ViewHolder {
                val vista: View = when (viewType) {
                    0 -> topo.also { (it.parent as? android.view.ViewGroup)?.removeView(it) }
                    1 -> android.widget.FrameLayout(this@PaginaActivity).apply {
                        background = forma(0xFF2B2B2B, 10)
                        clipToOutline = true
                        addView(rotulo("", 12f, 0xFFCCCCCC).apply { gravity = Gravity.CENTER; maxLines = 3 }, -1, -1)
                        addView(imagem(null), -1, -1)
                    }
                    else -> rotulo("", 14f).apply { background = forma(0xFF2B2B2B, 8); setPadding(px(16), px(10), px(16), px(10)) }
                }
                vista.layoutParams = RecyclerView.LayoutParams(-1,
                    if (viewType == 1) alturaDoCartaz else -2).apply { if (viewType != 0) bottomMargin = vao }
                return object : RecyclerView.ViewHolder(vista) {}.apply { if (viewType == 0) setIsRecyclable(false) }
            }
            override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
                if (position == 0) return
                val item = visiveis[position - 1]
                val nome = Generos.semAno(item.alvo.titulo)
                val v = holder.itemView
                if (v is TextView) v.text = nome else {
                    val caixaDoCartaz = v as android.widget.FrameLayout
                    (caixaDoCartaz.getChildAt(0) as TextView).text = nome
                    cartaz(item.alvo.titulo, item.alvo.serie, item.capa, caixaDoCartaz.getChildAt(1) as ImageView)
                }
                v.contentDescription = nome
                v.clicavel(10) { FichaActivity.abrir(this@PaginaActivity, item.alvo) }
            }
        }

        fun refazer(novos: List<Titulo>) {
            adaptadorDaGrade.notifyItemRangeRemoved(1, visiveis.size.also { visiveis = emptyList() })
            visiveis = novos
            adaptadorDaGrade.notifyItemRangeInserted(1, novos.size)
        }

        val cabecalhoDaGrade = rotulo("", 14f)
        var filtragem: kotlinx.coroutines.Job? = null
        fun filtrar() {
            filtragem?.cancel()
            val g = genero; val a = ano; val i = idade; val n = nota; val c = colecao; val p = pais; val o = ordem
            filtragem = lifecycleScope.launch(semDerrubar) {
                val novos = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
                    fun info(t: Titulo) = InfoDosTitulos.de(t.alvo.titulo, t.alvo.serie)
                    fun anoReal(t: Titulo) = info(t)?.ano?.takeIf { it > 0 } ?: t.ano
                    val filtrados = acervo.filter { t ->
                        val d = info(t)
                        (g == null || Generos.tem(t.alvo.titulo, t.alvo.serie, g)) &&
                            (a == null || anoReal(t) in a) &&
                            (i == null || (d != null && d.idade in 0..i)) &&
                            (n == 0 || (d != null && d.nota >= n)) &&
                            (c == null || ColecoesVod.tem(t.alvo.titulo, t.alvo.serie, c)) &&
                            (p == null || d?.pais == p)
                    }.distinctBy { Vod.normalizar(ANO.replace(it.alvo.titulo, "")) + "|" + anoReal(it) }
                    val porNome = filtrados.sortedBy { Vod.normalizar(it.alvo.titulo) }
                    when (o) {
                        1 -> porNome
                        2 -> porNome.sortedByDescending { info(it)?.nota ?: 0f }
                        3 -> porNome.sortedByDescending { info(it)?.popularidade ?: 0 }
                        else -> porNome.sortedByDescending { anoReal(it) }
                    }
                }
                cabecalhoDaGrade.text = (if (serie) "TODAS AS SÉRIES" else "TODOS OS FILMES") + "  (${novos.size})"
                refazer(novos)
            }
        }

        // Painel de filtros, aberto e fechado pelo botão Category.
        val painel = caixa(true).apply {
            background = forma(0xFFF5F5F5, 14)
            setPadding(px(10), px(10), px(10), px(4))
            visibility = View.GONE
        }
        var linhaDoPainel = caixa()
        fun <T> filtro(nomeDoFiltro: String, opcoes: () -> List<Pair<String, T>>, atual: () -> T, escolher: (T) -> Unit) {
            val botao = rotulo("", 13f, 0xFF222222).apply {
                background = forma(0xFFE6E6E6, 18)
                setPadding(px(14), px(8), px(14), px(8))
            }
            fun escrever() {
                botao.text = "$nomeDoFiltro: ${opcoes().firstOrNull { it.second == atual() }?.first ?: "Todos"}  ▾"
            }
            escrever()
            botao.clicavel(18) {
                Painel.mostrar(this, nomeDoFiltro, opcoes().map { (texto, valor) ->
                    Painel.Item(texto, marcado = atual() == valor) { escolher(valor); escrever(); filtrar() }
                })
            }
            // Foco branco não aparece no painel claro: usa vermelho.
            botao.foreground = android.graphics.drawable.StateListDrawable().apply {
                addState(intArrayOf(android.R.attr.state_focused), forma(0, 18, 0xFFE53935, 3))
            }
            if (linhaDoPainel.childCount == 0 || linhaDoPainel.childCount == 2) {
                linhaDoPainel = caixa()
                painel.addView(linhaDoPainel, LinearLayout.LayoutParams(-2, -2).apply { bottomMargin = px(6) })
            }
            linhaDoPainel.addView(botao, LinearLayout.LayoutParams(-2, -2).apply { marginEnd = px(8) })
        }
        val esteAno = java.util.Calendar.getInstance().get(java.util.Calendar.YEAR)
        filtro<String?>("Gênero", { listOf<Pair<String, String?>>("Todos" to null) + Generos.todosEmOrdem.map { it to it } },
            { genero }) { genero = it }
        filtro<IntRange?>("Ano", {
            listOf<Pair<String, IntRange?>>("Todos" to null) +
                (esteAno downTo esteAno - 3).map { "$it" to it..it } +
                listOf("2010–${esteAno - 4}" to 2010..(esteAno - 4), "2000–2009" to 2000..2009,
                    "1990–1999" to 1990..1999, "Antes de 1990" to 1..1989)
        }, { ano }) { ano = it }
        filtro<Int?>("Idade", {
            listOf<Pair<String, Int?>>("Todos" to null, "Livre" to 0) + listOf(10, 12, 14, 16).map { "Até $it" to it }
        }, { idade }) { idade = it }
        filtro("Nota", { listOf("Qualquer" to 0, "6+" to 6, "7+" to 7, "8+" to 8) }, { nota }) { nota = it }
        val colecoes = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
            val ids = acervo.flatMapTo(HashSet()) { ColecoesVod.ids(it.alvo.titulo, it.alvo.serie) }
            ColecoesVod.filtros.filter { it.id in ids }
        }
        filtro<String?>("Coleção", { listOf<Pair<String, String?>>("Todas" to null) + colecoes.map { it.rotulo to it.id } },
            { colecao }) { colecao = it }
        filtro<String?>("País", {
            listOf<Pair<String, String?>>("Todos" to null) + InfoDosTitulos.paises.map { it.second to it.first }
        }, { pais }) { pais = it }
        filtro("Ordem", { listOf("Mais novos" to 0, "A–Z" to 1, "Melhor nota" to 2, "Populares" to 3) }, { ordem }) { ordem = it }

        val category = rotulo("Category  ▾", 13f, 0xFF222222).apply {
            background = forma(0xFFEEEEEE, 18)
            setPadding(px(18), px(8), px(18), px(8))
        }
        lateinit var voltar: androidx.activity.OnBackPressedCallback
        fun abrirPainel(abrir: Boolean) {
            painel.visibility = if (abrir) View.VISIBLE else View.GONE
            category.text = if (abrir) "Category  ▴" else "Category  ▾"
            voltar.isEnabled = abrir
            if (abrir) painel.post { painel.requestFocus() } else category.requestFocus()
        }
        voltar = object : androidx.activity.OnBackPressedCallback(false) {
            override fun handleOnBackPressed() = abrirPainel(false)
        }
        onBackPressedDispatcher.addCallback(this, voltar)
        category.clicavel(18) { abrirPainel(painel.visibility != View.VISIBLE) }

        fun botaoDeModo(icone: Int, comoLista: Boolean, nome: String) = ImageView(this).apply {
            setImageResource(icone)
            setColorFilter(0xFF222222.toInt())
            setPadding(px(7), px(7), px(7), px(7))
            background = forma(0xFFEEEEEE, 6)
            contentDescription = nome
            clicavel(6) {
                if (emLista != comoLista) { emLista = comoLista; refazer(visiveis) }
            }
        }
        val controles = caixa()
        controles.addView(category)
        controles.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f))
        controles.addView(botaoDeModo(R.drawable.ic_list, true, "Lista"), LinearLayout.LayoutParams(px(34), px(34)))
        controles.addView(botaoDeModo(R.drawable.ic_grid, false, "Grade"),
            LinearLayout.LayoutParams(px(34), px(34)).apply { marginStart = px(10) })

        val continuando = caixa(true)
        fun montarContinuar() {
            continuando.removeAllViews()
            val itens = Progresso.emAndamento(this).filter { it.serie == serie }.take(20)
            if (itens.isEmpty()) return
            val linha = caixa()
            for (a in itens) {
                val capa = imagem(null)
                val cartao = android.widget.FrameLayout(this).apply {
                    background = forma(0xFF2B2B2B, 10)
                    clipToOutline = true
                    contentDescription = a.rotulo
                    addView(rotulo(a.rotulo, 12f).apply { gravity = Gravity.CENTER; maxLines = 3 }, -1, -1)
                    addView(capa, -1, -1)
                    clicavel(10) {
                        val alvo = a.endereco?.alvo
                        if (alvo != null) FichaActivity.abrir(this@PaginaActivity, alvo)
                        else BuscaActivity.abrir(this@PaginaActivity, Generos.semAno(a.titulo))
                    }
                }
                cartaz(a.titulo, a.serie, null, capa)
                linha.addView(cartao, LinearLayout.LayoutParams(larguraDoCartaz, alturaDoCartaz).apply { marginEnd = vao })
            }
            continuando.addView(rotulo("CONTINUAR ASSISTINDO", 14f))
            continuando.addView(android.widget.HorizontalScrollView(this).apply {
                isHorizontalScrollBarEnabled = false
                addView(linha)
            }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = px(10) })
        }
        montarContinuar()
        aoVoltarNaVitrine = ::montarContinuar

        fun comMargem() = LinearLayout.LayoutParams(-1, -2).apply { setMargins(margem, px(10), margem, 0) }
        topo.addView(controles, comMargem())
        topo.addView(painel, comMargem().apply { width = -2 })
        topo.addView(continuando, comMargem())
        topo.addView(cabecalhoDaGrade, comMargem().apply { bottomMargin = px(10) })

        lista.layoutManager = androidx.recyclerview.widget.GridLayoutManager(this, colunas).apply {
            spanSizeLookup = object : androidx.recyclerview.widget.GridLayoutManager.SpanSizeLookup() {
                override fun getSpanSize(position: Int) = if (position == 0 || emLista) colunas else 1
            }
        }
        lista.addItemDecoration(object : RecyclerView.ItemDecoration() {
            override fun getItemOffsets(saida: android.graphics.Rect, v: View, pai: RecyclerView, estado: RecyclerView.State) {
                val posicao = pai.getChildAdapterPosition(v)
                if (posicao <= 0) return
                if (emLista) { saida.left = margem; saida.right = margem; return }
                val coluna = (posicao - 1) % colunas
                val faixa = pai.width / colunas
                saida.left = margem + coluna * (larguraDoCartaz + vao) - coluna * faixa
                saida.right = faixa - saida.left - larguraDoCartaz
            }
        })
        lista.adapter = adaptadorDaGrade
        filtrar()
    }

    /** O que está na tela, para a volta não refazer tudo. */
    private var ultimaLista: List<Inicio.Fila>? = null

    private data class Candidato(val alvo: Alvo, val ano: Int, val capa: String, val generos: Int)

    /** A letra de cada tipo em destaques.txt. */
    private fun letraDe(t: String) = when (t) {
        GradeActivity.FILMES -> 'f'; GradeActivity.SERIES -> 's'
        GradeActivity.ANIMES -> 'a'; else -> 'd'
    }

    private suspend fun montar() {
        Generos.carregar(this)
        CategoriasVod.carregar(this)
        if (todos) Novelinhas.carregar(this)
        val lista = mutableListOf<Inicio.Fila>()
        val destaques = Destaques.filas(this)

        // Sem endereço (ou com endereço que não carregou): destrava via Addons + TMDB quando houver addons ativos.
        if (destaques.isEmpty() && Vod.entradas(this).isEmpty()) {
            if (AddonsStore.temAtivo()) {
                esconderVazio()
                continuar()?.let { lista += it }
                if (!todos) {
                    lista += Inicio.Fila(getString(R.string.pagina_explorar), listOf(
                        Inicio.Cartao(getString(R.string.pagina_todos_az), "", "A–Z") {
                            GradeActivity.abrir(atual(), tipo)
                        }
                    ))
                } else {
                    lista += Inicio.Fila(getString(R.string.pagina_explorar), listOf(
                        Inicio.Cartao(getString(R.string.vod_filmes), "", "F") {
                            GradeActivity.abrir(atual(), GradeActivity.FILMES)
                        },
                        Inicio.Cartao(getString(R.string.vod_series), "", "S") {
                            GradeActivity.abrir(atual(), GradeActivity.SERIES)
                        },
                    ), Inicio.Tipo.SECAO)
                }
                val filtro = if (todos) null else serie
                lista += AddonsService.carregarFilasCatalogo(this, filtroSerie = filtro)
                mostrar(lista)
                return
            }
            val msg = getString(if (Enderecos.filmes == null) R.string.vazio_filmes else R.string.vazio_falhou)
            destaque.padrao(getString(R.string.menu_on_demand), msg)
            mostrar(emptyList())
            mostrarVazio(msg)
            return
        }
        esconderVazio()

        // Primeira vez nesta abertura do app: a página aparece já com o que está
        // à mão (destaques e as contagens da última visita) e o acervo inteiro,
        // que leva segundos para ler, completa por trás.
        if (todos && !montou) contagensGuardadas()?.let { quantos ->
            val rapida = mutableListOf<Inicio.Fila>()
            rapida += filaFiltros()
            rapida += categorias(destaques, quantos, emptyMap()).also { categoriasProntas = it }
            continuar()?.let { rapida += it }
            rapida += filasDosDestaques(destaques)
            mostrar(rapida)
        }

        // As categorias entram já completas: redesenhar a primeira fileira depois
        // de a tela abrir tiraria o foco de quem já está nela.
        val colecoes = if (todos) withContext(Dispatchers.Default) {
            mapOf(GradeActivity.ANIMES to daColecao(GradeActivity.ANIMES),
                GradeActivity.DORAMAS to daColecao(GradeActivity.DORAMAS),
                GradeActivity.NOVELAS to daCategoria(CategoriasVod.NOVELA),
                GradeActivity.KIDS to daCategoria(CategoriasVod.KIDS))
        } else emptyMap()
        if (todos) {
            val quantos = withContext(Dispatchers.Default) { contagens() }
            guardarContagens(quantos)
            lista += categorias(destaques, quantos, colecoes).also { categoriasProntas = it }
        }
        // Marvel, DC, Star Wars, Pixar, Netflix, temas: à vista, logo abaixo das
        // categorias, em vez de escondidas no filtro da grade.
        val filaColecoes = filaColecoes()
        if (todos) filaColecoes?.let { lista += it }
        // Todos os filtros à vista, no alto: gênero, ano, idade, nota, país,
        // coleção, assistidos e ordem, valendo para o acervo inteiro.
        if (todos) lista.add(0, filaFiltros())
        continuar()?.let { lista += it }

        lista += filasDosDestaques(destaques)
        // Numa página de um tipo, o acervo inteiro com filtros (gênero, ano,
        // idade, nota) logo na segunda fileira, sem precisar descer a página toda.
        if (!todos && tipo != GradeActivity.FILMES && tipo != GradeActivity.SERIES) lista.add(minOf(if (lista.firstOrNull()?.tipo == Inicio.Tipo.FILTRO) 2 else 1, lista.size), Inicio.Fila(getString(R.string.pagina_explorar), listOf(
            Inicio.Cartao(getString(R.string.pagina_todos_az), "", "A–Z") {
                GradeActivity.abrir(atual(), tipo)
            })))
        if (!todos) filaColecoes?.let { lista.add(minOf(if (lista.firstOrNull()?.tipo == Inicio.Tipo.FILTRO) 3 else 2, lista.size), it) }
        if (!montou) mostrar(lista)

        if (todos) montarTodos(lista) else montarTipo(lista)
        if (AddonsStore.temCatalogoAtivo()) {
            lista += AddonsService.carregarFilasCatalogo(this, filtroSerie = if (todos) null else serie)
        }
        mostrar(lista)
    }

    /**
     * Coleções (colecoes.txt) com títulos nesta página: um cartão por coleção,
     * com a colagem dos mais populares e quantos títulos tem. No On Demand vale
     * o acervo inteiro (a grade junta filmes e séries); em Filmes e Séries, só o tipo.
     */
    private suspend fun filaColecoes(): Inicio.Fila? {
        val serie: Boolean? = when (tipo) {
            TODOS -> null
            GradeActivity.FILMES -> false
            GradeActivity.SERIES -> true
            else -> return null
        }
        val numero = java.text.NumberFormat.getIntegerInstance(Locale.forLanguageTag("pt-BR"))
        val tipoDaGrade = if (serie == null) GradeActivity.COLECAO else tipo
        val cartoes = ColecoesVod.resumos(this, serie).map { r ->
            val f = r.filtro
            val quantos = getString(R.string.ondemand_titulos, numero.format(r.quantos))
            Inicio.Cartao(
                titulo = f.rotulo, capa = "", inicial = f.rotulo.take(1),
                subtitulo = quantos,
                colagem = r.capas,
                icone = ColecoesVod.icone(f.grupo),
                cor = ColecoesVod.cor(f.grupo),
                meta = "${f.grupo} · $quantos",
                sinopse = getString(R.string.ondemand_colecao_sobre, f.rotulo),
            ) { GradeActivity.abrirColecao(atual(), tipoDaGrade, f.id) }
        }
        if (cartoes.isEmpty()) return null
        return Inicio.Fila(getString(R.string.ondemand_colecoes), cartoes, Inicio.Tipo.SECAO)
    }

    /**
     * A fileira "Filtrar o acervo": um botão por filtro. Cada um abre a grade
     * (do acervo inteiro, no On Demand; do tipo, em Filmes e Séries) com o
     * menu daquele filtro já aberto; lá os outros filtros seguem no alto.
     */
    private fun filaFiltros(): Inicio.Fila {
        val destino = if (todos) GradeActivity.TUDO else tipo
        val sobre = getString(if (todos) R.string.ondemand_filtrar_sobre_tudo else R.string.ondemand_filtrar_sobre_tipo)
        fun botao(rotulo: String, chave: String?, icone: Int = 0) = Inicio.Cartao(
            titulo = rotulo, capa = "", inicial = "", icone = icone,
            meta = getString(R.string.ondemand_filtrar), sinopse = sobre,
        ) {
            if (chave == null) GradeActivity.abrir(atual(), destino)
            else GradeActivity.abrirComFiltro(atual(), destino, chave)
        }
        fun rotulo(r: Int) = getString(r, "").trim(' ', ':')
        val botoes = mutableListOf(botao(getString(if (todos) R.string.grade_tudo else R.string.pagina_todos_az), null, R.drawable.ic_filter_list))
        if (todos) botoes += botao(rotulo(R.string.grade_tipo), "tipo")
        if (Generos.todos.isNotEmpty()) botoes += botao(rotulo(R.string.grade_genero), "genero")
        if (InfoDosTitulos.prontos) {
            botoes += botao(rotulo(R.string.grade_ano), "ano")
            botoes += botao(rotulo(R.string.grade_idade), "idade")
            botoes += botao(rotulo(R.string.grade_nota), "nota")
            botoes += botao("País", "pais")
        }
        if (ColecoesVod.prontas) botoes += botao(getString(R.string.grade_colecao), "colecao")
        // Origem: as listas e os addons que a pessoa colocou (só quando há algum).
        if (MinhasListas.todas().any { it.ativa && it.filmes + it.series > 0 } || AddonsStore.temAtivo())
            botoes += botao(getString(R.string.grade_origem_titulo), "origem")
        botoes += botao(rotulo(R.string.grade_vistos), "vistos")
        botoes += botao(rotulo(R.string.grade_ordem), "ordem")
        return Inicio.Fila(getString(R.string.ondemand_filtrar), botoes, Inicio.Tipo.FILTRO)
    }

    /** Uma página de um tipo só: lançamentos, gêneros e o A a Z. */
    private suspend fun montarTipo(lista: MutableList<Inicio.Fila>) {
        // Lançamentos e gêneros saem do acervo inteiro, fora da linha principal.
        val candidatos = withContext(Dispatchers.Default) {
            when {
                colecao -> daColecao(tipo).let { c ->
                    val nomes = c.map { Vod.normalizar(Generos.semAno(it.alvo.titulo)) }.toHashSet()
                    c + daCategoria(categoria!!).filter { Vod.normalizar(Generos.semAno(it.alvo.titulo)) !in nomes }
                }
                categoria != null -> daCategoria(categoria!!)
                else -> doAcervo(serie)
            }
        }
        if (categoria == null) { montarCategorias(lista, candidatos, serie); return }
        // Novelas e Kids: os mais populares primeiro, antes dos lançamentos.
        if (categoria != null && !colecao) {
            InfoDosTitulos.carregar(this)
            candidatos.sortedByDescending { InfoDosTitulos.de(it.alvo.titulo, it.alvo.serie)?.popularidade ?: 0 }
                .take(30).takeIf { it.size >= 4 }
                ?.let { lista += Inicio.Fila(getString(R.string.grade_populares), it.map { c -> cartao(c.alvo, c.capa) }) }
        }
        lancamentos(candidatos)?.let { lista += Inicio.Fila(getString(R.string.pagina_lancamentos), it) }

        val porGenero = withContext(Dispatchers.Default) {
            val generos = Generos.todos.sortedBy { g -> ORDEM_GENEROS.indexOf(g).let { if (it < 0) 99 else it } }
            generos.mapNotNull { g -> porGenero(candidatos, g)?.let { g to it } }
        }
        for ((g, itens) in porGenero) {
            lista += Inicio.Fila(g, itens.map { cartao(it.alvo, it.capa) } + verMais(tipo, g))
        }
    }

    /**
     * O On Demand: depois das categorias e dos destaques (que já trazem em
     * alta, lançamentos, animes e doramas), os gêneros de filme e o A a Z de
     * cada categoria no fim.
     */
    private suspend fun montarTodos(lista: MutableList<Inicio.Fila>) {
        val filmes = withContext(Dispatchers.Default) { doAcervo(serie = false) }

        val porGenero = withContext(Dispatchers.Default) {
            GENEROS_ON_DEMAND.filter { it in Generos.todos }.mapNotNull { g -> porGenero(filmes, g)?.let { g to it } }
        }
        for ((g, itens) in porGenero) {
            lista += Inicio.Fila(getString(R.string.ondemand_genero_filmes, g.lowercase(Locale.ROOT)),
                itens.map { cartao(it.alvo, it.capa) } + verMais(GradeActivity.FILMES, g))
        }

        // O fim da página: o acervo inteiro de cada categoria, de A a Z, com o
        // mesmo cartão das categorias do topo — só a ação muda.
        categoriasProntas?.let { topo ->
            lista += Inicio.Fila(getString(R.string.pagina_explorar), topo.cartoes.zip(tiposDosCartoes).map { (c, t) ->
                c.copy(titulo = getString(R.string.ondemand_az, c.titulo)) {
                    if (t == GradeActivity.NOVELINHAS) NovelinhasActivity.abrir(atual()) else GradeActivity.abrir(atual(), t)
                }
            }, Inicio.Tipo.SECAO)
        }
    }

    /** As fileiras do repositório: no On Demand todas, numa página só as do tipo dela. */
    private fun filasDosDestaques(destaques: List<Destaques.Fila>): List<Inicio.Fila> = destaques.mapNotNull { fila ->
        val itens = when {
            todos -> fila.itens
            categoria != null && !colecao -> fila.itens.filter { CategoriasVod.tem(it.titulo, it.serie, categoria!!) }
            colecao -> fila.itens.filter { it.tipo == letraDe(tipo) || (it.tipo == 's' && CategoriasVod.tem(it.titulo, true, categoria!!)) }
            else -> fila.itens.filter { it.tipo == letraDe(tipo) }
        }
        if (itens.size < 4) null else Inicio.Fila(fila.titulo, itens.map { item ->
            cartao(Alvo(item.titulo, item.serie, item.letra, item.ano,
                colecao = if (item.daColecao) item.colecao else ""), item.capa, item.trailer)
        })
    }

    /** As contagens da última visita (por lista), para a primeira tela não esperar o acervo. */
    private fun contagensGuardadas(): Map<String, Int>? {
        val texto = getSharedPreferences("ondemand", MODE_PRIVATE)
            .getString("contagens@" + Enderecos.filmes.orEmpty(), null) ?: return null
        return texto.split(";").mapNotNull { par ->
            val (k, v) = par.split("=").takeIf { it.size == 2 } ?: return@mapNotNull null
            v.toIntOrNull()?.let { k to it }
        }.toMap().takeIf { it.isNotEmpty() }
    }

    private fun guardarContagens(quantos: Map<String, Int>) {
        getSharedPreferences("ondemand", MODE_PRIVATE).edit()
            .putString("contagens@" + Enderecos.filmes.orEmpty(), quantos.entries.joinToString(";") { "${it.key}=${it.value}" })
            .apply()
    }

    /** Quantos títulos cada categoria tem; o índice já fica em memória para a busca. */
    private suspend fun contagens(): Map<String, Int> {
        val entradas = Vod.entradas(this)
        return mapOf(
            GradeActivity.FILMES to entradas.count { !it.serie },
            GradeActivity.SERIES to entradas.count { it.serie },
            GradeActivity.ANIMES to comAcervo(GradeActivity.ANIMES, CategoriasVod.ANIME, entradas),
            GradeActivity.DORAMAS to comAcervo(GradeActivity.DORAMAS, CategoriasVod.DORAMA, entradas),
            GradeActivity.NOVELAS to entradas.count { CategoriasVod.tem(it.achado.titulo, it.serie, CategoriasVod.NOVELA) },
            GradeActivity.KIDS to entradas.count { CategoriasVod.tem(it.achado.titulo, it.serie, CategoriasVod.KIDS) },
            GradeActivity.NOVELINHAS to if (Novelinhas.visivel(this)) Novelinhas.lista.size else 0,
        )
    }

    /**
     * Os quatro cartões grandes do topo do On Demand. Cada um abre a página da
     * categoria; no foco, o destaque mostra o que ela tem e o fundo de um título
     * em alta dela. As capas da colagem vêm dos destaques (já resolvidas, sem
     * ir ao TMDB) e, faltando, do acervo.
     */
    private fun categorias(
        destaques: List<Destaques.Fila>,
        contagens: Map<String, Int>,
        acervo: Map<String, List<Candidato>>,
    ): Inicio.Fila {
        val numero = java.text.NumberFormat.getIntegerInstance(Locale.forLanguageTag("pt-BR"))
        val itens = listOf(
            Triple(GradeActivity.FILMES, R.string.vod_filmes, R.string.ondemand_filmes_sobre),
            Triple(GradeActivity.SERIES, R.string.vod_series, R.string.ondemand_series_sobre),
            Triple(GradeActivity.ANIMES, R.string.vod_animes, R.string.ondemand_animes_sobre),
            Triple(GradeActivity.DORAMAS, R.string.vod_doramas, R.string.ondemand_doramas_sobre),
            Triple(GradeActivity.NOVELAS, R.string.vod_novelas, R.string.ondemand_novelas_sobre),
            Triple(GradeActivity.NOVELINHAS, R.string.vod_novelinhas, R.string.ondemand_novelinhas_sobre),
            Triple(GradeActivity.KIDS, R.string.vod_kids, R.string.ondemand_kids_sobre),
        ).filter { (t, _, _) ->
            // Desligada em "O que mostrar": não ganha cartão.
            if (OnDemandFiltro.Cat.values().firstOrNull { it.chave == t }?.let { OnDemandFiltro.visivel(this, it) } == false) return@filter false
            // Categoria vazia (lista sem o arquivo dela) não ganha cartão.
            t in listOf(GradeActivity.FILMES, GradeActivity.SERIES, GradeActivity.ANIMES, GradeActivity.DORAMAS) ||
                (contagens[t] ?: 0) > 0
        }
        tiposDosCartoes = itens.map { it.first }
        return Inicio.Fila(getString(R.string.ondemand_categorias), itens.map { (t, nome, sobre) ->
            val emAlta = destaques.flatMap { it.itens }.filter { d ->
                d.capa.isNotEmpty() && when (t) {
                    GradeActivity.NOVELAS -> CategoriasVod.tem(d.titulo, d.serie, CategoriasVod.NOVELA)
                    GradeActivity.KIDS -> CategoriasVod.tem(d.titulo, d.serie, CategoriasVod.KIDS)
                    GradeActivity.NOVELINHAS -> false
                    else -> d.tipo == letraDe(t)
                }
            }.distinctBy { it.titulo }
            val colagem = (emAlta.map { it.capa } + acervo[t].orEmpty().take(8).map { it.capa } +
                (if (t == GradeActivity.NOVELINHAS) Novelinhas.lista.take(4).map { it.capa } else emptyList()))
                .distinct().take(4)
            val primeiro = emAlta.firstOrNull()?.let {
                Alvo(it.titulo, it.serie, it.letra, it.ano, colecao = if (it.daColecao) it.colecao else "")
            } ?: acervo[t]?.firstOrNull()?.alvo
            val quantos = contagens[t]?.takeIf { it > 0 }
                ?.let { getString(R.string.ondemand_titulos, numero.format(it)) }
            Inicio.Cartao(
                titulo = getString(nome), capa = "", inicial = getString(nome).take(1),
                subtitulo = quantos,
                colagem = colagem,
                icone = when (t) {
                    GradeActivity.FILMES -> R.drawable.ic_movie
                    GradeActivity.SERIES -> R.drawable.ic_episodes
                    GradeActivity.ANIMES -> R.drawable.ic_auto_awesome
                    GradeActivity.NOVELAS -> R.drawable.ic_theater_comedy
                    GradeActivity.KIDS -> R.drawable.ic_child_care
                    GradeActivity.NOVELINHAS -> R.drawable.ic_celular_em_pe
                    else -> R.drawable.ic_favorite
                },
                cor = when (t) {
                    GradeActivity.FILMES -> COR_FILMES
                    GradeActivity.SERIES -> COR_SERIES
                    GradeActivity.ANIMES -> COR_ANIMES
                    GradeActivity.NOVELAS -> COR_NOVELAS
                    GradeActivity.KIDS -> COR_KIDS
                    GradeActivity.NOVELINHAS -> COR_NOVELINHAS
                    else -> COR_DORAMAS
                },
                meta = quantos.orEmpty(),
                sinopse = getString(sobre),
                fundoDe = primeiro,
            ) { if (t == GradeActivity.NOVELINHAS) NovelinhasActivity.abrir(atual()) else PaginaActivity.abrir(atual(), t) }
        }, Inicio.Tipo.SECAO)
    }

    private fun chaveDaPagina() = "$tipo@${Perfis.idAtivo()}"

    /**
     * A tela aberta na hora do clique. Os cartões ficam guardados de uma visita para
     * a outra (guardadas): a ação não pode presa à tela que os montou, já fechada.
     */
    private fun atual(): android.app.Activity =
        (SaimoApp.atividadeAtual as? PaginaActivity)?.takeIf { !it.isFinishing && !it.isDestroyed } ?: this

    /** O que a pessoa vê de uma página (para não redesenhar à toa a mesma coisa). */
    private fun assinatura(lista: List<Inicio.Fila>): String =
        lista.joinToString("|") { f -> f.titulo + ":" + f.cartoes.joinToString(",") { "${it.titulo}/${it.progresso}" } }

    private fun mostrar(lista: List<Inicio.Fila>) {
        if (isFinishing || isDestroyed) return
        // Igual ao que já está na tela (vinda da memória): não redesenha, não tira o foco.
        val atual = ultimaLista
        if (montou && atual != null && assinatura(atual) == assinatura(lista)) {
            guardadas[chaveDaPagina()] = lista.toList()
            return
        }
        ultimaLista = lista.toList()
        guardadas[chaveDaPagina()] = lista.toList()
        adaptador.trocar(br.com.saimo.tv.tema.Fileiras.doTema(this, lista.toList()) { it.titulo })
        if (lista.isNotEmpty()) esconderEspera()
        if (!montou) {
            montou = true
            // O destaque já abre com o primeiro título, sem esperar o foco.
            lista.firstNotNullOfOrNull { f -> f.cartoes.firstOrNull { it.alvo != null } }?.let { destaque.mostrar(it) }
            // O foco começa no primeiro conteúdo, não nos filtros do alto.
            val primeira = if (lista.firstOrNull()?.tipo == Inicio.Tipo.FILTRO && lista.size > 1) 1 else 0
            focarQuandoPronto {
                filas.findViewHolderForAdapterPosition(primeira)?.itemView
                    ?.findViewById<RecyclerView>(R.id.filaCapas)?.getChildAt(0)
            }
        }
    }

    private val esteAno get() = Calendar.getInstance().get(Calendar.YEAR)

    /** Do ano passado para cá, o mais novo primeiro. */
    /** Fileiras de Filmes e Séries, só com dados reais: sem o dado, o título fica fora. */
    private suspend fun montarCategorias(lista: MutableList<Inicio.Fila>, todosOsTitulos: List<Candidato>, serie: Boolean) {
        InfoDosTitulos.carregar(this)
        ColecoesVod.carregar(this)
        val filas = withContext(Dispatchers.Default) {
            val info = todosOsTitulos.associateWith { InfoDosTitulos.de(it.alvo.titulo, it.alvo.serie) }
            fun pop(c: Candidato) = info[c]?.popularidade ?: 0
            fun nota(c: Candidato) = info[c]?.nota ?: 0f
            val porPop = todosOsTitulos.sortedByDescending { pop(it) }
            val saida = mutableListOf<Pair<Pair<String, String?>, List<Candidato>>>()
            fun fila(nome: String, itens: List<Candidato>, genero: String? = null) {
                // A mesma capa é o mesmo filme com dois nomes: fica o mais completo.
                val unicos = itens.groupBy { it.capa }.values.map { iguais ->
                    iguais.maxWith(compareBy<Candidato> { it.ano }.thenBy { it.alvo.titulo.length })
                }
                if (unicos.size >= 6) saida += (nome to genero) to unicos.take(25)
            }
            fun generos(nome: String, vararg g: String) {
                val bits = g.fold(0) { soma, n -> soma or Generos.bit(n) }
                val presentes = g.filter { Generos.bit(it) != 0 }
                // "Ver mais" só quando a fileira é de um gênero: a grade filtra um por vez.
                fila(nome, porPop.filter { it.generos and bits != 0 }, presentes.singleOrNull())
            }
            fila(if (serie) "Séries em Alta" else "Filmes em Alta", porPop.filter { it.ano >= esteAno - 1 && pop(it) > 0 })
            fila("Lançamentos (por ano de estreia)", porPop.filter { it.ano >= esteAno - 1 }.sortedByDescending { it.ano })
            fila(if (serie) "Mais Populares" else "Filmes Mais Populares", porPop.filter { pop(it) > 0 })
            fila("Mais Bem Avaliados", porPop.filter { nota(it) >= 7.5f }.take(100).sortedByDescending { nota(it) })
            generos("Ação e Aventura", "Ação", "Aventura", "Action & Adventure")
            generos("Comédia", "Comédia")
            generos("Terror e Suspense", "Terror", "Suspense", "Thriller")
            generos("Ficção Científica e Fantasia", "Ficção científica", "Fantasia", "Sci-Fi & Fantasy")
            generos("Romance e Drama", "Romance", "Drama")
            generos("Crime e Mistério", "Crime", "Mistério")
            generos(if (serie) "Anime e Animação" else "Animação", "Animação")
            generos("Infantil e Família", "Família", "Kids")
            generos("Guerra", "Guerra", "War & Politics")
            generos("Documentários", "Documentário")
            if (serie) generos("Reality Shows", "Reality") else {
                generos("Faroeste", "Faroeste")
                generos("Musical", "Música")
                fila("Clássicos do Cinema", porPop.filter { it.ano in 1..1979 })
                fila("Anos 80", porPop.filter { it.ano in 1980..1989 })
                fila("Anos 90", porPop.filter { it.ano in 1990..1999 })
                fila("Anos 2000", porPop.filter { it.ano in 2000..2009 })
            }
            fila(if (serie) "Séries Brasileiras" else "Cinema Nacional", porPop.filter { info[it]?.pais == "BR" })
            // Uma consulta por título: coleção por coleção travava o acervo de filmes.
            val porColecao = HashMap<String, MutableList<Candidato>>()
            for (c in porPop) for (id in ColecoesVod.ids(c.alvo.titulo, c.alvo.serie))
                porColecao.getOrPut(id) { mutableListOf() }.let { if (it.size < 25) it.add(c) }
            ColecoesVod.filtros.forEach { c -> fila(c.rotulo, porColecao[c.id].orEmpty()) }
            saida
        }
        val tipoDaGrade = if (serie) GradeActivity.SERIES else GradeActivity.FILMES
        for ((cabeca, itens) in filas) {
            val cartoes = itens.map { cartao(it.alvo, it.capa) }
            lista += Inicio.Fila(cabeca.first, cabeca.second?.let { cartoes + verMais(tipoDaGrade, it) } ?: cartoes)
        }
    }

    private fun lancamentos(candidatos: List<Candidato>): List<Inicio.Cartao>? =
        candidatos.filter { it.ano >= esteAno - 1 }.sortedByDescending { it.ano }.take(30)
            .takeIf { it.size >= 4 }?.map { cartao(it.alvo, it.capa) }

    private fun porGenero(candidatos: List<Candidato>, genero: String): List<Candidato>? {
        val bit = Generos.bit(genero)
        return candidatos.filter { it.generos and bit != 0 }
            .sortedByDescending { it.ano }.take(25)
            .takeIf { it.size >= 6 }
    }

    /** Só títulos com capa: fileira de gênero cheia de quadrados vazios não convida ninguém. */
    private suspend fun daColecao(colecaoTipo: String): List<Candidato> =
        Vod.colecao(this, colecaoTipo).mapNotNull { c ->
            val alvo = Alvo(c.titulo, true, "", c.ano, colecaoTipo, c.tmdbId.toIntOrNull() ?: 0)
            val capa = Generos.capa(c.titulo, true) ?: return@mapNotNull null
            Candidato(alvo, anoDe(c.titulo, c.ano), capa, Generos.bits(c.titulo, true))
        }

    /** A coleção mais os títulos do acervo da categoria que ela não tem. */
    private suspend fun comAcervo(colecaoTipo: String, cat: String, entradas: List<Vod.Entrada>): Int {
        val colecao = Vod.colecao(this, colecaoTipo)
        val nomes = colecao.map { Vod.normalizar(Generos.semAno(it.titulo)) }.toHashSet()
        return colecao.size + entradas.count {
            CategoriasVod.tem(it.achado.titulo, it.serie, cat) && Vod.normalizar(Generos.semAno(it.achado.titulo)) !in nomes
        }
    }

    /** Filmes e séries do acervo marcados com a categoria, com capa. */
    private suspend fun daCategoria(cat: String): List<Candidato> =
        Vod.entradas(this).asSequence().filter { CategoriasVod.tem(it.achado.titulo, it.serie, cat) }.mapNotNull { e ->
            val a = e.achado
            val capa = Generos.capa(a.titulo, a.serie) ?: return@mapNotNull null
            Candidato(Alvo(a.titulo, a.serie, a.letra, a.ano), anoDe(a.titulo, a.ano), capa, Generos.bits(a.titulo, a.serie))
        }.toList()

    private suspend fun doAcervo(serie: Boolean): List<Candidato> =
        Vod.entradas(this).asSequence().filter { it.serie == serie }.mapNotNull { e ->
            val a = e.achado
            val capa = Generos.capa(a.titulo, a.serie) ?: return@mapNotNull null
            Candidato(Alvo(a.titulo, a.serie, a.letra, a.ano), anoDe(a.titulo, a.ano), capa, Generos.bits(a.titulo, a.serie))
        }.toList()

    private val anoMaximo = Calendar.getInstance().get(Calendar.YEAR) + 1

    /** Ano de lançamento; "2050" no meio do nome do filme não é ano. */
    private fun anoDe(titulo: String, ano: String): Int {
        val v = ano.toIntOrNull() ?: ANO.find(titulo)?.groupValues?.get(1)?.toIntOrNull() ?: 0
        return if (v in 1900..anoMaximo) v else 0
    }

    /** "Continue assistindo" aparece só na tela inicial. */
    private fun continuar(): Inicio.Fila? = null

    private fun cartao(alvo: Alvo, capa: String, trailer: String = "") = Inicio.Cartao(
        titulo = alvo.nomeCompleto, capa = capa, inicial = alvo.titulo.take(1).uppercase(),
        trailer = trailer.ifEmpty { null },
        progresso = if (alvo.serie) null else Progresso.fracao(this, Progresso.chaveFilme(alvo.titulo)),
        alvo = alvo,
        aoMenu = if (alvo.colecao.isNotEmpty()) null else ({
            val marcado = VodFavoritos.alternar(atual(), VodFavoritos.Item(alvo.titulo, alvo.serie, alvo.letra, alvo.ano))
            Toast.makeText(atual(), if (marcado) R.string.vod_ficha_favorito else R.string.inicio_desfavoritar,
                Toast.LENGTH_SHORT).show()
        }),
    ) { if (BuildConfig.FLAVOR != "celular" && (tipo == GradeActivity.FILMES || tipo == GradeActivity.SERIES))
            JanelaTitulo.mostrar(this, alvo) else FichaActivity.abrir(atual(), alvo) }

    private fun verMais(tipoDaGrade: String, genero: String) = Inicio.Cartao(getString(R.string.pagina_ver_mais), "", "+") {
        GradeActivity.abrir(atual(), tipoDaGrade, genero)
    }
}
