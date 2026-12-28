package no.nav.familie.oppgave.config

import no.nav.familie.felles.klient.KlientProperties
import no.nav.familie.felles.klient.KlientTokenProvider
import no.nav.familie.felles.tokenklient.entraid.EntraIDRestClientFactory
import no.nav.familie.oppgave.OppgaveHybridKlient
import no.nav.familie.oppgave.OppgaveMaskinKlient
import no.nav.familie.oppgave.OppgaveOboKlient
import org.springframework.boot.autoconfigure.AutoConfiguration
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty
import org.springframework.boot.context.properties.EnableConfigurationProperties
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Import
import java.net.URI

@AutoConfiguration
@ConditionalOnProperty(
    prefix = "familie.felles.klient.oppgave",
    name = ["enabled"],
    havingValue = "true",
    matchIfMissing = true,
)
@EnableConfigurationProperties(OppgaveKlientProperties::class, KlientProperties::class)
@Import(EntraIDRestClientFactory::class)
class OppgaveKlientAutoConfiguration(
    private val oppgaveKlientProperties: OppgaveKlientProperties,
    private val fellesKlientProperties: KlientProperties,
    private val entraIDRestClientFactory: EntraIDRestClientFactory,
) {
    @Bean
    @ConditionalOnBean(KlientTokenProvider::class)
    @ConditionalOnMissingBean(OppgaveOboKlient::class)
    fun oppgaveOboKlient(klientTokenProvider: KlientTokenProvider): OppgaveOboKlient =
        OppgaveOboKlient(
            url = url(),
            restClient =
                entraIDRestClientFactory.lagOboRestKlient(
                    scope(),
                    readTimeout = oppgaveKlientProperties.readTimeout,
                    connectTimeout = oppgaveKlientProperties.connectTimeout,
                ) {
                    klientTokenProvider.hentToken()?.takeIf(String::isNotBlank)
                        ?: throw IllegalStateException("Mangler brukertoken for OBO-kall mot Oppgave")
                },
            retryKlientProperties = oppgaveKlientProperties.retry,
        )

    @Bean
    @ConditionalOnBean(KlientTokenProvider::class)
    @ConditionalOnMissingBean(OppgaveHybridKlient::class)
    fun oppgaveHybridKlient(klientTokenProvider: KlientTokenProvider): OppgaveHybridKlient =
        OppgaveHybridKlient(
            url = url(),
            restClient =
                entraIDRestClientFactory.lagHybridRestKlient(
                    scope(),
                    readTimeout = oppgaveKlientProperties.readTimeout,
                    connectTimeout = oppgaveKlientProperties.connectTimeout,
                ) { klientTokenProvider.hentToken() },
            retryKlientProperties = oppgaveKlientProperties.retry,
        )

    @Bean
    @ConditionalOnMissingBean(OppgaveMaskinKlient::class)
    fun oppgaveMaskinKlient(): OppgaveMaskinKlient =
        OppgaveMaskinKlient(
            url = url(),
            restClient =
                entraIDRestClientFactory.lagMaskinTilMaskinRestKlient(
                    scope(),
                    readTimeout = oppgaveKlientProperties.readTimeout,
                    connectTimeout = oppgaveKlientProperties.connectTimeout,
                ),
            retryKlientProperties = oppgaveKlientProperties.retry,
        )

    private fun url(): URI = URI.create(oppgaveKlientProperties.hentUrl(fellesKlientProperties.miljo))

    private fun scope(): String = oppgaveKlientProperties.hentScope(fellesKlientProperties.miljo)
}
