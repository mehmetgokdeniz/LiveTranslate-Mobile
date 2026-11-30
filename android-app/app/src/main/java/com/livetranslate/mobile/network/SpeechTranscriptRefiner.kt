package com.livetranslate.mobile.network

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonPrimitive

/**
 * Linguistic post-processor for real-time speech recognition:
 * 1) Selects Google's primary beam-search hypothesis (avoiding longer lower-probability hallucinations),
 * 2) Merges dangling incomplete English clauses across chunk boundaries,
 * 3) Removes speech stutters, restores clipped leading pronouns, and punctuates questions/clauses
 *    so English SVO -> Turkish SOV translation produces natural, accurate Turkish sentences.
 */
object SpeechTranscriptRefiner {
    private val STUTTER_SINGLE_RE = Regex("\\b(\\w+)(\\s+\\1\\b)+", RegexOption.IGNORE_CASE)
    private val STUTTER_PAIR_RE = Regex("\\b(\\w+\\s+\\w+)(\\s+\\1\\b)+", RegexOption.IGNORE_CASE)
    private val CLIPPED_FUC_RE = Regex("\\bwhat the fuc\\b", RegexOption.IGNORE_CASE)
    private val WHAT_YOU_LIKE_RE = Regex("^what you like\\b", RegexOption.IGNORE_CASE)
    private val DROPPED_I_RE =
        Regex("^(came|went|wanted|liked|thought|told|saw|got)\\b", RegexOption.IGNORE_CASE)
    private val LIKE_IT_START_RE = Regex("^like it\\b", RegexOption.IGNORE_CASE)
    private val RUN_ON_SPLIT_RE =
        Regex(
            "([a-z']{2,})\\s+(do you|are you|did you|why would you|what do you|" +
                "what are you|how much|can you|will you|I'm your|I am your|I wanted)\\b",
            RegexOption.IGNORE_CASE,
        )
    private val QUESTION_START_RE =
        Regex(
            "^(what|why|how|where|when|who|do|does|did|are|is|can|could|would|will|should)\\b",
            RegexOption.IGNORE_CASE,
        )
    private val DANGLING_END_RE =
        Regex(
            "\\b(to|the|a|an|your|my|his|her|our|their|should|would|could|must|" +
                "was|were|just|going to|want to|trying to|when I|if I|that I|and|or|but|because|natural|" +
                "for us to get|grabbed your)\\s*$",
            RegexOption.IGNORE_CASE,
        )

    fun selectBestAlternative(alts: JsonArray): String? {
        val parsed =
            alts.mapNotNull { elem ->
                val obj = elem as? JsonObject
                val text = obj?.get("transcript")?.jsonPrimitive?.content?.trim().orEmpty()
                val conf = obj?.get("confidence")?.jsonPrimitive?.doubleOrNull ?: 0.70
                if (text.isNotEmpty()) (text to conf) else null
            }
        val first = parsed.firstOrNull() ?: return null
        var bestText = first.first
        var bestConf = first.second
        for ((text, conf) in parsed.drop(1)) {
            if (isExpandedHighConfidenceMatch(bestText, bestConf, text, conf)) {
                bestText = text
                bestConf = conf
            }
        }
        return bestText
    }

    private fun isExpandedHighConfidenceMatch(
        primaryText: String,
        primaryConf: Double,
        candidateText: String,
        candidateConf: Double,
    ): Boolean {
        val confOk = candidateConf >= 0.62 && candidateConf >= primaryConf - 0.04
        val prefixOk = candidateText.startsWith(primaryText, ignoreCase = true)
        return confOk && prefixOk && candidateText.length > primaryText.length + 2
    }

    fun isDanglingIncomplete(
        rawTranscript: String,
        sourceLang: String,
    ): Boolean {
        val isEn = sourceLang == "auto" || sourceLang.startsWith("en", ignoreCase = true)
        val cleaned = rawTranscript.trim()
        val wordCount = cleaned.split(Regex("\\s+")).size
        return isEn && wordCount in 1..9 && DANGLING_END_RE.containsMatchIn(cleaned)
    }

    fun refineForTranslation(
        rawTranscript: String,
        sourceLang: String,
    ): String {
        val s0 = rawTranscript.trim()
        val isEnglish = sourceLang == "auto" || sourceLang.startsWith("en", ignoreCase = true)
        if (s0.isEmpty() || !isEnglish) return s0

        var s = CLIPPED_FUC_RE.replace(s0, "what the fuck")
        s = STUTTER_SINGLE_RE.replace(s, "$1")
        s = STUTTER_PAIR_RE.replace(s, "$1")
        s = WHAT_YOU_LIKE_RE.replace(s, "do you like")
        s = DROPPED_I_RE.replace(s, "I $1")
        s = LIKE_IT_START_RE.replace(s, "I like it")
        s = RUN_ON_SPLIT_RE.replace(s, "$1. $2")

        val clauses = s.split('.').map { it.trim() }.filter { it.isNotEmpty() }
        return if (clauses.isEmpty()) {
            s
        } else {
            clauses.joinToString(" ") { clause -> punctuateClause(clause) }
        }
    }

    private fun punctuateClause(clause: String): String {
        val cap = clause.replaceFirstChar { if (it.isLowerCase()) it.titlecase() else it.toString() }
        val hasPunct = cap.endsWith("?") || cap.endsWith(".") || cap.endsWith("!")
        return when {
            hasPunct -> cap
            QUESTION_START_RE.containsMatchIn(cap) -> "$cap?"
            else -> "$cap."
        }
    }
}
