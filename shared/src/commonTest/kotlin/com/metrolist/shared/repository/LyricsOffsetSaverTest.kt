package com.metrolist.shared.repository

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals

@OptIn(ExperimentalCoroutinesApi::class)
class LyricsOffsetSaverTest {
    @Test
    fun keepsEditsForTwoTracksMadeWithinOneDebounceWindow() =
        runTest {
            val writes = mutableListOf<Pair<String, Int>>()
            val saver = LyricsOffsetSaver(this) { mediaId, offsetMs -> writes += mediaId to offsetMs }

            saver.schedule("first-track", 350)
            runCurrent()
            advanceTimeBy(40)
            saver.schedule("second-track", -200)
            runCurrent()
            advanceUntilIdle()

            assertEquals(listOf("first-track" to 350, "second-track" to -200), writes)
        }

    @Test
    fun writesOnlyTheLastEditOfEachTrackWithoutResettingTheOtherTimer() =
        runTest {
            val writes = mutableListOf<Pair<String, Int>>()
            val saver = LyricsOffsetSaver(this) { mediaId, offsetMs -> writes += mediaId to offsetMs }

            saver.schedule("audio", 50)
            runCurrent()
            advanceTimeBy(30)
            saver.schedule("video", 500)
            runCurrent()
            advanceTimeBy(50)
            saver.schedule("audio", 100)
            runCurrent()
            advanceTimeBy(101)

            assertEquals(listOf("video" to 500), writes)

            advanceUntilIdle()
            assertEquals(listOf("video" to 500, "audio" to 100), writes)
        }

    @Test
    fun returnsAnUnsavedResetOnlyForTheEditedTrack() =
        runTest {
            val storage = mutableMapOf("audio" to 350, "video" to -100)
            val saver = LyricsOffsetSaver(this) { mediaId, offsetMs -> storage[mediaId] = offsetMs }
            val load: suspend (String) -> Int = { storage.getValue(it) }

            saver.schedule("audio", 0)

            assertEquals(350, storage.getValue("audio"))
            assertEquals(0, saver.read("audio", load))
            assertEquals(-100, saver.read("video", load))

            advanceUntilIdle()
            storage["audio"] = 150
            assertEquals(150, saver.read("audio", load))
        }
}
