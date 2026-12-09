package `in`.nishantapps.vesper.playback.lyrics

import `in`.nishantapps.vesper.data.catalog.YouTubeTranscriptCue
import org.w3c.dom.Element
import org.w3c.dom.Node
import org.xml.sax.InputSource
import java.io.StringReader
import javax.xml.parsers.DocumentBuilderFactory
import kotlin.math.roundToLong

/** Text offsets are UTF-16 offsets, matching Compose TextLayoutResult. */
internal data class TimedWord(val from:Int,val to:Int,val startMs:Long,val endMs:Long) {
    fun progress(position:Long):Float = if(endMs<=startMs) {
        if(position>=startMs)1f else 0f
    } else ((position-startMs).toDouble()/(endMs-startMs)).coerceIn(0.0,1.0).toFloat()
}
internal data class WordLyricLine(val cue:YouTubeTranscriptCue,val words:List<TimedWord>,
    val translation:String?=null,val romanization:String?=null,val background:List<WordLyricLine> = emptyList())
internal data class RichLyrics(val lines:List<WordLyricLine>,val videoId:String,val contributor:String,val contributorId:String,val provider:LyricsSource=LyricsSource.UNISON,
    val upstream:String?=null) {
    val hasWordTiming get()=lines.any { it.words.size>=2 }
    val cues get()=lines.map { it.cue }
}

internal fun parseLyricTime(raw:String):Long? {
    val value=raw.trim()
    val seconds=when {
        value.endsWith("ms") -> value.dropLast(2).toDoubleOrNull()?.div(1000)
        value.endsWith("s") -> value.dropLast(1).toDoubleOrNull()
        ':' in value -> {
            val parts=value.split(':')
            if(parts.size !in 2..3)return null
            val last=parts.last().toDoubleOrNull() ?: return null
            val min=parts[parts.lastIndex-1].toIntOrNull() ?: return null
            val hour=if(parts.size==3) parts[0].toIntOrNull() ?: return null else 0
            if(last !in 0.0..<60.0 || min<0 || (parts.size==3 && min>=60) || hour<0)return null
            hour*3600.0+min*60.0+last
        }
        else -> value.toDoubleOrNull() // Some TTML producers omit the seconds suffix.
    } ?: return null
    return seconds.takeIf { it.isFinite() && it in 0.0..7200.0 }?.times(1000)?.roundToLong()
}

private fun Element.attr(name:String):String {
    for(i in 0 until attributes.length) {
        val a=attributes.item(i)
        if((a.localName ?: a.nodeName.substringAfter(':'))==name) return a.nodeValue.orEmpty()
    }
    return ""
}
private fun Node.elements(name:String):List<Element> {
    if(this !is Element) return emptyList()
    val nodes=getElementsByTagNameNS("*",name)
    return (0 until minOf(nodes.length,10000)).mapNotNull { nodes.item(it) as? Element }
}

/** Parse only explicitly timed spans, preserving spaces and contiguous syllables.
 *  DTDs and entities are forbidden; no external XML access is permitted.
 */
internal fun parseWordTtml(raw:String,durationMs:Long):List<WordLyricLine> = runCatching {
    if(raw.length>512*1024 || raw.contains("<!DOCTYPE",true) || raw.contains("<!ENTITY",true))return emptyList()
    val factory=DocumentBuilderFactory.newInstance().apply {
        isNamespaceAware=true
        isExpandEntityReferences=false
        runCatching { setFeature("http://apache.org/xml/features/disallow-doctype-decl",true) }
        runCatching { setFeature("http://xml.org/sax/features/external-general-entities",false) }
        runCatching { setFeature("http://xml.org/sax/features/external-parameter-entities",false) }
    }
    val root=factory.newDocumentBuilder().apply {
        setEntityResolver { _,_ -> throw org.xml.sax.SAXException("External entities not allowed") }
    }.parse(InputSource(StringReader(raw))).documentElement
    val body=root.elements("body").firstOrNull() ?: return emptyList()
    val translations=mutableMapOf<String,String>()
    val romans=mutableMapOf<String,String>()
    for(section in root.elements("translation")+root.elements("transliteration")) {
        val map=if(section.localName=="translation")translations else romans
        for(text in section.elements("text")) {
            val key=text.attr("for")
            val value=text.textContent.trim()
            if(key.isNotBlank() && value.isNotBlank())map.putIfAbsent(key,value.take(2000))
        }
    }
    fun parseLine(p:Element,isBackground:Boolean=false):WordLyricLine? {
        val background=mutableListOf<WordLyricLine>()
        val text=StringBuilder()
        val words=mutableListOf<TimedWord>()
        var translation:String?=null
        var roman:String?=null
        fun visit(node:Node,depth:Int) {
            if(depth>24 || text.length>4000)return
            if(node.nodeType==Node.TEXT_NODE || node.nodeType==Node.CDATA_SECTION_NODE) {
                text.append(node.nodeValue.orEmpty().replace(Regex("[\\r\\n\\t]+")," "))
                return
            }
            if(node !is Element)return
            when(node.attr("role")) {
                "x-translation" -> { translation=node.textContent.trim().take(2000);return }
                "x-roman" -> { roman=node.textContent.trim().take(2000);return }
                "x-bg" -> { if(!isBackground)parseLine(node,true)?.let(background::add);return }
            }
            if(node.attr("ruby") in setOf("text","textContainer","delimiter"))return
            val start=parseLyricTime(node.attr("begin"))
            val end=parseLyricTime(node.attr("end")) ?: start?.let { begin -> parseLyricTime(node.attr("dur"))?.let { begin+it } }
            val from=text.length
            val before=words.size
            for(i in 0 until node.childNodes.length)visit(node.childNodes.item(i),depth+1)
            if(node.localName=="span" && start!=null && end!=null && end>start && words.size==before &&
                text.length>from && text.substring(from).isNotBlank() && start<=durationMs+2000 && end<=durationMs+5000) {
                words+=TimedWord(from,text.length,start,end)
            }
        }
        for(i in 0 until p.childNodes.length)visit(p.childNodes.item(i),0)
        val full=text.toString()
        if(full.isBlank() || full.length>4000)return null
        val start=parseLyricTime(p.attr("begin")) ?: words.minOfOrNull { it.startMs } ?: return null
        val end=parseLyricTime(p.attr("end")) ?: parseLyricTime(p.attr("dur"))?.let { start+it }
            ?: words.maxOfOrNull { it.endMs } ?: start
        if(start>durationMs+2000 || end<start || end>durationMs+5000)return null
        val trimStart=full.indexOfFirst { !it.isWhitespace() }.coerceAtLeast(0)
        val trimmed=full.trim()
        val valid=words.mapNotNull { w ->
            val a=(w.from-trimStart).coerceIn(0,trimmed.length)
            val b=(w.to-trimStart).coerceIn(0,trimmed.length)
            if(b>a && w.startMs>=start-50 && w.endMs<=end+50)w.copy(from=a,to=b) else null
        }.take(500)
        // A single full-line span is not word timing.
        val actual=if(isBackground && valid.isEmpty() && end>start)listOf(TimedWord(0,trimmed.length,start,end))
            else valid.takeIf { it.size>=2 || isBackground } ?: emptyList()
        val key=p.attr("key")
        return WordLyricLine(YouTubeTranscriptCue(start,(end-start).coerceAtLeast(0),trimmed),actual,
            translation?.takeIf { it.isNotBlank() } ?: translations[key],
            roman?.takeIf { it.isNotBlank() } ?: romans[key],background.take(12))
    }
    body.elements("p").take(2000).mapNotNull { parseLine(it) }.sortedBy { it.cue.startOffsetMs }.distinctBy { it.cue.startOffsetMs to it.cue.text }
}.getOrDefault(emptyList())
