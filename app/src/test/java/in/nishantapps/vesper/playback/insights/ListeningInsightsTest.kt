package `in`.nishantapps.vesper.playback.insights

import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneOffset

class ListeningInsightsTest {
    private val day=LocalDate.of(2026,12,8)
    private val wall=day.atStartOfDay().toInstant(ZoneOffset.UTC).toEpochMilli()
    private val local=InsightTrack("local-1","Quiet","Artist A","",false)
    private val online=InsightTrack("yt-track-abcdefghijk","Cloud","Artist B","Album",true)

    @Test fun pausesAndBufferingDoNotCountAndOnePlayRequiresTenSeconds() {
        val rows=mutableListOf<InsightDelta>()
        val meter=ListeningMeter{rows+=it}
        fun update(time:Long,playing:Boolean) = meter.update(local,"false:0",playing,time,wall+time,ZoneOffset.UTC)
        update(0,true);update(5000,false);update(12000,false);update(15000,true)
        update(20000,true);update(25000,false);update(30000,false)
        assertEquals(15000L,rows.sumOf{it.ms})
        assertEquals(1,rows.sumOf{it.plays})
    }
    @Test fun repeatAndTrackTransitionCountSeparatelyWithoutDuplicatingPauseResume() {
        val rows=mutableListOf<InsightDelta>()
        val meter=ListeningMeter{rows+=it}
        meter.update(local,"s",true,0,wall,ZoneOffset.UTC)
        meter.update(local,"s",true,10000,wall+10000,ZoneOffset.UTC,restart=true)
        meter.update(online,"s",true,20000,wall+20000,ZoneOffset.UTC)
        meter.update(online,"s",false,30000,wall+30000,ZoneOffset.UTC)
        assertEquals(3,rows.sumOf{it.plays})
        assertEquals(20000L,rows.filter{it.track==local}.sumOf{it.ms})
        assertEquals(10000L,rows.filter{it.track==online}.sumOf{it.ms})
    }
    @Test fun midnightSplitAndAccountSwitch() {
        val rows=mutableListOf<InsightDelta>()
        val meter=ListeningMeter{rows+=it}
        meter.update(local,"old",true,0,wall-5000,ZoneOffset.UTC)
        meter.update(local,"old",true,10000,wall+5000,ZoneOffset.UTC)
        meter.update(online,"new",true,15000,wall+10000,ZoneOffset.UTC)
        meter.update(online,"new",false,20000,wall+15000,ZoneOffset.UTC)
        assertEquals(5000L,rows.filter{it.day==day.minusDays(1)}.sumOf{it.ms})
        assertEquals(10000L,rows.filter{it.day==day}.sumOf{it.ms})
        assertEquals(5000L,rows.filter{it.scope=="new"}.sumOf{it.ms})
    }
    @Test fun longUnobservedGapAndResetAreNotInvented() {
        val rows=mutableListOf<InsightDelta>()
        val meter=ListeningMeter{rows+=it}
        meter.update(local,"s",true,0,wall,ZoneOffset.UTC)
        meter.update(local,"s",true,90000,wall+90000,ZoneOffset.UTC)
        meter.reset()
        meter.update(local,"s",true,95000,wall+95000,ZoneOffset.UTC)
        meter.update(local,"s",false,100000,wall+100000,ZoneOffset.UTC)
        assertEquals(5000L,rows.sumOf{it.ms})
        assertEquals(0,rows.sumOf{it.plays})
    }
    @Test fun aggregatesRespectDateRangeSourcesAndRankings() {
        val rows=listOf(
            InsightDelta("s",local,day,30000,2),
            InsightDelta("s",online,day.minusDays(1),50000,1),
            InsightDelta("s",online,day.minusDays(8),100000,3))
        val week=summarizeInsights(rows,day,InsightPeriod.WEEK)
        assertEquals(80000L,week.ms)
        assertEquals(50000L,week.onlineMs)
        assertEquals(3,week.plays)
        assertEquals(2,week.unique)
        assertEquals("Cloud",week.tracks.first().name)
        assertEquals("Album",week.albums.single().name)
        assertEquals(7,week.days.size)
        assertEquals(80000L,week.days.sumOf{it.ms})
        assertEquals(180000L,summarizeInsights(rows,day,InsightPeriod.MONTH).ms)
    }
}
