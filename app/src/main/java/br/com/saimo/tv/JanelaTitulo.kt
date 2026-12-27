package br.com.saimo.tv

import android.app.Dialog
import android.graphics.Color
import android.graphics.RenderEffect
import android.graphics.Shader
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.view.Gravity
import android.view.ViewGroup
import android.widget.*
import androidx.activity.ComponentActivity
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch

/** Janela flutuante com a sinopse, antes de ir para a tela de assistir. */
object JanelaTitulo {
    fun mostrar(tela: ComponentActivity, alvo: Alvo) {
        fun dp(v: Int) = (v * tela.resources.displayMetrics.density).toInt()
        fun texto(t: String, tam: Float) = TextView(tela).apply { text = t; textSize = tam; setTextColor(Color.WHITE) }
        val janela = Dialog(tela)
        val sinopse = texto("Carregando…", 15f).apply { maxLines = 8; setPadding(0, dp(12), 0, dp(20)) }
        fun botao(t: String, acao: () -> Unit) = Button(tela).apply {
            text = t; isAllCaps = false; setTextColor(Color.WHITE)
            fun fundo(f: Boolean) = GradientDrawable().apply {
                setColor(if (f) 0xFF4A4A4A.toInt() else 0x33FFFFFF); cornerRadius = dp(24).toFloat()
                if (f) setStroke(dp(2), Color.WHITE)
            }
            background = fundo(false)
            setOnFocusChangeListener { _, f -> background = fundo(f) }
            setOnClickListener { janela.dismiss(); acao() }
        }
        val assistir = botao("▶  Assistir") { FichaActivity.abrir(tela, alvo) }
        val caixa = LinearLayout(tela).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(28), dp(24), dp(28), dp(20))
            background = GradientDrawable().apply { setColor(0xD9121214.toInt()); cornerRadius = dp(20).toFloat() }
            addView(texto(alvo.nomeCompleto, 24f))
            addView(sinopse)
            addView(LinearLayout(tela).apply {
                addView(assistir, LinearLayout.LayoutParams(-2, -2).apply { marginEnd = dp(12) })
                addView(botao("Fechar") {})
            })
        }
        janela.requestWindowFeature(android.view.Window.FEATURE_NO_TITLE)
        janela.setContentView(caixa)
        janela.window?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
        val fundoDaTela = tela.window.decorView
        // Borrão real só do Android 12 em diante; antes, o fundo apenas escurece.
        if (Build.VERSION.SDK_INT >= 31) fundoDaTela.setRenderEffect(RenderEffect.createBlurEffect(24f, 24f, Shader.TileMode.CLAMP))
        janela.setOnDismissListener { if (Build.VERSION.SDK_INT >= 31) fundoDaTela.setRenderEffect(null) }
        janela.show()
        janela.window?.setLayout((tela.resources.displayMetrics.widthPixels * 0.6).toInt(), ViewGroup.LayoutParams.WRAP_CONTENT)
        janela.window?.setGravity(Gravity.CENTER)
        assistir.requestFocus()
        tela.lifecycleScope.launch {
            val ficha = runCatching { Detalhes.de(alvo.titulo, alvo.serie) }.getOrNull()
            sinopse.text = ficha?.sinopse?.ifBlank { null } ?: "Sinopse não disponível."
        }
    }
}
