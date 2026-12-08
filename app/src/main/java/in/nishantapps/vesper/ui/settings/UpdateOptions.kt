package `in`.nishantapps.vesper.ui.settings

import android.content.Intent
import android.net.Uri
import `in`.nishantapps.vesper.BuildConfig
import `in`.nishantapps.vesper.data.updates.*
import `in`.nishantapps.vesper.ui.components.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
internal fun UpdateOptions(active:Boolean,onDone:()->Unit) {
    val context=LocalContext.current
    var result by remember{mutableStateOf<UpdateResult?>(null)}
    var attempt by remember{mutableIntStateOf(0)}
    var openError by remember{mutableStateOf(false)}
    fun open(url:String) {
        openError=runCatching{
            context.startActivity(Intent(Intent.ACTION_VIEW,Uri.parse(url)))
        }.isFailure
    }
    LaunchedEffect(active,attempt) {
        if(active){result=null;openError=false;result=checkGitHubUpdate(BuildConfig.VERSION_NAME)}
    }
    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal=22.dp).padding(bottom=24.dp),
        verticalArrangement=Arrangement.spacedBy(12.dp)) {
        Headline("Software update",28)
        Text("Installed version · v"+BuildConfig.VERSION_NAME,color=Muted,fontSize=13.sp)
        when(val status=result) {
            null->Row(Modifier.fillMaxWidth().glass(20).padding(16.dp),verticalAlignment=Alignment.CenterVertically,
                horizontalArrangement=Arrangement.spacedBy(12.dp)) {
                CircularProgressIndicator(Modifier.size(24.dp),color=Accent,strokeWidth=2.dp)
                Text("Checking for updates…",color=Ink,fontSize=15.sp)
            }
            is UpdateResult.Current->Column(Modifier.fillMaxWidth().glass(20).padding(16.dp),verticalArrangement=Arrangement.spacedBy(5.dp)) {
                Text("You're up to date",color=Accent,fontSize=18.sp,fontWeight=FontWeight.Medium)
                Text("Latest stable release · "+status.release.tag,color=Muted,fontSize=13.sp)
            }
            is UpdateResult.Available->{
                val release=status.release
                Column(Modifier.fillMaxWidth().glass(20,1.15f).padding(16.dp),verticalArrangement=Arrangement.spacedBy(10.dp)) {
                    Text("Update available",color=Accent,fontSize=13.sp,fontWeight=FontWeight.Medium)
                    Text(release.tag,color=Ink,fontSize=25.sp,fontWeight=FontWeight.SemiBold)
                    if(release.notes.isNotBlank()) {
                        Text("What's new",color=Ink,fontSize=15.sp,fontWeight=FontWeight.Medium)
                        Text(release.notes,color=Muted,fontSize=13.sp,lineHeight=19.sp)
                    }
                    if(release.apkUrl!=null) {
                        GlassActionButton({open(release.apkUrl)},Modifier.fillMaxWidth()) {
                            IconDownloadLabel()
                        }
                        Text("Opens the official GitHub APK download. Android handles installation and checks the signing key.",color=Muted,fontSize=12.sp,lineHeight=17.sp)
                    } else Text("No matching release APK is attached yet.",color=Muted,fontSize=13.sp)
                    release.checksumUrl?.let{url->
                        GlassActionButton({open(url)},Modifier.fillMaxWidth()){Text("SHA-256 checksum")}
                    }
                    GlassActionButton({open(release.releaseUrl)},Modifier.fillMaxWidth()){Text("View release on GitHub")}
                }
            }
            UpdateResult.NoRelease->Text("No public stable release is available yet, or the repository is not accessible.",color=Muted,fontSize=14.sp,lineHeight=20.sp)
            is UpdateResult.Failed->Text(status.message,color=Muted,fontSize=14.sp,lineHeight=20.sp)
        }
        if(openError)Text("Couldn't open the link on this device.",color=Accent,fontSize=13.sp)
        if(result!=null)GlassActionButton({attempt++},Modifier.fillMaxWidth()){Text("Check again")}
        GlassActionButton({open(UPDATE_RELEASES)},Modifier.fillMaxWidth()){Text("All releases on GitHub")}
        GlassActionButton(onDone,Modifier.fillMaxWidth()){Text("Done")}
    }
}

@Composable
private fun IconDownloadLabel() {
    androidx.compose.material3.Icon(RecordIcons.Download,null,Modifier.size(19.dp),tint=Accent)
    Spacer(Modifier.width(8.dp))
    Text("Download update",color=Accent)
}
