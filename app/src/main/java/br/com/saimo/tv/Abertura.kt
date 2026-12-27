package br.com.saimo.tv

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.KeyEvent
import android.view.ViewGroup
import android.widget.ImageView
import androidx.core.content.ContextCompat

/**
 * A abertura: só o logo parado no centro da tela preta, por um instante.
 *
 * Só na partida a frio pelo launcher. Link `saimo://`, volta do segundo plano
 * e rotação abrem direto na tela inicial, que carrega por baixo do logo.
 */
class Abertura(private val tela: Activity, private val aoTerminar: () -> Unit) {

    private val handler = Handler(Looper.getMainLooper())
    private var caixa: ImageView? = null
    private var saindo = false
    private var saiuEm = 0L

    /** Tecla apertada para pular: a soltura dela não pode cair na tela inicial. */
    private var teclaEngolida = KeyEvent.KEYCODE_UNKNOWN

    val ativa get() = caixa != null

    private val tetoDeTempo = Runnable { sair(suave = true) }

    fun mostrar() {
        jaMostrou = true
        val raiz = tela.findViewById<ViewGroup>(android.R.id.content)
        val logo = ImageView(tela).apply {
            setBackgroundColor(ContextCompat.getColor(tela, R.color.abertura_fundo))
            setImageResource(R.drawable.abertura_logo)
            // Inteiro e centralizado, em qualquer proporção de tela.
            scaleType = ImageView.ScaleType.FIT_CENTER
            // Toque em qualquer lugar pula (celular e tablet no modo toque).
            isClickable = true
            setOnClickListener { sair(suave = true) }
        }
        raiz.addView(logo, ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        caixa = logo
        handler.postDelayed(tetoDeTempo, DURACAO_MS)
    }

    /**
     * Teclas enquanto a abertura está na tela: qualquer uma pula. Devolve
     * true quando a tecla era dela.
     */
    fun tecla(event: KeyEvent): Boolean {
        if (event.action == KeyEvent.ACTION_UP && event.keyCode == teclaEngolida) {
            teclaEngolida = KeyEvent.KEYCODE_UNKNOWN
            return true
        }
        // Quem apertou OK para pular no instante em que a abertura acabou sozinho
        // não pode cair dentro do primeiro cartão.
        val carencia = saiuEm != 0L && SystemClock.uptimeMillis() - saiuEm < CARENCIA_MS
        if (!ativa && !carencia) return false
        if (event.action == KeyEvent.ACTION_DOWN) {
            teclaEngolida = event.keyCode
            sair(suave = true)
        }
        return true
    }

    private fun sair(suave: Boolean) {
        if (saindo) return
        saindo = true
        handler.removeCallbacks(tetoDeTempo)
        val fundo = caixa
        if (fundo == null || !suave) { remover(); return }
        fundo.isClickable = false
        fundo.animate().alpha(0f).setDuration(FADE_MS).withEndAction { remover() }.start()
    }

    private fun remover() {
        saiuEm = SystemClock.uptimeMillis()
        caixa?.let { (it.parent as? ViewGroup)?.removeView(it) }
        caixa = null
        aoTerminar()
    }

    /** A tela foi destruída com a abertura ainda na frente. */
    fun liberar() {
        handler.removeCallbacksAndMessages(null)
    }

    companion object {
        private const val DURACAO_MS = 2_000L
        private const val FADE_MS = 400L
        private const val CARENCIA_MS = 400L

        /** Uma vez por processo: voltar ao app aberto não repete a abertura. */
        private var jaMostrou = false

        /** Partida a frio pelo launcher (ou pela lista de recentes), e só ela. */
        fun deveMostrar(intent: Intent?, estado: Bundle?): Boolean {
            if (jaMostrou || estado != null || intent == null) return false
            // Alguns launchers de TV Box mandam só o MAIN, sem categoria.
            return intent.action == Intent.ACTION_MAIN && intent.data == null
        }
    }
}
