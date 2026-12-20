package br.com.saimo.tv

import android.content.Context

/**
 * Estatísticas pessoais do perfil: tempo assistido, filmes e episódios vistos.
 *
 * O tempo soma a cada gravação do ponto (a cada poucos segundos), nunca mais
 * que o intervalo plausível entre duas, para uma pausa longa ou um salto não
 * inflar o total.
 */
object Estatisticas {
    private const val ARQUIVO = "estatisticas"
    private const val MAXIMO_MS = 60_000L

    private var ultimo = 0L

    private fun prefs(context: Context) = Perfis.prefs(context, ARQUIVO)

    // Tempo do aparelho todo (todos os perfis): viaja com a conta e o total é a soma de
    // todos os aparelhos, cada um com o maior valor que já mandou (o contador só cresce).
    private fun aparelho(context: Context) = context.getSharedPreferences("estatisticas_aparelho", Context.MODE_PRIVATE)

    private fun aparelhoId(context: Context): String {
        val p = aparelho(context)
        return p.getString("id", null) ?: ("a" + java.util.UUID.randomUUID().toString().replace("-", "").take(14))
            .also { p.edit().putString("id", it).apply() }
    }

    private fun plataforma(context: Context) =
        if (BuildConfig.FLAVOR == "tv" || context.packageManager.hasSystemFeature(android.content.pm.PackageManager.FEATURE_LEANBACK)) "tvbox" else "celular"

    private val NOMES = mapOf("tvbox" to "TV Box", "celular" to "Celular", "iphone" to "iPhone", "mac" to "Mac",
        "windows" to "Windows", "linux" to "Linux", "roku" to "Roku", "samsung" to "Samsung", "lg" to "LG",
        "vega" to "Fire TV", "site" to "Site")
    private val TIPOS = listOf("f" to "Filmes", "s" to "Séries", "v" to "TV ao vivo")

    private fun json(context: Context, chave: String) = org.json.JSONObject(aparelho(context).getString(chave, "{}") ?: "{}")

    private fun minutos(ms: Long) = ms / 60_000L * 60_000L

    /** Os títulos deste aparelho, do mais assistido para o menos. */
    private fun meusTitulos(context: Context): List<Pair<String, Long>> {
        val t = json(context, "titulos")
        return t.keys().asSequence().map { it to t.optLong(it) }.sortedByDescending { it.second }.toList()
    }

    /** O que vai no pacote da conta: só este aparelho, em minutos inteiros (cada sincronia é cobrada). */
    fun pacote(context: Context): org.json.JSONObject {
        val p = aparelho(context)
        val ms = minutos(p.getLong("ms", 0L))
        val saida = org.json.JSONObject()
        if (ms == 0L) return saida
        val meu = org.json.JSONObject().put("ms", ms).put("p", plataforma(context))
        for ((tipo, _) in TIPOS) minutos(p.getLong(tipo, 0L)).takeIf { it > 0 }?.let { meu.put(tipo, it) }
        val titulos = org.json.JSONArray()
        for ((chave, t) in meusTitulos(context).take(30)) {
            if (minutos(t) > 0) titulos.put(org.json.JSONArray().put(chave.substring(2)).put(chave.substring(0, 1)).put(minutos(t)))
        }
        if (titulos.length() > 0) meu.put("t", titulos)
        return saida.put(aparelhoId(context), meu)
    }

    /** O que a conta devolveu: de cada aparelho vale a entrada com o maior tempo. */
    fun aplicar(context: Context, uso: org.json.JSONObject) {
        val p = aparelho(context)
        val meu = aparelhoId(context)
        val remotos = json(context, "remotos")
        val editor = p.edit()
        for (id in uso.keys()) {
            val o = uso.optJSONObject(id) ?: continue
            val ms = o.optLong("ms")
            if (id == meu) { if (ms > p.getLong("ms", 0L)) editor.putLong("ms", ms) }
            else if (ms >= (remotos.optJSONObject(id)?.optLong("ms") ?: 0L)) remotos.put(id, o)
        }
        editor.putString("remotos", remotos.toString()).apply()
    }

    /** Os outros aparelhos (junto com o que versões anteriores guardavam só em horas). */
    private fun outros(context: Context): List<org.json.JSONObject> {
        val remotos = json(context, "remotos")
        val antigos = json(context, "outros")
        val lista = remotos.keys().asSequence().map { remotos.getJSONObject(it) }.toMutableList()
        for (id in antigos.keys()) if (!remotos.has(id)) lista += org.json.JSONObject().put("ms", antigos.optLong(id))
        return lista
    }

    private fun meuMs(context: Context) = maxOf(aparelho(context).getLong("ms", 0L), prefs(context).getLong("ms", 0L))

    private fun totalMs(context: Context) = meuMs(context) + outros(context).sumOf { it.optLong("ms") }

    private fun horas(ms: Long) = "${ms / 3_600_000L} h ${ms / 60_000L % 60} min"

    /** Horas de cada plataforma da conta, da que mais tocou para a que menos. */
    fun porPlataforma(context: Context): String {
        val soma = HashMap<String, Long>()
        for (o in outros(context)) {
            val nome = NOMES[o.optString("p")] ?: "Outros aparelhos"
            soma[nome] = (soma[nome] ?: 0L) + o.optLong("ms")
        }
        val meu = NOMES[plataforma(context)]!!
        soma[meu] = (soma[meu] ?: 0L) + meuMs(context)
        return soma.entries.filter { it.value >= 60_000L }.sortedByDescending { it.value }
            .joinToString(" · ") { "${it.key}: ${horas(it.value)}" }
    }

    /** Filmes, séries e TV ao vivo, somando os aparelhos. */
    fun porTipo(context: Context): String = TIPOS.joinToString(" · ") { (tipo, nome) ->
        "$nome: ${horas(aparelho(context).getLong(tipo, 0L) + outros(context).sumOf { it.optLong(tipo) })}"
    }

    /** Os 15 títulos com mais tempo, somando os aparelhos: "Nome — 2 h 3 min (Série)". */
    fun maisVistos(context: Context): List<String> {
        val soma = HashMap<String, Long>()
        for ((chave, ms) in meusTitulos(context)) soma[chave] = ms
        for (o in outros(context)) {
            val t = o.optJSONArray("t") ?: continue
            for (i in 0 until t.length()) {
                val item = t.optJSONArray(i) ?: continue
                val chave = "${item.optString(1)}|${item.optString(0)}"
                soma[chave] = (soma[chave] ?: 0L) + item.optLong(2)
            }
        }
        val rotulo = mapOf("f" to "Filme", "s" to "Série", "v" to "Ao vivo")
        return soma.entries.filter { it.value >= 60_000L }.sortedByDescending { it.value }.take(15)
            .map { "${it.key.substring(2)} — ${horas(it.value)} (${rotulo[it.key.substring(0, 1)] ?: ""})" }
    }

    /**
     * Chamar a cada gravação do ponto enquanto o vídeo toca. `tipo`: "f" filme, "s" série,
     * "v" ao vivo. Sem título (conteúdo adulto) só o total conta.
     */
    fun tocando(context: Context, tocando: Boolean, titulo: String = "", tipo: String = "") {
        val agora = System.currentTimeMillis()
        val delta = agora - ultimo
        ultimo = if (tocando) agora else 0L
        if (!tocando || delta <= 0 || delta > MAXIMO_MS) return
        val p = prefs(context)
        p.edit().putLong("ms", p.getLong("ms", 0L) + delta).apply()
        val a = aparelho(context)
        val editor = a.edit().putLong("ms", a.getLong("ms", 0L) + delta)
        val nome = titulo.trim().take(80)
        if (nome.isNotEmpty() && tipo.isNotEmpty()) {
            editor.putLong(tipo, a.getLong(tipo, 0L) + delta)
            val t = json(context, "titulos")
            t.put("$tipo|$nome", t.optLong("$tipo|$nome") + delta)
            while (t.length() > 100) t.remove(t.keys().asSequence().filter { it != "$tipo|$nome" }.minByOrNull { t.optLong(it) }!!)
            editor.putString("titulos", t.toString())
        }
        editor.apply()
    }

    fun parar() { ultimo = 0L }

    data class Resumo(val horas: Long, val minutos: Long, val filmes: Int, val episodios: Int)

    fun resumo(context: Context): Resumo {
        val ms = totalMs(context)
        var filmes = 0
        var episodios = 0
        for ((k, v) in Perfis.prefs(context, "progresso").all) {
            if (v != true || !k.startsWith("v|")) continue
            if (k.startsWith("v|f|")) filmes++ else if (k.startsWith("v|s|")) episodios++
        }
        return Resumo(ms / 3_600_000L, ms / 60_000L % 60, filmes, episodios)
    }

    fun texto(context: Context): String {
        val r = resumo(context)
        return "${r.horas} h ${r.minutos} min · ${r.filmes} filmes · ${r.episodios} episódios"
    }
}
