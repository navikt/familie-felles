package no.nav.familie.oppdragklient

import no.nav.familie.felles.klient.retry.RetryKlientProperties
import no.nav.familie.kontrakter.felles.Ressurs
import no.nav.familie.kontrakter.felles.oppdrag.Utbetalingsoppdrag
import no.nav.familie.kontrakter.felles.simulering.DetaljertSimuleringResultat
import no.nav.familie.oppdragklient.internal.OppdragBackendKall
import org.springframework.core.ParameterizedTypeReference
import org.springframework.web.client.RestClient
import java.net.URI

/**
 * Simulering av utbetalingsoppdrag. Injiser en konkret variant:
 * [SimuleringOboKlient], [SimuleringHybridKlient] eller [SimuleringMaskinKlient].
 */
sealed class SimuleringKlient(
    url: URI,
    restClient: RestClient,
    private val fagsystem: String,
    retry: RetryKlientProperties,
) {
    private val kall = OppdragBackendKall(url, restClient, retry)

    fun simuler(utbetalingsoppdrag: Utbetalingsoppdrag): DetaljertSimuleringResultat {
        validerFagsystem(utbetalingsoppdrag.fagSystem, fagsystem)
        return kall.post(
            OppdragKlientOperasjon.SIMULER,
            kall.uri("/api/simulering/v1"),
            utbetalingsoppdrag,
            object : ParameterizedTypeReference<Ressurs<DetaljertSimuleringResultat>>() {},
            medRetry = true,
        )
    }
}

class SimuleringOboKlient(
    url: URI,
    restClient: RestClient,
    fagsystem: String,
    retry: RetryKlientProperties = RetryKlientProperties(),
) : SimuleringKlient(url, restClient, fagsystem, retry)

class SimuleringHybridKlient(
    url: URI,
    restClient: RestClient,
    fagsystem: String,
    retry: RetryKlientProperties = RetryKlientProperties(),
) : SimuleringKlient(url, restClient, fagsystem, retry)

class SimuleringMaskinKlient(
    url: URI,
    restClient: RestClient,
    fagsystem: String,
    retry: RetryKlientProperties = RetryKlientProperties(),
) : SimuleringKlient(url, restClient, fagsystem, retry)
