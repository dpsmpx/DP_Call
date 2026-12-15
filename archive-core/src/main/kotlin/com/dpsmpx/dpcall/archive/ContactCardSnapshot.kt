// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive

import java.util.Collections

/** Local contact presentation, not an authorization to dial or unlock history. */
class ContactCardSnapshot private constructor(
    val peer:DirectoryPeer?,val groupKey:String?,rows:List<PhoneContactCandidate>
){
    val rows:List<PhoneContactCandidate> = Collections.unmodifiableList(rows.toList())
    val title:String get()=peer?.name?:rows.first().name

    fun matches(peers:List<DirectoryPeer>,directory:List<PhoneContactCandidate>):Boolean{
        val next=if(peer!=null)forPeer(peer,peers,directory)
            else groupKey?.let{forGroup(it,directory)}
        return next!=null&&peer==next.peer&&groupKey==next.groupKey&&rows==next.rows
    }

    companion object{
        private fun validDirectory(rows:List<PhoneContactCandidate>):Boolean=
            rows.size<=PhoneContactImport.MAX_CONTACTS&&rows.map{it.number}.toSet().size==rows.size
        private fun validRows(rows:List<PhoneContactCandidate>):Boolean=rows.all{row->
            DialInput.parse(row.number)?.let{it.kind==DialInput.Kind.NUMBER&&it.value==row.number}==true
        }
        private fun ordered(rows:List<PhoneContactCandidate>)=rows.sortedWith(compareBy({it.number},{it.name}))
        fun forPeer(peer:DirectoryPeer,peers:List<DirectoryPeer>,directory:List<PhoneContactCandidate>):ContactCardSnapshot?{
            if(!validDirectory(directory)||peers.singleOrNull{it.identity==peer.identity}!=peer)return null
            val rows=if(peer.identity.valid())directory.filter{it.peerLink==peer.identity}else emptyList()
            if(!validRows(rows))return null
            return ContactCardSnapshot(peer,null,ordered(rows))
        }
        fun forGroup(key:String,directory:List<PhoneContactCandidate>):ContactCardSnapshot?{
            if(!validDirectory(directory))return null
            val rows=PhoneContactImport.groups(directory).singleOrNull{it.key==key}?.rows?:return null
            if(rows.isEmpty()||!validRows(rows))return null
            return ContactCardSnapshot(null,key,ordered(rows))
        }
    }
}
