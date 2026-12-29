package com.shieldstream.tv.network.dto

import com.shieldstream.tv.network.api.AllDebridResponse
import com.shieldstream.tv.network.api.AllDebridStatusDataDto
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** AllDebrid `v4.1/magnet/status` cambia la forma de `magnets` según se pida un `id` o no. */
class AllDebridStatusDtoTest {

    private val json = Json { ignoreUnknownKeys = true }

    @Test
    fun `status for a single id decodes magnets sent as an object`() {
        val dto = json.decodeFromString<AllDebridResponse<AllDebridStatusDataDto>>(
            """
            {"status":"success","data":{"magnets":{"id":885015263,"filename":"Spider-Man.mkv","hash":"abc",
              "status":"Ready","statusCode":4,"size":123,"links":[]}}}
            """.trimIndent(),
        )

        val magnets = dto.data!!.magnets
        assertEquals(1, magnets.size)
        assertEquals(885015263L, magnets[0].id)
        assertEquals(4, magnets[0].statusCode)
        assertEquals("abc", magnets[0].hash)
    }

    @Test
    fun `status list still decodes magnets sent as an array`() {
        val dto = json.decodeFromString<AllDebridResponse<AllDebridStatusDataDto>>(
            """
            {"status":"success","data":{"magnets":[
              {"id":1,"status":"Downloading","statusCode":1},
              {"id":2,"status":"Ready","statusCode":4}
            ]}}
            """.trimIndent(),
        )

        assertEquals(listOf(1L, 2L), dto.data!!.magnets.map { it.id })
    }

    @Test
    fun `status keyed by id decodes every magnet`() {
        val dto = json.decodeFromString<AllDebridResponse<AllDebridStatusDataDto>>(
            """
            {"status":"success","data":{"magnets":{
              "1":{"id":1,"status":"Downloading","statusCode":1},
              "2":{"id":2,"status":"Ready","statusCode":4}
            }}}
            """.trimIndent(),
        )

        assertEquals(listOf(1L, 2L), dto.data!!.magnets.map { it.id })
    }

    @Test
    fun `missing magnets decodes as an empty list`() {
        val dto = json.decodeFromString<AllDebridResponse<AllDebridStatusDataDto>>(
            """{"status":"success","data":{}}""",
        )

        assertTrue(dto.data!!.magnets.isEmpty())
    }
}
