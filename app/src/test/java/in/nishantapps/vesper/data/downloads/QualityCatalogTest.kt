package `in`.nishantapps.vesper.data.downloads

import org.junit.Assert.*
import org.junit.Test

class QualityCatalogTest {
    private fun formats(vararg kbps:Int)=kbps.mapIndexed{i,rate->AudioFormatInfo(i+1,rate,"audio/mp4")}

    @Test fun profilesRoundTripWithCodecsAndBitrates() {
        val profile=qualityProfile(formats(64,128,256))!!
        val restored=QualityCatalogCodec.decode(QualityCatalogCodec.encode(mapOf("yt:abcdefghijk" to profile)))
        assertEquals(profile,restored["yt:abcdefghijk"])
    }
    @Test fun malformedCatalogIsIgnored() {
        assertTrue(QualityCatalogCodec.decode(null).isEmpty())
        assertTrue(QualityCatalogCodec.decode("not json").isEmpty())
        assertTrue(QualityCatalogCodec.decode("""{"v":2,"items":[]}""").isEmpty())
        assertTrue(QualityCatalogCodec.decode("""{"items":[{"key":"x","t":[]}]}""").isEmpty())
        assertTrue(QualityCatalogCodec.decode("""{"items":[{"key":"x","t":[{"q":"ULTRA","k":128}]}]}""").isEmpty())
        assertTrue(QualityCatalogCodec.decode("""{"items":[{"key":"x","t":[{"q":"HIGH","k":99999}]}]}""").isEmpty())
    }
    @Test fun unknownTiersAreDroppedButKnownOnesSurvive() {
        val raw="""{"items":[{"key":"yt:abcdefghijk","verified":true,"t":[
            {"q":"LOW","k":64,"c":"AAC"},{"q":"SUPER","k":900},{"q":"HIGH","k":256,"c":"Opus"}]}]}"""
        val restored=QualityCatalogCodec.decode(raw)["yt:abcdefghijk"]!!
        assertEquals(listOf(64,256),restored.tiers.map{it.kbps})
        assertEquals("Opus",restored.tiers.last().codec)
    }
    @Test fun entryCountIsBounded() {
        val entries=(0 until 900).associate { i ->
            "yt:${"v".repeat(9)}${i.toString().padStart(2,'0')}" to qualityProfile(formats(64,128,256))!!
        }
        val restored=QualityCatalogCodec.decode(QualityCatalogCodec.encode(entries))
        assertTrue(restored.size<=QualityCatalogCodec.MAX_ENTRIES)
    }
}
