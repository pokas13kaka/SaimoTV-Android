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
import androidx.core.view.doOnNextLayout
import br.com.saimo.tv.Aba
import br.com.saimo.tv.Cartoes
import br.com.saimo.tv.Fundos
import br.com.saimo.tv.R

/**
 * A parte do tema que mexe na organização das telas: menu (ordem, o que
 * aparece, ícones), capas em cartões ou lista (formato, tamanho, título),
 * material de vidro e a entrada animada. Tudo o que um tema pede aqui é
 * reaplicável: roda a cada layout sem acumular efeito.
 */
object Arranjo {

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
        // Fonte larga ou nomes compridos do tema: a letra diminui até as abas caberem na barra.
        if (abas.orientation == LinearLayout.HORIZONTAL) abas.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
            val cabe = (abas.parent as? View)?.let { it.width - it.paddingLeft - it.paddingRight } ?: 0
            val minimo = 11 * c.resources.displayMetrics.density
            val textos = (0 until abas.childCount).mapNotNull { abas.getChildAt(it) as? TextView }.filter { it.textSize > minimo }
            if (cabe > 0 && abas.width > cabe && textos.isNotEmpty()) {
                val k = (cabe.toFloat() / abas.width).coerceIn(0.8f, 0.98f)
                abas.post { textos.forEach { it.setTextSize(TypedValue.COMPLEX_UNIT_PX, (it.textSize * k).coerceAtLeast(minimo)) } }
            }
        }
        val estilo = abas.getTag(R.id.temaEstiloDoMenu) as? String ?: menu["estilo"] as? String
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

    /** Ícone de menu do tema (celular) e se ele já vem colorido; null = o do app. */
    fun iconeDoMenu(c: Context, chave: String): Pair<Drawable, Boolean>? {
        val r = Temas.resolvido(c, "inicio") ?: return null
        return icone(c, r, chave)?.let { it to (r.icones[chave].obj()?.get("colorido") == true) }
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

    fun secaoDe(a: Activity, r: TemaResolvido): String {
        // Início e Favoritos seguem Filmes quando o tema não fala deles.
        fun ou(nome: String) = if (r.medida(nome) != null) nome else "filmes"
        return when (a.javaClass.simpleName) {
            "BuscaActivity" -> "busca"
            "RadiosActivity", "CelularRadioActivity" -> "radios"
            "EventosActivity", "CelularEventosActivity" -> "eventos"
            "MainActivity" -> "aoVivo"
            "EscolhaActivity" -> ou("inicio")
            "GradeActivity" -> if (a.intent?.extras?.getString("grade.tipo") == "favoritos") ou("favoritos") else "filmes"
            else -> "filmes"
        }
    }

    private fun Map<String, Any?>.d(k: String) = this[k].num()

    /** Um cartão de capa (item_capa) ou de canal (item_cartao_largo): forma, tamanho, caixa e título do tema. */
    fun capa(r: TemaResolvido, secao: String, item: LinearLayout) {
        if (item.getTag(R.id.temaArranjo) === r) return
        val moldura = item.getChildAt(0) as? FrameLayout ?: return
        val nome = item.findViewById<TextView>(R.id.capaNome) ?: return
        val d = item.resources.displayMetrics.density
        val lista = item.parent as? RecyclerView
        val emGrade = lista?.layoutManager as? GridLayoutManager
        val altura = moldura.layoutParams?.height ?: 0
        fun alturaDe(v: Float) = kotlin.math.abs(altura - v * d) <= 2
        item.setTag(R.id.temaArranjo, r)
        material(r, "cartoes", item)
        // Só a capa de título e o cartão de canal: evento, filtro e categoria têm desenho próprio.
        val deCanal = item.findViewById<View>(R.id.capaSub) != null && alturaDe(140f)
        if (!deCanal && !(item.childCount == 2 && (alturaDe(190f) || emGrade != null))) return
        val s = r.layout["secoes"].obj()?.get(if (deCanal) "aoVivo" else secao).obj() ?: return
        fun dp(v: Double) = (v * d).toInt()
        val modo = s["modo"] as? String
        val lp = item.layoutParams as? ViewGroup.MarginLayoutParams ?: return
        if (!deCanal && (modo == "lista" || modo == "compacto")) {
            item.orientation = LinearLayout.HORIZONTAL
            item.gravity = android.view.Gravity.CENTER_VERTICAL
            lp.width = if (emGrade != null) ViewGroup.LayoutParams.MATCH_PARENT else dp(320.0)
            moldura.layoutParams = LinearLayout.LayoutParams(dp(56.0), dp(80.0))
            moldura.visibility = if (modo == "compacto") View.GONE else View.VISIBLE
            nome.layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = dp(12.0) }
            nome.minLines = 1
            item.layoutParams = lp
            return
        }
        val m = s["medida"].obj()?.takeIf { it["personalizada"] == true } ?: return
        val cartao = m["cartao"].obj().orEmpty()
        val folga = dp(6 + (cartao.d("preenchimento") ?: 0.0))
        val margemH = m.d("espacoH")?.let { dp(it / 2) } ?: lp.leftMargin
        val margemV = m.d("espacoV")?.let { dp(it / 2) } ?: lp.topMargin
        lp.setMargins(margemH, margemV, margemH, margemV)
        lp.marginStart = margemH; lp.marginEnd = margemH
        // Na grade quem manda é a coluna; na fileira, a largura pedida (a capa de sempre tem 124 de imagem, o canal 252).
        val largura = if (emGrade != null && lista.width > 0) (lista.width - lista.paddingLeft - lista.paddingRight) / emGrade.spanCount - margemH * 2 - folga * 2
        else dp((if (deCanal) 156.0 else 124.0) * (m.d("fator") ?: 1.0))
        lp.width = largura + folga * 2
        item.setPadding(folga, folga, folga, folga)
        moldura.layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, (largura / (m.d("razao") ?: 0.667)).toInt())
        // A capa já tinha sido pedida na medida em pé: pede de novo, agora deitada (ver Fundos).
        if (!deCanal && (m.d("razao") ?: 0.667) >= Fundos.DEITADO) {
            val imagem = item.findViewById<ImageView>(R.id.capaImagem); val letra = item.findViewById<TextView>(R.id.capaInicial)
            if (imagem != null && letra != null) moldura.doOnNextLayout {
                moldura.post { (imagem.getTag(R.id.capaEndereco) as? String)?.let { Cartoes.carregar(imagem, letra, it) } }
            }
        }
        val cantos = m.d("cantos")
        if (m["circulo"] == true || cantos != null) {
            val raio = ((cantos ?: 0.0) * d).toFloat()
            val redondo = m["circulo"] == true
            moldura.outlineProvider = object : ViewOutlineProvider() {
                override fun getOutline(v: View, o: Outline) {
                    if (redondo) o.setOval(0, 0, v.width, v.height) else o.setRoundRect(0, 0, v.width, v.height, raio)
                }
            }
            moldura.clipToOutline = true
        }
        caixa(r, cartao, ((cantos ?: 12.0) + (cartao.d("preenchimento") ?: 0.0)) * d, item)
        titulo(m, item, moldura, nome)
        item.layoutParams = lp
    }

    /** Uma capa do celular ([quadro] com a imagem, [textos] embaixo): mesma régua da TV, com a largura [baseDp] do app. */
    fun capaDoCelular(c: Context, canal: Boolean, item: LinearLayout, quadro: FrameLayout, textos: List<TextView>, baseDp: Float) {
        val r = Temas.resolvido(c, "inicio") ?: return
        val m = r.medida(if (canal) "aoVivo" else "filmes") ?: return
        val d = c.resources.displayMetrics.density
        val cartao = m["cartao"].obj().orEmpty()
        val folga = ((cartao.d("preenchimento") ?: 0.0) * d).toInt()
        // O canal parte de um cartão deitado (fator 1,618); a tela do celular limita a 90%.
        val largura = (baseDp * (m.d("fator") ?: 1.0) / (if (canal) 1.618 else 1.0) * d).toInt().coerceAtMost((c.resources.displayMetrics.widthPixels * 0.9).toInt())
        val lp = item.layoutParams as ViewGroup.MarginLayoutParams
        lp.width = largura + folga * 2
        m.d("espacoH")?.let { val e = (it / 2 * d).toInt(); lp.marginStart = e; lp.marginEnd = e }
        item.setPadding(folga, folga, folga, folga)
        quadro.layoutParams = LinearLayout.LayoutParams(largura, (largura / (m.d("razao") ?: 0.667)).toInt())
        val cantos = m.d("cantos")
        if (m["circulo"] == true || cantos != null) quadro.outlineProvider = object : ViewOutlineProvider() {
            override fun getOutline(v: View, o: Outline) {
                if (m["circulo"] == true) o.setOval(0, 0, v.width, v.height) else o.setRoundRect(0, 0, v.width, v.height, ((cantos ?: 0.0) * d).toFloat())
            }
        }
        caixa(r, cartao, ((cantos ?: 10.0) + (cartao.d("preenchimento") ?: 0.0)) * d, item)
        val lado = when (m["alinharTitulo"]) { "centro" -> android.view.Gravity.CENTER_HORIZONTAL; "fim" -> android.view.Gravity.END; else -> android.view.Gravity.START }
        textos.forEach { it.gravity = lado }
        when (m["titulo"]) {
            // No toque não há foco: "ao focar" fica sem título, como "nunca".
            "nunca", "ao-focar" -> textos.forEach { it.layoutParams.height = 0 }
            "sobre" -> {
                val nome = textos.first()
                item.removeView(nome); textos.drop(1).forEach { it.layoutParams.height = 0 }
                val p = (8 * d).toInt()
                nome.setPadding(p, p * 3, p, p); nome.setTextColor(Color.WHITE)
                nome.background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(0x00000000, 0xD9000000.toInt()))
                quadro.addView(nome, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, android.view.Gravity.BOTTOM))
            }
        }
        item.setTag(R.id.temaArranjo, r)
    }

    /** Canais do celular em cartões: quantas colunas (0 = lista, o de sempre). */
    fun canaisEmCartoes(r: TemaResolvido): Int {
        val s = r.layout["secoes"].obj()?.get("aoVivo").obj() ?: return 0
        if (s["modo"] != "cartoes") return 0
        return s["medida"].obj()?.d("colunas")?.toInt()?.takeIf { it > 0 }?.coerceAtMost(4) ?: 3
    }

    /** A linha de um canal vira cartão: logo em cima, nome embaixo e a estrela no canto do logo. */
    fun canalEmCartao(c: Context, linha: LinearLayout, logo: FrameLayout, textos: LinearLayout) {
        val r = Temas.resolvido(c, "inicio") ?: return
        val m = r.layout["secoes"].obj()?.get("aoVivo").obj()?.get("medida").obj() ?: return
        val d = c.resources.displayMetrics.density
        fun dp(v: Double) = (v * d).toInt()
        val cartao = m["cartao"].obj().orEmpty()
        val folga = dp(6 + (cartao.d("preenchimento") ?: 0.0))
        linha.orientation = LinearLayout.VERTICAL
        linha.setPadding(folga, folga, folga, folga)
        (linha.layoutParams as ViewGroup.MarginLayoutParams).let { lp ->
            val h = dp((m.d("espacoH") ?: 8.0) / 2); val v = dp((m.d("espacoV") ?: 8.0) / 2)
            lp.setMargins(h, v, h, v); lp.marginStart = h; lp.marginEnd = h
        }
        val razao = m.d("razao") ?: 1.778
        logo.layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(70.0))
        // A altura sai da largura da coluna, que só existe depois de medir.
        logo.addOnLayoutChangeListener { v, e, _, dir, _, _, _, _, _ ->
            val alvo = ((dir - e) / razao).toInt()
            if (alvo > 0 && v.layoutParams.height != alvo) v.post { v.layoutParams = v.layoutParams.apply { height = alvo } }
        }
        val cantos = m.d("cantos")
        if (m["circulo"] == true || cantos != null) {
            logo.outlineProvider = object : ViewOutlineProvider() {
                override fun getOutline(v: View, o: Outline) {
                    if (m["circulo"] == true) o.setOval(0, 0, v.width, v.height) else o.setRoundRect(0, 0, v.width, v.height, ((cantos ?: 0.0) * d).toFloat())
                }
            }
            logo.clipToOutline = true
        }
        textos.setPadding(0, dp(6.0), 0, 0)
        textos.layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        // Transmitir continua no toque longo e no player; a estrela vai para cima do logo.
        linha.findViewWithTag<View>("tv")?.layoutParams = LinearLayout.LayoutParams(0, 0)
        linha.findViewWithTag<View>("estrela")?.let { e ->
            linha.removeView(e)
            logo.addView(e, FrameLayout.LayoutParams(dp(38.0), dp(38.0), android.view.Gravity.TOP or android.view.Gravity.END))
        }
        if (m["titulo"] == "nunca") textos.layoutParams.height = 0
        caixa(r, cartao, ((cantos ?: 12.0) + (cartao.d("preenchimento") ?: 0.0)) * d, linha)
    }

    /** Fundo, borda e sombra do cartão; focado, a borda vira a de foco do tema. */
    private fun caixa(r: TemaResolvido, c: Map<String, Any?>, raio: Double, item: LinearLayout) {
        val d = item.resources.displayMetrics.density
        val fundo = c["fundo"]
        val largura = c["borda"].obj()?.d("largura") ?: 0.0
        val cor = (c["borda"].obj()?.get("cor") as? String)?.let { Cores.argb(it) } ?: Color.TRANSPARENT
        if (fundo != null || largura > 0) {
            fun forma(focado: Boolean) = GradientDrawable().apply {
                cornerRadius = raio.toFloat()
                when (fundo) {
                    is String -> setColor(Cores.argb(fundo))
                    is Gradiente -> { colors = fundo.cores.map { Cores.argb(it) }.toIntArray(); orientation = LugarDoMenu.orientacao(fundo.angulo) }
                }
                if (focado) setStroke((3 * d).toInt(), r.argb("foco") ?: Color.WHITE)
                else if (largura > 0) setStroke((largura * d).toInt().coerceAtLeast(1), cor)
            }
            val margens = intArrayOf(item.paddingLeft, item.paddingTop, item.paddingRight, item.paddingBottom)
            item.background = StateListDrawable().apply {
                addState(intArrayOf(android.R.attr.state_focused), forma(true)); addState(intArrayOf(), forma(false))
            }
            item.setPadding(margens[0], margens[1], margens[2], margens[3])
        }
        (c["sombra"] as? String)?.let { item.elevation = when (it) { "leve" -> 2f; "media" -> 6f; "forte" -> 12f; else -> 0f } * d }
    }

    private fun titulo(m: Map<String, Any?>, item: LinearLayout, moldura: FrameLayout, nome: TextView) {
        val d = item.resources.displayMetrics.density
        val sub = item.findViewById<TextView>(R.id.capaSub)
        val lado = when (m["alinharTitulo"]) { "centro" -> android.view.Gravity.CENTER_HORIZONTAL; "fim" -> android.view.Gravity.END; else -> android.view.Gravity.START }
        nome.gravity = lado; sub?.gravity = lado
        when (m["titulo"]) {
            // Largura zero em vez de sumir: a tela mexe na visibilidade do nome quando quer.
            "nunca" -> { nome.layoutParams.height = 0; sub?.layoutParams?.height = 0 }
            "ao-focar" -> {
                val partes = listOfNotNull(nome, sub)
                partes.forEach { it.alpha = if (item.isFocused) 1f else 0f }
                val antes = item.onFocusChangeListener
                item.setOnFocusChangeListener { v, f -> antes?.onFocusChange(v, f); partes.forEach { it.alpha = if (f) 1f else 0f } }
            }
            "sobre" -> {
                item.removeView(nome); sub?.layoutParams?.height = 0
                nome.minLines = 1; nome.setTextColor(Color.WHITE)
                val p = (8 * d).toInt()
                nome.setPadding(p, p * 3, p, p)
                nome.background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(0x00000000, 0xD9000000.toInt()))
                moldura.addView(nome, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, android.view.Gravity.BOTTOM))
                moldura.findViewById<View>(R.id.capaProgresso)?.bringToFront()
            }
        }
    }

    /** Quantas colunas a grade de [secao] tem numa área de [larguraPx]; null = as de sempre. */
    fun colunas(r: TemaResolvido, secao: String, larguraPx: Int, densidade: Float): Int? {
        val s = r.layout["secoes"].obj()?.get(secao).obj() ?: return null
        if (s["modo"] == "lista") return 1
        if (s["modo"] == "compacto") return 2
        val m = r.medida(secao) ?: return null
        m.d("colunas")?.toInt()?.takeIf { it > 0 }?.let { return it }
        if (larguraPx <= 0) return null
        val cartao = 136 * (m.d("fator") ?: 1.0) + (m.d("espacoH") ?: 16.0) + 2 * (m["cartao"].obj()?.d("preenchimento") ?: 0.0)
        return (larguraPx / (cartao * densidade)).toInt().coerceIn(1, 10)
    }

    /** Grade do catálogo com as colunas do tema. */
    fun grade(r: TemaResolvido, secao: String, lista: RecyclerView) {
        val g = lista.layoutManager as? GridLayoutManager ?: return
        if (lista.getTag(R.id.temaArranjo) == "canais") return
        val quantas = colunas(r, secao, lista.width - lista.paddingLeft - lista.paddingRight, lista.resources.displayMetrics.density) ?: return
        if (g.spanCount == quantas) return
        g.spanCount = quantas
        // Cartões já medidos para outra coluna: nascem de novo.
        val a = lista.adapter
        lista.recycledViewPool.clear(); lista.adapter = null; lista.adapter = a
    }

    // ---------------------------------------------------------------- vidro

    /** Troca o fundo de [v] pelo material do tema (vidro, fosco, metal, transparente). */
    fun material(r: TemaResolvido, alvo: String, v: View) {
        val m = r.materiais[alvo] ?: return
        if (m.tipo == "liso") return
        val d = v.resources.displayMetrics.density
        val cantos = ((r.layout["formaPadrao"].obj()?.get("cantos") as? Double) ?: 12.0).toFloat() * d
        fun forma(focado: Boolean): Drawable {
            // Janela fica opaca por baixo do vidro: há texto para ler nela.
            val base = if (alvo == "janelas") (r.argb("superficie") ?: 0xFF111722.toInt()) or (0xFF shl 24) else 0
            val tom = Cores.argb(m.tom).let { if (base != 0) androidx.core.graphics.ColorUtils.compositeColors(it, base) else it }
            val corpo = GradientDrawable().apply {
                cornerRadius = cantos
                when (m.tipo) {
                    "transparente" -> setColor(base)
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

    /** Botões da barra do player com o material `controlesPlayer`: a pílula continua, e o foco segue preenchido (texto escuro). */
    fun botaoDoPlayer(r: TemaResolvido, v: View) {
        val m = r.materiais["controlesPlayer"] ?: return
        if (m.tipo == "liso") return
        val d = v.resources.displayMetrics.density
        fun pilula(cor: Int, borda: Int = 0, largura: Float = 1f) = GradientDrawable().apply {
            cornerRadius = 100 * d; setColor(cor)
            if (borda != 0) setStroke((largura * d).toInt().coerceAtLeast(1), borda)
        }
        val tom = if (m.tipo == "transparente") Color.TRANSPARENT else Cores.argb(m.tom)
        val claro = Color.argb((m.brilhoBorda * 150).toInt(), 255, 255, 255)
        val margens = intArrayOf(v.paddingLeft, v.paddingTop, v.paddingRight, v.paddingBottom)
        v.background = StateListDrawable().apply {
            addState(intArrayOf(android.R.attr.state_focused), pilula(Color.WHITE))
            addState(intArrayOf(android.R.attr.state_selected), pilula(tom, r.argb("primaria") ?: Color.WHITE, 2f))
            addState(intArrayOf(), pilula(tom, claro))
        }
        v.setPadding(margens[0], margens[1], margens[2], margens[3])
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
