package com.catalystradar.security

import com.catalystradar.persistence.PostgresIntegrationTest
import org.junit.jupiter.api.Test
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.test.web.server.LocalServerPort
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import kotlin.test.assertEquals

/**
 * Runs on a real Tomcat because MockMvc does not reproduce how the container
 * hands raw, undecoded URIs (with ;path-params) to filters.
 */
@SpringBootTest(
    webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
    properties = ["catalyst.internal.admin-key=path-test-admin", "catalyst.api.auth-enabled=true"],
)
class ApiKeyAuthFilterPathTest : PostgresIntegrationTest() {

    @LocalServerPort
    private var port: Int = 0

    private val client = HttpClient.newHttpClient()

    private fun status(path: String): Int =
        client.send(
            HttpRequest.newBuilder(URI.create("http://localhost:$port$path")).GET().build(),
            HttpResponse.BodyHandlers.discarding(),
        ).statusCode()

    @Test
    fun `path parameters and percent-encoding cannot skip the admin key`() {
        listOf(
            "/internal/operations/config",
            "/internal;x/operations/config",
            "/internal/operations;x/config",
            "/%69nternal/operations/config",
            "/internal/%6Fperations/config",
        ).forEach { assertEquals(403, status(it), it) }
    }

    @Test
    fun `path parameters and percent-encoding cannot skip the public api key`() {
        listOf(
            "/v1/companies/AAPL",
            "/v1;x/companies/AAPL",
            "/%761/companies/AAPL",
        ).forEach { assertEquals(401, status(it), it) }
    }
}
