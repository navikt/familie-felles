package no.nav.familie.felles.klient.http

import org.apache.hc.client5.http.impl.DefaultHttpRequestRetryStrategy
import org.apache.hc.core5.http.HttpRequest
import org.apache.hc.core5.http.HttpResponse
import org.apache.hc.core5.http.Method
import org.apache.hc.core5.http.protocol.HttpContext
import org.springframework.boot.http.client.ClientHttpRequestFactoryBuilder
import org.springframework.boot.http.client.HttpClientSettings
import org.springframework.boot.http.client.HttpRedirects
import org.springframework.http.client.HttpComponentsClientHttpRequestFactory
import java.time.Duration
import java.util.concurrent.TimeUnit

/**
 * Lager request factory for Apache HttpClient, som er felles HTTP-motor for klientene i familie-felles.
 *
 * Uten eksplisitt motor velger Spring motor ut fra hva appen tilfeldigvis har på classpath. Da varierer timeouts,
 * connection pool og nye forsøk fra app til app.
 *
 * Innstillinger som ikke er satt, får [STANDARD_CONNECT_TIMEOUT] og [STANDARD_READ_TIMEOUT]. Hver klient har egen
 * connection pool med maks [MAKS_FORBINDELSER_PER_TJENESTE] forbindelser per tjeneste og [MAKS_FORBINDELSER_TOTALT]
 * totalt. Er alle opptatt, venter kallet på ledig forbindelse i maks connect-timeout.
 *
 * Klienten følger ikke redirects, med mindre innstillingene sier noe annet, for eksempel via
 * `spring.http.clients.redirects`. Den lagrer ikke cookies, så cookies fra ett svar sendes ikke med i senere kall.
 *
 * Apache prøver ikke kall på nytt ved feilstatus som 429 og 503. Nye forsøk styres av klienten, for eksempel med
 * [no.nav.familie.felles.klient.retry.RetryKlient]. Trygge kall som GET, HEAD og OPTIONS prøves likevel én gang til
 * ved enkelte I/O-feil, for eksempel når en gjenbrukt forbindelse er lukket. Timeout gir ikke nytt forsøk, og det gjør
 * heller ikke kall som kan endre data, som POST, PUT og DELETE.
 *
 * Hvert kall lager en ny HttpClient med egen connection pool, så lag klienten én gang, for eksempel som en bønne.
 */
object ApacheRequestFactory {
    val STANDARD_CONNECT_TIMEOUT: Duration = Duration.ofSeconds(2)
    val STANDARD_READ_TIMEOUT: Duration = Duration.ofSeconds(60)
    const val MAKS_FORBINDELSER_PER_TJENESTE = 64
    const val MAKS_FORBINDELSER_TOTALT = 128

    private val standardInnstillinger =
        HttpClientSettings
            .defaults()
            .withTimeouts(STANDARD_CONNECT_TIMEOUT, STANDARD_READ_TIMEOUT)
            .withRedirects(HttpRedirects.DONT_FOLLOW)

    fun lag(innstillinger: HttpClientSettings = HttpClientSettings.defaults()): HttpComponentsClientHttpRequestFactory {
        val faktiskeInnstillinger = innstillinger.orElse(standardInnstillinger)
        val ventetidPåForbindelse = faktiskeInnstillinger.connectTimeout() ?: STANDARD_CONNECT_TIMEOUT

        return ClientHttpRequestFactoryBuilder
            .httpComponents()
            .withHttpClientCustomizer { it.setRetryStrategy(RetryKunVedIoFeil).disableCookieManagement() }
            .withConnectionManagerCustomizer {
                it.setMaxConnPerRoute(MAKS_FORBINDELSER_PER_TJENESTE).setMaxConnTotal(MAKS_FORBINDELSER_TOTALT)
            }.withDefaultRequestConfigCustomizer {
                it.setConnectionRequestTimeout(ventetidPåForbindelse.toMillis(), TimeUnit.MILLISECONDS)
            }.build(faktiskeInnstillinger)
    }

    private object RetryKunVedIoFeil : DefaultHttpRequestRetryStrategy() {
        override fun retryRequest(
            response: HttpResponse,
            execCount: Int,
            context: HttpContext?,
        ): Boolean = false

        override fun handleAsIdempotent(request: HttpRequest): Boolean = Method.isSafe(request.method)
    }
}
