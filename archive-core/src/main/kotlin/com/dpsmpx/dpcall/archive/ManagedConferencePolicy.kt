// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive

import java.util.UUID

object ManagedConferencePolicy{
    fun permits(source:ManagedCallSnapshot,target:ManagedCallSnapshot,offered:Set<UUID>):Boolean=
        source.id!=target.id && target.id in offered && !source.hasParent && !target.hasParent &&
        source.phase in setOf(ManagedCallPhase.ACTIVE,ManagedCallPhase.HOLDING) &&
        target.phase in setOf(ManagedCallPhase.ACTIVE,ManagedCallPhase.HOLDING)
}
