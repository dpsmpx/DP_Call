package com.dpsmpx.dpcall

import com.dpsmpx.dpcall.call.UnknownCallerWindow
import org.junit.Assert.*
import org.junit.Test

class UnknownCallerWindowTest{
    @Test fun strictWindowBoundaryMatchesExistingPolicy(){
        val window=UnknownCallerWindow(3,600)
        repeat(3){assertTrue(window.canAccept(10));window.record(10)}
        assertFalse(window.canAccept(610))
        assertTrue(window.canAccept(611))
    }
    @Test fun checkDoesNotConsumeSlot(){
        val window=UnknownCallerWindow(1,600)
        repeat(20){assertTrue(window.canAccept(10))}
        window.record(10)
        assertFalse(window.canAccept(10))
    }
    @Test fun distinctWindowsAndOrderedExpiry(){
        val calls=UnknownCallerWindow(2,100)
        val notices=UnknownCallerWindow(2,100)
        calls.record(0);calls.record(20)
        assertFalse(calls.canAccept(100))
        assertTrue(notices.canAccept(100))
        assertTrue(calls.canAccept(101));calls.record(101)
        assertFalse(calls.canAccept(120))
        assertTrue(calls.canAccept(121))
    }
}
