package com.lladlam.melox.core.network

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Test

class NeteaseFavoriteSessionTest {
    @Test fun queuedWritesMatchOnlyTheOriginalAuthenticationToken() {
        val original = NeteaseFavoriteSync.sessionKey("MUSIC_U=first; __csrf=old")
        assertEquals(original, NeteaseFavoriteSync.sessionKey("__csrf=new; MUSIC_U=first"))
        assertNotEquals(original, NeteaseFavoriteSync.sessionKey("MUSIC_U=second"))
        assertNull(NeteaseFavoriteSync.sessionKey("__csrf=old"))
        assertNull(NeteaseFavoriteSync.sessionKey("MUSIC_U="))
    }
}
