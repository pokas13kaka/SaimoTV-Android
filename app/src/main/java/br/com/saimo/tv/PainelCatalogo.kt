package br.com.saimo.tv

import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.StateListDrawable
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.lifecycle.lifecycleScope
import coil3.load
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** O painel do "Catálogo": uma grade de categorias com imagem, na própria tela inicial. */
object PainelCatalogo {

    private class Categoria(
        val nome: String, val cor: Int, val tipo: String, val genero: String = "",
        val abrir: () -> Unit,
    )

    fun criar(tela: EscolhaActivity): ScrollView {
        val d = tela.resources.displayMetrics.density
        fun px(v: Int) = (v * d).toInt()
        fun forma(cor: Int, borda: Int = 0, largura: Int = 0) = GradientDrawable().apply {
            setColor(cor)
            cornerRadius = px(12).toFloat()
            if (largura > 0) setStroke(px(largura), borda)
        }

        fun grade(nome: String, cor: Long, tipo: String, genero: String = "") =
            Categoria(nome, cor.toInt(), tipo, genero) { GradeActivity.abrir(tela, tipo, genero) }

        // Filmes e Séries sempre primeiro.
        val categorias = listOf(
            grade("FILMES", 0x555A6272, GradeActivity.FILMES),
            grade("SÉRIES", 0x77135A8C, GradeActivity.SERIES),
            grade("NOVELAS", 0x776A1E4A, GradeActivity.NOVELAS),
            grade("INFANTIL", 0x770B5C99, GradeActivity.KIDS),
            grade("NOVIDADES", 0x88801020, GradeActivity.TUDO),
            grade("ANIMES", 0x88A86420, GradeActivity.ANIMES),
            grade("DORAMAS", 0x88282828, GradeActivity.DORAMAS),
            grade("DOCUMENTÁRIO", 0x77285A2C, GradeActivity.TUDO, "Documentário"),
            grade("REALITIES", 0x880A3D8F, GradeActivity.TUDO, "Reality"),
            grade("MÚSICA", 0x88A32A2A, GradeActivity.TUDO, "Música"),
            grade("VARIEDADES", 0x889C6A2E, GradeActivity.TUDO, "Talk"),
            grade("FAVORITOS", 0x88555555, GradeActivity.FAVORITOS),
        )

        val corpo = LinearLayout(tela).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(px(10), px(10), px(10), px(10))
        }
        val altura = (tela.resources.displayMetrics.heightPixels * 0.23f).toInt()
        val imagens = mutableListOf<Pair<Categoria, ImageView>>()
        categorias.chunked(4).forEach { grupo ->
            val linha = LinearLayout(tela).apply { tag = "catalogo" }
            grupo.forEach { c ->
                val imagem = ImageView(tela).apply { scaleType = ImageView.ScaleType.CENTER_CROP }
                imagens += c to imagem
                val cartao = FrameLayout(tela).apply {
                    background = forma(0xFF15161F.toInt())
                    clipToOutline = true
                    addView(imagem, -1, -1)
                    addView(View(tela).apply {
                        background = GradientDrawable(GradientDrawable.Orientation.BOTTOM_TOP,
                            intArrayOf(c.cor or 0xEE000000.toInt(), c.cor and 0x00FFFFFF))
                    }, -1, -1)
                    addView(TextView(tela).apply {
                        text = c.nome
                        textSize = 18f
                        setTextColor(-1)
                        setShadowLayer(8f, 0f, 2f, 0xFF000000.toInt())
                        gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
                        setPadding(0, 0, 0, px(10))
                    }, -1, -1)
                    foreground = StateListDrawable().apply {
                        addState(intArrayOf(android.R.attr.state_focused), forma(0, -1, 3))
                        addState(intArrayOf(), forma(0, 0x22FFFFFF, 1))
                    }
                    isFocusable = true
                    isClickable = true
                    contentDescription = c.nome
                    setOnClickListener { c.abrir() }
                }
                linha.addView(cartao, LinearLayout.LayoutParams(0, altura, 1f).apply { setMargins(px(6), px(6), px(6), px(6)) })
            }
            corpo.addView(linha, -1, -2)
        }

        // A tela antiga completa do On Demand continua acessível.
        corpo.addView(LinearLayout(tela).apply {
            tag = "catalogo"
            addView(TextView(tela).apply {
                text = "Catálogo completo  ›"
                textSize = 15f
                setTextColor(-1)
                setPadding(px(16), px(8), px(16), px(8))
                background = StateListDrawable().apply {
                    addState(intArrayOf(android.R.attr.state_focused), forma(0x99282828.toInt(), -1, 2))
                    addState(intArrayOf(), forma(0x33282828))
                }
                isFocusable = true
                isClickable = true
                setOnClickListener { MenuGlobal.ir(tela, Aba.ON_DEMAND, Aba.INICIO) }
            })
        }, -1, -2)

        // Cada cartão ganha a capa de um título da própria categoria.
        tela.lifecycleScope.launch(semDerrubar) {
            // Primeiro os destaques (rápidos): nenhum cartão fica só com o nome.
            val rapidas = Destaques.filas(tela).flatMap { it.itens }.map { it.capa }
                .filter { it.isNotBlank() }.distinct()
            if (rapidas.isNotEmpty()) imagens.forEachIndexed { i, par -> par.second.load(rapidas[i % rapidas.size]) }
            Generos.carregar(tela)
            CategoriasVod.carregar(tela)
            val capas = withContext(Dispatchers.Default) {
                val acervo = Vod.entradas(tela).map { it.achado }
                val usadas = HashSet<String>()
                imagens.map { (c, _) ->
                    acervo.asSequence().filter { a ->
                        when {
                            c.genero.isNotEmpty() -> Generos.tem(a.titulo, a.serie, c.genero)
                            c.tipo == GradeActivity.FILMES -> !a.serie
                            c.tipo == GradeActivity.SERIES -> a.serie
                            else -> GradeActivity.categoriaDe(c.tipo)?.let { CategoriasVod.tem(a.titulo, a.serie, it) } ?: true
                        }
                    }.mapNotNull { Generos.capa(it.titulo, it.serie) }.firstOrNull { usadas.add(it) }
                }
            }
            imagens.zip(capas).forEach { (par, capa) -> if (capa != null) par.second.load(capa) }
        }

        return ScrollView(tela).apply {
            isFocusable = false
            isVerticalScrollBarEnabled = false
            setBackgroundColor(0xFF000000.toInt())
            setPadding(px(16), px(16), px(16), px(16))
            addView(corpo)
        }
    }
}
