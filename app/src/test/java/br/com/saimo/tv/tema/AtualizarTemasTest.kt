package br.com.saimo.tv.tema

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AtualizarTemasTest {
    @Test fun `so a versao maior atualiza`() {
        assertTrue(AtualizarTemas.maisNova("1.2.0", "1.1.9"))
        assertTrue(AtualizarTemas.maisNova("1.10.0", "1.9.3"))
        assertTrue(AtualizarTemas.maisNova("2.0", "1.9.9"))
        assertFalse(AtualizarTemas.maisNova("1.2.0", "1.2.0"))
        assertFalse(AtualizarTemas.maisNova("1.2.0", "1.3.0"))
        assertFalse(AtualizarTemas.maisNova("", "1.0.0"))
    }
}
