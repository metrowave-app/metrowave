package com.metrolist.shared.api

import com.metrolist.innertubex.InnerTube
import com.metrolist.shared.db.getDesktopDatabaseBuilder
import com.metrolist.shared.model.SongItem
import com.metrolist.shared.playlist.addSongsToLocalPlaylist
import com.metrolist.shared.playlist.createStoredPlaylist
import com.metrolist.shared.settings.Settings
import com.metrolist.shared.state.setSongInLibrary
import com.metrolist.shared.utils.ShareUrls
import com.metrolist.shared.viewmodels.LibraryViewModel
import com.russhwolf.settings.MapSettings
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Clock

class SoundCloudLibraryTest {
    @Test
    fun libraryRefreshKeepsLocalTracksAndPlaylistsWithoutYouTubeRequests() =
        runTest {
            Settings.replaceSharedForTest(Settings(MapSettings()))
            val path = Files.createTempFile("soundcloud-library", ".db")
            Files.delete(path)
            val database = getDesktopDatabaseBuilder(path.toFile()).build()
            val engine = MockEngine { error("The SoundCloud Library must not contact YouTube") }
            val client = HttpClient(engine)
            val job = Job()
            try {
                val tube = InnerTube(client).apply { cookie = "SAPISID=old-session" }
                val repository = YouTubeRepository(tube, databaseProvider = { database }, soundCloud = SoundCloudCatalog)
                val id = assertNotNull(soundCloudId(SoundCloudKind.TRACK, "https://soundcloud.com/artist/track"))
                val song = SongItem(id, "Track", null, emptyList(), null)
                val playlistId = createStoredPlaylist(database, repository, "Saved tracks").getOrThrow()
                database.setSongInLibrary(song, true, Clock.System.now().toLocalDateTime(TimeZone.UTC))
                assertEquals(1, addSongsToLocalPlaylist(database, playlistId, listOf(song)).addedCount)

                val model = LibraryViewModel(CoroutineScope(coroutineContext + job), database, repository = repository)
                model.setActive(true)
                model.refresh()
                val library =
                    model.uiState.first { state ->
                        !state.isLoading && !state.isRefreshing && state.items.any { it.id == id } &&
                            state.items.any { it.id == playlistId }
                    }

                assertFalse(library.error)
                assertFalse(repository.canManagePlaylists())
                assertTrue(repository.getCompleteLibraryItemsResult().complete)
                assertTrue(engine.requestHistory.isEmpty())
                assertIs<SongItem>(library.items.first { it.id == id })
                assertEquals(
                    listOf(id),
                    database
                        .dao()
                        .playlistSongs(playlistId)
                        .first()
                        .map { it.song.song.id },
                )
            } finally {
                job.cancelAndJoin()
                database.close()
                client.close()
                Files.deleteIfExists(path)
                Settings.replaceSharedForTest(null)
            }
        }

    @Test
    fun soundCloudIdsKeepSourceLinksAndRejectOtherHosts() {
        val id =
            assertNotNull(
                soundCloudId(SoundCloudKind.TRACK, "https://soundcloud.com/artist/track/?utm_source=share"),
            )
        assertEquals("https://soundcloud.com/artist/track", ShareUrls.song(id))
        assertNull(soundCloudUrl(id, SoundCloudKind.ARTIST))
        assertNull(soundCloudId(SoundCloudKind.TRACK, "https://soundcloud.com.example/artist/track"))
        assertNull(soundCloudUrl("sc-track-!"))
    }
}
