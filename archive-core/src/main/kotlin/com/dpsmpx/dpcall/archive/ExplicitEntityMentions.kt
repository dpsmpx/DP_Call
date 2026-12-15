// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive

data class ExplicitEntityMention(val kind:NoteKind,val literal:String)

/** Conservative literal candidates, not a general NER or identity resolver.
 * Case-sensitive names; case-insensitive cues. No dictionaries, remote inference or contact access. */
object ExplicitEntityMentions{
    private const val MAX_LITERAL=128
    private const val WORD="[\\p{Lu}][\\p{Ll}\\p{M}]{1,39}(?:-[\\p{Lu}][\\p{Ll}\\p{M}]{1,39})?"
    private const val PERSON_CUE="(?iu:меня зовут|его зовут|её зовут|ее зовут|имя\\s*:|my name is|his name is|her name is|name\\s*:)"
    private const val ORG_CUE="(?iu:компания|организация|фирма|ооо|пао|ао|company|organization|organisation)"
    private val person=Regex("(?<![\\p{L}\\p{N}])$PERSON_CUE\\s+($WORD(?:[ \\t]+$WORD){0,2})(?![\\p{L}\\p{N}-])")
    private val quoted=Regex("(?<![\\p{L}\\p{N}])$ORG_CUE\\s*(?:«([^«»\\r\\n]{1,128})»|\"([^\"\\r\\n]{1,128})\")")
    private val organization=Regex("(?<![\\p{L}\\p{N}])$ORG_CUE[ \\t]+($WORD|[\\p{Lu}][\\p{Lu}\\p{N}]{1,19})(?![\\p{L}\\p{N}-])")
    private val nonNames=setOf("Неизвестно","Неизвестный","Неизвестная","Никто","Нет","Unknown","Nobody","None")
    fun find(text:String,guard:()->Unit={}):List<ExplicitEntityMention>{
        guard()
        require(text.length<=RussianConversationNotes.MAX_QUOTE_CHARS)
        val result=LinkedHashSet<ExplicitEntityMention>()
        fun add(kind:NoteKind,literal:String){
            guard()
            if(literal.length in 2..MAX_LITERAL&&literal==literal.trim()&&
                literal.any{it.isLetter()}&&literal.none{it.isISOControl()}&&literal !in nonNames)
                result.add(ExplicitEntityMention(kind,literal))
        }
        person.findAll(text).forEach{add(NoteKind.PERSON,it.groupValues[1])}
        quoted.findAll(text).forEach{add(NoteKind.ORGANIZATION,it.groupValues[1].ifEmpty{it.groupValues[2]})}
        organization.findAll(text).forEach{add(NoteKind.ORGANIZATION,it.groupValues[1])}
        guard()
        return result.toList()
    }
}
