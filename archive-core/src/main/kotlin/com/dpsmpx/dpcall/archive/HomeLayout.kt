// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive

/** Semantic IDs remain stable across tab order and notification navigation. */
enum class HomeTab(val id:Int) {
    CONTACTS(0), RECENT(1);
    companion object {
        fun fromId(id:Int):HomeTab?=entries.firstOrNull{it.id==id}
    }
}

/** Only presentation choices; no permissions, role or call-routing policy. */
data class HomeLayout(
    val start:HomeTab=HomeTab.RECENT,
    val recentFirst:Boolean=true,
    val compact:Boolean=false,
    val showOwnCode:Boolean=true,
    val showPhoneTools:Boolean=true
){
    fun tabs():List<HomeTab> = if(recentFirst) listOf(HomeTab.RECENT,HomeTab.CONTACTS)
        else listOf(HomeTab.CONTACTS,HomeTab.RECENT)
    fun indexOf(id:Int):Int = tabs().indexOfFirst{it.id==id}.coerceAtLeast(0)
    fun encode():String = listOf("1",start.id.toString(),bit(recentFirst),bit(compact),
        bit(showOwnCode),bit(showPhoneTools)).joinToString(":")
    companion object{
        private fun bit(value:Boolean)=if(value)"1" else "0"
        fun decode(raw:String?):HomeLayout{
            if(raw==null||raw.length!=11)return HomeLayout()
            val parts=raw.split(':')
            if(parts.size!=6||parts[0]!="1"||parts.drop(1).any{it!="0"&&it!="1"})return HomeLayout()
            val start=HomeTab.fromId(parts[1].toInt())?:return HomeLayout()
            return HomeLayout(start,parts[2]=="1",parts[3]=="1",parts[4]=="1",parts[5]=="1")
        }
    }
}
