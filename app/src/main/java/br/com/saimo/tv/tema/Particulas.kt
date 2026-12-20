package br.com.saimo.tv.tema

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.os.SystemClock
import android.view.Choreographer
import android.view.View
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.random.Random

/**
 * Efeitos de fundo (seção 11 do guia) e de botão (seção 12) desenhados num
 * Canvas, sem alocar nada por quadro: as partículas vivem em vetores fixos.
 *
 * - Para sozinho quando a tela some (fora da janela, invisível) e não roda
 *   durante o vídeo (o Pintor nem cria a vista no player).
 * - Mede os quadros: abaixo de 45 qps por 3 s (TV) corta as partículas pela
 *   metade, e na segunda vez desliga o fundo animado ([aoPesar], seção 17.3).
 */
@SuppressLint("ViewConstructor")
class Particulas(context: Context, private val tv: Boolean, private val imagens: (String) -> Bitmap?) : View(context) {

    private val d = resources.displayMetrics.density
    private val rnd = Random(SystemClock.uptimeMillis())
    private val tinta = Paint(Paint.ANTI_ALIAS_FLAG)
    private val traco = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }
    private val caminho = Path()
    private val caixa = RectF()

    /** Chamado quando a proteção de desempenho reduz (nível 1) ou desliga (nível 2). */
    var aoPesar: ((Int) -> Unit)? = null

    // ---- partículas (vetores fixos) ----
    private val MAX = 900
    private val px = FloatArray(MAX); private val py = FloatArray(MAX)
    private val vx = FloatArray(MAX); private val vy = FloatArray(MAX)
    private val tam = FloatArray(MAX); private val alfa = FloatArray(MAX)
    private val rot = FloatArray(MAX); private val vrot = FloatArray(MAX)
    private val fase = FloatArray(MAX); private val vida = FloatArray(MAX); private val vidaMax = FloatArray(MAX)
    private val cor = IntArray(MAX); private val dono = IntArray(MAX) { -1 }
    private var usadas = 0

    private class Emissor(
        val forma: String, val fundo: Boolean, val config: EfeitoFundo?, val botao: EfeitoBotao?,
        val area: RectF, var restante: Float, val bitmap: Bitmap?, val cores: IntArray,
        var alvo: Int, var proximoEvento: Float = 0f, var tempo: Float = 0f,
        /** Passante: o emissor das faíscas do rastro. */
        var rastro: Emissor? = null,
        /** Passante com texto: os pontos das letras (x, y, x, y…) em ordem de passagem. */
        var letras: FloatArray? = null,
        var proximaLetra: Int = 0,
    )
    private val emissores = ArrayList<Emissor>()
    private var fatorFundo = 1f

    // ---- quadro a quadro ----
    private var ultimo = 0L
    private var rodando = false
    private var lentoDesde = 0L
    private var nivelPeso = 0
    private var mediaQuadro = 16f

    private val quadro = object : Choreographer.FrameCallback {
        override fun doFrame(agora: Long) {
            if (!rodando) return
            val dt = if (ultimo == 0L) 0.016f else ((agora - ultimo) / 1e9f).coerceIn(0.001f, 0.05f)
            if (ultimo != 0L) vigiar((agora - ultimo) / 1e6f)
            ultimo = agora
            passo(dt)
            invalidate()
            if (emissores.isEmpty() && usadas == 0) parar() else Choreographer.getInstance().postFrameCallback(this)
        }
    }

    private fun vigiar(ms: Float) {
        mediaQuadro = mediaQuadro * 0.9f + ms * 0.1f
        val limite = if (tv) 22.2f else 20f // 45 qps na TV, 50 no celular
        val agora = SystemClock.uptimeMillis()
        if (mediaQuadro > limite) {
            if (lentoDesde == 0L) lentoDesde = agora
            if (agora - lentoDesde > 3000 && nivelPeso < 2) {
                nivelPeso++
                lentoDesde = 0L
                mediaQuadro = 16f
                if (nivelPeso == 1) reduzirFundo() else emissores.removeAll { it.fundo }
                aoPesar?.invoke(nivelPeso)
            }
        } else lentoDesde = 0L
    }

    private fun reduzirFundo() {
        fatorFundo *= 0.5f
        for ((i, e) in emissores.withIndex()) if (e.fundo) e.alvo = max(1, (e.alvo * 0.5f).toInt())
        for (i in 0 until usadas) {
            val e = emissores.getOrNull(dono[i]) ?: continue
            if (e.fundo && i % 2 == 0) vida[i] = vidaMax[i] + 1
        }
    }

    fun iniciar() {
        if (rodando || !isAttachedToWindow) return
        rodando = true
        ultimo = 0L
        Choreographer.getInstance().postFrameCallback(quadro)
    }

    fun parar() {
        rodando = false
        Choreographer.getInstance().removeFrameCallback(quadro)
    }

    override fun onAttachedToWindow() { super.onAttachedToWindow(); if (emissores.isNotEmpty()) iniciar() }
    override fun onDetachedFromWindow() { parar(); super.onDetachedFromWindow() }
    override fun onVisibilityAggregated(isVisible: Boolean) {
        super.onVisibilityAggregated(isVisible)
        if (isVisible && emissores.isNotEmpty()) iniciar() else if (!isVisible) parar()
    }

    // ---- API ----

    fun definirFundo(efeitos: List<EfeitoFundo>, nivel: Int) {
        emissores.removeAll { it.fundo }
        usadas = 0
        nivelPeso = nivel
        fatorFundo = if (nivel >= 1) 0.5f else 1f
        if (nivel >= 2) return
        for (e in efeitos) {
            val forma = e.efeito
            val alvo = if (forma == "passante") 1 else max(1, (e.quantidade * fatorFundo).toInt())
            val em = Emissor(forma, true, e, null, RectF(), 0f, e.imagem?.let(imagens), coresDe(e.cor, e.cores, forma), alvo)
            if (forma == "passante") {
                em.proximoEvento = 2.5f // a primeira passagem vem logo
                val r = Emissor("rastro", true, e, null, RectF(), 0f, null,
                    if (e.cores.isNotEmpty()) e.cores.map { Cores.argb(it) }.toIntArray() else intArrayOf(0xFFFDE68A.toInt(), 0xFFFFFFFF.toInt(), 0xFFFBBF24.toInt()), 0)
                em.rastro = r
                emissores += em
                emissores += r
            } else emissores += em
        }
        if (emissores.isNotEmpty()) iniciar()
    }

    /** Dispara um efeito de botão em cima de [alvo] (coordenadas desta vista). */
    fun explodir(e: EfeitoBotao, alvo: RectF) {
        if (e.efeito == "pulso" || e.efeito == "tremer") return // feitos na própria vista pelo Pintor
        val area = if (e.alcance == "tela") RectF(0f, 0f, width.toFloat(), height.toFloat()) else RectF(alvo)
        val em = Emissor(e.efeito, false, null, e, area, e.duracao.toFloat(), e.imagem?.let(imagens),
            coresDe(e.cor, e.cores, e.efeito), e.quantidade)
        emissores += em
        // Explosões soltam tudo de uma vez; fogo, neve e fumaça vão soltando enquanto duram.
        if (e.efeito in setOf("confete", "faiscas", "estrelas", "coracoes", "bolhas", "personalizado")) {
            repeat(e.quantidade) { nascer(emissores.size - 1, em) }
        }
        iniciar()
    }

    private fun coresDe(c: Any?, lista: List<String>, forma: String): IntArray {
        if (lista.isNotEmpty()) return lista.map { Cores.argb(it) }.toIntArray()
        return when (c) {
            is String -> intArrayOf(Cores.argb(c))
            is Gradiente -> c.cores.map { Cores.argb(it) }.toIntArray()
            else -> when (forma) {
                "fogo", "brasas" -> intArrayOf(0xFFFDE047.toInt(), 0xFFF97316.toInt(), 0xFFDC2626.toInt())
                "confete", "fogosArtificio" -> intArrayOf(0xFFF43F5E.toInt(), 0xFF38BDF8.toInt(), 0xFFFACC15.toInt(), 0xFF22C55E.toInt(), 0xFFA78BFA.toInt())
                "coracoes" -> intArrayOf(0xFFF43F5E.toInt())
                "vagalumes" -> intArrayOf(0xFFFDE68A.toInt())
                "folhas" -> intArrayOf(0xFFF59E0B.toInt(), 0xFFB45309.toInt(), 0xFF84CC16.toInt())
                "petalas" -> intArrayOf(0xFFFBCFE8.toInt(), 0xFFF9A8D4.toInt())
                "aurora" -> intArrayOf(0xFF22D3EE.toInt(), 0xFF34D399.toInt(), 0xFFA78BFA.toInt())
                "matrix" -> intArrayOf(0xFF22C55E.toInt())
                "fumaca", "nevoa", "poeira" -> intArrayOf(0xFFCBD5E1.toInt())
                "raio" -> intArrayOf(0xFFE0F2FE.toInt())
                else -> intArrayOf(0xFFFFFFFF.toInt())
            }
        }
    }

    // ---- simulação ----

    private fun nascer(idx: Int, e: Emissor) {
        if (usadas >= MAX) return
        val i = usadas++
        dono[i] = idx
        val w = width.toFloat().coerceAtLeast(1f); val h = height.toFloat().coerceAtLeast(1f)
        val c = e.config; val b = e.botao
        val vel = ((c?.velocidade ?: 1.0).toFloat()) * h / 9f
        val (tmin, tmax) = c?.tamanho ?: (2.0 to 6.0)
        tam[i] = ((tmin + rnd.nextDouble() * (tmax - tmin)) * d).toFloat()
        val (omin, omax) = c?.opacidade ?: (0.6 to 1.0)
        alfa[i] = (omin + rnd.nextDouble() * (omax - omin)).toFloat()
        rot[i] = rnd.nextFloat() * 360f; vrot[i] = (rnd.nextFloat() - 0.5f) * 180f
        fase[i] = rnd.nextFloat() * 6.28f
        cor[i] = e.cores[rnd.nextInt(e.cores.size)]
        vida[i] = 0f; vidaMax[i] = 9999f
        val vento = ((c?.extra?.get("vento") as? Double) ?: 0.0).toFloat()
        when (e.forma) {
            "neve", "folhas", "petalas", "confete", "coracoes" -> if (e.fundo) {
                px[i] = rnd.nextFloat() * w; py[i] = if (vidaInicial) rnd.nextFloat() * h else -tam[i] * 2
                vy[i] = vel * (0.35f + rnd.nextFloat() * 0.5f) * if (e.forma == "coracoes") -1f else 1f
                if (e.forma == "coracoes") py[i] = if (vidaInicial) rnd.nextFloat() * h else h + tam[i] * 2
                vx[i] = vento * vel * 0.5f
                if (e.forma == "confete") tam[i] = max(tam[i], 5 * d)
            } else explosao(i, e)
            "chuva" -> { px[i] = rnd.nextFloat() * w * 1.2f - w * 0.1f; py[i] = if (vidaInicial) rnd.nextFloat() * h else -20 * d
                vy[i] = vel * 3.2f; vx[i] = vel * 0.6f * sin(Math.toRadians(((c?.extra?.get("angulo") as? Double) ?: 15.0)).toFloat()) }
            "meteoros" -> {
                px[i] = w * (0.3f + rnd.nextFloat() * 0.9f); py[i] = -20 * d - rnd.nextFloat() * h * 0.2f
                val ang = Math.toRadians(((c?.extra?.get("angulo") as? Double) ?: 215.0)).toFloat()
                vx[i] = cos(ang) * vel * 4f; vy[i] = -sin(ang) * vel * 4f
                if (vy[i] < 0) vy[i] = -vy[i]
                tam[i] = max(tam[i], 2 * d)
                vidaMax[i] = 3f
            }
            "estrelas", "poeira", "vagalumes" -> {
                px[i] = rnd.nextFloat() * w; py[i] = rnd.nextFloat() * h
                vx[i] = (rnd.nextFloat() - 0.5f) * vel * if (e.forma == "estrelas") 0f else 0.15f
                vy[i] = (rnd.nextFloat() - 0.5f) * vel * if (e.forma == "estrelas") 0f else 0.15f
            }
            "bolhas", "brasas" -> if (e.fundo || e.forma == "brasas") {
                px[i] = rnd.nextFloat() * w; py[i] = if (vidaInicial) rnd.nextFloat() * h else h + tam[i] * 2
                vy[i] = -vel * (0.3f + rnd.nextFloat() * 0.4f); vx[i] = vento * vel * 0.3f
            } else explosao(i, e)
            "matrix" -> { px[i] = (rnd.nextInt((w / (14 * d)).toInt().coerceAtLeast(1)) * 14 * d); py[i] = if (vidaInicial) rnd.nextFloat() * h else -20 * d
                vy[i] = vel * (1.2f + rnd.nextFloat()); tam[i] = 14 * d; fase[i] = rnd.nextInt(32).toFloat() }
            "fogosArtificio" -> { explosaoEm(i, e, rnd.nextFloat() * w, h * (0.15f + rnd.nextFloat() * 0.4f), vel * 1.4f); vidaMax[i] = 1.8f }
            "personalizado" -> if (e.fundo) {
                val dir = c?.extra?.get("direcao") as? String ?: "cair"
                px[i] = rnd.nextFloat() * w
                py[i] = when { vidaInicial -> rnd.nextFloat() * h; dir == "subir" -> h + tam[i] * 2; else -> -tam[i] * 2 }
                vy[i] = when (dir) { "subir" -> -vel * 0.5f; "flutuar", "lado" -> (rnd.nextFloat() - 0.5f) * vel * 0.2f; else -> vel * 0.5f }
                vx[i] = if (dir == "lado") vel * 0.5f else vento * vel * 0.4f
            } else explosao(i, e)
            "passante" -> {
                val dir = c?.extra?.get("direcao") as? String ?: "direita"
                val pct = ((c?.tamanho?.first ?: 14.0).coerceIn(5.0, 40.0) / 100.0).toFloat()
                tam[i] = h * pct
                val larg = tam[i] * (e.bitmap?.let { it.width.toFloat() / it.height } ?: 2.5f)
                val alt = (c?.extra?.get("altura") as? List<*>)?.mapNotNull { (it as? Number)?.toFloat() }?.takeIf { it.size == 2 } ?: listOf(0.08f, 0.3f)
                vy[i] = h * (alt[0] + rnd.nextFloat() * (alt[1] - alt[0])) + tam[i] / 2 // guarda a altura de base
                py[i] = vy[i]
                val vel = w / (13f / (c?.velocidade ?: 1.0).toFloat())
                if (dir == "esquerda") { px[i] = w + larg; vx[i] = -vel } else { px[i] = -larg; vx[i] = vel }
                rot[i] = larg // guarda a largura
                alfa[i] = 1f
                e.letras = (c?.extra?.get("texto") as? String)?.takeIf { it.isNotBlank() }?.let { pontosDoTexto(it.take(20), w, vy[i] + tam[i] * 0.55f, tam[i], dir == "esquerda") }
                e.proximaLetra = 0
            }
            "rastro" -> {}
            // ---- só botão ----
            "fogo" -> {
                val a = e.area
                px[i] = a.left + rnd.nextFloat() * a.width(); py[i] = a.bottom - rnd.nextFloat() * a.height() * 0.3f
                val crescer = b?.extra?.get("crescer") == true
                val altura = ((b?.extra?.get("altura") as? Double) ?: 1.5).toFloat()
                val forca = if (crescer) 0.5f + 1.5f * (e.tempo / (b?.duracao?.toFloat() ?: 1f)).coerceIn(0f, 1f) else 1f
                vy[i] = -a.height() * altura * forca * (1.2f + rnd.nextFloat())
                vx[i] = (rnd.nextFloat() - 0.5f) * a.height() * 0.4f
                tam[i] = a.height() * (0.18f + rnd.nextFloat() * 0.2f) * forca.coerceAtMost(1.6f)
                vidaMax[i] = 0.55f + rnd.nextFloat() * 0.35f
            }
            "fumaca" -> { val a = e.area; px[i] = a.centerX() + (rnd.nextFloat() - 0.5f) * a.width() * 0.6f; py[i] = a.top
                vy[i] = -a.height() * (0.6f + rnd.nextFloat() * 0.5f); vx[i] = (rnd.nextFloat() - 0.5f) * a.height() * 0.3f
                tam[i] = a.height() * 0.25f; vidaMax[i] = 1.4f }
            else -> explosao(i, e)
        }
        if (!e.fundo && e.forma == "neve") {
            val a = e.area
            if (b?.alcance == "tela") { px[i] = rnd.nextFloat() * w; py[i] = -10 * d - rnd.nextFloat() * h * 0.3f; vy[i] = h / 5f * (0.6f + rnd.nextFloat() * 0.6f) }
            else { px[i] = a.left + rnd.nextFloat() * a.width(); py[i] = a.bottom; vy[i] = a.height() * (0.8f + rnd.nextFloat()) }
            vx[i] = (rnd.nextFloat() - 0.5f) * 20 * d
            tam[i] = (2 + rnd.nextFloat() * 4) * d
            vidaMax[i] = b?.duracao?.toFloat()?.plus(0.5f) ?: 2f
        }
    }

    private var vidaInicial = false

    private fun explosao(i: Int, e: Emissor) = explosaoEm(i, e, e.area.centerX(), e.area.centerY(), max(e.area.height(), 40 * d) * 3f)

    private fun explosaoEm(i: Int, e: Emissor, x: Float, y: Float, forca: Float) {
        val ang = rnd.nextFloat() * 6.283f
        val v = forca * (0.3f + rnd.nextFloat() * 0.7f) * ((e.botao?.intensidade ?: 0.6).toFloat() + 0.4f)
        px[i] = x; py[i] = y
        vx[i] = cos(ang) * v; vy[i] = sin(ang) * v - forca * 0.3f
        if (e.forma in setOf("coracoes", "bolhas")) vy[i] = -abs(vy[i])
        tam[i] = (if (e.forma == "confete") 6 else if (e.forma == "faiscas") 2 else 9) * d * (0.7f + rnd.nextFloat() * 0.6f)
        vidaMax[i] = (e.botao?.duracao?.toFloat() ?: 1.5f).coerceAtLeast(0.6f)
    }

    private fun passo(dt: Float) {
        val w = width.toFloat(); val h = height.toFloat()
        if (w <= 0f || h <= 0f) return
        // Emissores: mantêm o alvo (fundo) ou soltam durante a duração (botão).
        val vivas = IntArray(emissores.size)
        for (i in 0 until usadas) if (dono[i] in vivas.indices) vivas[dono[i]]++
        for ((idx, e) in emissores.withIndex()) {
            e.tempo += dt
            if (e.fundo) {
                if (e.forma in FORMAS_SEM_PARTICULA || e.forma == "rastro") continue
                if (e.forma == "passante") {
                    if (vivas[idx] == 0) {
                        e.proximoEvento -= dt
                        if (e.proximoEvento <= 0f) {
                            nascer(idx, e)
                            val iv = (e.config?.extra?.get("intervalo") as? List<*>)?.mapNotNull { (it as? Number)?.toFloat() }
                            e.proximoEvento = if (iv != null && iv.size == 2) iv[0] + rnd.nextFloat() * (iv[1] - iv[0]) else 10f + rnd.nextFloat() * 10f
                        }
                    }
                    continue
                }
                if (e.forma == "meteoros") {
                    e.proximoEvento -= dt
                    if (e.proximoEvento <= 0f && vivas[idx] < e.alvo) {
                        nascer(idx, e)
                        val iv = (e.config?.extra?.get("intervalo") as? List<*>)?.mapNotNull { (it as? Number)?.toFloat() }
                        e.proximoEvento = if (iv != null && iv.size == 2) iv[0] + rnd.nextFloat() * (iv[1] - iv[0]) else 2f + rnd.nextFloat() * 4f
                    }
                    continue
                }
                if (e.forma == "fogosArtificio") {
                    e.proximoEvento -= dt
                    if (e.proximoEvento <= 0f) {
                        val cx = rnd.nextFloat() * w; val cy = h * (0.15f + rnd.nextFloat() * 0.4f)
                        repeat(min(e.alvo, 40)) { if (usadas < MAX) { nascer(idx, e); px[usadas - 1] = cx; py[usadas - 1] = cy
                            val a = rnd.nextFloat() * 6.283f; val v = h * 0.25f * (0.4f + rnd.nextFloat() * 0.6f)
                            vx[usadas - 1] = cos(a) * v; vy[usadas - 1] = sin(a) * v } }
                        val iv = (e.config?.extra?.get("intervalo") as? List<*>)?.mapNotNull { (it as? Number)?.toFloat() }
                        e.proximoEvento = if (iv != null && iv.size == 2) iv[0] + rnd.nextFloat() * (iv[1] - iv[0]) else 1.5f + rnd.nextFloat() * 2f
                    }
                    continue
                }
                vidaInicial = e.tempo < 0.05f
                var falta = e.alvo - vivas[idx]
                while (falta-- > 0 && usadas < MAX) nascer(idx, e)
                vidaInicial = false
            } else {
                e.restante -= dt
                if (e.restante > 0f && e.forma in setOf("fogo", "neve", "fumaca")) {
                    val taxa = (e.botao?.quantidade ?: 20) * (if (e.forma == "fogo") 3f else 1.2f)
                    e.proximoEvento += taxa * dt
                    while (e.proximoEvento >= 1f && usadas < MAX) { nascer(idx, e); e.proximoEvento -= 1f }
                }
            }
        }
        // Partículas
        var i = 0
        while (i < usadas) {
            val e = emissores.getOrNull(dono[i])
            vida[i] += dt
            if (e == null) { remover(i); continue }
            val c = e.config
            when (e.forma) {
                "neve", "folhas", "petalas" -> if (e.fundo) {
                    val balanco = ((c?.extra?.get("balanco") as? Double) ?: 0.5).toFloat()
                    px[i] += (vx[i] + sin(vida[i] * 1.3f + fase[i]) * 18 * d * balanco) * dt
                    py[i] += vy[i] * dt
                    rot[i] += vrot[i] * dt * (((c?.extra?.get("giro") as? Double) ?: 0.6).toFloat())
                } else { px[i] += vx[i] * dt; py[i] += vy[i] * dt }
                "fogo" -> { px[i] += vx[i] * dt; py[i] += vy[i] * dt; vy[i] *= 0.96f }
                "passante" -> {
                    px[i] += vx[i] * dt
                    val balanco = ((c?.extra?.get("balanco") as? Double) ?: 0.4).toFloat()
                    py[i] = vy[i] + sin(vida[i] * 1.6f + fase[i]) * h * 0.025f * balanco
                    // Texto se formando atrás da figura: acende os pontos por onde ela já passou.
                    val pts = e.letras
                    val r0 = e.rastro
                    if (pts != null && r0 != null) {
                        val cauda = if (vx[i] > 0) px[i] - rot[i] * 0.4f else px[i] + rot[i] * 0.4f
                        val ri = emissores.indexOf(r0)
                        while (e.proximaLetra * 2 < pts.size && usadas < MAX &&
                            (if (vx[i] > 0) pts[e.proximaLetra * 2] <= cauda else pts[e.proximaLetra * 2] >= cauda)) {
                            val j = usadas
                            nascer(ri, r0)
                            px[j] = pts[e.proximaLetra * 2]; py[j] = pts[e.proximaLetra * 2 + 1]
                            vx[j] = 0f; vy[j] = 0f
                            tam[j] = (1.6f + rnd.nextFloat() * 1.2f) * d
                            alfa[j] = 1f
                            vidaMax[j] = 5f + rnd.nextFloat() * 1.5f
                            fase[j] = -1f // marca: ponto de letra (fica parado e pisca)
                            e.proximaLetra++
                        }
                    }
                    // Faíscas do rastro saem de trás da figura.
                    val rastro = ((c?.extra?.get("rastro") as? Double) ?: 0.6).toFloat()
                    val r = e.rastro
                    if (r != null && rastro > 0f) {
                        r.proximoEvento += dt * 70f * rastro
                        val ri = emissores.indexOf(r)
                        while (r.proximoEvento >= 1f && usadas < MAX) {
                            r.proximoEvento -= 1f
                            val j = usadas
                            nascer(ri, r)
                            val tras = if (vx[i] > 0) px[i] - rot[i] * 0.45f else px[i] + rot[i] * 0.45f
                            px[j] = tras + (rnd.nextFloat() - 0.5f) * tam[i] * 0.3f
                            py[j] = py[i] + tam[i] * (0.05f + (rnd.nextFloat() - 0.5f) * 0.3f)
                            vx[j] = -vx[i] * 0.05f + (rnd.nextFloat() - 0.5f) * 20 * d
                            vy[j] = (10 + rnd.nextFloat() * 30) * d
                            tam[j] = (1.5f + rnd.nextFloat() * 2.5f) * d
                            alfa[j] = 1f
                            vidaMax[j] = 0.9f + rnd.nextFloat() * 0.8f
                        }
                    }
                }
                "fumaca" -> { px[i] += vx[i] * dt; py[i] += vy[i] * dt; tam[i] += 40 * d * dt }
                "confete", "faiscas", "estrelas", "coracoes", "bolhas", "personalizado", "fogosArtificio" -> {
                    if (!e.fundo || e.forma == "fogosArtificio") {
                        vy[i] += (if (e.forma in setOf("coracoes", "bolhas")) -60f else 420f) * d * dt * (if (e.forma == "fogosArtificio") 0.25f else 1f)
                        vx[i] *= 0.985f
                    }
                    px[i] += vx[i] * dt; py[i] += vy[i] * dt; rot[i] += vrot[i] * dt * 2
                    if (e.fundo && e.forma != "fogosArtificio") px[i] += sin(vida[i] + fase[i]) * 10 * d * dt
                }
                else -> { px[i] += vx[i] * dt; py[i] += vy[i] * dt }
            }
            val margem = if (e.forma == "passante") rot[i] + 20 * d else 80 * d
            val fora = px[i] < -margem || px[i] > w + margem || py[i] < -h * 0.4f - 80 * d || py[i] > h + 80 * d
            if (vida[i] > vidaMax[i] || (fora && vida[i] > 0.2f && e.forma !in setOf("estrelas", "poeira", "vagalumes"))) { remover(i); continue }
            if (e.forma in setOf("poeira", "vagalumes")) {
                if (px[i] < 0) px[i] += w; if (px[i] > w) px[i] -= w; if (py[i] < 0) py[i] += h; if (py[i] > h) py[i] -= h
            }
            i++
        }
        // Tira os efeitos de botão que acabaram (e as partículas deles) e reindexa os donos.
        val acabados = emissores.indices.filter { !emissores[it].fundo && emissores[it].restante <= -3f }.toSet()
        if (acabados.isNotEmpty()) {
            var k = 0
            while (k < usadas) if (dono[k] in acabados) remover(k) else k++
            val novo = IntArray(emissores.size) { -1 }
            var n = 0
            for (idx in emissores.indices) if (idx !in acabados) novo[idx] = n++
            for (q in 0 until usadas) dono[q] = novo[dono[q]]
            for (idx in acabados.sortedDescending()) emissores.removeAt(idx)
        }
    }

    private fun remover(i: Int) {
        val u = --usadas
        if (i != u) {
            px[i] = px[u]; py[i] = py[u]; vx[i] = vx[u]; vy[i] = vy[u]; tam[i] = tam[u]; alfa[i] = alfa[u]
            rot[i] = rot[u]; vrot[i] = vrot[u]; fase[i] = fase[u]; vida[i] = vida[u]; vidaMax[i] = vidaMax[u]
            cor[i] = cor[u]; dono[i] = dono[u]
        }
    }

    // ---- desenho ----

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat(); val h = height.toFloat()
        for (e in emissores) desenharCampo(canvas, e, w, h)
        for (i in 0 until usadas) {
            val e = emissores.getOrNull(dono[i]) ?: continue
            desenharParticula(canvas, i, e)
        }
    }

    /** Efeitos que não são partículas soltas: aurora, névoa, ondas, gradiente vivo, e os de botão sem partícula. */
    private fun desenharCampo(cv: Canvas, e: Emissor, w: Float, h: Float) {
        val t = e.tempo
        when (e.forma) {
            "aurora" -> for (k in e.cores.indices) {
                caminho.reset()
                val base = h * (0.18f + 0.08f * k)
                val amp = h * 0.06f * (((e.config?.extra?.get("amplitude") as? Double) ?: 0.6).toFloat() + 0.2f)
                caminho.moveTo(0f, base)
                var x = 0f
                while (x <= w) { caminho.lineTo(x, base + sin(x / w * 6.28f * 1.5f + t * 0.4f + k) * amp); x += w / 40 }
                caminho.lineTo(w, base + h * 0.25f); caminho.lineTo(0f, base + h * 0.25f); caminho.close()
                tinta.shader = LinearGradient(0f, base - amp, 0f, base + h * 0.25f, comAlfa(e.cores[k], 0.35f), 0, Shader.TileMode.CLAMP)
                cv.drawPath(caminho, tinta); tinta.shader = null
            }
            "nevoa" -> { val dens = ((e.config?.extra?.get("densidade") as? Double) ?: 0.5).toFloat()
                for (k in 0 until 5) {
                    val cx = ((k * 0.27f + t * 0.015f * (k + 1)) % 1.3f - 0.15f) * w; val cy = h * (0.3f + 0.12f * k)
                    tinta.shader = RadialGradient(cx, cy, w * 0.35f, comAlfa(e.cores[0], 0.12f * dens + 0.04f), 0, Shader.TileMode.CLAMP)
                    cv.drawCircle(cx, cy, w * 0.35f, tinta); tinta.shader = null
                } }
            "ondas" -> { val alt = h * 0.12f * (((e.config?.extra?.get("altura") as? Double) ?: 0.5).toFloat() + 0.3f)
                for (k in 0 until 3) {
                    caminho.reset(); caminho.moveTo(0f, h)
                    var x = 0f
                    while (x <= w) { caminho.lineTo(x, h - alt + sin(x / w * 12f + t * (0.8f + k * 0.3f) + k) * alt * 0.25f + k * alt * 0.2f); x += w / 40 }
                    caminho.lineTo(w, h); caminho.close()
                    tinta.color = comAlfa(e.cores[0], 0.18f); cv.drawPath(caminho, tinta)
                } }
            "gradienteVivo" -> { val ciclo = ((e.config?.extra?.get("ciclo") as? Double) ?: 8.0).toFloat()
                val cs = if (e.cores.size >= 2) e.cores else intArrayOf(0xFF1E3A8A.toInt(), 0xFF7C3AED.toInt())
                val p = (t / ciclo) % 1f
                val a = cs[(p * cs.size).toInt() % cs.size]; val b = cs[((p * cs.size).toInt() + 1) % cs.size]
                tinta.shader = LinearGradient(0f, 0f, w, h, comAlfa(a, 0.35f), comAlfa(b, 0.35f), Shader.TileMode.CLAMP)
                cv.drawRect(0f, 0f, w, h, tinta); tinta.shader = null }
            "onda" -> { val p = (t / (e.botao?.duracao?.toFloat() ?: 0.8f)).coerceIn(0f, 1f)
                traco.color = comAlfa(e.cores[0], (1 - p) * 0.8f); traco.strokeWidth = 3 * d
                cv.drawCircle(e.area.centerX(), e.area.centerY(), max(e.area.width(), e.area.height()) * (0.3f + p), traco) }
            "brilho" -> { val p = (t / (e.botao?.duracao?.toFloat() ?: 0.8f)).coerceIn(0f, 1f)
                val r = 24 * d * (1 + p)
                caixa.set(e.area.left - r * 0.3f, e.area.top - r * 0.3f, e.area.right + r * 0.3f, e.area.bottom + r * 0.3f)
                tinta.shader = RadialGradient(caixa.centerX(), caixa.centerY(), max(caixa.width(), caixa.height()) * 0.7f,
                    comAlfa(e.cores[0], (1 - p) * 0.5f * (e.botao?.intensidade?.toFloat() ?: 0.6f) * 1.6f), 0, Shader.TileMode.CLAMP)
                cv.drawRoundRect(caixa, r, r, tinta); tinta.shader = null }
            "raio" -> if (t < 0.35f) {
                traco.color = comAlfa(e.cores[0], 1f - t / 0.35f); traco.strokeWidth = 3 * d
                caminho.reset(); var x = e.area.centerX() + (rnd.nextFloat() - 0.5f) * 40 * d; var y = 0f
                caminho.moveTo(x, y)
                while (y < e.area.centerY()) { y += 30 * d; x += (rnd.nextFloat() - 0.5f) * 40 * d; caminho.lineTo(x, y) }
                cv.drawPath(caminho, traco)
                tinta.color = comAlfa(e.cores[0], 0.15f * (1f - t / 0.35f)); cv.drawRect(0f, 0f, w, h, tinta)
            }
        }
    }

    private fun comAlfa(c: Int, a: Float): Int = (((c ushr 24) * a.coerceIn(0f, 1f)).toInt() shl 24) or (c and 0xFFFFFF)

    private fun desenharParticula(cv: Canvas, i: Int, e: Emissor) {
        var a = alfa[i]
        val fim = vidaMax[i]
        if (fim < 100f) a *= (1f - (vida[i] / fim)).coerceIn(0f, 1f).let { if (e.forma == "fogo") it else min(1f, it * 2f) }
        val s = tam[i]
        val brilho = (e.config?.brilho ?: 0.0).toFloat()
        when (e.forma) {
            "neve" -> { if (brilho > 0) { tinta.color = comAlfa(cor[i], a * brilho * 0.35f); cv.drawCircle(px[i], py[i], s * 2.2f, tinta) }
                tinta.color = comAlfa(cor[i], a); cv.drawCircle(px[i], py[i], s / 2, tinta) }
            "chuva" -> { traco.color = comAlfa(cor[i], a * 0.7f); traco.strokeWidth = max(1f, s / 3)
                cv.drawLine(px[i], py[i], px[i] - vx[i] * 0.03f, py[i] - vy[i] * 0.03f, traco) }
            "meteoros" -> { val rastro = ((e.config?.extra?.get("rastro") as? Double) ?: 0.7).toFloat()
                val tx = px[i] - vx[i] * 0.25f * (0.4f + rastro); val ty = py[i] - vy[i] * 0.25f * (0.4f + rastro)
                traco.shader = LinearGradient(px[i], py[i], tx, ty, comAlfa(cor[i], a), 0, Shader.TileMode.CLAMP)
                traco.strokeWidth = s; cv.drawLine(px[i], py[i], tx, ty, traco); traco.shader = null
                tinta.color = comAlfa(0xFFFFFFFF.toInt(), a); cv.drawCircle(px[i], py[i], s * 0.8f, tinta) }
            "estrelas" -> if (!e.fundo) { tinta.color = comAlfa(cor[i], a); estrela(cv, px[i], py[i], max(s, 6 * d), rot[i]) } else { val piscar = ((e.config?.extra?.get("piscar") as? Double) ?: 0.5).toFloat()
                val f = 0.4f + 1.2f * piscar * (e.config?.velocidade ?: 1.0).toFloat()
                val k = 1f - piscar * 0.8f * (0.5f + 0.5f * sin(vida[i] * f * 6.28f + fase[i]))
                if (brilho > 0) { tinta.color = comAlfa(cor[i], a * k * brilho * 0.3f); cv.drawCircle(px[i], py[i], s * 2f, tinta) }
                tinta.color = comAlfa(cor[i], a * k); cv.drawCircle(px[i], py[i], s / 2, tinta) }
            "vagalumes" -> { val k = 0.3f + 0.7f * (0.5f + 0.5f * sin(vida[i] * 2.4f + fase[i]))
                tinta.shader = RadialGradient(px[i], py[i], s * 2.5f, comAlfa(cor[i], a * k), 0, Shader.TileMode.CLAMP)
                cv.drawCircle(px[i], py[i], s * 2.5f, tinta); tinta.shader = null }
            "poeira" -> { tinta.color = comAlfa(cor[i], a * 0.5f); cv.drawCircle(px[i], py[i], s / 3, tinta) }
            "bolhas" -> { traco.color = comAlfa(cor[i], a * 0.8f); traco.strokeWidth = max(1f, d)
                cv.drawCircle(px[i], py[i], s, traco); tinta.color = comAlfa(cor[i], a * 0.15f); cv.drawCircle(px[i], py[i], s, tinta) }
            "brasas", "faiscas" -> { tinta.color = comAlfa(cor[i], a); cv.drawCircle(px[i], py[i], max(1.2f * d, s / 2), tinta)
                tinta.color = comAlfa(cor[i], a * 0.25f); cv.drawCircle(px[i], py[i], s * 1.6f, tinta) }
            "fogosArtificio" -> { tinta.color = comAlfa(cor[i], a); cv.drawCircle(px[i], py[i], 2.2f * d, tinta)
                tinta.color = comAlfa(cor[i], a * 0.3f); cv.drawCircle(px[i], py[i], 5f * d, tinta) }
            "confete" -> { cv.save(); cv.rotate(rot[i], px[i], py[i]); tinta.color = comAlfa(cor[i], a)
                cv.drawRect(px[i] - s / 2, py[i] - s / 4, px[i] + s / 2, py[i] + s / 4, tinta); cv.restore() }
            "folhas", "petalas" -> { cv.save(); cv.rotate(rot[i], px[i], py[i]); tinta.color = comAlfa(cor[i], a)
                caixa.set(px[i] - s, py[i] - s * 0.45f, px[i] + s, py[i] + s * 0.45f); cv.drawOval(caixa, tinta); cv.restore() }
            "coracoes" -> { tinta.color = comAlfa(cor[i], a); coracao(cv, px[i], py[i], max(s, 6 * d)) }
            "matrix" -> { tinta.color = comAlfa(cor[i], a); tinta.textSize = s
                val chars = (e.config?.extra?.get("caracteres") as? String)?.takeIf { it.isNotEmpty() } ?: "01アイウエオカキクケコ"
                cv.drawText(chars[(fase[i].toInt() + (vida[i] * 6).toInt()) % chars.length].toString(), px[i], py[i], tinta) }
            "fogo" -> { val p = (vida[i] / fim).coerceIn(0f, 1f)
                val c = when { p < 0.3f -> e.cores[0]; p < 0.65f -> e.cores[min(1, e.cores.size - 1)]; else -> e.cores[e.cores.size - 1] }
                val r = s * (1f - p * 0.6f)
                tinta.shader = RadialGradient(px[i], py[i], r.coerceAtLeast(1f), comAlfa(c, a * 0.9f), comAlfa(c, 0f), Shader.TileMode.CLAMP)
                cv.drawCircle(px[i], py[i], r, tinta); tinta.shader = null }
            "fumaca" -> { tinta.color = comAlfa(cor[i], a * 0.35f); cv.drawCircle(px[i], py[i], s, tinta) }
            "passante" -> {
                val b = e.bitmap
                val larg = rot[i]
                caixa.set(px[i] - larg / 2, py[i] - s / 2, px[i] + larg / 2, py[i] + s / 2)
                if (b != null) {
                    cv.save()
                    // A figura é desenhada olhando para a direita; indo para a esquerda, espelha.
                    if (vx[i] < 0) cv.scale(-1f, 1f, px[i], py[i])
                    tinta.color = 0xFFFFFFFF.toInt()
                    cv.drawBitmap(b, null, caixa, tinta)
                    cv.restore()
                } else { tinta.color = comAlfa(cor[i], a); cv.drawOval(caixa, tinta) }
            }
            "rastro" -> {
                if (fase[i] == -1f) {
                    // Ponto de letra: acende rápido, cintila e some devagar.
                    val acende = (vida[i] / 0.25f).coerceIn(0f, 1f)
                    val k = acende * (0.8f + 0.2f * sin(vida[i] * 7f + px[i]))
                    tinta.color = comAlfa(cor[i], a * k * 0.3f); cv.drawCircle(px[i], py[i], s * 2.6f, tinta)
                    tinta.color = comAlfa(0xFFFFFFFF.toInt(), a * k); cv.drawCircle(px[i], py[i], s * 0.9f, tinta)
                } else {
                    tinta.color = comAlfa(cor[i], a * 0.35f); cv.drawCircle(px[i], py[i], s * 2.2f, tinta)
                    tinta.color = comAlfa(cor[i], a); cv.drawCircle(px[i], py[i], s * 0.7f, tinta)
                }
            }
            "personalizado" -> { val b = e.bitmap
                if (b != null) { cv.save(); cv.rotate(rot[i] * (((e.config?.extra?.get("giro") as? Double) ?: 0.0).toFloat()), px[i], py[i])
                    tinta.alpha = (a * 255).toInt(); caixa.set(px[i] - s / 2, py[i] - s / 2, px[i] + s / 2, py[i] + s / 2)
                    cv.drawBitmap(b, null, caixa, tinta); tinta.alpha = 255; cv.restore() }
                else { tinta.color = comAlfa(cor[i], a); cv.drawCircle(px[i], py[i], s / 2, tinta) } }
            else -> { tinta.color = comAlfa(cor[i], a); estrela(cv, px[i], py[i], max(s, 6 * d), rot[i]) }
        }
    }

    /** Pontos que desenham [texto] centralizado na tela, na altura [y], ordenados na direção da passagem. */
    private fun pontosDoTexto(texto: String, w: Float, y: Float, alturaFigura: Float, paraEsquerda: Boolean): FloatArray {
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = alturaFigura * 0.85f
            typeface = android.graphics.Typeface.create("sans-serif", android.graphics.Typeface.BOLD)
        }
        val fm = p.fontMetrics
        val bw = (p.measureText(texto) + 4).toInt().coerceIn(8, w.toInt())
        val bh = (fm.descent - fm.ascent + 4).toInt().coerceAtLeast(8)
        val bmp = Bitmap.createBitmap(bw, bh, Bitmap.Config.ALPHA_8)
        Canvas(bmp).drawText(texto, 2f, -fm.ascent + 2, p)
        val passo = max(3f * d, alturaFigura * 0.05f).toInt().coerceAtLeast(2)
        val x0 = (w - bw) / 2; val y0 = y
        val lista = ArrayList<Pair<Float, Float>>()
        var yy = 0
        while (yy < bh) {
            var xx = (yy / passo % 2) * passo / 2
            while (xx < bw) {
                if ((bmp.getPixel(xx, yy) ushr 24) > 140) lista += (x0 + xx + (rnd.nextFloat() - 0.5f) * passo * 0.4f) to (y0 + yy)
                xx += passo
            }
            yy += passo
        }
        bmp.recycle()
        val ordem = if (paraEsquerda) lista.sortedByDescending { it.first } else lista.sortedBy { it.first }
        return FloatArray(ordem.size * 2) { k -> if (k % 2 == 0) ordem[k / 2].first else ordem[k / 2].second }
    }

    private fun coracao(cv: Canvas, x: Float, y: Float, s: Float) {
        caminho.reset()
        caminho.moveTo(x, y + s * 0.35f)
        caminho.cubicTo(x - s, y - s * 0.3f, x - s * 0.4f, y - s, x, y - s * 0.35f)
        caminho.cubicTo(x + s * 0.4f, y - s, x + s, y - s * 0.3f, x, y + s * 0.35f)
        cv.drawPath(caminho, tinta)
    }

    private fun estrela(cv: Canvas, x: Float, y: Float, s: Float, giro: Float) {
        caminho.reset()
        for (k in 0 until 10) {
            val r = if (k % 2 == 0) s else s * 0.45f
            val ang = (k * PI / 5 + Math.toRadians(giro.toDouble())).toFloat()
            val ax = x + cos(ang) * r; val ay = y + sin(ang) * r
            if (k == 0) caminho.moveTo(ax, ay) else caminho.lineTo(ax, ay)
        }
        caminho.close(); cv.drawPath(caminho, tinta)
    }

    companion object {
        private val FORMAS_SEM_PARTICULA = setOf("aurora", "nevoa", "ondas", "gradienteVivo")
    }
}
