package br.com.saimo.tv.tema

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import br.com.saimo.tv.SaimoApp
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Temas baixados se atualizam sozinhos: confere a galeria quando o app abre, quando
 * volta para a frente e a cada 15 minutos em uso. A versão nova de todo tema instalado
 * é baixada, e a do tema em uso já entra na tela. Vídeo e rádio não são interrompidos:
 * neles o tema novo aparece na próxima abertura. Falhou: fica a versão que estava.
 */
object AtualizarTemas {
    private const val TAG = "SaimoTema"
    private const val API = "https://conta.saimo-tv.com.br"
    private const val CADA_MS = 15 * 60_000L
    private const val FOLGA_MS = 5 * 60_000L

    private val principal = Handler(Looper.getMainLooper())
    private val rodando = AtomicBoolean(false)
    @Volatile private var conferidoEm = 0L
    /** Versões que este app não aceitou: não baixa de novo até reabrir. */
    private val recusados = java.util.Collections.synchronizedSet(HashSet<String>())
    private var tique: Runnable? = null

    /** Alguma tela do app apareceu. */
    fun aoRetomar(c: Context) {
        val app = c.applicationContext
        conferir(app)
        if (tique != null) return
        val r = object : Runnable {
            override fun run() {
                if (SaimoApp.atividadeAtual == null) { tique = null; return } // em segundo plano: a volta confere
                conferir(app)
                principal.postDelayed(this, CADA_MS)
            }
        }
        tique = r
        principal.postDelayed(r, CADA_MS)
    }

    private fun conferir(c: Context) {
        val agora = SystemClock.elapsedRealtime()
        if (conferidoEm != 0L && agora - conferidoEm < FOLGA_MS) return
        if (!rodando.compareAndSet(false, true)) return
        Thread({
            try { rodar(c) } catch (e: Exception) { Log.i(TAG, "não deu para conferir os temas: ${e.message}") } finally { rodando.set(false) }
        }, "temas-novos").apply { priority = Thread.MIN_PRIORITY; start() }
    }

    private fun rodar(c: Context) {
        val meus = Temas.instalados(c).associateBy { it.id }
        if (meus.isEmpty()) return
        val galeria = JSONObject(String(pedir("/v1/temas", 1024 * 1024))).getJSONArray("temas")
        conferidoEm = SystemClock.elapsedRealtime()
        for (i in 0 until galeria.length()) {
            val t = galeria.getJSONObject(i)
            val id = t.getString("id"); val sha = t.optString("sha256")
            val meu = meus[id] ?: continue
            if (!maisNova(t.optString("versao"), meu.versao) || sha in recusados) continue
            val bytes = runCatching { pedir("/v1/temas/$id/arquivo?auto=1", ZipSeguro.BYTES_ARQUIVO) }.getOrNull() ?: continue
            if (!File(Temas.raiz(c), id).isDirectory) continue // apagado enquanto baixava
            if (Temas.instalar(c, bytes, esperado = id).id != id) { recusados += sha; continue }
            Log.i(TAG, "tema $id atualizado sozinho: ${meu.versao} -> ${t.optString("versao")}")
            if (Temas.idAtual(c) == id) principal.post { SaimoApp.recriarParaOTema() }
        }
    }

    /** "1.10.0" é mais nova que "1.9.3". */
    fun maisNova(a: String, b: String): Boolean {
        val x = a.split('.').map { it.toIntOrNull() ?: 0 }; val y = b.split('.').map { it.toIntOrNull() ?: 0 }
        for (i in 0 until maxOf(x.size, y.size)) {
            val d = (x.getOrElse(i) { 0 }).compareTo(y.getOrElse(i) { 0 })
            if (d != 0) return d > 0
        }
        return false
    }

    private fun pedir(rota: String, maximo: Int): ByteArray {
        val c = URL(API + rota).openConnection() as HttpURLConnection // galeria pública, só leitura
        c.connectTimeout = 10_000; c.readTimeout = 20_000
        try {
            if (c.responseCode != 200) throw IOException("HTTP ${c.responseCode}")
            val saida = java.io.ByteArrayOutputStream()
            val buf = ByteArray(16384)
            c.inputStream.use { e ->
                while (true) {
                    val n = e.read(buf); if (n < 0) break
                    saida.write(buf, 0, n)
                    if (saida.size() > maximo) throw IOException("grande demais")
                }
            }
            return saida.toByteArray()
        } finally { c.disconnect() }
    }
}
