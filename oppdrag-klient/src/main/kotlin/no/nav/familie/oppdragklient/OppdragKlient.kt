package no.nav.familie.oppdragklient

import no.nav.familie.felles.klient.retry.RetryKlientProperties
import no.nav.familie.kontrakter.felles.Ressurs
import no.nav.familie.kontrakter.felles.oppdrag.OppdragId
import no.nav.familie.kontrakter.felles.oppdrag.OppdragStatus
import no.nav.familie.kontrakter.felles.oppdrag.Utbetalingsoppdrag
import no.nav.familie.oppdragklient.internal.OppdragBackendKall
import org.springframework.core.ParameterizedTypeReference
import org.springframework.web.client.RestClient
import java.net.URI

/**
 * Iverksetting og status for oppdrag i familie-oppdrag-backend. Injiser en konkret variant:
 * [OppdragOboKlient], [OppdragHybridKlient] eller [OppdragMaskinKlient].
 */
sealed class OppdragKlient(
    url: URI,
    restClient: RestClient,
    private val fagsystem: String,
    retry: RetryKlientProperties,
) {
    private val kall = OppdragBackendKall(url, restClient, retry)

    /**
     * Sender oppdraget til Oppdrag via familie-oppdrag-backend. Kallet gjentas ikke automatisk.
     * HTTP 409 betyr at oppdraget allerede er mottatt.
     */
    fun iverksettOppdrag(utbetalingsoppdrag: Utbetalingsoppdrag) {
        validerFagsystem(utbetalingsoppdrag.fagSystem, fagsystem)
        kall.post(
            OppdragKlientOperasjon.IVERKSETT_OPPDRAG,
            kall.uri("/api/oppdrag"),
            utbetalingsoppdrag,
            object : ParameterizedTypeReference<Ressurs<String>>() {},
        )
    }

    /**
     * Henter kvitteringsstatus. Gjentas ved HTTP 502, 503 og 504.
     *
     * HTTP 404 betyr bare at oppdraget ikke finnes. Kvitteringsfeil fra Oppdrag returneres som [OppdragStatus],
     * ikke som exception. [OppdragStatus.LAGT_PÅ_KØ] betyr at kvitteringen ikke er mottatt ennå.
     */
    fun hentStatus(oppdragId: OppdragId): OppdragStatus {
        validerFagsystem(oppdragId.fagsystem, fagsystem)
        return kall.post(
            OppdragKlientOperasjon.HENT_STATUS,
            kall.uri("/api/status"),
            oppdragId,
            object : ParameterizedTypeReference<Ressurs<OppdragStatus>>() {},
            medRetry = true,
        )
    }

    /** Kvitterer oppdraget ut manuelt. HTTP 409 betyr at oppdraget allerede er kvittert. */
    fun opprettManuellKvittering(oppdragId: OppdragId): OppdragStatus {
        validerFagsystem(oppdragId.fagsystem, fagsystem)
        return kall.post(
            OppdragKlientOperasjon.OPPRETT_MANUELL_KVITTERING,
            kall.uri("/api/oppdrag/manuell-kvittering"),
            oppdragId,
            object : ParameterizedTypeReference<Ressurs<OppdragStatus>>() {},
        )
    }
}

class OppdragOboKlient(
    url: URI,
    restClient: RestClient,
    fagsystem: String,
    retry: RetryKlientProperties = RetryKlientProperties(),
) : OppdragKlient(url, restClient, fagsystem, retry)

class OppdragHybridKlient(
    url: URI,
    restClient: RestClient,
    fagsystem: String,
    retry: RetryKlientProperties = RetryKlientProperties(),
) : OppdragKlient(url, restClient, fagsystem, retry)

class OppdragMaskinKlient(
    url: URI,
    restClient: RestClient,
    fagsystem: String,
    retry: RetryKlientProperties = RetryKlientProperties(),
) : OppdragKlient(url, restClient, fagsystem, retry)

internal fun validerFagsystem(
    fagsystemIKall: String,
    konfigurertFagsystem: String,
) = require(fagsystemIKall == konfigurertFagsystem) {
    "Fagsystem $fagsystemIKall samsvarer ikke med konfigurert fagsystem $konfigurertFagsystem"
}
