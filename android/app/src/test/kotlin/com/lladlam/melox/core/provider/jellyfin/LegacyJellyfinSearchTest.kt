package com.lladlam.melox.core.provider.jellyfin

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Assert.assertSame
import org.junit.Test

class LegacyJellyfinSearchTest {
    @Test fun matchesOnlyTheSameServerPathAndAccount() {
        val session = JellyfinSession("http://192.168.1.42:8096/media/", "fixture", "user1")
        assertTrue(LegacyJellyfinSearch.sameLibrary(session, "user1", "http://192.168.1.42:8096/media"))
        assertFalse(LegacyJellyfinSearch.sameLibrary(session, "user2", session.baseUrl))
        assertFalse(LegacyJellyfinSearch.sameLibrary(session, "user1", "http://192.168.1.42:8096/other"))
        assertFalse(LegacyJellyfinSearch.sameLibrary(session, "user1", "http://192.168.1.43:8096/media"))
        assertFalse(LegacyJellyfinSearch.sameLibrary(session.copy(accessToken = ""), "user1", session.baseUrl))
    }

    @Test fun playlistDetailKeepsTheOriginalPageOffset() {
        assertEquals(listOf(5, 6) to 100, LegacyJellyfinSearch.detailWindow(3, 200))
        assertEquals(listOf(2) to 80, LegacyJellyfinSearch.detailWindow(2, 80))
        assertEquals(listOf(4, 5, 6) to 35, LegacyJellyfinSearch.detailWindow(2, 105))
        assertThrows(IllegalArgumentException::class.java) { LegacyJellyfinSearch.detailWindow(2, 107) }
    }

    @Test fun fallsBackOnlyBeforeDispatch() = runBlocking {
        var attempts = 0
        val send: suspend () -> Unit = { attempts++ }
        assertFalse(LegacyJellyfinSearch.dispatchWrite({ false }, send))
        assertFalse(LegacyJellyfinSearch.dispatchWrite({ error("account unavailable") }, send))
        assertEquals(0, attempts)
        assertTrue(LegacyJellyfinSearch.dispatchWrite({ true }, send))
        assertEquals(1, attempts)
    }

    @Test fun propagatesUncertainWriteAndCancellation() {
        val failure = java.io.IOException("response lost")
        val cancellation = CancellationException()
        assertSame(failure, assertThrows(java.io.IOException::class.java) {
            runBlocking { LegacyJellyfinSearch.dispatchWrite({ true }) { throw failure } }
        })
        assertSame(cancellation, assertThrows(CancellationException::class.java) {
            runBlocking { LegacyJellyfinSearch.dispatchWrite({ throw cancellation }) { error("dispatched") } }
        })
    }
}
