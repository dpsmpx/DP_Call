// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive

/** IO-owner only. Cache a successful reserve check for at most 1s; failures
 * never cache a positive result. Finalization always asks the filesystem again.
 * The 32MiB reserve is much larger than one second of bounded dual PCM16.
 */
internal class RecordingStorageProbe(private val elapsedMs:()->Long,
    private val available:()->Boolean,private val intervalMs:Long=1000L){
    private var lastSuccess:Long?=null
    init{require(intervalMs in 1..1000)}
    fun check(force:Boolean=false):Boolean{
        val now=elapsedMs()
        val last=lastSuccess
        if(!force && last!=null && now>=last && now-last<intervalMs)return true
        lastSuccess=null
        val ok=available()
        if(ok)lastSuccess=now
        return ok
    }
}
