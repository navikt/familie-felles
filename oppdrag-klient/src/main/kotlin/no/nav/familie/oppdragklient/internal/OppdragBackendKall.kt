package no.nav.familie.oppdragklient.internal

import no.nav.familie.felles.klient.Feiltype
import no.nav.familie.felles.klient.Feiltype.RESSURS_FEIL
import no.nav.familie.felles.klient.Feiltype.TRANSPORT
import no.nav.familie.felles.klient.Feiltype.UGYLDIG_RESPONS
import no.nav.familie.felles.klient.retry.RetryKlient
import no.nav.familie.felles.klient.retry.RetryKlientProperties
import no.nav.familie.kontrakter.felles.Ressurs
import no.nav.familie.kontrakter.felles.Ressurs.Status.SUKSESS
import no.nav.familie.oppdragklient.OppdragException
import no.nav.familie.oppdragklient.OppdragKlientOperasjon
import org.springframework.core.ParameterizedTypeReference
import org.springframework.http.MediaType.APPLICATION_JSON
import org.springframework.http.converter.HttpMessageConversionException
import org.springframework.web.client.RestClient
import org.springframework.web.client.RestClientException
import org.springframework.web.client.RestClientResponseException
import org.springframework.web.client.UnknownContentTypeException
import org.springframework.web.util.UriComponentsBuilder
import tools.jackson.module.kotlin.jacksonObjectMapper
import java.net.URI

/**
 * Felles HTTP-logikk for klientene mot familie-oppdrag-backend: URI-bygging, utpakking av [Ressurs],
 * retry og feilmapping.
 */
internal class OppdragBackendKall(
    private val url: URI,
    private val restClient: RestClient,
    retryKonfig: RetryKlientProperties,
) : RetryKlient(retryKonfig) {
    private val feilMapper = jacksonObjectMapper()

    fun uri(
        sti: String,
        vararg variabler: Any,
        query: Map<String, Any> = emptyMap(),
    ): URI {
        val builder = UriComponentsBuilder.fromUri(url).path(sti)
        query.forEach { (navn, verdi) -> builder.queryParam(navn, verdi) }
        return builder
            .encode()
            .buildAndExpand(*variabler)
            .toUri()
    }

    fun <T : Any> post(
        operasjon: OppdragKlientOperasjon,
        uri: URI,
        body: Any,
        responstype: ParameterizedTypeReference<Ressurs<T>>,
        medRetry: Boolean = false,
    ): T =
        utfør(operasjon, medRetry) {
            restClient
                .post()
                .uri(uri)
                .accept(APPLICATION_JSON)
                .contentType(APPLICATION_JSON)
                .body(body)
                .retrieve()
                .body(responstype)
        }

    fun <T : Any> get(
        operasjon: OppdragKlientOperasjon,
        uri: URI,
        responstype: ParameterizedTypeReference<Ressurs<T>>,
        medRetry: Boolean = false,
    ): T =
        utfør(operasjon, medRetry) {
            restClient
                .get()
                .uri(uri)
                .accept(APPLICATION_JSON)
                .retrieve()
                .body(responstype)
        }

    private fun <T : Any> utfør(
        operasjon: OppdragKlientOperasjon,
        medRetry: Boolean,
        kall: () -> Ressurs<T>?,
    ): T {
        val ressurs =
            runCatching { if (medRetry) kallMedRetry(kall) else kall() }
                .getOrElse { feil -> håndterThrowable(feil, operasjon) }
        return pakkUt(ressurs, operasjon)
    }

    private fun <T : Any> pakkUt(
        ressurs: Ressurs<T>?,
        operasjon: OppdragKlientOperasjon,
    ): T {
        if (ressurs == null) {
            throw OppdragException(operasjon, UGYLDIG_RESPONS)
        }
        if (ressurs.status != SUKSESS) {
            throw OppdragException(
                operasjon = operasjon,
                feiltype = RESSURS_FEIL,
                message = ressurs.melding.takeIf(String::isNotBlank),
            )
        }
        return ressurs.data
            ?: throw OppdragException(operasjon, UGYLDIG_RESPONS)
    }

    private fun håndterThrowable(
        feil: Throwable,
        operasjon: OppdragKlientOperasjon,
    ): Nothing =
        throw when (feil) {
            is RestClientResponseException -> {
                OppdragException(
                    operasjon = operasjon,
                    feiltype = Feiltype.HTTP,
                    httpStatus = feil.statusCode.value(),
                    message = lesFeilmelding(feil),
                    cause = feil,
                )
            }

            is UnknownContentTypeException -> {
                OppdragException(operasjon, UGYLDIG_RESPONS, cause = feil)
            }

            is RestClientException if feil.cause is HttpMessageConversionException -> {
                OppdragException(operasjon, UGYLDIG_RESPONS, cause = feil)
            }

            is Exception -> {
                if (feil is InterruptedException) Thread.currentThread().interrupt()
                OppdragException(operasjon, TRANSPORT, cause = feil)
            }

            else -> {
                feil
            }
        }

    private fun lesFeilmelding(feil: RestClientResponseException): String? =
        runCatching {
            feilMapper
                .readTree(feil.responseBodyAsString)
                ?.get("melding")
                ?.takeIf { it.isString }
                ?.asString()
                ?.takeIf(String::isNotBlank)
        }.getOrNull()
}
