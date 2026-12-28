package com.nuvio.app.features.addons

import com.nuvio.app.features.streams.StreamParser
import org.junit.Assert.*
import org.junit.Test

class TransportTest {
    @Test fun configuredStreamPathsStayIndependent() {
        val first = "https://example.org/stremio/Aa/bB/manifest.json?config=a%2Fb"
        val second = first.replace("/Aa/", "/aA/")
        val expected = "https://example.org/stremio/Aa/bB/stream/series/tt123%3A2%3A4.json?config=a%2Fb"
        assertEquals(expected, buildAddonResourceUrl(first,"stream","series","tt123:2:4"))
        assertNotEquals(expected, buildAddonResourceUrl(second,"stream","series","tt123:2:4"))
        assertEquals("a%2Fb%20%C3%A9", "a/b é".encodeAddonPathSegment())
    }

    @Test fun directExternalAndEmptyResponsesRemainDistinct() {
        fun parse(payload:String)=StreamParser.parse(payload,"Independent instance","instance-2")
        assertTrue(parse("""{"streams":[]}""").isEmpty())
        val rows=parse("""{"streams":[{"url":"https://example.org/open.mp4","behaviorHints":{"proxyHeaders":{"request":{"Referer":"https://example.org/"}}}},{"externalUrl":"https://example.org/watch"}]}""")
        assertEquals("https://example.org/open.mp4",rows[0].playableDirectUrl)
        assertEquals("https://example.org/",rows[0].behaviorHints.proxyHeaders?.request?.get("Referer"))
        assertEquals("https://example.org/watch",rows[1].externalOpenUrl)
    }
}
