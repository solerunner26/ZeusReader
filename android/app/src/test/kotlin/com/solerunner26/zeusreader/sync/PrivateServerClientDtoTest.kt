package com.solerunner26.zeusreader.sync

import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PrivateServerClientDtoTest {

    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    @Test
    fun `search result without idempotency key still parses`() {
        val decoded = json.decodeFromString(
            OnlineSearchResponseDto.serializer(),
            """{"query":"dune","results":[{"source":"Server","title":"Dune","format":"epub","download_url":"https://example.com/dune.epub"}]}"""
        )
        assertEquals("Dune", decoded.results.single().title)
        assertEquals("", decoded.results.single().idempotency_key)
    }

    @Test
    fun `search response parses correction score and browser flag`() {
        val decoded = json.decodeFromString(
            OnlineSearchResponseDto.serializer(),
            """{"query":"Dunne","corrected_query":"Dune by Frank Herbert","results":[{"source":"Ocean of PDF","title":"Dune","format":"epub","download_url":"https://media.oceanofpdf.com/d.epub","score":0.93,"needs_browser":false}]}"""
        )
        assertEquals("Dune by Frank Herbert", decoded.corrected_query)
        assertEquals(0.93, decoded.results.single().score, 0.001)
        assertEquals(false, decoded.results.single().needs_browser)
    }

    @Test
    fun `sync response parses conflicts warnings and paging cursor`() {
        val decoded = json.decodeFromString(
            SyncResponseDto.serializer(),
            """{
              "server_time_ms": 123,
              "records": [],
              "conflicts": [{"record_type":"Passage","record_id":"p1","server_version":3,"client_base_version":1}],
              "warnings": ["partial"],
              "next_since_ms": 456
            }"""
        )
        assertEquals(456L, decoded.next_since_ms)
        assertEquals(3, decoded.conflicts.single().server_version)
        assertTrue(decoded.warnings.contains("partial"))
    }
}
