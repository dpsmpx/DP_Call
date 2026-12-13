package com.dpsmpx.dpcall.call

/** Main-thread sliding window; check and record stay separate because missed
 * notices must pass persistent deduplication before consuming a slot. */
internal class UnknownCallerWindow(private val limit:Int,private val windowMs:Long){
    private val times=ArrayDeque<Long>()
    fun canAccept(now:Long):Boolean{
        while(times.isNotEmpty()&&now-times.first()>windowMs)times.removeFirst()
        return times.size<limit
    }
    fun record(now:Long){times.addLast(now)}
}
