// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive

data class ComparisonTerm(val term:String,val first:NoteEvidence?,val second:NoteEvidence?){
    init{require(term.isNotBlank()&&(first!=null||second!=null))}
}
data class ConversationComparison(val first:ArchiveRecording,val second:ArchiveRecording,val terms:List<ComparisonTerm>,
    val shared:Int,val firstOnly:Int,val secondOnly:Int,val firstScanned:Int,val firstTotal:Int,
    val secondScanned:Int,val secondTotal:Int,val firstSkipped:Int,val secondSkipped:Int,val limited:Boolean){
    companion object{const val MAX_TERMS=8;const val MAX_PICKER=100}
}
