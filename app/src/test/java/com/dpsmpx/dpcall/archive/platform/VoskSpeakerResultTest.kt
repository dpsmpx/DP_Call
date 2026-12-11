package com.dpsmpx.dpcall.archive.platform
import com.dpsmpx.dpcall.archive.SpeakerClustering
import org.junit.Assert.*
import org.junit.Test

class VoskSpeakerResultTest {
    private fun vector(index:Int,frames:Int=100):String =
        "{\"spk_frames\":$frames,\"spk\":["+(0 until 128).joinToString(","){if(it==index)"1" else "0"}+"]}"
    @Test fun validVectorsProduceLocalLabels() {
        SpeakerClustering().use{c->
            assertEquals(1,VoskSpeakerResult.assign(vector(0),c))
            assertEquals(2,VoskSpeakerResult.assign(vector(1),c))
            assertEquals(1,VoskSpeakerResult.assign(vector(0),c))
        }
    }
    @Test fun insufficientOrMalformedIsUnknown() {
        SpeakerClustering().use{c->
            assertNull(VoskSpeakerResult.assign(vector(0,99),c))
            assertNull(VoskSpeakerResult.assign("{\"spk\":[1,2],\"spk_frames\":100}",c))
            assertNull(VoskSpeakerResult.assign("{}",c))
            assertNull(VoskSpeakerResult.assign("broken",c))
        }
    }
}
