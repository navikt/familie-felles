package no.nav.familie.oppdragklient.config

import no.nav.familie.felles.klient.KlientProperties
import no.nav.familie.felles.klient.KlientTokenProvider
import no.nav.familie.felles.tokenklient.entraid.EntraIDRestClientFactory
import no.nav.familie.oppdragklient.AvstemmingMaskinKlient
import no.nav.familie.oppdragklient.OppdragHybridKlient
import no.nav.familie.oppdragklient.OppdragMaskinKlient
import no.nav.familie.oppdragklient.OppdragOboKlient
import no.nav.familie.oppdragklient.SimuleringHybridKlient
import no.nav.familie.oppdragklient.SimuleringMaskinKlient
import no.nav.familie.oppdragklient.SimuleringOboKlient
import no.nav.familie.oppdragklient.samhandler.SamhandlerHybridKlient
import no.nav.familie.oppdragklient.samhandler.SamhandlerMaskinKlient
import no.nav.familie.oppdragklient.samhandler.SamhandlerOboKlient
import org.springframework.boot.autoconfigure.AutoConfiguration
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty
import org.springframework.boot.context.properties.EnableConfigurationProperties
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Import
import org.springframework.http.client.JdkClientHttpRequestFactory
import org.springframework.web.client.RestClient
import java.net.URI
import java.net.http.HttpClient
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
    @ConditionalOnMissingBean(OppdragOboKlient::class)
    fun oppdragOboKlient(klientTokenProvider: KlientTokenProvider): OppdragOboKlient =
        OppdragOboKlient(url(), obo(klientTokenProvider, properties.readTimeout), fagsystem(), properties.retry)

    @Bean
    @ConditionalOnBean(KlientTokenProvider::class)
    @ConditionalOnMissingBean(OppdragHybridKlient::class)
    fun oppdragHybridKlient(klientTokenProvider: KlientTokenProvider): OppdragHybridKlient =
        OppdragHybridKlient(url(), hybrid(klientTokenProvider, properties.readTimeout), fagsystem(), properties.retry)

    @Bean
    @ConditionalOnMissingBean(OppdragMaskinKlient::class)
    fun oppdragMaskinKlient(): OppdragMaskinKlient =
        OppdragMaskinKlient(url(), maskin(properties.readTimeout), fagsystem(), properties.retry)

    @Bean
    @ConditionalOnBean(KlientTokenProvider::class)
    @ConditionalOnMissingBean(SimuleringOboKlient::class)
    fun simuleringOboKlient(klientTokenProvider: KlientTokenProvider): SimuleringOboKlient =
        SimuleringOboKlient(url(), obo(klientTokenProvider, properties.simuleringReadTimeout), fagsystem(), properties.retry)

    @Bean
    @ConditionalOnBean(KlientTokenProvider::class)
    @ConditionalOnMissingBean(SimuleringHybridKlient::class)
    fun simuleringHybridKlient(klientTokenProvider: KlientTokenProvider): SimuleringHybridKlient =
        SimuleringHybridKlient(url(), hybrid(klientTokenProvider, properties.simuleringReadTimeout), fagsystem(), properties.retry)

    @Bean
    @ConditionalOnMissingBean(SimuleringMaskinKlient::class)
    fun simuleringMaskinKlient(): SimuleringMaskinKlient =
        SimuleringMaskinKlient(url(), maskin(properties.simuleringReadTimeout), fagsystem(), properties.retry)

    @Bean
    @ConditionalOnMissingBean(AvstemmingMaskinKlient::class)
    fun avstemmingMaskinKlient(): AvstemmingMaskinKlient =
        AvstemmingMaskinKlient(url(), maskin(properties.avstemmingReadTimeout), fagsystem())

    @Bean
    @ConditionalOnBean(KlientTokenProvider::class)
    @ConditionalOnMissingBean(SamhandlerOboKlient::class)
    fun samhandlerOboKlient(klientTokenProvider: KlientTokenProvider): SamhandlerOboKlient =
        SamhandlerOboKlient(url(), obo(klientTokenProvider, properties.readTimeout), properties.retry)

    @Bean
    @ConditionalOnBean(KlientTokenProvider::class)
    @ConditionalOnMissingBean(SamhandlerHybridKlient::class)
    fun samhandlerHybridKlient(klientTokenProvider: KlientTokenProvider): SamhandlerHybridKlient =
        SamhandlerHybridKlient(url(), hybrid(klientTokenProvider, properties.readTimeout), properties.retry)

    @Bean
    @ConditionalOnMissingBean(SamhandlerMaskinKlient::class)
    fun samhandlerMaskinKlient(): SamhandlerMaskinKlient = SamhandlerMaskinKlient(url(), maskin(properties.readTimeout), properties.retry)

    private fun obo(
        klientTokenProvider: KlientTokenProvider,
        readTimeout: Duration,
    ): RestClient =
        konfigurerRestClient(
            entraIDRestClientFactory.lagOboRestKlient(scope()) {
                klientTokenProvider.hentToken()?.takeIf(String::isNotBlank)
                    ?: throw IllegalStateException("Mangler brukertoken for OBO-kall mot familie-oppdrag-backend")
            },
            readTimeout,
        )

    private fun hybrid(
        klientTokenProvider: KlientTokenProvider,
        readTimeout: Duration,
    ): RestClient =
        konfigurerRestClient(
            entraIDRestClientFactory.lagHybridRestKlient(scope()) { klientTokenProvider.hentToken() },
            readTimeout,
        )

    private fun maskin(readTimeout: Duration): RestClient =
        konfigurerRestClient(entraIDRestClientFactory.lagMaskinTilMaskinRestKlient(scope()), readTimeout)

    private fun url(): URI = URI.create(properties.hentUrl())

    private fun scope(): String = properties.hentScope(fellesKlientProperties.miljo)

    private fun fagsystem(): String = properties.hentFagsystem()

    private fun konfigurerRestClient(
        restClient: RestClient,
        readTimeout: Duration,
    ): RestClient =
        restClient
            .mutate()
            .requestFactory(
                JdkClientHttpRequestFactory(
                    HttpClient
                        .newBuilder()
                        .connectTimeout(properties.connectTimeout)
                        .followRedirects(HttpClient.Redirect.NEVER)
                        .build(),
                ).apply {
                    setReadTimeout(readTimeout)
                },
            ).build()
}
