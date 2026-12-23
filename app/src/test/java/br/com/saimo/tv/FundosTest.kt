package br.com.saimo.tv

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class FundosTest {
    private val f = { c: Char -> c.toString().repeat(27) }
    private val tabela = ("0000aaaa" + f('x') + "\n" + "ABCDEFGH" + f('y') + "\n" + "zzzzzzzz" + f('z') + "\n").toByteArray()
    private fun capa(chave: String, tamanho: String = "w342") = "https://image.tmdb.org/t/p/$tamanho/$chave${"q".repeat(19)}.jpg"

    @Test fun achaOFundoDaCapa() {
        assertEquals("https://image.tmdb.org/t/p/w780/${f('x')}.jpg", Fundos.deitada(capa("0000aaaa"), tabela))
        assertEquals("https://image.tmdb.org/t/p/w780/${f('y')}.jpg", Fundos.deitada(capa("ABCDEFGH", "w500"), tabela))
        assertEquals("https://image.tmdb.org/t/p/w780/${f('z')}.jpg", Fundos.deitada(capa("zzzzzzzz"), tabela))
    }

    @Test fun oRestoFicaComoEsta() {
        assertNull(Fundos.deitada(capa("naoexist"), tabela))
        assertNull(Fundos.deitada("https://exemplo.com/logo.png", tabela))
        assertNull(Fundos.deitada(capa("0000aaaa"), ByteArray(0)))
    }
}
