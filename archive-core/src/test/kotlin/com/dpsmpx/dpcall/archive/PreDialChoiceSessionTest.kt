// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive

import java.util.UUID
import org.junit.Assert.*
import org.junit.Test

class PreDialChoiceSessionTest{
    private val session=PreDialChoiceSession<String>()
    private val number="+15550102030"
    private fun offer()=session.refresh(session.snapshot,number,true,listOf("sim1","sim2"))
    private fun choose():PreDialChoiceSession.Snapshot {
        val snapshot=offer()
        return session.choose(snapshot,snapshot.options.first().token)
    }
    @Test fun initialDefaultAllowed(){assertTrue(session.canDispatch(session.snapshot))}
    @Test fun explicitChoiceResolvesOnce(){
        val chosen=choose()
        assertTrue(session.canDispatch(chosen))
        assertEquals("sim1",session.selection.consume(number,chosen.selected!!,true,listOf("sim1","sim2")))
        assertNull(session.selection.consume(number,chosen.selected!!,true,listOf("sim1","sim2")))
    }
    @Test fun invalidatedChoiceDoesNotBecomeDefault(){
        val chosen=choose();val invalid=session.invalidate()
        assertEquals(chosen.selected,invalid.selected);assertFalse(invalid.ready)
        assertFalse(session.canDispatch(chosen));assertFalse(session.canDispatch(invalid))
    }
    @Test fun oldTokenInvalidImmediately(){
        val chosen=choose();session.invalidate()
        assertNull(session.selection.consume(number,chosen.selected!!,true,listOf("sim1","sim2")))
    }
    @Test fun staleDefaultTapCannotDispatch(){val before=session.snapshot;session.invalidate();assertFalse(session.canDispatch(before))}
    @Test fun staleRefreshCannotAuthorize(){val before=session.snapshot;session.invalidate();assertTrue(session.refresh(before,number,true,listOf("sim1")).options.isEmpty())}
    @Test fun staleChooseCannotResetToDefault(){
        val chosen=choose();val invalid=session.invalidate()
        assertEquals(invalid,session.choose(chosen,null));assertFalse(session.snapshot.ready)
    }
    @Test fun explicitSystemChoiceRestoresDefault(){
        choose();val invalid=session.invalidate();val selected=session.choose(invalid,null)
        assertTrue(session.canDispatch(selected));assertNull(selected.selected)
    }
    @Test fun refreshedOptionsRequireFreshChoice(){
        val old=choose();val fresh=offer()
        assertEquals(old.selected,fresh.selected);assertFalse(fresh.ready)
        val next=session.choose(fresh,fresh.options.last().token)
        assertTrue(session.canDispatch(next))
        assertEquals("sim2",session.selection.consume(number,next.selected!!,true,listOf("sim1","sim2")))
    }
    @Test fun missingAccountCannotBeSelected(){
        val offered=offer();assertEquals(offered,session.choose(offered,UUID.randomUUID()))
    }
    @Test fun failedRefreshKeepsExplicitChoiceStale(){
        val chosen=choose();val empty=session.refresh(chosen,number,false,emptyList())
        assertFalse(empty.ready);assertEquals(chosen.selected,empty.selected)
    }
    @Test fun changedInputAndReturnCannotReviveToken(){
        val chosen=choose();session.invalidate();session.invalidate()
        assertFalse(session.canDispatch(chosen));assertNull(session.selection.consume(number,chosen.selected!!,true,listOf("sim1","sim2")))
    }
    @Test fun selectionChangeInvalidatesPreviousRender(){
        val offered=offer();val selected=session.choose(offered,offered.options.first().token)
        assertFalse(session.canDispatch(offered));assertTrue(session.canDispatch(selected))
    }
    @Test fun liveAccountMismatchStillRejected(){
        val selected=choose()
        assertNull(session.selection.consume(number,selected.selected!!,true,listOf("sim2","sim1")))
    }
}
