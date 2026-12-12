// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive

/** Pure keypad editing policy. No call dispatch, permission or persistent writes. */
object DialKeyPolicy{
    fun digit(input:String,key:Char,foreground:Boolean,editing:Boolean):String?{
        if(!foreground||!editing||input.length>=DialInput.MAX_LENGTH||key !in "0123456789*#")return null
        return input+key
    }
    fun shortcut(expected:DialContactIndex?,current:DialContactIndex?,key:Char,input:String,
                 foreground:Boolean,editing:Boolean):PhoneContactCandidate?{
        if(!foreground||!editing||input.isNotEmpty()||expected==null||expected!==current)return null
        return expected.shortcut(key)
    }
}
