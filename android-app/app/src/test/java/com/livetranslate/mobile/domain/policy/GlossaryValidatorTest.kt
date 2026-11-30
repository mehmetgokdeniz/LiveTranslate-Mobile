package com.livetranslate.mobile.domain.policy

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class GlossaryValidatorTest {
    @Test
    fun `rejects creating 21st glossary with GLOSSARY_LIMIT_EXCEEDED`() {
        val result =
            GlossaryValidator.validate(
                name = "Tech Terms",
                terms = listOf(GlossaryTermDraft("Sharding", "Parcalama")),
                existingActiveCount = GlossaryValidator.MAX_GLOSSARIES,
                isNewGlossary = true,
            )
        assertTrue(result is GlossaryValidationResult.Invalid)
        assertEquals("GLOSSARY_LIMIT_EXCEEDED", (result as GlossaryValidationResult.Invalid).errorCode)
    }

    @Test
    fun `allows updating existing glossary when already at 20 active glossaries`() {
        val result =
            GlossaryValidator.validate(
                name = "  Cloud Terms  ",
                terms = listOf(GlossaryTermDraft("  Pod ", " Pod "), GlossaryTermDraft("", "")),
                existingActiveCount = GlossaryValidator.MAX_GLOSSARIES,
                isNewGlossary = false,
            )
        assertTrue(result is GlossaryValidationResult.Valid)
        val valid = result as GlossaryValidationResult.Valid
        assertEquals("Cloud Terms", valid.normalizedName)
        assertEquals(1, valid.normalizedTerms.size)
        assertEquals("Pod", valid.normalizedTerms.first().sourceTerm)
    }

    @Test
    fun `rejects more than 50 terms and duplicate case-insensitive source terms`() {
        val fiftyOne = (1..51).map { GlossaryTermDraft("term-$it", "cevir-$it") }
        val overLimit = GlossaryValidator.validate("Big", fiftyOne, existingActiveCount = 0, isNewGlossary = true)
        assertEquals("GLOSSARY_LIMIT_EXCEEDED", (overLimit as GlossaryValidationResult.Invalid).errorCode)

        val dupes =
            GlossaryValidator.validate(
                name = "Dupes",
                terms = listOf(GlossaryTermDraft("Cache", "Onbellek"), GlossaryTermDraft("cache", "Kasa")),
                existingActiveCount = 0,
                isNewGlossary = true,
            )
        assertEquals("VALIDATION_ERROR", (dupes as GlossaryValidationResult.Invalid).errorCode)
    }

    @Test
    fun `rejects blank name or partially empty term pair`() {
        val blankName = GlossaryValidator.validate("   ", emptyList(), existingActiveCount = 0, isNewGlossary = true)
        assertEquals("VALIDATION_ERROR", (blankName as GlossaryValidationResult.Invalid).errorCode)

        val halfTerm =
            GlossaryValidator.validate(
                name = "Partial",
                terms = listOf(GlossaryTermDraft("Sharding", "")),
                existingActiveCount = 0,
                isNewGlossary = true,
            )
        assertEquals("VALIDATION_ERROR", (halfTerm as GlossaryValidationResult.Invalid).errorCode)
    }
}
