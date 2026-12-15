// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive

/** Presentation filter, never changes group membership or route association. */
object DirectoryFavorites{
    fun exactPeerIndex(rows:List<DirectoryPeer>,expected:DirectoryPeer):Int{
        val matches=rows.indices.filter{rows[it].identity.code.equals(expected.identity.code,ignoreCase=true)}
        val index=matches.singleOrNull()?:throw IllegalArgumentException("Contact unavailable")
        require(rows[index]==expected){"Contact changed"}
        return index
    }
    fun peers(rows:List<DirectoryPeer>,only:Boolean):List<DirectoryPeer> =
        rows.filter{!only||it.favorite}.sortedBy{!it.favorite}
    fun groups(rows:List<PhoneContactImport.Group>,only:Boolean):List<PhoneContactImport.Group> =
        rows.filter{!only||it.rows.any(PhoneContactCandidate::favorite)}
            .sortedBy{!it.rows.any(PhoneContactCandidate::favorite)}
    fun combined(rows:List<PhonePeerAssociation.Combined>,only:Boolean):List<PhonePeerAssociation.Combined>{
        fun favorite(row:PhonePeerAssociation.Combined)=row.peer.favorite||row.rows.any(PhoneContactCandidate::favorite)
        return rows.filter{!only||favorite(it)}.sortedBy{!favorite(it)}
    }
    fun project(projection:PhonePeerAssociation.Projection,only:Boolean)=PhonePeerAssociation.Projection(
        combined(projection.combined,only),peers(projection.peers,only),groups(projection.phones,only))
}
