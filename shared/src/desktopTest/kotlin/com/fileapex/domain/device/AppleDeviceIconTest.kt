package com.fileapex.domain.device

import com.fileapex.presentation.DeviceHardwareProfile
import com.fileapex.presentation.DeviceIconKind
import com.fileapex.presentation.DeviceIconProfile
import com.fileapex.presentation.resolveDeviceIconKind
import com.fileapex.presentation.resolveFluxDrawable
import com.fileapex.presentation.resolveFreestyleDrawable
import fileapex.shared.generated.resources.Res
import fileapex.shared.generated.resources.dev_flux_laptop
import fileapex.shared.generated.resources.dev_flux_slab
import fileapex.shared.generated.resources.dev_flux_tablet
import fileapex.shared.generated.resources.dev_fs_generic
import fileapex.shared.generated.resources.dev_fs_macbook
import org.junit.Assert.assertEquals
import org.junit.Test

class AppleDeviceIconTest {

    private fun apple(name: String, os: String, model: String) =
        DeviceIconProfile(deviceName = name, hardware = DeviceHardwareProfile(os = os, platform = "iOS", deviceMake = "Apple", deviceModel = model))

    @Test
    fun `an iPhone is a phone in every icon pack, whatever its owner calls it`() {
        listOf(apple("My iPhone", "ios", "iPhone18,2"), apple("Studio", "ios", "iPhone18,2")).forEach {
            assertEquals(DeviceIconKind.IPhone, resolveDeviceIconKind(it))
            assertEquals(Res.drawable.dev_flux_slab, resolveFluxDrawable(it))
            assertEquals(Res.drawable.dev_fs_generic, resolveFreestyleDrawable(it))
        }
    }

    @Test
    fun `an iPad is a tablet in every icon pack, whatever its owner calls it`() {
        listOf(apple("My iPad", "ios", "iPad17,3"), apple("Kitchen", "ipados", "iPad17,3")).forEach {
            assertEquals(DeviceIconKind.IPad, resolveDeviceIconKind(it))
            assertEquals(Res.drawable.dev_flux_tablet, resolveFluxDrawable(it))
            assertEquals(Res.drawable.dev_flux_tablet, resolveFreestyleDrawable(it))
        }
    }

    @Test
    fun `a Mac stays a Mac even when its name mentions an iPhone`() {
        val mac = DeviceIconProfile(deviceName = "iPhone backup Mac", hardware = DeviceHardwareProfile(os = "macos", platform = "Desktop", deviceMake = "Apple", deviceModel = "Mac16,1"))
        assertEquals(DeviceIconKind.MacDesktop, resolveDeviceIconKind(mac))
        assertEquals(Res.drawable.dev_flux_laptop, resolveFluxDrawable(mac))
        assertEquals(Res.drawable.dev_fs_macbook, resolveFreestyleDrawable(mac))
    }
}
