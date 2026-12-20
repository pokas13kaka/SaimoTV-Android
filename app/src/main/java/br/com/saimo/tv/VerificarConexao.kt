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

    private class Resposta(val codigo: Int, val erro: Exception?, val dataDoServidor: Long, val bytes: Long, val corpo: String = "")

    private fun pedir(url: String, segundos: Long = 12, cabecalhos: Map<String, String> = emptyMap()): Resposta = try {
        val cliente = Playback.client.newBuilder().callTimeout(segundos, TimeUnit.SECONDS).build()
        val pedido = Request.Builder().url(url).header("User-Agent", Playback.DEFAULT_USER_AGENT).header("Cache-Control", "no-cache")
        cabecalhos.forEach { (k, v) -> pedido.header(k, v) }
        cliente.newCall(pedido.build()).execute().use { r ->
            val bytes = r.body.bytes()
            // Só o DoH é lido como texto; o resto só conta o tamanho.
            val corpo = if (url.contains("dns-query")) String(bytes) else ""
            Resposta(r.code, null, r.headers.getDate("Date")?.time ?: 0L, bytes.size.toLong(), corpo)
        }
    } catch (e: Exception) {
        Resposta(0, e, 0L, 0L)
    }

    /** O erro como veio, sem endereços: é o que o suporte precisa ver numa foto. */
    private fun tecnico(e: Throwable): String {
        var raiz: Throwable = e
        while (raiz.cause != null && raiz.cause !== raiz) raiz = raiz.cause!!
        val limpo = raiz.message.orEmpty()
            .replace(Regex("https?://\\S+|/?(\\d{1,3}\\.){3}\\d{1,3}(:\\d+)?|[\\w-]+(\\.[\\w-]+)+(:\\d+)?"), "…").take(90)
        return "Erro técnico: ${raiz.javaClass.simpleName}" + if (limpo.isBlank()) "" else " ($limpo)"
    }

    /** O mesmo pedido pela conexão do próprio Android, sem a do app: separa defeito nosso de bloqueio. */
    private fun peloAndroid(url: String): Boolean = runCatching {
        val c = java.net.URL(url).openConnection() as java.net.HttpURLConnection
        c.connectTimeout = 8000
        c.readTimeout = 8000
        try { c.responseCode in 1..499 } finally { c.disconnect() }
    }.getOrDefault(false)

    /** O que travou: por quê e como resolver (os textos de docs/verificar-conexao.md). */
    private class Causa(val porque: String, val resolver: String)

    private val outraInternet = "Reinicie o roteador e teste com a internet do celular. Se funcionar, desligue o filtro de sites do roteador e peça à operadora para liberar a Cloudflare."

    private fun existeNoDns(host: String): Boolean =
        pedir("https://1.1.1.1/dns-query?type=A&name=$host", 8, mapOf("accept" to "application/dns-json")).corpo.contains("\"Answer\"")

    private fun causa(r: Resposta, url: String): Causa {
        val e = r.erro
        val host = runCatching { java.net.URI(url).host }.getOrNull().orEmpty()
        return when {
            e is java.net.UnknownHostException ->
                if (existeNoDns(host)) Causa("O DNS do provedor ou do roteador não entrega o endereço, que existe.",
                    "Troque o DNS para 1.1.1.1 ou 8.8.8.8 no roteador ou no aparelho e reinicie.")
                else Causa("O endereço não foi encontrado em nenhum DNS: está escrito errado ou saiu do ar.",
                    "Confira o endereço nos Ajustes das listas.")
            e is javax.net.ssl.SSLException -> Causa("A conexão segura foi recusada: data errada, aparelho muito antigo ou proxy, antivírus ou operadora no meio.",
                "Ligue data e hora automáticas, desligue proxy e antivírus de rede e teste em outra internet.")
            e is java.io.InterruptedIOException -> Causa("O pedido sai e não volta: o roteador ou a operadora descarta a conexão, ou a internet está muito lenta.", outraInternet)
            e is java.net.SocketException -> Causa("A conexão é derrubada no caminho: bloqueio do roteador, da operadora ou de antivírus.", outraInternet)
            e != null -> Causa("A conexão falhou antes da resposta (${e.javaClass.simpleName}).", outraInternet)
            r.codigo == 403 || r.codigo == 451 -> Causa("O acesso foi recusado (código ${r.codigo}): bloqueio da rede ou do servidor.", "Teste com outra internet.")
            r.codigo == 404 -> Causa("Nada foi encontrado neste endereço (código 404).", "Confira o endereço nos Ajustes das listas.")
            r.codigo == 429 -> Causa("Saíram pedidos demais desta internet (código 429).", "Espere alguns minutos e teste de novo.")
            r.codigo >= 500 -> Causa("O servidor está com defeito agora (código ${r.codigo}); não é a sua internet.", "Tente mais tarde.")
            else -> Causa("O servidor respondeu com código ${r.codigo}.", "Tente mais tarde ou teste outra internet.")
        }
    }

    private fun testar(context: Context, andamento: (String) -> Unit): Pair<String, String> {
        val falhas = mutableListOf<String>()
        val certos = mutableListOf<String>()
        fun ok(t: String) { certos += "✓  $t" }
        fun aviso(t: String) { certos += "–  $t" }
        fun falha(item: String, c: Causa, erro: Exception? = null) {
            falhas += "✗  $item\nPor quê: ${c.porque}\nComo resolver: ${c.resolver}" + erro?.let { "\n${tecnico(it)}" }.orEmpty()
        }

        andamento("Testando a internet…")
        val urlGoogle = "http://connectivitycheck.gstatic.com/generate_204"
        val urlCloudflare = "http://cp.cloudflare.com/generate_204"
        val google = pedir(urlGoogle, 10)
        val cloudflare = pedir(urlCloudflare, 10)
        // O app falhou onde o próprio Android consegue: há internet, e o problema é o proxy ou o app.
        val falhaDoApp = cloudflare.erro != null && peloAndroid(urlCloudflare)
        val proxy = !System.getProperty("http.proxyHost").isNullOrBlank()
        val temInternet = falhaDoApp || google.codigo == 204 || cloudflare.codigo == 204
        val portal = google.erro == null && google.codigo != 204
        when {
            portal -> falha("Internet", Causa("A rede intercepta os pedidos (código ${google.codigo}): página de login, proxy ou bloqueio.",
                "Abra um navegador nesta rede e faça o login dela, ou use outra internet."))
            !temInternet -> falha("Internet", Causa("Nenhum site de teste respondeu: o aparelho está sem internet.",
                "Confira o Wi-Fi ou o cabo, reinicie o roteador e o aparelho."))
            falhaDoApp -> ok("Internet: funcionando no aparelho")
            else -> ok("Internet: funcionando")
        }
        if (temInternet && !falhaDoApp && cloudflare.codigo != 204) falha("Cloudflare (onde fica o Saimo)", causa(cloudflare, urlCloudflare), cloudflare.erro)

        var relogioErrado = false
        val dataDoServidor = if (google.dataDoServidor > 0) google.dataDoServidor else cloudflare.dataDoServidor
        if (dataDoServidor > 0) {
            relogioErrado = abs(System.currentTimeMillis() - dataDoServidor) > 5 * 60_000L
            if (relogioErrado) falha("Data e hora", Causa("O relógio do aparelho está errado, e isso derruba a conexão segura.",
                "Nos ajustes do aparelho, ligue data e hora automáticas e reinicie."))
            else ok("Data e hora")
        }

        if (falhaDoApp && proxy) falha("Proxy", Causa("Há um proxy configurado nesta rede que não responde: o app tenta passar por ele e não chega.",
            "Nos ajustes do Wi-Fi do aparelho, coloque Proxy em Nenhum e reinicie."), cloudflare.erro)
        else if (falhaDoApp) falha("Conexão do app", Causa("O Android deste aparelho conecta, mas o app não: é um defeito do Saimo neste aparelho, não da sua internet.",
            "Tire uma foto desta tela inteira e envie ao suporte."), cloudflare.erro)

        andamento("Testando o servidor do Saimo…")
        val urlConta = "https://conta.saimo-tv.com.br/"
        val conta = pedir(urlConta)
        val contaOk = conta.codigo in 1..499
        if (contaOk) ok("Servidor do Saimo (login e sincronia)")
        else falha("Servidor do Saimo (login e sincronia)", causa(conta, urlConta), conta.erro)

        var listaBloqueada = false
        for ((nome, base, arquivo) in listOf(
            Triple("Lista de canais", Enderecos.canais, "catalogo.txt"),
            Triple("Lista de filmes e séries", Enderecos.filmes, "indice.txt"))) {
            if (base == null) { aviso("$nome: não configurada"); continue }
            andamento("Testando: ${nome.lowercase()}…")
            var r = pedir(base + arquivo, 15)
            if (r.codigo != 200) r = pedir(base + "c/k", 15)
            if (r.codigo == 200) ok(nome) else {
                if (r.erro != null || r.codigo == 403 || r.codigo == 451) listaBloqueada = true
                falha(nome, causa(r, base + arquivo), r.erro)
            }
        }

        andamento("Testando o DNS…")
        // O app usa o DNS seguro (1.1.1.1); aqui é o da rede, que o vídeo e outros pedidos podem usar.
        val pelaRede = runCatching {
            InetAddress.getByName("conta.saimo-tv.com.br").let { !it.isAnyLocalAddress && !it.isLoopbackAddress }
        }.getOrDefault(false)
        if (pelaRede) ok("DNS da rede")
        else if (temInternet) falha("DNS da rede", Causa("O DNS do provedor, do roteador ou um bloqueador não entrega o endereço do Saimo.",
            "Troque o DNS para 1.1.1.1 ou 8.8.8.8 e desligue bloqueadores."))

        val conectividade = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
        val vpn = runCatching {
            conectividade?.getNetworkCapabilities(conectividade.activeNetwork)?.hasTransport(NetworkCapabilities.TRANSPORT_VPN) == true
        }.getOrDefault(false)
        if (vpn || proxy) aviso("${if (vpn) "VPN" else "Proxy"} ligado: se algo falhar, desligue e teste de novo.")
        else ok("Sem proxy nem VPN")

        andamento("Medindo a velocidade…")
        val inicio = System.currentTimeMillis()
        val urlVelocidade = "https://speed.cloudflare.com/__down?bytes=2000000"
        val v = pedir(urlVelocidade, 30)
        val ms = System.currentTimeMillis() - inicio
        if (v.codigo == 200 && ms > 0) {
            val mbps = (v.bytes * 8 / ms / 100) / 10.0
            val melhorar = "Chegue o aparelho mais perto do roteador ou use cabo, e pare downloads na rede."
            when {
                mbps >= 8 -> ok("Velocidade: $mbps Mbps")
                mbps >= 3 -> falha("Velocidade: $mbps Mbps", Causa("A internet está lenta: vídeos em HD podem travar.", melhorar))
                else -> falha("Velocidade: $mbps Mbps", Causa("A internet está muito lenta: os vídeos vão travar.", melhorar))
            }
        } else falha("Velocidade", causa(v, urlVelocidade), v.erro)

        val bloqueiaCloudflare = google.codigo == 204 && (cloudflare.codigo != 204 || !contaOk || listaBloqueada)
        val diagnostico = when {
            falhas.isEmpty() -> null
            falhaDoApp && proxy -> "o proxy configurado na rede do aparelho não responde. Desligue o proxy nos ajustes do Wi-Fi."
            falhaDoApp -> "o problema é do app neste aparelho, não da sua internet. Envie uma foto desta tela ao suporte."
            portal -> "a rede exige login ou está interceptando o acesso."
            !temInternet -> "o aparelho está sem internet."
            relogioErrado -> "o relógio do aparelho está errado. Acerte a data e a hora primeiro."
            bloqueiaCloudflare -> "a sua internet funciona, mas a rede está bloqueando a Cloudflare, onde ficam o Saimo e as listas. Por isso o YouTube abre e o Saimo não. " + outraInternet
            else -> "veja abaixo o que falhou e como resolver."
        }
        val veredito = when (falhas.size) {
            0 -> "Tudo certo: o app pode ser usado 100%"
            1 -> "1 problema encontrado"
            else -> "${falhas.size} problemas encontrados"
        }
        aviso("Aparelho: ${android.os.Build.MANUFACTURER} ${android.os.Build.MODEL} · Android ${android.os.Build.VERSION.RELEASE} · app ${BuildConfig.VERSION_NAME} ${BuildConfig.FLAVOR}")
        val topo = listOfNotNull(diagnostico?.let { "DIAGNÓSTICO: $it" })
        return veredito to (topo + falhas + certos).joinToString("\n\n")
    }

    fun abrir(activity: Activity) {
        val dialogo = AlertDialog.Builder(activity)
            .setTitle("Verificando a conexão")
            .setMessage("Aguarde…")
            .setPositiveButton("Fechar", null)
            .show()
        // Na TV o relatório é maior que a janela: as setas rolam o texto.
        dialogo.setOnKeyListener { _, tecla, evento ->
            val rolagem = dialogo.findViewById<android.view.View>(android.R.id.message)?.parent?.parent as? android.widget.ScrollView
            val passo = when (tecla) {
                android.view.KeyEvent.KEYCODE_DPAD_DOWN -> 1
                android.view.KeyEvent.KEYCODE_DPAD_UP -> -1
                else -> 0
            }
            if (rolagem == null || passo == 0) false else {
                if (evento.action == android.view.KeyEvent.ACTION_DOWN) rolagem.smoothScrollBy(0, passo * rolagem.height / 2)
                true
            }
        }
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
