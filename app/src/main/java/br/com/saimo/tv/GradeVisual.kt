package br.com.saimo.tv

import android.content.res.ColorStateList
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.StateListDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.RecyclerView
import coil3.load
import kotlinx.coroutines.launch

/** O visual das grades do Catálogo: preto, filtros no topo, "Continuar assistindo" e as capas. */
class GradeVisual(private val tela: GradeActivity, private val tipo: String, private val genero: String) {

    private val d = tela.resources.displayMetrics.density
    private fun px(v: Int) = (v * d).toInt()
    private val secao = LinearLayout(tela).apply { orientation = LinearLayout.VERTICAL; visibility = View.GONE }
    private val linha = LinearLayout(tela)
    private var rolou = false

    private fun forma(cor: Long, raio: Int, borda: Long = 0, largura: Int = 0) = GradientDrawable().apply {
        setColor(cor.toInt())
        cornerRadius = px(raio).toFloat()
        if (largura > 0) setStroke(px(largura), borda.toInt())
    }

    fun montar() {
        val filtros = tela.findViewById<View>(R.id.gradeFiltrosRolagem)
        val raiz = filtros.parent as LinearLayout
        raiz.setBackgroundColor(0xFF000000.toInt())
        raiz.setPadding(px(36), px(18), px(36), 0)

        // Filtros no lugar onde ficava o menu.
        raiz.removeView(filtros)
        raiz.addView(filtros, 0)
        val grupo = tela.findViewById<LinearLayout>(R.id.gradeFiltros)
        val texto = ColorStateList(arrayOf(intArrayOf(android.R.attr.state_focused), intArrayOf()),
            intArrayOf(0xFF000000.toInt(), 0xFFEDEDED.toInt()))
        for (i in 0 until grupo.childCount) {
            val chip = grupo.getChildAt(i) as? TextView ?: continue
            chip.background = StateListDrawable().apply {
                addState(intArrayOf(android.R.attr.state_focused), forma(0xFFFFFFFF, 20))
                addState(intArrayOf(), forma(0xFF121214, 20, 0xFF2C2C31, 1))
            }
            chip.setTextColor(texto)
        }

        secao.addView(TextView(tela).apply {
            text = "Continuar assistindo"
            textSize = 16f
            setTextColor(-1)
        })
        secao.addView(HorizontalScrollView(tela).apply {
            isHorizontalScrollBarEnabled = false
            addView(linha)
        }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = px(8) })
        raiz.addView(secao, 1, LinearLayout.LayoutParams(-1, -2).apply { topMargin = px(10) })
        tela.findViewById<TextView>(R.id.gradeTitulo).apply {
            textSize = 22f
            if (tipo == GradeActivity.TUDO && genero.isNotEmpty()) text = genero
        }
        tela.findViewById<View>(R.id.gradeDica)?.visibility = View.GONE

        // Descendo pela grade, a faixa sai para as capas ganharem a tela.
        tela.findViewById<RecyclerView>(R.id.gradeCapas).addOnScrollListener(object : RecyclerView.OnScrollListener() {
            override fun onScrolled(lista: RecyclerView, dx: Int, dy: Int) {
                rolou = lista.computeVerticalScrollOffset() > px(20)
                mostrar()
            }
        })
    }

    private fun mostrar() {
        secao.visibility = if (!rolou && linha.childCount > 0) View.VISIBLE else View.GONE
    }

    fun atualizarContinuar() {
        if (tipo == GradeActivity.FAVORITOS || tipo == GradeActivity.EXTRAS) return
        tela.lifecycleScope.launch(semDerrubar) {
            Generos.carregar(tela)
            CategoriasVod.carregar(tela)
            val categoria = GradeActivity.categoriaDe(tipo)
            val itens = Progresso.emAndamento(tela).filter { a ->
                val nome = a.titulo
                when {
                    genero.isNotEmpty() -> Generos.tem(nome, a.serie, genero)
                    tipo == GradeActivity.FILMES -> !a.serie
                    tipo == GradeActivity.SERIES -> a.serie
                    categoria != null -> CategoriasVod.tem(nome, a.serie, categoria)
                    else -> true
                }
            }.take(15)
            linha.removeAllViews()
            for (a in itens) {
                val capa = ImageView(tela).apply { scaleType = ImageView.ScaleType.CENTER_CROP }
                val cartao = FrameLayout(tela).apply {
                    background = forma(0xFF161618, 8)
                    clipToOutline = true
                    contentDescription = a.rotulo
                    addView(TextView(tela).apply {
                        text = a.rotulo; textSize = 11f; setTextColor(-1); gravity = Gravity.CENTER; maxLines = 3
                    }, -1, -1)
                    addView(capa, -1, -1)
                    foreground = StateListDrawable().apply {
                        addState(intArrayOf(android.R.attr.state_focused), forma(0, 8, 0xFFFFFFFF, 3))
                        addState(intArrayOf(), GradientDrawable())
                    }
                    isFocusable = true
                    isClickable = true
                    setOnClickListener {
                        val alvo = a.endereco?.alvo
                        if (alvo != null) FichaActivity.abrir(tela, alvo)
                        else BuscaActivity.abrir(tela, Generos.semAno(a.titulo))
                    }
                }
                Generos.capa(a.titulo, a.serie)?.let { capa.load(it) }
                    ?: tela.lifecycleScope.launch(semDerrubar) { Capas.capa(a.titulo, a.serie)?.let { capa.load(it) } }
                linha.addView(cartao, ViewGroup.MarginLayoutParams(px(72), px(108)).let {
                    LinearLayout.LayoutParams(it).apply { marginEnd = px(12) }
                })
            }
            mostrar()
        }
    }
}
