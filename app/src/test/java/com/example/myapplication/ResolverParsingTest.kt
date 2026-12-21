package com.example.myapplication

import com.example.myapplication.resolver.FacebookTargetKind
import com.example.myapplication.resolver.decodeEscapes
import com.example.myapplication.resolver.decodeHtmlEntities
import com.example.myapplication.resolver.extractBalancedJsonAfterMarker
import com.example.myapplication.resolver.extractHtmlMetadata
import com.example.myapplication.resolver.parseFacebookTarget
import com.example.myapplication.resolver.parsePinterestPinId
import com.example.myapplication.resolver.parseSimpleUrl
import com.example.myapplication.resolver.parseYouTubeTarget
import com.example.myapplication.resolver.queryParameter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ResolverParsingTest {
    @Test
    fun parsesYouTubeUrlVariants() {
        val id = "dQw4w9WgXcQ"
        assertEquals(id, parseYouTubeTarget("https://www.youtube.com/watch?v=$id")!!.videoId)
        assertEquals(id, parseYouTubeTarget("https://youtu.be/$id?si=abc")!!.videoId)
        assertEquals(id, parseYouTubeTarget("https://m.youtube.com/shorts/$id")!!.videoId)
        assertEquals(id, parseYouTubeTarget("https://www.youtube.com/embed/$id")!!.videoId)
        assertEquals(id, parseYouTubeTarget("https://www.youtube.com/live/$id")!!.videoId)
        assertEquals(id, parseYouTubeTarget("https://music.youtube.com/watch?v=$id&list=RD")!!.videoId)
        assertEquals("https://www.youtube.com/watch?v=$id", parseYouTubeTarget("https://youtu.be/$id")!!.canonicalUrl)
        assertNull(parseYouTubeTarget("https://www.youtube.com/watch?v=bad"))
        assertNull(parseYouTubeTarget("https://example.com/watch?v=$id"))
    }

    @Test
    fun parsesPinterestUrls() {
        assertEquals("123456789012345678", parsePinterestPinId("https://www.pinterest.com/pin/123456789012345678/"))
        assertEquals(
            "123456789012345678",
            parsePinterestPinId("https://www.pinterest.co.uk/pin/some-slug-here--123456789012345678/?nic=1")
        )
        assertNull(parsePinterestPinId("https://pin.it/abc123"))
    }

    @Test
    fun parsesFacebookPostKindsAndIds() {
        val video = parseFacebookTarget("https://www.facebook.com/watch?v=111222333444")
        assertEquals(FacebookTargetKind.VIDEO, video?.kind)
        assertEquals("111222333444", video?.videoId)

        val reel = parseFacebookTarget("https://www.facebook.com/reel/987654321")
        assertEquals(FacebookTargetKind.VIDEO, reel?.kind)
        assertEquals("987654321", reel?.videoId)

        val photo = parseFacebookTarget("https://www.facebook.com/photo.php?fbid=555666777")
        assertEquals(FacebookTargetKind.PHOTO, photo?.kind)
        assertEquals("555666777", photo?.photoId)

        val redirect = parseFacebookTarget(
            "https://l.facebook.com/l.php?u=https%3A%2F%2Fwww.facebook.com%2Fshare%2Fv%2Fabc123&h=xyz"
        )
        assertEquals(FacebookTargetKind.VIDEO, redirect?.kind)
        assertEquals("https://www.facebook.com/share/v/abc123", redirect?.url)

        val sharePost = parseFacebookTarget("https://www.facebook.com/share/p/token123/")
        assertEquals(FacebookTargetKind.UNKNOWN, sharePost?.kind)
    }

    @Test
    fun decodesEscapedUrlsAndHtml() {
        val raw = "https://scontent.xx.fbcdn.net/v/video.mp4?oh=123&amp;oe=456\\u0026mime=video%2Fmp4"
        val decoded = decodeEscapes(raw)
        assertEquals("https://scontent.xx.fbcdn.net/v/video.mp4?oh=123&oe=456&mime=video%2Fmp4", decoded)
        assertEquals("a & b \"q\" /", decodeEscapes(decodeHtmlEntities("a &amp; b &quot;q&quot; &#x2F;")))
    }

    @Test
    fun extractsMetaTagsAndBalancedJson() {
        val html = """
            <html><head><title>My Post</title>
            <meta property="og:title" content="Title &amp; more">
            <meta content="https://example.com/a.jpg?x=1&amp;y=2" property="og:image">
            </head></html>
        """.trimIndent()
        val meta = extractHtmlMetadata(html)
        assertEquals("Title & more", meta.firstMeta("og:title"))
        assertEquals("https://example.com/a.jpg?x=1&y=2", meta.firstMeta("og:image"))
        assertEquals("My Post", meta.title)

        val script = """var ytInitialPlayerResponse = {"a":{"b":"}"},"c":[1,2]};"""
        assertEquals(
            """{"a":{"b":"}"},"c":[1,2]}""",
            extractBalancedJsonAfterMarker(script, "ytInitialPlayerResponse")
        )
    }

    @Test
    fun parsesSimpleUrlsAndQueryParameters() {
        val url = parseSimpleUrl("https://example.com/path/to?a=1&next=%2Fabc%3Fx%3D1")
        assertEquals("example.com", url?.host)
        assertEquals("/path/to", url?.path)
        assertEquals("/abc?x=1", queryParameter(url?.rawQuery, "next"))
        assertTrue(parseSimpleUrl("https://www.facebook.com/share/p/abc") != null)
        assertNull(parseSimpleUrl(""))
    }
}
