package br.com.saimo.tv

import android.app.ActivityManager
import android.content.Context

/**
 * O quanto o aparelho aguenta.
 *
 * Um Fire TV Stick tem 1 GB para o sistema inteiro — a tela inicial da Amazon,
 * os serviços dela e este app. Quando a memória aperta, o sistema não avisa:
 * mata o processo, e para quem assiste o app "fecha sozinho". Não há exceção,
 * então a telemetria nunca viu nada — foi a queixa de um usuário de Fire TV
 * que navegava na lista de canais por alguns minutos.
 *
 * O que mais pesa nesse tempo é o buffer do canal, que cresce enquanto a
 * lista está aberta, e o cache de logos. Em aparelho de pouca memória os dois
 * ficam menores; nos TV Box com 2 GB ou mais nada muda.
 */
object Aparelho {

    /// 1,5 GB: pega os Fire TV Stick de 1 GB e os TV Box genéricos de 1 GB,
    /// que o sistema às vezes reporta com um pouco a mais.
    private const val LIMITE_BYTES = 1_536L * 1024 * 1024
    private const val LIMITE_MODESTA = 2_560L * 1024 * 1024

    @Volatile
    var poucaMemoria: Boolean = false
        private set

    /// TV Box de 2 GB (o sistema reporta 1,8–2 GB): aguenta o app, mas não o
    /// buffer cheio de 96 MB com o guia aberto por cima. Uma Aquário STV-3000
    /// Plus (Android 11, 2 GB) congelava inteira abrindo o guia do Ao vivo.
    @Volatile
    var memoriaModesta: Boolean = false
        private set

    /**
     * Endereço MAC do aparelho (cabo primeiro, depois Wi-Fi), para o suporte.
     * Até o Android 10 o app consegue ler; do 11 em diante o sistema esconde
     * (devolve nada ou o falso 02:00:00:00:00:00) e aqui sai null.
     */
    fun mac(): String? = runCatching {
        val todas = java.net.NetworkInterface.getNetworkInterfaces()?.toList().orEmpty()
        val ordem = listOf("eth0", "wlan0").mapNotNull { n -> todas.firstOrNull { it.name == n } } + todas
        ordem.firstNotNullOfOrNull { i ->
            i.hardwareAddress?.takeIf { b -> b.size == 6 && b.any { it.toInt() != 0 } && !(b[0] == 2.toByte() && b.drop(1).all { it.toInt() == 0 }) }
        }?.joinToString(":") { "%02X".format(it) }
    }.getOrNull() ?: listOf("eth0", "wlan0").firstNotNullOfOrNull { n ->
        runCatching { java.io.File("/sys/class/net/$n/address").readText().trim().uppercase() }.getOrNull()
            ?.takeIf { Regex("^([0-9A-F]{2}:){5}[0-9A-F]{2}$").matches(it) && it != "00:00:00:00:00:00" && it != "02:00:00:00:00:00" }
    }

    fun conhecer(context: Context) {
        val gerente = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
            ?: return
        val info = ActivityManager.MemoryInfo()
        gerente.getMemoryInfo(info)
        poucaMemoria = gerente.isLowRamDevice || info.totalMem in 1..LIMITE_BYTES
        memoriaModesta = poucaMemoria || info.totalMem in 1..LIMITE_MODESTA
    }
}
