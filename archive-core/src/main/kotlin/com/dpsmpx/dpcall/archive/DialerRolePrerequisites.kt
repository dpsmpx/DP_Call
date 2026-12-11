// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive

/** Null role/fallback/fullscreen may mean an older OS cannot report that fact.
 * Channels are mandatory from API26; unknown channel state is not readiness. */
object DialerRolePrerequisites {
    fun canRequest(experimental:Boolean,held:Boolean,roleAvailable:Boolean?,
                   notifications:Boolean,fullscreen:Boolean?,systemFallback:Boolean?,
                   incomingChannel:Boolean?,ongoingChannel:Boolean?):Boolean =
        experimental && !held && roleAvailable!=false && notifications &&
            fullscreen!=false && systemFallback!=false && incomingChannel==true && ongoingChannel==true
}
