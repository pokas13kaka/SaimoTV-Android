package br.com.saimo.tv

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/** Os campeonatos da tela inicial, com jogos e tabela vindos da ESPN. */
object Campeonatos {
    /** [arte]: logo que vem no app; 0 = o da ESPN. */
    data class Liga(val nome: String, val espn: String, val frase: String, val arte: Int = 0)

    val LIGAS = listOf(
        Liga("Brasileirão", "bra.1", "A maior competição do futebol brasileiro", R.drawable.liga_brasileirao),
        Liga("Libertadores", "conmebol.libertadores", "A maior competição de clubes da América do Sul"),
        Liga("Premier League", "eng.1", "Campeonato Inglês"),
        Liga("Ligue 1", "fra.1", "Campeonato Francês"),
        Liga("Bundesliga", "ger.1", "Campeonato Alemão"),
        Liga("Champions League", "uefa.champions", "Liga dos Campeões da Europa"),
        Liga("LaLiga", "esp.1", "Campeonato Espanhol"),
        Liga("Serie A", "ita.1", "Campeonato Italiano"),
    )

    data class Time(val nome: String, val escudo: String, val gols: String)
    /** [estado]: "pre", "in" ou "post". */
    data class Partida(val casa: Time, val fora: Time, val inicio: Long, val estado: String, val estadio: String)
    data class Placar(val logo: String, val partidas: List<Partida>)
    data class Posicao(val nome: String, val escudo: String, val pontos: Int, val ordem: Int)
    data class Grupo(val nome: String, val times: List<Posicao>)

    private val logos = java.util.concurrent.ConcurrentHashMap<String, String>()

    private fun json(url: String): JSONObject? = runCatching {
        AgendaDeJogos.clienteEventos.newCall(Request.Builder().url(url).header("User-Agent", Playback.DEFAULT_USER_AGENT).build())
            .execute().use { r -> if (r.isSuccessful) r.body?.string()?.let { JSONObject(it) } else null }
    }.getOrNull()

    private fun JSONArray?.objetos(): List<JSONObject> =
        if (this == null) emptyList() else (0 until length()).mapNotNull { optJSONObject(it) }

    private fun logoDe(o: JSONObject?): String {
        val lista = o?.optJSONArray("logos").objetos()
        // A versão para fundo escuro, quando houver.
        val escura = lista.firstOrNull { it.optJSONArray("rel")?.toString()?.contains("dark") == true }
        return (escura ?: lista.firstOrNull())?.optString("href").orEmpty()
    }

    /** Jogos de três dias atrás até 45 dias à frente. Nulo quando a rede falha. */
    suspend fun placar(liga: Liga): Placar? = withContext(Dispatchers.IO) {
        val dia = SimpleDateFormat("yyyyMMdd", Locale.US)
        val agora = System.currentTimeMillis()
        val faixa = dia.format(Date(agora - 3 * DIA)) + "-" + dia.format(Date(agora + 45 * DIA))
        val raiz = json("$BASE/site/v2/sports/soccer/${liga.espn}/scoreboard?dates=$faixa&limit=200")
            // Se a faixa de datas falhar, vale o placar do dia.
            ?: json("$BASE/site/v2/sports/soccer/${liga.espn}/scoreboard")
            ?: return@withContext null
        val logo = logoDe(raiz.optJSONArray("leagues")?.optJSONObject(0))
        if (logo.isNotEmpty()) logos[liga.espn] = logo
        val data = SimpleDateFormat("yyyy-MM-dd'T'HH:mm'Z'", Locale.US).apply { timeZone = TimeZone.getTimeZone("UTC") }
        val partidas = raiz.optJSONArray("events").objetos().mapNotNull { ev ->
            runCatching {
                val jogo = ev.getJSONArray("competitions").getJSONObject(0)
                val lados = jogo.getJSONArray("competitors").objetos()
                val estado = ev.getJSONObject("status").getJSONObject("type").optString("state")
                fun time(lado: String): Time {
                    val c = lados.first { it.optString("homeAway") == lado }
                    val t = c.getJSONObject("team")
                    return Time(t.optString("shortDisplayName", t.optString("displayName")), t.optString("logo"),
                        if (estado == "pre") "" else c.optString("score"))
                }
                Partida(time("home"), time("away"), data.parse(ev.getString("date"))!!.time, estado,
                    jogo.optJSONObject("venue")?.optString("fullName").orEmpty())
            }.getOrNull()
        }.sortedBy { it.inicio }
        Placar(logo, partidas)
    }

    /** O logo do campeonato, para o círculo da tela inicial. */
    suspend fun logo(liga: Liga): String? = logos[liga.espn] ?: withContext(Dispatchers.IO) {
        val raiz = json("$BASE/site/v2/sports/soccer/${liga.espn}/scoreboard")
        logoDe(raiz?.optJSONArray("leagues")?.optJSONObject(0)).takeIf { it.isNotEmpty() }
            ?.also { logos[liga.espn] = it }
    }

    /** A classificação; com grupos (Libertadores), um [Grupo] para cada. */
    suspend fun tabela(liga: Liga): List<Grupo> = withContext(Dispatchers.IO) {
        val raiz = json("$BASE/v2/sports/soccer/${liga.espn}/standings") ?: return@withContext emptyList()
        raiz.optJSONArray("children").objetos().mapNotNull { grupo ->
            val times = grupo.optJSONObject("standings")?.optJSONArray("entries").objetos().mapNotNull { e ->
                val time = e.optJSONObject("team") ?: return@mapNotNull null
                val numeros = e.optJSONArray("stats").objetos().associate { it.optString("name") to it.optInt("value") }
                Posicao(time.optString("shortDisplayName", time.optString("displayName")), logoDe(time),
                    numeros["points"] ?: 0, numeros["rank"] ?: 0)
            }.sortedWith(compareBy<Posicao> { it.ordem }.thenByDescending { it.pontos })
            if (times.isEmpty()) null else Grupo(grupo.optString("name"), times)
        }
    }

    private const val BASE = "https://site.api.espn.com/apis"
    private const val DIA = 86_400_000L
}
