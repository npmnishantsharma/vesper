package `in`.nishantapps.vesper.data.updates

import android.app.Application
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.core.content.FileProvider
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import `in`.nishantapps.vesper.BuildConfig

internal sealed interface AppUpdateState {
    data object Checking:AppUpdateState
    data object Current:AppUpdateState
    data object Unavailable:AppUpdateState
    data class Downloading(val release:GitHubRelease,val bytes:Long,val total:Long):AppUpdateState
    data class Ready(val update:VerifiedUpdate):AppUpdateState
    data class Failed(val message:String):AppUpdateState
}

internal class UpdateController(application:Application):AndroidViewModel(application) {
    private val app=application
    private val mutable=MutableStateFlow<AppUpdateState>(AppUpdateState.Checking)
    val state=mutable.asStateFlow()
    private var started=false
    private var work:Job?=null
    private var promptedTag:String?=null

    fun start() {
        if(started)return
        started=true
        check()
    }

    fun check() {
        if(work?.isActive==true)return
        work=viewModelScope.launch {
            mutable.value=AppUpdateState.Checking
            try {
                cleanOldUpdates(app)
                when(val result=checkGitHubUpdate(BuildConfig.VERSION_NAME)) {
                    is UpdateResult.Available -> {
                        mutable.value=AppUpdateState.Downloading(result.release,0,-1)
                        val update=downloadUpdate(app,result.release){bytes,total->
                            mutable.value=AppUpdateState.Downloading(result.release,bytes,total)
                        }
                        mutable.value=AppUpdateState.Ready(update)
                    }
                    is UpdateResult.Current -> mutable.value=AppUpdateState.Current
                    UpdateResult.NoRelease -> mutable.value=AppUpdateState.Unavailable
                    is UpdateResult.Failed -> mutable.value=AppUpdateState.Failed(result.message)
                }
            } catch(cancel:CancellationException){throw cancel}
            catch(error:Exception) {
                mutable.value=AppUpdateState.Failed(
                    if(error is UpdateException)error.message.orEmpty()
                    else "Couldn't download the update. Check your connection and try again.")
            }
        }
    }

    fun claimPrompt(tag:String):Boolean {
        if(promptedTag==tag)return false
        promptedTag=tag
        return true
    }

    /** Only an explicit Install click can open Android's installer or permission screen. */
    fun install(context:Context,onMessage:(String)->Unit) {
        val ready=mutable.value as? AppUpdateState.Ready ?: return
        if(work?.isActive==true)return
        work=viewModelScope.launch {
            try {
                reverifyUpdate(app,ready.update)
                if(!app.packageManager.canRequestPackageInstalls()) {
                    context.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                        Uri.parse("package:"+app.packageName)))
                    onMessage("Allow Vesper to install updates in Android settings, then return and tap Install update.")
                    return@launch
                }
                val uri=FileProvider.getUriForFile(app,app.packageName+".updates",ready.update.file)
                context.startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(uri,"application/vnd.android.package-archive")
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
            } catch(cancel:CancellationException){throw cancel}
            catch(error:Exception){onMessage("Couldn't open the installer. Check the saved update and try again.")}
        }
    }
}
