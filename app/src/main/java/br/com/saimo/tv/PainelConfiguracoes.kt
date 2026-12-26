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

/** Cartão flutuante de configurações do player de filmes e séries. */
object PainelConfiguracoes {

    fun mostrar(activity: Activity, itens: List<Painel.Item>) {
        if (activity.isFinishing || activity.isDestroyed || itens.isEmpty()) return
        val dialogo = Dialog(activity, android.R.style.Theme_Translucent_NoTitleBar)
        val inflater = LayoutInflater.from(activity)
        val vista = inflater.inflate(R.layout.painel_configuracoes, null)
        val lista = vista.findViewById<ViewGroup>(R.id.configLista)
        val tela = activity.resources.displayMetrics
        fun px(dp: Int) = (dp * tela.density).toInt()

        val linhas = mutableListOf<View>()
        itens.forEachIndexed { i, item ->
            if (i > 0) lista.addView(View(activity).apply { setBackgroundColor(0x1FFFFFFF) },
                android.widget.LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, px(1)).apply {
                    marginStart = px(10); marginEnd = px(10)
                })
            val linha = inflater.inflate(R.layout.item_configuracao, lista, false)
            linha.findViewById<android.widget.ImageView>(R.id.configIcone).setImageResource(item.icone)
            linha.findViewById<TextView>(R.id.configNome).text = item.texto
            linha.findViewById<TextView>(R.id.configValor).text = item.detalhe.orEmpty()
            linha.isSelected = i == 0
            linha.setOnFocusChangeListener { v, temFoco -> if (temFoco) {
                linhas.forEach { it.isSelected = false }
                v.isSelected = true
            } }
            linha.setOnClickListener { dialogo.dismiss(); item.acao() }
            linhas.add(linha)
            lista.addView(linha)
        }
        vista.findViewById<View>(R.id.configFechar).setOnClickListener { dialogo.dismiss() }

        dialogo.setContentView(vista)
        dialogo.setCanceledOnTouchOutside(true)
        // O app trata as teclas e o Connect olhando o painel que está aberto.
        Painel.dialogAtivo = dialogo
        dialogo.setOnDismissListener {
            if (Painel.dialogAtivo == dialogo) Painel.dialogAtivo = null
            (activity as? Painel.Ouvinte)?.painelFechou()
        }

        val emPe = tela.heightPixels > tela.widthPixels
        val largura = minOf(px(340), tela.widthPixels - px(48))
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
        val rolagem = vista.findViewById<View>(R.id.configRolagem)
        val maximo = tela.heightPixels - px(110)
        rolagem.viewTreeObserver.addOnGlobalLayoutListener {
            if (rolagem.height > maximo) rolagem.layoutParams = rolagem.layoutParams.apply { height = maximo }
        }

        dialogo.show()
        Vr.telaCheia(dialogo.window)
        lista.post { linhas.firstOrNull()?.requestFocus() }
    }
}
