package no.nav.familie.felles.klient.http

import org.apache.hc.client5.http.impl.DefaultHttpRequestRetryStrategy
import org.apache.hc.core5.http.HttpResponse
import org.apache.hc.core5.http.protocol.HttpContext
import org.springframework.boot.http.client.ClientHttpRequestFactoryBuilder
import org.springframework.boot.http.client.HttpClientSettings
import org.springframework.http.client.HttpComponentsClientHttpRequestFactory
import java.time.Duration

/**
 * Lager request factory for Apache HttpClient, som er felles HTTP-motor for klientene i familie-felles.
 *
 * Uten eksplisitt motor velger Spring motor ut fra hva appen tilfeldigvis har på classpath. Da varierer timeouts,
 * connection pool og nye forsøk fra app til app.
 *
 * Innstillinger som ikke er satt, får [STANDARD_CONNECT_TIMEOUT] og [STANDARD_READ_TIMEOUT]. Ellers gjelder
 * standardoppførselen til Apache HttpClient slik Spring Boot setter den opp: Hver klient har egen connection pool med
 * maks 5 forbindelser per tjeneste og 25 totalt, og redirects følges.
 *
 * Apache prøver ikke kall på nytt ved feilstatus som 429 og 503. Nye forsøk styres av klienten, for eksempel med
 * [no.nav.familie.felles.klient.retry.RetryKlient]. Idempotente kall som GET prøves likevel én gang til ved enkelte
 * I/O-feil, for eksempel når en gjenbrukt forbindelse er lukket. Timeout gir ikke nytt forsøk.
 *
 * Hvert kall lager en ny HttpClient med egen connection pool, så lag klienten én gang, for eksempel som en bønne.
 */
object ApacheRequestFactory {
    val STANDARD_CONNECT_TIMEOUT: Duration = Duration.ofSeconds(2)
    val STANDARD_READ_TIMEOUT: Duration = Duration.ofSeconds(60)

    private val standardInnstillinger =
        HttpClientSettings.defaults().withTimeouts(STANDARD_CONNECT_TIMEOUT, STANDARD_READ_TIMEOUT)

    private val builder =
        ClientHttpRequestFactoryBuilder
            .httpComponents()
            .withHttpClientCustomizer { it.setRetryStrategy(RetryKunVedIoFeil) }

    fun lag(innstillinger: HttpClientSettings = HttpClientSettings.defaults()): HttpComponentsClientHttpRequestFactory =
        builder.build(innstillinger.orElse(standardInnstillinger))

    private object RetryKunVedIoFeil : DefaultHttpRequestRetryStrategy() {
        override fun retryRequest(
            response: HttpResponse,
            execCount: Int,
            context: HttpContext?,
        ): Boolean = false
    }
}
