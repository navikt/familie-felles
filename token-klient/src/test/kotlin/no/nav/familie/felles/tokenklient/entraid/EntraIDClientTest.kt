package no.nav.familie.felles.tokenklient.entraid

import com.github.tomakehurst.wiremock.WireMockServer
import com.github.tomakehurst.wiremock.client.WireMock
import com.github.tomakehurst.wiremock.core.WireMockConfiguration
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.Test
import org.springframework.boot.autoconfigure.AutoConfigurations
import org.springframework.boot.http.client.HttpClientSettings
import org.springframework.boot.http.client.HttpRedirects
import org.springframework.boot.http.client.autoconfigure.HttpClientAutoConfiguration
import org.springframework.boot.test.context.runner.ApplicationContextRunner
import org.springframework.web.client.ResourceAccessException
import java.net.SocketTimeoutException
import java.time.Duration

class EntraIDClientTest {
    companion object {
        private lateinit var wireMockServer: WireMockServer

        @BeforeAll
        @JvmStatic
        fun initClass() {
            wireMockServer =
                WireMockServer(WireMockConfiguration.wireMockConfig().dynamicPort().http2PlainDisabled(true))
            wireMockServer.start()
        }

        @AfterAll
        @JvmStatic
        fun tearDown() {
            wireMockServer.stop()
        }
    }

    @AfterEach
    fun tearDownEachTest() {
        wireMockServer.resetAll()
    }

    @Test
    fun `skal returnere access_token fra velykket respons`() {
        wireMockServer.stubFor(
            WireMock
                .post(WireMock.urlEqualTo("/token"))
                .willReturn(
                    WireMock
                        .aResponse()
                        .withHeader("Content-Type", "application/json")
                        .withBody("""{"access_token":"mitt-token","expires_in":3600,"token_type":"Bearer"}"""),
                ),
        )

        val client =
            EntraIDClient(
                tokenEndpoint = "http://localhost:${wireMockServer.port()}/token",
                tokenExchangeEndpoint = "http://localhost:${wireMockServer.port()}/token",
            )
        val token = client.hentMaskinTilMaskinToken("api://min-tjeneste/.default")

        Assertions.assertEquals("mitt-token", token)
    }

    @Test
    fun `skal hente token med Apache HttpClient`() {
        wireMockServer.stubFor(
            WireMock
                .post(WireMock.urlEqualTo("/token"))
                .willReturn(
                    WireMock
                        .aResponse()
                        .withHeader("Content-Type", "application/json")
                        .withBody("""{"access_token":"token","expires_in":3600,"token_type":"Bearer"}"""),
                ),
        )

        val client =
            EntraIDClient(
                tokenEndpoint = "http://localhost:${wireMockServer.port()}/token",
                tokenExchangeEndpoint = "http://localhost:${wireMockServer.port()}/token",
            )
        client.hentMaskinTilMaskinToken("api://min-tjeneste/.default")

        wireMockServer.verify(
            WireMock
                .postRequestedFor(WireMock.urlEqualTo("/token"))
                .withHeader("User-Agent", WireMock.matching("Apache-HttpClient/.*")),
        )
    }

    @Test
    fun `skal sende identity_provider og target i request-body`() {
        val scope = "api://min-tjeneste/.default"

        wireMockServer.stubFor(
            WireMock
                .post(WireMock.urlEqualTo("/token"))
                .willReturn(
                    WireMock
                        .aResponse()
                        .withHeader("Content-Type", "application/json")
                        .withBody("""{"access_token":"token","expires_in":3600,"token_type":"Bearer"}"""),
                ),
        )

        val client =
            EntraIDClient(
                tokenEndpoint = "http://localhost:${wireMockServer.port()}/token",
                tokenExchangeEndpoint = "http://localhost:${wireMockServer.port()}/token",
            )
        client.hentMaskinTilMaskinToken(scope)

        wireMockServer.verify(
            WireMock
                .postRequestedFor(WireMock.urlEqualTo("/token"))
                .withRequestBody(WireMock.equalToJson("""{"identity_provider":"entra_id","target":"$scope"}""")),
        )
    }

    @Test
    fun `skal returnere obo access_token fra vellykket respons`() {
        wireMockServer.stubFor(
            WireMock
                .post(WireMock.urlEqualTo("/token"))
                .willReturn(
                    WireMock
                        .aResponse()
                        .withHeader("Content-Type", "application/json")
                        .withBody("""{"access_token":"obo-token","expires_in":3600,"token_type":"Bearer"}"""),
                ),
        )

        val client =
            EntraIDClient(
                tokenEndpoint = "http://localhost:${wireMockServer.port()}/token",
                tokenExchangeEndpoint = "http://localhost:${wireMockServer.port()}/token",
            )
        val token = client.hentOboToken("api://min-tjeneste/.default", "bruker-token")

        Assertions.assertEquals("obo-token", token)
    }

    @Test
    fun `skal sende identity_provider, target og user_token ved obo`() {
        val scope = "api://min-tjeneste/.default"
        val brukerToken = "mitt-bruker-token"

        wireMockServer.stubFor(
            WireMock
                .post(WireMock.urlEqualTo("/token"))
                .willReturn(
                    WireMock
                        .aResponse()
                        .withHeader("Content-Type", "application/json")
                        .withBody("""{"access_token":"token","expires_in":3600,"token_type":"Bearer"}"""),
                ),
        )

        val client =
            EntraIDClient(
                tokenEndpoint = "http://localhost:${wireMockServer.port()}/token",
                tokenExchangeEndpoint = "http://localhost:${wireMockServer.port()}/token",
            )
        client.hentOboToken(scope, brukerToken)

        wireMockServer.verify(
            WireMock
                .postRequestedFor(WireMock.urlEqualTo("/token"))
                .withRequestBody(
                    WireMock.equalToJson(
                        """{"identity_provider":"entra_id","target":"$scope","user_token":"$brukerToken"}""",
                    ),
                ),
        )
    }

    @Test
    fun `skal ikke følge redirect fra token-endpoint selv om appen følger redirects`() {
        // Arrange
        wireMockServer.stubFor(
            WireMock
                .post(WireMock.urlEqualTo("/token"))
                .willReturn(WireMock.aResponse().withStatus(307).withHeader("Location", "/annet-token")),
        )
        wireMockServer.stubFor(
            WireMock
                .post(WireMock.urlEqualTo("/annet-token"))
                .willReturn(WireMock.okJson("""{"access_token":"token","expires_in":3600,"token_type":"Bearer"}""")),
        )
        val client =
            EntraIDClient(
                tokenEndpoint = "http://localhost:${wireMockServer.port()}/token",
                tokenExchangeEndpoint = "http://localhost:${wireMockServer.port()}/token",
                appInnstillinger = HttpClientSettings.defaults().withRedirects(HttpRedirects.FOLLOW),
            )

        // Act & Assert
        assertThatThrownBy { client.hentOboToken("api://min-tjeneste/.default", "bruker-token") }
            .isInstanceOf(IllegalStateException::class.java)
        wireMockServer.verify(0, WireMock.postRequestedFor(WireMock.urlEqualTo("/annet-token")))
    }

    @Test
    fun `skal bruke read-timeout fra appinnstillinger for token-kall`() {
        // Arrange
        stubTregtTokenEndpoint()
        val client =
            EntraIDClient(
                tokenEndpoint = "http://localhost:${wireMockServer.port()}/token",
                tokenExchangeEndpoint = "http://localhost:${wireMockServer.port()}/token",
                appInnstillinger = HttpClientSettings.defaults().withReadTimeout(Duration.ofMillis(100)),
            )

        // Act & Assert
        assertThatThrownBy { client.hentMaskinTilMaskinToken("api://min-tjeneste/.default") }
            .isInstanceOf(ResourceAccessException::class.java)
            .hasCauseInstanceOf(SocketTimeoutException::class.java)
    }

    @Test
    fun `skal bruke read-timeout fra Spring Boot-properties for token-kall`() {
        // Arrange
        stubTregtTokenEndpoint()
        val runner =
            ApplicationContextRunner()
                .withConfiguration(AutoConfigurations.of(HttpClientAutoConfiguration::class.java))
                .withUserConfiguration(EntraIDClient::class.java)
                .withPropertyValues(
                    "spring.http.clients.read-timeout=100ms",
                    "NAIS_TOKEN_ENDPOINT=http://localhost:${wireMockServer.port()}/token",
                    "NAIS_TOKEN_EXCHANGE_ENDPOINT=http://localhost:${wireMockServer.port()}/token",
                )

        // Act & Assert
        runner.run { context ->
            val client = context.getBean(EntraIDClient::class.java)

            assertThatThrownBy { client.hentMaskinTilMaskinToken("api://min-tjeneste/.default") }
                .isInstanceOf(ResourceAccessException::class.java)
                .hasCauseInstanceOf(SocketTimeoutException::class.java)
        }
    }

    private fun stubTregtTokenEndpoint() {
        wireMockServer.stubFor(
            WireMock
                .post(WireMock.urlEqualTo("/token"))
                .willReturn(
                    WireMock
                        .okJson("""{"access_token":"token","expires_in":3600,"token_type":"Bearer"}""")
                        .withFixedDelay(1_000),
                ),
        )
    }
}
