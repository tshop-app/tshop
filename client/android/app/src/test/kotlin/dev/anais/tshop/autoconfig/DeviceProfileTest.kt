package dev.anais.tshop.autoconfig

import dev.anais.tshop.CAPABILITY_AYN_THOR
import dev.anais.tshop.CAPABILITY_DUAL_SCREEN
import dev.anais.tshop.CAPABILITY_HIGH_RAM
import dev.anais.tshop.CAPABILITY_RETROID_POCKET
import dev.anais.tshop.ControllerLayoutSnapshot
import dev.anais.tshop.GLYPH_MODE_DIRECT
import dev.anais.tshop.GLYPH_MODE_SWAPPED
import dev.anais.tshop.MOORECHIP_ODIN_PRODUCT_ID
import dev.anais.tshop.MOORECHIP_VENDOR_ID
import dev.anais.tshop.MOORECHIP_XBOX_PRODUCT_ID
import dev.anais.tshop.SOURCE_DEFAULT
import dev.anais.tshop.SOURCE_MOORECHIP_NINTENDO
import dev.anais.tshop.SOURCE_MOORECHIP_XBOX
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DeviceProfileTest {
    @Test
    fun aynThorOdinNintendoLayoutResolvesNintendoFaceButtonsAndDualScreen() {
        val topDisplay = DisplayProfile(
            displayId = 0,
            widthPx = 1920,
            heightPx = 1080,
            densityDpi = 420,
            isPrimary = true,
        )
        val bottomDisplay = DisplayProfile(
            displayId = 2,
            widthPx = 1280,
            heightPx = 720,
            densityDpi = 320,
            isPrimary = false,
        )
        val profile = DeviceProfile(
            capabilities = setOf(CAPABILITY_AYN_THOR, CAPABILITY_DUAL_SCREEN, CAPABILITY_HIGH_RAM),
            controllerLayout = ControllerLayoutSnapshot(
                glyphMode = GLYPH_MODE_DIRECT,
                source = SOURCE_MOORECHIP_NINTENDO,
                builtInDisconnected = false,
                hasAttachedController = true,
                requiresController = false,
            ),
            activeGamepad = GamepadDeviceInfo(
                name = "Odin Controller",
                descriptor = "moorechip-odin",
                vendorId = MOORECHIP_VENDOR_ID,
                productId = MOORECHIP_ODIN_PRODUCT_ID,
                controllerNumber = 1,
                hasLTriggerAxis = false,
                hasRTriggerAxis = false,
                hasBrakeAxis = true,
                hasGasAxis = true,
            ),
            displays = listOf(topDisplay, bottomDisplay),
            socModel = "SM8550",
            gpuVendor = "Qualcomm",
            gpuRenderer = "Adreno 740",
            manufacturer = "AYN",
            model = "AYN Thor",
            board = "kalama",
        )

        assertTrue(profile.isAynThor)
        assertFalse(profile.isRetroidPocket)
        assertTrue(profile.isDualScreen)
        assertTrue(profile.isNintendoLayout)
        assertEquals(bottomDisplay, profile.secondaryDisplay)
        assertEquals(
            FaceButtonKeyCodes(
                south = KEYCODE_BUTTON_B,
                east = KEYCODE_BUTTON_A,
                west = KEYCODE_BUTTON_Y,
                north = KEYCODE_BUTTON_X,
            ),
            profile.faceButtons,
        )
    }

    @Test
    fun aynThorXboxLayoutUsesStandardXboxFaceButtons() {
        val profile = DeviceProfile(
            capabilities = setOf(CAPABILITY_AYN_THOR, CAPABILITY_DUAL_SCREEN),
            controllerLayout = ControllerLayoutSnapshot(
                glyphMode = GLYPH_MODE_SWAPPED,
                source = SOURCE_MOORECHIP_XBOX,
                builtInDisconnected = false,
                hasAttachedController = true,
                requiresController = false,
            ),
            activeGamepad = GamepadDeviceInfo(
                name = "Xbox Wireless Controller",
                descriptor = "moorechip-xbox",
                vendorId = MOORECHIP_VENDOR_ID,
                productId = MOORECHIP_XBOX_PRODUCT_ID,
                controllerNumber = 1,
                hasLTriggerAxis = true,
                hasRTriggerAxis = true,
                hasBrakeAxis = true,
                hasGasAxis = true,
            ),
            displays = listOf(
                DisplayProfile(0, 1920, 1080, 420, true),
                DisplayProfile(2, 1280, 720, 320, false),
            ),
            socModel = "SM8550",
            gpuVendor = null,
            gpuRenderer = null,
            manufacturer = "AYN",
            model = "AYN Thor",
            board = "kalama",
        )

        assertFalse(profile.isNintendoLayout)
        assertEquals(
            FaceButtonKeyCodes(
                south = KEYCODE_BUTTON_A,
                east = KEYCODE_BUTTON_B,
                west = KEYCODE_BUTTON_X,
                north = KEYCODE_BUTTON_Y,
            ),
            profile.faceButtons,
        )
    }

    @Test
    fun explicitNintendoGlyphModeAndGenericRetroidProfilesWork() {
        val syntheticNintendo = DeviceProfile(
            capabilities = setOf(CAPABILITY_RETROID_POCKET),
            controllerLayout = ControllerLayoutSnapshot(
                glyphMode = "nintendo",
                source = SOURCE_DEFAULT,
                builtInDisconnected = false,
                hasAttachedController = true,
                requiresController = false,
            ),
            activeGamepad = null,
            displays = listOf(DisplayProfile(0, 1920, 1080, 400, true)),
            socModel = null,
            gpuVendor = null,
            gpuRenderer = null,
            manufacturer = "Moorechip",
            model = "Retroid Pocket 5",
            board = "kona",
        )
        assertFalse(syntheticNintendo.isAynThor)
        assertTrue(syntheticNintendo.isRetroidPocket)
        assertFalse(syntheticNintendo.isDualScreen)
        assertNull(syntheticNintendo.secondaryDisplay)
        assertTrue(syntheticNintendo.isNintendoLayout)
        assertEquals(KEYCODE_BUTTON_B, syntheticNintendo.faceButtons.south)
        assertEquals(KEYCODE_BUTTON_A, syntheticNintendo.faceButtons.east)
        assertEquals(KEYCODE_BUTTON_Y, syntheticNintendo.faceButtons.west)
        assertEquals(KEYCODE_BUTTON_X, syntheticNintendo.faceButtons.north)

        // Two displays imply dual-screen even without explicit capability tag.
        val multiDisplay = syntheticNintendo.copy(
            capabilities = emptySet(),
            displays = listOf(
                DisplayProfile(0, 1920, 1080, 400, true),
                DisplayProfile(1, 1280, 720, 320, false),
            ),
        )
        assertTrue(multiDisplay.isDualScreen)
        assertEquals(1, multiDisplay.secondaryDisplay?.displayId)
    }
}
