package no.nav.familie.oppdragklient.internal

import no.nav.familie.felles.klient.retry.KlientRetry
import no.nav.familie.felles.klient.retry.KlientRetryProperties
import no.nav.familie.kontrakter.felles.Ressurs
import no.nav.familie.log.mdc.MDCConstants
import no.nav.familie.oppdragklient.OppdragKlientException
import no.nav.familie.oppdragklient.OppdragKlientFeiltype
import no.nav.familie.oppdragklient.OppdragKlientOperasjon
import org.slf4j.MDC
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
 * korrelasjons-ID, retry og feilmapping.
 */
internal class OppdragBackendKall(
    private val url: URI,
    private val restClient: RestClient,
    retryKonfig: KlientRetryProperties,
) {
    private val retry = KlientRetry(retryKonfig)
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

    /** [OppdragKlientException.korrelasjonsId] er `callId` fra MDC, som klientfabrikken sender som `Nav-Call-Id`. */
    private fun <T : Any> utfør(
        operasjon: OppdragKlientOperasjon,
        medRetry: Boolean,
        kall: () -> Ressurs<T>?,
    ): T {
        val korrelasjonsId = MDC.get(MDCConstants.MDC_CALL_ID)
        val ressurs =
            runCatching { if (medRetry) retry.utfør(kall) else kall() }
                .getOrElse { feil -> håndterThrowable(feil, operasjon, korrelasjonsId) }
        return pakkUt(ressurs, operasjon, korrelasjonsId)
    }

    private fun <T : Any> pakkUt(
        ressurs: Ressurs<T>?,
        operasjon: OppdragKlientOperasjon,
        korrelasjonsId: String?,
    ): T {
        if (ressurs == null) {
            throw OppdragKlientException(operasjon, OppdragKlientFeiltype.UGYLDIG_RESPONS, null, korrelasjonsId)
        }
        if (ressurs.status != Ressurs.Status.SUKSESS) {
            throw OppdragKlientException(
                operasjon,
                OppdragKlientFeiltype.RESSURS_FEIL,
                null,
                korrelasjonsId,
                message = ressurs.melding.takeIf(String::isNotBlank),
            )
        }
        return ressurs.data
            ?: throw OppdragKlientException(operasjon, OppdragKlientFeiltype.UGYLDIG_RESPONS, null, korrelasjonsId)
    }

    private fun håndterThrowable(
        feil: Throwable,
        operasjon: OppdragKlientOperasjon,
        korrelasjonsId: String?,
    ): Nothing =
        throw when (feil) {
            is RestClientResponseException -> {
                OppdragKlientException(
                    operasjon,
                    OppdragKlientFeiltype.HTTP,
                    feil.statusCode.value(),
                    korrelasjonsId,
                    message = lesFeilmelding(feil),
                    cause = feil,
                )
            }

            is UnknownContentTypeException -> {
                OppdragKlientException(operasjon, OppdragKlientFeiltype.UGYLDIG_RESPONS, null, korrelasjonsId, cause = feil)
            }

            is RestClientException if feil.cause is HttpMessageConversionException -> {
                OppdragKlientException(operasjon, OppdragKlientFeiltype.UGYLDIG_RESPONS, null, korrelasjonsId, cause = feil)
            }

            is Exception -> {
                if (feil is InterruptedException) Thread.currentThread().interrupt()
                OppdragKlientException(operasjon, OppdragKlientFeiltype.TRANSPORT, null, korrelasjonsId, cause = feil)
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
