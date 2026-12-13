package com.dpsmpx.dpcall.call

import com.dpsmpx.dpcall.signaling.SignalCodec

/** Main-thread, per-call ICE candidate bookkeeping. Keep the existing limit,
 * insertion order, description-first delivery and attempted-candidate deduplication.
 * The owner resets this when invalidating its call generation. */
internal class RemoteIceCandidates(private val limit:Int=SignalCodec.MAX_CANDIDATES*2){
    private var descriptionSet=false
    private val pending=LinkedHashSet<String>()
    private val applied=HashSet<String>()
    val appliedCount:Int get()=applied.size

    fun onDescriptionSet(candidates:List<String>,apply:(String)->Unit){
        descriptionSet=true
        val all=candidates+pending
        pending.clear()
        all.forEach(apply)
    }

    /** True means the owner may attempt to apply this candidate now.
     * Even a failed native attempt is deduplicated as in the original call manager. */
    fun accept(candidate:String):Boolean{
        if(candidate in applied)return false
        if(applied.size+pending.size>=limit)return false
        if(!descriptionSet){
            pending+=candidate
            return false
        }
        applied+=candidate
        return true
    }

    fun reset(){
        descriptionSet=false
        pending.clear()
        applied.clear()
    }
}

/** Existing wire compatibility: legacy raw SDP and mid|index|SDP form. */
internal data class RemoteIceCandidateFields(val mid:String,val index:Int,val sdp:String){
    companion object{
        private val typePattern=Regex(" typ (\\w+)")
        fun parse(raw:String):RemoteIceCandidateFields{
            val parts=raw.split('|',limit=3)
            return if(parts.size==3)RemoteIceCandidateFields(parts[0],parts[1].toIntOrNull()?:0,parts[2])
                else RemoteIceCandidateFields("0",0,raw)
        }
        fun type(raw:String):String=typePattern.find(raw)?.groupValues?.get(1)?:"?"
    }
}
