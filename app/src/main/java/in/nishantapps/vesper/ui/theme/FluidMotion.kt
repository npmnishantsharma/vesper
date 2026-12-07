package `in`.nishantapps.vesper.ui.theme



import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.view.Surface
import android.view.WindowManager
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlin.math.exp

/** Bounded screen-space motion relative to the device's comfortable resting angle. */
internal class FluidMotion {
    var x = 0f; private set
    var y = 0f; private set
    private var gravityX = 0f
    private var gravityY = 0f
    private var restX = 0f
    private var restY = 0f
    private var initialized = false

    fun reset() { initialized=false; x=0f; y=0f }

    fun sample(rawX: Float, rawY: Float, dt: Float, gravitySensor: Boolean) {
        if (!rawX.isFinite() || !rawY.isFinite() || !dt.isFinite()) return
        if (!initialized) {
            gravityX=rawX; gravityY=rawY
            restX=rawX; restY=rawY; initialized=true
            return
        }
        val step=dt.coerceIn(.005f,.1f)
        val filter=if(gravitySensor) 1f else 1f-exp(-step/.32f)
        gravityX+=(rawX-gravityX)*filter
        gravityY+=(rawY-gravityY)*filter
        // Slowly settle at the new resting angle instead of pinning the fluid to an edge.
        val settle=1f-exp(-step/6f)
        restX+=(gravityX-restX)*settle
        restY+=(gravityY-restY)*settle
        val targetX=((gravityX-restX)/5f+(rawX-gravityX)*.12f).coerceIn(-1f,1f)
        val targetY=((gravityY-restY)/5f+(rawY-gravityY)*.12f).coerceIn(-1f,1f)
        val smooth=1f-exp(-step/.16f)
        x+=(targetX-x)*smooth; y+=(targetY-y)*smooth
    }
}

/** Only listen while the activity is resumed; no sensor data is stored or transmitted. */
@Composable
internal fun rememberFluidMotion(enabled: Boolean): FluidMotion {
    val context=LocalContext.current
    val lifecycle=LocalLifecycleOwner.current.lifecycle
    val motion=remember { FluidMotion() }
    DisposableEffect(context,lifecycle,enabled) {
        val manager=context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
        // Accelerometer supplies both gravity (tilt) and translational movement.
        val sensor=manager?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
            ?: manager?.getDefaultSensor(Sensor.TYPE_GRAVITY)
        var previous=0L
        var previousRotation: Int? = null
        var registered=false
        val windows=context.getSystemService(Context.WINDOW_SERVICE) as? WindowManager
        val listener=object:SensorEventListener {
            @Suppress("DEPRECATION")
            override fun onSensorChanged(event:SensorEvent) {
                if(event.values.size<2) return
                val a=event.values[0]; val b=event.values[1]
                val rotation=windows?.defaultDisplay?.rotation ?: Surface.ROTATION_0
                if(previousRotation != null && rotation != previousRotation) {
                    motion.reset()
                    previous=0L
                }
                previousRotation=rotation
                val (screenX,screenY)=when(rotation) {
                    Surface.ROTATION_90 -> b to a
                    Surface.ROTATION_180 -> a to -b
                    Surface.ROTATION_270 -> -b to -a
                    else -> -a to b
                }
                val dt=if(previous==0L) .02f else (event.timestamp-previous)/1e9f
                previous=event.timestamp
                motion.sample(screenX,screenY,dt,event.sensor.type==Sensor.TYPE_GRAVITY)
            }
            override fun onAccuracyChanged(sensor:Sensor?,accuracy:Int) = Unit
        }
        fun stop() {
            if(registered) manager?.unregisterListener(listener)
            registered=false; previous=0L; previousRotation=null; motion.reset()
        }
        fun start() {
            if(enabled && !registered && manager!=null && sensor!=null) {
                registered=manager.registerListener(listener,sensor,SensorManager.SENSOR_DELAY_GAME)
            }
        }
        val observer=LifecycleEventObserver { _,event ->
            when(event) {
                Lifecycle.Event.ON_RESUME -> start()
                Lifecycle.Event.ON_PAUSE, Lifecycle.Event.ON_STOP -> stop()
                else -> Unit
            }
        }
        lifecycle.addObserver(observer)
        if(lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) start()
        onDispose { lifecycle.removeObserver(observer); stop() }
    }
    return motion
}
