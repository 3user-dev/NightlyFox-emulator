package com.nightlyfox.ps5

import android.view.InputDevice

/** Physical game controllers currently attached (USB or Bluetooth), with DualSense / DualShock recognition. */
object GamepadInfo {
    private const val SONY_VENDOR_ID = 0x054C
    private val DUALSENSE_PRODUCT_IDS = setOf(0x0CE6, 0x0DF2) // DualSense, DualSense Edge
    private val DUALSHOCK4_PRODUCT_IDS = setOf(0x05C4, 0x09CC, 0x0BA0)

    enum class Family { DUALSENSE, DUALSHOCK4, XBOX, OTHER }

    data class Pad(val name: String, val family: Family)

    fun family(vendorId: Int, productId: Int, name: String): Family = when {
        vendorId == SONY_VENDOR_ID && productId in DUALSENSE_PRODUCT_IDS -> Family.DUALSENSE
        vendorId == SONY_VENDOR_ID && productId in DUALSHOCK4_PRODUCT_IDS -> Family.DUALSHOCK4
        name.contains("dualsense", ignoreCase = true) -> Family.DUALSENSE
        name.contains("dualshock", ignoreCase = true) || name.contains("wireless controller", ignoreCase = true) &&
            vendorId == SONY_VENDOR_ID -> Family.DUALSHOCK4
        name.contains("xbox", ignoreCase = true) -> Family.XBOX
        else -> Family.OTHER
    }

    fun connected(): List<Pad> = InputDevice.getDeviceIds().toList().mapNotNull { id ->
        val device = InputDevice.getDevice(id) ?: return@mapNotNull null
        val isPad = !device.isVirtual &&
            (device.sources and InputDevice.SOURCE_GAMEPAD == InputDevice.SOURCE_GAMEPAD ||
                device.sources and InputDevice.SOURCE_JOYSTICK == InputDevice.SOURCE_JOYSTICK)
        if (!isPad) null else Pad(device.name, family(device.vendorId, device.productId, device.name))
    }
}
