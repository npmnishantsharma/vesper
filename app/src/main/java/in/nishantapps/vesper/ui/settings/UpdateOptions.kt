package `in`.nishantapps.vesper.ui.settings

import android.content.Intent
import android.net.Uri
import `in`.nishantapps.vesper.BuildConfig
import `in`.nishantapps.vesper.data.updates.*
import `in`.nishantapps.vesper.ui.components.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.util.Locale

@Composable
internal fun UpdateOptions(controller:UpdateController,onChangelog:()->Unit,onDone:()->Unit) {
    val context=LocalContext.current
    val result by controller.state.collectAsState()
    var message by remember{mutableStateOf<String?>(null)}
    fun open(url:String) {
        if(runCatching{context.startActivity(Intent(Intent.ACTION_VIEW,Uri.parse(url)))}.isFailure)
            message="Couldn't open the link on this device."
    }
    val ready=result as? AppUpdateState.Ready
    val download=result as? AppUpdateState.Downloading
    val release=ready?.update?.release ?: download?.release
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        Column(Modifier.fillMaxWidth().heightIn(max=maxHeight).padding(horizontal=16.dp).padding(bottom=12.dp),
            verticalArrangement=Arrangement.spacedBy(8.dp)) {
            Column(Modifier.weight(1f,fill=false).verticalScroll(rememberScrollState()),
                verticalArrangement=Arrangement.spacedBy(12.dp)) {
                Headline("Software update",26)
                Text("Installed · v"+BuildConfig.VERSION_NAME,color=Muted,fontSize=13.sp)
                when(val status=result) {
                    AppUpdateState.Checking->Row(Modifier.fillMaxWidth().glass(20).padding(16.dp),
                        verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)) {
                        CircularProgressIndicator(Modifier.size(24.dp),color=Accent,strokeWidth=2.dp)
                        Text("Checking for updates…",color=Ink,fontSize=15.sp)
                    }
                    AppUpdateState.Current->Text("You're up to date",color=Accent,fontSize=18.sp)
                    AppUpdateState.Unavailable->Text("No public stable release is available yet, or the repository is not accessible.",color=Muted,fontSize=14.sp,lineHeight=20.sp)
                    is AppUpdateState.Failed->Text(status.message,color=Muted,fontSize=14.sp,lineHeight=20.sp)
                    is AppUpdateState.Downloading->Column(Modifier.fillMaxWidth().glass(20).padding(14.dp),
                        verticalArrangement=Arrangement.spacedBy(10.dp)) {
                        Text("Downloading "+status.release.tag,color=Accent,fontSize=17.sp,fontWeight=FontWeight.Medium)
                        if(status.total>0)LinearProgressIndicator(progress={ (status.bytes.toFloat()/status.total).coerceIn(0f,1f) },
                            modifier=Modifier.fillMaxWidth(),color=Accent)
                        else LinearProgressIndicator(Modifier.fillMaxWidth(),color=Accent)
                        Text(String.format(Locale.ROOT,"%.1f MB",status.bytes/1048576.0)+
                            if(status.total>0)String.format(Locale.ROOT," / %.1f MB",status.total/1048576.0) else "",
                            color=Muted,fontSize=13.sp)
                        Text("Saving privately inside Vesper. You can keep listening while it downloads.",color=Muted,fontSize=12.sp)
                    }
                    is AppUpdateState.Ready->Column(Modifier.fillMaxWidth().glass(20,1.15f).padding(14.dp),
                        verticalArrangement=Arrangement.spacedBy(6.dp)) {
                        Text("Update ready",color=Accent,fontSize=17.sp,fontWeight=FontWeight.Medium)
                        Text(status.update.release.tag,color=Ink,fontSize=26.sp,fontWeight=FontWeight.SemiBold)
                        Text("Downloaded and verified. Android will ask you to confirm installation.",color=Muted,fontSize=13.sp,lineHeight=19.sp)
                    }
                }
                release?.let {
                    if(it.notes.isNotBlank())ReleaseNoteCards(listOf(ReleaseNotes(it.tag,null,noteSections(it.notes))))
                    GlassActionButton({open(it.releaseUrl)},Modifier.fillMaxWidth()){Text("View release on GitHub")}
                }
                if(result !is AppUpdateState.Checking && result !is AppUpdateState.Downloading && ready==null)
                    GlassActionButton({message=null;controller.check()},Modifier.fillMaxWidth()){Text("Check again")}
                GlassActionButton(onChangelog,Modifier.fillMaxWidth()){Text(if(BuildConfig.DEBUG)"Preview previous release changelog" else "Changelog")}
                GlassActionButton({open(UPDATE_RELEASES)},Modifier.fillMaxWidth()){Text("All releases on GitHub")}
            }
            message?.let { Text(it,color=Accent,fontSize=12.sp,lineHeight=16.sp) }
            if(ready!=null)GlassActionButton({controller.install(context){message=it}},Modifier.fillMaxWidth()) {
                androidx.compose.material3.Icon(RecordIcons.Download,null,Modifier.size(19.dp),tint=Accent)
                Spacer(Modifier.width(8.dp))
                Text("Install update",color=Accent)
            }
            GlassActionButton(onDone,Modifier.fillMaxWidth()){Text(if(ready!=null)"Later" else "Done")}
        }
    }
}
