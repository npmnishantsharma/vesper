package `in`.nishantapps.vesper.ui.settings

import `in`.nishantapps.vesper.BuildConfig
import `in`.nishantapps.vesper.data.updates.*
import `in`.nishantapps.vesper.ui.components.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
internal fun ReleaseNoteCards(notes:List<ReleaseNotes>) {
    notes.forEach { release ->
        Column(Modifier.fillMaxWidth().glass(20).padding(14.dp),
            verticalArrangement=Arrangement.spacedBy(12.dp)) {
            Box(Modifier.glass(12,1.3f).padding(horizontal=12.dp,vertical=6.dp)) {
                Text(release.tag,color=Accent,fontSize=17.sp,fontWeight=FontWeight.SemiBold)
            }
            release.date?.let { Text(it,color=Muted,fontSize=12.sp) }
            release.sections.forEach { section ->
                Column(verticalArrangement=Arrangement.spacedBy(8.dp)) {
                    Box(Modifier.glass(10,.8f).padding(horizontal=9.dp,vertical=5.dp)) {
                        Text(section.title,color=Accent,fontWeight=FontWeight.Medium,fontSize=13.sp)
                    }
                    section.entries.forEach { entry ->
                        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(9.dp),
                            verticalAlignment=Alignment.Top) {
                            Text("•",color=Accent,fontSize=14.sp)
                            Text(entry,Modifier.weight(1f),color=Ink,fontSize=13.sp,lineHeight=19.sp)
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun ChangelogContent(previousVersion:String?=null,automatic:Boolean=false,onDone:()->Unit) {
    val context=LocalContext.current
    val history by produceState<List<ReleaseNotes>?>(null) { value=bundledReleaseHistory(context) }
    var all by remember(automatic) { mutableStateOf(!automatic && !BuildConfig.DEBUG) }
    val notes=history.orEmpty()
    val bundledPrevious=remember(notes) { previousNotes(notes,BuildConfig.VERSION_NAME) }
    val published by produceState<ReleaseNotes?>(null) {
        if(BuildConfig.DEBUG)value=previousPublishedRelease(BuildConfig.VERSION_NAME)
    }
    val previous=published ?: bundledPrevious
    val selected=when {
        all -> notes
        BuildConfig.DEBUG -> listOfNotNull(previous)
        else -> notesSince(notes,previousVersion,BuildConfig.VERSION_NAME).ifEmpty {
            notes.filter { it.tag=="v"+BuildConfig.VERSION_NAME }
        }
    }
    // Parent VesperSheet supplies a finite viewport; all body content scrolls
    // inside it. The Done action is outside the scrolling region.
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        Column(Modifier.fillMaxWidth().heightIn(max=maxHeight).padding(horizontal=16.dp).padding(bottom=12.dp),
            verticalArrangement=Arrangement.spacedBy(8.dp)) {
            Column(Modifier.weight(1f,fill=false).verticalScroll(rememberScrollState()),
                verticalArrangement=Arrangement.spacedBy(12.dp)) {
                Headline(if(automatic)"What's new" else "Changelog",26)
                Text("Installed · v"+BuildConfig.VERSION_NAME,color=Muted,fontSize=12.sp)
                if(BuildConfig.DEBUG)Text(
                    if(published!=null)"Debug preview · previous published release "+published!!.tag
                    else "Debug preview · previous bundled release"+(previous?.let{" "+it.tag} ?: ""),
                    color=Accent,fontSize=12.sp)
                if(history==null)Text("Loading release notes…",color=Muted)
                else if(selected.isEmpty())Text("No release notes available.",color=Muted)
                else ReleaseNoteCards(selected)
                if(!all && notes.isNotEmpty())GlassActionButton({all=true},Modifier.fillMaxWidth()){Text("View all versions")}
                if(all && BuildConfig.DEBUG && previous!=null)GlassActionButton({all=false},Modifier.fillMaxWidth()){Text("Previous release preview")}
            }
            GlassActionButton(onDone,Modifier.fillMaxWidth()){Text("Done")}
        }
    }
}
