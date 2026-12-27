package br.com.saimo.tv

import android.app.Activity
import android.app.Dialog
import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.StateListDrawable
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextView
import androidx.media3.common.util.UnstableApi

/** O menu da lateral por cima de qualquer tela, para ir direto a outro lugar. */
@UnstableApi
object MenuRapido {

    fun mostrar(tela: Activity, aoVoltar: () -> Unit = {}) {
        if (tela.isFinishing) return
        val d = tela.resources.displayMetrics.density
        fun dp(v: Int) = (v * d).toInt()
        val janela = Dialog(tela, android.R.style.Theme_Translucent_NoTitleBar)
        val lista = LinearLayout(tela).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(16), 0, dp(12), 0)
            background = GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT,
                intArrayOf(0xFF000000.toInt(), 0xF2000000.toInt(), 0x00000000))
        }
        fun espaco() = lista.addView(View(tela), LinearLayout.LayoutParams(1, dp(16)))
        fun item(nome: String, acao: () -> Unit): TextView {
            val v = TextView(tela).apply {
                text = nome
                textSize = 14f
                setTextColor(Color.WHITE)
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(14), 0, dp(8), 0)
                isFocusable = true
                isClickable = true
                background = StateListDrawable().apply {
                    addState(intArrayOf(android.R.attr.state_focused), GradientDrawable().apply {
                        setColor(0x55FFFFFF)
                        cornerRadius = dp(12).toFloat()
                    })
                    addState(intArrayOf(), ColorDrawable(0))
                }
                setOnClickListener { janela.dismiss(); acao() }
            }
            lista.addView(v, LinearLayout.LayoutParams(dp(180), dp(36)))
            return v
        }
        fun ir(destino: Intent?) {
            val inicio = Intent(tela, EscolhaActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            if (destino == null) tela.startActivity(inicio) else tela.startActivities(arrayOf(inicio, destino))
        }
        item(Perfis.ativo().nome) { tela.startActivity(Intent(tela, PerfisActivity::class.java)) }
        espaco()
        item("Pesquisar") { ir(Intent(tela, BuscaActivity::class.java)) }
        val inicio = item("Início") { ir(null) }
        item("Canais de TV") { ir(Intent(tela, MainActivity::class.java)) }
        item("Futebol") { ir(Intent(tela, FutebolActivity::class.java)) }
        item("Filmes") { ir(PaginaActivity.intent(tela, GradeActivity.FILMES)) }
        item("Séries") { ir(PaginaActivity.intent(tela, GradeActivity.SERIES)) }
        espaco()
        item("Configurações") { ir(Intent(tela, AjustesActivity::class.java)) }
        janela.setContentView(lista, ViewGroup.LayoutParams(dp(260), ViewGroup.LayoutParams.MATCH_PARENT))
        janela.setOnCancelListener { aoVoltar() }
        janela.window?.apply {
            setLayout(dp(260), WindowManager.LayoutParams.MATCH_PARENT)
            setGravity(Gravity.START)
        }
        janela.show()
        inicio.requestFocus()
    }

    /**
     * Nos players, o menu só abre SEGURANDO Voltar; o toque curto continua
     * fechando opções (qualidade, legendas...) como antes.
     */
    class Segurado(private val tela: Activity, private val encaminhar: (KeyEvent) -> Unit) {
        private val espera = Handler(Looper.getMainLooper())
        private var toque: KeyEvent? = null
        private var repassando = false
        private val abrir = Runnable { toque = null; mostrar(tela) }

        /** Verdadeiro quando a tecla foi tratada aqui. */
        fun tecla(e: KeyEvent): Boolean {
            if (repassando || BuildConfig.FLAVOR == "celular" || e.keyCode != KeyEvent.KEYCODE_BACK) return false
            if (e.action == KeyEvent.ACTION_DOWN) {
                if (e.repeatCount == 0) {
                    toque = e
                    espera.postDelayed(abrir, 600)
                }
            } else {
                val primeiro = toque ?: return true
                toque = null
                espera.removeCallbacks(abrir)
                repassando = true
                encaminhar(primeiro)
                encaminhar(e)
                repassando = false
            }
            return true
        }
    }
}
