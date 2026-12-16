package pw.yardev.ofbmobile

import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import pw.yardev.ofbmobile.bluetooth.ConnectionState

class BluetoothConnectionReceiver : BroadcastReceiver() {

    companion object {
        private const val TAG = "BluetoothReceiver"
    }

    @SuppressLint("MissingPermission")
    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        val device: BluetoothDevice? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE, BluetoothDevice::class.java)
        } else {
            @Suppress("DEPRECATION")
            intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE)
        }

        val name = device?.name ?: ""
        val isBuds = name.contains("FreeBuds", ignoreCase = true) ||
                     name.contains("4i", ignoreCase = true) ||
                     name.contains("5i", ignoreCase = true) ||
                     name.contains("6i", ignoreCase = true)

        if (isBuds) {
            Log.d(TAG, "Manifest Bluetooth event $action for $name")
            val app = context.applicationContext as? OpenFreebudsApp
            val manager = app?.freeBudsManager ?: return

            when (action) {
                BluetoothDevice.ACTION_ACL_CONNECTED -> {
                    Log.d(TAG, "ACL Connected, auto-connecting SPP channel...")
                    val pendingResult = goAsync()
                    manager.connect(device)
                    CoroutineScope(Dispatchers.IO + SupervisorJob()).launch {
                        try {
                            var sawConnecting = false
                            withTimeoutOrNull(8500L) {
                                combine(manager.batteryState, manager.connectionState) { bat, conn ->
                                    if (conn is ConnectionState.Connecting || conn is ConnectionState.Connected) {
                                        sawConnecting = true
                                    }
                                    val hasBattery = bat.leftLevel != null || bat.rightLevel != null || bat.caseLevel != null
                                    val failed = sawConnecting && (conn is ConnectionState.Error || conn is ConnectionState.Disconnected)
                                    hasBattery || failed
                                }.first { it }
                            }
                            delay(250L)
                        } catch (e: Exception) {
                            Log.e(TAG, "Error waiting for connection in receiver: ${e.message}")
                        } finally {
                            pendingResult.finish()
                        }
                    }
                }
                BluetoothDevice.ACTION_ACL_DISCONNECTED -> {
                    Log.d(TAG, "ACL Disconnected, resetting connection...")
                    manager.disconnect()
                }
            }
        }
    }
}
