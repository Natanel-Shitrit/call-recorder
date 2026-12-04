package io.github.joroizin.callrecorder.ai

data class SummaryResult(
    val summary: String,
    val keyPoints: List<String>,
)

/**
 * Builds concise prompts for small on-device LLMs and parses their output into a short summary
 * plus bulleted key points, with graceful fallbacks for models that omit headings.
 */
object SummaryParser {
    const val SYSTEM_PROMPT =
        "You summarize phone call transcripts accurately and concisely. " +
            "Always respond in the SAME language as the transcript. " +
            "Never invent facts not present in the transcript. " +
            "Format your answer strictly as:\n" +
            "SUMMARY: <1-2 sentence overview>\n" +
            "KEY_POINTS:\n" +
            "- <key point, decision, date, price, or action item>"

    fun buildUserPrompt(callTitle: String): String =
        "Summarize this phone call with \"$callTitle\". " +
            "Include a brief SUMMARY and 2 to 5 concise KEY_POINTS (decisions, dates, numbers, or follow-ups)."

    /** Truncates very long transcripts cleanly (head + tail) so small on-device context windows don't overflow. */
    fun prepareContext(transcript: String, maxChars: Int = 9_000): String {
        val clean = transcript.trim()
        if (clean.length <= maxChars) return clean
        val headChars = (maxChars * 0.7).toInt()
        val tailChars = maxChars - headChars - 32
        return clean.take(headChars).trimEnd() + "\n[...]\n" + clean.takeLast(tailChars).trimStart()
    }

    fun parse(rawOutput: String): SummaryResult {
        val cleaned = rawOutput
            .replace(Regex("""<think>[\s\S]*?</think>""", RegexOption.IGNORE_CASE), "")
            .trim()
        if (cleaned.isEmpty()) return SummaryResult(summary = "", keyPoints = emptyList())

        val lines = cleaned.lines().map { it.trim() }.filter { it.isNotEmpty() }
        val summaryLines = ArrayList<String>()
        val points = ArrayList<String>()
        var inPoints = false

        for (line in lines) {
            val lower = line.lowercase()
            when {
                lower.startsWith("summary:") -> {
                    inPoints = false
                    val rest = line.substringAfter(':').trim()
                    if (rest.isNotEmpty()) summaryLines += rest
                }
                lower.startsWith("key_points:") || lower.startsWith("key points:") || lower.startsWith("takeaways:") -> {
                    inPoints = true
                    val rest = line.substringAfter(':').trim()
                    if (rest.isNotEmpty()) points += stripBullet(rest)
                }
                line.startsWith("-") || line.startsWith("•") || line.startsWith("*") || Regex("""^\d+[.)]\s+""").containsMatchIn(line) -> {
                    inPoints = true
                    val point = stripBullet(line)
                    if (point.isNotEmpty()) points += point
                }
                inPoints -> {
                    points += stripBullet(line)
                }
                else -> {
                    summaryLines += line
                }
            }
        }

        val summary = summaryLines.joinToString(" ").trim().ifEmpty {
            points.firstOrNull().orEmpty()
        }
        return SummaryResult(
            summary = summary.take(500),
            keyPoints = points.distinct().take(6),
        )
    }

    private fun stripBullet(line: String): String =
        line.replace(Regex("""^(?:[-•*]|\d+[.)])\s*"""), "").trim()
}
