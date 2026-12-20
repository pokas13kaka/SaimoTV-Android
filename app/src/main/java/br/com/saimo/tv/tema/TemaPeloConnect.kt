package br.com.saimo.tv.tema

import android.app.Activity
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.Base64
import android.util.Log
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.security.MessageDigest

/**
 * Levar o tema do celular para a TV pelo Saimo Connect (seção 15.1 do guia,
 * plano 1.4.1). Vai pelo mesmo WebSocket do controle, na rede de casa — nada
 * passa pela internet.
 *
 *   celular → TV   temaOferta {id, versao, nome, bytes, sha256}   (ou temaPadrao)
 *   TV             pergunta na tela: "O celular X quer trocar o tema para Y" (texto protegido)
 *   TV → celular   temaPedir                     | temaRecusado
 *   celular → TV   temaParte {i, n, b64} … (pedaços de 192 KB; o WebSocket da TV aceita até 1 MB)
 *   TV             confere tamanho e SHA-256, valida, instala, aplica no perfil aberto
 *   TV → celular   temaAplicado {id, nome}        | temaErro {msg}
 *
 * Só TV Box e Fire TV (Fire OS) recebem por enquanto: TV com Saimo antigo
 * ignora a mensagem e o celular avisa depois de 60 s.
 */
object TemaPeloConnect {
    private const val TAG = "SaimoTemaConnect"
    private const val PEDACO = 192 * 1024
    private const val ESPERA_MS = 60_000L
    private val principal = Handler(Looper.getMainLooper())

    // ---------------------------------------------------------------- celular

    /** O lado do celular (definido pelo ConnectCliente, que só existe no app de celular). */
    interface Transporte {
        /** Nome da TV conectada que aceita temas (TV Box/Fire OS), ou null. */
        fun tvConectada(): String?
        fun enviar(j: JSONObject): Boolean
    }

    @Volatile var transporte: Transporte? = null

    private class Envio(val id: String, val nome: String, val bytes: ByteArray?, val aoFim: (ok: Boolean, msg: String) -> Unit)
    @Volatile private var envio: Envio? = null
    private val esgotou = Runnable {
        envio?.let { e -> envio = null; e.aoFim(false, "A TV não respondeu. Confira se o Saimo da TV está atualizado e aberto.") }
    }

    fun tvConectada(): String? = runCatching { transporte?.tvConectada() }.getOrNull()

    /**
     * Oferece à TV o tema instalado [id] (vazio = voltar a TV ao padrão do Saimo).
     * [aoFim] roda na thread principal com o resultado.
     */
    fun oferecer(c: Context, id: String, aoFim: (ok: Boolean, msg: String) -> Unit): Boolean {
        val t = transporte ?: return false
        if (t.tvConectada() == null) return false
        principal.removeCallbacks(esgotou)
        if (id.isEmpty()) {
            envio = Envio("", "Padrão do Saimo", null, aoFim)
            principal.postDelayed(esgotou, ESPERA_MS)
            return t.enviar(JSONObject().put("t", "temaPadrao"))
        }
        val arquivo = File(Temas.raiz(c), "$id/tema.saimo")
        if (!arquivo.exists()) { aoFim(false, "Este tema não tem o arquivo original. Importe de novo para enviar."); return true }
        val bytes = arquivo.readBytes()
        val nome = Temas.instalados(c).firstOrNull { it.id == id }?.nome ?: id
        val versao = Temas.instalados(c).firstOrNull { it.id == id }?.versao ?: ""
        envio = Envio(id, nome, bytes, aoFim)
        principal.postDelayed(esgotou, ESPERA_MS)
        return t.enviar(JSONObject().put("t", "temaOferta").put("id", id).put("versao", versao).put("nome", nome)
            .put("bytes", bytes.size).put("sha256", sha256(bytes)))
    }

    /** Mensagens da TV para o celular. Devolve true se era sobre tema. */
    fun noCelular(msg: JSONObject): Boolean {
        val tipo = msg.optString("t")
        if (!tipo.startsWith("tema")) return false
        val e = envio ?: return true
        when (tipo) {
            "temaPedir" -> {
                val bytes = e.bytes ?: return true
                principal.removeCallbacks(esgotou)
                principal.postDelayed(esgotou, ESPERA_MS)
                Thread {
                    val t = transporte
                    val n = (bytes.size + PEDACO - 1) / PEDACO
                    var ok = t != null
                    for (i in 0 until n) {
                        if (!ok) break
                        val de = i * PEDACO
                        val ate = minOf(bytes.size, de + PEDACO)
                        val b64 = Base64.encodeToString(bytes, de, ate - de, Base64.NO_WRAP)
                        ok = t!!.enviar(JSONObject().put("t", "temaParte").put("id", e.id).put("i", i).put("n", n).put("b64", b64))
                    }
                    if (!ok) principal.post { fim(false, "A conexão com a TV caiu no meio do envio.") }
                }.start()
            }
            "temaRecusado" -> fim(false, "A TV recusou o tema.")
            "temaAplicado" -> fim(true, if (e.id.isEmpty()) "A TV voltou ao padrão do Saimo." else "Tema \"${e.nome}\" aplicado na TV.")
            "temaErro" -> fim(false, "A TV não aceitou o tema: ${msg.optString("msg").ifBlank { "erro desconhecido" }}")
        }
        return true
    }

    private fun fim(ok: Boolean, texto: String) {
        principal.removeCallbacks(esgotou)
        val e = envio ?: return
        envio = null
        principal.post { e.aoFim(ok, texto) }
    }

    // ---------------------------------------------------------------- TV

    private class Recebendo(val id: String, val nome: String, val tamanho: Int, val sha: String) {
        val dados = ByteArrayOutputStream(tamanho)
        var proxima = 0
    }

    /** Um recebimento por celular conectado (chave: id do celular). */
    private val recebendo = HashMap<String, Recebendo>()

    /**
     * Mensagens do celular para a TV. [celular] é o nome do aparelho (já aprovado
     * no Connect); [responder] manda texto de volta pelo mesmo WebSocket.
     */
    fun naTv(c: Context, cid: String, celular: String, msg: JSONObject, responder: (String) -> Unit): Boolean {
        val tipo = msg.optString("t")
        if (tipo != "temaOferta" && tipo != "temaParte" && tipo != "temaPadrao") return false
        fun erro(texto: String) { synchronized(recebendo) { recebendo.remove(cid) }; responder(JSONObject().put("t", "temaErro").put("msg", texto).toString()) }
        when (tipo) {
            "temaPadrao" -> perguntar(celular, "Padrão do Saimo", responder) {
                principal.post { aplicarNaTv(c, ""); responder(JSONObject().put("t", "temaAplicado").put("id", "").toString()) }
            }
            "temaOferta" -> {
                val id = msg.optString("id"); val nome = msg.optString("nome").take(30).ifBlank { id }
                val tamanho = msg.optInt("bytes"); val sha = msg.optString("sha256")
                if (id.isBlank() || tamanho <= 0 || tamanho > ZipSeguro.BYTES_ARQUIVO || sha.length != 64) { erro("oferta inválida"); return true }
                perguntar(celular, nome, responder) {
                    synchronized(recebendo) { recebendo[cid] = Recebendo(id, nome, tamanho, sha.lowercase()) }
                    responder(JSONObject().put("t", "temaPedir").put("id", id).toString())
                }
            }
            "temaParte" -> {
                val r = synchronized(recebendo) { recebendo[cid] } ?: return true
                val i = msg.optInt("i", -1); val n = msg.optInt("n", 0)
                if (msg.optString("id") != r.id || i != r.proxima) { erro("pedaço fora de ordem"); return true }
                val parte = runCatching { Base64.decode(msg.optString("b64"), Base64.NO_WRAP) }.getOrNull() ?: run { erro("pedaço corrompido"); return true }
                if (r.dados.size() + parte.size > r.tamanho) { erro("tema maior que o anunciado"); return true }
                r.dados.write(parte)
                r.proxima++
                if (r.proxima < n) return true
                synchronized(recebendo) { recebendo.remove(cid) }
                val bytes = r.dados.toByteArray()
                if (bytes.size != r.tamanho || sha256(bytes) != r.sha) { erro("o arquivo chegou diferente do enviado"); return true }
                Thread {
                    val inst = runCatching { Temas.instalar(c, bytes) }.getOrNull()
                    when {
                        inst == null -> erro("não deu para instalar")
                        inst.id == null -> erro(inst.validacao.erros.take(3).joinToString("; ") { it.msg })
                        else -> principal.post {
                            aplicarNaTv(c, inst.id)
                            responder(JSONObject().put("t", "temaAplicado").put("id", inst.id).put("nome", r.nome).toString())
                        }
                    }
                }.start()
            }
        }
        return true
    }

    /** Pergunta na TV (texto protegido: tema.pedido). Sem resposta em 60 s, recusa. */
    private fun perguntar(celular: String, tema: String, responder: (String) -> Unit, aoAceitar: () -> Unit) {
        principal.post {
            val tela = br.com.saimo.tv.SaimoApp.atividadeAtual
            if (tela == null || tela.isFinishing || tela.isDestroyed) {
                responder(JSONObject().put("t", "temaRecusado").put("motivo", "TV sem tela aberta").toString()); return@post
            }
            var respondeu = false
            val recusar = { if (!respondeu) { respondeu = true; responder(JSONObject().put("t", "temaRecusado").toString()) } }
            val dlg = AlertDialog.Builder(tela, androidx.appcompat.R.style.Theme_AppCompat_Dialog_Alert)
                .setTitle("Trocar o tema da TV?")
                .setMessage("O celular \"${celular.take(40)}\" quer trocar o tema desta TV para \"$tema\".\n\n" +
                    "Para voltar depois: Ajustes → Temas, ou segure Voltar por 5 segundos em Ajustes.")
                .setPositiveButton("Aceitar") { _, _ -> if (!respondeu) { respondeu = true; aoAceitar() } }
                .setNegativeButton("Recusar") { _, _ -> recusar() }
                .setOnCancelListener { recusar() }
                .create()
            dlg.show()
            principal.postDelayed({ if (!respondeu) { runCatching { dlg.dismiss() }; recusar() } }, ESPERA_MS)
        }
    }

    private fun aplicarNaTv(c: Context, id: String) {
        Temas.definir(c, id)
        br.com.saimo.tv.SaimoApp.recriarTodas()
        val tela: Activity? = br.com.saimo.tv.SaimoApp.atividadeAtual
        // Telas fora do menu (ex.: Temas) também se refazem; o player pega na próxima abertura.
        if (tela != null && tela !is br.com.saimo.tv.TelaComMenu && Pintor.tela(tela) != "player" && !tela.isFinishing) tela.recreate()
        val nome = if (id.isEmpty()) "Padrão do Saimo" else Temas.instalados(c).firstOrNull { it.id == id }?.nome ?: id
        Toast.makeText(c, "Tema \"$nome\" aplicado", Toast.LENGTH_LONG).show()
        Log.i(TAG, "tema $id aplicado pelo Connect")
    }

    private fun sha256(b: ByteArray): String = MessageDigest.getInstance("SHA-256").digest(b).joinToString("") { "%02x".format(it) }
}
