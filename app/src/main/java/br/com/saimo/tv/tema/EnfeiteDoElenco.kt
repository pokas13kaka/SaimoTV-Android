package br.com.saimo.tv.tema

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.drawable.Drawable
import android.view.ViewGroup
import kotlin.math.max
import kotlin.math.roundToInt

/** Enfeite e aro que o tema prende nas fotos redondas do elenco (`enfeites.elenco`, seção 12.7 do guia). */
object EnfeiteDoElenco {

    /**
     * [foto] é a moldura quadrada da foto, com tamanho fixo; [item] é a pessoa inteira. O item ganha
     * a folga de cima que o enfeite precisa, senão a fileira cortaria a ponta dele.
     */
    fun vestir(foto: ViewGroup, item: ViewGroup) {
        val c = foto.context
        val e = Temas.resolvido(c, "detalhes")?.elenco ?: return
        val lado = foto.layoutParams.width.toFloat()
        val dp = c.resources.displayMetrics.density
        fun n(k: String) = (e[k] as? Number)?.toFloat() ?: 0f
        val imagem = (e["imagem"] as? String)?.let { Temas.bitmap(c, it) }
        val t = n("tamanho") * lado
        val centroX = lado / 2 + n("deslocamentoX") * lado
        val centroY = n("deslocamentoY") * lado
        val b = e["borda"].obj()
        val largura = ((b?.get("largura") as? Number)?.toFloat() ?: 0f) * dp
        val cor = (b?.get("cor") as? String)?.let { Cores.argb(it) } ?: 0
        val desenho = Desenho(imagem, t, centroX, centroY, n("girar"), largura, cor).apply { setBounds(0, 0, lado.roundToInt(), lado.roundToInt()) }
        foto.overlay.add(desenho)
        for (v in listOf(foto, item)) { v.clipChildren = false; v.clipToPadding = false }
        if (imagem != null) {
            val folga = max(0f, t / 2 - centroY).roundToInt()
            item.setPadding(item.paddingLeft, max(item.paddingTop, folga), item.paddingRight, item.paddingBottom)
        }
    }

    private class Desenho(
        private val imagem: Bitmap?, private val lado: Float, private val x: Float, private val y: Float, private val giro: Float,
        private val aro: Float, cor: Int,
    ) : Drawable() {
        private val pintura = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        private val traco = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = aro; color = cor }

        override fun draw(c: Canvas) {
            if (aro > 0) c.drawCircle(bounds.exactCenterX(), bounds.exactCenterY(), (bounds.width() - aro) / 2, traco)
            val b = imagem ?: return
            c.save()
            c.rotate(giro, x, y)
            // A imagem mantém a proporção dentro do quadrado do enfeite.
            val escala = lado / max(b.width, b.height)
            val l = b.width * escala / 2
            val a = b.height * escala / 2
            c.drawBitmap(b, null, RectF(x - l, y - a, x + l, y + a), pintura)
            c.restore()
        }

        override fun setAlpha(alpha: Int) { pintura.alpha = alpha }
        override fun setColorFilter(f: ColorFilter?) { pintura.colorFilter = f }
        @Deprecated("Deprecated in Java") override fun getOpacity() = PixelFormat.TRANSLUCENT
    }
}
