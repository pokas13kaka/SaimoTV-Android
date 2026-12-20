package br.com.saimo.tv.tema

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Matrix
import android.graphics.SurfaceTexture
import android.media.MediaPlayer
import android.util.Log
import android.view.Surface
import android.view.TextureView
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import java.io.File

/**
 * Vídeo de fundo do tema (seção 8.4 do guia): sem som, em repetição, cobrindo a
 * tela, com o escurecimento por cima. Só existe onde o resolvedor deixa (TV
 * com 2 GB ou mais, só na tela Início). Para quando a tela some e solta o
 * decodificador quando sai da janela, para não disputar com o player.
 * Se o vídeo falhar, a vista fica invisível e aparece a imagem de fundo.
 */
@SuppressLint("ViewConstructor")
class VideoDeFundo(context: Context, val arquivo: File, veu: Int) : FrameLayout(context), TextureView.SurfaceTextureListener {

    private var player: MediaPlayer? = null
    private var superficie: Surface? = null
    private val textura = TextureView(context)

    init {
        isClickable = false; isFocusable = false
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        textura.surfaceTextureListener = this
        textura.alpha = 0f // aparece no primeiro quadro
        addView(textura, LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        addView(View(context).apply { setBackgroundColor(veu) },
            LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
    }

    override fun onSurfaceTextureAvailable(st: SurfaceTexture, w: Int, h: Int) {
        val s = Surface(st).also { superficie = it }
        runCatching {
            player = MediaPlayer().apply {
                setDataSource(arquivo.path)
                setSurface(s)
                isLooping = true
                setVolume(0f, 0f)
                setOnVideoSizeChangedListener { _, vw, vh -> cobrir(vw, vh) }
                setOnInfoListener { _, o, _ ->
                    if (o == MediaPlayer.MEDIA_INFO_VIDEO_RENDERING_START) textura.alpha = 1f
                    false
                }
                setOnErrorListener { _, o, e -> Log.w("SaimoTema", "vídeo de fundo falhou ($o/$e)"); visibility = INVISIBLE; true }
                setOnPreparedListener { if (isShown) it.start() }
                prepareAsync()
            }
        }.onFailure { Log.w("SaimoTema", "vídeo de fundo não abriu", it); visibility = INVISIBLE }
    }

    /** Cobre a tela sem distorcer (corta as sobras). */
    private fun cobrir(vw: Int, vh: Int) {
        if (vw <= 0 || vh <= 0 || textura.width == 0 || textura.height == 0) return
        val escala = maxOf(textura.width / vw.toFloat(), textura.height / vh.toFloat())
        textura.setTransform(Matrix().apply {
            setScale(vw * escala / textura.width, vh * escala / textura.height, textura.width / 2f, textura.height / 2f)
        })
    }

    override fun onVisibilityAggregated(isVisible: Boolean) {
        super.onVisibilityAggregated(isVisible)
        runCatching { player?.let { if (isVisible) it.start() else if (it.isPlaying) it.pause() } }
    }

    private fun soltar() {
        runCatching { player?.release() }
        player = null
        superficie?.release(); superficie = null
        textura.alpha = 0f
    }

    override fun onSurfaceTextureSizeChanged(st: SurfaceTexture, w: Int, h: Int) {
        player?.let { cobrir(it.videoWidth, it.videoHeight) }
    }
    override fun onSurfaceTextureDestroyed(st: SurfaceTexture): Boolean { soltar(); return true }
    override fun onSurfaceTextureUpdated(st: SurfaceTexture) {}
}
