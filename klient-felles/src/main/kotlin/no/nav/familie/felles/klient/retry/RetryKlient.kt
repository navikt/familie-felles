package no.nav.familie.felles.klient.retry

import org.springframework.core.retry.RetryException
import org.springframework.core.retry.RetryPolicy
import org.springframework.core.retry.RetryTemplate
import org.springframework.web.client.RestClientResponseException
import java.util.function.Predicate
import java.util.function.Supplier

/**
 * Baseklasse for klienter som gjentar kall ved midlertidige feil. Arv fra klassen og pakk kallet inn i [kallMedRetry].
 *
 * Som standard gjentas kall som feiler med HTTP 502, 503 eller 504. Send inn et eget [predicate] for å endre hvilke feil
 * som gir nytt forsøk. Predikatet må bare slippe gjennom feil der kallet garantert ikke er utført hos tjenesten. En
 * timeout betyr for eksempel ikke at kallet ble avvist, så et nytt forsøk kan utføre det to ganger.
 *
 * Ventetiden dobles for hvert forsøk, med [RetryKlientProperties.delay] som første ventetid og ingen øvre grense.
 * Jitteren starter på `delay / 2` og dobles også, men ventetiden blir aldri kortere enn `delay`. Med `delay = 100ms`
 * venter klienten 100–150 ms før første nye forsøk, 100–300 ms før det andre og 200–600 ms før det tredje.
 *
 * Bare feilen på toppnivå vurderes. Feilen kan komme fra tjenesten eller fra en interceptor på `RestClient`, for
 * eksempel tokenhenting. Hvert nytt forsøk kjører hele kallet på nytt, så interceptorene må tåle å bli kjørt flere
 * ganger. Bruk bare for kall uten bivirkninger.
 *
 * Spring `RetryTemplate` logger hvert mislykkede forsøk med exception og stacktrace på DEBUG-nivå. For HTTP-feil kan
 * meldingen inneholde responsbodyen. Ikke slå på DEBUG for `org.springframework.core.retry` i produksjon.
 */
abstract class RetryKlient(
    retryProperties: RetryKlientProperties,
    predicate: Predicate<Throwable> = { it is RestClientResponseException && it.statusCode.value() in MIDLERTIDIGE_FEIL_STATUSER },
) {
    internal val retryTemplate =
        with(retryProperties) {
            RetryTemplate(
                RetryPolicy
                    .builder()
                    .maxRetries(if (enabled) maxRetries else 0L)
                    .delay(delay)
                    .jitter(delay.dividedBy(2))
                    .multiplier(2.0)
                    .predicate(predicate)
                    .build(),
            )
        }

    /**
     * Kjører [kall] og gjentar det etter reglene over.
     * Når forsøkene er brukt opp, pakkes [RetryException] ut og den siste feilen kastes uendret.
     */
    fun <T> kallMedRetry(kall: () -> T): T =
        try {
            retryTemplate.execute { kall() }
        } catch (retryException: RetryException) {
            throw retryException.cause
        }

    private companion object {
        val MIDLERTIDIGE_FEIL_STATUSER = setOf(502, 503, 504)
    }
}
