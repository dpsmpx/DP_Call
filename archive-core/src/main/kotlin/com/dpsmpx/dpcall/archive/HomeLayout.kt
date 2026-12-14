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
    val showPhoneTools:Boolean=true,
    val bottomNavigation:Boolean=true,
    val showAddContact:Boolean=true
){
    fun tabs():List<HomeTab> = if(recentFirst) listOf(HomeTab.RECENT,HomeTab.CONTACTS)
        else listOf(HomeTab.CONTACTS,HomeTab.RECENT)
    fun indexOf(id:Int):Int = tabs().indexOfFirst{it.id==id}.coerceAtLeast(0)
    fun encode():String = listOf("2",start.id.toString(),bit(recentFirst),bit(compact),
        bit(showOwnCode),bit(showPhoneTools),bit(bottomNavigation),bit(showAddContact)).joinToString(":")
    companion object{
        private fun bit(value:Boolean)=if(value)"1" else "0"
        fun decode(raw:String?):HomeLayout{
            if(raw==null||(raw.length!=11&&raw.length!=15))return HomeLayout()
            val parts=raw.split(':')
            val version=parts.firstOrNull()
            if(!((version=="1"&&parts.size==6)||(version=="2"&&parts.size==8)))return HomeLayout()
            if(parts.drop(1).any{it!="0"&&it!="1"})return HomeLayout()
            val start=HomeTab.fromId(parts[1].toInt())?:return HomeLayout()
            return HomeLayout(start,parts[2]=="1",parts[3]=="1",parts[4]=="1",parts[5]=="1",
                bottomNavigation=if(version=="1")true else parts[6]=="1",
                showAddContact=if(version=="1")true else parts[7]=="1")
        }
    }
}
