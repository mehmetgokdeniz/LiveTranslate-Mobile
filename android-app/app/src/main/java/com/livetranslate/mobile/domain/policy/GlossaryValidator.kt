package com.livetranslate.mobile.domain.policy

data class GlossaryTermDraft(
    val sourceTerm: String,
    val targetTerm: String,
)

sealed interface GlossaryValidationResult {
    data class Valid(val normalizedName: String, val normalizedTerms: List<GlossaryTermDraft>) :
        GlossaryValidationResult

    data class Invalid(val errorCode: String, val message: String) : GlossaryValidationResult
}

/**
 * Enforces docs/01_PRD.md Module 5 & docs/ERROR_CATALOG.md glossary constraints:
 * - Max 20 active glossaries per user
 * - Max 50 term pairs per glossary
 * - Name 1..60 chars, source/target terms 1..80 chars, unique source terms
 */
object GlossaryValidator {
    const val MAX_GLOSSARIES: Int = 20
    const val MAX_TERMS_PER_GLOSSARY: Int = 50
    const val MAX_NAME_LEN: Int = 60
    const val MAX_TERM_LEN: Int = 80

    fun validate(
        name: String,
        terms: List<GlossaryTermDraft>,
        existingActiveCount: Int,
        isNewGlossary: Boolean,
    ): GlossaryValidationResult {
        val trimmedName = name.trim()
        val normalizedTerms =
            terms
                .map { GlossaryTermDraft(it.sourceTerm.trim(), it.targetTerm.trim()) }
                .filter { it.sourceTerm.isNotEmpty() || it.targetTerm.isNotEmpty() }

        return when {
            isNewGlossary && existingActiveCount >= MAX_GLOSSARIES ->
                GlossaryValidationResult.Invalid(
                    "GLOSSARY_LIMIT_EXCEEDED",
                    "You can save up to $MAX_GLOSSARIES custom glossaries.",
                )

            trimmedName.length !in 1..MAX_NAME_LEN ->
                GlossaryValidationResult.Invalid(
                    "VALIDATION_ERROR",
                    "Glossary name must be between 1 and $MAX_NAME_LEN characters.",
                )

            normalizedTerms.size > MAX_TERMS_PER_GLOSSARY ->
                GlossaryValidationResult.Invalid(
                    "GLOSSARY_LIMIT_EXCEEDED",
                    "Each glossary supports up to $MAX_TERMS_PER_GLOSSARY term pairs.",
                )

            normalizedTerms.any { !isValidTermPair(it) } ->
                GlossaryValidationResult.Invalid(
                    "VALIDATION_ERROR",
                    "Each source and target term must be 1 to $MAX_TERM_LEN characters.",
                )

            hasDuplicateSourceTerms(normalizedTerms) ->
                GlossaryValidationResult.Invalid(
                    "VALIDATION_ERROR",
                    "Duplicate source terms are not allowed in the same glossary.",
                )

            else -> GlossaryValidationResult.Valid(trimmedName, normalizedTerms)
        }
    }

    private fun isValidTermPair(term: GlossaryTermDraft): Boolean =
        term.sourceTerm.length in 1..MAX_TERM_LEN && term.targetTerm.length in 1..MAX_TERM_LEN

    private fun hasDuplicateSourceTerms(terms: List<GlossaryTermDraft>): Boolean {
        val seen = HashSet<String>(terms.size)
        return terms.any { !seen.add(it.sourceTerm.lowercase()) }
    }
}
