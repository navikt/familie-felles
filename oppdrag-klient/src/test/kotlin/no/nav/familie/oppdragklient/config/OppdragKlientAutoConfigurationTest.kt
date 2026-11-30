package no.nav.familie.oppdragklient.config

import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import io.mockk.verify
import no.nav.familie.felles.klient.KlientMiljø.PREPROD
import no.nav.familie.felles.klient.KlientProperties
import no.nav.familie.felles.klient.KlientTokenProvider
import no.nav.familie.felles.tokenklient.entraid.EntraIDRestClientFactory
import no.nav.familie.oppdragklient.AvstemmingKlient
import no.nav.familie.oppdragklient.AvstemmingMaskinKlient
import no.nav.familie.oppdragklient.OppdragHybridKlient
import no.nav.familie.oppdragklient.OppdragKlient
import no.nav.familie.oppdragklient.OppdragMaskinKlient
import no.nav.familie.oppdragklient.OppdragOboKlient
import no.nav.familie.oppdragklient.SimuleringHybridKlient
import no.nav.familie.oppdragklient.SimuleringKlient
import no.nav.familie.oppdragklient.SimuleringMaskinKlient
import no.nav.familie.oppdragklient.SimuleringOboKlient
import no.nav.familie.oppdragklient.samhandler.SamhandlerHybridKlient
import no.nav.familie.oppdragklient.samhandler.SamhandlerKlient
import no.nav.familie.oppdragklient.samhandler.SamhandlerMaskinKlient
import no.nav.familie.oppdragklient.samhandler.SamhandlerOboKlient
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.NullAndEmptySource
import org.junit.jupiter.params.provider.ValueSource
import org.springframework.beans.factory.getBean
import org.springframework.boot.autoconfigure.AutoConfigurations
import org.springframework.boot.test.context.runner.ApplicationContextRunner
import org.springframework.context.annotation.Configuration
import org.springframework.context.annotation.Import
import org.springframework.web.client.RestClient
import java.net.URI

class OppdragKlientAutoConfigurationTest {
    private val factory = mockFactory()

    @Test
    fun `alle varianter opprettes med riktig scope når det finnes en KlientTokenProvider, avstemming bare som maskin`() {
        // Arrange
        val token = "token-fra-provider"
        val oboTokenSupplier = slot<() -> String>()
        val hybridTokenSupplier = slot<() -> String?>()
        every { factory.lagOboRestKlient(any(), capture(oboTokenSupplier)) } returns restClient
        every { factory.lagHybridRestKlient(any(), capture(hybridTokenSupplier)) } returns restClient

        // Act
        applicationContextRunner()
            .withBean(KlientTokenProvider::class.java, { KlientTokenProvider { token } })
            .run { context ->
                // Assert
                assertThat(context.startupFailure).isNull()
                assertThat(context.getBeansOfType(OppdragKlient::class.java).keys)
                    .containsExactlyInAnyOrder("oppdragOboKlient", "oppdragHybridKlient", "oppdragMaskinKlient")
                assertThat(context.getBeansOfType(SimuleringKlient::class.java).keys)
                    .containsExactlyInAnyOrder("simuleringOboKlient", "simuleringHybridKlient", "simuleringMaskinKlient")
                assertThat(context.getBeansOfType(SamhandlerKlient::class.java).keys)
                    .containsExactlyInAnyOrder("samhandlerOboKlient", "samhandlerHybridKlient", "samhandlerMaskinKlient")
                assertThat(context.getBeansOfType(AvstemmingKlient::class.java).keys).containsExactly("avstemmingMaskinKlient")
                ALLE_BEANS.forEach { navn ->
                    assertThat(context.beanFactory.getBeanDefinition(navn).isPrimary).isFalse()
                }
                verify(exactly = 3) { factory.lagOboRestKlient(SCOPE, any()) }
                verify(exactly = 3) { factory.lagHybridRestKlient(SCOPE, any()) }
                verify(exactly = 4) { factory.lagMaskinTilMaskinRestKlient(SCOPE) }
                assertThat(oboTokenSupplier.captured.invoke()).isEqualTo(token)
                assertThat(hybridTokenSupplier.captured.invoke()).isEqualTo(token)
            }
    }

    @Test
    fun `bare maskinklienter opprettes når det ikke finnes en KlientTokenProvider`() {
        // Act
        applicationContextRunner().run { context ->
            // Assert
            assertThat(context.startupFailure).isNull()
            assertThat(context.getBeansOfType(OppdragKlient::class.java).keys).containsExactly("oppdragMaskinKlient")
            assertThat(context.getBeansOfType(SimuleringKlient::class.java).keys).containsExactly("simuleringMaskinKlient")
            assertThat(context.getBeansOfType(SamhandlerKlient::class.java).keys).containsExactly("samhandlerMaskinKlient")
            assertThat(context.getBeansOfType(AvstemmingKlient::class.java).keys).containsExactly("avstemmingMaskinKlient")
            verify(exactly = 0) { factory.lagOboRestKlient(any(), any()) }
            verify(exactly = 0) { factory.lagHybridRestKlient(any(), any()) }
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
        val egenKlient = OppdragMaskinKlient(URI.create("https://oppdrag.test"), restClient, "ITGS")

        // Act
        applicationContextRunner()
            .withBean(OppdragMaskinKlient::class.java, { egenKlient })
            .run { context ->
                // Assert
                assertThat(context.startupFailure).isNull()
                assertThat(context.getBean<OppdragMaskinKlient>()).isSameAs(egenKlient)
                assertThat(context.getBeansOfType(SimuleringMaskinKlient::class.java)).hasSize(1)
                verify(exactly = 3) { factory.lagMaskinTilMaskinRestKlient(SCOPE) }
            }
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = [" "])
    fun `obo-klient avviser kall uten brukertoken`(token: String?) {
        // Arrange
        val tokenSupplier = slot<() -> String>()
        every { factory.lagOboRestKlient(any(), capture(tokenSupplier)) } returns restClient
        val autoConfiguration =
            OppdragKlientAutoConfiguration(OppdragKlientProperties(fagsystem = "ITGS"), KlientProperties(PREPROD), factory)

        // Act
        autoConfiguration.oppdragOboKlient { token }
        val feil = assertThrows<IllegalStateException> { tokenSupplier.captured.invoke() }

        // Assert
        assertThat(feil.message).isEqualTo("Mangler brukertoken for OBO-kall mot familie-oppdrag-backend")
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
            every { lagOboRestKlient(any(), any()) } returns restClient
            every { lagHybridRestKlient(any(), any()) } returns restClient
            every { lagMaskinTilMaskinRestKlient(any()) } returns restClient
        }

    private companion object {
        const val SCOPE = "api://dev-gcp.teamfamilie.familie-oppdrag-backend/.default"
        val restClient: RestClient = RestClient.builder().build()
        val ALLE_BEANS =
            listOf(
                "oppdragOboKlient",
                "oppdragHybridKlient",
                "oppdragMaskinKlient",
                "simuleringOboKlient",
                "simuleringHybridKlient",
                "simuleringMaskinKlient",
                "avstemmingMaskinKlient",
                "samhandlerOboKlient",
                "samhandlerHybridKlient",
                "samhandlerMaskinKlient",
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
