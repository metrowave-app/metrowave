package com.metrolist.android.playback

import android.app.Application
import android.content.Intent
import android.view.KeyEvent
import androidx.media3.session.MediaNotification
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, application = Application::class, sdk = [33])
class PausedNotificationDismissalTest {
    @Test
    fun dismissalSavesBeforeStoppingTheService() =
        runTest {
            val events = mutableListOf<String>()
            val saved = CompletableDeferred<Unit>()
            assertTrue(
                handlePausedNotificationDismissal(dismissal(), this, { true }, {
                    events += "save"
                    saved.await()
                }, {
                    events += "stop service"
                }),
            )
            runCurrent()
            assertEquals(listOf("save"), events)
            saved.complete(Unit)
            runCurrent()
            assertEquals(listOf("save", "stop service"), events)
        }

    @Test
    fun demandReturningDuringTheCheckpointPreventsShutdown() =
        runTest {
            val saved = CompletableDeferred<Unit>()
            var canEnd = true
            var ended = false
            assertTrue(handlePausedNotificationDismissal(dismissal(), this, { canEnd }, { saved.await() }, { ended = true }))
            runCurrent()
            canEnd = false
            saved.complete(Unit)
            runCurrent()
            assertFalse(ended)
        }

    @Test
    fun regularStopAndIneligibleDismissalFallThroughToMedia3() =
        runTest {
            val stop =
                Intent(Intent.ACTION_MEDIA_BUTTON)
                    .putExtra(Intent.EXTRA_KEY_EVENT, KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_MEDIA_STOP))
            val unexpected: () -> Unit = { error("Unexpected notification dismissal") }
            assertFalse(handlePausedNotificationDismissal(stop, this, { true }, unexpected, unexpected))
            assertFalse(handlePausedNotificationDismissal(dismissal(), this, { false }, unexpected, unexpected))
        }

    private fun dismissal(): Intent = Intent(Intent.ACTION_MEDIA_BUTTON).putExtra(MediaNotification.NOTIFICATION_DISMISSED_EVENT_KEY, true)
}
