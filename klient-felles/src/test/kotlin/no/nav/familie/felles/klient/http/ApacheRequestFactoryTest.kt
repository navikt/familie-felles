package no.nav.familie.felles.klient.http

import com.github.tomakehurst.wiremock.WireMockServer
import com.github.tomakehurst.wiremock.client.WireMock.aResponse
import com.github.tomakehurst.wiremock.client.WireMock.get
import com.github.tomakehurst.wiremock.client.WireMock.getRequestedFor
import com.github.tomakehurst.wiremock.client.WireMock.matching
import com.github.tomakehurst.wiremock.client.WireMock.put
import com.github.tomakehurst.wiremock.client.WireMock.putRequestedFor
import com.github.tomakehurst.wiremock.client.WireMock.serviceUnavailable
import com.github.tomakehurst.wiremock.client.WireMock.temporaryRedirect
import com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo
import com.github.tomakehurst.wiremock.core.WireMockConfiguration.wireMockConfig
import com.github.tomakehurst.wiremock.http.Fault
import com.github.tomakehurst.wiremock.stubbing.Scenario.STARTED
import com.sun.net.httpserver.HttpServer
import no.nav.familie.felles.klient.http.ApacheRequestFactory.MAKS_FORBINDELSER_PER_TJENESTE
import org.apache.hc.core5.http.ConnectionRequestTimeoutException
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.boot.http.client.HttpClientSettings
import org.springframework.boot.http.client.HttpRedirects
import org.springframework.http.HttpStatus
import org.springframework.http.HttpStatusCode
import org.springframework.http.client.ClientHttpRequestFactory
import org.springframework.web.client.HttpServerErrorException
import org.springframework.web.client.ResourceAccessException
import org.springframework.web.client.RestClient
import java.net.InetSocketAddress
import java.net.SocketTimeoutException
import java.time.Duration
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

class ApacheRequestFactoryTest {
    private val wireMockServer = WireMockServer(wireMockConfig().dynamicPort())

    @BeforeEach
    fun setUp() {
        wireMockServer.start()
    }

    @AfterEach
    fun tearDown() {
        wireMockServer.stop()
    }

    @Test
    fun `skal sende kall med Apache HttpClient`() {
        // Arrange
        wireMockServer.stubFor(get(urlEqualTo("/ping")).willReturn(aResponse().withBody("pong")))
        val restClient = restClient(ApacheRequestFactory.lag())

        // Act
        val svar =
            restClient
                .get()
                .uri("/ping")
                .retrieve()
                .body(String::class.java)

        // Assert
        assertThat(svar).isEqualTo("pong")
        wireMockServer.verify(
            getRequestedFor(urlEqualTo("/ping")).withHeader("User-Agent", matching("Apache-HttpClient/.*")),
        )
    }

    @Test
    fun `skal gi timeout når svaret tar lengre tid enn read-timeout`() {
        // Arrange
        wireMockServer.stubFor(get(urlEqualTo("/treg")).willReturn(aResponse().withFixedDelay(1_000)))
        val innstillinger = HttpClientSettings.defaults().withReadTimeout(Duration.ofMillis(100))
        val restClient = restClient(ApacheRequestFactory.lag(innstillinger))

        // Act & Assert
        assertThatThrownBy {
            restClient
                .get()
                .uri("/treg")
                .retrieve()
                .toBodilessEntity()
        }.isInstanceOf(ResourceAccessException::class.java)
            .hasCauseInstanceOf(SocketTimeoutException::class.java)
    }

    @Test
    fun `skal ikke prøve på nytt ved 503`() {
        // Arrange
        wireMockServer.stubFor(get(urlEqualTo("/utilgjengelig")).willReturn(serviceUnavailable()))
        val restClient = restClient(ApacheRequestFactory.lag())

        // Act & Assert
        assertThatThrownBy {
            restClient
                .get()
                .uri("/utilgjengelig")
                .retrieve()
                .toBodilessEntity()
        }.isInstanceOf(HttpServerErrorException.ServiceUnavailable::class.java)
        wireMockServer.verify(1, getRequestedFor(urlEqualTo("/utilgjengelig")))
    }

    @Test
    fun `skal prøve GET på nytt når forbindelsen brytes`() {
        // Arrange
        wireMockServer.stubFor(
            get(urlEqualTo("/ustabil"))
                .inScenario("ustabil")
                .whenScenarioStateIs(STARTED)
                .willReturn(aResponse().withFault(Fault.CONNECTION_RESET_BY_PEER))
                .willSetStateTo("stabil"),
        )
        wireMockServer.stubFor(
            get(urlEqualTo("/ustabil"))
                .inScenario("ustabil")
                .whenScenarioStateIs("stabil")
                .willReturn(aResponse().withBody("ok")),
        )
        val restClient = restClient(ApacheRequestFactory.lag())

        // Act
        val svar =
            restClient
                .get()
                .uri("/ustabil")
                .retrieve()
                .body(String::class.java)

        // Assert
        assertThat(svar).isEqualTo("ok")
        wireMockServer.verify(2, getRequestedFor(urlEqualTo("/ustabil")))
    }

    @Test
    fun `skal ikke prøve PUT på nytt når forbindelsen brytes`() {
        // Arrange
        wireMockServer.stubFor(
            put(urlEqualTo("/ustabil"))
                .inScenario("ustabil")
                .whenScenarioStateIs(STARTED)
                .willReturn(aResponse().withFault(Fault.CONNECTION_RESET_BY_PEER))
                .willSetStateTo("stabil"),
        )
        wireMockServer.stubFor(
            put(urlEqualTo("/ustabil"))
                .inScenario("ustabil")
                .whenScenarioStateIs("stabil")
                .willReturn(aResponse().withBody("ok")),
        )
        val restClient = restClient(ApacheRequestFactory.lag())

        // Act & Assert
        assertThatThrownBy {
            restClient
                .put()
                .uri("/ustabil")
                .retrieve()
                .toBodilessEntity()
        }.isInstanceOf(ResourceAccessException::class.java)
        wireMockServer.verify(1, putRequestedFor(urlEqualTo("/ustabil")))
    }

    @Test
    fun `skal ikke følge redirects som standard`() {
        // Arrange
        wireMockServer.stubFor(get(urlEqualTo("/gammel")).willReturn(temporaryRedirect("/ny")))
        wireMockServer.stubFor(get(urlEqualTo("/ny")).willReturn(aResponse().withBody("ny")))
        val restClient = restClient(ApacheRequestFactory.lag())

        // Act
        val svar =
            restClient
                .get()
                .uri("/gammel")
                .retrieve()
                .toBodilessEntity()

        // Assert
        assertThat(svar.statusCode).isEqualTo(HttpStatus.FOUND)
        wireMockServer.verify(0, getRequestedFor(urlEqualTo("/ny")))
    }

    @Test
    fun `skal følge redirects når innstillingene sier det`() {
        // Arrange
        wireMockServer.stubFor(get(urlEqualTo("/gammel")).willReturn(temporaryRedirect("/ny")))
        wireMockServer.stubFor(get(urlEqualTo("/ny")).willReturn(aResponse().withBody("ny")))
        val innstillinger = HttpClientSettings.defaults().withRedirects(HttpRedirects.FOLLOW)
        val restClient = restClient(ApacheRequestFactory.lag(innstillinger))

        // Act
        val svar =
            restClient
                .get()
                .uri("/gammel")
                .retrieve()
                .body(String::class.java)

        // Assert
        assertThat(svar).isEqualTo("ny")
    }

    @Test
    fun `skal ikke sende med cookies fra tidligere svar`() {
        // Arrange
        wireMockServer.stubFor(
            get(urlEqualTo("/forste")).willReturn(aResponse().withHeader("Set-Cookie", "sesjon=hemmelig; Path=/")),
        )
        wireMockServer.stubFor(get(urlEqualTo("/andre")).willReturn(aResponse()))
        val restClient = restClient(ApacheRequestFactory.lag())

        // Act
        restClient
            .get()
            .uri("/forste")
            .retrieve()
            .toBodilessEntity()
        restClient
            .get()
            .uri("/andre")
            .retrieve()
            .toBodilessEntity()

        // Assert
        wireMockServer.verify(getRequestedFor(urlEqualTo("/andre")).withoutHeader("Cookie"))
    }

    @Test
    fun `skal tillate 64 samtidige kall og gi feil etter connect-timeout når alle forbindelser er opptatt`() {
        // Arrange
        val alleKallMottatt = CountDownLatch(MAKS_FORBINDELSER_PER_TJENESTE)
        val slippSvar = CountDownLatch(1)
        val serverTråder = Executors.newFixedThreadPool(MAKS_FORBINDELSER_PER_TJENESTE + 1)
        val klientTråder = Executors.newFixedThreadPool(MAKS_FORBINDELSER_PER_TJENESTE)
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.executor = serverTråder
        server.createContext("/") { exchange ->
            alleKallMottatt.countDown()
            slippSvar.await(10, TimeUnit.SECONDS)
            exchange.sendResponseHeaders(200, -1)
            exchange.close()
        }
        server.start()
        val innstillinger = HttpClientSettings.defaults().withConnectTimeout(Duration.ofMillis(200))
        val restClient =
            RestClient
                .builder()
                .baseUrl("http://127.0.0.1:${server.address.port}")
                .requestFactory(ApacheRequestFactory.lag(innstillinger))
                .build()

        try {
            val kall =
                (1..MAKS_FORBINDELSER_PER_TJENESTE).map {
                    klientTråder.submit<HttpStatusCode> {
                        restClient
                            .get()
                            .uri("/")
                            .retrieve()
                            .toBodilessEntity()
                            .statusCode
                    }
                }
            assertThat(alleKallMottatt.await(5, TimeUnit.SECONDS)).isTrue()

            // Act & Assert
            assertThatThrownBy {
                restClient
                    .get()
                    .uri("/")
                    .retrieve()
                    .toBodilessEntity()
            }.isInstanceOf(ResourceAccessException::class.java)
                .hasCauseInstanceOf(ConnectionRequestTimeoutException::class.java)

            slippSvar.countDown()
            assertThat(kall.map { it.get(5, TimeUnit.SECONDS) }).allMatch { it.is2xxSuccessful }
        } finally {
            slippSvar.countDown()
            klientTråder.shutdownNow()
            server.stop(0)
            serverTråder.shutdownNow()
        }
    }

    private fun restClient(requestFactory: ClientHttpRequestFactory): RestClient =
        RestClient
            .builder()
            .baseUrl(wireMockServer.baseUrl())
            .requestFactory(requestFactory)
            .build()
}
