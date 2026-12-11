package `in`.nishantapps.vesper.data.updates

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal data class NoteSection(val title:String,val entries:List<String>)
internal data class ReleaseNotes(val tag:String,val date:String?,val sections:List<NoteSection>)

internal fun noteSections(markdown:String):List<NoteSection> {
    val sections=mutableListOf<NoteSection>()
    var title="What's new"
    val entries=mutableListOf<String>()
    fun flush() {
        if(entries.isNotEmpty())sections+=NoteSection(title,entries.toList())
        entries.clear()
    }
    markdown.lineSequence().forEach { raw ->
        val line=raw.trim()
        when {
            line.startsWith("### ") -> {flush();title=line.removePrefix("### ").trim()}
            line.startsWith("- ") || line.startsWith("* ") -> entries+=line.drop(2).trim()
            line.isNotBlank() && !line.startsWith("## ") -> entries+=line
        }
    }
    flush()
    return sections
}

internal fun parseReleaseHistory(markdown:String):List<ReleaseNotes> {
    val heading=Regex("""^##\s+\[([^\]]+)\](?:\s*[—–-]\s*(.*))?\s*$""",RegexOption.MULTILINE)
    val matches=heading.findAll(markdown).toList()
    return matches.mapIndexedNotNull { index,match ->
        val version=match.groupValues[1]
        if(AppVersion.parse(version)==null)return@mapIndexedNotNull null
        val end=matches.getOrNull(index+1)?.range?.first ?: markdown.length
        ReleaseNotes("v"+version.removePrefix("v"),match.groupValues[2].ifBlank{null},
            noteSections(markdown.substring(match.range.last+1,end)))
    }.sortedByDescending { AppVersion.parse(it.tag) }
}

internal fun notesSince(history:List<ReleaseNotes>,previous:String?,installed:String):List<ReleaseNotes> {
    val current=AppVersion.parse(installed) ?: return emptyList()
    val before=previous?.let(AppVersion::parse)
    return history.filter { note ->
        val version=AppVersion.parse(note.tag) ?: return@filter false
        version<=current && (if(before==null)version==current else version>before)
    }
}

internal fun previousNotes(history:List<ReleaseNotes>,installed:String):ReleaseNotes? {
    val current=AppVersion.parse(installed) ?: return null
    return history.filter { AppVersion.parse(it.tag)?.let { v->v<current }==true }
        .maxByOrNull { AppVersion.parse(it.tag)!! }
}

/** First launch of a release is quiet; upgrading users get one What's new sheet.
 * Debug builds preview the previous release once per installed version. */
internal fun shouldShowChangelog(seen:String?,installed:String,updated:Boolean,debug:Boolean):Boolean {
    if(seen==installed)return false
    if(debug)return true
    val current=AppVersion.parse(installed) ?: return false
    return if(seen==null)updated else AppVersion.parse(seen)?.let { it<current }==true
}

internal suspend fun bundledReleaseHistory(context:Context):List<ReleaseNotes> =
    withContext(Dispatchers.IO) {
        runCatching { context.assets.open("CHANGELOG.md").bufferedReader().use { parseReleaseHistory(it.readText()) } }
            .getOrDefault(emptyList())
    }
