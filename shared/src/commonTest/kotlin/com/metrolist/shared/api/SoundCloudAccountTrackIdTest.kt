package com.metrolist.shared.api

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class SoundCloudAccountTrackIdTest {
    @Test
    fun requiresConsistentTrackIdentifiers() {
        fun id(raw: String) = soundCloudAccountTrackId(Json.parseToJsonElement(raw).jsonObject)
        assertEquals("17", id("""{"id":17,"urn":"soundcloud:tracks:17"}"""))
        assertNull(id("""{"id":17,"urn":"soundcloud:tracks:18"}"""))
        assertNull(id("""{"kind":"playlist","id":17}"""))
        assertNull(id("""{"urn":"soundcloud:tracks:17/other"}"""))
    }
}
