package com.sealbook.app

import com.sealbook.app.data.crypto.Bip39Words
import org.junit.Assert.*
import org.junit.Test

class Bip39WordsTest {

    @Test
    fun testValidWord() {
        assertTrue(Bip39Words.isValidWord("abandon"))
        assertTrue(Bip39Words.isValidWord("ability"))
        assertTrue(Bip39Words.isValidWord("zoo"))
        assertFalse(Bip39Words.isValidWord("notabipword123"))
    }

    @Test
    fun testValidatePhrase() {
        val valid24 = "abandon ability able about above absent absorb abstract absurd abuse access accident account accuse achieve acid acoustic acquire across act action actor actress actual"
        val res = Bip39Words.validatePhrase(valid24)
        assertEquals(24, res.count)
        assertTrue(res.isLengthValid)
        assertTrue(res.invalidWords.isEmpty())
        assertTrue(res.isValid)

        val invalidLength = "abandon ability able"
        val resInvalidLen = Bip39Words.validatePhrase(invalidLength)
        assertEquals(3, resInvalidLen.count)
        assertFalse(resInvalidLen.isLengthValid)
        assertFalse(resInvalidLen.isValid)

        val invalidWord = "abandon ability invalidwordhere about above absent absorb abstract absurd abuse access accident account accuse achieve acid acoustic acquire across act action actor actress actual"
        val resInvalidWord = Bip39Words.validatePhrase(invalidWord)
        assertEquals(24, resInvalidWord.count)
        assertTrue(resInvalidWord.isLengthValid)
        assertEquals(1, resInvalidWord.invalidWords.size)
        assertEquals("invalidwordhere", resInvalidWord.invalidWords[0])
        assertFalse(resInvalidWord.isValid)
    }
}
