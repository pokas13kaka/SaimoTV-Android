package br.com.saimo.tv.tema

import android.app.Activity
import android.content.Context
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout

/**
 * Onde o tema quer o menu (seção 9.5 do guia), já em pixels do aparelho.
 * O menu ocupa uma beirada e a tela reserva essa faixa: ele nunca cobre nada.
 * As telas são recriadas quando o tema muda, então basta ler ao montar.
 */
class LugarDoMenu private constructor(d: Map<String, Any?>, private val densidade: Float) {
    val beirada = d["beirada"] as String
    val vertical = d["eixo"] == "vertical"
    val flutuante = d["flutuante"] == true
    val alinhamento = d["alinhamento"] as String
    val escala = (d["escala"].num() ?: 1.0).toFloat()
    val estilo = d["estilo"] as String
    val margem = px(d["margem"].num() ?: 0.0)
    val espacamento = px(d["espacamento"].num() ?: 0.0)
    private val cantos = (d["cantos"].num() ?: 0.0).toFloat() * densidade
    private val corDoFundo = d["fundo"]
    private val borda = d["borda"].obj().orEmpty()
    val temFundo get() = corDoFundo != null
    val primeiro get() = beirada == "topo" || beirada == "esquerda"

    private fun px(v: Double) = (v * densidade).toInt()

    /** Fundo da caixa do menu; null quando o tema não pediu fundo nem borda. */
    fun fundo(): Drawable? {
        val largura = borda["largura"].num() ?: 0.0
        if (corDoFundo == null && largura <= 0) return null
        return GradientDrawable().apply {
            cornerRadius = cantos
            when (corDoFundo) {
                is String -> setColor(Cores.argb(corDoFundo))
                is Gradiente -> { colors = corDoFundo.cores.map { Cores.argb(it) }.toIntArray(); orientation = orientacao(corDoFundo.angulo) }
            }
            if (largura > 0) setStroke(px(largura).coerceAtLeast(1), Cores.argb(borda["cor"] as String))
        }
    }

    /** Alinhamento da caixa solta ao longo da beirada. */
    fun gravidade(): Int = if (vertical) when (alinhamento) { "centro" -> Gravity.CENTER_VERTICAL; "fim" -> Gravity.BOTTOM; else -> Gravity.TOP }
    else when (alinhamento) { "centro" -> Gravity.CENTER_HORIZONTAL; "fim" -> Gravity.END; else -> Gravity.START }

    /** Põe [menu] e [conteudo] em [raiz], cada um na sua faixa. */
    fun montar(raiz: LinearLayout, menu: View, conteudo: View) {
        raiz.orientation = if (vertical) LinearLayout.HORIZONTAL else LinearLayout.VERTICAL
        val cheio = ViewGroup.LayoutParams.MATCH_PARENT; val justo = ViewGroup.LayoutParams.WRAP_CONTENT
        val doMenu = (if (vertical) LinearLayout.LayoutParams(justo, if (flutuante) justo else cheio)
        else LinearLayout.LayoutParams(if (flutuante) justo else cheio, justo)).apply {
            setMargins(margem, margem, margem, margem); if (flutuante) gravity = gravidade()
        }
        val doConteudo = if (vertical) LinearLayout.LayoutParams(0, cheio, 1f) else LinearLayout.LayoutParams(cheio, 0, 1f)
        if (primeiro) { raiz.addView(menu, doMenu); raiz.addView(conteudo, doConteudo) }
        else { raiz.addView(conteudo, doConteudo); raiz.addView(menu, doMenu) }
    }

    companion object {
        /** O menu dentro do painel dele no Ao vivo: em pé, preso, sem caixa própria. */
        fun emPainel(c: Context, estilo: String) = LugarDoMenu(mapOf("beirada" to "esquerda", "eixo" to "vertical", "flutuante" to false, "alinhamento" to "inicio",
            "escala" to 1.0, "estilo" to estilo, "margem" to 0.0, "espacamento" to 4.0, "cantos" to 0.0, "fundo" to null, "borda" to null), c.resources.displayMetrics.density)

        fun de(c: Context): LugarDoMenu? = Temas.resolvido(c, "inicio")?.disposicao?.let { LugarDoMenu(it, c.resources.displayMetrics.density) }

        internal fun orientacao(angulo: Double): GradientDrawable.Orientation = when ((((angulo % 360) + 382.5) % 360 / 45).toInt()) {
            0 -> GradientDrawable.Orientation.LEFT_RIGHT
            1 -> GradientDrawable.Orientation.TL_BR
            2 -> GradientDrawable.Orientation.TOP_BOTTOM
            3 -> GradientDrawable.Orientation.TR_BL
            4 -> GradientDrawable.Orientation.RIGHT_LEFT
            5 -> GradientDrawable.Orientation.BR_TL
            6 -> GradientDrawable.Orientation.BOTTOM_TOP
            else -> GradientDrawable.Orientation.BL_TR
        }
    }
}
