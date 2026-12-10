package com.dpsmpx.dpcall.archive
import org.junit.Assert.*
import org.junit.Test

class DialInputTest {
    @Test fun ordinaryNumbers() {
        assertEquals("+79991234567",DialInput.parse("+7 (999) 123-45-67")!!.value)
        assertEquals("112",DialInput.parse("112")!!.value)
        assertEquals("0123",DialInput.parse("0123")!!.value)
    }
    @Test fun serviceCodeIsDistinct() {
        assertEquals(DialInput.Kind.SERVICE_CODE,DialInput.parse("*100#")!!.kind)
        assertEquals(DialInput.Kind.SERVICE_CODE,DialInput.parse("*#06#")!!.kind)
        assertNull(DialInput.parse("100#"));assertNull(DialInput.parse("*100"))
    }
    @Test fun rejectsUnsafeAndMalformed() {
        for(input in listOf(""," ","+","++7","7+9","tel:123","123;456","123,4","123%23","12\n3","١٢٣","１２３","*#","*+100#","1".repeat(81)))
            assertNull(input,DialInput.parse(input))
    }
    @Test fun boundedNormalization() {
        assertEquals("1".repeat(32),DialInput.parse("1".repeat(32))!!.value)
        assertNull(DialInput.parse("1".repeat(33)))
    }
}
