// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive

/** Local display association only. Never substitutes a phone number for a P2P identity. */
data class PhonePeerLink(val code:String,val createdAt:Long){
    fun valid()=code.length==52&&code.all{it in "0123456789ABCDEFGHJKMNPQRSTVWXYZ"}&&createdAt>0
}
data class DirectoryPeer(val identity:PhonePeerLink,val name:String,val favorite:Boolean=false)
object PhonePeerAssociation{
    fun update(rows:List<PhoneContactCandidate>,expected:PhoneContactCandidate,
               target:PhonePeerLink?,available:Set<PhonePeerLink>):List<PhoneContactCandidate>{
        require(rows.size<=PhoneContactImport.MAX_CONTACTS)
        require(rows.singleOrNull{it.number==expected.number}==expected){"Contact changed"}
        if(target!=null){
            require(expected.peerLink==null){"Unlink before reassignment"}
            require(target.valid()&&target in available){"Peer unavailable"}
            require(DialInput.parse(expected.number)?.let{it.kind==DialInput.Kind.NUMBER&&it.value==expected.number}==true)
        }
        return rows.map{if(it.number==expected.number)it.copy(peerLink=target)else it}
    }
    data class Combined(val peer:DirectoryPeer,val rows:List<PhoneContactCandidate>)
    data class Projection(val combined:List<Combined>,val peers:List<DirectoryPeer>,val phones:List<PhoneContactImport.Group>)
    /** Only unique, currently present identities can activate an association.
     * Other links remain visible as ordinary phone rows and can be removed explicitly. */
    fun project(peers:List<DirectoryPeer>,rows:List<PhoneContactCandidate>,query:String):Projection{
        val unique=peers.groupBy{it.identity}.filter{(id,values)->id.valid()&&values.size==1}.keys
        val linked=rows.filter{it.peerLink in unique}.groupBy{it.peerLink}
        val combined=ArrayList<Combined>()
        val separate=ArrayList<DirectoryPeer>()
        for(peer in peers){
            val associated=linked[peer.identity].orEmpty()
            val peerMatches=ContactDirectorySearch.matchesPeer(peer.name,peer.identity.code,query)
            if(associated.isEmpty()){
                if(peerMatches)separate.add(peer)
            }else if(peerMatches||associated.any{ContactDirectorySearch.matchesPhone(it,query)}){
                combined.add(Combined(peer,associated))
            }
        }
        return Projection(combined,separate,
            ContactDirectorySearch.phoneGroups(rows.filter{it.peerLink !in unique},query))
    }
}
