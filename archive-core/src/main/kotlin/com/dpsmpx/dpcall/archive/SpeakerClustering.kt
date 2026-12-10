// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive

import java.io.Closeable
import kotlin.math.sqrt

/** Experimental online cosine clustering of actual speaker embeddings, NOT a
 * source of embeddings itself. One call only; no persisted vectors or identities.
 * Thresholds are uncalibrated until real telephone corpus evaluation. */
class SpeakerClustering(private val dimension:Int=128,private val maxSpeakers:Int=2,
    private val minFrames:Int=100,private val matchThreshold:Double=0.75,
    private val newThreshold:Double=0.35,private val minMargin:Double=0.10):Closeable {
    init {
        require(dimension in 1..1024 && maxSpeakers in 1..SpeakerLabels.MAX_SPEAKERS && minFrames>0)
        require(newThreshold in -1.0..1.0 && matchThreshold in -1.0..1.0 && newThreshold<matchThreshold && minMargin in 0.0..1.0)
    }
    private data class Cluster(val centroid:DoubleArray,var count:Int)
    private val clusters=ArrayList<Cluster>()
    private var closed=false
    fun assign(embedding:DoubleArray,frames:Int):Int? {
        check(!closed)
        if(frames<minFrames || embedding.size!=dimension || embedding.any{!it.isFinite()})return null
        val norm=sqrt(embedding.sumOf{it*it})
        if(!norm.isFinite() || norm<=1e-12)return null
        val normalized=DoubleArray(dimension){embedding[it]/norm}
        try {
            if(clusters.isEmpty()) {clusters.add(Cluster(normalized.copyOf(),1));return 1}
            val scores=clusters.mapIndexed{i,c->i to c.centroid.indices.sumOf{c.centroid[it]*normalized[it]}}.sortedByDescending{it.second}
            val (index,best)=scores.first()
            val margin=best-(scores.getOrNull(1)?.second ?: -1.0)
            if(best>=matchThreshold && margin>=minMargin) {
                val c=clusters[index]
                // Bound the weight of historical observations so gradual drift is handled.
                val weight=c.count.coerceAtMost(32).toDouble()
                val updated=DoubleArray(dimension){c.centroid[it]*weight+normalized[it]}
                try {
                    val n=sqrt(updated.sumOf{it*it})
                    if(n.isFinite()&&n>1e-12) {
                        for(i in updated.indices)c.centroid[i]=updated[i]/n
                        c.count=(c.count+1).coerceAtMost(32)
                    }
                } finally {updated.fill(0.0)}
                return index+1
            }
            if(best<=newThreshold && clusters.size<maxSpeakers) {
                clusters.add(Cluster(normalized.copyOf(),1))
                return clusters.size
            }
            return null
        } finally {normalized.fill(0.0)}
    }
    override fun close(){closed=true;clusters.forEach{it.centroid.fill(0.0)};clusters.clear()}
}
