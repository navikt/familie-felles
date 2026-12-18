package no.nav.familie.felles.tokenklient.entraid

import no.nav.familie.felles.klient.http.ApacheRequestFactory
import no.nav.familie.log.interceptor.ConsumerIdClientInterceptor
import no.nav.familie.log.interceptor.MdcValuesPropagatingClientInterceptor
import org.springframework.boot.http.client.HttpClientSettings
import org.springframework.context.annotation.Import
import org.springframework.http.client.ClientHttpRequestInterceptor
import org.springframework.stereotype.Component
import org.springframework.web.client.RestClient
import java.time.Duration

/**
 * Lager [RestClient] med Entra ID-token. Klientene bruker Apache HttpClient, se [ApacheRequestFactory].
 *
 * Timeout velges i denne rekkefølgen:
 * 1. `readTimeout` og `connectTimeout` sendt inn til fabrikkmetoden.
 * 2. `spring.http.clients.read-timeout` og `spring.http.clients.connect-timeout` i appen.
 * 3. [ApacheRequestFactory.STANDARD_READ_TIMEOUT] og [ApacheRequestFactory.STANDARD_CONNECT_TIMEOUT].
 *
 * Øvrige `spring.http.clients.*`-innstillinger, som redirects og SSL-bundle, gjelder også. Uten
 * `spring.http.clients.redirects` følger klientene ikke redirects. Motoren er alltid Apache HttpClient, uavhengig av
 * `spring.http.clients.imperative.factory`.
 *
 * Metodene uten `readTimeout` er beholdt fra før timeout kunne sendes inn, slik at eksisterende kall og mocks virker.
 */
@Component
@Import(
    EntraIDClient::class,
    ConsumerIdClientInterceptor::class,
    MdcValuesPropagatingClientInterceptor::class,
)
class EntraIDRestClientFactory(
    private val entraIDClient: EntraIDClient,
    private val consumerIdClientInterceptor: ConsumerIdClientInterceptor,
    private val mdcValuesPropagatingClientInterceptor: MdcValuesPropagatingClientInterceptor,
    private val appInnstillinger: HttpClientSettings? = null,
) {
    fun lagMaskinTilMaskinRestKlient(target: String): RestClient = lagMaskinTilMaskinRestKlient(target, readTimeout = null)

    fun lagMaskinTilMaskinRestKlient(
        target: String,
        readTimeout: Duration?,
        connectTimeout: Duration? = null,
    ): RestClient = lagRestKlient(MaskinTilMaskinTokenInterceptor(entraIDClient, target), readTimeout, connectTimeout)

    fun lagOboRestKlient(
        target: String,
        tokenSupplier: () -> String,
    ): RestClient = lagOboRestKlient(target, readTimeout = null, tokenSupplier = tokenSupplier)

    fun lagOboRestKlient(
        target: String,
        readTimeout: Duration?,
        connectTimeout: Duration? = null,
        tokenSupplier: () -> String,
    ): RestClient = lagRestKlient(OboInterceptor(entraIDClient, target, tokenSupplier), readTimeout, connectTimeout)

    fun lagHybridRestKlient(
        target: String,
        tokenSupplier: () -> String?,
    ): RestClient = lagHybridRestKlient(target, readTimeout = null, tokenSupplier = tokenSupplier)

    fun lagHybridRestKlient(
        target: String,
        readTimeout: Duration?,
        connectTimeout: Duration? = null,
        tokenSupplier: () -> String?,
    ): RestClient = lagRestKlient(MaskinTilMaskinEllerOboInterceptor(entraIDClient, target, tokenSupplier), readTimeout, connectTimeout)

    private fun lagRestKlient(
        tokenInterceptor: ClientHttpRequestInterceptor,
        readTimeout: Duration?,
        connectTimeout: Duration?,
    ): RestClient =
        RestClient
            .builder()
            .requestFactory(
                ApacheRequestFactory.lag(
                    HttpClientSettings.defaults().withTimeouts(connectTimeout, readTimeout).orElse(appInnstillinger),
                ),
            ).requestInterceptor(consumerIdClientInterceptor)
            .requestInterceptor(mdcValuesPropagatingClientInterceptor)
            .requestInterceptor(tokenInterceptor)
            .build()
}
