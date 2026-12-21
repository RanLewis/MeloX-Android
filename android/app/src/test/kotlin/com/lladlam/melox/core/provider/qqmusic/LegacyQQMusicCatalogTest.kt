package com.lladlam.melox.core.provider.qqmusic

import com.lladlam.melox.core.music.model.MusicPage
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LegacyQQMusicCatalogTest {
    @Test fun unalignedWindowKeepsItemsBeyondTheRequestedPage() = runBlocking {
        val catalog = (0 until 98).toList()
        val calls = mutableListOf<Int>()
        val result = LegacyQQMusicCatalog.readPage(2, 35) { page, size ->
            assertEquals(20, size)
            calls += page
            MusicPage(catalog.drop((page - 1) * size).take(size), page, size, catalog.size.toLong())
        }
        assertEquals(listOf(2, 3, 4), calls)
        assertEquals(catalog.subList(35, 70), result.items)
        assertTrue(result.hasMore)
    }

    @Test fun finalUpstreamPageMayHaveExtraItemsBeyondTheRequestedWindow() = runBlocking {
        val catalog = (0 until 38).toList()
        suspend fun fetch(page: Int, size: Int) =
            MusicPage(catalog.drop((page - 1) * size).take(size), page, size, catalog.size.toLong())
        assertTrue(LegacyQQMusicCatalog.readPage(1, 35, ::fetch).hasMore)
        val last = LegacyQQMusicCatalog.readPage(2, 35, ::fetch)
        assertEquals(listOf(35, 36, 37), last.items)
        assertFalse(last.hasMore)
    }
}
