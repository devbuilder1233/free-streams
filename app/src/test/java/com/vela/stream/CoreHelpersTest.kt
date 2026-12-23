package com.vela.stream

import com.vela.stream.download.HlsPlaylist
import com.vela.stream.parental.ParentalManager
import com.vela.stream.provider.cs.RepoManager
import com.vela.stream.subtitle.SubtitleManager
import com.vela.stream.update.UpdateManager
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CoreHelpersTest {

    @Test
    fun normalizeRepoUrlHandlesVariants() {
        assertEquals("https://example.com/repo.json", RepoManager.normalizeRepoUrl("example.com"))
        assertEquals("https://example.com/repo.json", RepoManager.normalizeRepoUrl("https://example.com/"))
        assertEquals("https://example.com/repo.json", RepoManager.normalizeRepoUrl("cloudstreamrepo://example.com"))
        assertEquals("https://example.com/custom.json", RepoManager.normalizeRepoUrl("https://example.com/custom.json"))
        assertNull(RepoManager.normalizeRepoUrl("   "))
    }

    @Test
    fun parsePluginsJsonReadsCs3Entries() {
        val txt = """[{"name":"TestExt","internalName":"test","version":3,"url":"https://x/test.cs3","fileHash":"sha256-abc","description":"Demo","authors":["A"],"tvTypes":["Movie"],"language":"en","fileSize":1234}]"""
        val list = RepoManager.parsePluginsJson(txt, "https://repo/repo.json", "Repo")
        assertEquals(1, list.size)
        val e = list.single()
        assertTrue(e.installable)
        assertEquals("test@https://repo/repo.json", e.id)
        assertEquals(3, e.version)
        assertEquals("sha256-abc", e.fileHash)
        assertEquals(listOf("A"), e.authors)
        assertEquals(1234L, e.fileSize)
        assertEquals("Repo", e.repoName)
    }

    @Test
    fun parsePluginsJsonMarksLegacyJarNotInstallable() {
        val txt = """[{"name":"Legacy","url":"https://x/legacy.jar","jarUrl":"https://x/legacy.jar"}]"""
        val e = RepoManager.parsePluginsJson(txt, "r", "R").single()
        assertFalse(e.installable)
    }

    @Test
    fun convertsSrtToVtt() {
        val srt = "1\n00:00:01,500 --> 00:00:04,000\nHello\nworld\n\n2\n00:00:05,250 --> 00:00:07,000\nBye\n"
        val vtt = SubtitleManager.convertSrtToVtt(srt)
        assertTrue(vtt.startsWith("WEBVTT"))
        assertTrue(vtt.contains("00:00:01.500 --> 00:00:04.000"))
        assertFalse(vtt.contains("00:00:01,500"))
        assertTrue(vtt.contains("Hello\nworld"))
        assertTrue(vtt.contains("00:00:05.250 --> 00:00:07.000"))
    }

    @Test
    fun hlsMasterPicksBestVariantUnderLimit() {
        val master = """
            #EXTM3U
            #EXT-X-MEDIA:TYPE=AUDIO,GROUP-ID="aud",NAME="English",LANGUAGE="en",DEFAULT=YES,URI="audio.m3u8"
            #EXT-X-STREAM-INF:BANDWIDTH=800000,RESOLUTION=640x360,AUDIO="aud"
            low/index.m3u8
            #EXT-X-STREAM-INF:BANDWIDTH=2500000,RESOLUTION=1280x720,AUDIO="aud"
            mid/index.m3u8
            #EXT-X-STREAM-INF:BANDWIDTH=6000000,RESOLUTION=1920x1080
            high/index.m3u8
        """.trimIndent()
        val base = "https://cdn.example.com/video/master.m3u8"
        val variants = HlsPlaylist.parseMaster(master, base)
        assertEquals(3, variants.size)

        val top = HlsPlaylist.pickVariant(variants, 1080)!!
        assertEquals("https://cdn.example.com/video/high/index.m3u8", top.url)
        assertEquals(1080, top.height)

        val mid = HlsPlaylist.pickVariant(variants, 720)!!
        assertEquals("https://cdn.example.com/video/mid/index.m3u8", mid.url)

        val low = HlsPlaylist.pickVariant(variants, 240)!!
        assertEquals(360, low.height)

        val audio = HlsPlaylist.pickAudio(HlsPlaylist.parseAudioRenditions(master, base), mid.audioGroup)!!
        assertEquals("https://cdn.example.com/video/audio.m3u8", audio.uri)
        assertEquals("en", audio.language)
        assertEquals("aud", audio.groupId)
    }

    @Test
    fun hlsIvParsing() {
        assertArrayEquals(
            byteArrayOf(0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 1),
            HlsPlaylist.ivFromSequence(1)
        )
        assertArrayEquals(
            byteArrayOf(1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12, 13, 14, 15, 16),
            HlsPlaylist.parseIv("0x0102030405060708090a0b0c0d0e0f10")
        )
    }

    @Test
    fun normalizeShaValidates() {
        val hex = "a".repeat(64)
        assertEquals(hex, UpdateManager.normalizeSha(hex.uppercase()))
        assertEquals(hex, UpdateManager.normalizeSha("sha256-$hex"))
        assertNull(UpdateManager.normalizeSha("not-a-hash"))
        assertNull(UpdateManager.normalizeSha("abc123"))
    }

    @Test
    fun pinHashingIsSaltedAndDeterministic() {
        val salt1 = ByteArray(16) { 1 }
        val salt2 = ByteArray(16) { 2 }
        val a = ParentalManager.hashPin("1234", salt1, 1000)
        val b = ParentalManager.hashPin("1234", salt1, 1000)
        val c = ParentalManager.hashPin("1234", salt2, 1000)
        val d = ParentalManager.hashPin("4321", salt1, 1000)
        assertTrue(a.contentEquals(b))
        assertFalse(a.contentEquals(c))
        assertFalse(a.contentEquals(d))
        assertEquals(32, a.size)
    }
}
