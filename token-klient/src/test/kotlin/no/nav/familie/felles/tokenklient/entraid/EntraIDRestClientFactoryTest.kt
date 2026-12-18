package no.nav.familie.felles.tokenklient.entraid

import com.github.tomakehurst.wiremock.WireMockServer
import com.github.tomakehurst.wiremock.client.WireMock.aResponse
import com.github.tomakehurst.wiremock.client.WireMock.equalTo
import com.github.tomakehurst.wiremock.client.WireMock.get
import com.github.tomakehurst.wiremock.client.WireMock.getRequestedFor
import com.github.tomakehurst.wiremock.client.WireMock.matching
import com.github.tomakehurst.wiremock.client.WireMock.okJson
import com.github.tomakehurst.wiremock.client.WireMock.post
import com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo
import com.github.tomakehurst.wiremock.core.WireMockConfiguration.wireMockConfig
import io.mockk.every
import io.mockk.mockk
import no.nav.familie.log.interceptor.ConsumerIdClientInterceptor
import no.nav.familie.log.interceptor.MdcValuesPropagatingClientInterceptor
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.Test
import org.springframework.boot.autoconfigure.AutoConfigurations
import org.springframework.boot.http.client.HttpClientSettings
import org.springframework.boot.http.client.autoconfigure.HttpClientAutoConfiguration
import org.springframework.boot.test.context.runner.ApplicationContextRunner
import org.springframework.web.client.ResourceAccessException
import org.springframework.web.client.RestClient
import java.net.SocketTimeoutException
import java.time.Duration
import kotlin.test.assertNotEquals

class EntraIDRestClientFactoryTest {
    companion object {
        private const val TARGET = "api://min-tjeneste/.default"
        private lateinit var wireMockServer: WireMockServer

        @BeforeAll
        @JvmStatic
        fun initClass() {
            wireMockServer = WireMockServer(wireMockConfig().dynamicPort())
            wireMockServer.start()
        }

        @AfterAll
        @JvmStatic
        fun tearDown() {
            wireMockServer.stop()
        }
    }

    private val entraIDClient = mockk<EntraIDClient>()
    private val consumerIdInterceptor = mockk<ConsumerIdClientInterceptor>()
    private val mdcInterceptor = mockk<MdcValuesPropagatingClientInterceptor>()

    private val factory =
        EntraIDRestClientFactory(
            entraIDClient = entraIDClient,
            consumerIdClientInterceptor = consumerIdInterceptor,
            mdcValuesPropagatingClientInterceptor = mdcInterceptor,
        )

    @AfterEach
    fun tearDownEachTest() {
        wireMockServer.resetAll()
    }

    @Test
    fun `skal opprette en RestClient for gitt target`() {
        val client = factory.lagMaskinTilMaskinRestKlient("api://min-tjeneste/.default")

        Assertions.assertNotNull(client)
    }

    @Test
    fun `skal opprette uavhengige RestClient-instanser per target`() {
        val client1 = factory.lagMaskinTilMaskinRestKlient("api://tjeneste-a/.default")
        val client2 = factory.lagMaskinTilMaskinRestKlient("api://tjeneste-b/.default")

        Assertions.assertNotNull(client1)
        Assertions.assertNotNull(client2)
        assertNotEquals(client1, client2, "Forventer at forskjellige targets gir forskjellige RestClient-instanser")
    }

    @Test
    fun `skal opprette en obo RestClient for gitt target`() {
        val client = factory.lagOboRestKlient("api://min-tjeneste/.default") { "bruker-token" }

        Assertions.assertNotNull(client)
    }

    @Test
    fun `skal opprette uavhengige obo RestClient-instanser per target`() {
        val client1 = factory.lagOboRestKlient("api://tjeneste-a/.default") { "bruker-token" }
        val client2 = factory.lagOboRestKlient("api://tjeneste-b/.default") { "bruker-token" }

        Assertions.assertNotNull(client1)
        Assertions.assertNotNull(client2)
        assertNotEquals(client1, client2, "Forventer at forskjellige targets gir forskjellige RestClient-instanser")
    }

    @Test
    fun `skal opprette en hybrid RestClient for gitt target`() {
        val client = factory.lagHybridRestKlient("api://min-tjeneste/.default") { null }

        Assertions.assertNotNull(client)
    }

    @Test
    fun `skal opprette uavhengige hybrid RestClient-instanser per target`() {
        val client1 = factory.lagHybridRestKlient("api://tjeneste-a/.default") { null }
        val client2 = factory.lagHybridRestKlient("api://tjeneste-b/.default") { null }

        Assertions.assertNotNull(client1)
        Assertions.assertNotNull(client2)
        assertNotEquals(client1, client2, "Forventer at forskjellige targets gir forskjellige RestClient-instanser")
    }

    @Test
    fun `skal kunne mocke fabrikkmetodene uten timeout som før`() {
        // Arrange
        val fabrikk = mockk<EntraIDRestClientFactory>()
        val restKlient = mockk<RestClient>()
        every { fabrikk.lagMaskinTilMaskinRestKlient(any()) } returns restKlient
        every { fabrikk.lagOboRestKlient(any(), any()) } returns restKlient
        every { fabrikk.lagHybridRestKlient(any(), any()) } returns restKlient

        // Act & Assert
        assertThat(fabrikk.lagMaskinTilMaskinRestKlient(TARGET)).isSameAs(restKlient)
        assertThat(fabrikk.lagOboRestKlient(TARGET) { "bruker-token" }).isSameAs(restKlient)
        assertThat(fabrikk.lagHybridRestKlient(TARGET) { null }).isSameAs(restKlient)
    }

    @Test
    fun `skal sende kall med Apache HttpClient og token`() {
        // Arrange
        every { entraIDClient.hentMaskinTilMaskinToken(TARGET) } returns "m2m-token"
        wireMockServer.stubFor(get(urlEqualTo("/ping")).willReturn(aResponse().withBody("pong")))
        val klient = ekteFactory().lagMaskinTilMaskinRestKlient(TARGET)

        // Act
        val svar =
            klient
                .get()
                .uri("${wireMockServer.baseUrl()}/ping")
                .retrieve()
                .body(String::class.java)

        // Assert
        assertThat(svar).isEqualTo("pong")
        wireMockServer.verify(
            getRequestedFor(urlEqualTo("/ping"))
                .withHeader("User-Agent", matching("Apache-HttpClient/.*"))
                .withHeader("Authorization", equalTo("Bearer m2m-token")),
        )
    }

    @Test
    fun `skal bruke read-timeout fra parameter`() {
        // Arrange
        every { entraIDClient.hentOboToken(TARGET, "bruker-token") } returns "obo-token"
        stubTregtSvar(forsinkelseMs = 1_000)
        val klient = ekteFactory().lagOboRestKlient(TARGET, readTimeout = Duration.ofMillis(100)) { "bruker-token" }

        // Act & Assert
        assertThatThrownBy { hentTregt(klient) }
            .isInstanceOf(ResourceAccessException::class.java)
            .hasCauseInstanceOf(SocketTimeoutException::class.java)
    }

    @Test
    fun `skal bruke read-timeout fra appinnstillinger når parameteren mangler`() {
        // Arrange
        every { entraIDClient.hentMaskinTilMaskinToken(TARGET) } returns "m2m-token"
        stubTregtSvar(forsinkelseMs = 1_000)
        val appInnstillinger = HttpClientSettings.defaults().withReadTimeout(Duration.ofMillis(100))
        val klient = ekteFactory(appInnstillinger).lagHybridRestKlient(TARGET) { null }

        // Act & Assert
        assertThatThrownBy { hentTregt(klient) }
            .isInstanceOf(ResourceAccessException::class.java)
            .hasCauseInstanceOf(SocketTimeoutException::class.java)
    }

    @Test
    fun `skal la read-timeout fra parameter gå foran appinnstillinger`() {
        // Arrange
        every { entraIDClient.hentMaskinTilMaskinToken(TARGET) } returns "m2m-token"
        stubTregtSvar(forsinkelseMs = 300)
        val appInnstillinger = HttpClientSettings.defaults().withReadTimeout(Duration.ofMillis(100))
        val klient = ekteFactory(appInnstillinger).lagMaskinTilMaskinRestKlient(TARGET, readTimeout = Duration.ofSeconds(5))

        // Act
        val svar = hentTregt(klient)

        // Assert
        assertThat(svar.statusCode.is2xxSuccessful).isTrue()
    }

    @Test
    fun `skal bruke read-timeout fra Spring Boot-properties i appen`() {
        // Arrange
        wireMockServer.stubFor(
            post(urlEqualTo("/token"))
                .willReturn(okJson("""{"access_token":"m2m-token","expires_in":3600,"token_type":"Bearer"}""")),
        )
        stubTregtSvar(forsinkelseMs = 1_000)
        val runner =
            ApplicationContextRunner()
                .withConfiguration(AutoConfigurations.of(HttpClientAutoConfiguration::class.java))
                .withUserConfiguration(EntraIDRestClientFactory::class.java)
                .withPropertyValues(
                    "spring.http.clients.read-timeout=100ms",
                    "NAIS_TOKEN_ENDPOINT=${wireMockServer.baseUrl()}/token",
                    "NAIS_TOKEN_EXCHANGE_ENDPOINT=${wireMockServer.baseUrl()}/token",
                    "application.name=test-app",
                )

        // Act & Assert
        runner.run { context ->
            val klient = context.getBean(EntraIDRestClientFactory::class.java).lagMaskinTilMaskinRestKlient(TARGET)

            assertThatThrownBy { hentTregt(klient) }
                .isInstanceOf(ResourceAccessException::class.java)
                .hasCauseInstanceOf(SocketTimeoutException::class.java)
        }
    }

    private fun ekteFactory(appInnstillinger: HttpClientSettings? = null) =
        EntraIDRestClientFactory(
            entraIDClient = entraIDClient,
            consumerIdClientInterceptor = ConsumerIdClientInterceptor("test-app", ""),
            mdcValuesPropagatingClientInterceptor = MdcValuesPropagatingClientInterceptor(),
            appInnstillinger = appInnstillinger,
        )

    private fun stubTregtSvar(forsinkelseMs: Int) {
        wireMockServer.stubFor(get(urlEqualTo("/treg")).willReturn(aResponse().withFixedDelay(forsinkelseMs)))
    }

    private fun hentTregt(klient: RestClient) =
        klient
            .get()
            .uri("${wireMockServer.baseUrl()}/treg")
            .retrieve()
            .toBodilessEntity()
}
