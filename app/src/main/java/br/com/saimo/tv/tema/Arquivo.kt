package br.com.saimo.tv.tema

import java.io.ByteArrayOutputStream
import java.util.zip.Inflater

/**
 * Leitura segura do `.saimo` (ZIP) e inspeção leve de imagens e fontes.
 * Tradução de saimo-tema/src/zip.ts e midia.ts.
 */
class ErroTema(val codigo: String, mensagem: String) : Exception(mensagem)

object ZipSeguro {
    const val BYTES_ARQUIVO = 8 * 1024 * 1024
    const val BYTES_DESCOMPACTADO = 20 * 1024 * 1024
    const val ARQUIVOS = 200

    fun ehLixo(nome: String): Boolean = nome.startsWith("__MACOSX/") || Regex("(^|/)\\.DS_Store$").containsMatchIn(nome) ||
        Regex("(?i)(^|/)(Thumbs\\.db|desktop\\.ini)$").containsMatchIn(nome)

    fun nomeSeguro(nome: String): Boolean {
        if (nome.isEmpty() || nome.length > 120) return false
        if (nome.startsWith("/") || nome.contains('\\') || nome.contains(':') || nome.contains('\u0000')) return false
        return nome.split('/').none { it == ".." || it == "." }
    }

    private fun u16(b: ByteArray, i: Int) = (b[i].toInt() and 0xff) or ((b[i + 1].toInt() and 0xff) shl 8)
    private fun u32(b: ByteArray, i: Int): Long = (u16(b, i).toLong() or (u16(b, i + 2).toLong() shl 16)) and 0xffffffffL

    fun ler(bytes: ByteArray): LinkedHashMap<String, ByteArray> {
        if (bytes.size > BYTES_ARQUIVO) {
            throw ErroTema("ZIP_GRANDE", "Arquivo com %.1f MB; o máximo é %d MB".format(bytes.size / 1048576.0, BYTES_ARQUIVO / 1048576))
        }
        var fim = -1
        var i = bytes.size - 22
        while (i >= maxOf(0, bytes.size - 65557)) {
            if (u32(bytes, i) == 0x06054b50L) { fim = i; break }
            i--
        }
        if (fim < 0) throw ErroTema("ZIP_INVALIDO", "Não é um arquivo .saimo válido (ZIP corrompido ou outro formato)")
        val quantos = u16(bytes, fim + 10)
        if (quantos > ARQUIVOS + 50) throw ErroTema("ZIP_ARQUIVOS", "Arquivos demais ($quantos); o máximo é $ARQUIVOS")
        var p = u32(bytes, fim + 16).toInt()
        val saida = LinkedHashMap<String, ByteArray>()
        var total = 0L
        repeat(quantos) {
            if (p < 0 || p + 46 > bytes.size || u32(bytes, p) != 0x02014b50L) throw ErroTema("ZIP_INVALIDO", "Diretório do ZIP corrompido")
            val flags = u16(bytes, p + 8)
            val metodo = u16(bytes, p + 10)
            val tamComp = u32(bytes, p + 20)
            val tamReal = u32(bytes, p + 24)
            val lenNome = u16(bytes, p + 28)
            val local = u32(bytes, p + 42).toInt()
            val nome = String(bytes, p + 46, lenNome, Charsets.UTF_8)
            p += 46 + lenNome + u16(bytes, p + 30) + u16(bytes, p + 32)
            if (nome.endsWith("/") || ehLixo(nome)) return@repeat
            if (flags and 1 != 0) throw ErroTema("ZIP_SENHA", "O arquivo tem senha; zipe sem senha")
            if (!nomeSeguro(nome)) throw ErroTema("ZIP_CAMINHO", "Caminho não permitido no ZIP: $nome")
            if (saida.size >= ARQUIVOS) throw ErroTema("ZIP_ARQUIVOS", "Arquivos demais; o máximo é $ARQUIVOS")
            total += tamReal
            if (total > BYTES_DESCOMPACTADO) throw ErroTema("ZIP_BOMBA", "Conteúdo descompactado passa de ${BYTES_DESCOMPACTADO / 1048576} MB")
            if (local < 0 || local + 30 > bytes.size || u32(bytes, local) != 0x04034b50L) throw ErroTema("ZIP_INVALIDO", "Entrada do ZIP corrompida")
            val dados = local + 30 + u16(bytes, local + 26) + u16(bytes, local + 28)
            if (dados + tamComp > bytes.size) throw ErroTema("ZIP_INVALIDO", "Entrada do ZIP corrompida")
            val conteudo = when (metodo) {
                0 -> {
                    if (tamComp != tamReal) throw ErroTema("ZIP_INVALIDO", "Tamanho inconsistente em $nome")
                    bytes.copyOfRange(dados, dados + tamComp.toInt())
                }
                8 -> inflar(bytes, dados, tamComp.toInt(), tamReal).also {
                    if (it.size.toLong() != tamReal) throw ErroTema("ZIP_INVALIDO", "Tamanho inconsistente em $nome")
                }
                else -> throw ErroTema("ZIP_METODO", "Compressão não suportada em $nome (use ZIP comum)")
            }
            saida[nome] = conteudo
        }
        return saida
    }

    private fun inflar(b: ByteArray, de: Int, tam: Int, esperado: Long): ByteArray {
        val inf = Inflater(true)
        try {
            inf.setInput(b, de, tam)
            val out = ByteArrayOutputStream()
            val buf = ByteArray(16384)
            while (!inf.finished()) {
                val n = inf.inflate(buf)
                if (n == 0 && (inf.needsInput() || inf.needsDictionary())) break
                out.write(buf, 0, n)
                if (out.size() > esperado || out.size() > BYTES_DESCOMPACTADO) {
                    throw ErroTema("ZIP_BOMBA", "Conteúdo descompactado maior que o declarado ou que o limite")
                }
            }
            return out.toByteArray()
        } catch (e: java.util.zip.DataFormatException) {
            throw ErroTema("ZIP_INVALIDO", "Dados do ZIP corrompidos")
        } finally {
            inf.end()
        }
    }
}

object Midia {
    data class Dimensoes(val largura: Int, val altura: Int, val formato: String)

    private fun ub(b: ByteArray, i: Int) = b[i].toInt() and 0xff
    private fun be32(b: ByteArray, i: Int) = (ub(b, i) shl 24) or (ub(b, i + 1) shl 16) or (ub(b, i + 2) shl 8) or ub(b, i + 3)
    private fun be16(b: ByteArray, i: Int) = (ub(b, i) shl 8) or ub(b, i + 1)

    fun dimensoes(b: ByteArray): Dimensoes? {
        if (b.size > 24 && ub(b, 0) == 0x89 && b[1] == 'P'.code.toByte() && b[2] == 'N'.code.toByte() && b[3] == 'G'.code.toByte()) {
            return Dimensoes(be32(b, 16), be32(b, 20), "png")
        }
        if (b.size > 4 && ub(b, 0) == 0xff && ub(b, 1) == 0xd8) {
            var i = 2
            while (i + 9 < b.size) {
                if (ub(b, i) != 0xff) { i++; continue }
                val m = ub(b, i + 1)
                if (m == 0xd8 || m == 0x01 || m in 0xd0..0xd7) { i += 2; continue }
                val len = be16(b, i + 2)
                if (m in 0xc0..0xc3 || m in 0xc5..0xc7 || m in 0xc9..0xcb || m in 0xcd..0xcf) {
                    return Dimensoes(be16(b, i + 7), be16(b, i + 5), "jpg")
                }
                i += 2 + len
            }
            return null
        }
        if (b.size > 30 && String(b, 0, 4, Charsets.ISO_8859_1) == "RIFF" && String(b, 8, 4, Charsets.ISO_8859_1) == "WEBP") {
            return when (String(b, 12, 4, Charsets.ISO_8859_1)) {
                "VP8 " -> Dimensoes((ub(b, 26) or (ub(b, 27) shl 8)) and 0x3fff, (ub(b, 28) or (ub(b, 29) shl 8)) and 0x3fff, "webp")
                "VP8L" -> {
                    val bits = ub(b, 21) or (ub(b, 22) shl 8) or (ub(b, 23) shl 16) or (ub(b, 24) shl 24)
                    Dimensoes((bits and 0x3fff) + 1, ((bits shr 14) and 0x3fff) + 1, "webp")
                }
                "VP8X" -> Dimensoes(1 + (ub(b, 24) or (ub(b, 25) shl 8) or (ub(b, 26) shl 16)), 1 + (ub(b, 27) or (ub(b, 28) shl 8) or (ub(b, 29) shl 16)), "webp")
                else -> null
            }
        }
        return null
    }

    fun tipoReal(b: ByteArray): String? {
        dimensoes(b)?.let { return it.formato }
        if (b.size < 12) return null
        val a = String(b, 0, 4, Charsets.ISO_8859_1)
        return when {
            a == "OggS" -> "ogg"
            a == "OTTO" -> "otf"
            ub(b, 0) == 0 && ub(b, 1) == 1 && ub(b, 2) == 0 && ub(b, 3) == 0 -> "ttf"
            a == "true" -> "ttf"
            String(b, 4, 4, Charsets.ISO_8859_1) == "ftyp" -> if (String(b, 8, 3, Charsets.ISO_8859_1) == "M4A" || String(b, 8, 3, Charsets.ISO_8859_1) == "M4B") "m4a" else "mp4"
            else -> null
        }
    }

    const val ACENTOS = "ÁÂÃÀÇÉÊÍÓÔÕÚáâãàçéêíóôõú"

    /** Caracteres que faltam na cmap da fonte; null = fonte ilegível. */
    fun faltandoNaFonte(b: ByteArray, caracteres: String = ACENTOS): String? = try {
        val tabelas = be16(b, 4)
        var cmap = -1
        for (i in 0 until tabelas) {
            val r = 12 + i * 16
            if (String(b, r, 4, Charsets.ISO_8859_1) == "cmap") cmap = be32(b, r + 8)
        }
        if (cmap < 0) null else {
            val testes = mutableListOf<(Int) -> Boolean>()
            for (i in 0 until be16(b, cmap + 2)) {
                val plat = be16(b, cmap + 4 + i * 8); val enc = be16(b, cmap + 6 + i * 8)
                if (!(plat == 3 && (enc == 1 || enc == 10)) && plat != 0) continue
                val sub = cmap + be32(b, cmap + 8 + i * 8)
                when (be16(b, sub)) {
                    4 -> {
                        val segs = be16(b, sub + 6) / 2
                        val fins = sub + 14; val inicios = fins + segs * 2 + 2; val deltas = inicios + segs * 2; val offs = deltas + segs * 2
                        testes += { c ->
                            var achou = false
                            for (s in 0 until segs) {
                                if (c > be16(b, fins + s * 2)) continue
                                val ini = be16(b, inicios + s * 2)
                                if (c < ini) break
                                val off = be16(b, offs + s * 2)
                                achou = if (off == 0) ((c + be16(b, deltas + s * 2).toShort()) and 0xffff) != 0
                                else be16(b, offs + s * 2 + off + (c - ini) * 2) != 0
                                break
                            }
                            achou
                        }
                    }
                    12 -> {
                        val grupos = be32(b, sub + 12)
                        testes += { c -> (0 until grupos).any { g -> val r = sub + 16 + g * 12; c >= be32(b, r) && c <= be32(b, r + 4) } }
                    }
                }
            }
            if (testes.isEmpty()) null else caracteres.filter { ch -> testes.none { it(ch.code) } }
        }
    } catch (e: IndexOutOfBoundsException) {
        null
    }
}
