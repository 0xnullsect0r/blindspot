package dev.nullsect0r.blindspot.data

import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class HttpTest {
    @Test fun sends_the_apps_user_agent_and_honours_etags() {
        MockWebServer().use { s ->
            s.enqueue(MockResponse().setBody("delta").setHeader("ETag", "\"v1\""))
            s.enqueue(MockResponse().setResponseCode(304))
            s.start()
            val http = Http("Lapboard/1.2.3")
            val first = http.getIfChanged(s.url("/oregon/d.gz").toString(), null)!!
            assertEquals("delta", first.first.decodeToString())
            assertEquals("\"v1\"", first.second)
            assertNull(http.getIfChanged(s.url("/oregon/d.gz").toString(), "\"v1\""))
            assertEquals("Lapboard/1.2.3", s.takeRequest().getHeader("User-Agent"))
            assertEquals("\"v1\"", s.takeRequest().getHeader("If-None-Match"))
        }
    }
}
