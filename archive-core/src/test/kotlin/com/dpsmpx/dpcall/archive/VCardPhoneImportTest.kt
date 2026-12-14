// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive

import java.io.IOException
import org.junit.Assert.*
import org.junit.Test

class VCardPhoneImportTest {
    private fun scan(s:String)=VCardPhoneImport.read(s.byteInputStream())
    private fun card(body:String,version:String="3.0")="BEGIN:VCARD\r\nVERSION:$version\r\n$body\r\nEND:VCARD\r\n"
    @Test fun multipleNumbersUtf8AndGroups(){
        val r=scan(card("FN:Иван Петров\r\nitem1.TEL;TYPE=CELL:+7 (999) 123-45-67\r\nTEL:123"))
        assertEquals(listOf("+79991234567","123"),r.rows.map{it.number})
        assertTrue(r.rows.all{it.name=="Иван Петров"&&it.source==PhoneContactSource.VCF})
    }
    @Test fun foldedLinesAndEscapedNames(){
        val r=scan(card("FN:Alice\\, Bob\r\n Jr\r\nTEL;VALUE=uri:tel:+123","4.0"))
        assertEquals("Alice, BobJr",r.rows.single().name)
        assertEquals("+123",r.rows.single().number)
    }
    @Test fun plainV21AndFallbackName(){
        val r=scan(card("N:Doe;Jane;;;\r\nTEL:123","2.1"))
        assertEquals("Doe Jane",r.rows.single().name)
    }
    @Test fun dedupAndSkipUnsafeNumbers(){
        val r=scan(card("FN:A\r\nTEL:123\r\nTEL:1-23\r\nTEL:*100#\r\nTEL;VALUE=uri:tel:123;ext=4"))
        assertEquals(1,r.rows.size);assertEquals(2,r.skippedNumbers)
    }
    @Test fun unknownFieldsNotExecuted(){
        val r=scan(card("FN:A\r\nPHOTO:https://example.invalid/a\r\nURL:https://example.invalid/b\r\nTEL:123"))
        assertEquals(1,r.rows.size)
    }
    @Test fun unsupportedEncodingAndTruncationFail(){
        assertThrows(IOException::class.java){scan(card("FN;ENCODING=BASE64:QQ==\r\nTEL:123","2.1"))}
        assertThrows(IOException::class.java){scan("BEGIN:VCARD\nVERSION:3.0\nTEL:123")}
        assertThrows(IOException::class.java){scan(card("TEL:123","9.0"))}
    }
    @Test fun legacyUtf8Name(){
        val r=scan(card("FN;CHARSET=UTF-8;ENCODING=QUOTED-PRINTABLE:=D0=98=D0=B2=D0=B0=D0=BD\r\nTEL:123","2.1"))
        assertEquals("Иван",r.rows.single().name)
    }
    @Test fun legacyWindows1251(){
        val r=scan(card("FN;encoding=quoted-printable;charset=windows-1251:=CF=F0=E8=E2=E5=F2\r\nTEL:123","2.1"))
        assertEquals("Привет",r.rows.single().name)
    }
    @Test fun legacyLatin1AndStructuredName(){
        val r=scan(card("N;ENCODING=QUOTED-PRINTABLE;CHARSET=ISO-8859-1:Dupont;Andr=E9;;;\r\nTEL:123","2.1"))
        assertEquals("Dupont André",r.rows.single().name)
    }
    @Test fun legacySoftBreakAndFold(){
        val r=scan(card("FN;ENCODING=QUOTED-PRINTABLE:=D0=98=\r\n=D0=B2=\r\n =D0=B0=D0=BD\r\nTEL:123\r\nTEL:456","2.1"))
        assertEquals(listOf("123","456"),r.rows.map{it.number})
        assertTrue(r.rows.all{it.name=="Иван"})
        assertEquals(r.rows[0].groupId,r.rows[1].groupId)
    }
    @Test fun legacyAsciiAndLowercaseHex(){
        val r=scan(card("FN;ENCODING=QUOTED-PRINTABLE;CHARSET=US-ASCII:A=2c B\r\nTEL:123","2.1"))
        assertEquals("A, B",r.rows.single().name)
    }
    @Test fun legacyMalformedHexFails(){
        for(name in listOf("=GG","=A","=FF","Иван")){
            assertThrows(IOException::class.java){scan(card("FN;ENCODING=QUOTED-PRINTABLE:$name\r\nTEL:123","2.1"))}
        }
    }
    @Test fun legacyUnknownCharsetFails(){
        assertThrows(IOException::class.java){scan(card("FN;ENCODING=QUOTED-PRINTABLE;CHARSET=UTF-16:=41\r\nTEL:123","2.1"))}
    }
    @Test fun duplicateEncodingOrCharsetFails(){
        for(params in listOf("ENCODING=7BIT;ENCODING=QUOTED-PRINTABLE","CHARSET=UTF-8;CHARSET=UTF-8")){
            assertThrows(IOException::class.java){scan(card("FN;$params:A\r\nTEL:123","2.1"))}
        }
    }
    @Test fun encodedTelephoneNeverDecoded(){
        assertThrows(IOException::class.java){scan(card("FN:A\r\nTEL;ENCODING=QUOTED-PRINTABLE:=31=32=33","2.1"))}
    }
    @Test fun quotedPrintableOutsideV21Rejected(){
        for(version in listOf("3.0","4.0")){
            assertThrows(IOException::class.java){scan(card("FN;ENCODING=QUOTED-PRINTABLE:=41\r\nTEL:123",version))}
        }
    }
    @Test fun softBreakCannotConsumeNextProperty(){
        assertThrows(IOException::class.java){scan(card("FN;ENCODING=QUOTED-PRINTABLE:=41=\r\nTEL:123","2.1"))}
        assertThrows(IOException::class.java){scan(card("FN;ENCODING=QUOTED-PRINTABLE:=41=","2.1"))}
    }
    @Test fun softBreakStillBounded(){
        val a="A".repeat(40000)
        assertThrows(IOException::class.java){scan(card("FN;ENCODING=QUOTED-PRINTABLE:$a=\r\n$a\r\nTEL:123","2.1"))}
    }
    @Test fun lineLengthAndCancellationBounded(){
        assertThrows(IOException::class.java){scan(card("PHOTO:"+"x".repeat(65536)))}
        assertThrows(java.util.concurrent.CancellationException::class.java){
            VCardPhoneImport.read(card("TEL:123").byteInputStream()){throw java.util.concurrent.CancellationException()}
        }
    }
    @Test fun manualCreateEditAndDelete(){
        val original=PhoneContactImport.edit(emptyList(),null,"A","1-23")
        assertEquals(PhoneContactSource.MANUAL,original.single().source)
        val edited=PhoneContactImport.edit(original,"123","B","456")
        assertEquals("456",edited.single().number)
        assertEquals("B",edited.single().name)
        assertTrue(PhoneContactImport.remove(edited,"456").isEmpty())
    }
    @Test fun editPreservesSourceAndRejectsDuplicate(){
        val rows=listOf(PhoneContactCandidate("A","123",PhoneContactSource.SIM,1),
            PhoneContactCandidate("B","456",PhoneContactSource.GOOGLE))
        assertThrows(IllegalArgumentException::class.java){PhoneContactImport.edit(rows,"123","C","456")}
        val edited=PhoneContactImport.edit(rows,"123","C","789")
        assertEquals(PhoneContactSource.SIM,edited.first().source)
        assertEquals(1,edited.first().simSlot)
        assertEquals(rows[1],edited[1])
    }
    @Test fun staleEditsAndInvalidNumbersRejected(){
        assertThrows(IllegalArgumentException::class.java){PhoneContactImport.edit(emptyList(),"123","A","456")}
        assertThrows(IllegalArgumentException::class.java){PhoneContactImport.edit(emptyList(),null,"A","*100#")}
        assertThrows(IllegalArgumentException::class.java){PhoneContactImport.remove(emptyList(),"123")}
    }
}
