package `in`.nishantapps.vesper.playback.insights

import android.content.Context
import android.content.ContentValues
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import androidx.media3.common.Player
import `in`.nishantapps.vesper.playback.playbackScope
import java.io.File
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicLong

internal data class InsightTrack(val id:String,val title:String,val artist:String,val album:String,val online:Boolean)
internal data class InsightDelta(val scope:String,val track:InsightTrack,val day:LocalDate,val ms:Long,val plays:Int)
internal data class InsightRank(val name:String,val detail:String,val ms:Long,val plays:Int)
internal data class InsightDay(val date:LocalDate,val ms:Long)
internal data class InsightSummary(val ms:Long,val plays:Int,val unique:Int,val onlineMs:Long,
    val tracks:List<InsightRank>,val artists:List<InsightRank>,val albums:List<InsightRank>,val days:List<InsightDay>)

internal enum class InsightPeriod(val label:String,val days:Int) { WEEK("7 days",7), MONTH("30 days",30), YEAR("365 days",365) }

/** Measures wall-clock playing time rather than media-position jumps, which
 * would count seeks and distort listening time when speed changes. */
internal class ListeningMeter(private val emit:(InsightDelta)->Unit) {
    private var active:InsightTrack?=null
    private var scope=""
    private var previous=0L
    private var elapsed=0L
    private var counted=false
    private var wasPlaying=false
    fun update(track:InsightTrack?,scope:String,playing:Boolean,now:Long,wall:Long,
        zone:ZoneId=ZoneId.systemDefault(),restart:Boolean=false) {
        val old=active
        val dt=now-previous
        if(old!=null && wasPlaying && this.scope==scope && dt in 1L..15000L) {
            var cursor=wall-dt
            while(cursor<wall) {
                val date=Instant.ofEpochMilli(cursor).atZone(zone).toLocalDate()
                val end=minOf(wall,date.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli())
                if(end<=cursor)break
                val span=end-cursor
                elapsed+=span
                val play=if(!counted && elapsed>=10000L){counted=true;1}else 0
                emit(InsightDelta(scope,old,date,span,play))
                cursor=end
            }
        }
        if(old?.id!=track?.id || this.scope!=scope || restart) { elapsed=0;counted=false }
        active=track;this.scope=scope;previous=now;wasPlaying=playing && track!=null
    }
    fun reset() {active=null;wasPlaying=false;elapsed=0;counted=false}
}

internal fun summarizeInsights(rows:List<InsightDelta>,today:LocalDate,period:InsightPeriod):InsightSummary {
    return summarizeRange(rows,today.minusDays(period.days.toLong()-1),today)
}

internal fun summarizeRange(rows:List<InsightDelta>,start:LocalDate,today:LocalDate):InsightSummary {
    val valid=rows.filter { !it.day.isBefore(start) && !it.day.isAfter(today) }
    fun ranks(items:List<InsightDelta>,key:(InsightDelta)->String,name:(InsightDelta)->String,detail:(InsightDelta)->String)=
        items.groupBy(key).values.map { group ->
            val last=group.maxByOrNull{it.day}!!
            InsightRank(name(last),detail(last),group.sumOf{it.ms},group.sumOf{it.plays})
        }.sortedWith(compareByDescending<InsightRank>{it.ms}.thenByDescending{it.plays}.thenBy{it.name}).take(10)
    val days=valid.groupBy{it.day}.mapValues{it.value.sumOf{r->r.ms}}
    return InsightSummary(valid.sumOf{it.ms},valid.sumOf{it.plays},valid.map{it.track.id}.distinct().size,
        valid.filter{it.track.online}.sumOf{it.ms},
        ranks(valid,{it.track.id},{it.track.title},{it.track.artist}),
        ranks(valid.filter{it.track.artist.isNotBlank()},{it.track.artist.lowercase()},{it.track.artist},{""}),
        ranks(valid.filter{it.track.album.isNotBlank()},{it.track.album.lowercase()+"\u001f"+it.track.artist.lowercase()},{it.track.album},{it.track.artist}),
        List((java.time.temporal.ChronoUnit.DAYS.between(start,today)+1).toInt()){i->val date=start.plusDays(i.toLong());InsightDay(date,days[date]?:0L)})
}

/** Private, account-scoped aggregates only. No media URLs, file paths, audio,
 * or authorization data. Stored outside Android's automatic backup. */
internal class InsightsStore private constructor(context:Context) {
    private val app=context.applicationContext
    private val helper=object:SQLiteOpenHelper(app,File(app.noBackupFilesDir,"listening_insights.db").absolutePath,null,1) {
        override fun onCreate(db:SQLiteDatabase) {
            db.execSQL("CREATE TABLE stats(scope TEXT NOT NULL, day TEXT NOT NULL, track TEXT NOT NULL, title TEXT NOT NULL, artist TEXT NOT NULL, album TEXT NOT NULL, online INTEGER NOT NULL, ms INTEGER NOT NULL, plays INTEGER NOT NULL, PRIMARY KEY(scope,day,track))")
        }
        override fun onUpgrade(db:SQLiteDatabase,oldVersion:Int,newVersion:Int) = Unit
    }
    private val worker=Executors.newSingleThreadExecutor()
    private val generation=AtomicLong()
    private var lastPrune:LocalDate?=null
    @Volatile var revision=0L
        private set
    fun record(delta:InsightDelta) {
        val epoch=generation.get()
        worker.execute {
            if(epoch!=generation.get())return@execute
            runCatching {
                val db=helper.writableDatabase
                db.beginTransaction()
                try {
                    val t=delta.track
                    val args=arrayOf(delta.scope,delta.day.toString(),t.id)
                    val initial=ContentValues().apply {
                        put("scope",args[0]);put("day",args[1]);put("track",args[2])
                        put("title",t.title);put("artist",t.artist);put("album",t.album);put("online",if(t.online)1 else 0)
                        put("ms",0);put("plays",0)
                    }
                    db.insertWithOnConflict("stats",null,initial,SQLiteDatabase.CONFLICT_IGNORE)
                    db.execSQL("UPDATE stats SET ms=ms+?, plays=plays+?, title=?, artist=?, album=? WHERE scope=? AND day=? AND track=?",
                        arrayOf<Any>(delta.ms,delta.plays,t.title,t.artist,t.album,args[0],args[1],args[2]))
                    if(lastPrune!=delta.day) {
                        db.delete("stats","day < ?",arrayOf(delta.day.minusDays(365).toString()))
                        lastPrune=delta.day
                    }
                    db.setTransactionSuccessful()
                } finally {db.endTransaction()}
                revision++
            }
        }
    }
    fun read(scope:String,period:InsightPeriod,today:LocalDate=LocalDate.now()):InsightSummary =
        summarizeInsights(readRows(scope,today.minusDays(period.days.toLong()-1),today),today,period)
    fun readRows(scope:String,start:LocalDate,today:LocalDate):List<InsightDelta> {
        val rows=mutableListOf<InsightDelta>()
        helper.readableDatabase.query("stats",arrayOf("day","track","title","artist","album","online","ms","plays"),
            "scope=? AND day>=? AND day<=?",arrayOf(scope,start.toString(),today.toString()),null,null,null).use { c ->
            while(c.moveToNext())rows+=InsightDelta(scope,InsightTrack(c.getString(1),c.getString(2),c.getString(3),c.getString(4),c.getInt(5)!=0),
                LocalDate.parse(c.getString(0)),c.getLong(6),c.getInt(7))
        }
        return rows
    }
    fun resetRevision()=generation.get()
    fun clear(scope:String) {
        generation.incrementAndGet()
        worker.submit { helper.writableDatabase.delete("stats","scope=?",arrayOf(scope));revision++ }.get()
    }
    companion object {
        @Volatile private var instance:InsightsStore?=null
        fun get(context:Context)=instance ?: synchronized(this){instance ?: InsightsStore(context).also{instance=it}}
    }
}

internal class PlaybackInsights(private val context:Context) {
    private val store=InsightsStore.get(context)
    private val meter=ListeningMeter(store::record)
    private var lastRevision=store.resetRevision()
    fun sample(player:Player,restart:Boolean=false) {
        val scope=playbackScope(context)
        val reset=store.resetRevision()
        if(reset!=lastRevision){meter.reset();lastRevision=reset}
        val item=player.currentMediaItem
        val track=item?.let {
            val id=it.mediaId
            val online=id.startsWith("yt-track-")
            val md=it.mediaMetadata
            if(!online && !id.startsWith("local-"))return@let null
            if(online && md.extras?.getString("vesper.scope")!=scope)return@let null
            InsightTrack(id.take(256),md.title?.toString()?.take(512)?:"Unknown song",
                md.artist?.toString()?.take(512).orEmpty(),
                md.albumTitle?.toString()?.take(512).orEmpty().takeIf{md.extras?.getString("vesper.kind")=="ALBUM"}.orEmpty(),online)
        }
        meter.update(track,scope,player.isPlaying,android.os.SystemClock.elapsedRealtime(),System.currentTimeMillis(),restart=restart)
    }
}
