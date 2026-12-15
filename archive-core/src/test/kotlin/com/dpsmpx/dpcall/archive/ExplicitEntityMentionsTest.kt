// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive

import org.junit.Assert.*
import org.junit.Test
import java.util.UUID
import java.util.concurrent.CancellationException
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream

class ExplicitEntityMentionsTest{
    private val id=UUID.randomUUID()
    private val model=AsrModel("test","1","test","test","a".repeat(64),1)
    private fun text(vararg rows:String)=LocalTranscript(model,rows.mapIndexed{i,s->TranscriptSegment(i*100L,i*100L+90,s)})
    private fun mentions(s:String)=ExplicitEntityMentions.find(s)
    private fun report(vararg rows:String)=RussianConversationNotes.analyze(id,text(*rows))
    @Test fun explicitRussianName(){
        assertEquals(listOf(ExplicitEntityMention(NoteKind.PERSON,"Иван Петров")),mentions("Меня зовут Иван Петров."))
    }
    @Test fun explicitEnglishName(){
        assertEquals(listOf(ExplicitEntityMention(NoteKind.PERSON,"Jane Smith")),mentions("My name is Jane Smith."))
    }
    @Test fun quotedOrganization(){
        assertEquals(listOf(ExplicitEntityMention(NoteKind.ORGANIZATION,"Северный ветер")),mentions("Компания «Северный ветер»."))
    }
    @Test fun explicitLegalForm(){
        assertEquals(listOf(ExplicitEntityMention(NoteKind.ORGANIZATION,"Ромашка")),mentions("ООО Ромашка."))
    }
    @Test fun englishOrganization(){
        assertEquals(listOf(ExplicitEntityMention(NoteKind.ORGANIZATION,"ACME")),mentions("company ACME."))
    }
    @Test fun unmarkedCapitalizedWordsNotNames(){
        assertTrue(mentions("Иван Петров приехал в Москву.").isEmpty())
    }
    @Test fun lowercaseAndUnknownSkipped(){
        assertTrue(mentions("Меня зовут иван. Имя: Неизвестно.").isEmpty())
    }
    @Test fun noPartialLongName(){
        assertTrue(mentions("Меня зовут И"+"в".repeat(60)).isEmpty())
    }
    @Test fun originalCaseAndEvidence(){
        val input=text("Меня зовут Иван Петров.","Компания «Северный ветер».")
        val notes=RussianConversationNotes.analyze(id,input).notes.filter{it.kind in ConversationAnalysisTemplate.ENTITIES.kinds}
        assertEquals(setOf("Иван Петров","Северный ветер"),notes.map{it.keyword}.toSet())
        assertTrue(notes.all{QuestionEvidence.matches(input,it.evidence)&&it.keyword!! in it.evidence.quote})
    }
    @Test fun repeatMentionsDeduplicated(){
        val notes=report("Меня зовут Иван.","Его зовут Иван.").notes.filter{it.kind==NoteKind.PERSON}
        assertEquals(1,notes.size);assertEquals(0,notes.single().evidence.index)
    }
    @Test fun separateKinds(){
        val notes=report("Меня зовут Иван.","Компания «Иван».").notes.filter{it.keyword=="Иван"}
        assertEquals(setOf(NoteKind.PERSON,NoteKind.ORGANIZATION),notes.map{it.kind}.toSet())
    }
    @Test fun boundedCategory(){
        val rows=List(20){i->"Компания «Компания "+(i+100)+"»."}
        val result=report(*rows.toTypedArray())
        assertEquals(RussianConversationNotes.MAX_PER_KIND,result.notes.count{it.kind==NoteKind.ORGANIZATION})
        assertTrue(result.limited)
    }
    @Test fun cancellationAndOversizedInput(){
        assertThrows(CancellationException::class.java){ExplicitEntityMentions.find("Меня зовут Иван."){throw CancellationException()}}
        assertThrows(IllegalArgumentException::class.java){mentions("a".repeat(4097))}
    }
    @Test fun templateSelectsOnlyEntities(){
        val input=text("Меня зовут Иван.","Компания «Ромашка».","Я обещаю проверить договор.")
        val result=ConversationAnalysisTemplate.ENTITIES.select(RussianConversationNotes.analyze(id,input),input)
        assertEquals(setOf(NoteKind.PERSON,NoteKind.ORGANIZATION),result.notes.map{it.kind}.toSet())
    }
    @Test fun stableTemplateCodecOldAndNew(){
        val old=SavedAnalysisTemplates.update(emptyList(),null,AnalysisTemplateDraft("old",setOf(NoteKind.SUMMARY,NoteKind.DATE)))
        val rows=SavedAnalysisTemplates.update(old,null,AnalysisTemplateDraft("new",ConversationAnalysisTemplate.ENTITIES.kinds))
        val out=ByteArrayOutputStream();SavedAnalysisTemplatesCodec.write(rows,out){}
        assertEquals(rows,SavedAnalysisTemplatesCodec.read(ByteArrayInputStream(out.toByteArray())){})
    }
}
