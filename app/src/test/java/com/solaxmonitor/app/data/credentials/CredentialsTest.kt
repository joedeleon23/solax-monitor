package com.solaxmonitor.app.data.credentials

import com.solaxmonitor.app.data.FAKE_CLIENT_ID
import com.solaxmonitor.app.data.FAKE_SECRET
import com.solaxmonitor.app.data.FAKE_TOKEN
import com.solaxmonitor.app.data.api.ApiResult
import com.solaxmonitor.app.data.api.Envelope
import com.solaxmonitor.app.data.api.TokenDto
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

class CredentialsTest {
    @Test
    fun `SolaX addresses are reduced to https and the host`() {
        val accepted = mapOf(
            "https://openapi-eu.solaxcloud.com" to "https://openapi-eu.solaxcloud.com",
            "openapi-eu.solaxcloud.com" to "https://openapi-eu.solaxcloud.com",
            "solaxcloud.com" to "https://solaxcloud.com",
            "  https://openapi-eu.solaxcloud.com/  " to "https://openapi-eu.solaxcloud.com",
            "https://openapi-eu.solaxcloud.com/openapi/v2?a=b#c" to "https://openapi-eu.solaxcloud.com",
            "HTTPS://OpenAPI-EU.SolaxCloud.com:443/x" to "https://openapi-eu.solaxcloud.com",
        )
        for ((input, expected) in accepted) assertEquals(input, expected, normalizeBaseUrl(input))
    }

    @Test
    fun `any other address is refused`() {
        val refused = listOf(
            "", "   ", "https://", "not an address",
            "http://openapi-eu.solaxcloud.com",
            "ftp://openapi-eu.solaxcloud.com",
            "https://evil.example",
            "https://solaxcloud.com.evil.example",
            "https://evilsolaxcloud.com",
            "https://evil.example/openapi-eu.solaxcloud.com",
            "https://evil.example?.solaxcloud.com",
            "https://evil.example#.solaxcloud.com",
            "https://evil.example\\.solaxcloud.com",
            "https://user:pass@openapi-eu.solaxcloud.com",
            "user@openapi-eu.solaxcloud.com",
            "https://openapi-eu.solaxcloud.com@evil.example",
            "https://openapi-eu.solaxcloud.com:8443",
            "openapi-eu.solaxcloud.com:80",
        )
        for (input in refused) assertNull(input, normalizeBaseUrl(input))
    }

    @Test
    fun `toString never shows secrets`() {
        val dto = TokenDto(FAKE_TOKEN, 100)
        val token = Token(FAKE_TOKEN, 100)
        val credentials = Credentials("https://fake.invalid", FAKE_CLIENT_ID, FAKE_SECRET)
        for (value in listOf(dto, Envelope(0, dto), token, ApiResult.Success(token), credentials)) {
            for (secret in listOf(FAKE_CLIENT_ID, FAKE_SECRET, FAKE_TOKEN)) {
                assertFalse(value.javaClass.simpleName, value.toString().contains(secret))
            }
        }
    }
}
