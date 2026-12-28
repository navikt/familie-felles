package no.nav.familie.oppdragklient.config

import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import io.mockk.verify
import no.nav.familie.felles.klient.KlientTokenProvider
import no.nav.familie.felles.tokenklient.entraid.EntraIDRestClientFactory
import no.nav.familie.oppdragklient.AvstemmingKlient
import no.nav.familie.oppdragklient.AvstemmingMaskinKlient
import no.nav.familie.oppdragklient.OppdragHybridKlient
import no.nav.familie.oppdragklient.OppdragKlient
import no.nav.familie.oppdragklient.SimuleringHybridKlient
import no.nav.familie.oppdragklient.SimuleringKlient
import no.nav.familie.oppdragklient.samhandler.SamhandlerHybridKlient
import no.nav.familie.oppdragklient.samhandler.SamhandlerKlient
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource
import org.springframework.beans.factory.getBean
import org.springframework.boot.autoconfigure.AutoConfigurations
import org.springframework.boot.test.context.runner.ApplicationContextRunner
import org.springframework.context.annotation.Configuration
import org.springframework.context.annotation.Import
import org.springframework.web.client.RestClient
import java.net.URI
import java.time.Duration

class OppdragKlientAutoConfigurationTest {
    private val factory = mockFactory()

    @Test
    fun `hybridklienter og avstemming som maskin opprettes med riktig scope når det finnes en KlientTokenProvider`() {
        // Arrange
        val token = "token-fra-provider"
        val hybridTokenSupplier = slot<() -> String?>()
        every { factory.lagHybridRestKlient(any(), any(), any(), capture(hybridTokenSupplier)) } returns restClient

        // Act
        applicationContextRunner()
            .withBean(KlientTokenProvider::class.java, { KlientTokenProvider { token } })
            .run { context ->
                // Assert
                assertThat(context.startupFailure).isNull()
                assertThat(context.getBeansOfType(OppdragKlient::class.java).keys)
                    .containsExactly("oppdragHybridKlient")
                assertThat(context.getBeansOfType(SimuleringKlient::class.java).keys)
                    .containsExactly("simuleringHybridKlient")
                assertThat(context.getBeansOfType(SamhandlerKlient::class.java).keys)
                    .containsExactly("samhandlerHybridKlient")
                assertThat(context.getBeansOfType(AvstemmingKlient::class.java).keys).containsExactly("avstemmingMaskinKlient")
                ALLE_BEANS.forEach { navn ->
                    assertThat(context.beanFactory.getBeanDefinition(navn).isPrimary).isFalse()
                }
                verify(exactly = 0) { factory.lagOboRestKlient(any(), any(), any(), any()) }
                verify(exactly = 3) { factory.lagHybridRestKlient(SCOPE, any(), any(), any()) }
                verify(exactly = 1) { factory.lagMaskinTilMaskinRestKlient(SCOPE, any(), any()) }
                assertThat(hybridTokenSupplier.captured.invoke()).isEqualTo(token)
            }
    }

    @Test
    fun `bare avstemming opprettes når det ikke finnes en KlientTokenProvider`() {
        // Act
        applicationContextRunner().run { context ->
            // Assert
            assertThat(context.startupFailure).isNull()
            assertThat(context.getBeansOfType(OppdragKlient::class.java)).isEmpty()
            assertThat(context.getBeansOfType(SimuleringKlient::class.java)).isEmpty()
            assertThat(context.getBeansOfType(SamhandlerKlient::class.java)).isEmpty()
            assertThat(context.getBeansOfType(AvstemmingKlient::class.java).keys).containsExactly("avstemmingMaskinKlient")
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
                    "familie.felles.klient.oppdrag.connect-timeout=3s",
                    "familie.felles.klient.oppdrag.read-timeout=11s",
                    "familie.felles.klient.oppdrag.simulering-read-timeout=22s",
                    "familie.felles.klient.oppdrag.avstemming-read-timeout=33s",
                )
        val connectTimeout = Duration.ofSeconds(3)

        // Act
        runner.run { context ->
            // Assert
            assertThat(context.startupFailure).isNull()
            verify(exactly = 2) { factory.lagHybridRestKlient(SCOPE, Duration.ofSeconds(11), connectTimeout, any()) }
            verify(exactly = 1) { factory.lagHybridRestKlient(SCOPE, Duration.ofSeconds(22), connectTimeout, any()) }
            verify(exactly = 1) { factory.lagMaskinTilMaskinRestKlient(SCOPE, Duration.ofSeconds(33), connectTimeout) }
        }
    }

    @Test
    fun `konsument injiserer konkrete varianter uten qualifier`() {
        // Arrange
        val runner =
            applicationContextRunner()
                .withBean(KlientTokenProvider::class.java, { KlientTokenProvider { "token" } })
                .withUserConfiguration(KonsumentKonfigurasjon::class.java)

        // Act
        runner.run { context ->
            // Assert
            assertThat(context.startupFailure).isNull()
            val konsument = context.getBean<Konsument>()
            assertThat(konsument.oppdragKlient).isSameAs(context.getBean<OppdragHybridKlient>())
            assertThat(konsument.simuleringKlient).isSameAs(context.getBean<SimuleringHybridKlient>())
            assertThat(konsument.samhandlerKlient).isSameAs(context.getBean<SamhandlerHybridKlient>())
            assertThat(konsument.avstemmingKlient).isSameAs(context.getBean<AvstemmingMaskinKlient>())
        }
    }

    @Test
    fun `ingen klienter opprettes når oppdrag-klient er disabled`() {
        // Act
        ApplicationContextRunner()
            .withConfiguration(AutoConfigurations.of(OppdragKlientAutoConfiguration::class.java))
            .withPropertyValues("familie.felles.klient.oppdrag.enabled=false")
            .run { context ->
                // Assert
                assertThat(context.startupFailure).isNull()
                assertThat(context.getBeansOfType(OppdragKlient::class.java)).isEmpty()
                assertThat(context.getBeansOfType(AvstemmingKlient::class.java)).isEmpty()
                assertThat(context.getBeansOfType(OppdragKlientProperties::class.java)).isEmpty()
            }
    }

    @ParameterizedTest
    @ValueSource(strings = ["", "itgs", "IT GS", "../BA"])
    fun `ugyldig fagsystem stopper oppstarten`(fagsystem: String) {
        // Act
        applicationContextRunner(fagsystem = fagsystem).run { context ->
            // Assert
            assertThat(context.startupFailure).isNotNull()
        }
    }

    @Test
    fun `manglende fagsystem stopper oppstarten`() {
        // Act
        applicationContextRunner(fagsystem = null).run { context ->
            // Assert
            assertThat(context.startupFailure).isNotNull()
        }
    }

    @Test
    fun `egen bean av én konkret type erstatter bare den varianten`() {
        // Arrange
        val egenKlient = OppdragHybridKlient(URI.create("https://oppdrag.test"), restClient, "ITGS")

        // Act
        applicationContextRunner()
            .withBean(KlientTokenProvider::class.java, { KlientTokenProvider { "token" } })
            .withBean(OppdragHybridKlient::class.java, { egenKlient })
            .run { context ->
                // Assert
                assertThat(context.startupFailure).isNull()
                assertThat(context.getBean<OppdragHybridKlient>()).isSameAs(egenKlient)
                assertThat(context.getBeansOfType(SimuleringHybridKlient::class.java)).hasSize(1)
                verify(exactly = 2) { factory.lagHybridRestKlient(SCOPE, any(), any(), any()) }
                verify(exactly = 1) { factory.lagMaskinTilMaskinRestKlient(SCOPE, any(), any()) }
            }
    }

    private fun applicationContextRunner(fagsystem: String? = "ITGS"): ApplicationContextRunner {
        val properties =
            listOfNotNull(
                "familie.felles.klient.miljo=PREPROD",
                fagsystem?.let { "familie.felles.klient.oppdrag.fagsystem=$it" },
                "NAIS_TOKEN_ENDPOINT=https://token.test/token",
                "NAIS_TOKEN_EXCHANGE_ENDPOINT=https://token.test/exchange",
                "application.name=test-app",
            )
        return ApplicationContextRunner()
            .withConfiguration(AutoConfigurations.of(OppdragKlientAutoConfiguration::class.java))
            .withPropertyValues(*properties.toTypedArray())
            .withBean(EntraIDRestClientFactory::class.java, { factory })
    }

    private fun mockFactory() =
        mockk<EntraIDRestClientFactory> {
            every { lagHybridRestKlient(any(), any(), any(), any()) } returns restClient
            every { lagMaskinTilMaskinRestKlient(any(), any(), any()) } returns restClient
        }

    private companion object {
        const val SCOPE = "api://dev-gcp.teamfamilie.familie-oppdrag-backend/.default"
        val restClient: RestClient = RestClient.builder().build()
        val ALLE_BEANS =
            listOf(
                "oppdragHybridKlient",
                "simuleringHybridKlient",
                "avstemmingMaskinKlient",
                "samhandlerHybridKlient",
            )
    }
}

@Configuration(proxyBeanMethods = false)
@Import(Konsument::class)
private class KonsumentKonfigurasjon

private class Konsument(
    val oppdragKlient: OppdragHybridKlient,
    val simuleringKlient: SimuleringHybridKlient,
    val samhandlerKlient: SamhandlerHybridKlient,
    val avstemmingKlient: AvstemmingMaskinKlient,
)
