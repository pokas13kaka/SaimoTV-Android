package br.com.saimo.tv

import android.content.Context
import br.com.saimo.tv.tema.Temas
import br.com.saimo.tv.tema.num
import br.com.saimo.tv.tema.obj
import coil3.intercept.Interceptor
import coil3.request.ImageResult
import coil3.size.Dimension
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.Request
import java.io.File

/**
 * A imagem deitada de um título quando o tema pede cartão deitado.
 *
 * A capa do acervo é em pé; num cartão deitado ela saía cortada no meio. O arquivo
 * `fundos.txt` leva da capa ao fundo do mesmo título e só é baixado com um tema desses.
 *
 * Registros de 36 bytes em ordem (ver gerar_fundos.py): 8 letras da capa + 27 do fundo +
 * quebra. Fica em bytes e a busca é binária: uma tabela de 30 mil textos pesava num TV Box.
 */
object Fundos {
    private const val ARQUIVO = "fundos.txt"
    private const val REGISTRO = 36
    private const val VALIDADE_MS = 24 * 3600_000L
    private val CAPA = Regex("""^https://image\.tmdb\.org/t/p/w\d+/([A-Za-z0-9]{8})[A-Za-z0-9]{19}\.jpg$""")
    private val trava = Mutex()
    @Volatile private var dados: ByteArray? = null
    @Volatile private var tentouEm = 0L

    fun liberar() { dados = null }

    /** O tema em uso deixa alguma fileira de título deitada? */
    private fun quer(c: Context): Boolean {
        val r = Temas.resolvido(c, "inicio") ?: return false
        return listOf("inicio", "filmes", "series", "favoritos", "busca").any { (r.medida(it)?.get("razao").num() ?: 0.0) >= DEITADO }
    }

    /** O fundo no lugar da capa [url]; nulo quando não é capa do acervo ou não há fundo. */
    fun deitada(url: String, tabela: ByteArray): String? {
        val chave = CAPA.find(url)?.groupValues?.get(1) ?: return null
        var baixo = 0; var alto = tabela.size / REGISTRO - 1
        while (baixo <= alto) {
            val meio = (baixo + alto) ushr 1
            val i = meio * REGISTRO
            var c = 0
            for (k in 0 until 8) { c = tabela[i + k] - chave[k].code; if (c != 0) break }
            when {
                c < 0 -> baixo = meio + 1
                c > 0 -> alto = meio - 1
                else -> return "https://image.tmdb.org/t/p/w780/" + String(tabela, i + 8, 27, Charsets.US_ASCII) + ".jpg"
            }
        }
        return null
    }

    private suspend fun tabela(c: Context): ByteArray? = dados ?: trava.withLock {
        dados ?: withContext(Dispatchers.IO) {
            val local = File(File(c.filesDir, "vod").apply { mkdirs() }, ARQUIVO)
            val velho = System.currentTimeMillis() - local.lastModified() >= VALIDADE_MS
            // Sem rede não se tenta de novo a cada capa.
            if ((!local.exists() || velho) && System.currentTimeMillis() - tentouEm > 10 * 60_000L) {
                tentouEm = System.currentTimeMillis()
                runCatching {
                    val base = Vod.BASE ?: return@runCatching
                    val pedido = Request.Builder().url(base + ARQUIVO).header("User-Agent", Playback.DEFAULT_USER_AGENT).build()
                    Playback.client.newCall(pedido).execute().use { r ->
                        val bytes = if (r.isSuccessful) r.body!!.bytes() else ByteArray(0)
                        if (bytes.size >= REGISTRO && bytes.size % REGISTRO == 0) Cofre.gravar(local, bytes)
                    }
                }
            }
            runCatching { Cofre.ler(local).toByteArray(Charsets.US_ASCII) }.getOrNull()
                ?.takeIf { it.size >= REGISTRO && it.size % REGISTRO == 0 }
        }.also { dados = it }
    }

    const val DEITADO = 1.2

    /** No carregador de imagens: vale para qualquer cartão, de qualquer tela, pela medida em que ele é desenhado. */
    class NoCarregador(private val c: Context) : Interceptor {
        override suspend fun intercept(chain: Interceptor.Chain): ImageResult {
            val url = chain.request.data as? String ?: return chain.proceed()
            val l = (chain.size.width as? Dimension.Pixels)?.px ?: return chain.proceed()
            val a = (chain.size.height as? Dimension.Pixels)?.px ?: return chain.proceed()
            if (l < a * DEITADO || !CAPA.matches(url) || !quer(c)) return chain.proceed()
            val fundo = tabela(c)?.let { deitada(url, it) } ?: return chain.proceed()
            return chain.withRequest(chain.request.newBuilder().data(fundo).build()).proceed()
        }
    }
}
