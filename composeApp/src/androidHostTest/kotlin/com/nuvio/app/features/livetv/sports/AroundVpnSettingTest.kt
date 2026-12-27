package com.nuvio.app.features.livetv.sports

import android.content.Context
import com.nuvio.vpn.android.AroundVpnSetting
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class AroundVpnSettingTest {
    @Test
    fun `the option is off until turned on, also for someone updating`() {
        val saved = RuntimeEnvironment.getApplication().getSharedPreferences("around_test", Context.MODE_PRIVATE)
        saved.edit().clear().commit()
        assertFalse(AroundVpnSetting.isOn(null, 1))
        assertFalse(AroundVpnSetting.isOn(saved, 1))
        saved.edit().putBoolean("never_1", false).commit()
        assertFalse(AroundVpnSetting.isOn(saved, 1))
        saved.edit().putBoolean("on_1", true).commit()
        assertTrue(AroundVpnSetting.isOn(saved, 1))
        assertFalse(AroundVpnSetting.isOn(saved, 2))
        assertFalse(AroundVpnSetting.isOn(saved, 0))
    }
}
