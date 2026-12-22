package br.com.saimo.tv.tema

import android.app.ActivityManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Typeface
import android.os.Build
import android.provider.Settings
import android.util.Log
import br.com.saimo.tv.BuildConfig
import br.com.saimo.tv.Perfis
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Temas instalados no aparelho e o tema de cada perfil (seção 1 do guia).
 *
 * - Cada tema fica descompactado em filesDir/temas/<id>/ (só a versão mais nova),
 *   com o `.saimo` original ao lado para mandar pelo Saimo Connect.
 * - O tema é por perfil: preferência "tema" do perfil ativo. Vazio = padrão.
 * - Imagens maiores que a tela são reduzidas na instalação (seção 17.2).
 */
object Temas {
    private const val TAG = "SaimoTema"
    private const val PREFS = "tema"

    data class Instalado(val id: String, val nome: String, val autor: String, val versao: String, val descricao: String, val pasta: File) {
        val previa: File? get() = listOf("capa.jpg", "capa.png", "capa.webp").map { File(pasta, "previa/$it") }.firstOrNull { it.exists() }
    }

    @Volatile private var cacheId: String? = null
    @Volatile private var cacheTema: Map<String, Any?>? = null
    private val resolvidos = HashMap<String, TemaResolvido>()
    private val bitmaps = HashMap<String, Bitmap?>()
    private val fontes = HashMap<String, Typeface?>()

    fun raiz(c: Context) = File(c.filesDir, "temas").apply { mkdirs() }

    fun instalados(c: Context): List<Instalado> = raiz(c).listFiles().orEmpty().filter { it.isDirectory && !it.name.startsWith(".") }
        .mapNotNull { p ->
            val t = runCatching { Json.lerObjeto(File(p, "tema.json").readText()) }.getOrNull() ?: return@mapNotNull null
            Instalado(p.name, t["nome"].texto() ?: p.name, t["autor"].texto() ?: "", t["versao"].texto() ?: "", t["descricao"].texto() ?: "", p)
        }.sortedBy { it.nome.lowercase() }

    // ---- perfil ----

    private fun prefs(c: Context) = Perfis.prefs(c, PREFS)
    fun idAtual(c: Context): String = runCatching { prefs(c).getString("id", "") ?: "" }.getOrDefault("")

    /** Troca o tema do perfil ativo (id vazio = padrão do Saimo). */
    fun definir(c: Context, id: String) {
        prefs(c).edit().putString("id", id).putLong("em", System.currentTimeMillis()).apply()
        limparCache()
    }

    fun apagar(c: Context, id: String) {
        if (id.isEmpty()) return
        File(raiz(c), id).deleteRecursively()
        if (idAtual(c) == id) definir(c, "")
        limparCache()
    }

    fun limparCache() = synchronized(this) {
        cacheId = null; cacheTema = null; resolvidos.clear()
        // Sem recycle(): alguma tela ainda pode estar desenhando o bitmap; o GC cuida.
        bitmaps.clear(); fontes.clear()
    }

    // ---- instalar ----

    data class Instalacao(val validacao: Validacao, val id: String?)

    /** Valida e instala. Rodar fora da thread principal. [esperado]: recusa o arquivo de outro tema. */
    @Synchronized fun instalar(c: Context, bytes: ByteArray, esperado: String? = null): Instalacao {
        val contrato = Contrato.doApp(c)
        val v = Validador.validarBytes(bytes, contrato, appVersao = BuildConfig.VERSION_NAME.substringBefore('-'))
        val tema = v.tema
        if (!v.ok || tema == null || v.arquivos == null) return Instalacao(v, null)
        val id = tema["id"] as String
        if (esperado != null && esperado != id) return Instalacao(v, null)
        val temp = File(raiz(c), ".$id.novo").apply { deleteRecursively(); mkdirs() }
        val tela = c.resources.displayMetrics.let { maxOf(it.widthPixels, it.heightPixels) to minOf(it.widthPixels, it.heightPixels) }
        for ((nome, dados) in v.arquivos) {
            val destino = File(temp, nome)
            destino.parentFile?.mkdirs()
            val pasta = nome.substringBefore('/')
            destino.writeBytes(if (pasta == "imagens") reduzir(dados, tela, nome) else dados)
        }
        File(temp, "tema.saimo").writeBytes(bytes)
        val final = File(raiz(c), id)
        final.deleteRecursively()
        if (!temp.renameTo(final)) { temp.copyRecursively(final, true); temp.deleteRecursively() }
        limparCache()
        Log.i(TAG, "tema $id ${tema["versao"]} instalado (${bytes.size} bytes)")
        return Instalacao(v, id)
    }

    /** Fundo de 1920×1080 numa TV 720p vira 1280×720 (menos memória, mesmo visual). */
    private fun reduzir(dados: ByteArray, tela: Pair<Int, Int>, nome: String): ByteArray {
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(dados, 0, dados.size, o)
        val maior = maxOf(o.outWidth, o.outHeight); val menor = minOf(o.outWidth, o.outHeight)
        var amostra = 1
        while (maior / (amostra * 2) >= tela.first && menor / (amostra * 2) >= tela.second) amostra *= 2
        if (amostra == 1) return dados
        val b = BitmapFactory.decodeByteArray(dados, 0, dados.size, BitmapFactory.Options().apply { inSampleSize = amostra }) ?: return dados
        val saida = java.io.ByteArrayOutputStream()
        val png = nome.endsWith(".png")
        b.compress(if (png) Bitmap.CompressFormat.PNG else Bitmap.CompressFormat.JPEG, 85, saida)
        b.recycle()
        return saida.toByteArray()
    }

    // ---- tema em uso ----

    private fun temaBruto(c: Context): Map<String, Any?>? {
        val id = idAtual(c)
        if (id.isEmpty()) return null
        if (cacheId == id) return cacheTema
        val t = runCatching { Json.lerObjeto(File(raiz(c), "$id/tema.json").readText()) }.getOrNull()
        synchronized(this) { cacheId = id; cacheTema = t; resolvidos.clear() }
        return t
    }

    fun ativo(c: Context): Boolean = temaBruto(c) != null

    fun app(c: Context): String = when {
        BuildConfig.FLAVOR.contains("celular", ignoreCase = true) -> "celular"
        Build.MANUFACTURER.equals("Amazon", ignoreCase = true) -> "fireos"
        else -> "tvbox"
    }

    fun memoriaMb(c: Context): Int = runCatching {
        val mi = ActivityManager.MemoryInfo()
        (c.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager).getMemoryInfo(mi)
        (mi.totalMem / 1048576).toInt()
    }.getOrDefault(2048)

    fun reduzirMovimento(c: Context): Boolean =
        Settings.Global.getFloat(c.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f

    /** Nível da proteção de desempenho já guardado para este aparelho e este tema (0, 1 ou 2). */
    fun nivelPeso(c: Context): Int = prefs(c).getInt("peso:${idAtual(c)}", 0)
    fun guardarPeso(c: Context, nivel: Int) { prefs(c).edit().putInt("peso:${idAtual(c)}", nivel).apply(); limparResolvidos() }
    private fun limparResolvidos() = synchronized(this) { resolvidos.clear() }

    fun contexto(c: Context, tela: String): Contexto = Contexto(
        app = app(c), tela = tela, memoriaMb = memoriaMb(c), android = Build.VERSION.SDK_INT,
        fraco = nivelPeso(c) >= 1, reduzirMovimento = reduzirMovimento(c),
        idioma = Locale.getDefault().toLanguageTag(), hoje = SimpleDateFormat("MM-dd", Locale.ROOT).format(Date()),
        tablet = c.resources.configuration.smallestScreenWidthDp >= 600,
    )

    /** O tema do perfil ativo resolvido para [tela]; null = padrão do Saimo. */
    fun resolvido(c: Context, tela: String): TemaResolvido? {
        val t = temaBruto(c) ?: return null
        synchronized(this) { resolvidos[tela]?.let { return it } }
        val contrato = Contrato.doApp(c)
        val r = runCatching { Resolvedor.resolver(t, contexto(c, tela), contrato) }
            .onFailure { Log.w(TAG, "tema ${idAtual(c)} não resolveu", it) }.getOrNull() ?: return null
        synchronized(this) { resolvidos[tela] = r }
        return r
    }

    fun arquivo(c: Context, caminho: String): File? =
        idAtual(c).takeIf { it.isNotEmpty() }?.let { File(raiz(c), "$it/$caminho") }?.takeIf { it.exists() }

    fun bitmap(c: Context, caminho: String): Bitmap? = synchronized(this) {
        bitmaps.getOrPut(caminho) { arquivo(c, caminho)?.let { runCatching { BitmapFactory.decodeFile(it.path) }.getOrNull() } }
    }

    fun fonte(c: Context, valor: String?): Typeface? {
        if (valor == null) return null
        synchronized(this) { if (fontes.containsKey(valor)) return fontes[valor] }
        val t = when {
            valor == "embutida:inter" -> null // a do app
            valor == "embutida:mono" -> Typeface.MONOSPACE
            valor == "embutida:roboto" -> Typeface.create("sans-serif", Typeface.NORMAL)
            valor == "embutida:bebas" -> Typeface.create("sans-serif-condensed", Typeface.BOLD)
            valor == "embutida:montserrat" || valor == "embutida:poppins" || valor == "embutida:nunito" -> Typeface.create("sans-serif-medium", Typeface.NORMAL)
            else -> arquivo(c, valor)?.let { runCatching { Typeface.createFromFile(it) }.getOrNull() }
        }
        synchronized(this) { fontes[valor] = t }
        return t
    }
}
