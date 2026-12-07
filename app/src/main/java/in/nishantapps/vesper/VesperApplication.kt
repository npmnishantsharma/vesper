package `in`.nishantapps.vesper

import `in`.nishantapps.vesper.core.diagnostics.*

import android.app.Application

class VesperApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        ErrorReporter.install(this)
    }
}

/** Development-only diagnostics. Never serialize messages, URLs, IDs, cookies or request data. */
