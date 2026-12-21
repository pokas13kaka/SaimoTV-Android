package br.com.saimo.tv.tema

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.os.SystemClock
import android.view.Choreographer
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import br.com.saimo.tv.R
import java.util.WeakHashMap
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.random.Random

/**
 * Acúmulo (seção 12.6 do guia): neve (ou areia, folhas…) que vai se juntando em
 * cima das capas, dos botões e do menu, com flocos caindo e pousando neles.
 * Ao clicar ou abrir, o que acumulou cai do item e começa a juntar de novo.
 *
 * Vista transparente por cima da tela, sem toque nem foco: só desenha. Os itens
 * são procurados a cada 400 ms; a posição é lida a cada quadro (acompanha a
 * rolagem e a escala do foco).
 */
@SuppressLint("ViewConstructor")
class NeveAcumulada(context: Context, private val conteudo: ViewGroup) : View(context) {

    private val d = resources.displayMetrics.density
    private val rnd = Random(SystemClock.uptimeMillis())
    private var cfg: Acumulo? = null
    private var corBase = 0xFFFFFFFF.toInt()
    private var textura: Bitmap? = null

    private class Pilha(var altura: Float, val semente: Float)
    private val pilhas = WeakHashMap<View, Pilha>()
    private var alvos: List<View> = emptyList()
    /** Com vídeo na tela, só o menu de cima ganha neve (nada em cima do vídeo). */
    var somenteMenu = false
    private var ultimaBusca = 0L

    // Flocos pousando: x, y, velocidade, alvo
    private val MAXP = 60
    private val px = FloatArray(MAXP); private val py = FloatArray(MAXP); private val pv = FloatArray(MAXP)
    private val palvo = arrayOfNulls<View>(MAXP)
    private var nPousando = 0
    private var acumuladorPouso = 0f

    // Pedaços caindo (o que estava em cima de um item clicado)
    private val MAXQ = 220
    private val qx = FloatArray(MAXQ); private val qy = FloatArray(MAXQ); private val qvx = FloatArray(MAXQ)
    private val qvy = FloatArray(MAXQ); private val qt = FloatArray(MAXQ); private val qvida = FloatArray(MAXQ)
    private var nCaindo = 0

    private val tinta = Paint(Paint.ANTI_ALIAS_FLAG)
    private val sombra = Paint(Paint.ANTI_ALIAS_FLAG)
    private val caminho = Path()
    private val area = Rect(); private val minha = Rect(); private val caixa = RectF()

    private var ultimo = 0L
    private var rodando = false
    private val quadro = object : Choreographer.FrameCallback {
        override fun doFrame(agora: Long) {
            if (!rodando) return
            val dt = if (ultimo == 0L) 0.016f else ((agora - ultimo) / 1e9f).coerceIn(0.001f, 0.05f)
            ultimo = agora
            passo(dt)
            invalidate()
            Choreographer.getInstance().postFrameCallback(this)
        }
    }

    init {
        isClickable = false; isFocusable = false
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    fun configurar(a: Acumulo, imagem: Bitmap?) {
        cfg = a
        corBase = when (val c = a.cor) { is String -> Cores.argb(c); is Gradiente -> Cores.argb(c.cores.first()); else -> 0xFFFFFFFF.toInt() }
        textura = if (a.efeito == "personalizado") imagem else null
        iniciar()
    }

    private fun iniciar() {
        if (rodando || !isAttachedToWindow || cfg == null) return
        rodando = true; ultimo = 0L
        Choreographer.getInstance().postFrameCallback(quadro)
    }
    private fun parar() { rodando = false; Choreographer.getInstance().removeFrameCallback(quadro) }
    override fun onAttachedToWindow() { super.onAttachedToWindow(); iniciar() }
    override fun onDetachedFromWindow() { parar(); super.onDetachedFromWindow() }
    override fun onVisibilityAggregated(isVisible: Boolean) {
        super.onVisibilityAggregated(isVisible)
        if (isVisible) iniciar() else parar()
    }

    // ---- quais itens recebem pilha ----

    private fun buscar() {
        val a = cfg ?: return
        val achados = ArrayList<View>()
        val tela = Rect(0, 0, resources.displayMetrics.widthPixels, resources.displayMetrics.heightPixels)
        fun visivel(v: View): Boolean = v.isShown && v.width > 24 * d && v.height > 16 * d && v.getGlobalVisibleRect(area) && Rect.intersects(area, tela)
        fun noMenu(v: View): Boolean { var p: Any? = v.parent; while (p is View) { if (p.id == R.id.menuGlobalAbas) return true; p = p.parent }; return false }
        fun dentroDeLista(v: View): Boolean { var p: Any? = v.parent; while (p is View) { if (p is RecyclerView) return true; p = p.parent }; return false }
        fun visitar(v: View) {
            if (achados.size >= 40 || v === this || v is Particulas || v is NeveAcumulada) return
            if (somenteMenu && v.id != R.id.menuGlobalAbas) { if (v is ViewGroup) for (i in 0 until v.childCount) visitar(v.getChildAt(i)); return }
            if (v.parent is RecyclerView && visivel(v)) {
                val larga = v.width > resources.displayMetrics.widthPixels * 0.5f
                if ((larga && "linhas" in a.em) || (!larga && "cartoes" in a.em)) { achados += v; return }
            }
            if (v.id == R.id.menuGlobalAbas && "menu" in a.em) {
                if (v is ViewGroup) for (i in 0 until v.childCount) v.getChildAt(i).takeIf { visivel(it) }?.let { achados += it }
                return
            }
            if ("botoes" in a.em && v.isClickable && v.background != null && !noMenu(v) && !dentroDeLista(v) && visivel(v) &&
                v.height < resources.displayMetrics.heightPixels * 0.3f && v.width < resources.displayMetrics.widthPixels * 0.9f) {
                achados += v; return
            }
            if (v is ViewGroup) for (i in 0 until v.childCount) visitar(v.getChildAt(i))
        }
        for (i in 0 until conteudo.childCount) visitar(conteudo.getChildAt(i))
        alvos = achados
        // Quem chega já tem um pouco de neve: parece que estava nevando antes.
        val max = a.alturaMax.toFloat() * d
        for (v in achados) if (!pilhas.containsKey(v)) pilhas[v] = Pilha(max * (0.35f + rnd.nextFloat() * 0.35f), rnd.nextFloat() * 100f)
    }

    /**
     * O item de uma lista costuma ter folga em volta da capa: a neve assenta na
     * capa (o primeiro filho que cobre quase a largura toda), não na folga.
     */
    private val capas = WeakHashMap<View, View>()
    private fun capaDe(item: View): View = capas.getOrPut(item) {
        fun procurar(v: View, nivel: Int): View? {
            if (v !== item && v.width >= item.width * 0.8f && v.height >= item.height * 0.4f &&
                (v is android.widget.ImageView && v.drawable != null || v.background != null)) return v
            if (v is ViewGroup && nivel < 4) for (i in 0 until v.childCount) {
                val c = v.getChildAt(i)
                if (c.visibility == VISIBLE) procurar(c, nivel + 1)?.let { return it }
            }
            return null
        }
        procurar(item, 0) ?: item
    }

    private fun retangulo(item: View, saida: RectF): Boolean {
        val v = if (item.parent is RecyclerView) capaDe(item) else item
        if (!v.isShown || !v.getGlobalVisibleRect(area)) return false
        getGlobalVisibleRect(minha)
        // O topo de verdade (a parte de cima pode estar cortada pela rolagem: aí não desenha).
        val pos = IntArray(2); v.getLocationOnScreen(pos)
        // A escala do foco fica no item (a capa acompanha).
        val sx = v.scaleX * if (v !== item) item.scaleX else 1f; val sy = v.scaleY * if (v !== item) item.scaleY else 1f
        val w = v.width * sx; val h = v.height * sy
        val x = pos[0] - minha.left.toFloat(); val y = pos[1] - minha.top.toFloat()
        if (area.top > pos[1] + 2) return false
        saida.set(x, y, x + w, y + h)
        return true
    }

    // ---- simulação ----

    private fun passo(dt: Float) {
        val a = cfg ?: return
        val agora = SystemClock.uptimeMillis()
        if (agora - ultimaBusca > 400) { ultimaBusca = agora; buscar() }
        val max = a.alturaMax.toFloat() * d
        val cresce = max / a.tempo.toFloat()
        for (v in alvos) pilhas[v]?.let { it.altura = min(max, it.altura + cresce * dt) }
        // Flocos que pousam
        if (a.pousar > 0 && alvos.isNotEmpty()) {
            acumuladorPouso += dt * (a.pousar.toFloat() * 4f)
            while (acumuladorPouso >= 1f && nPousando < MAXP) {
                acumuladorPouso -= 1f
                val alvo = alvos[rnd.nextInt(alvos.size)]
                if (!retangulo(alvo, caixa)) continue
                val i = nPousando++
                px[i] = caixa.left + 8 * d + rnd.nextFloat() * max(1f, caixa.width() - 16 * d)
                py[i] = caixa.top - (60 + rnd.nextFloat() * 220) * d
                pv[i] = (55 + rnd.nextFloat() * 45) * d
                palvo[i] = alvo
            }
        }
        var i = 0
        while (i < nPousando) {
            py[i] += pv[i] * dt
            px[i] += sin((py[i] / (30 * d)).toDouble()).toFloat() * 12 * d * dt
            val alvo = palvo[i]
            val chegou = alvo != null && retangulo(alvo, caixa) && py[i] >= caixa.top - (pilhas[alvo]?.altura ?: 0f) * 0.7f
            if (alvo == null || chegou || py[i] > height) {
                if (chegou) pilhas[alvo!!]?.let { it.altura = min(max, it.altura + max * 0.06f) }
                val u = --nPousando
                px[i] = px[u]; py[i] = py[u]; pv[i] = pv[u]; palvo[i] = palvo[u]; palvo[u] = null
                continue
            }
            i++
        }
        // Pedaços caindo
        var k = 0
        while (k < nCaindo) {
            qt[k] += dt
            qvy[k] += 900 * d * dt
            qx[k] += qvx[k] * dt; qy[k] += qvy[k] * dt
            if (qt[k] > qvida[k] || qy[k] > height + 20 * d) {
                val u = --nCaindo
                qx[k] = qx[u]; qy[k] = qy[u]; qvx[k] = qvx[u]; qvy[k] = qvy[u]; qt[k] = qt[u]; qvida[k] = qvida[u]
                continue
            }
            k++
        }
    }

    /** O item [v] (ou o item que contém [v]) foi clicado/aberto/focado: o que acumulou cai. */
    fun derrubar(v: View, motivo: String) {
        val a = cfg ?: return
        if (motivo !in a.cairAo) return
        var alvo: View? = v
        while (alvo != null && !pilhas.containsKey(alvo)) alvo = alvo.parent as? View
        if (alvo == null) {
            // Clicou num filho de um item: procura entre os itens o que contém a vista.
            alvo = alvos.firstOrNull { pai -> var p: Any? = v; var achou = false; while (p is View) { if (p === pai) { achou = true; break }; p = p.parent }; achou }
        }
        val p = alvo?.let { pilhas[it] } ?: return
        if (!retangulo(alvo, caixa) || p.altura < 1.5f * d) { p.altura = 0f; return }
        val pedacos = (caixa.width() / (6 * d) * (p.altura / (a.alturaMax.toFloat() * d))).toInt().coerceIn(8, 60)
        repeat(pedacos) {
            if (nCaindo >= MAXQ) return@repeat
            val j = nCaindo++
            qx[j] = caixa.left + rnd.nextFloat() * caixa.width()
            qy[j] = caixa.top - rnd.nextFloat() * p.altura
            qvx[j] = (rnd.nextFloat() - 0.5f) * 140 * d
            qvy[j] = -(40 + rnd.nextFloat() * 160) * d
            qt[j] = 0f; qvida[j] = 1.4f + rnd.nextFloat() * 0.6f
        }
        p.altura = 0f
    }

    // ---- desenho ----

    override fun onDraw(cv: Canvas) {
        val a = cfg ?: return
        val claro = corBase
        val escuro = misturar(corBase, 0xFF8FB4D8.toInt(), 0.45f)
        val tempo = SystemClock.uptimeMillis() / 1000f
        for (v in alvos) {
            val p = pilhas[v] ?: continue
            if (p.altura < 0.8f * d || !retangulo(v, caixa)) continue
            pilha(cv, caixa, p, claro, escuro, a, tempo)
        }
        tinta.shader = null
        tinta.color = claro
        for (i in 0 until nPousando) cv.drawCircle(px[i], py[i], 2.4f * d, tinta)
        for (k in 0 until nCaindo) {
            tinta.alpha = (255 * (1 - qt[k] / qvida[k]).coerceIn(0f, 1f)).toInt()
            cv.drawCircle(qx[k], qy[k], (2.2f + (k % 3)) * d, tinta)
        }
        tinta.alpha = 255
    }

    private fun pilha(cv: Canvas, r: RectF, p: Pilha, claro: Int, escuro: Int, a: Acumulo, tempo: Float) {
        val h = p.altura
        val raio = min(14 * d, r.height() / 4)
        val esq = r.left - 1.5f * d; val dir = r.right + 1.5f * d
        val topo = r.top
        // Montinho irregular: altura varia ao longo do item, mais alto no meio.
        caminho.reset()
        caminho.moveTo(esq, topo + raio * 0.35f)
        val passos = max(6, (r.width() / (18 * d)).toInt())
        var xAnt = esq; var yAnt = topo + raio * 0.35f
        for (s in 0..passos) {
            val f = s / passos.toFloat()
            val x = esq + (dir - esq) * f
            val forma = sin(f * Math.PI).toFloat().let { 0.55f + 0.45f * it }
            val ruido = 0.82f + 0.18f * sin(p.semente + f * 9.7f) * sin(p.semente * 0.37f + f * 4.3f)
            val y = topo - h * forma * ruido + (if (s == 0 || s == passos) raio * 0.3f else 0f)
            caminho.quadTo(xAnt, yAnt, (xAnt + x) / 2, (yAnt + y) / 2)
            xAnt = x; yAnt = y
        }
        caminho.lineTo(dir, topo + raio * 0.35f)
        // Base acompanha os cantos arredondados do item e escorre um pouco pela borda.
        caminho.quadTo(dir, topo + 2 * d, dir - raio * 0.6f, topo + 2.5f * d)
        caminho.lineTo(esq + raio * 0.6f, topo + 2.5f * d)
        caminho.quadTo(esq, topo + 2 * d, esq, topo + raio * 0.35f)
        caminho.close()
        // Sombra azulada embaixo (dá volume) e corpo com degradê.
        sombra.color = 0x33000000
        cv.save(); cv.translate(0f, 2f * d); cv.drawPath(caminho, sombra); cv.restore()
        val tex = textura
        tinta.shader = if (tex != null) BitmapShader(tex, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT)
        else LinearGradient(0f, topo - h, 0f, topo + 3 * d, claro, escuro, Shader.TileMode.CLAMP)
        cv.drawPath(caminho, tinta)
        tinta.shader = null
        // Cintilado
        if (a.brilho > 0) {
            tinta.color = 0xFFFFFFFF.toInt()
            val n = (r.width() / (40 * d)).toInt().coerceAtLeast(1)
            for (s in 0 until n) {
                val fase = sin(tempo * 2.3f + p.semente + s * 1.7f)
                if (fase < 0.75f) continue
                val x = r.left + (s + 0.5f) / n * r.width()
                tinta.alpha = (255 * a.brilho.toFloat() * (fase - 0.75f) * 4).toInt().coerceIn(0, 255)
                cv.drawCircle(x, topo - h * 0.55f, 1.6f * d, tinta)
            }
            tinta.alpha = 255
        }
    }

    private fun misturar(a: Int, b: Int, t: Float): Int {
        fun c(x: Int, s: Int) = (x shr s) and 0xFF
        fun m(s: Int) = (c(a, s) + (c(b, s) - c(a, s)) * t).toInt().coerceIn(0, 255)
        return (0xFF shl 24) or (m(16) shl 16) or (m(8) shl 8) or m(0)
    }
}
