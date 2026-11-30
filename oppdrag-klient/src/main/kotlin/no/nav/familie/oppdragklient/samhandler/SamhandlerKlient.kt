package no.nav.familie.oppdragklient.samhandler

import no.nav.familie.felles.klient.retry.KlientRetryProperties
import no.nav.familie.kontrakter.felles.Ressurs
import no.nav.familie.kontrakter.felles.tss.SamhandlerInfo
import no.nav.familie.kontrakter.felles.tss.SøkSamhandlerInfo
import no.nav.familie.kontrakter.felles.tss.SøkSamhandlerInfoRequest
import no.nav.familie.oppdragklient.OppdragKlientOperasjon
import no.nav.familie.oppdragklient.internal.OppdragBackendKall
import org.springframework.core.ParameterizedTypeReference
import org.springframework.web.client.RestClient
import java.net.URI

/**
 * Oppslag i samhandlerregisteret (TSS) via familie-oppdrag-backend. Alle kall er lesekall og gjentas ved
 * HTTP 502, 503 og 504. Injiser en konkret variant:
 * [SamhandlerOboKlient], [SamhandlerHybridKlient] eller [SamhandlerMaskinKlient].
 */
sealed class SamhandlerKlient(
    url: URI,
    restClient: RestClient,
    retry: KlientRetryProperties,
) {
    private val kall = OppdragBackendKall(url, restClient, retry)

    fun hentSamhandler(orgnr: String): SamhandlerInfo {
        validerIdent(orgnr, "orgnr")
        return kall.get(
            OppdragKlientOperasjon.HENT_SAMHANDLER_ORGNR,
            kall.uri("/api/tss/orgnr/{orgnr}", orgnr),
            object : ParameterizedTypeReference<Ressurs<SamhandlerInfo>>() {},
            medRetry = true,
        )
    }

    fun hentSamhandlerMedTssNr(tssnr: String): SamhandlerInfo {
        validerIdent(tssnr, "tssnr")
        return kall.get(
            OppdragKlientOperasjon.HENT_SAMHANDLER_TSSNR,
            kall.uri("/api/tss/tssnr/{tssnr}", tssnr),
            object : ParameterizedTypeReference<Ressurs<SamhandlerInfo>>() {},
            medRetry = true,
        )
    }

    /** Søker på navn. Første side er 0. */
    fun søkSamhandlere(request: SøkSamhandlerInfoRequest): SøkSamhandlerInfo =
        kall.post(
            OppdragKlientOperasjon.SOK_SAMHANDLERE,
            kall.uri("/api/tss/navn"),
            request,
            object : ParameterizedTypeReference<Ressurs<SøkSamhandlerInfo>>() {},
            medRetry = true,
        )

    private fun validerIdent(
        ident: String,
        navn: String,
    ) = require(ident.matches(SIFFER)) { "$navn må bare inneholde siffer" }

    private companion object {
        val SIFFER = Regex("\\d+")
    }
}

class SamhandlerOboKlient(
    url: URI,
    restClient: RestClient,
    retry: KlientRetryProperties = KlientRetryProperties(),
) : SamhandlerKlient(url, restClient, retry)

class SamhandlerHybridKlient(
    url: URI,
    restClient: RestClient,
    retry: KlientRetryProperties = KlientRetryProperties(),
) : SamhandlerKlient(url, restClient, retry)

class SamhandlerMaskinKlient(
    url: URI,
    restClient: RestClient,
    retry: KlientRetryProperties = KlientRetryProperties(),
) : SamhandlerKlient(url, restClient, retry)
