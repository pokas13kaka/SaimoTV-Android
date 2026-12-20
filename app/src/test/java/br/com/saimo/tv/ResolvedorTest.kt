package br.com.saimo.tv

import java.net.InetAddress
import java.net.ServerSocket
import kotlin.concurrent.thread
import okhttp3.Dns
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.dnsoverhttps.DnsOverHttps
import org.junit.Assert.assertTrue
import org.junit.Test

class ResolvedorTest {
    /** Rede que responde lixo no lugar do DNS seguro (visto numa TV Box com Android 8.1). */
    @Test
    fun dnsSeguroQuebradoCaiParaODoAparelho() {
        val servidor = ServerSocket(0, 50, InetAddress.getByName("127.0.0.1"))
        thread(isDaemon = true) {
            while (!servidor.isClosed) runCatching {
                servidor.accept().use { it.getOutputStream().write("HTTP/1.1 400 nao\r\n\r\n".toByteArray()) }
            }
        }
        val doh = DnsOverHttps.Builder()
            .client(OkHttpClient())
            .url("https://127.0.0.1:${servidor.localPort}/dns-query".toHttpUrl())
            .bootstrapDnsHosts(InetAddress.getByName("127.0.0.1"))
            .includeIPv6(false)
            .resolvePrivateAddresses(true)
            .build()
        val enderecos = Playback.Resolvedor(doh).lookup("localhost")
        servidor.close()
        assertTrue(enderecos.isNotEmpty())
    }
}
