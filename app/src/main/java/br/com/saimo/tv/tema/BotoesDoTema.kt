package br.com.saimo.tv.tema

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.text.method.TransformationMethod
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import br.com.saimo.tv.Icones
import br.com.saimo.tv.R
import kotlin.math.max
import kotlin.math.min

/**
 * Botões dos players como o tema pediu (`barras.X.botoes`, seção 13.4 do guia) e os ícones `player.*`
 * do bloco `icones`. Quem cria o botão chama daqui, com o ícone do app; sem tema, fica como sempre foi.
 * O botão vestido leva a marca [R.id.temaBotao], e o [Pintor] não mexe nele.
 */
object BotoesDoTema {

    private val CHAVES = mapOf(
        R.drawable.ic_play to "player.play", R.drawable.ic_pause to "player.pausa", R.drawable.ic_forward_10 to "player.avancar",
        R.drawable.ic_replay_10 to "player.voltar", R.drawable.ic_skip_next to "player.proximo", R.drawable.ic_subtitles to "player.legendas",
        R.drawable.ic_translate to "player.audio", R.drawable.ic_speed to "player.velocidade", R.drawable.ic_pip to "player.janelinha",
        R.drawable.ic_swap to "player.fontes", R.drawable.ic_replay to "player.recomecar", R.drawable.ic_episodes to "player.episodios",
        R.drawable.ic_list to "player.lista", R.drawable.ic_hd to "player.qualidade", R.drawable.ic_aspect_ratio to "player.proporcao",
        R.drawable.ic_brightness to "player.brilho", R.drawable.ic_lock_open to "player.travar", R.drawable.ic_arrow_up to "player.canalAnterior",
        R.drawable.ic_arrow_down to "player.canalProximo", R.drawable.ic_cast to "acao.enviarTv", R.drawable.ic_live_tv to "acao.enviarTv",
        R.drawable.ic_star_outline to "acao.favoritar", R.drawable.ic_star to "acao.favoritado", R.drawable.ic_arrow_back to "acao.voltar",
        R.drawable.ic_guide to "menu.guia",
    )

    private fun botoes(r: TemaResolvido?, aoVivo: Boolean) = r?.barras?.get(if (aoVivo) "aoVivo" else "filmes")?.get("botoes").obj()

    private fun Any?.argb() = (this as? String)?.let { Cores.argb(it) }

    /** Botão com nome (player de filmes): ícone antes do texto. */
    fun texto(v: TextView, icone: Int, principal: Boolean = false, aoVivo: Boolean = false) {
        val c = v.context
        val r = Temas.resolvido(c, "player")
        val b = botoes(r, aoVivo)
        val d = c.resources.displayMetrics.density
        if (b != null && v.getTag(R.id.temaBotao) == null) {
            v.setTag(R.id.temaBotao, icone)
            val p = b["principal"].obj()!!
            val fator = ((if (principal) p else b)["tamanho"].num() ?: 1.0).toFloat()
            v.setTextSize(TypedValue.COMPLEX_UNIT_PX, v.textSize * fator)
            val so = b["rotulo"] == "nunca"
            val lado = if (so) 13f else 22f
            v.setPadding((lado * fator * d).toInt(), ((if (so) 13f else 10f) * fator * d).toInt(), (lado * fator * d).toInt(), ((if (so) 13f else 10f) * fator * d).toInt())
            v.background = Corpo(c, b, principal)
            v.setTextColor(cores(b, principal, v.textColors.defaultColor))
            (v.layoutParams as? ViewGroup.MarginLayoutParams)?.let { m -> b["espaco"].num()?.let { m.marginEnd = (it * d).toInt() } }
            // O nome continua sendo trocado pelo app (e lido em voz alta): só não aparece.
            if (so) v.transformationMethod = object : TransformationMethod {
                override fun getTransformation(texto: CharSequence?, view: View?): CharSequence = ""
                override fun onFocusChanged(view: View?, t: CharSequence?, f: Boolean, dir: Int, r: Rect?) {}
            }
        }
        Icones.inicio(v, icone, if (b?.get("rotulo") == "nunca") 1.5f else 1.15f)
        if (r != null) proprio(c, r, icone)?.let { (desenho, colorido) ->
            val px = (v.textSize * if (b?.get("rotulo") == "nunca") 1.5f else 1.35f).toInt()
            desenho.setBounds(0, 0, px, px)
            if (!colorido) desenho.setTintList(v.textColors)
            v.setCompoundDrawablesRelative(desenho, null, null, null)
        }
        if (b?.get("rotulo") == "nunca") { v.compoundDrawablePadding = 0; v.contentDescription = v.text }
    }

    /** Botão só de ícone (ao vivo e o tocar/pausar do meio da tela, no celular). */
    fun imagem(v: ImageView, icone: Int, aoVivo: Boolean, principal: Boolean = false) {
        v.setImageResource(icone)
        val c = v.context
        val r = Temas.resolvido(c, "player") ?: return
        val b = botoes(r, aoVivo)
        if (b != null) {
            if (v.getTag(R.id.temaBotao) == null) {
                v.background = Corpo(c, b, principal)
                val fator = ((if (principal) b["principal"].obj()!! else b)["tamanho"].num() ?: 1.0).toFloat()
                v.setPadding((v.paddingLeft * fator).toInt(), (v.paddingTop * fator).toInt(), (v.paddingRight * fator).toInt(), (v.paddingBottom * fator).toInt())
                // A medida só existe depois que o botão entra na tela.
                v.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
                    override fun onViewAttachedToWindow(x: View) {
                        x.removeOnAttachStateChangeListener(this)
                        x.layoutParams = x.layoutParams.apply {
                            if (width > 0) width = (width * fator).toInt()
                            if (height > 0) height = (height * fator).toInt()
                            // Com corpo, um encostado no outro fica feio: folga mínima quando o tema não disse.
                            val e = b["espaco"].num() ?: 6.0.takeIf { b["cor"] != null || b["imagem"] != null }
                            if (e != null && this is LinearLayout.LayoutParams) {
                                val meio = (e * c.resources.displayMetrics.density / 2).toInt()
                                if ((x.parent as? LinearLayout)?.orientation == LinearLayout.VERTICAL) { topMargin = meio; bottomMargin = meio }
                                else { leftMargin = meio; rightMargin = meio }
                            }
                        }
                        soltar(x)
                    }
                    override fun onViewDetachedFromWindow(x: View) {}
                })
            }
            v.setTag(R.id.temaBotao, icone)
            v.imageTintList = cores(b, principal, if (icone == R.drawable.ic_star) r.argb("primaria") ?: Color.WHITE else Color.WHITE)
        }
        proprio(c, r, icone)?.let { (desenho, colorido) -> v.setImageDrawable(desenho); if (colorido) v.imageTintList = null }
    }

    /**
     * "Pular abertura" (`barras.filmes.pular`, seção 13.5): corpo, letra, ícone, lugar e movimento do tema.
     * Chamado ao mostrar o botão e quando os controles aparecem ou somem ([comControles]).
     */
    fun pular(v: TextView, comControles: Boolean) {
        val c = v.context
        val r = Temas.resolvido(c, "player")
        val b = r?.barras?.get("filmes")?.get("pular").obj()
        if (r == null || b == null) return Icones.fim(v, R.drawable.ic_skip_next)
        val d = c.resources.displayMetrics.density
        if (v.getTag(R.id.temaBotao) == null) {
            v.setTag(R.id.temaBotao, R.drawable.ic_skip_next)
            val fator = (b["tamanho"].num() ?: 1.0).toFloat()
            v.setTextSize(TypedValue.COMPLEX_UNIT_PX, v.textSize * fator)
            v.setPadding((v.paddingLeft * fator).toInt(), (v.paddingTop * fator).toInt(), (v.paddingRight * fator).toInt(), (v.paddingBottom * fator).toInt())
            v.background = Corpo(c, b, false)
            v.setTextColor(cores(b, false, Color.WHITE))
            soltar(v)
            if (b["animacao"] != "nenhuma") {
                val pulsar = b["animacao"] == "pulsar"
                android.animation.ValueAnimator.ofFloat(0f, 1f).apply {
                    duration = 900; repeatCount = -1; repeatMode = android.animation.ValueAnimator.REVERSE
                    addUpdateListener { a ->
                        // Escondido não gasta nada; fora da tela, para de vez.
                        if (!v.isShown) return@addUpdateListener
                        val k = a.animatedValue as Float
                        if (pulsar) { v.scaleX = 1f + 0.06f * k; v.scaleY = v.scaleX } else v.alpha = 1f - 0.4f * k
                    }
                    v.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
                        override fun onViewAttachedToWindow(x: View) {}
                        override fun onViewDetachedFromWindow(x: View) = cancel()
                    })
                    start()
                }
            }
        }
        if (b["mostrarIcone"] == false) v.setCompoundDrawablesRelative(null, null, null, null)
        else {
            Icones.fim(v, R.drawable.ic_skip_next)
            proprio(c, r, "player.pular")?.let { (desenho, colorido) ->
                val px = (v.textSize * 1.35f).toInt()
                desenho.setBounds(0, 0, px, px)
                if (!colorido) desenho.setTintList(v.textColors)
                v.setCompoundDrawablesRelative(null, null, desenho, null)
            }
        }
        val lugar = b["lugar"] as? String ?: "padrao"
        if (lugar == "padrao" && b["margemLateral"] == null && b["margemVertical"] == null) return
        val m = v.layoutParams as? FrameLayout.LayoutParams ?: return
        val lado = ((b["margemLateral"].num() ?: 56.0) * d).toInt()
        val emCima = lugar.startsWith("cima")
        // Os controles ocupam a base e o título o topo: o botão sai da frente deles.
        val vao = max((b["margemVertical"].num() ?: 56.0).toFloat(), if (!comControles) 0f else if (emCima) 110f else 160f)
        m.gravity = (if (emCima) Gravity.TOP else Gravity.BOTTOM) or
            when { lugar.endsWith("esquerda") -> Gravity.START; lugar.endsWith("centro") -> Gravity.CENTER_HORIZONTAL; else -> Gravity.END }
        m.setMargins(lado, (vao * d).toInt(), lado, (vao * d).toInt())
        m.marginStart = lado; m.marginEnd = lado
        v.layoutParams = m
    }

    /** A linha dos botões: no começo, no meio ou no fim, sem recortar o halo de ninguém. */
    fun linha(v: LinearLayout, aoVivo: Boolean = false) {
        val b = botoes(Temas.resolvido(v.context, "player"), aoVivo) ?: return
        val lado = when (b["alinhar"]) { "inicio" -> Gravity.START; "centro" -> Gravity.CENTER_HORIZONTAL; "fim" -> Gravity.END; else -> null }
        if (lado != null) {
            v.gravity = lado or Gravity.CENTER_VERTICAL
            (v.parent as? HorizontalScrollView)?.isFillViewport = true
            v.layoutParams = (v.layoutParams as? FrameLayout.LayoutParams ?: return).apply { width = ViewGroup.LayoutParams.WRAP_CONTENT }
        }
        v.clipChildren = false; v.clipToPadding = false
        soltar(v)
    }

    private fun soltar(v: View) {
        var pai = v.parent
        repeat(3) { (pai as? ViewGroup)?.let { it.clipChildren = false; it.clipToPadding = false }; pai = pai?.parent }
    }

    private fun cores(b: Map<String, Any?>, principal: Boolean, padrao: Int): ColorStateList {
        val normal = (if (principal) b["principal"].obj()!! else b)["icone"].argb() ?: padrao
        return ColorStateList(arrayOf(intArrayOf(android.R.attr.state_focused), intArrayOf()), intArrayOf(b["foco"].obj()!!["icone"].argb() ?: padrao, normal))
    }

    /** O PNG do tema para este ícone do app, e se ele já vem colorido. */
    private fun proprio(c: Context, r: TemaResolvido, icone: Int) = CHAVES[icone]?.let { proprio(c, r, it) }

    private fun proprio(c: Context, r: TemaResolvido, chave: String): Pair<Drawable, Boolean>? {
        val v = r.icones[chave] ?: return null
        val arquivo = (v as? String)?.takeIf { it.startsWith("icones/") } ?: v.obj()?.get("arquivo") as? String
        if (arquivo != null) return Temas.bitmap(c, arquivo)?.let { BitmapDrawable(c.resources, it) to (v.obj()?.get("colorido") == true) }
        val nome = (v as? String)?.removePrefix("material:") ?: v.obj()?.get("material") as? String ?: return null
        @Suppress("DiscouragedApi")
        val id = c.resources.getIdentifier("ic_$nome", "drawable", c.packageName)
        return if (id == 0) null else c.getDrawable(id)?.mutate()?.let { it to false }
    }

    /** O corpo: cor, degradê ou imagem, com borda, halo e o jeito do foco. Tudo nulo = o cinza de sempre. */
    private class Corpo(c: Context, private val b: Map<String, Any?>, private val principal: Boolean) : Drawable() {
        private val d = c.resources.displayMetrics.density
        private val p = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        private val meu = if (principal) b["principal"].obj()!! else b
        private val imagem: Bitmap? = (meu["imagem"] as? String)?.let { Temas.bitmap(c, it) }
        private val foco = b["foco"].obj()!!
        private var focado = false

        override fun isStateful() = true
        override fun onStateChange(state: IntArray): Boolean {
            val novo = android.R.attr.state_focused in state
            return (novo != focado).also { focado = novo; if (it) invalidateSelf() }
        }

        override fun draw(canvas: Canvas) {
            val a = RectF(bounds)
            val raio = min(b["cantos"].num()?.takeIf { it < 99 }?.let { (it * d).toFloat() } ?: Float.MAX_VALUE, min(a.width(), a.height()) / 2)
            val brilho = b["brilho"].obj()!!
            val alcance = ((brilho["raio"].num() ?: 0.0) * d).toFloat(); val forca = (brilho["intensidade"].num() ?: 0.0).toFloat()
            if (alcance > 0 && forca > 0) {
                p.shader = null; p.style = Paint.Style.STROKE
                val cor = brilho["cor"].argb() ?: Color.WHITE; val aneis = 8; val passo = alcance / aneis
                p.strokeWidth = passo + 1
                for (i in 0 until aneis) {
                    val k = 1f - i / aneis.toFloat(); val fora = passo * (i + 0.5f)
                    p.color = cor; p.alpha = (forca * 0.55f * k * k * 255 * if (focado) 1.3f else 1f).toInt().coerceIn(0, 255)
                    canvas.drawRoundRect(RectF(a.left - fora, a.top - fora, a.right + fora, a.bottom + fora), raio + fora, raio + fora, p)
                }
                p.style = Paint.Style.FILL
            }
            p.alpha = 255; p.shader = null; p.color = Color.WHITE
            when (val cor = if (focado) foco["cor"] else meu["cor"] ?: "#FFFFFF26") {
                is Gradiente -> p.shader = degrade(cor, a)
                else -> p.color = cor.argb() ?: 0x26FFFFFF
            }
            canvas.drawRoundRect(a, raio, raio, p)
            if (!focado && imagem != null) {
                val s = max(a.width() / imagem.width, a.height() / imagem.height)
                p.color = Color.WHITE
                p.shader = BitmapShader(imagem, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply {
                    setLocalMatrix(Matrix().apply { setScale(s, s); postTranslate(a.left + (a.width() - imagem.width * s) / 2, a.top + (a.height() - imagem.height * s) / 2) })
                }
                canvas.drawRoundRect(a, raio, raio, p)
            }
            val borda = (if (focado) foco["borda"] else meu["borda"]).obj()!!
            val largura = ((borda["largura"].num() ?: 0.0) * d).toFloat()
            if (largura > 0) {
                p.shader = null; p.style = Paint.Style.STROKE; p.strokeWidth = largura; p.color = borda["cor"].argb() ?: Color.WHITE
                a.inset(largura / 2, largura / 2)
                canvas.drawRoundRect(a, raio - largura / 2, raio - largura / 2, p)
                p.style = Paint.Style.FILL
            }
        }

        /** 0 = da esquerda para a direita, 90 = de cima para baixo, como nas barras. */
        private fun degrade(g: Gradiente, a: RectF): Shader {
            val t = Math.toRadians(g.angulo); val dx = (Math.cos(t) * a.width() / 2).toFloat(); val dy = (Math.sin(t) * a.height() / 2).toFloat()
            return LinearGradient(a.centerX() - dx, a.centerY() - dy, a.centerX() + dx, a.centerY() + dy, g.cores.map { Cores.argb(it) }.toIntArray(), null, Shader.TileMode.CLAMP)
        }

        override fun setAlpha(alpha: Int) {}
        override fun setColorFilter(f: ColorFilter?) {}
        @Deprecated("Deprecated in Java") override fun getOpacity() = PixelFormat.TRANSLUCENT
    }
}
