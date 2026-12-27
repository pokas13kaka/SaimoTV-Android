package br.com.saimo.tv

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.view.View
import android.view.animation.LinearInterpolator

/**
 * A tela de espera de Filmes e Séries: a arte ocupa a tela, e o nome e o
 * círculo são desenhados nas coordenadas da própria arte, para continuarem no
 * lugar em qualquer proporção de tela.
 */
class TelaCarregando(context: Context, private val serie: Boolean) : View(context) {

    private val arte: Bitmap = BitmapFactory.decodeResource(resources,
        if (serie) R.drawable.carregando_series else R.drawable.carregando_filmes)
    private val matriz = Matrix()
    private val imagem = Paint(Paint.FILTER_BITMAP_FLAG)
    private val titulo = texto(Color.WHITE, if (serie) 64f else 66f, Typeface.BOLD)
    private val legenda = texto(0xFFCFCDD6.toInt(), 42f, Typeface.NORMAL)
    private val anel = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 8f
        strokeCap = Paint.Cap.ROUND
    }
    private var angulo = 0f
    private val giro = ValueAnimator.ofFloat(0f, 360f).apply {
        duration = 1100
        repeatCount = ValueAnimator.INFINITE
        interpolator = LinearInterpolator()
        addUpdateListener { angulo = it.animatedValue as Float; invalidate() }
    }

    init { setBackgroundColor(Color.BLACK) }

    private fun texto(cor: Int, tamanho: Float, estilo: Int) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = cor
        textSize = tamanho
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create("sans-serif", estilo)
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        giro.start()
    }

    override fun onDetachedFromWindow() {
        giro.cancel()
        super.onDetachedFromWindow()
    }

    override fun onDraw(canvas: Canvas) {
        // Preenche a tela sem distorcer (como o centerCrop).
        val escala = maxOf(width / 1672f, height / 941f)
        canvas.save()
        canvas.translate((width - 1672f * escala) / 2, (height - 941f * escala) / 2)
        canvas.scale(escala, escala)
        matriz.setScale(1672f / arte.width, 941f / arte.height)
        canvas.drawBitmap(arte, matriz, imagem)
        val x = 833f
        canvas.drawText(context.getString(if (serie) R.string.vod_series else R.string.vod_filmes),
            x, if (serie) 602f else 615f, titulo)
        canvas.drawText(context.getString(R.string.vod_carregando), x, if (serie) 660f else 674f, legenda)
        val y = if (serie) 743f else 759f
        val circulo = RectF(x - 36, y - 36, x + 36, y + 36)
        anel.color = 0x33FFFFFF
        canvas.drawOval(circulo, anel)
        anel.color = Color.WHITE
        canvas.drawArc(circulo, angulo - 90, 95f, false, anel)
        canvas.restore()
    }
}
