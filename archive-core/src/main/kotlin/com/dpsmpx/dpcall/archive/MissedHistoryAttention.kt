// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive

/** In-memory identity is deliberately not serialized. Every increment creates a new revision. */
class MissedCounter private constructor(val count:Int){
    fun incremented()=MissedCounter(if(count==Int.MAX_VALUE)count else count+1)
    fun acknowledge(expected:MissedCounter):MissedCounter?=
        if(this===expected&&count>0)MissedCounter(0) else null
    companion object{
        fun restore(count:Int)=MissedCounter(count.coerceAtLeast(0))
    }
}

/** Navigation has no acknowledgement or dialing authority. */
object MissedHistoryAttention{
    const val FILTERS_KEY="recent-filters"
    fun canNavigate(tab:Int,ready:Boolean,resumed:Boolean):Boolean=
        tab==HomeTab.RECENT.id&&ready&&resumed
    fun canAcknowledge(tab:Int,ready:Boolean,resumed:Boolean,count:Int):Boolean=
        canNavigate(tab,ready,resumed)&&count>0
    /** Matches HomeScreen: fallback, status, optional update, optional blocks before
     * DIRECTORY (one item per block), protected-history shortcut, then filters. */
    fun recentFiltersIndex(layout:HomeLayout,hasUpdate:Boolean):Int=
        2+(if(hasUpdate)1 else 0)+layout.visibleBlocks().takeWhile{it!=HomeBlock.DIRECTORY}
            .size+1
}
