// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive

/** Conservative input boundary for Android ACTION_DIAL. Never places a call.
 * No contact lookup, network request, persistence, or automatic USSD execution. */
object DialInput {
    const val MAX_LENGTH=80
    enum class Kind { NUMBER, SERVICE_CODE }
    data class Destination(val value:String,val kind:Kind)
    fun parse(raw:String):Destination? {
        if(raw.length !in 1..MAX_LENGTH)return null
        val normalized=buildString {
            for(c in raw) {
                when {
                    c in '0'..'9' || c=='+' || c=='*' || c=='#' -> append(c)
                    c in " ()-." || c=='\u00a0' -> Unit
                    else -> return null
                }
            }
        }
        if(normalized.isEmpty())return null
        if(normalized.any{it=='*'||it=='#'}) {
            if(normalized.length>40 || normalized.any{it=='+'} || normalized.none{it in '0'..'9'} ||
                normalized.first() !in "*#" || normalized.last()!='#')return null
            return Destination(normalized,Kind.SERVICE_CODE)
        }
        val digits=normalized.removePrefix("+")
        if(digits.length !in 1..32 || digits.any{it !in '0'..'9'})return null
        return Destination(normalized,Kind.NUMBER)
    }
}
