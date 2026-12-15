// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive

/** Semantic IDs remain stable across tab order and notification navigation. */
enum class HomeTab(val id:Int) {
    CONTACTS(0), RECENT(1);
    companion object {
        fun fromId(id:Int):HomeTab?=entries.firstOrNull{it.id==id}
    }
}

/** Stable block IDs; safety notices and navigation are deliberately not reorderable. */
enum class HomeBlock { PHONE_TOOLS, OWN_CODE, DIRECTORY }

enum class HomeBlockOrder(val wireId:Int,val blocks:List<HomeBlock>){
    TOOLS_CODE_DIRECTORY(0,listOf(HomeBlock.PHONE_TOOLS,HomeBlock.OWN_CODE,HomeBlock.DIRECTORY)),
    TOOLS_DIRECTORY_CODE(1,listOf(HomeBlock.PHONE_TOOLS,HomeBlock.DIRECTORY,HomeBlock.OWN_CODE)),
    CODE_TOOLS_DIRECTORY(2,listOf(HomeBlock.OWN_CODE,HomeBlock.PHONE_TOOLS,HomeBlock.DIRECTORY)),
    CODE_DIRECTORY_TOOLS(3,listOf(HomeBlock.OWN_CODE,HomeBlock.DIRECTORY,HomeBlock.PHONE_TOOLS)),
    DIRECTORY_TOOLS_CODE(4,listOf(HomeBlock.DIRECTORY,HomeBlock.PHONE_TOOLS,HomeBlock.OWN_CODE)),
    DIRECTORY_CODE_TOOLS(5,listOf(HomeBlock.DIRECTORY,HomeBlock.OWN_CODE,HomeBlock.PHONE_TOOLS));
    companion object{
        fun fromId(id:Int):HomeBlockOrder?=entries.firstOrNull{it.wireId==id}
    }
    fun moved(block:HomeBlock,delta:Int):HomeBlockOrder{
        if(delta!=-1&&delta!=1)return this
        val from=blocks.indexOf(block)
        val to=from+delta
        if(from<0||to !in blocks.indices)return this
        val changed=blocks.toMutableList()
        changed[from]=blocks[to];changed[to]=block
        return entries.first{it.blocks==changed}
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
    val showAddContact:Boolean=true,
    val blockOrder:HomeBlockOrder=HomeBlockOrder.TOOLS_CODE_DIRECTORY,
    val showRecentTab:Boolean=true,
    val showContactsTab:Boolean=true
){
    fun tabs():List<HomeTab> = if(recentFirst) listOf(HomeTab.RECENT,HomeTab.CONTACTS)
        else listOf(HomeTab.CONTACTS,HomeTab.RECENT)
    fun indexOf(id:Int):Int = tabs().indexOfFirst{it.id==id}.coerceAtLeast(0)
    /** Visibility is presentation only: all semantic destinations remain reachable. */
    fun visibleTabs():List<HomeTab> = tabs().filter{
        when(it){
            HomeTab.RECENT->showRecentTab
            HomeTab.CONTACTS->showContactsTab
        }
    }
    fun hiddenTabs():List<HomeTab> = tabs().filter{it !in visibleTabs()}
    fun setTabVisible(tab:HomeTab,visible:Boolean):HomeLayout=when(tab){
        HomeTab.RECENT->copy(showRecentTab=visible)
        HomeTab.CONTACTS->copy(showContactsTab=visible)
    }
    fun visibleBlocks():List<HomeBlock> = blockOrder.blocks.filter{
        when(it){
            HomeBlock.PHONE_TOOLS->showPhoneTools
            HomeBlock.OWN_CODE->showOwnCode
            HomeBlock.DIRECTORY->true
        }
    }
    fun moveBlock(block:HomeBlock,delta:Int):HomeLayout=copy(blockOrder=blockOrder.moved(block,delta))
    fun encode():String = listOf("4",start.id.toString(),bit(recentFirst),bit(compact),
        bit(showOwnCode),bit(showPhoneTools),bit(bottomNavigation),bit(showAddContact),blockOrder.wireId.toString(),
        bit(showRecentTab),bit(showContactsTab)).joinToString(":")
    companion object{
        private fun bit(value:Boolean)=if(value)"1" else "0"
        fun decode(raw:String?):HomeLayout{
            if(raw==null||raw.length !in listOf(11,15,17,21))return HomeLayout()
            val parts=raw.split(':')
            val version=parts.firstOrNull()
            if(!((version=="1"&&parts.size==6)||(version=="2"&&parts.size==8)||
                (version=="3"&&parts.size==9)||(version=="4"&&parts.size==11)))return HomeLayout()
            val flags=when(version){
                "3"->parts.subList(1,8)
                "4"->parts.subList(1,8)+parts.subList(9,11)
                else->parts.drop(1)
            }
            if(flags.any{it!="0"&&it!="1"})return HomeLayout()
            val start=HomeTab.fromId(parts[1].toInt())?:return HomeLayout()
            val order=if(version=="3"||version=="4"){
                val id=parts[8].toIntOrNull()?:return HomeLayout()
                HomeBlockOrder.fromId(id)?:return HomeLayout()
            }else HomeBlockOrder.TOOLS_CODE_DIRECTORY
            return HomeLayout(start,parts[2]=="1",parts[3]=="1",parts[4]=="1",parts[5]=="1",
                bottomNavigation=if(version=="1")true else parts[6]=="1",
                showAddContact=if(version=="1")true else parts[7]=="1",blockOrder=order,
                showRecentTab=version!="4"||parts[9]=="1",
                showContactsTab=version!="4"||parts[10]=="1")
        }
    }
}
