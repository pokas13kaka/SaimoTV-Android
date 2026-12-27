package br.com.saimo.tv

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.media3.common.util.UnstableApi
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** A aba do menu do topo que cada tela representa. */
enum class Aba { INICIO, AO_VIVO, EVENTOS, ON_DEMAND, FAVORITOS, RADIOS, EXTRAS, BUSCAR, APOIE, PERFIL, AJUSTES, NENHUMA }

/**
 * O menu do topo, o mesmo em todas as telas.
 *
 * Antes ele só existia na tela inicial: de dentro de uma ficha, para ir às
 * séries era VOLTAR, VOLTAR, VOLTAR. Agora a seta para cima, de qualquer
 * tela, chega nele — e de lá tudo está a um OK.
 *
 * Navegar pelo menu não empilha telas: volta à inicial e abre o destino por
 * cima dela, então VOLTAR sempre leva à tela inicial, nunca a um labirinto.
 */
@UnstableApi
object MenuGlobal {

    fun criar(tela: Activity, atual: Aba, aoFocar: (() -> Unit)? = null, aoInicio: (() -> Unit)? = null, emPainel: br.com.saimo.tv.tema.LugarDoMenu? = null): View {
        val d = tela.resources.displayMetrics.density
        // Acessibilidade: o menu cresce junto com o texto (até 1,45x) e, ampliado, as abas ficam só com texto para sobrar espaço.
        val k = TamanhoDaTela.escalas[TamanhoDaTela.nivel(tela)].coerceAtLeast(1f)
        val ampliado = k > 1f
        // Tema que põe o menu em outro lugar (embaixo, dos lados, solto num canto).
        val lugar = emPainel ?: br.com.saimo.tv.tema.LugarDoMenu.de(tela)
        val emPe = lugar?.vertical == true
        val t = k * (lugar?.escala ?: 1f)
        val barra = LinearLayout(tela).apply {
            orientation = if (emPe) LinearLayout.VERTICAL else LinearLayout.HORIZONTAL
            gravity = if (emPe) Gravity.CENTER_HORIZONTAL else Gravity.CENTER_VERTICAL
            fun margens(e: Int, c: Int, r: Int, b: Int) = setPadding((e * d).toInt(), (c * d).toInt(), (r * d).toInt(), (b * d).toInt())
            when {
                lugar == null -> margens(40, 18, 40, 4)
                emPe -> if (lugar.flutuante) margens(8, 12, 8, 12) else margens(10, 22, 10, 16)
                lugar.flutuante -> margens(14, 6, 14, 6)
                lugar.beirada == "topo" -> margens(40, 16, 40, 6)
                else -> margens(40, 6, 40, 14)
            }
            lugar?.fundo()?.let { background = it }
            // Menu lateral: cinza um pouco mais claro que o fundo da inicial.
            if (emPe && emPainel == null) setBackgroundColor(0xFF202127.toInt())
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        }
        // O perfil ativo no lugar do ícone do app: o avatar leva à troca de perfil.
        // Mesmo espaço do ícone, para as dez abas continuarem cabendo em 960 dp.
        val perfil = ImageView(tela).apply {
            tag = Aba.PERFIL
            isFocusable = true
            isClickable = true
            setPadding((2 * d).toInt(), (2 * d).toInt(), (2 * d).toInt(), (2 * d).toInt())
            background = android.graphics.drawable.StateListDrawable().apply {
                addState(intArrayOf(android.R.attr.state_focused), android.graphics.drawable.GradientDrawable().apply {
                    cornerRadius = 9 * d; setStroke((2 * d).toInt(), android.graphics.Color.WHITE)
                })
            }
            layoutParams = LinearLayout.LayoutParams((32 * k * d).toInt(), (32 * k * d).toInt()).apply {
                if (emPe) bottomMargin = (8 * d).toInt() else marginEnd = (6 * d).toInt()
            }
            mostrarPerfil(this)
            setOnFocusChangeListener { v, foco ->
                v.animate().scaleX(if (foco) 1.12f else 1f).scaleY(if (foco) 1.12f else 1f).setDuration(120).start()
                if (foco) aoFocar?.invoke()
            }
            setOnClickListener { tela.startActivity(Intent(tela, PerfisActivity::class.java)); tela.overridePendingTransition(0, 0) }
        }
        barra.addView(perfil)
        val rolagem: android.widget.FrameLayout = (if (emPe) android.widget.ScrollView(tela) else HorizontalScrollView(tela)).apply {
            isHorizontalScrollBarEnabled = false
            isVerticalScrollBarEnabled = false
            clipToPadding = false
            // A rolagem em si não recebe foco — só as abas.
            isFocusable = false
            descendantFocusability = ViewGroup.FOCUS_AFTER_DESCENDANTS
            layoutParams = if (emPe) LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, 0, 1f)
            else LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        val abas = LinearLayout(tela).apply {
            orientation = if (emPe) LinearLayout.VERTICAL else LinearLayout.HORIZONTAL
            id = R.id.menuGlobalAbas
            emPainel?.let { setTag(R.id.temaEstiloDoMenu, it.estilo) }
            // Menu preso à beirada: as abas se alinham dentro dele.
            if (lugar != null && !lugar.flutuante) {
                gravity = lugar.gravidade()
                (rolagem as? android.widget.ScrollView)?.isFillViewport = true
                (rolagem as? HorizontalScrollView)?.isFillViewport = true
            }
        }
        rolagem.addView(abas)
        barra.addView(rolagem)

        val itens = listOf(
            Triple(Aba.BUSCAR, R.string.menu_buscar, R.drawable.ic_search),
            Triple(Aba.INICIO, R.string.menu_inicio, R.drawable.ic_home),
            Triple(Aba.EVENTOS, R.string.menu_eventos, R.drawable.ic_football),
            Triple(Aba.RADIOS, R.string.menu_radios, R.drawable.ic_radio),
            Triple(Aba.EXTRAS, R.string.vod_extras, R.drawable.ic_more),
            Triple(Aba.AJUSTES, R.string.menu_ajustes, R.drawable.ic_settings)
        )

        for ((aba, texto, icone) in itens) {
            abas.addView(TextView(tela).apply {
                text = when (aba) {
                    Aba.EVENTOS -> "Jogos do dia"
                    Aba.AJUSTES -> "Configurações"
                    else -> tela.getString(texto)
                }
                tag = aba
                // Dez abas com a Apoie: tamanho e folga medidos para caber em 960 dp.
                setTextSize(android.util.TypedValue.COMPLEX_UNIT_DIP, 15f * t) // dip: segue a escala própria do menu, não o fontScale
                maxLines = 1
                typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL)
                setTextColor(ContextCompat.getColorStateList(tela, R.color.texto_botao_ficha))
                // Apoie fica sempre em destaque, chamando atenção no menu.
                if (aba == Aba.APOIE) apoieChamativo(this, d) else setBackgroundResource(R.drawable.aba_menu)
                isFocusable = true
                isSelected = aba == atual
                // Extras só existe depois do código, e some de novo sem deixar vão.
                if (aba == Aba.EXTRAS) visibility = if (Unlock.unlocked) View.VISIBLE else View.GONE
                // Eventos escondido em Ajustes > O que mostrar: a aba some.
                if (aba == Aba.EVENTOS) visibility = if (OnDemandFiltro.eventosVisiveis(tela)) View.VISIBLE else View.GONE
                if (emPe) {
                    val soIcones = lugar!!.estilo == "icones"
                    setPadding((12 * d).toInt(), (6 * t * d).toInt(), (if (soIcones) 6 else 14).let { (it * d).toInt() }, (6 * t * d).toInt())
                    layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = lugar.espacamento }
                } else {
                    setPadding((8 * d).toInt(), (6 * d).toInt(), (8 * d).toInt(), (6 * d).toInt())
                    layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginEnd = lugar?.espacamento ?: (1 * d).toInt() }
                }
                when {
                    aba == Aba.AJUSTES && !emPe -> Icones.so(this, icone)
                    icone != 0 && !ampliado -> Icones.inicio(this, icone)
                }
                setOnFocusChangeListener { _, foco -> if (foco) aoFocar?.invoke() }
                // Para os lados, o menu anda de aba em aba e para nas pontas:
                // no fim, a busca do sistema achava algo "à direita" lá embaixo.
                setOnKeyListener { v, codigo, evento ->
                    if (evento.action != android.view.KeyEvent.ACTION_DOWN) return@setOnKeyListener false
                    // Menu em pé: cima e baixo andam pelas abas, os lados saem dele.
                    val passo = when (codigo) {
                        if (emPe) android.view.KeyEvent.KEYCODE_DPAD_DOWN else android.view.KeyEvent.KEYCODE_DPAD_RIGHT -> 1
                        if (emPe) android.view.KeyEvent.KEYCODE_DPAD_UP else android.view.KeyEvent.KEYCODE_DPAD_LEFT -> -1
                        else -> return@setOnKeyListener false
                    }
                    var i = abas.indexOfChild(v) + passo
                    while (i in 0 until abas.childCount && abas.getChildAt(i).visibility != View.VISIBLE) i += passo
                    // Antes da primeira aba, o avatar do perfil.
                    if (i < 0) perfil.requestFocus() else abas.getChildAt(i)?.requestFocus()
                    true
                }
                setOnClickListener {
                    if (aba == Aba.INICIO && aoInicio != null) aoInicio() else ir(tela, aba, atual)
                }
            })
        }

        val relogio = TextView(tela).apply {
            setTextSize(android.util.TypedValue.COMPLEX_UNIT_DIP, 18f * k)
            setTextColor(ContextCompat.getColor(tela, R.color.text_primary))
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT).apply { if (emPe) topMargin = (8 * d).toInt() else marginStart = (12 * d).toInt() }
        }
        relogio.visibility = View.GONE
        barra.addView(relogio)
        val hora = SimpleDateFormat("HH:mm", Locale("pt", "BR"))
        val handler = Handler(Looper.getMainLooper())
        val tique = object : Runnable {
            override fun run() {
                relogio.text = hora.format(Date())
                if (relogio.isAttachedToWindow || !tela.isFinishing) handler.postDelayed(this, 20_000)
            }
        }
        barra.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) { handler.post(tique) }
            override fun onViewDetachedFromWindow(v: View) { handler.removeCallbacks(tique) }
        })
        return barra
    }

    /** Foca a aba da tela atual (ou a primeira): é para onde VOLTAR leva na inicial. */
    fun focar(barra: View?, aba: Aba) {
        val abas = barra?.findViewById<LinearLayout>(R.id.menuGlobalAbas) ?: return
        (abas.findViewWithTag<View>(aba) ?: abas.getChildAt(0))?.requestFocus()
    }

    /** A beirada em que o menu está: "topo" (a de sempre), "baixo", "esquerda" ou "direita". */
    fun beirada(c: android.content.Context): String = br.com.saimo.tv.tema.LugarDoMenu.de(c)?.beirada ?: "topo"

    /**
     * Da ponta do conteúdo para o menu do lado: foca a aba mais próxima de [de].
     * false se o menu não está para onde a seta [codigo] aponta.
     */
    fun irDaPonta(de: View, codigo: Int): Boolean {
        val lado = when (codigo) {
            android.view.KeyEvent.KEYCODE_DPAD_LEFT -> "esquerda"
            android.view.KeyEvent.KEYCODE_DPAD_RIGHT -> "direita"
            else -> return false
        }
        val abas = de.rootView.findViewById<LinearLayout>(R.id.menuGlobalAbas) ?: return false
        if (!abas.isShown || beirada(de.context) != lado) return false
        val p = IntArray(2)
        de.getLocationOnScreen(p); val meio = p[1] + de.height / 2
        return (0 until abas.childCount).map { abas.getChildAt(it) }.filter { it.visibility == View.VISIBLE }
            .minByOrNull { it.getLocationOnScreen(p); kotlin.math.abs(p[1] + it.height / 2 - meio) }?.requestFocus() == true
    }

    fun temFoco(barra: View?) = barra?.hasFocus() == true

    /** Mostra ou esconde o Extras conforme o código: o menu já montado não se refaz sozinho. */
    fun atualizar(barra: View?) {
        val abas = barra?.findViewById<LinearLayout>(R.id.menuGlobalAbas) ?: return
        abas.findViewWithTag<View>(Aba.EXTRAS)?.visibility = if (Unlock.unlocked) View.VISIBLE else View.GONE
        abas.findViewWithTag<View>(Aba.EVENTOS)?.visibility = if (OnDemandFiltro.eventosVisiveis(abas.context)) View.VISIBLE else View.GONE
        // Nome ou avatar do perfil pode ter mudado na tela de perfis.
        (barra?.findViewWithTag<View>(Aba.PERFIL) as? ImageView)?.let { mostrarPerfil(it) }
    }

    private fun mostrarPerfil(v: ImageView) {
        val perfil = Perfis.ativo()
        v.contentDescription = "Perfil ${perfil.nome}. Trocar de perfil"
        val lado = (28 * v.resources.displayMetrics.density).toInt()
        val av = PerfisActivity.avatarDrawable(v.context, perfil, lado)
        if (av != null) v.setImageDrawable(av) else v.setImageResource(R.mipmap.ic_launcher)
    }

    fun ir(tela: Activity, aba: Aba, atual: Aba) {
        if (aba == atual) return
        val inicio = Intent(tela, EscolhaActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        val destino: Intent? = when (aba) {
            Aba.INICIO, Aba.NENHUMA -> null
            Aba.AO_VIVO -> Intent(tela, MainActivity::class.java)
            Aba.EVENTOS -> Intent(tela, EventosActivity::class.java)
            Aba.ON_DEMAND -> Intent(tela, OnDemandActivity::class.java)
            Aba.FAVORITOS -> GradeActivity.intent(tela, GradeActivity.FAVORITOS)
            Aba.RADIOS -> Intent(tela, RadiosActivity::class.java)
            Aba.EXTRAS -> GradeActivity.intent(tela, GradeActivity.EXTRAS)
            Aba.BUSCAR -> Intent(tela, BuscaActivity::class.java)
            Aba.AJUSTES -> Intent(tela, AjustesActivity::class.java)
            Aba.APOIE -> Intent(tela, DoacaoActivity::class.java)
            Aba.PERFIL -> Intent(tela, PerfisActivity::class.java)
        }
        // Perfis abre por cima da tela atual: VOLTAR devolve a ela.
        if (aba == Aba.PERFIL && destino != null) { tela.startActivity(destino); return }
        if (destino == null) tela.startActivity(inicio)
        else tela.startActivities(arrayOf(inicio, destino))
        tela.overridePendingTransition(0, 0)
    }

    /**
     * A aba Apoie chama atenção: a cor corre pelo arco-íris (4 s por volta) e
     * a aba pulsa de leve. Com foco fica branca, como as outras. A animação só
     * roda enquanto a aba está na tela.
     */
    private fun apoieChamativo(aba: TextView, d: Float) {
        val pilula = android.graphics.drawable.GradientDrawable().apply { cornerRadius = 100 * d }
        val foco = android.graphics.drawable.GradientDrawable().apply { cornerRadius = 100 * d; setColor(0xFFFFFFFF.toInt()) }
        aba.background = android.graphics.drawable.StateListDrawable().apply {
            addState(intArrayOf(android.R.attr.state_focused), foco)
            addState(intArrayOf(), pilula)
        }
        val hsv = floatArrayOf(0f, 0.72f, 0.95f)
        val animador = android.animation.ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 4000
            repeatCount = android.animation.ValueAnimator.INFINITE
            interpolator = android.view.animation.LinearInterpolator()
            addUpdateListener {
                val t = it.animatedValue as Float
                hsv[0] = (330f + 360f * t) % 360f
                val a = android.graphics.Color.HSVToColor(hsv)
                hsv[0] = (hsv[0] + 50f) % 360f
                val b = android.graphics.Color.HSVToColor(hsv)
                pilula.colors = intArrayOf(a, b)
                pilula.orientation = android.graphics.drawable.GradientDrawable.Orientation.LEFT_RIGHT
                if (!aba.isFocused) {
                    val pulso = 1f + 0.05f * kotlin.math.sin(t * 2.0 * Math.PI * 2.5).toFloat()
                    aba.scaleX = pulso
                    aba.scaleY = pulso
                }
            }
        }
        aba.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) { animador.start() }
            override fun onViewDetachedFromWindow(v: View) { animador.cancel(); v.scaleX = 1f; v.scaleY = 1f }
        })
        if (aba.isAttachedToWindow) animador.start()
    }
}

/**
 * Tela com o menu do topo e a imagem de fundo do app.
 *
 * Quem herda daqui chama `setContentView(layout)` como sempre: o menu entra
 * em cima do layout, sem nenhum XML repetido.
 */
@UnstableApi
abstract class TelaComMenu : AppCompatActivity() {

    override fun attachBaseContext(base: android.content.Context) {
        super.attachBaseContext(TamanhoDaTela.envolver(base))
    }


    protected open val aba: Aba = Aba.NENHUMA
    protected open fun aoFocarMenu() {}
    protected open val aoMenuInicio: (() -> Unit)? = null
    protected var barraMenu: View? = null
        private set
    private var vazioView: View? = null
    private var conteudoView: View? = null

    /**
     * Estado vazio da tela: [mensagem] em cima do conteúdo e um botão que abre
     * o diálogo de endereços. Sem dado nenhum, a tela continua navegável (o
     * menu do topo segue alcançável com a seta para cima).
     */
    protected fun mostrarVazio(mensagem: String) {
        val v = vazioView ?: return
        v.findViewById<TextView>(R.id.vazioTexto).text = mensagem
        if (v.visibility != View.VISIBLE) v.visibility = View.VISIBLE
        // O conteúdo (listas vazias, mas focáveis) por baixo não toma mais o
        // foco: antes a seta para baixo parava nele e o controle não chegava
        // aos botões de adicionar lista.
        (conteudoView as? ViewGroup)?.descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS
        // O foco vai para o primeiro botão (a lista de baixo, vazia, o toma
        // quando a tela abre): sem isto o controle remoto não alcança nada.
        focarBotaoDoVazio()
        v.postDelayed({ focarBotaoDoVazio() }, 300)
    }

    protected fun vazioVisivel(): Boolean = vazioView?.visibility == View.VISIBLE

    /** Leva o foco ao primeiro botão do estado vazio, se ele está na tela. */
    protected fun focarBotaoDoVazio() {
        val v = vazioView ?: return
        if (v.visibility == View.VISIBLE && !v.hasFocus()) v.findViewById<View>(R.id.vazioBotao).requestFocus()
    }

    protected fun esconderVazio() {
        val v = vazioView ?: return
        if (v.visibility == View.VISIBLE) {
            v.visibility = View.GONE
        }
        (conteudoView as? ViewGroup)?.descendantFocusability = ViewGroup.FOCUS_AFTER_DESCENDANTS
    }

    /** Abre "Endereço das listas"; depois de salvar, a tela se refaz. */
    protected fun pedirEnderecos() {
        ListasDialogo.mostrar(this) { aoMudarListas() }
    }

    /** Tela vazia: adicionar uma lista M3U ou com usuário e senha. */
    protected fun pedirLista() {
        MinhasListasTela.adicionarPorLink(this) { aoMudarListas() }
    }

    /** Os endereços mudaram e os dados já foram pedidos de novo. */
    protected open fun aoMudarListas() { if (!isFinishing && !isDestroyed) recreate() }

    /**
     * Foca o que `achar` devolver assim que existir — listas desenham um quadro
     * depois de receberem os dados, e um único `post` às vezes chega cedo.
     */
    protected fun focarQuandoPronto(tentativas: Int = 20, achar: () -> View?) {
        val alvo = achar()
        if (alvo?.requestFocus() == true) return
        if (tentativas > 0) window.decorView.postDelayed({ focarQuandoPronto(tentativas - 1, achar) }, 60)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(0xFF17181C.toInt()))
        menuAoVoltar()
    }

    /** Menu lateral próprio da tela (a inicial da TV); nulo usa o menu global. */
    protected open fun criarMenuLateral(): View? = null

    /**
     * Voltar mostra o menu antes de sair. Registrado aqui, antes dos das telas,
     * ele só age quando não há teclado, filtro ou grupo para fechar.
     */
    private fun menuAoVoltar() {
        if (BuildConfig.FLAVOR == "celular" || this is EscolhaActivity) return
        onBackPressedDispatcher.addCallback(this, object : androidx.activity.OnBackPressedCallback(true) {
            override fun handleOnBackPressed() = MenuRapido.mostrar(this@TelaComMenu) { finish() }
        })
    }

    /** O título do cabeçalho no celular (nulo: só o voltar; o layout já traz o título). */
    protected open val tituloNoCelular: String? = null

    /**
     * O cabeçalho das telas da TV Box no app de celular: voltar à esquerda e o
     * título (quando a tela não tem o dela). Respeita a barra de status.
     */
    private fun cabecalhoDoCelular(raiz: View): View {
        val d = resources.displayMetrics.density
        fun px(v: Int) = (v * d).toInt()
        val barra = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = android.view.Gravity.CENTER_VERTICAL
            setPadding(px(10), px(6), px(16), px(6))
        }
        barra.addView(android.widget.ImageView(this).apply {
            setImageResource(R.drawable.ic_arrow_back)
            imageTintList = android.content.res.ColorStateList.valueOf(android.graphics.Color.WHITE)
            contentDescription = getString(R.string.player_voltar)
            val p = px(9); setPadding(p, p, p, p)
            background = android.graphics.drawable.GradientDrawable().apply {
                shape = android.graphics.drawable.GradientDrawable.OVAL; setColor(0x26FFFFFF)
            }
            setOnClickListener { onBackPressedDispatcher.onBackPressed() }
        }, LinearLayout.LayoutParams(px(40), px(40)))
        tituloNoCelular?.let { t ->
            barra.addView(TextView(this).apply {
                text = t; textSize = 20f; setTextColor(android.graphics.Color.WHITE)
                typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL)
                setPadding(px(12), 0, 0, 0); maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END
            })
        }
        androidx.core.view.ViewCompat.setOnApplyWindowInsetsListener(raiz) { v, insets ->
            val b = insets.getInsets(androidx.core.view.WindowInsetsCompat.Type.systemBars())
            v.setPadding(b.left, b.top, b.right, b.bottom); insets
        }
        return barra
    }

    override fun onResume() {
        super.onResume()
        MenuGlobal.atualizar(barraMenu)
    }

    override fun setContentView(layoutResID: Int) {
        // Recorta cada parte no próprio espaço: a imagem larga da ficha, sem
        // isso, desenhava por cima do menu.
        val raiz = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val celular = BuildConfig.FLAVOR == "celular"
        // No celular, no lugar do menu de TV: um cabeçalho com voltar (e as barras do sistema respeitadas).
        val lateral = if (celular) null else criarMenuLateral()
        if (lateral != null) raiz.orientation = LinearLayout.HORIZONTAL
        val barra = if (celular) cabecalhoDoCelular(raiz) else lateral ?: MenuGlobal.criar(this, aba, { aoFocarMenu() }, aoMenuInicio)
        barraMenu = if (celular) null else barra
        val lugar = if (celular || lateral != null) null else br.com.saimo.tv.tema.LugarDoMenu.de(this)
        if (lugar == null) raiz.addView(barra)
        // O conteúdo e, por cima, o estado vazio (escondido até alguém pedir).
        val moldura = android.widget.FrameLayout(this)
        val conteudo = layoutInflater.inflate(layoutResID, moldura, false)
        moldura.addView(conteudo)
        conteudoView = conteudo
        val vazio = layoutInflater.inflate(R.layout.estado_vazio, moldura, false)
        moldura.addView(vazio)
        vazioView = vazio
        vazio.findViewById<TextView>(R.id.vazioBotao).apply {
            Icones.inicio(this, R.drawable.ic_link)
            setOnClickListener { pedirLista() }
        }
        vazio.findViewById<TextView>(R.id.vazioBotaoSaimo).apply {
            Icones.inicio(this, R.drawable.ic_settings)
            setOnClickListener { pedirEnderecos() }
        }
        vazio.findViewById<TextView>(R.id.vazioBotaoAddons)?.apply {
            Icones.inicio(this, R.drawable.ic_list)
            setOnClickListener { AddonsTela.abrir(this@TelaComMenu) }
        }
        if (lateral != null) raiz.addView(moldura, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 0.78f))
        else if (lugar == null) raiz.addView(moldura, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        else lugar.montar(raiz, barra, moldura)
        // Menu do tema numa beirada: a imagem do título em foco (e a da ficha) cobre a tela
        // inteira, por trás dele, sem emenda entre o menu e o resto.
        val deTras = if (lugar == null) null
        else conteudo.findViewById<View>(R.id.inicioFundoGrupo) ?: conteudo.findViewById(R.id.fichaFundoGrupo)
        if (deTras == null) super.setContentView(raiz)
        else super.setContentView(android.widget.FrameLayout(this).apply {
            (deTras.parent as ViewGroup).removeView(deTras)
            val cheio = ViewGroup.LayoutParams.MATCH_PARENT
            addView(deTras, android.widget.FrameLayout.LayoutParams(cheio, cheio))
            addView(raiz, android.widget.FrameLayout.LayoutParams(cheio, cheio))
        })
        if (celular) return
        // O sistema dá o primeiro foco ao primeiro focável da tela — que seria
        // a aba "Início". Enquanto o conteúdo não pega o foco, o menu fica de
        // fora; depois (ou em dois segundos, se o conteúdo não tiver nada), a
        // seta para cima chega nele normalmente.
        val abas = barra.findViewById<ViewGroup>(R.id.menuGlobalAbas)
        abas.descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS
        val liberar = Runnable { abas.descendantFocusability = ViewGroup.FOCUS_AFTER_DESCENDANTS }
        raiz.viewTreeObserver.addOnGlobalFocusChangeListener { _, novo ->
            if (novo != null && abas.descendantFocusability == ViewGroup.FOCUS_BLOCK_DESCENDANTS) liberar.run()
        }
        raiz.postDelayed(liberar, 2_000)
    }
}
