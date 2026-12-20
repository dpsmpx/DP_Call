// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive

/** An unresolved point as stated in a single quote. This does not determine
 * whether a later reply settled it. Only accept cues at the start of the row. */
internal object ExplicitOpenQuestions {
    private val spaces = Regex("""[\s\p{Zs}]+""")
    private const val PENDING = "(?:пока |еще |все еще |до сих пор )?"
    private const val ACTION = "(?:уточнить|выяснить|решить|согласовать|определить|обсудить)"
    private val cue = Regex(
        """^(?:(?:у нас |нам |мне )?$PENDING(?:осталось|остается|предстоит) (?:только )?$ACTION""" +
            """|(?:мы )?${PENDING}не (?:решили|определились|договорились|согласовали)""" +
            """|(?:этот )?вопрос $PENDING(?:остается открытым|открыт|не решен|не закрыт|без ответа)""" +
            """|(?:у нас )?(?:остался|остается) (?:открытый |нерешенный )?вопрос""" +
            """|(?:пока|еще) не ?(?:ясно|известно|понятно))""" +
            """(?![\p{L}\p{N}_-]| ли(?![\p{L}\p{N}]))"""
    )
    // Abstain on common conditionals, reported examples and mixed statements.
    private val ambiguous = Regex(
        """(?<![\p{L}\p{N}])(?:если|бы|например|возможно|наверное|но|зато|однако|теперь|потом|""" +
            """уже|в итоге|позже|в результате|больше не|не надо|не нужно|вопрос закрыт|вопрос решен)(?![\p{L}\p{N}])"""
    )

    private val resolution = Regex(
        """(?<![\p{L}\p{N}])(?:решили|согласовали|договорились|определились|закрыли|выяснили|уточнили)(?![\p{L}\p{N}])"""
    )

    /** Input is a single length-checked, lowercased row with ё folded to е. */
    fun matches(normalized: String): Boolean {
        if ('?' in normalized) return false
        val text = spaces.replace(normalized, " ").trim()
        val match = cue.find(text) ?: return false
        // Search after the cue so "не решили" itself never counts as a resolution.
        return !ambiguous.containsMatchIn(text) && resolution.find(text, match.range.last + 1) == null
    }
}
