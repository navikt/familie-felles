package no.nav.familie.oppgave.config

import com.sun.net.httpserver.HttpServer
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import io.mockk.verify
import no.nav.familie.felles.klient.KlientMiljø.PREPROD
import no.nav.familie.felles.klient.KlientProperties
import no.nav.familie.felles.klient.KlientTokenProvider
import no.nav.familie.felles.klient.http.ApacheRequestFactory
import no.nav.familie.felles.tokenklient.entraid.EntraIDRestClientFactory
import no.nav.familie.oppgave.OppgaveException
import no.nav.familie.oppgave.OppgaveHybridKlient
import no.nav.familie.oppgave.OppgaveKlient
import no.nav.familie.oppgave.OppgaveMaskinKlient
import no.nav.familie.oppgave.OppgaveOboKlient
import no.nav.familie.oppgave.modell.FinnOppgaverRequest
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import org.junit.jupiter.params.provider.NullAndEmptySource
import org.junit.jupiter.params.provider.ValueSource
import org.springframework.beans.factory.getBean
import org.springframework.boot.autoconfigure.AutoConfigurations
import org.springframework.boot.test.context.runner.ApplicationContextRunner
import org.springframework.context.annotation.Configuration
import org.springframework.context.annotation.Import
import org.springframework.web.client.RestClient
import java.net.InetSocketAddress
import java.net.URI
import java.time.Duration
import java.util.concurrent.atomic.AtomicInteger

class OppgaveKlientAutoConfigurationTest {
    private val factory = mockFactory()

    @Test
    fun `alle klient-varianter opprettes ved oppstart med riktig scope og token callbacks når det finnes en KlientTokenProvider`() {
        // Arrange
        val oboTokenSupplier = slot<() -> String>()
        val hybridTokenSupplier = slot<() -> String?>()
        every { factory.lagOboRestKlient(any(), any(), any(), capture(oboTokenSupplier)) } returns restClient
        every { factory.lagHybridRestKlient(any(), any(), any(), capture(hybridTokenSupplier)) } returns restClient
        val token = "token-fra-provider"

        // Act
        applicationContextRunner()
            .withBean(KlientTokenProvider::class.java, { KlientTokenProvider { token } })
            .run { context ->
                // Assert
                assertThat(context.startupFailure).isNull()
                assertThat(context.getBeansOfType(OppgaveKlient::class.java).keys)
                    .containsExactlyInAnyOrder("oppgaveOboKlient", "oppgaveHybridKlient", "oppgaveMaskinKlient")
                assertThat(context.getBeansOfType(OppgaveOboKlient::class.java).keys).containsExactly("oppgaveOboKlient")
                assertThat(context.getBeansOfType(OppgaveHybridKlient::class.java).keys).containsExactly("oppgaveHybridKlient")
                assertThat(context.getBeansOfType(OppgaveMaskinKlient::class.java).keys).containsExactly("oppgaveMaskinKlient")
                listOf("oppgaveOboKlient", "oppgaveHybridKlient", "oppgaveMaskinKlient").forEach { name ->
                    assertThat(context.beanFactory.getBeanDefinition(name).isPrimary).isFalse()
                }
                verify(exactly = 1) { factory.lagOboRestKlient(SCOPE, any(), any(), any()) }
                verify(exactly = 1) { factory.lagHybridRestKlient(SCOPE, any(), any(), any()) }
                verify(exactly = 1) { factory.lagMaskinTilMaskinRestKlient(SCOPE, any(), any()) }
                assertThat(oboTokenSupplier.captured.invoke()).isEqualTo(token)
                assertThat(hybridTokenSupplier.captured.invoke()).isEqualTo(token)
            }
    }

    @Test
    fun `kun maskinklient opprettes ved oppstart når det ikke finnes en KlientTokenProvider`() {
        // Act
        applicationContextRunner().run { context ->
            // Assert
            assertThat(context.startupFailure).isNull()
            assertThat(context.getBeansOfType(OppgaveKlient::class.java).keys).containsExactly("oppgaveMaskinKlient")
            assertThat(context.getBeansOfType(OppgaveOboKlient::class.java)).isEmpty()
            assertThat(context.getBeansOfType(OppgaveHybridKlient::class.java)).isEmpty()
            assertThat(context.getBeansOfType(OppgaveMaskinKlient::class.java).keys).containsExactly("oppgaveMaskinKlient")
            verify(exactly = 0) { factory.lagOboRestKlient(any(), any(), any(), any()) }
            verify(exactly = 0) { factory.lagHybridRestKlient(any(), any(), any(), any()) }
            verify(exactly = 1) { factory.lagMaskinTilMaskinRestKlient(SCOPE, any(), any()) }
        }
    }

    @Test
    fun `timeouter fra properties sendes til fabrikken`() {
        // Arrange
        val runner =
            applicationContextRunner()
                .withBean(KlientTokenProvider::class.java, { KlientTokenProvider { "token" } })
                .withPropertyValues(
                    "familie.felles.klient.oppgave.connect-timeout=3s",
                    "familie.felles.klient.oppgave.read-timeout=7s",
                )
        val readTimeout = Duration.ofSeconds(7)
        val connectTimeout = Duration.ofSeconds(3)

        // Act
        runner.run { context ->
            // Assert
            assertThat(context.startupFailure).isNull()
            verify(exactly = 1) { factory.lagOboRestKlient(SCOPE, readTimeout, connectTimeout, any()) }
            verify(exactly = 1) { factory.lagHybridRestKlient(SCOPE, readTimeout, connectTimeout, any()) }
            verify(exactly = 1) { factory.lagMaskinTilMaskinRestKlient(SCOPE, readTimeout, connectTimeout) }
        }
    }

    @Test
    fun `konsument injiserer alle klientvarianter uten qualifier`() {
        // Arrange
        val runner =
            applicationContextRunner()
                .withBean(KlientTokenProvider::class.java, { KlientTokenProvider { "token" } })
                .withUserConfiguration(OppgaveKlientKonsumentKonfigurasjon::class.java)

        // Act
        runner.run { context ->
            // Assert
            assertThat(context.startupFailure).isNull()
            val konsument = context.getBean(OppgaveKlientKonsument::class.java)
            assertThat(konsument.oboKlient).isSameAs(context.getBean(OppgaveOboKlient::class.java))
            assertThat(konsument.hybridKlient).isSameAs(context.getBean(OppgaveHybridKlient::class.java))
            assertThat(konsument.maskinKlient).isSameAs(context.getBean(OppgaveMaskinKlient::class.java))
        }
    }

    @Test
    fun `ingen klienter oppretts når oppgave-klient er disabled i properties`() {
        // Arrange
        val disabledRunner =
            ApplicationContextRunner()
                .withConfiguration(AutoConfigurations.of(OppgaveKlientAutoConfiguration::class.java))
                .withPropertyValues("familie.felles.klient.oppgave.enabled=false")

        // Act
        disabledRunner.run { context ->
            // Assert
            assertThat(context.startupFailure).isNull()
            assertThat(context.getBeansOfType(OppgaveKlient::class.java)).isEmpty()
            assertThat(context.getBeansOfType(OppgaveOboKlient::class.java)).isEmpty()
            assertThat(context.getBeansOfType(OppgaveHybridKlient::class.java)).isEmpty()
            assertThat(context.getBeansOfType(OppgaveMaskinKlient::class.java)).isEmpty()
            assertThat(context.getBeansOfType(OppgaveKlientProperties::class.java)).isEmpty()
        }
    }

    @Test
    fun `retry properties bindes med retry-prefix`() {
        // Arrange
        val runner =
            applicationContextRunner().withPropertyValues(
                "familie.felles.klient.oppgave.retry.enabled=false",
                "familie.felles.klient.oppgave.retry.max-retries=3",
                "familie.felles.klient.oppgave.retry.delay=250ms",
            )

        // Act
        runner.run { context ->
            // Assert
            assertThat(context.startupFailure).isNull()
            val retry = context.getBean(OppgaveKlientProperties::class.java).retry
            assertThat(retry.enabled).isFalse()
            assertThat(retry.maxRetries).isEqualTo(3)
            assertThat(retry.delay).isEqualTo(Duration.ofMillis(250))
        }
    }

    @Test
    fun `retry-konfigurasjon med enabled false gir ett kall ved HTTP 503`() {
        // Arrange
        val antallKall = AtomicInteger()
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/") { exchange ->
            antallKall.incrementAndGet()
            exchange.sendResponseHeaders(503, -1)
            exchange.close()
        }
        server.start()

        try {
            val runner =
                applicationContextRunner().withPropertyValues(
                    "familie.felles.klient.oppgave.url=http://127.0.0.1:${server.address.port}",
                    "familie.felles.klient.oppgave.retry.enabled=false",
                    "familie.felles.klient.oppgave.retry.max-retries=3",
                    "familie.felles.klient.oppgave.retry.delay=250ms",
                )

            // Act
            runner.run { context ->
                assertThat(context.startupFailure).isNull()
                assertThrows<OppgaveException> {
                    context.getBean<OppgaveMaskinKlient>().finnOppgaver(FinnOppgaverRequest())
                }

                // Assert
                assertThat(antallKall.get()).isEqualTo(1)
            }
        } finally {
            server.stop(0)
        }
    }

    @ParameterizedTest
    @CsvSource(
        "max-retries, 0, maxRetries",
        "max-retries, 6, maxRetries",
        "delay, 0ms, delay",
        "delay, 1001ms, delay",
    )
    fun `ugyldige retry properties gir valideringsfeil ved oppstart`(
        property: String,
        value: String,
        validationPath: String,
    ) {
        // Arrange
        val runner =
            applicationContextRunner().withPropertyValues(
                "familie.felles.klient.oppgave.retry.$property=$value",
            )

        // Act
        runner.run { context ->
            // Assert
            val startupFailure = context.startupFailure ?: throw AssertionError("Expected startup failure")
            val causes = generateSequence(startupFailure) { it.cause }.toList()
            assertThat(causes.map { it::class.simpleName }).contains("BindValidationException")
            assertThat(causes.joinToString(" ") { it.message.orEmpty() })
                .contains("retry.$validationPath")
        }
    }

    @Test
    fun `manuell opprettelse av klient-beans erstatter automatisk opprettelse`() {
        // Arrange
        val oboKlient = OppgaveOboKlient(url, restClient)
        val hybridKlient = OppgaveHybridKlient(url, restClient)
        val maskinKlient = OppgaveMaskinKlient(url, restClient)

        // Act
        applicationContextRunner()
            .withBean(OppgaveOboKlient::class.java, { oboKlient })
            .withBean(OppgaveHybridKlient::class.java, { hybridKlient })
            .withBean(OppgaveMaskinKlient::class.java, { maskinKlient })
            .run { context ->
                // Assert
                assertThat(context.startupFailure).isNull()
                assertThat(context.getBean<OppgaveOboKlient>()).isSameAs(oboKlient)
                assertThat(context.getBean<OppgaveHybridKlient>()).isSameAs(hybridKlient)
                assertThat(context.getBean<OppgaveMaskinKlient>()).isSameAs(maskinKlient)
                verify(exactly = 0) { factory.lagOboRestKlient(any(), any(), any(), any()) }
                verify(exactly = 0) { factory.lagHybridRestKlient(any(), any(), any(), any()) }
                verify(exactly = 0) { factory.lagMaskinTilMaskinRestKlient(any(), any(), any()) }
            }
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = [" "])
    fun `oboKlient skal avvise kall uten token`(token: String?) {
        // Arrange
        val tokenSupplier = slot<() -> String>()
        every { factory.lagOboRestKlient(any(), any(), any(), capture(tokenSupplier)) } returns restClient
        val autoConfiguration =
            OppgaveKlientAutoConfiguration(
                OppgaveKlientProperties(),
                KlientProperties(PREPROD),
                factory,
            )

        // Act
        autoConfiguration.oppgaveOboKlient { token }
        val feil = assertThrows<IllegalStateException> { tokenSupplier.captured.invoke() }

        // Assert
        assertThat(feil.message).isEqualTo("Mangler brukertoken for OBO-kall mot Oppgave")
    }

    private fun applicationContextRunner() =
        ApplicationContextRunner()
            .withConfiguration(AutoConfigurations.of(OppgaveKlientAutoConfiguration::class.java))
            .withPropertyValues(
                "familie.felles.klient.miljo=PREPROD",
                "NAIS_TOKEN_ENDPOINT=https://token.test/token",
                "NAIS_TOKEN_EXCHANGE_ENDPOINT=https://token.test/exchange",
                "application.name=test-app",
            ).withBean(EntraIDRestClientFactory::class.java, { factory })

    private fun mockFactory() =
        mockk<EntraIDRestClientFactory> {
            every { lagOboRestKlient(any(), any(), any(), any()) } returns restClient
            every { lagHybridRestKlient(any(), any(), any(), any()) } returns restClient
            every { lagMaskinTilMaskinRestKlient(any(), any(), any()) } returns restClient
        }

    private companion object {
        const val SCOPE = "api://dev-fss.oppgavehandtering.oppgave/.default"
        val url: URI = URI.create("https://oppgave.test")
        val restClient: RestClient = RestClient.builder().requestFactory(ApacheRequestFactory.lag()).build()
    }
}

@Configuration(proxyBeanMethods = false)
@Import(OppgaveKlientKonsument::class)
private class OppgaveKlientKonsumentKonfigurasjon

private class OppgaveKlientKonsument(
    val oboKlient: OppgaveOboKlient,
    val hybridKlient: OppgaveHybridKlient,
    val maskinKlient: OppgaveMaskinKlient,
)
