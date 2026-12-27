package com.nuvio.app.features.livetv.record

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import org.junit.Assert.assertNotEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** A notification category made in an earlier language takes the current one's name. */
@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [28], application = Application::class)
class RecordingChannelNameTest {
    @Test fun `an existing category is renamed`() {
        val context = RuntimeEnvironment.getApplication()
        val manager = context.getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(
            NotificationChannel(RecordingPlatform.CHANNEL_ID, "Name from another language", NotificationManager.IMPORTANCE_LOW)
        )
        // The object keeps the first context it was given; forget one left by an earlier test.
        RecordingPlatform::class.java.getDeclaredField("appContext").apply { isAccessible = true }.set(RecordingPlatform, null)

        RecordingPlatform.initialize(context)

        assertNotEquals("Name from another language", manager.getNotificationChannel(RecordingPlatform.CHANNEL_ID).name.toString())
    }
}
