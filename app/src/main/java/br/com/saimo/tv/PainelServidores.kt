package br.com.saimo.tv

import android.app.Activity
import android.app.Dialog
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.TextView

/** Cartão flutuante com os servidores do canal ao vivo, sem encostar nas bordas. */
object PainelServidores {

    fun mostrar(activity: Activity, nomes: List<String>, atual: Int, aoEscolher: (Int) -> Unit) {
        if (activity.isFinishing || activity.isDestroyed || nomes.isEmpty()) return
        val dialogo = Dialog(activity, android.R.style.Theme_Translucent_NoTitleBar)
        val inflater = LayoutInflater.from(activity)
        val vista = inflater.inflate(R.layout.painel_servidores, null)
        val lista = vista.findViewById<ViewGroup>(R.id.servidoresLista)
        val tela = activity.resources.displayMetrics
        fun px(dp: Int) = (dp * tela.density).toInt()

        nomes.forEachIndexed { i, nome ->
            val linha = inflater.inflate(R.layout.item_servidor, lista, false)
            linha.findViewById<TextView>(R.id.servidorNome).text = nome
            linha.isSelected = i == atual
            // Com o controle remoto, o contorno branco segue o foco.
            linha.setOnFocusChangeListener { v, temFoco -> if (temFoco) {
                for (n in 0 until lista.childCount) lista.getChildAt(n).isSelected = false
                v.isSelected = true
            } }
            linha.setOnClickListener { dialogo.dismiss(); aoEscolher(i) }
            lista.addView(linha)
        }
        vista.findViewById<View>(R.id.servidoresFechar).setOnClickListener { dialogo.dismiss() }

        dialogo.setContentView(vista)
        dialogo.setCanceledOnTouchOutside(true)
        // O app trata as teclas e o Connect olhando o painel que está aberto.
        Painel.dialogAtivo = dialogo
        dialogo.setOnDismissListener {
            if (Painel.dialogAtivo == dialogo) Painel.dialogAtivo = null
            (activity as? Painel.Ouvinte)?.painelFechou()
        }

        val emPe = tela.heightPixels > tela.widthPixels
        val largura = minOf(px(300), tela.widthPixels - px(48))
        dialogo.window?.apply {
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
            setLayout(largura, ViewGroup.LayoutParams.WRAP_CONTENT)
            // Deitado: à direita, com folga da borda. Em pé: no meio.
            setGravity(if (emPe) Gravity.CENTER else Gravity.END or Gravity.CENTER_VERTICAL)
            attributes = attributes.apply { x = if (emPe) 0 else px(40) }
        }
        vista.layoutParams = vista.layoutParams.apply { width = largura }

        // Lista comprida rola em vez de estourar a tela.
        val rolagem = vista.findViewById<View>(R.id.servidoresRolagem)
        val maximo = tela.heightPixels - px(130)
        rolagem.viewTreeObserver.addOnGlobalLayoutListener {
            if (rolagem.height > maximo) rolagem.layoutParams = rolagem.layoutParams.apply { height = maximo }
        }

        dialogo.show()
        Vr.telaCheia(dialogo.window)
        lista.post { lista.getChildAt(atual.coerceIn(0, nomes.size - 1))?.requestFocus() }
    }
}
