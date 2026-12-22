package com.metrolist.android.playback

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

class OfflinePlaybackPolicyTest {
    @Test
    fun cachedAudioIsUsedWithoutResolvingTheNetwork() =
        runBlocking {
            var videoLoaderCalled = false

            assertEquals("cached", cachedAudioResource(wantVideo = false) { "cached" })
            assertNull(cachedAudioResource(wantVideo = true) { videoLoaderCalled = true })
            assertFalse(videoLoaderCalled)
            assertEquals(
                "cached-after-video-failure",
                cachedAudioResource(wantVideo = true, videoResolutionFailed = true) { "cached-after-video-failure" },
            )
        }

    @Test
    fun offlineCatalogTrackWithoutAFileDoesNotUseTheOrdinaryResolver() =
        runBlocking {
            var lookups = 0
            val result =
                offlineQueueSource<String>(connected = false, isLocal = false) {
                    lookups++
                    null
                }
            assertEquals(OfflineQueueSource.NotStored, result)
            assertEquals(1, lookups)
        }

    @Test
    fun onlineAndLocalTracksKeepTheirExistingResolutionPath() =
        runBlocking {
            assertEquals(
                OfflineQueueSource.ResolveNormally,
                offlineQueueSource<String>(connected = true, isLocal = false) { error("Do not probe the offline cache") },
            )
            assertEquals(
                OfflineQueueSource.ResolveNormally,
                offlineQueueSource<String>(connected = false, isLocal = true) { error("Resolve the local URI normally") },
            )
        }
}
