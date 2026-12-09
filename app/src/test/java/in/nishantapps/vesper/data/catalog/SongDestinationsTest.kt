package `in`.nishantapps.vesper.data.catalog

import `in`.nishantapps.vesper.core.model.*
import org.json.JSONObject
import org.json.JSONArray
import org.junit.Assert.*
import org.junit.Test

class SongDestinationsTest {
    private fun run(id:String,title:String)=JSONObject().put("text",title).put("navigationEndpoint",
        JSONObject().put("browseEndpoint",JSONObject().put("browseId",id)))
    @Test fun parsesAlbumAndMultipleArtistsWithoutDuplicates() {
        val runs=JSONArray().put(run("UCartistA","Artist A")).put(run("MPREalbum","Album"))
            .put(run("UCartistB","Artist B")).put(run("UCartistA","Artist A")).put(run("VLplaylist","Playlist"))
        val links=InnerTubeClient.songDestinations(JSONObject().put("runs",runs))
        assertEquals("MPREalbum",links.album?.id)
        assertEquals(listOf("UCartistA","UCartistB"),links.artists.map{it.id})
        assertEquals(links,SongDestinations.decode(links.encode()))
    }
    @Test fun missingOrInvalidIdsAreNotGuessed() {
        assertEquals(SongDestinations(),SongDestinations.decode(null))
        assertTrue(InnerTubeClient.songDestinations(JSONObject().put("runs",JSONArray()
            .put(run("https://example.com","Invalid")))).artists.isEmpty())
    }
}
