package pw.yardev.ofbmobile

import android.app.Application
import android.util.Log
import pw.yardev.ofbmobile.bluetooth.FreeBudsManager

class OpenFreebudsApp : Application() {

    companion object {
        private const val TAG = "OpenFreebudsApp"
        lateinit var instance: OpenFreebudsApp
            private set
    }

    lateinit var freeBudsManager: FreeBudsManager
        private set

    override fun onCreate() {
        super.onCreate()
        instance = this
        Log.d(TAG, "Initializing OpenFreebudsApp and FreeBudsManager...")
        freeBudsManager = FreeBudsManager(this)
    }
}
