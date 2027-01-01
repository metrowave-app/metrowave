package com.metrolist.desktop.auth

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class BrowserSignInTest {
    @Test
    fun cookieHeaderOnlyCarriesCookiesForTheHost() {
        val cookies =
            listOf(
                BrowserCookie("shared", "1", ".spotify.com"),
                BrowserCookie("host", "2", "open.spotify.com"),
                BrowserCookie("sibling", "3", "accounts.spotify.com"),
                BrowserCookie("lookalike", "4", ".notspotify.com"),
            )

        assertEquals("shared=1; host=2", cookies.headerFor("https://open.spotify.com/"))
    }

    @Test
    fun macHttpsHandlerIsReadFromItsOwnEntry() {
        val handlers =
            """
            (
                    {
                    LSHandlerRoleAll = "com.apple.mail";
                    LSHandlerURLScheme = mailto;
                },
                    {
                    LSHandlerPreferredVersions =         {
                        LSHandlerRoleAll = "-";
                    };
                    LSHandlerRoleAll = "org.mozilla.firefox";
                    LSHandlerURLScheme = https;
                }
            )
            """.trimIndent()

        assertEquals("org.mozilla.firefox", parseMacHttpsHandler(handlers))
        assertNull(parseMacHttpsHandler("()"))
    }
}
