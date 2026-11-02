package pw.yardev.ofbmobile

import android.graphics.drawable.Icon
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import android.util.Log
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.collectLatest

class AncTileService : TileService() {

    private val serviceScope = CoroutineScope(Dispatchers.Main + SupervisorJob())
    private var observeJob: Job? = null

    companion object {
        private const val TAG = "AncTileService"
    }

    override fun onStartListening() {
        super.onStartListening()
        Log.d(TAG, "Tile onStartListening")
        val app = application as? OpenFreebudsApp ?: return
        val manager = app.freeBudsManager

        observeJob?.cancel()
        observeJob = serviceScope.launch {
            manager.ancState.collectLatest { ancState ->
                updateTileState(ancState.mode)
            }
        }
    }

    override fun onStopListening() {
        super.onStopListening()
        Log.d(TAG, "Tile onStopListening")
        observeJob?.cancel()
        observeJob = null
    }

    override fun onClick() {
        super.onClick()
        val app = application as? OpenFreebudsApp ?: return
        val manager = app.freeBudsManager

        // Cycle through modes: 0 (Off) -> 1 (ANC) -> 2 (Awareness) -> 0 (Off)
        val currentMode = manager.ancState.value.mode
        val nextMode = when (currentMode) {
            0 -> 1 // Off -> Noise Cancellation
            1 -> 2 // Noise Cancellation -> Awareness
            else -> 0 // Awareness -> Off
        }

        Log.d(TAG, "Tile clicked: cycling from $currentMode to $nextMode")
        manager.setAncMode(nextMode)
        updateTileState(nextMode)
    }

    private fun updateTileState(mode: Int) {
        val tile = qsTile ?: return
        when (mode) {
            1 -> {
                tile.state = Tile.STATE_ACTIVE
                tile.label = "Noise control"
                tile.subtitle = "Noise cancellation"
                tile.icon = Icon.createWithResource(this, R.drawable.gs_noise_control_on_vd_theme_24)
            }
            2 -> {
                tile.state = Tile.STATE_ACTIVE
                tile.label = "Noise control"
                tile.subtitle = "Awareness"
                tile.icon = Icon.createWithResource(this, R.drawable.gs_noise_aware_vd_theme_24)
            }
            else -> {
                tile.state = Tile.STATE_INACTIVE
                tile.label = "Noise control"
                tile.subtitle = "Off"
                tile.icon = Icon.createWithResource(this, R.drawable.gs_noise_control_off_vd_theme_24)
            }
        }
        tile.updateTile()
    }

    override fun onDestroy() {
        super.onDestroy()
        serviceScope.cancel()
    }
}
