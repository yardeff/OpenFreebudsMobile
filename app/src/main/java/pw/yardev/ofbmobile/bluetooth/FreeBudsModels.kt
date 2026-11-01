package pw.yardev.ofbmobile.bluetooth

import android.bluetooth.BluetoothDevice
import pw.yardev.ofbmobile.R

data class BatteryState(
    val leftLevel: Int? = null,
    val rightLevel: Int? = null,
    val caseLevel: Int? = null,
    val leftCharging: Boolean = false,
    val rightCharging: Boolean = false,
    val caseCharging: Boolean = false,
    val globalLevel: Int? = null
)

data class AncState(
    val mode: Int = 1, // 0: Normal / Off, 1: Noise Cancellation, 2: Awareness
    val level: Int = 3 // 0: General, 1: Comfort, 2: Ultra, 3: Dynamic
)

data class DualConnectDevice(
    val mac: String,
    val name: String,
    val isConnected: Boolean,
    val isPlaying: Boolean,
    val isPreferred: Boolean,
    val autoConnect: Boolean? = null
)

data class DualConnectState(
    val isSupported: Boolean = false,
    val isEnabled: Boolean = true,
    val devices: List<DualConnectDevice> = emptyList(),
    val preferredMac: String = ""
)

data class GesturesState(
    val doubleTapLeft: Int = 1,
    val doubleTapRight: Int = 1,
    val doubleTapInCall: Int = 0,
    val tripleTapLeft: Int = 2,
    val tripleTapRight: Int = 2,
    val longTapLeft: Int = 10,
    val longTapRight: Int = 10,
    val longTapInCall: Int = 0,
    val ancCycleCode: Int = 2,
    val swipeGesture: Int = 0
)

enum class DoubleTapAction(val code: Int, val title: String) {
    PLAY_PAUSE(1, "Play / Pause"),
    NEXT_TRACK(2, "Next track"),
    PREV_TRACK(7, "Previous track"),
    VOICE_ASSISTANT(0, "Voice assistant"),
    OFF(-1, "None");

    companion object {
        fun fromCode(code: Int): DoubleTapAction = entries.firstOrNull { it.code == code } ?: PLAY_PAUSE
    }
}

enum class TripleTapAction(val code: Int, val title: String) {
    NEXT_TRACK(2, "Next track"),
    PREV_TRACK(7, "Previous track"),
    OFF(-1, "None");

    companion object {
        fun fromCode(code: Int): TripleTapAction = entries.firstOrNull { it.code == code } ?: NEXT_TRACK
    }
}

enum class LongTapAction(val code: Int, val title: String) {
    SWITCH_ANC(10, "Noise control"),
    VOICE_ASSISTANT(0, "Voice assistant"),
    OFF(-1, "None");

    companion object {
        fun fromCode(code: Int): LongTapAction = entries.firstOrNull { it.code == code } ?: SWITCH_ANC
    }
}

enum class AncCyclePreset(val code: Int, val title: String, val subtitle: String) {
    ALL(2, "All modes", "Noise cancellation • Off • Awareness"),
    OFF_AND_ANC(1, "Off and Noise cancellation", "Off • Noise cancellation"),
    AWARENESS_AND_ANC(3, "Awareness and Noise cancellation", "Awareness • Noise cancellation"),
    OFF_AND_AWARENESS(4, "Off and Awareness", "Off • Awareness");

    companion object {
        fun fromCode(code: Int): AncCyclePreset = entries.firstOrNull { it.code == code } ?: ALL
    }
}

enum class EqPreset(val id: Int, val title: String, val subtitle: String) {
    DEFAULT(1, "Default", "Balanced sound for all genres"),
    BASS_BOOST(2, "Bass boost", "Deep and punchy bass response"),
    TREBLE_BOOST(3, "Treble boost", "Crisp and clear highs and detail"),
    VOICES(9, "Voices", "Enhanced vocals and speech clarity");

    companion object {
        fun fromId(id: Int): EqPreset = entries.firstOrNull { it.id == id } ?: DEFAULT
    }
}

enum class SoundQualityPreference(val id: Int, val title: String, val subtitle: String) {
    QUALITY(1, "Prioritize sound quality (LDAC)", "High-resolution audio up to 96 kHz / 24-bit"),
    CONNECTIVITY(0, "Prioritize connection quality", "Stable streaming in crowded or noisy RF environments");

    companion object {
        fun fromId(id: Int): SoundQualityPreference = entries.firstOrNull { it.id == id } ?: QUALITY
    }
}

data class SoundState(
    val eqPreset: EqPreset = EqPreset.DEFAULT,
    val qualityPreference: SoundQualityPreference = SoundQualityPreference.QUALITY
)

data class DeviceInfo(
    val isLoaded: Boolean = false,
    val modelName: String = "",
    val modelCode: String = "",
    val submodelCode: String = "",
    val colorName: String = "",
    val firmwareVersion: String = "",
    val hardwareVersion: String = "",
    val serialNumber: String = "",
    val leftSerial: String = "",
    val rightSerial: String = "",
    val macAddress: String = ""
)

data class PairedBudDevice(
    val device: BluetoothDevice,
    val displayName: String,
    val modelKey: String,
    val isConnected: Boolean,
    val openCaseRes: Int
)

sealed interface ConnectionState {
    data object Disconnected : ConnectionState
    data object Connecting : ConnectionState
    data class Connected(val deviceName: String, val address: String) : ConnectionState
    data class Error(val message: String) : ConnectionState
}

enum class DeviceColor(
    val code: String,
    val colorName: String,
    val leftRes: Int,
    val caseRes: Int,
    val rightRes: Int,
    val openCaseRes: Int
) {
    ISLE_BLUE(
        code = "000145",
        colorName = "Isle Blue",
        leftRes = R.drawable.freebuds_5i_blue_left,
        caseRes = R.drawable.freebuds_5i_blue_case,
        rightRes = R.drawable.freebuds_5i_blue_right,
        openCaseRes = R.drawable.freebuds_5i_case_open_blue
    ),
    NEBULA_BLACK(
        code = "000124",
        colorName = "Nebula Black",
        leftRes = R.drawable.freebuds_5i_black_left,
        caseRes = R.drawable.freebuds_5i_black_case,
        rightRes = R.drawable.freebuds_5i_black_right,
        openCaseRes = R.drawable.freebuds_5i_case_open_black
    ),
    CERAMIC_WHITE(
        code = "00013D",
        colorName = "Ceramic White",
        leftRes = R.drawable.freebuds_5i_white_left,
        caseRes = R.drawable.freebuds_5i_white_case,
        rightRes = R.drawable.freebuds_5i_white_right,
        openCaseRes = R.drawable.freebuds_5i_case_open_white
    );

    companion object {
        fun fromSubmodel(code: String?): DeviceColor {
            if (code.isNullOrEmpty()) return ISLE_BLUE
            val clean = code.trim().uppercase()
            return when {
                clean.contains("124") || clean.contains("BLACK") || clean == "0C" -> NEBULA_BLACK
                clean.contains("13D") || clean.contains("WHITE") || clean == "01" -> CERAMIC_WHITE
                clean.contains("145") || clean.contains("BLUE") || clean == "07" -> ISLE_BLUE
                else -> ISLE_BLUE
            }
        }
    }
}
