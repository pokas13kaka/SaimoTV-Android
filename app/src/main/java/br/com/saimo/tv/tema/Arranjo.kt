package br.com.saimo.tv.tema

import android.app.Activity
import android.content.Context
import android.graphics.Color
import android.graphics.Outline
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.graphics.drawable.StateListDrawable
import android.media.AudioAttributes
import android.media.SoundPool
import android.os.Build
import android.util.TypedValue
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.view.animation.AlphaAnimation
import android.view.animation.Animation
import android.view.animation.AnimationSet
import android.view.animation.LayoutAnimationController
import android.view.animation.TranslateAnimation
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import br.com.saimo.tv.Aba
import br.com.saimo.tv.R

/**
 * A parte do tema que mexe na organização das telas: menu (ordem, o que
 * aparece, ícones), capas em cartões ou lista (formato, tamanho, título),
 * material de vidro e a entrada animada. Tudo o que um tema pede aqui é
 * reaplicável: roda a cada layout sem acumular efeito.
 */
internal object Arranjo {

    private val ABA_PARA_SECAO = mapOf(
        Aba.BUSCAR to "busca", Aba.INICIO to "inicio", Aba.AO_VIVO to "aoVivo", Aba.EVENTOS to "eventos",
        Aba.ON_DEMAND to "filmes", Aba.FAVORITOS to "favoritos", Aba.RADIOS to "radios",
    )
    private val CHAVE_ICONE = mapOf(
        Aba.BUSCAR to "menu.busca", Aba.INICIO to "menu.inicio", Aba.AO_VIVO to "menu.aoVivo", Aba.EVENTOS to "menu.eventos",
        Aba.ON_DEMAND to "menu.filmes", Aba.FAVORITOS to "menu.favoritos", Aba.RADIOS to "menu.radios", Aba.AJUSTES to "menu.ajustes",
    )

    // ---------------------------------------------------------------- menu

    fun menu(c: Context, r: TemaResolvido, abas: LinearLayout) {
        val menu = r.layout["menu"].obj().orEmpty()
        val ocultar = menu["ocultar"].lista().orEmpty().filterIsInstance<String>().toSet()
        // Esconder vale a cada passada: a tela religa abas (Extras, Eventos) por conta própria.
        for (i in 0 until abas.childCount) {
            val v = abas.getChildAt(i)
            if (ABA_PARA_SECAO[v.tag] in ocultar && v.visibility != View.GONE) v.visibility = View.GONE
        }
        if (abas.getTag(R.id.temaArranjo) === r) return
        abas.setTag(R.id.temaArranjo, r)
        val estilo = menu["estilo"] as? String
        val d = c.resources.displayMetrics.density
        for (i in 0 until abas.childCount) {
            val v = abas.getChildAt(i) as? TextView ?: continue
            val aba = v.tag as? Aba ?: continue
            icone(c, r, CHAVE_ICONE[aba])?.let { desenho ->
                val lado = (20 * d).toInt()
                desenho.setBounds(0, 0, lado, lado)
                // Acompanha a cor do texto, para não sumir na aba focada.
                if (r.icones[CHAVE_ICONE[aba]].obj()?.get("colorido") != true) desenho.mutate().setTintList(v.textColors)
                v.setCompoundDrawablesRelative(desenho, null, null, null)
                v.compoundDrawablePadding = (6 * d).toInt()
            }
            if (aba != Aba.AJUSTES && estilo == "texto") v.setCompoundDrawablesRelative(null, null, null, null)
            if (aba != Aba.AJUSTES && estilo == "icones" && v.compoundDrawablesRelative[0] != null) {
                v.contentDescription = v.text
                v.setTextSize(TypedValue.COMPLEX_UNIT_PX, 0f)
                v.compoundDrawablePadding = 0
            }
        }
        // Ordem pedida: as seções listadas vêm primeiro; Apoie e Ajustes ficam no fim.
        val ordem = menu["ordem"].lista()?.filterIsInstance<String>().orEmpty()
        if (ordem.isNotEmpty()) {
            val atuais = (0 until abas.childCount).map { abas.getChildAt(it) }
            val novas = atuais.sortedBy { v ->
                val aba = v.tag as? Aba
                if (aba == Aba.APOIE) 998 else if (aba == Aba.AJUSTES) 999
                else ordem.indexOf(ABA_PARA_SECAO[aba]).takeIf { it >= 0 } ?: (500 + atuais.indexOf(v))
            }
            if (novas != atuais) {
                val focado = abas.focusedChild
                abas.removeAllViews(); novas.forEach { abas.addView(it) }
                focado?.requestFocus()
            }
        }
    }

    /** Ícone do tema para [chave]: PNG próprio ou um ícone Material que vem no app. */
    private fun icone(c: Context, r: TemaResolvido, chave: String?): Drawable? {
        val v = r.icones[chave ?: return null] ?: return null
        val arquivo = (v as? String)?.takeIf { it.startsWith("icones/") } ?: v.obj()?.get("arquivo") as? String
        if (arquivo != null) {
            val bmp = Temas.bitmap(c, arquivo) ?: return null
            return BitmapDrawable(c.resources, bmp).apply {
                if (v.obj()?.get("colorido") != true) r.argb("texto")?.let { setTint(it) }
            }
        }
        val nome = (v as? String)?.removePrefix("material:") ?: v.obj()?.get("material") as? String ?: return null
        @Suppress("DiscouragedApi")
        val id = c.resources.getIdentifier("ic_$nome", "drawable", c.packageName)
        if (id == 0) return null
        val cor = (v.obj()?.get("cor") as? String)?.let { Cores.hex8(it) }?.let { Cores.argb(it) } ?: r.argb("texto")
        return c.getDrawable(id)?.mutate()?.apply { cor?.let { setTint(it) } }
    }

    // ---------------------------------------------------------------- capas

    fun secaoDe(a: Activity): String = when (a.javaClass.simpleName) {
        "BuscaActivity" -> "busca"
        "RadiosActivity", "CelularRadioActivity" -> "radios"
        "EventosActivity", "CelularEventosActivity" -> "eventos"
        "MainActivity" -> "aoVivo"
        else -> "filmes"
    }

    private fun padrao(s: Map<String, Any?>) = s["modo"] == "cartoes" && (s["formato"] ?: "poster") == "poster" &&
        (s["tamanho"] ?: "medio") == "medio" && s["mostrarTitulo"] == null && s["colunas"] == null && s["cantos"] == null

    /** Um cartão de capa (item_capa): formato, tamanho, lista e título. */
    fun capa(r: TemaResolvido, secao: String, item: LinearLayout) {
        val s = r.layout["secoes"].obj()?.get(secao).obj() ?: return
        if (item.getTag(R.id.temaArranjo) === r) return
        item.setTag(R.id.temaArranjo, r)
        material(r, "cartoes", item)
        if (padrao(s)) return
        // Formato e lista valem para a capa de título (pôster de 190 dp); os
        // cartões de canal, evento e filtro têm desenho próprio.
        val altura = item.getChildAt(0)?.layoutParams?.height ?: 0
        if (item.childCount != 2 || kotlin.math.abs(altura - 190 * item.resources.displayMetrics.density) > 2) return
        val d = item.resources.displayMetrics.density
        fun dp(v: Float) = (v * d).toInt()
        val moldura = item.getChildAt(0) as? FrameLayout ?: return
        val nome = item.findViewById<TextView>(R.id.capaNome) ?: return
        val modo = s["modo"] as? String
        val k = when (s["tamanho"]) { "pequeno" -> 0.75f; "grande" -> 1.3f; else -> 1f }
        val (w, h) = when (s["formato"]) {
            "paisagem" -> 220f * k to 124f * k
            "quadrado", "circulo" -> 136f * k to 136f * k
            else -> 136f * k to 190f * k
        }
        val lp = item.layoutParams ?: return
        if (modo == "lista" || modo == "compacto") {
            item.orientation = LinearLayout.HORIZONTAL
            item.gravity = android.view.Gravity.CENTER_VERTICAL
            lp.width = if (item.parent is RecyclerView && (item.parent as RecyclerView).layoutManager is GridLayoutManager)
                ViewGroup.LayoutParams.MATCH_PARENT else dp(320f)
            moldura.layoutParams = LinearLayout.LayoutParams(dp(56f), dp(80f))
            moldura.visibility = if (modo == "compacto") View.GONE else View.VISIBLE
            nome.layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = dp(12f) }
            nome.minLines = 1
        } else {
            lp.width = dp(w)
            moldura.layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(h))
        }
        item.layoutParams = lp
        val cantos = (s["cantos"] as? Double)?.toFloat()
        if (s["formato"] == "circulo" || cantos != null) {
            moldura.outlineProvider = object : ViewOutlineProvider() {
                override fun getOutline(v: View, o: Outline) {
                    if (s["formato"] == "circulo") o.setOval(0, 0, v.width, v.height)
                    else o.setRoundRect(0, 0, v.width, v.height, (cantos ?: 0f) * d)
                }
            }
            moldura.clipToOutline = true
        }
        when (s["mostrarTitulo"]) {
            "nunca" -> nome.visibility = View.GONE
            "ao-focar" -> {
                nome.alpha = if (item.isFocused) 1f else 0f
                val antes = item.onFocusChangeListener
                item.setOnFocusChangeListener { v, f -> antes?.onFocusChange(v, f); nome.alpha = if (f) 1f else 0f }
            }
        }
    }

    /** Grade do catálogo: colunas pedidas, ou uma só no modo lista. */
    fun grade(r: TemaResolvido, secao: String, lista: RecyclerView) {
        val s = r.layout["secoes"].obj()?.get(secao).obj() ?: return
        val g = lista.layoutManager as? GridLayoutManager ?: return
        if (padrao(s)) return
        val quantas = when {
            s["modo"] == "lista" -> 1
            s["modo"] == "compacto" -> 2
            s["colunas"] != null -> (s["colunas"] as Double).toInt()
            s["formato"] == "paisagem" -> maxOf(2, lista.width / (240 * lista.resources.displayMetrics.density).toInt())
            s["tamanho"] == "grande" -> 4
            s["tamanho"] == "pequeno" -> 8
            else -> return
        }
        if (quantas in 1..10 && g.spanCount != quantas) g.spanCount = quantas
    }

    // ---------------------------------------------------------------- vidro

    /** Troca o fundo de [v] pelo material do tema (vidro, fosco, metal, transparente). */
    fun material(r: TemaResolvido, alvo: String, v: View) {
        val m = r.materiais[alvo] ?: return
        if (m.tipo == "liso") return
        val d = v.resources.displayMetrics.density
        val cantos = ((r.layout["formaPadrao"].obj()?.get("cantos") as? Double) ?: 12.0).toFloat() * d
        fun forma(focado: Boolean): Drawable {
            val tom = Cores.argb(m.tom)
            val corpo = GradientDrawable().apply {
                cornerRadius = cantos
                when (m.tipo) {
                    "transparente" -> setColor(Color.TRANSPARENT)
                    "metal" -> { orientation = GradientDrawable.Orientation.TL_BR; colors = intArrayOf(0x40FFFFFF, tom, 0x14000000, 0x30FFFFFF) }
                    else -> setColor(tom)
                }
                if (m.tipo != "transparente") setStroke((1 * d).toInt().coerceAtLeast(1), Color.argb((m.brilhoBorda * 150).toInt(), 255, 255, 255))
                if (focado) setStroke((3 * d).toInt(), r.argb("foco") ?: Color.WHITE)
            }
            if (m.tipo != "vidroLiquido" || m.reflexo == "nenhum") return corpo
            // Reflexo do vidro: luz vinda de cima.
            val luz = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(Color.argb(if (m.reflexo == "forte") 90 else 45, 255, 255, 255), 0x00FFFFFF, 0x00FFFFFF)).apply { cornerRadius = cantos }
            return LayerDrawable(arrayOf(corpo, luz))
        }
        val margem = v.paddingLeft to v.paddingTop
        val direita = v.paddingRight; val baixo = v.paddingBottom
        v.background = StateListDrawable().apply {
            addState(intArrayOf(android.R.attr.state_focused), forma(true))
            addState(intArrayOf(), forma(false))
        }
        v.setPadding(margem.first, margem.second, direita, baixo)
    }

    // ---------------------------------------------------------------- entrada

    fun entrada(r: TemaResolvido, lista: RecyclerView) {
        val tipo = r.animacoes["entradaCartoes"] as? String ?: "nenhuma"
        if (tipo == "nenhuma" || lista.layoutAnimation != null) return
        val vel = (r.animacoes["velocidade"] as? Double ?: 1.0).toFloat()
        if (vel <= 0f) return
        val ms = (260 / vel).toLong()
        val anim = AnimationSet(true).apply {
            addAnimation(AlphaAnimation(0f, 1f))
            if (tipo == "subir" || tipo == "cascata") addAnimation(TranslateAnimation(Animation.RELATIVE_TO_SELF, 0f,
                Animation.RELATIVE_TO_SELF, 0f, Animation.RELATIVE_TO_SELF, 0.25f, Animation.RELATIVE_TO_SELF, 0f))
            duration = ms
        }
        lista.layoutAnimation = LayoutAnimationController(anim, if (tipo == "cascata") 0.25f else 0f)
        lista.scheduleLayoutAnimation()
    }

    // ---------------------------------------------------------------- sons

    private var piscina: SoundPool? = null
    private val sons = HashMap<String, Int>()
    private var doTema = ""

    /** Toca o som [nome] (foco, clique, voltar) do tema, se ele tiver. */
    fun som(c: Context, r: TemaResolvido?, nome: String) {
        if (r == null || r.tela == "player") return
        val caminho = r.sons[nome] as? String ?: return
        if (doTema != r.id + r.versao) {
            piscina?.release(); sons.clear(); doTema = r.id + r.versao
            piscina = SoundPool.Builder().setMaxStreams(3).setAudioAttributes(
                AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION).build()).build()
        }
        val p = piscina ?: return
        val volume = (r.sons["volume"] as? Double ?: 0.5).toFloat()
        val id = sons[caminho]
        if (id != null) { p.play(id, volume, volume, 1, 0, 1f); return }
        val arquivo = Temas.arquivo(c, caminho) ?: return
        p.setOnLoadCompleteListener { pool, amostra, estado -> if (estado == 0) pool.play(amostra, volume, volume, 1, 0, 1f) }
        sons[caminho] = p.load(arquivo.path, 1)
    }

    // ---------------------------------------------------------------- transição

    fun transicao(a: Activity, r: TemaResolvido) {
        val tipo = r.animacoes["transicaoTela"] as? String ?: return
        val (entra, sai) = when (tipo) {
            "nenhuma" -> 0 to 0
            "deslizar" -> android.R.anim.slide_in_left to android.R.anim.fade_out
            "zoom", "vidro" -> R.anim.tema_zoom_entra to android.R.anim.fade_out
            else -> android.R.anim.fade_in to android.R.anim.fade_out
        }
        if (Build.VERSION.SDK_INT >= 34) a.overrideActivityTransition(Activity.OVERRIDE_TRANSITION_OPEN, entra, sai)
        else @Suppress("DEPRECATION") a.overridePendingTransition(entra, sai)
    }
}
