package no.nav.familie.oppdragklient

import no.nav.familie.felles.klient.retry.KlientRetryProperties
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
) {
    private val kall = OppdragBackendKall(url, restClient, KlientRetryProperties(enabled = false))

    fun simuler(utbetalingsoppdrag: Utbetalingsoppdrag): DetaljertSimuleringResultat {
        validerFagsystem(utbetalingsoppdrag.fagSystem, fagsystem)
        return kall.post(
            OppdragKlientOperasjon.SIMULER,
            kall.uri("/api/simulering/v1"),
            utbetalingsoppdrag,
            object : ParameterizedTypeReference<Ressurs<DetaljertSimuleringResultat>>() {},
        )
    }
}

class SimuleringOboKlient(
    url: URI,
    restClient: RestClient,
    fagsystem: String,
) : SimuleringKlient(url, restClient, fagsystem)

class SimuleringHybridKlient(
    url: URI,
    restClient: RestClient,
    fagsystem: String,
) : SimuleringKlient(url, restClient, fagsystem)

class SimuleringMaskinKlient(
    url: URI,
    restClient: RestClient,
    fagsystem: String,
) : SimuleringKlient(url, restClient, fagsystem)
