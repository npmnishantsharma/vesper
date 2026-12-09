package `in`.nishantapps.vesper.ui.player.share

import android.content.ClipData
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import `in`.nishantapps.vesper.R
import android.media.MediaMetadataRetriever
import android.net.Uri
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.BitmapOverlay
import androidx.media3.effect.OverlayEffect
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.transformer.*
import androidx.media3.transformer.Composition as MediaComposition
import `in`.nishantapps.vesper.core.model.*
import `in`.nishantapps.vesper.core.state.RoomModel
import `in`.nishantapps.vesper.data.artwork.openCoverStream
import `in`.nishantapps.vesper.playback.remoteMediaUri
import `in`.nishantapps.vesper.playback.playbackItem
import `in`.nishantapps.vesper.ui.components.*
import kotlinx.coroutines.*
import java.io.File
import java.util.UUID
import kotlin.math.roundToLong

@androidx.annotation.OptIn(UnstableApi::class)
@Composable
internal fun ShareClipContent(m:RoomModel,song:Record,storyTarget:ClipShareTarget?=null) {
    val context=LocalContext.current
    val brand=remember(context) {
        Bitmap.createBitmap(128,128,Bitmap.Config.ARGB_8888).also { bitmap ->
            requireNotNull(context.getDrawable(R.drawable.ic_vesper)).mutate().apply {
                setBounds(0,0,128,128)
                draw(Canvas(bitmap))
            }
        }
    }
    val track=song.tracks.singleOrNull()
    val isRemote=track?.isRemoteTrack==true
    val localUri=if(!isRemote)track?.uri?.let(Uri::parse)?.takeIf { it.scheme in setOf("content","file") } else null
    val remoteUri=if(isRemote)track?.remoteMediaUri() else null
    if(track==null || (!isRemote && localUri==null) || (isRemote && remoteUri==null)) {
        Text("Video export needs a local audio file or a YouTube Music track you have permission to share.",color=Muted)
        return
    }
    // Keep the existing local/remote playback path, including account validation.
    val clipUri=remoteUri ?: localUri ?: return
    val remoteAudio=remember(song.id,m.youtubeAccountRevision) { if(isRemote)ClipRemoteAudio(context.applicationContext) else null }
    val sourceItem=remember(song.id,track.id,m.youtubeAccountRevision) {
        playbackItem(context,song,track)
    } ?: return
    DisposableEffect(remoteAudio) { onDispose { remoteAudio?.close() } }
    var duration by remember(song.id) { mutableLongStateOf(0L) }
    var cover by remember(song.id) { mutableStateOf<Bitmap?>(null) }
    var prepared by remember(song.id) { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var start by remember(song.id) { mutableLongStateOf(0L) }
    var seconds by remember { mutableIntStateOf(15) }
    var mode by remember { mutableStateOf(ClipMode.BOTH) }
    var ratio by remember { mutableStateOf(ClipRatio.STORY) }
    var consent by remember { mutableStateOf(false) }
    // Timed lyrics come automatically from the lyrics APIs (see
    // RoomModel.fetchClipLyrics). The user never uploads an LRC file.
    var apiCues by remember(song.id) { mutableStateOf<List<ClipCue>?>(null) }
    var lyricsSource by remember(song.id) { mutableStateOf<String?>(null) }
    var lyricsLoading by remember(song.id) { mutableStateOf(true) }
    LaunchedEffect(song.id,track.id) {
        lyricsLoading=true
        try {
            val result=m.fetchClipLyrics(song,track)
            apiCues=result.first.map { ClipCue(it.startOffsetMs,it.text) }
            lyricsSource=result.second
        } catch(e:CancellationException){throw e}
        catch(e:Exception){apiCues=emptyList();lyricsSource=null}
        finally { lyricsLoading=false }
    }
    val cues=apiCues.orEmpty()
    val needsLyrics=mode!=ClipMode.PLAYER
    val length=minOf(seconds*1000L,duration)
    val maxStart=(duration-length).coerceAtLeast(0)
    val startMs=start.coerceIn(0,maxStart)
    val reactive=m.motionBackground && m.backgroundPreferences.mode.fluid
    data class EnergyResult(val start:Long,val length:Long,val revision:Long,val file:File,val values:List<Float>)
    var analysis by remember(song.id) { mutableStateOf<EnergyResult?>(null) }
    var preparingAudio by remember { mutableStateOf(false) }
    var analysisError by remember { mutableStateOf<String?>(null) }
    var retryAudio by remember { mutableIntStateOf(0) }
    val accountRevision=m.youtubeAccountRevision
    val matching=analysis?.takeIf { it.start==startMs && it.length==length &&
        it.revision==accountRevision && it.file.isFile && consent }
    val energyReady=matching!=null
    val energy=matching?.values.orEmpty()
    // One clipped AAC input for analysis, preview and final muxing. No full-track
    // copy, no new network extraction path, and no file in the Downloads library.
    LaunchedEffect(sourceItem,startMs,length,reactive,prepared,consent,retryAudio,accountRevision) {
        analysis?.file?.delete();analysis=null;analysisError=null
        if(!prepared || length<=0 || !consent) { preparingAudio=false;return@LaunchedEffect }
        preparingAudio=true
        var temp:File?=null
        var retained=false
        try {
            delay(350)
            val dir=File(context.cacheDir,"clip-audio").apply{mkdirs()}
            dir.listFiles()?.filter { it.isFile && it.lastModified()<System.currentTimeMillis()-24*60*60*1000L }
                ?.forEach { it.delete() }
            temp=File(dir,"audio-${UUID.randomUUID()}.m4a")
            val clipped=sourceItem.buildUpon().setClippingConfiguration(
                MediaItem.ClippingConfiguration.Builder().setStartPositionMs(startMs)
                    .setEndPositionMs(startMs+length).build()).build()
            val result=withTimeout(90_000L) { prepareClipAudio(context,clipped,remoteAudio,temp) }
            require(temp.isFile && temp.length()>0 && result.audioMimeType!=null) { "No audio output" }
            // Prevent accidental use of an untrimmed source. The encoder may
            // add a little AAC padding, but the segment must be the requested length.
            val actual=withContext(Dispatchers.IO) {
                val retriever=MediaMetadataRetriever()
                try {
                    retriever.setDataSource(temp.absolutePath)
                    retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull()
                        ?: error("Unknown audio duration")
                } finally { retriever.release() }
            }
            require(isExpectedClipDuration(length,actual)) { "Clip duration mismatch" }
            val values=if(reactive)try {
                withContext(Dispatchers.IO) { clipAudioEnergy(context,Uri.fromFile(temp),0,minOf(length,actual)) }
            } catch(e:CancellationException){throw e}
            catch(e:Exception){
                analysisError="Audio energy analysis failed (${e.javaClass.simpleName}); video export is still available."
                emptyList()
            } else emptyList()
            ensureActive()
            analysis=EnergyResult(startMs,length,accountRevision,temp,values)
            retained=true
        } catch(e:TimeoutCancellationException) {
            analysisError="Audio preparation timed out. Retry or choose a shorter clip."
        } catch(e:CancellationException){throw e}
        catch(e:Exception) {
            // Error types/codes only; do not expose signed URLs or account data.
            analysisError=if(e is ExportException)"Audio preparation failed: ${e.errorCodeName} (${e.errorCode})."
                else "Audio preparation failed (${e.javaClass.simpleName})."
        } finally {
            if(!retained)temp?.delete()
            preparingAudio=false
        }
    }
    val style=ClipStyle(song,m.playerLayout,m.backgroundPreferences,m.motionBackground,m.lyricsAppearance,mode,ratio,
        startMs,length,duration,if(consent)cues else emptyList(),energy)
    var preview by remember { mutableStateOf<ExoPlayer?>(null) }
    var previewTime by remember { mutableLongStateOf(0L) }
    var image by remember { mutableStateOf<Bitmap?>(null) }
    var export by remember { mutableStateOf<Transformer?>(null) }
    var exportFile by remember { mutableStateOf<File?>(null) }
    var seedFile by remember { mutableStateOf<File?>(null) }
    var completedFile by remember { mutableStateOf<File?>(null) }
    var progress by remember { mutableIntStateOf(0) }

    fun stopPreview() { preview?.release();preview=null;previewTime=0 }
    fun cancelExport() {
        val current=export
        export=null
        current?.cancel()
        seedFile?.delete();seedFile=null
        exportFile?.delete();exportFile=null
    }
    fun share(file:File) {
        try {
            val content=FileProvider.getUriForFile(context,context.packageName+".clips",file)
            val send=Intent(Intent.ACTION_SEND).setType("video/mp4")
                .putExtra(Intent.EXTRA_STREAM,content)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            send.clipData=ClipData.newRawUri("Vesper clip",content)
            if(storyTarget!=null) {
                val target=if(storyTarget.story)Intent("com.instagram.share.ADD_TO_STORY")
                    .setDataAndType(content,"video/mp4").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    .apply { clipData=ClipData.newRawUri("Vesper clip",content) }
                    else Intent(send)
                target.component=storyTarget.component
                try { context.startActivity(target) } catch(_:android.content.ActivityNotFoundException) {
                    context.startActivity(Intent.createChooser(send,"Share music clip"))
                } catch(_:SecurityException) {
                    context.startActivity(Intent.createChooser(send,"Share music clip"))
                }
            } else context.startActivity(Intent.createChooser(send,"Share music clip"))
        } catch(e:Exception) { error="Couldn't open the Android share menu." }
    }
    DisposableEffect(song.id) {
        onDispose { stopPreview();cancelExport();analysis?.file?.delete() }
    }
    LaunchedEffect(accountRevision) { stopPreview();cancelExport() }
    LaunchedEffect(song.id,clipUri,isRemote) {
        prepared=false
        try {
            if(isRemote) {
                // Prefer the actual current player duration over rounded catalog seconds.
                val bitmap=withContext(Dispatchers.IO) {
                    runCatching {
                        song.artworkUri(context)?.let { art ->
                            openCoverStream(context,art)?.use { BitmapFactory.decodeStream(it) }
                        }
                    }.getOrNull()
                }
                duration=if(m.currentRecord?.tracks?.getOrNull(m.trackIndex)?.id==track.id && m.duration>0)
                    m.duration else track.seconds.toLong()*1000L
                cover=bitmap
                start=if(m.currentRecord?.tracks?.getOrNull(m.trackIndex)?.id==track.id)
                    (m.position-3000).coerceAtLeast(0L) else 0L
                prepared=true
                if(duration<=0)error="Song duration unavailable. Play the track in Vesper first, then reopen sharing."
            } else {
                val uri=localUri ?: return@LaunchedEffect
                val result=withContext(Dispatchers.IO) {
                    val retriever=MediaMetadataRetriever()
                    val ms=try {
                        retriever.setDataSource(context,uri)
                        retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
                    } finally { retriever.release() }
                    val bitmap=runCatching {
                        song.artworkUri(context)?.let { art ->
                            openCoverStream(context,art)?.use { BitmapFactory.decodeStream(it) }
                        }
                    }.getOrNull()
                    ms to bitmap
                }
                duration=result.first
                cover=result.second
                start=if(m.currentRecord?.tracks?.getOrNull(m.trackIndex)?.id==track.id)
                    (m.position-3000).coerceAtLeast(0L) else 0L
                prepared=true
                if(duration<=0)error="Couldn't read audio duration."
            }
        } catch(e:CancellationException){throw e}
        catch(e:Exception){error=if(isRemote)"Couldn't load this YouTube Music track." else "Couldn't read this local audio file."}
    }
    // The preview uses the exact same renderer as the encoded video.
    LaunchedEffect(style,cover,prepared,preview) {
        if(!prepared || length<=0)return@LaunchedEffect
        val renderer=withContext(Dispatchers.Default){ClipRender(style,cover,brand)}
        while(isActive) {
            val player=preview
            val elapsed=(player?.currentPosition ?: 0L).coerceIn(0,length)
            previewTime=elapsed
            image=withContext(Dispatchers.Default){renderer.render(elapsed).copy(Bitmap.Config.ARGB_8888,false)}
            if(player==null)break
            if(player.playerError!=null) { error="Couldn't preview this clip.";stopPreview();break }
            if(player.playbackState==Player.STATE_ENDED || elapsed>=length) { stopPreview();break }
            delay(66)
        }
    }
    LaunchedEffect(export) {
        val active=export ?: return@LaunchedEffect
        val holder=ProgressHolder()
        while(isActive && export===active) {
            if(active.getProgress(holder)==Transformer.PROGRESS_STATE_AVAILABLE)progress=holder.progress
            delay(200)
        }
    }
    fun mediaClip()=MediaItem.Builder().setUri(Uri.fromFile(requireNotNull(matching).file)).build()
    val busy=export!=null
    val valid=prepared && energyReady && length>0 && consent && (mode!=ClipMode.LYRICS || (!lyricsLoading && cues.isNotEmpty()))
    Column(Modifier.fillMaxWidth(),verticalArrangement=Arrangement.spacedBy(10.dp)) {
        Text("Story card · ${m.backgroundPreferences.mode.label} · ${if(m.motionBackground)"Motion on" else "Motion off"}${if(isRemote)" · YouTube Music (streaming)" else ""}",color=Muted)
        image?.let {
            Box(Modifier.fillMaxWidth().heightIn(max=330.dp),contentAlignment=Alignment.Center) {
                Image(it.asImageBitmap(),"Clip preview",Modifier.heightIn(max=330.dp).aspectRatio(ratio.w.toFloat()/ratio.h))
            }
        }
        if(!prepared && error==null)LinearProgressIndicator(Modifier.fillMaxWidth())
        if(preparingAudio) {
            LinearProgressIndicator(Modifier.fillMaxWidth())
            Text("Preparing clip audio and background motion…",color=Muted)
        }
        analysisError?.let {
            Text(it,color=MaterialTheme.colorScheme.error)
            OutlinedButton(onClick={stopPreview();retryAudio++},enabled=!busy && !preparingAudio){Text("Retry audio preparation")}
        }
        if(reactive && energyReady && energy.isEmpty())Text("Audio decoded, but energy analysis failed; using gentle fluid motion.",color=Muted)
        if(reactive && energyReady && energy.isNotEmpty())Text("Audio-reactive motion ready · ${energy.size} energy samples",color=Muted)
        Text("Clip duration",color=Ink)
        Row(horizontalArrangement=Arrangement.spacedBy(6.dp)) {
            listOf(5,10,15,30).forEach { n ->
                FilterChip(selected=seconds==n,onClick={stopPreview();seconds=n},enabled=!busy,label={Text("${n}s")})
            }
        }
        fun time(ms:Long)="%d:%02d".format(ms/60000,ms/1000%60)
        Text("${time(startMs)} – ${time(startMs+length)}  /  ${time(duration)}",color=Muted)
        Slider(value=if(maxStart>0)startMs.toFloat()/maxStart else 0f,onValueChange={stopPreview();start=(it*maxStart).roundToLong()},enabled=!busy && maxStart>0)
        Row(horizontalArrangement=Arrangement.spacedBy(6.dp)) {
            ClipRatio.entries.forEach { value ->
                FilterChip(selected=ratio==value,onClick={stopPreview();ratio=value},enabled=!busy,label={Text(value.label)})
            }
        }
        Row(horizontalArrangement=Arrangement.spacedBy(4.dp)) {
            ClipMode.entries.forEach { value ->
                FilterChip(selected=mode==value,onClick={stopPreview();mode=value},enabled=!busy,label={Text(value.label)})
            }
        }
        if(needsLyrics) {
            Text(when {
                lyricsLoading -> "Fetching timed lyrics from the lyrics API…"
                cues.isEmpty() -> "No timed lyrics found. Hybrid can still export a clean story card."
                else -> "${cues.size} timed lyric lines · from ${lyricsSource ?: "lyrics API"} · uses your lyrics appearance"
            },color=Muted)
        }
        Row(verticalAlignment=Alignment.CenterVertically) {
            Checkbox(checked=consent,onCheckedChange={stopPreview();consent=it},enabled=!busy)
            Text("I have permission to share this audio, artwork and any included lyrics.",color=Muted)
        }
        if(preview!=null)Text("Preview ${time(previewTime)} / ${time(length)}",color=Muted)
        GlassActionButton(onClick={
            if(preview!=null)stopPreview()
            else try {
                if(m.playing)m.toggle()
                preview=ExoPlayer.Builder(context).build().apply {
                    setMediaItem(mediaClip());prepare();playWhenReady=true
                }
            } catch(e:Exception){stopPreview();error="Couldn't preview this clip."}
        },enabled=valid && !busy,modifier=Modifier.fillMaxWidth()) {Text(if(preview!=null)"Stop preview" else "Preview clip with audio")}
        if(busy) {
            LinearProgressIndicator(progress={progress/100f},modifier=Modifier.fillMaxWidth())
            Text("Exporting video · ${progress}%",color=Muted)
            OutlinedButton(onClick={cancelExport()}){Text("Cancel export")}
        } else {
            GlassActionButton(enabled=valid,modifier=Modifier.fillMaxWidth(),onClick={
                stopPreview();error=null;progress=0
                try {
                    val dir=File(context.cacheDir,"shared-clips").apply{mkdirs()}
                    dir.listFiles()?.filter{it.isFile && it.lastModified()<System.currentTimeMillis()-24*60*60*1000L}?.forEach{it.delete()}
                    val id=UUID.randomUUID().toString()
                    val output=File(dir,"vesper-$id.mp4")
                    val seed=File(dir,"seed-$id.png")
                    exportFile=output;seedFile=seed
                    val blank=Bitmap.createBitmap(ratio.w,ratio.h,Bitmap.Config.ARGB_8888)
                    blank.eraseColor(android.graphics.Color.BLACK)
                    seed.outputStream().use{check(blank.compress(Bitmap.CompressFormat.PNG,100,it))}
                    blank.recycle()
                    val renderer=ClipRender(style,cover,brand)
                    val overlay=object:BitmapOverlay() {
                        override fun getBitmap(presentationTimeUs:Long):Bitmap=renderer.render(presentationTimeUs/1000)
                    }
                    val video=EditedMediaItem.Builder(MediaItem.Builder().setUri(Uri.fromFile(seed))
                        .setMimeType("image/png").setImageDurationMs(length).build()).setDurationUs(length*1000).setFrameRate(30)
                        .setEffects(Effects(emptyList(),listOf(OverlayEffect(listOf(overlay))))).build()
                    val audio=EditedMediaItem.Builder(mediaClip()).setRemoveVideo(true).build()
                    val composition=MediaComposition.Builder(listOf(EditedMediaItemSequence(listOf(video)),EditedMediaItemSequence(listOf(audio)))).build()
                    val builder=Transformer.Builder(context).setVideoMimeType(MimeTypes.VIDEO_H264)
                        .setAudioMimeType(MimeTypes.AUDIO_AAC).setPortraitEncodingEnabled(true)
                    val transformer=builder
                        .addListener(object:Transformer.Listener {
                            override fun onCompleted(composition:MediaComposition,exportResult:ExportResult) {
                                if(exportFile!=output)return
                                seed.delete();seedFile=null;exportFile=null;export=null
                                if(output.isFile && output.length()>0 &&
                                    exportResult.videoFrameCount>0 && exportResult.audioMimeType!=null) {
                                    completedFile=output;share(output)
                                } else {
                                    output.delete()
                                    error="Export did not contain both audio and video. Try again."
                                }
                            }
                            override fun onError(composition:MediaComposition,exportResult:ExportResult,exportException:ExportException) {
                                if(exportFile!=output)return
                                seed.delete();output.delete();seedFile=null;exportFile=null;export=null
                                error="Video export failed: ${exportException.errorCodeName} (${exportException.errorCode})."
                            }
                        }).build()
                    export=transformer
                    transformer.start(composition,output.absolutePath)
                } catch(e:Exception){cancelExport();error="Couldn't start video export (${e.javaClass.simpleName})."}
            }) {Text("Export & share MP4")}
            completedFile?.takeIf{it.exists()}?.let{file ->
                OutlinedButton(onClick={share(file)},modifier=Modifier.fillMaxWidth()){Text("Share last exported video")}
            }
        }
        error?.let{Text(it,color=MaterialTheme.colorScheme.error)}
        Text("720p · 30 fps · H.264 video + AAC audio. Keep this sheet open until export finishes."+(if(isRemote)" Only the selected audio segment is prepared temporarily in private cache, not saved to Downloads." else ""),color=Muted,style=MaterialTheme.typography.bodySmall)
    }
}
