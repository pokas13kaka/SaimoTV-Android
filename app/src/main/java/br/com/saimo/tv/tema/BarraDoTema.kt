package br.com.saimo.tv.tema

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.InsetDrawable
import android.graphics.drawable.StateListDrawable
import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import android.view.animation.AlphaAnimation
import android.view.animation.Animation
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import br.com.saimo.tv.R
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * Barras de progresso do tema (seção 13.3 do guia): a do filme no player, a do
 * programa no ar e as fininhas dos cartões. A ProgressBar continua a mesma (quem
 * a atualiza não muda); só o desenho dela é trocado. Sem `barras` no tema, nada muda.
 */
object BarraDoTema {

    /** A barra de filmes e séries do tema em uso, ou null. */
    private fun filmes(c: Context): Map<String, Any?>? = Temas.resolvido(c, "player")?.barras?.get("filmes")?.takeIf { it["personalizada"] == true }

    /** Os dois textos de tempo no formato do tema; null = os de sempre. */
    fun textos(c: Context, posicao: Long, duracao: Long, escrever: (Long) -> String): Pair<String, String>? {
        val t = filmes(c)?.get("tempo").obj() ?: return null
        if (duracao <= 0) return null
        return when (t["formato"]) {
            "restante" -> "-" + escrever(duracao - posicao) to escrever(duracao)
            "porcentagem" -> "${posicao * 100 / duracao}%" to ""
            else -> escrever(posicao) to escrever(duracao)
        }
    }

    fun aplicar(r: TemaResolvido, v: ProgressBar) {
        if (v.isIndeterminate || v.getTag(R.id.temaArranjo) === r) return
        val (qual, inteira) = when (v.id) {
            R.id.playerProgresso -> "filmes" to true
            R.id.bannerProgress -> "aoVivo" to true
            R.id.rowProgress, R.id.programmeProgress -> "aoVivo" to false
            R.id.capaProgresso -> (if ((v.parent?.parent as? View)?.findViewById<View>(R.id.capaSub) != null) "aoVivo" else "filmes") to false
            R.id.epProgresso -> "filmes" to false
            else -> when (v.tag) { "bar", "temaFilmes" -> "filmes" to false; "barra" -> "aoVivo" to false; else -> return }
        }
        v.setTag(R.id.temaArranjo, r)
        val b = r.barras[qual]?.takeIf { it["personalizada"] == true } ?: return
        val d = v.resources.displayMetrics.density
        v.progressTintList = null; v.progressBackgroundTintList = null
        v.progressDrawable = Desenho(v, b, inteira)
        if (!inteira) return
        val altura = max(b["alturaFoco"].num() ?: 8.0, b["marcador"].obj()?.get("tamanho").num() ?: 0.0) + 4
        v.layoutParams = v.layoutParams.apply { height = (altura * d).toInt() }
        v.minimumHeight = 0; v.setPadding(0, 0, 0, 0)
        // Marcador, figuras e faíscas passam da barra: ninguém acima recorta.
        var pai = v.parent
        repeat(4) { (pai as? ViewGroup)?.let { it.clipChildren = false; it.clipToPadding = false }; pai = pai?.parent }
        if (v.id == R.id.playerProgresso) linhaDoPlayer(b, v) else cartaoDoCanal(b, v)
    }

    /** Fundo do painel (cor, degradê ou imagem); null = o tema não pediu. */
    private fun fundoDoPainel(c: Context, painel: Map<String, Any?>, contorno: Float = 0f): Drawable? {
        val imagem = (painel["imagem"] as? String)?.let { Temas.bitmap(c, it) }
        if (painel["cor"] == null && imagem == null) return null
        return PainelDaBarra(painel["cor"], imagem, ((painel["cantos"].num() ?: 0.0) * c.resources.displayMetrics.density).toFloat(), contorno)
    }

    /** Ao vivo: o cartão do canal ganha o painel do tema, os horários a cor do tempo, e aparece o selo "AO VIVO". */
    private fun cartaoDoCanal(b: Map<String, Any?>, barra: ProgressBar) {
        val c = barra.context; val d = c.resources.displayMetrics.density
        var cartao = barra.parent as? View ?: return
        while (cartao.id != R.id.banner && cartao.tag != CARTAO) cartao = cartao.parent as? View ?: return
        fundoDoPainel(c, b["painel"].obj().orEmpty())?.let { f ->
            // Na TV a faixa vai de ponta a ponta: o painel fica solto dentro dela, sem mexer nas medidas.
            val e = intArrayOf(cartao.paddingLeft, cartao.paddingTop, cartao.paddingRight, cartao.paddingBottom)
            cartao.background = if (cartao.id == R.id.banner) InsetDrawable(f, (30 * d).toInt(), (46 * d).toInt(), (30 * d).toInt(), (20 * d).toInt()) else f
            cartao.setPadding(e[0], e[1], e[2], e[3])
        }
        val tempo = b["tempo"].obj().orEmpty()["cor"] as? String
        if (tempo != null) for (x in listOf(R.id.bannerTimes, R.id.bannerFalta)) cartao.findViewById<TextView>(x)?.setTextColor(Cores.argb(tempo))
        val s = b["selo"].obj() ?: return
        val linha = (cartao.findViewById<View>(R.id.bannerResolution)?.parent as? LinearLayout) ?: return
        if (s["forma"] == "nenhum" || linha.findViewWithTag<View>(SELO) != null) return
        val ponto = s["forma"] == "ponto"
        val selo = TextView(c).apply {
            tag = SELO
            if (!ponto) {
                setText(R.string.radio_ao_vivo); setTextColor(Color.WHITE); typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.BOLD)
                textSize = if (cartao.id == R.id.banner) 15f else 10f
                setPadding((9 * d).toInt(), (3 * d).toInt(), (9 * d).toInt(), (3 * d).toInt())
            }
            background = GradientDrawable().apply { cornerRadius = 99 * d; setColor(Cores.argb(s["cor"] as String)) }
            if (s["pulsar"] == true) startAnimation(AlphaAnimation(1f, 0.45f).apply { duration = 700; repeatCount = Animation.INFINITE; repeatMode = Animation.REVERSE })
        }
        val lado = if (ponto) (11 * d).toInt() else ViewGroup.LayoutParams.WRAP_CONTENT
        val onde = linha.indexOfChild(linha.findViewById(R.id.bannerResolution))
        linha.addView(selo, onde, LinearLayout.LayoutParams(lado, lado).apply { marginStart = (6 * d).toInt() })
    }

    /** Marca do cartão do canal no app de celular. */
    const val CARTAO = "temaCartaoDoCanal"
    private const val SELO = "temaSelo"

    /** Tempo no lugar pedido, painel de fundo e margens da linha do player. */
    private fun linhaDoPlayer(b: Map<String, Any?>, barra: ProgressBar) {
        val linha = barra.parent as? LinearLayout ?: return
        val agora = linha.findViewById<TextView>(R.id.playerAgora) ?: return
        val total = linha.findViewById<TextView>(R.id.playerTotal) ?: return
        val d = barra.resources.displayMetrics.density
        fun dp(v: Any?) = ((v.num() ?: 0.0) * d).toInt()
        val t = b["tempo"].obj().orEmpty(); val espaco = b["espaco"].obj().orEmpty(); val painel = b["painel"].obj().orEmpty()
        for (x in listOf(agora, total)) {
            x.setTextColor(Cores.argb(t["cor"] as String)); x.textSize = ((t["tamanho"].num() ?: 12.0) * 1.35).toFloat() // lido do sofá
        }
        val posicao = t["posicao"] as String
        if (posicao == "escondido") { agora.visibility = View.GONE; total.visibility = View.GONE }
        else if (posicao != "lados") {
            linha.orientation = LinearLayout.VERTICAL
            linha.removeView(agora); linha.removeView(total)
            val fila = LinearLayout(barra.context).apply { orientation = LinearLayout.HORIZONTAL }
            agora.minWidth = 0; total.minWidth = 0
            fila.addView(agora, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            fila.addView(total, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            val margem = dp(espaco["distanciaTempo"])
            linha.addView(fila, if (posicao == "acima") 0 else 1, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                .apply { if (posicao == "acima") bottomMargin = margem else topMargin = margem })
            barra.layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, barra.layoutParams.height)
        }
        (linha.layoutParams as? ViewGroup.MarginLayoutParams)?.let {
            it.leftMargin = dp(espaco["margemLateral"]); it.rightMargin = it.leftMargin; it.marginStart = it.leftMargin; it.marginEnd = it.leftMargin
            it.bottomMargin += dp(espaco["margemInferior"])
        }
        val folga = dp(painel["preenchimento"])
        if (folga > 0) linha.setPadding(folga, folga, folga, folga)
        fundoDoPainel(barra.context, painel)?.let { solto ->
            linha.background = StateListDrawable().apply {
                addState(intArrayOf(android.R.attr.state_focused), fundoDoPainel(barra.context, painel, 2 * d)); addState(intArrayOf(), solto)
            }
            linha.setPadding(folga, folga, folga, folga)
        }
        // Tela baixa (celular deitado): desce tudo um pouco, para o painel não encostar no tocar/pausar do meio.
        if (barra.resources.configuration.screenHeightDp < 480) (linha.parent as? LinearLayout)?.let { base ->
            base.setPadding(base.paddingLeft, base.paddingTop, base.paddingRight, (12 * d).toInt())
            (base.getChildAt(base.childCount - 1).layoutParams as? ViewGroup.MarginLayoutParams)?.topMargin = (8 * d).toInt()
            linha.setPadding(linha.paddingLeft, linha.paddingTop * 2 / 3, linha.paddingRight, linha.paddingBottom / 2)
        }
        linha.requestLayout()
    }

    private class PainelDaBarra(cor: Any?, private val imagem: Bitmap?, private val raio: Float, private val contorno: Float) : GradientDrawable() {
        private val p = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        init {
            cornerRadius = raio
            when (cor) { is String -> setColor(Cores.argb(cor)); is Gradiente -> { colors = cor.cores.map { Cores.argb(it) }.toIntArray(); orientation = LugarDoMenu.orientacao(cor.angulo) } }
            if (contorno > 0) setStroke(contorno.toInt().coerceAtLeast(1), 0x99FFFFFF.toInt())
        }
        /** Sem estado para copiar: dentro de um seletor o Android refaria um GradientDrawable comum e a imagem sumia. */
        override fun getConstantState(): ConstantState? = null
        override fun draw(canvas: Canvas) {
            super.draw(canvas)
            val b = imagem ?: return
            val alvo = RectF(bounds)
            val s = max(alvo.width() / b.width, alvo.height() / b.height)
            p.shader = BitmapShader(b, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply {
                setLocalMatrix(Matrix().apply { setScale(s, s); postTranslate(alvo.left + (alvo.width() - b.width * s) / 2, alvo.top + (alvo.height() - b.height * s) / 2) })
            }
            canvas.drawRoundRect(alvo, raio, raio, p)
        }
    }

    /** O desenho da barra: lê o andamento da própria ProgressBar. */
    private class Desenho(private val v: ProgressBar, private val b: Map<String, Any?>, private val inteira: Boolean) : Drawable() {
        private val d = v.resources.displayMetrics.density
        private val p = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        private val forma = RectF()
        private val recorte = Path()
        private fun img(k: Any?) = (k as? String)?.let { Temas.bitmap(v.context, it) }
        private val altura = ((b["altura"].num() ?: 6.0) * d).toFloat()
        private val alturaFoco = ((b["alturaFoco"].num() ?: 9.0) * d).toFloat()
        private val cantos = ((b["cantos"].num() ?: 99.0) * d).toFloat()
        private val borda = b["borda"].obj().orEmpty(); private val brilho = b["brilho"].obj().orEmpty()
        private val marcador = b["marcador"].obj().orEmpty(); private val ponta = b["ponta"].obj().orEmpty()
        private val figuras = b["acompanhantes"].lista().orEmpty().mapNotNull { it.obj() }
        private val imagemTrilho = img(b["trilhoImagem"]); private val imagemCheia = img(b["preenchimentoImagem"])
        private val animacao = b["animacao"] as? String ?: "nenhuma"
        private val coresDaPonta = (ponta["cores"].lista().orEmpty().filterIsInstance<String>().ifEmpty { listOf(ponta["cor"] as? String ?: "#FFFFFFFF") }).map { Cores.argb(it) }
        private val movimento = animacao != "nenhuma" || inteira && (ponta["efeito"] != "nenhum" || (marcador["girar"].num() ?: 0.0) > 0 || figuras.any { it["balancar"] == true })
        private var alfa = 255

        private fun pintar(cor: Any?, alvo: RectF) {
            p.shader = null; p.style = Paint.Style.FILL
            when (cor) {
                is String -> p.color = Cores.argb(cor)
                is Gradiente -> {
                    p.color = Color.WHITE
                    val a = Math.toRadians(cor.angulo); val dx = (cos(a) * alvo.width() / 2).toFloat(); val dy = (sin(a) * alvo.height() / 2).toFloat()
                    p.shader = LinearGradient(alvo.centerX() - dx, alvo.centerY() - dy, alvo.centerX() + dx, alvo.centerY() + dy, cor.cores.map { Cores.argb(it) }.toIntArray(), null, Shader.TileMode.CLAMP)
                }
            }
            p.alpha = p.alpha * alfa / 255
        }

        private fun faixa(c: Canvas, alvo: RectF, raio: Float, cor: Any?, imagem: Bitmap?) {
            if (alvo.width() <= 0) return
            if (imagem == null) { pintar(cor, alvo); c.drawRoundRect(alvo, raio, raio, p); p.shader = null; return }
            val repetir = b["imagemModo"] == "repetir"
            val s = alvo.height() / imagem.height
            p.color = Color.WHITE; p.alpha = alfa
            p.shader = BitmapShader(imagem, if (repetir) Shader.TileMode.REPEAT else Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply {
                setLocalMatrix(Matrix().apply { setScale(if (repetir) s else alvo.width() / imagem.width, s); postTranslate(alvo.left, alvo.top) })
            }
            c.drawRoundRect(alvo, raio, raio, p); p.shader = null
        }

        override fun draw(c: Canvas) {
            val area = bounds
            val w = area.width().toFloat(); if (w <= 0) return
            val focada = inteira && ((v.parent as? View)?.isFocused == true || v.isFocused)
            val h = if (inteira) (if (focada) alturaFoco else altura) else min(area.height().toFloat(), max(altura, 2 * d))
            val y = area.exactCenterY(); val x0 = area.left.toFloat()
            val f = (v.progress.toFloat() / max(1, v.max)).coerceIn(0f, 1f)
            val raio = min(cantos, h / 2)
            val x = x0 + w * f
            val t = SystemClock.uptimeMillis() / 1000.0

            forma.set(x0, y - h / 2, x0 + w, y + h / 2)
            faixa(c, forma, raio, b["trilho"], imagemTrilho)
            if (v.secondaryProgress > v.progress) {
                forma.right = x0 + w * v.secondaryProgress / max(1, v.max); faixa(c, forma, raio, b["carregado"], null)
            }
            if (f > 0) {
                forma.right = max(x, x0 + min(h, w))
                val luz = brilho["intensidade"].num() ?: 0.0
                if (luz > 0 && inteira) {
                    // Halo em três passadas: sombra de verdade exigiria desenhar sem a GPU.
                    val alcance = ((brilho["raio"].num() ?: 0.0) * d / 2).toFloat(); val cor = Cores.argb(brilho["cor"] as String)
                    p.shader = null
                    for (i in 3 downTo 1) {
                        val e = alcance * i / 3
                        p.color = cor; p.alpha = (luz * 60 / i).toInt()
                        c.drawRoundRect(forma.left - e, forma.top - e, forma.right + e, forma.bottom + e, raio + e, raio + e, p)
                    }
                }
                faixa(c, forma, raio, b["preenchimento"], imagemCheia)
                if (animacao != "nenhuma") animar(c, forma, raio, t)
            }
            (borda["largura"].num() ?: 0.0).takeIf { it > 0 }?.let {
                p.style = Paint.Style.STROKE; p.strokeWidth = (it * d).toFloat(); p.color = Cores.argb(borda["cor"] as String)
                val m = p.strokeWidth / 2
                c.drawRoundRect(x0 + m, y - h / 2 + m, x0 + w - m, y + h / 2 - m, raio, raio, p); p.style = Paint.Style.FILL
            }
            if (inteira) { faiscar(c, x, y, t); marcar(c, x, y, focada, t); acompanhar(c, x0, x, w, y, t) }
            if (movimento && v.isShown) v.postInvalidateDelayed(33)
        }

        private fun animar(c: Canvas, r: RectF, raio: Float, t: Double) {
            c.save()
            recorte.reset(); recorte.addRoundRect(r, raio, raio, Path.Direction.CW); c.clipPath(recorte)
            p.color = Color.WHITE
            when (animacao) {
                "listras" -> {
                    p.alpha = 56
                    val passo = max(10 * d, r.height()); var x = r.left - passo * 4 + ((t % 1) * passo * 2).toFloat()
                    while (x < r.right + passo) {
                        recorte.reset(); recorte.moveTo(x, r.bottom); recorte.lineTo(x + r.height(), r.top); recorte.lineTo(x + r.height() + passo, r.top); recorte.lineTo(x + passo, r.bottom); recorte.close()
                        c.drawPath(recorte, p); x += passo * 2
                    }
                }
                "brilhoCorrendo" -> {
                    val l = max(r.width() * 0.35f, 24 * d); val x = r.left - l + ((t % 1.8) / 1.8 * (r.width() + l)).toFloat()
                    p.shader = LinearGradient(x, 0f, x + l, 0f, intArrayOf(0, 0x80FFFFFF.toInt(), 0), null, Shader.TileMode.CLAMP)
                    c.drawRect(x, r.top, x + l, r.bottom, p); p.shader = null
                }
                else -> { p.alpha = (46 * (0.5 + 0.5 * sin(t * 4.5))).toInt(); c.drawRect(r, p) }
            }
            c.restore()
        }

        private fun poligono(formato: String, x: Float, y: Float, r: Float): Path? = when (formato) {
            "losango" -> Path().apply { moveTo(x, y - r); lineTo(x + r, y); lineTo(x, y + r); lineTo(x - r, y); close() }
            "estrela" -> Path().apply {
                for (i in 0 until 10) {
                    val a = i * Math.PI / 5 - Math.PI / 2; val k = if (i % 2 == 0) r else r * 0.45f
                    val px = x + (cos(a) * k).toFloat(); val py = y + (sin(a) * k).toFloat()
                    if (i == 0) moveTo(px, py) else lineTo(px, py)
                }
                close()
            }
            "coracao" -> Path().apply {
                moveTo(x, y + r * 0.85f)
                cubicTo(x - r * 1.5f, y - r * 0.1f, x - r * 0.6f, y - r * 1.15f, x, y - r * 0.35f)
                cubicTo(x + r * 0.6f, y - r * 1.15f, x + r * 1.5f, y - r * 0.1f, x, y + r * 0.85f); close()
            }
            else -> null
        }

        private fun marcar(c: Canvas, x: Float, y: Float, focada: Boolean, t: Double) {
            val formato = marcador["formato"] as? String ?: "circulo"
            val r = ((marcador["tamanho"].num() ?: 14.0) * d / 2).toFloat()
            if (formato == "nenhum" || r <= 0 || marcador["soAoFocar"] == true && !focada) return
            val luz = marcador["brilho"].obj().orEmpty(); val forca = luz["intensidade"].num() ?: 0.0
            p.shader = null
            if (forca > 0) for (i in 3 downTo 1) {
                p.color = Cores.argb(luz["cor"] as String); p.alpha = (forca * 60 / i).toInt()
                c.drawCircle(x, y, r + ((luz["raio"].num() ?: 0.0) * d / 2 * i / 3).toFloat(), p)
            }
            c.save(); c.rotate(((marcador["girar"].num() ?: 0.0) * t % 360).toFloat(), x, y)
            val bmp = if (formato == "imagem") img(marcador["imagem"]) else null
            if (bmp != null) { p.color = Color.WHITE; encaixar(c, bmp, x, y, r * 2) }
            else {
                fun traco() { val caminho = poligono(formato, x, y, r)
                    when { caminho != null -> c.drawPath(caminho, p); formato == "quadrado" -> c.drawRoundRect(x - r, y - r, x + r, y + r, 3 * d, 3 * d, p); else -> c.drawCircle(x, y, r, p) } }
                p.color = Cores.argb(marcador["cor"] as String); traco()
                val mb = marcador["borda"].obj().orEmpty(); val l = mb["largura"].num() ?: 0.0
                if (l > 0) { p.style = Paint.Style.STROKE; p.strokeWidth = (l * d).toFloat(); p.color = Cores.argb(mb["cor"] as String); traco(); p.style = Paint.Style.FILL }
            }
            c.restore()
        }

        private fun encaixar(c: Canvas, b: Bitmap, x: Float, y: Float, lado: Float) {
            val s = lado / max(b.width, b.height); val l = b.width * s / 2; val a = b.height * s / 2
            c.drawBitmap(b, Rect(0, 0, b.width, b.height), RectF(x - l, y - a, x + l, y + a), p)
        }

        private fun acompanhar(c: Canvas, x0: Float, x: Float, w: Float, y: Float, t: Double) {
            p.color = Color.WHITE; p.shader = null
            for (a in figuras) {
                val bmp = img(a["imagem"]) ?: continue
                val ax = when (a["ancora"]) { "inicio" -> x0; "fim" -> x0 + w; "centro" -> x0 + w / 2; else -> x } + ((a["deslocamentoX"].num() ?: 0.0) * d).toFloat()
                val ay = y + ((a["deslocamentoY"].num() ?: 0.0) * d).toFloat()
                c.save(); c.rotate(((a["girar"].num() ?: 0.0) + if (a["balancar"] == true) sin(t * 2.5) * 6 else 0.0).toFloat(), ax, ay)
                encaixar(c, bmp, ax, ay, ((a["tamanho"].num() ?: 32.0) * d).toFloat()); c.restore()
            }
        }

        /** Faíscas, neve, estrelas ou corações na ponta: tudo sai do relógio, sem guardar estado. */
        private fun faiscar(c: Canvas, x: Float, y: Float, t: Double) {
            val efeito = ponta["efeito"] as? String ?: return
            val n = (ponta["quantidade"].num() ?: 0.0).toInt()
            if (efeito == "nenhum" || n <= 0 || v.progress <= 0) return
            p.shader = null
            for (i in 0 until n) {
                val ciclo = t / 0.9 + i.toDouble() / n; val k = floor(ciclo).toLong(); val fase = (ciclo - floor(ciclo)).toFloat()
                fun sorte(s: Int): Float { var h = (k * 7919 + i * 104729L + s * 1299709L) * 2654435761L; h = h xor (h ushr 13); return abs(h % 10000) / 10000f }
                val px = x + (sorte(1) - 0.5f) * 36 * d * fase
                val py = y + if (efeito == "neve") 26 * d * fase * (0.6f + sorte(2)) else -(14 + sorte(2) * 26) * d * fase
                val r = (2 + sorte(3) * 2.5f) * d
                p.color = coresDaPonta[(sorte(4) * coresDaPonta.size).toInt() % coresDaPonta.size]; p.alpha = (p.alpha * (1 - fase)).toInt()
                when (efeito) {
                    "estrelas" -> c.drawPath(poligono("estrela", px, py, r * 1.6f)!!, p)
                    "coracoes" -> c.drawPath(poligono("coracao", px, py, r * 1.4f)!!, p)
                    "imagem" -> img(ponta["imagem"])?.let { p.color = Color.argb(((1 - fase) * 255).toInt(), 255, 255, 255); encaixar(c, it, px, py, r * 4) }
                    else -> c.drawCircle(px, py, r, p)
                }
            }
        }

        override fun setAlpha(alpha: Int) { alfa = alpha }
        override fun setColorFilter(f: ColorFilter?) {}
        @Deprecated("Deprecated in Java") override fun getOpacity() = PixelFormat.TRANSLUCENT
        override fun onLevelChange(level: Int): Boolean { invalidateSelf(); return true }
    }
}
