package br.com.saimo.tv

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import androidx.lifecycle.lifecycleScope
import androidx.media3.common.util.UnstableApi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.Request
import java.net.InetAddress
import java.util.concurrent.TimeUnit
import kotlin.math.abs

/** Verificar conexão (SaimoPlayer/docs/verificar-conexao.md): testa e mostra o relatório. */
@UnstableApi
object VerificarConexao {

    private class Resposta(val codigo: Int, val erro: Exception?, val dataDoServidor: Long, val bytes: Long)

    private fun pedir(url: String, segundos: Long = 12): Resposta = try {
        val cliente = Playback.client.newBuilder().callTimeout(segundos, TimeUnit.SECONDS).build()
        cliente.newCall(Request.Builder().url(url).header("User-Agent", Playback.DEFAULT_USER_AGENT)
            .header("Cache-Control", "no-cache").build()).execute().use { r ->
            Resposta(r.code, null, r.headers.getDate("Date")?.time ?: 0L, r.body.bytes().size.toLong())
        }
    } catch (e: Exception) {
        Resposta(0, e, 0L, 0L)
    }

    private fun motivo(r: Resposta): String {
        val e = r.erro
        return when {
            e is java.net.UnknownHostException -> "o nome do endereço não foi encontrado (DNS bloqueando ou endereço errado)."
            e is javax.net.ssl.SSLException -> "conexão segura recusada (data errada, proxy ou bloqueio na rede)."
            e is java.io.InterruptedIOException -> "demorou demais para responder (rede lenta ou bloqueando)."
            e != null -> "sem resposta (bloqueio na rede). Teste com outra internet."
            r.codigo == 403 || r.codigo == 451 -> "acesso bloqueado (código ${r.codigo})."
            r.codigo == 404 -> "endereço errado (nada encontrado nele)."
            else -> "o servidor respondeu com erro ${r.codigo}."
        }
    }

    private fun testar(context: Context, andamento: (String) -> Unit): Pair<String, String> {
        val linhas = mutableListOf<String>()
        var problemas = 0
        fun ok(t: String) { linhas += "✓  $t" }
        fun falha(t: String) { problemas++; linhas += "✗  $t" }

        andamento("Testando a internet…")
        val internet = pedir("http://cp.cloudflare.com/generate_204", 10)
        when {
            internet.codigo == 204 -> ok("Internet: funcionando")
            internet.erro != null -> falha("Internet: sem resposta. Confira o Wi-Fi e o roteador.")
            else -> falha("Internet: a rede intercepta os pedidos (portal, proxy ou bloqueio). Código ${internet.codigo}")
        }
        if (internet.dataDoServidor > 0) {
            if (abs(System.currentTimeMillis() - internet.dataDoServidor) > 5 * 60_000L) {
                falha("Data e hora: o relógio do aparelho está errado. Ligue data e hora automáticas.")
            } else ok("Data e hora")
        }

        andamento("Testando o servidor do Saimo…")
        val conta = pedir("https://conta.saimo-tv.com.br/")
        if (conta.codigo in 1..499) ok("Servidor do Saimo (login e sincronia)")
        else falha("Servidor do Saimo: ${motivo(conta)}")

        for ((nome, base, arquivo) in listOf(
            Triple("Lista de canais", Enderecos.canais, "catalogo.txt"),
            Triple("Lista de filmes e séries", Enderecos.filmes, "indice.txt"))) {
            if (base == null) { linhas += "–  $nome: não configurada"; continue }
            andamento("Testando: ${nome.lowercase()}…")
            val r = pedir(base + arquivo, 15)
            if (r.codigo == 200) ok(nome) else falha("$nome: ${motivo(r)}")
        }

        andamento("Testando o DNS…")
        // O app usa o DNS seguro (1.1.1.1); aqui é o da rede, que o vídeo e outros pedidos podem usar.
        val peloAparelho = runCatching {
            InetAddress.getByName("conta.saimo-tv.com.br").let { !it.isAnyLocalAddress && !it.isLoopbackAddress }
        }.getOrDefault(false)
        if (peloAparelho) ok("DNS da rede")
        else falha("DNS da rede: o provedor ou o roteador está bloqueando. Use o DNS 1.1.1.1 ou 8.8.8.8 no roteador.")

        val conectividade = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
        val vpn = runCatching {
            conectividade?.getNetworkCapabilities(conectividade.activeNetwork)?.hasTransport(NetworkCapabilities.TRANSPORT_VPN) == true
        }.getOrDefault(false)
        val proxy = !System.getProperty("http.proxyHost").isNullOrBlank()
        if (vpn || proxy) linhas += "!  ${if (vpn) "VPN" else "Proxy"} ligado: se algo falhar, desligue e teste de novo."
        else ok("Sem proxy nem VPN")

        andamento("Medindo a velocidade…")
        val inicio = System.currentTimeMillis()
        val v = pedir("https://speed.cloudflare.com/__down?bytes=2000000", 30)
        val ms = System.currentTimeMillis() - inicio
        if (v.codigo == 200 && ms > 0) {
            val mbps = (v.bytes * 8 / ms / 100) / 10.0
            when {
                mbps >= 8 -> ok("Velocidade: $mbps Mbps")
                mbps >= 3 -> falha("Velocidade: $mbps Mbps. Vídeos em HD podem travar.")
                else -> falha("Velocidade: $mbps Mbps. Os vídeos vão travar.")
            }
        } else falha("Velocidade: não consegui medir")

        val veredito = when (problemas) {
            0 -> "Tudo certo: o app pode ser usado 100%"
            1 -> "1 problema encontrado"
            else -> "$problemas problemas encontrados"
        }
        return veredito to linhas.joinToString("\n\n")
    }

    fun abrir(activity: Activity) {
        val dialogo = AlertDialog.Builder(activity)
            .setTitle("Verificando a conexão")
            .setMessage("Aguarde…")
            .setPositiveButton("Fechar", null)
            .show()
        val escopo = (activity as? androidx.lifecycle.LifecycleOwner)?.lifecycleScope ?: return
        val tarefa = escopo.launch(semDerrubar) {
            val (titulo, texto) = withContext(Dispatchers.IO) {
                testar(activity.applicationContext) { passo -> activity.runOnUiThread { dialogo.setMessage(passo) } }
            }
            if (dialogo.isShowing) { dialogo.setTitle(titulo); dialogo.setMessage(texto) }
        }
        dialogo.setOnDismissListener { tarefa.cancel() }
    }
}
