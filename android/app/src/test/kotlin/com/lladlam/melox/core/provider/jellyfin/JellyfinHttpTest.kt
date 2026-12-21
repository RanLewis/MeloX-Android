package com.lladlam.melox.core.provider.jellyfin

import com.lladlam.melox.core.music.model.MusicAlbumSummary
import com.lladlam.melox.core.music.model.MusicPlaylistSummary
import com.lladlam.melox.core.music.model.MusicResourceId
import com.lladlam.melox.core.music.model.MusicSource
import com.lladlam.melox.core.music.model.MusicTrack
import com.lladlam.melox.core.music.provider.loadAllAlbumTracks
import com.lladlam.melox.core.music.provider.loadAllPlaylistTracks
import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.runBlocking
import java.net.InetAddress
import java.net.InetSocketAddress
import java.util.Collections
import okhttp3.Dns
import okhttp3.OkHttpClient
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.*
import org.junit.Test

class JellyfinHttpTest {
    @Test
    fun authorizedHttpLoginAndSubsequentSessionRequestsUseOriginalHost() {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        val requests = Collections.synchronizedList(mutableListOf<Triple<String, String?, String?>>())
        server.createContext("/") { exchange ->
            requests.add(Triple(exchange.requestURI.path, exchange.requestHeaders.getFirst("Host"), exchange.requestHeaders.getFirst("X-Emby-Token")))
            exchange.requestBody.readBytes()
            val body = when (exchange.requestURI.path) {
                "/Users/AuthenticateByName" -> """{"User":{"Id":"user","Name":"test"},"AccessToken":"token"}"""
                "/System/Info/Public" -> """{"Id":"server","ServerName":"Jellyfin"}"""
                else -> """{"Items":[]}"""
            }.toByteArray()
            exchange.sendResponseHeaders(200, body.size.toLong())
            exchange.responseBody.use { it.write(body) }
        }
        server.start()
        try {
            val base = OkHttpClient.Builder().dns(Dns { listOf(InetAddress.getByName("127.0.0.1")) }).build()
            val url = "http://jellyfin.test:${server.address.port}"
            val session = JellyfinApiClient(base, trustUserServer = true).authenticate(url, "test", "password")
            assertTrue(session.trustUserServer)
            JellyfinApiClient(base).get(session, "/Users/user/Items")
            assertEquals(3, requests.size)
            assertTrue(requests.all { it.second == "jellyfin.test:${server.address.port}" })
            assertEquals("token", requests.last().third)
            assertTrue(runCatching { JellyfinApiClient(base).authenticate(url, "test", "password") }.isFailure)
        } finally {
            server.stop(0)
        }
    }

    @Test
    fun rollbackEditsUseMemberIdsWhenTheSameTrackOccursTwice() = runBlocking {
        val calls = mutableListOf<String>()
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            val request = chain.request()
            synchronized(calls) { calls += "${request.method} ${request.url.encodedPath} ${request.url.query.orEmpty()}" }
            val body = if (request.method == "GET") {
                """{"Items":[{"Id":"audio","Name":"Track","PlaylistItemId":"first"},{"Id":"audio","Name":"Track","PlaylistItemId":"second"}]}"""
            } else "{}"
            okhttp3.Response.Builder().request(request).protocol(okhttp3.Protocol.HTTP_1_1)
                .code(200).message("OK").body(body.toResponseBody()).build()
        }.build()
        val session = JellyfinSession("https://jellyfin.test", "fixture", "user")
        val provider = JellyfinProvider({ session }, client)
        val playlist = MusicPlaylistSummary(MusicResourceId(MusicSource.Jellyfin, "playlist"), "Playlist")
        val detail = provider.playlistDetail(playlist, 1, 100)
        assertEquals(listOf("first", "second"), detail.memberIds)
        assertEquals(detail.tracks[0].id, detail.tracks[1].id)
        provider.movePlaylistMember(playlist, "second", "first", before = true)
        provider.removePlaylistMember(playlist, "second")
        assertEquals(listOf(
            "POST /Playlists/playlist/Items/second/Move/0 ",
            "DELETE /Playlists/playlist/Items EntryIds=second&UserId=user",
        ), calls.filterNot { it.startsWith("GET ") })
    }

    @Test
    fun favoriteStateUsesTheSignedInUserAndRejectsMissingState() = runBlocking {
        var body = """{"UserData":{"IsFavorite":true}}"""
        val session = JellyfinSession("https://jellyfin.test", "fixture", "user")
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            val request = chain.request()
            assertEquals("/Users/user/Items/audio", request.url.encodedPath)
            assertEquals("fixture", request.header("X-Emby-Token"))
            okhttp3.Response.Builder().request(request).protocol(okhttp3.Protocol.HTTP_1_1)
                .code(200).message("OK").body(body.toResponseBody()).build()
        }.build()
        val provider = JellyfinProvider({ session }, client)
        val track = MusicTrack(MusicResourceId(MusicSource.Jellyfin, "audio"), "Track", emptyList())
        assertTrue(provider.isFavorite(track))
        body = """{"UserData":{"IsFavorite":false}}"""
        assertFalse(provider.isFavorite(track))
        body = "{}"
        assertTrue(runCatching { provider.isFavorite(track) }.exceptionOrNull() is IllegalStateException)
    }

    @Test
    fun legacyCollectionsContinueWithoutServerTotals() = runBlocking {
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            val request = chain.request()
            val start = requireNotNull(request.url.queryParameter("StartIndex")).toInt()
            val limit = requireNotNull(request.url.queryParameter("Limit")).toInt()
            val items = (start until minOf(start + limit, 101)).joinToString(",") { index ->
                """{"Id":"song-$index","PlaylistItemId":"member-$index"}"""
            }
            okhttp3.Response.Builder().request(request).protocol(okhttp3.Protocol.HTTP_1_1)
                .code(200).message("OK").body("""{"Items":[$items]}""".toResponseBody()).build()
        }.build()
        val provider = JellyfinProvider({ JellyfinSession("https://jellyfin.test", "fixture", "user") }, client)
        val playlist = MusicPlaylistSummary(MusicResourceId(MusicSource.Jellyfin, "playlist"), "Playlist")
        val detail = provider.loadAllPlaylistTracks(playlist, pageSize = 100)
        assertEquals(101, detail.tracks.size)
        assertEquals("member-100", detail.memberIds?.last())
        val album = MusicAlbumSummary(MusicResourceId(MusicSource.Jellyfin, "album"), "Album")
        assertEquals(101, provider.loadAllAlbumTracks(album).tracks.size)
    }

}
