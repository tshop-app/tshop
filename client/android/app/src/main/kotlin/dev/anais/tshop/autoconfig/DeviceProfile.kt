package dev.anais.tshop.autoconfig

import android.content.Context
import android.graphics.Point
import android.hardware.display.DisplayManager
import android.hardware.input.InputManager
import android.os.Build
import android.util.DisplayMetrics
import android.view.Display
import android.view.InputDevice
import android.view.MotionEvent
import dev.anais.tshop.CAPABILITY_AYN_THOR
import dev.anais.tshop.CAPABILITY_DUAL_SCREEN
import dev.anais.tshop.CAPABILITY_RETROID_POCKET
import dev.anais.tshop.ControllerLayoutSnapshot
import dev.anais.tshop.DeviceCapabilities
import dev.anais.tshop.MOORECHIP_NONE_CONTROLLER_NAME
import dev.anais.tshop.MOORECHIP_VENDOR_ID
import dev.anais.tshop.SOURCE_MOORECHIP_NINTENDO

const val KEYCODE_BUTTON_A = 96
const val KEYCODE_BUTTON_B = 97
const val KEYCODE_BUTTON_X = 99
const val KEYCODE_BUTTON_Y = 100
const val KEYCODE_BUTTON_L1 = 102
const val KEYCODE_BUTTON_R1 = 103
const val KEYCODE_BUTTON_L2 = 104
const val KEYCODE_BUTTON_R2 = 105
const val KEYCODE_BUTTON_START = 108
const val KEYCODE_BUTTON_SELECT = 109

private const val NINTENDO_GLYPH_MODE = "nintendo"

/** Live Android gamepad hardware descriptor and analog trigger axis capabilities. */
data class GamepadDeviceInfo(
    val name: String,
    val descriptor: String,
    val vendorId: Int,
    val productId: Int,
    val controllerNumber: Int,
    val hasLTriggerAxis: Boolean,
    val hasRTriggerAxis: Boolean,
    val hasBrakeAxis: Boolean,
    val hasGasAxis: Boolean,
    val hasHatAxes: Boolean = false,
)

/** Non-private physical display metadata for single- and dual-screen layout configuration. */
data class DisplayProfile(
    val displayId: Int,
    val widthPx: Int,
    val heightPx: Int,
    val densityDpi: Int,
    val isPrimary: Boolean,
)

/** Android `KeyEvent` keycodes emitted by the four physical diamond face buttons. */
data class FaceButtonKeyCodes(
    val south: Int,
    val east: Int,
    val west: Int,
    val north: Int,
)

/**
 * Combined hardware, controller, display, and SoC snapshot consumed by
 * [EmulatorConfigurator] implementations at post-install time.
 */
data class DeviceProfile(
    val capabilities: Set<String>,
    val controllerLayout: ControllerLayoutSnapshot,
    val activeGamepad: GamepadDeviceInfo?,
    val displays: List<DisplayProfile>,
    val socModel: String?,
    val gpuVendor: String?,
    val gpuRenderer: String?,
    val manufacturer: String,
    val model: String,
    val board: String,
) {
    val isAynThor: Boolean
        get() = CAPABILITY_AYN_THOR in capabilities

    val isRetroidPocket: Boolean
        get() = CAPABILITY_RETROID_POCKET in capabilities

    val isDualScreen: Boolean
        get() = CAPABILITY_DUAL_SCREEN in capabilities || displays.size >= 2

    val isNintendoLayout: Boolean
        get() =
            controllerLayout.source == SOURCE_MOORECHIP_NINTENDO ||
                controllerLayout.glyphMode.equals(NINTENDO_GLYPH_MODE, ignoreCase = true)

    val secondaryDisplay: DisplayProfile?
        get() = displays.firstOrNull { !it.isPrimary }

    val faceButtons: FaceButtonKeyCodes
        get() =
            if (isNintendoLayout) {
                FaceButtonKeyCodes(
                    south = KEYCODE_BUTTON_B,
                    east = KEYCODE_BUTTON_A,
                    west = KEYCODE_BUTTON_Y,
                    north = KEYCODE_BUTTON_X,
                )
            } else {
                FaceButtonKeyCodes(
                    south = KEYCODE_BUTTON_A,
                    east = KEYCODE_BUTTON_B,
                    west = KEYCODE_BUTTON_X,
                    north = KEYCODE_BUTTON_Y,
                )
            }

    companion object {
        /** Captures a live [DeviceProfile] from Android system services. */
        fun capture(
            context: Context,
            controllerLayout: ControllerLayoutSnapshot,
            preferredGamepadDeviceId: Int? = null,
        ): DeviceProfile {
            val capabilities = DeviceCapabilities.detect(context).toSet()
            val activeGamepad = captureActiveGamepad(context, preferredGamepadDeviceId)
            val displays = captureNonPrivateDisplays(context)
            val socModel = readSocModel()
            return DeviceProfile(
                capabilities = capabilities,
                controllerLayout = controllerLayout,
                activeGamepad = activeGamepad,
                displays = displays,
                socModel = socModel,
                gpuVendor = null,
                gpuRenderer = null,
                manufacturer = Build.MANUFACTURER.orEmpty(),
                model = Build.MODEL.orEmpty(),
                board = Build.BOARD.orEmpty(),
            )
        }
    }
}

private fun captureActiveGamepad(
    context: Context,
    preferredGamepadDeviceId: Int?,
): GamepadDeviceInfo? {
    val inputManager = context.getSystemService(Context.INPUT_SERVICE) as? InputManager ?: return null
    val candidates = mutableListOf<InputDevice>()
    for (deviceId in inputManager.inputDeviceIds) {
        val device = inputManager.getInputDevice(deviceId) ?: continue
        if (!isControllerInputDevice(device)) {
            continue
        }
        if (device.vendorId == MOORECHIP_VENDOR_ID &&
            device.name.equals(MOORECHIP_NONE_CONTROLLER_NAME, ignoreCase = true)
        ) {
            continue
        }
        candidates.add(device)
    }
    if (candidates.isEmpty()) {
        return null
    }

    val selected =
        preferredGamepadDeviceId?.let { id -> candidates.firstOrNull { it.id == id } }
            ?: candidates.firstOrNull { it.vendorId == MOORECHIP_VENDOR_ID }
            ?: candidates.first()

    val axes = selected.motionRanges.map { it.axis }.toSet()
    return GamepadDeviceInfo(
        name = selected.name.orEmpty(),
        descriptor = selected.descriptor.orEmpty(),
        vendorId = selected.vendorId,
        productId = selected.productId,
        controllerNumber = selected.controllerNumber,
        hasLTriggerAxis = MotionEvent.AXIS_LTRIGGER in axes,
        hasRTriggerAxis = MotionEvent.AXIS_RTRIGGER in axes,
        hasBrakeAxis = MotionEvent.AXIS_BRAKE in axes,
        hasGasAxis = MotionEvent.AXIS_GAS in axes,
        hasHatAxes = MotionEvent.AXIS_HAT_X in axes && MotionEvent.AXIS_HAT_Y in axes,
    )
}

private fun isControllerInputDevice(device: InputDevice): Boolean {
    if (device.isVirtual) {
        return false
    }
    val sources = device.sources
    val isGamepad = (sources and InputDevice.SOURCE_GAMEPAD) == InputDevice.SOURCE_GAMEPAD
    val isJoystick = (sources and InputDevice.SOURCE_JOYSTICK) == InputDevice.SOURCE_JOYSTICK
    return isGamepad || isJoystick
}

private fun captureNonPrivateDisplays(context: Context): List<DisplayProfile> {
    val displayManager =
        context.getSystemService(Context.DISPLAY_SERVICE) as? DisplayManager ?: return emptyList()
    val fallbackDensityDpi = context.resources.displayMetrics.densityDpi

    return displayManager.displays
        .asSequence()
        .filter { display -> (display.flags and Display.FLAG_PRIVATE) == 0 }
        .map { display -> buildDisplayProfile(context, display, fallbackDensityDpi) }
        .sortedWith(
            compareByDescending<DisplayProfile> { it.isPrimary }
                .thenBy { it.displayId },
        )
        .toList()
}

private fun buildDisplayProfile(
    context: Context,
    display: Display,
    fallbackDensityDpi: Int,
): DisplayProfile {
    val mode = runCatching { display.mode }.getOrNull()
    val widthPx: Int
    val heightPx: Int
    if (mode != null && mode.physicalWidth > 0 && mode.physicalHeight > 0) {
        widthPx = mode.physicalWidth
        heightPx = mode.physicalHeight
    } else {
        val point = Point()
        @Suppress("DEPRECATION")
        runCatching { display.getRealSize(point) }
        widthPx = point.x
        heightPx = point.y
    }

    val densityDpi =
        runCatching {
            val metrics = DisplayMetrics()
            @Suppress("DEPRECATION")
            display.getRealMetrics(metrics)
            metrics.densityDpi.takeIf { it > 0 }
        }.getOrNull()
            ?: runCatching {
                context.createDisplayContext(display).resources.displayMetrics.densityDpi
                    .takeIf { it > 0 }
            }.getOrNull()
            ?: fallbackDensityDpi

    return DisplayProfile(
        displayId = display.displayId,
        widthPx = widthPx,
        heightPx = heightPx,
        densityDpi = densityDpi,
        isPrimary = display.displayId == Display.DEFAULT_DISPLAY,
    )
}

private fun readSocModel(): String? {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) {
        return null
    }
    return Build.SOC_MODEL
        .trim()
        .takeIf { it.isNotEmpty() && !it.equals(Build.UNKNOWN, ignoreCase = true) }
}
