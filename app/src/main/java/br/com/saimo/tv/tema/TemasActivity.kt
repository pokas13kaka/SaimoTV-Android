package br.com.saimo.tv.tema

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.graphics.BitmapFactory
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import br.com.saimo.tv.R
import br.com.saimo.tv.SaimoApp
import br.com.saimo.tv.TamanhoDaTela
import java.io.File

/**
 * Ajustes → Temas (seção 1.1 do guia): temas instalados, importar um `.saimo`
 * e aplicar com prévia de 15 s ("Manter tema"; sem confirmar, volta sozinho).
 * Também abre direto quando a pessoa toca num arquivo `.saimo`.
 *
 * A galeria da comunidade e o envio pelo Saimo Connect entram nas próximas etapas.
 */
class TemasActivity : AppCompatActivity() {

    companion object {
        fun abrir(c: Context) = c.startActivity(Intent(c, TemasActivity::class.java))

        /** Prévia em andamento (sobrevive à recriação das telas): tema anterior e até quando. */
        private var previaAnterior: String? = null
        private var previaAte = 0L
        private const val PREVIA_MS = 15_000L
    }

    override fun attachBaseContext(base: Context) {
        super.attachBaseContext(TamanhoDaTela.envolver(base))
    }

    private val principal = Handler(Looper.getMainLooper())
    private lateinit var lista: LinearLayout
    private var dialogoPrevia: AlertDialog? = null
    /** Prévias da galeria já baixadas (montar() redesenha a lista várias vezes). */
    private val capasDaGaleria = HashMap<String, android.graphics.Bitmap>()

    private class Publicado(val id: String, val nome: String, val detalhe: String, val versao: String)
    /** Temas da galeria (servidor da Conta Saimo); null = ainda buscando. */
    private var galeria: List<Publicado>? = null
    private var erroGaleria = false
    private val d by lazy { resources.displayMetrics.density }

    private val seletor = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> uri?.let { importar(it) } }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val raiz = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(ContextCompat.getColor(context, R.color.surface))
            setPadding((48 * d).toInt(), (32 * d).toInt(), (48 * d).toInt(), (24 * d).toInt())
        }
        raiz.addView(TextView(this).apply {
            text = "Temas"
            textSize = 28f
            setTypeface(typeface, android.graphics.Typeface.BOLD)
            setTextColor(ContextCompat.getColor(context, R.color.text_primary))
        })
        raiz.addView(TextView(this).apply {
            text = "Mude cores, textos, ícones, fundos e efeitos do Saimo. Vale só para este perfil. " +
                "Para voltar ao padrão a qualquer hora, segure Voltar por 5 segundos aqui ou em Ajustes. Crie o seu em saimo-tv.com.br/temas"
            textSize = 14f
            setTextColor(ContextCompat.getColor(context, R.color.text_secondary))
            setPadding(0, (6 * d).toInt(), 0, (16 * d).toInt())
        })
        lista = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        raiz.addView(ScrollView(this).apply { addView(lista); isFillViewport = true },
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        setContentView(raiz)
        montar()
        buscarGaleria()
        if (savedInstanceState == null) intent?.data?.let { importar(it) }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        intent.data?.let { importar(it) }
    }

    override fun onResume() {
        super.onResume()
        if (previaAnterior != null) mostrarPrevia()
    }

    override fun onDestroy() {
        principal.removeCallbacksAndMessages(null)
        dialogoPrevia?.dismiss()
        super.onDestroy()
    }

    private fun montar() {
        lista.removeAllViews()
        val atual = Temas.idAtual(this)
        // Celular com TV conectada pelo Saimo Connect: mandar o tema para ela.
        TemaPeloConnect.tvConectada()?.let { tv ->
            lista.addView(linha("Enviar tema para a TV", "TV conectada: $tv · manda o tema em uso (a TV pergunta antes)", null, false) {
                enviarParaTv(Temas.idAtual(this))
            })
        }
        lista.addView(linha("Padrão do Saimo", "O visual de sempre", null, atual.isEmpty()) { aplicar("") })
        for (t in Temas.instalados(this)) {
            val sub = listOf(t.autor.takeIf { it.isNotBlank() }?.let { "por $it" }, "versão ${t.versao}", t.descricao.takeIf { it.isNotBlank() })
                .filterNotNull().joinToString(" · ")
            lista.addView(linha(t.nome, sub, t.previa, atual == t.id, aoSegurar = { perguntarApagar(t) }) { aplicar(t.id) })
        }
        lista.addView(linha("Importar tema (.saimo)", "Abrir um arquivo do aparelho", null, false) { pedirArquivo() })
        lista.addView(TextView(this).apply {
            text = when {
                erroGaleria -> "Galeria da comunidade: sem conexão agora."
                galeria == null -> "Galeria da comunidade: procurando temas…"
                galeria!!.isEmpty() -> "Galeria da comunidade: nenhum tema publicado ainda."
                else -> "Galeria da comunidade (envie o seu em saimo-tv.com.br/temas)"
            }
            textSize = 14f
            setTextColor(ContextCompat.getColor(context, R.color.text_secondary))
            setPadding(0, (16 * d).toInt(), 0, (10 * d).toInt())
        })
        val instalados = Temas.instalados(this).associate { it.id to it.versao }
        for (p in galeria.orEmpty()) {
            val estado = when (instalados[p.id]) { null -> "toque para baixar"; p.versao -> "instalado"; else -> "atualização disponível" }
            lista.addView(linha(p.nome, "${p.detalhe} · $estado", null, false, capaRemota = p.id) { baixar(p) })
        }
        (lista.getChildAt(0) as? ViewGroup)?.getChildAt(0)?.requestFocus()
    }

    private fun buscarGaleria() {
        Thread {
            val lidos = runCatching {
                val j = org.json.JSONObject(String(pedir("/v1/temas", 1024 * 1024))).getJSONArray("temas")
                (0 until j.length()).map { i ->
                    val t = j.getJSONObject(i)
                    val nota = if (t.optInt("votos") > 0) " · ★ ${t.optDouble("estrelas")}" else ""
                    Publicado(t.getString("id"), t.getString("nome"), "por ${t.optString("autor")}$nota", t.optString("versao"))
                }
            }
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                erroGaleria = lidos.isFailure
                galeria = lidos.getOrDefault(emptyList())
                val foco = lista.focusedChild?.let { lista.indexOfChild(it) } ?: -1
                montar()
                if (foco > 0) (lista.getChildAt(foco) as? ViewGroup)?.getChildAt(0)?.requestFocus()
            }
        }.start()
    }

    private fun pedir(rota: String, maximo: Int): ByteArray {
        val c = java.net.URL("https://conta.saimo-tv.com.br" + rota).openConnection() as java.net.HttpURLConnection // galeria pública, só leitura
        c.connectTimeout = 10_000; c.readTimeout = 20_000
        try {
            if (c.responseCode != 200) throw java.io.IOException("HTTP ${c.responseCode}")
            val saida = java.io.ByteArrayOutputStream()
            val buf = ByteArray(16384)
            c.inputStream.use { e ->
                while (true) {
                    val n = e.read(buf); if (n < 0) break
                    saida.write(buf, 0, n)
                    if (saida.size() > maximo) throw java.io.IOException("grande demais")
                }
            }
            return saida.toByteArray()
        } finally { c.disconnect() }
    }

    private fun baixar(p: Publicado) {
        Toast.makeText(this, "Baixando ${p.nome}…", Toast.LENGTH_SHORT).show()
        Thread {
            val r = runCatching { Temas.instalar(this, pedir("/v1/temas/${p.id}/arquivo", ZipSeguro.BYTES_ARQUIVO)) }
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                val inst = r.getOrNull()
                when {
                    inst == null -> mostrarErros(listOf(Problema("REDE", "Não deu para baixar o tema. Confira a internet.")))
                    inst.id == null -> mostrarErros(inst.validacao.erros)
                    else -> { montar(); aplicar(inst.id) }
                }
            }
        }.start()
    }

    private fun linha(titulo: String, sub: String, previa: File?, emUso: Boolean, aoSegurar: (() -> Unit)? = null, capaRemota: String? = null, acao: () -> Unit): View {
        val l = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            isFocusable = true; isClickable = true
            setPadding((16 * d).toInt(), (12 * d).toInt(), (16 * d).toInt(), (12 * d).toInt())
            background = GradientDrawable().apply {
                cornerRadius = 12 * d
                setColor(ContextCompat.getColor(context, if (emUso) R.color.accent_dim else R.color.surface_raised))
            }
            setOnClickListener { acao() }
            aoSegurar?.let { f -> setOnLongClickListener { f(); true } }
            setOnKeyListener { _, codigo, e ->
                // Menu do controle também apaga (TV sem toque longo confortável).
                if (aoSegurar != null && codigo == KeyEvent.KEYCODE_MENU && e.action == KeyEvent.ACTION_UP) { aoSegurar(); true } else false
            }
            setOnFocusChangeListener { v, foco -> v.animate().scaleX(if (foco) 1.02f else 1f).scaleY(if (foco) 1.02f else 1f).setDuration(120).start() }
        }
        if (previa != null) {
            l.addView(ImageView(this).apply {
                scaleType = ImageView.ScaleType.CENTER_CROP
                runCatching { setImageBitmap(BitmapFactory.decodeFile(previa.path, BitmapFactory.Options().apply { inSampleSize = 4 })) }
                clipToOutline = true
                background = GradientDrawable().apply { cornerRadius = 8 * d }
            }, LinearLayout.LayoutParams((128 * d).toInt(), (72 * d).toInt()).apply { marginEnd = (16 * d).toInt() })
        }
        // Tema da galeria ainda não baixado: mostra a prévia (previa/capa) que o servidor guarda.
        if (capaRemota != null) {
            val img = ImageView(this).apply {
                scaleType = ImageView.ScaleType.CENTER_CROP
                clipToOutline = true
                background = GradientDrawable().apply { cornerRadius = 8 * d; setColor(ContextCompat.getColor(context, R.color.surface)) }
            }
            l.addView(img, LinearLayout.LayoutParams((128 * d).toInt(), (72 * d).toInt()).apply { marginEnd = (16 * d).toInt() })
            capasDaGaleria[capaRemota]?.let { img.setImageBitmap(it) } ?: Thread {
                val bmp = runCatching {
                    val b = pedir("/v1/temas/$capaRemota/capa", 1024 * 1024)
                    BitmapFactory.decodeByteArray(b, 0, b.size, BitmapFactory.Options().apply { inSampleSize = 2 })
                }.getOrNull()
                if (bmp != null) runOnUiThread {
                    if (isFinishing || isDestroyed) return@runOnUiThread
                    capasDaGaleria[capaRemota] = bmp
                    img.setImageBitmap(bmp)
                }
            }.start()
        }
        val textos = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        textos.addView(TextView(this).apply {
            text = if (emUso) "$titulo  ·  em uso" else titulo
            textSize = 18f
            setTextColor(ContextCompat.getColor(context, R.color.text_primary))
        })
        if (sub.isNotBlank()) textos.addView(TextView(this).apply {
            text = sub; textSize = 13f
            setTextColor(ContextCompat.getColor(context, R.color.text_secondary))
        })
        l.addView(textos, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        // Espaço entre as linhas sem margem (a escala do foco não corta).
        return LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, 0, 0, (10 * d).toInt())
            clipChildren = false; clipToPadding = false
            addView(l, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }
    }

    private fun aplicar(id: String) {
        val anterior = Temas.idAtual(this)
        // Mesmo tema (ex.: versão nova importada por cima): só redesenha as telas.
        if (anterior == id) { SaimoApp.recriarTodas(); recreate(); return }
        Temas.definir(this, id)
        if (id.isEmpty()) { // voltar ao padrão não precisa de prévia
            previaAnterior = null
            SaimoApp.recriarTodas(); recreate(); return
        }
        previaAnterior = anterior
        previaAte = SystemClock.uptimeMillis() + PREVIA_MS
        SaimoApp.recriarTodas()
        recreate()
    }

    private fun mostrarPrevia() {
        dialogoPrevia?.dismiss()
        val faltam = { ((previaAte - SystemClock.uptimeMillis()) / 1000).coerceAtLeast(0) }
        val dlg = AlertDialog.Builder(this)
            .setTitle("Manter este tema?")
            .setMessage("Volta sozinho para o anterior em ${faltam()} s.")
            .setPositiveButton("Manter tema") { _, _ ->
                previaAnterior = null; principal.removeCallbacksAndMessages(null)
                perguntarTv()
            }
            .setNegativeButton("Voltar") { _, _ -> desfazer() }
            .setCancelable(false)
            .create()
        dialogoPrevia = dlg
        dlg.show()
        val tique = object : Runnable {
            override fun run() {
                if (previaAnterior == null) return
                if (faltam() <= 0) { dlg.dismiss(); desfazer(); return }
                dlg.setMessage("Volta sozinho para o anterior em ${faltam()} s.")
                principal.postDelayed(this, 500)
            }
        }
        principal.post(tique)
    }

    private fun desfazer() {
        val anterior = previaAnterior ?: return
        previaAnterior = null
        principal.removeCallbacksAndMessages(null)
        Temas.definir(this, anterior)
        SaimoApp.recriarTodas()
        recreate()
    }

    /** Depois de manter um tema no celular: oferece aplicar também na TV conectada. */
    private fun perguntarTv() {
        val tv = TemaPeloConnect.tvConectada() ?: return
        AlertDialog.Builder(this)
            .setTitle("Aplicar também na TV?")
            .setMessage("Mandar este tema para \"$tv\" pelo Saimo Connect. A TV pergunta antes de trocar.")
            .setPositiveButton("Enviar") { _, _ -> enviarParaTv(Temas.idAtual(this)) }
            .setNegativeButton("Agora não", null)
            .show()
    }

    private fun enviarParaTv(id: String) {
        val ok = TemaPeloConnect.oferecer(this, id) { sucesso, msg ->
            if (isFinishing || isDestroyed) { Toast.makeText(applicationContext, msg, Toast.LENGTH_LONG).show(); return@oferecer }
            AlertDialog.Builder(this).setTitle(if (sucesso) "Pronto" else "Não foi para a TV").setMessage(msg).setPositiveButton("OK", null).show()
        }
        Toast.makeText(this, if (ok) "Enviando… confirme na TV" else "Nenhuma TV conectada pelo Saimo Connect", Toast.LENGTH_LONG).show()
    }

    private fun perguntarApagar(t: Temas.Instalado) {
        AlertDialog.Builder(this)
            .setTitle("Apagar \"${t.nome}\"?")
            .setMessage("O tema sai deste aparelho. Dá para importar de novo depois.")
            .setPositiveButton("Apagar") { _, _ ->
                val emUso = Temas.idAtual(this) == t.id
                Temas.apagar(this, t.id)
                if (emUso) { SaimoApp.recriarTodas(); recreate() } else montar()
            }
            .setNegativeButton("Cancelar", null)
            .show()
    }

    private fun pedirArquivo() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*")
        val dono = intent.resolveActivity(packageManager)?.packageName
        if (dono == null || dono == "com.android.tv.frameworkpackagestubs") { procurarNaPasta(); return }
        runCatching { seletor.launch(arrayOf("*/*")) }.onFailure { procurarNaPasta() }
    }

    /** TVs sem seletor de arquivos: procura .saimo em Download e Documents. */
    private fun procurarNaPasta() {
        val pastas = listOf(android.os.Environment.DIRECTORY_DOWNLOADS, android.os.Environment.DIRECTORY_DOCUMENTS)
            .map { android.os.Environment.getExternalStoragePublicDirectory(it) }
        val achados = pastas.flatMap { p -> p.listFiles().orEmpty().filter { it.name.endsWith(".saimo", true) } }
        if (achados.isEmpty()) {
            Toast.makeText(this, "Nenhum .saimo em Download ou Documents. Copie o arquivo para lá.", Toast.LENGTH_LONG).show()
            return
        }
        AlertDialog.Builder(this).setTitle("Escolha o tema")
            .setItems(achados.map { it.name }.toTypedArray()) { _, i -> importar(Uri.fromFile(achados[i])) }
            .show()
    }

    private fun importar(uri: Uri) {
        Toast.makeText(this, "Conferindo o tema…", Toast.LENGTH_SHORT).show()
        Thread {
            val resultado = runCatching {
                val bytes = contentResolver.openInputStream(uri)?.use { entrada ->
                    val saida = java.io.ByteArrayOutputStream()
                    val buf = ByteArray(16384)
                    while (true) {
                        val n = entrada.read(buf); if (n < 0) break
                        saida.write(buf, 0, n)
                        if (saida.size() > ZipSeguro.BYTES_ARQUIVO) throw ErroTema("ZIP_GRANDE", "Arquivo maior que 8 MB")
                    }
                    saida.toByteArray()
                } ?: throw ErroTema("LEITURA", "Não deu para abrir o arquivo")
                Temas.instalar(this, bytes)
            }
            resultado.exceptionOrNull()?.let { android.util.Log.w("SaimoTema", "importar $uri falhou", it) }
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                val inst = resultado.getOrNull()
                when {
                    inst == null -> mostrarErros(listOf(Problema("LEITURA", (resultado.exceptionOrNull() as? ErroTema)?.message ?: "Não deu para abrir o arquivo")))
                    inst.id == null -> mostrarErros(inst.validacao.erros)
                    else -> {
                        val avisos = inst.validacao.avisos.filter { it.codigo !in setOf("ARQUIVO_SOBRANDO", "TEXTO_DESCONHECIDO", "EMOJI_ROKU") }
                        if (avisos.isNotEmpty()) Toast.makeText(this, avisos.take(3).joinToString("\n") { it.msg }, Toast.LENGTH_LONG).show()
                        montar()
                        aplicar(inst.id)
                    }
                }
            }
        }.start()
    }

    private fun mostrarErros(erros: List<Problema>) {
        AlertDialog.Builder(this)
            .setTitle("Este tema não pode ser usado")
            .setMessage(erros.take(8).joinToString("\n\n") { "• ${it.msg}" } + if (erros.size > 8) "\n\n…e mais ${erros.size - 8}" else "")
            .setPositiveButton("OK", null)
            .show()
    }
}
