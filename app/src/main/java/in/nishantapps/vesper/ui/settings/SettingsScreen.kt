package `in`.nishantapps.vesper.ui.settings

import `in`.nishantapps.vesper.BuildConfig
import `in`.nishantapps.vesper.core.model.*
import `in`.nishantapps.vesper.core.state.*
import `in`.nishantapps.vesper.data.downloads.formatBytes
import `in`.nishantapps.vesper.ui.components.*
import `in`.nishantapps.vesper.ui.player.PlayerGesture

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
internal fun SettingsScreen(
    m:RoomModel, scroll:ScrollState, topClearance:Dp,bottomClearance:Dp,
    account:()->Unit,customize:()->Unit,playback:()->Unit,resetHome:()->Unit,background:()->Unit,openInsights:()->Unit,playerAppearance:()->Unit,miniAppearance:()->Unit,lyricsAppearance:()->Unit,replayTour:()->Unit,checkUpdates:()->Unit,changelog:()->Unit,playerSettings:()->Unit,downloads:()->Unit
) {
    val options=m.homePreferences
    Column(Modifier.fillMaxSize().verticalScroll(scroll).padding(horizontal=20.dp)
        .padding(top=topClearance+8.dp,bottom=bottomClearance+24.dp),
        verticalArrangement=Arrangement.spacedBy(20.dp)) {
        Headline("Settings",38)
        SettingsGroup("Account") {
            val info=m.youtubeAccountInfo
            Row(Modifier.fillMaxWidth().padding(14.dp),verticalAlignment=Alignment.CenterVertically) {
                Box(Modifier.size(52.dp).glass(26),contentAlignment=Alignment.Center) {
                    ProviderIcon(Source.YOUTUBE,Modifier.size(27.dp))
                }
                Column(Modifier.weight(1f).padding(start=12.dp),verticalArrangement=Arrangement.spacedBy(3.dp)) {
                    Text(if(m.youtubeAccountConnected) info?.name ?: m.youtubeAccountName ?: "YouTube Music"
                        else "YouTube Music",color=Ink,fontSize=17.sp,fontWeight=FontWeight.Medium,
                        maxLines=1,overflow=TextOverflow.Ellipsis)
                    if(m.youtubeAccountConnected) {
                        info?.email?.takeIf { it.isNotBlank() }?.let {
                            Text(it,color=Muted,fontSize=12.sp,maxLines=2,overflow=TextOverflow.Ellipsis)
                        }
                        info?.channelHandle?.takeIf { it.isNotBlank() }?.let {
                            Text(it,color=Muted,fontSize=12.sp,maxLines=1,overflow=TextOverflow.Ellipsis)
                        }
                    }
                    Text(when {
                        m.youtubeAccountBusy -> "Checking account…"
                        m.youtubeAccountConnected -> "Connected"
                        m.youtubeAccountSaved -> "Saved account · reconnect if needed"
                        else -> "Not connected"
                    },color=if(m.youtubeAccountConnected)Accent else Muted,fontSize=12.sp)
                }
            }
            SettingsDivider()
            SettingsLink(if(m.youtubeAccountSaved || m.youtubeAccountConnected)"Manage account" else "Sign in",
                "YouTube Music",account)
        }
        SettingsGroup("Home customization") {
            SettingsLink("Customize Home","Reorder shelves, change layouts and manage widgets",customize)
            SettingsDivider()
            SettingsToggle("Compact cards","Fit more artwork on screen",options.compact) {
                m.updateHomePreferences(m.homePreferences.copy(compact=it))
            }
            SettingsDivider()
            SettingsToggle("Artist names and subtitles","Show secondary text on Home",options.showSubtitles) {
                m.updateHomePreferences(m.homePreferences.copy(showSubtitles=it))
            }
            SettingsDivider()
            SettingsToggle("Play buttons","Show quick playback controls on cards",options.showPlayButtons) {
                m.updateHomePreferences(m.homePreferences.copy(showPlayButtons=it))
            }
            SettingsDivider()
            SettingsLink("Reset Home layout","Restore the default shelf order and visibility",resetHome)
        }
        SettingsGroup("Appearance & motion") {
            SettingsLink("Player layout",m.playerLayout.label,playerAppearance)
            SettingsDivider()
            SettingsLink("Mini-player style",m.miniPlayerStyle.label,miniAppearance)
            SettingsDivider()
            SettingsLink("Lyrics appearance","Font, size, alignment, blur and highlight",lyricsAppearance)
            SettingsDivider()
            SettingsLink("Background",m.backgroundPreferences.mode.label,background)
            SettingsDivider()
            SettingsToggle("Motion-reactive fluid","Respond to the movement of your phone",m.motionBackground,m::updateMotionBackground)
            SettingsDivider()
            SettingsToggle("Auto-hide navigation","Hide the navigation after 5 seconds of inactivity while playing",
                m.hideIdleNavigation,m::updateHideIdleNavigation)
        }
        SettingsGroup("Player gestures") {
            PlayerGesture.entries.forEachIndexed { i,gesture ->
                if(i>0)SettingsDivider()
                SettingsToggle(gesture.label,gesture.detail,m.playerGestures.enabled(gesture)) {
                    m.updatePlayerGesture(gesture,it)
                }
            }
        }
        SettingsGroup("Playback") {
            SettingsLink("Player settings","Player appearance and additional controls",playerSettings)
            SettingsDivider()
            SettingsLink("Playback settings","Quality, equalizer, stereo balance and playback controls",playback)
        }
        SettingsGroup("Downloads") {
            SettingsLink("Manage downloads",
                m.downloadedRecords.size.toString()+" saved · "+formatBytes(m.downloadStorage.total),downloads)
            SettingsDivider()
            Row(Modifier.fillMaxWidth().padding(horizontal=15.dp,vertical=12.dp),
                verticalAlignment=Alignment.CenterVertically) {
                Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(4.dp)) {
                    Text("Download quality",color=Ink,fontSize=16.sp,fontWeight=FontWeight.Medium)
                    Text(m.downloadQuality.detail,color=Muted,fontSize=12.sp)
                }
                Text(m.downloadQuality.label,color=Accent,fontSize=13.sp)
            }
            SettingsDivider()
            SettingsToggle("Download liked songs","Keep a copy of every song you like",m.autoDownloadLiked,m::setAutoDownloadLiked)
            SettingsDivider()
            SettingsToggle("Smart downloads","Save the songs you replay most",m.smartDownloadsEnabled,m::setSmartDownloadsEnabled)
            SettingsDivider()
            SettingsToggle("Wi-Fi only","Avoid mobile data for downloads",m.downloadWifiOnly,m::setDownloadWifiOnly)
        }
        SettingsGroup("Listening insights") {
            SettingsLink("Vesper Insights","Listening time, top songs, artists and albums",openInsights)
        }
        SettingsGroup("Library") {
            Row(Modifier.fillMaxWidth().padding(16.dp),horizontalArrangement=Arrangement.SpaceBetween) {
                Text("Saved records",color=Ink);Text(m.liked.size.toString(),color=Muted)
            }
            SettingsDivider()
            Row(Modifier.fillMaxWidth().padding(16.dp),horizontalArrangement=Arrangement.SpaceBetween) {
                Text("Imported songs",color=Ink);Text(m.localRecords.sumOf { it.tracks.size }.toString(),color=Muted)
            }
        }
        SettingsGroup("About") {
            SettingsLink("Check for updates","Find the latest stable Vesper release",checkUpdates)
            SettingsDivider()
            SettingsLink("Changelog",if(BuildConfig.DEBUG)"Preview the previous release" else "See what is new in Vesper",changelog)
            SettingsDivider()
            SettingsLink("Replay introduction","See the Vesper spotlight tour again",replayTour)
            SettingsDivider()
            Row(Modifier.fillMaxWidth().padding(horizontal=15.dp,vertical=14.dp),
                verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.SpaceBetween) {
                Text("Vesper",color=Ink,fontSize=16.sp,fontWeight=FontWeight.Medium)
                Text("Version "+BuildConfig.VERSION_NAME,color=Muted,fontSize=12.sp)
            }
        }
    }

}

@Composable
private fun SettingsGroup(title:String,content:@Composable ColumnScope.()->Unit) {
    Column(verticalArrangement=Arrangement.spacedBy(9.dp)) {
        Text(title,Modifier.padding(start=4.dp),color=Ink,fontSize=18.sp,fontWeight=FontWeight.Medium)
        Column(Modifier.fillMaxWidth().glass(22),content=content)
    }
}

@Composable
private fun SettingsDivider() {
    HorizontalDivider(Modifier.padding(horizontal=14.dp),color=Ink.copy(alpha=.08f))
}

@Composable
private fun SettingsLink(title:String,subtitle:String,onClick:()->Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick=onClick).padding(horizontal=15.dp,vertical=14.dp),
        verticalAlignment=Alignment.CenterVertically) {
        Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(4.dp)) {
            Text(title,color=Ink,fontSize=16.sp,fontWeight=FontWeight.Medium)
            Text(subtitle,color=Muted,fontSize=12.sp,lineHeight=16.sp)
        }
        Icon(RecordIcons.Chevron,null,Modifier.size(19.dp),tint=Muted)
    }
}

@Composable
private fun SettingsToggle(title:String,subtitle:String,checked:Boolean,onChange:(Boolean)->Unit) {
    Row(Modifier.fillMaxWidth().padding(horizontal=15.dp,vertical=12.dp),
        verticalAlignment=Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(end=12.dp),verticalArrangement=Arrangement.spacedBy(4.dp)) {
            Text(title,color=Ink,fontSize=16.sp,fontWeight=FontWeight.Medium)
            Text(subtitle,color=Muted,fontSize=12.sp,lineHeight=16.sp)
        }
        LiquidGlassSwitch(checked=checked,onCheckedChange=onChange,modifier=Modifier.semantics { contentDescription=title })
    }
}
