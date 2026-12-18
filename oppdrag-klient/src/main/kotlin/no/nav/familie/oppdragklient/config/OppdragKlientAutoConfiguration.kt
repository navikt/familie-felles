package no.nav.familie.oppdragklient.config

import no.nav.familie.felles.klient.KlientProperties
import no.nav.familie.felles.klient.KlientTokenProvider
import no.nav.familie.felles.tokenklient.entraid.EntraIDRestClientFactory
import no.nav.familie.oppdragklient.AvstemmingMaskinKlient
import no.nav.familie.oppdragklient.OppdragHybridKlient
import no.nav.familie.oppdragklient.SimuleringHybridKlient
import no.nav.familie.oppdragklient.samhandler.SamhandlerHybridKlient
import org.springframework.boot.autoconfigure.AutoConfiguration
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty
import org.springframework.boot.context.properties.EnableConfigurationProperties
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Import
import org.springframework.web.client.RestClient
import java.net.URI
import java.time.Duration

@AutoConfiguration
@ConditionalOnProperty(
    prefix = "familie.felles.klient.oppdrag",
    name = ["enabled"],
    havingValue = "true",
    matchIfMissing = true,
)
@EnableConfigurationProperties(OppdragKlientProperties::class, KlientProperties::class)
@Import(EntraIDRestClientFactory::class)
class OppdragKlientAutoConfiguration(
    private val properties: OppdragKlientProperties,
    private val fellesKlientProperties: KlientProperties,
    private val entraIDRestClientFactory: EntraIDRestClientFactory,
) {
    @Bean
    @ConditionalOnBean(KlientTokenProvider::class)
    @ConditionalOnMissingBean(OppdragHybridKlient::class)
    fun oppdragHybridKlient(klientTokenProvider: KlientTokenProvider): OppdragHybridKlient =
        OppdragHybridKlient(url(), hybrid(klientTokenProvider, properties.readTimeout), fagsystem(), properties.retry)

    @Bean
    @ConditionalOnBean(KlientTokenProvider::class)
    @ConditionalOnMissingBean(SimuleringHybridKlient::class)
    fun simuleringHybridKlient(klientTokenProvider: KlientTokenProvider): SimuleringHybridKlient =
        SimuleringHybridKlient(url(), hybrid(klientTokenProvider, properties.simuleringReadTimeout), fagsystem(), properties.retry)

    @Bean
    @ConditionalOnMissingBean(AvstemmingMaskinKlient::class)
    fun avstemmingMaskinKlient(): AvstemmingMaskinKlient =
        AvstemmingMaskinKlient(url(), maskin(properties.avstemmingReadTimeout), fagsystem())

    @Bean
    @ConditionalOnBean(KlientTokenProvider::class)
    @ConditionalOnMissingBean(SamhandlerHybridKlient::class)
    fun samhandlerHybridKlient(klientTokenProvider: KlientTokenProvider): SamhandlerHybridKlient =
        SamhandlerHybridKlient(url(), hybrid(klientTokenProvider, properties.readTimeout), properties.retry)

    private fun hybrid(
        klientTokenProvider: KlientTokenProvider,
        readTimeout: Duration,
    ): RestClient =
        entraIDRestClientFactory.lagHybridRestKlient(scope(), readTimeout, properties.connectTimeout) {
            klientTokenProvider.hentToken()
        }

    private fun maskin(readTimeout: Duration): RestClient =
        entraIDRestClientFactory.lagMaskinTilMaskinRestKlient(scope(), readTimeout, properties.connectTimeout)

    private fun url(): URI = URI.create(properties.hentUrl())

    private fun scope(): String = properties.hentScope(fellesKlientProperties.miljo)

    private fun fagsystem(): String = properties.hentFagsystem()
}
