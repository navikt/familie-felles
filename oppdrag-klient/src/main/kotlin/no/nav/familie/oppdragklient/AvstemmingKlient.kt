package no.nav.familie.oppdragklient

import no.nav.familie.felles.klient.retry.KlientRetryProperties
import no.nav.familie.kontrakter.felles.Ressurs
import no.nav.familie.kontrakter.felles.oppdrag.GrensesnittavstemmingRequest
import no.nav.familie.kontrakter.felles.oppdrag.KonsistensavstemmingRequestV2
import no.nav.familie.kontrakter.felles.oppdrag.PerioderForBehandling
import no.nav.familie.kontrakter.felles.oppdrag.UtbetalingsoppdragForKonsistensavstemming
import no.nav.familie.oppdragklient.internal.OppdragBackendKall
import org.springframework.core.ParameterizedTypeReference
import org.springframework.web.client.RestClient
import java.net.URI
import java.time.LocalDateTime
import java.util.UUID

/**
 * Grensesnitt- og konsistensavstemming for det konfigurerte fagsystemet. Avstemming kjøres fra tasker og batch,
 * så bare [AvstemmingMaskinKlient] finnes. Ingen kall gjentas automatisk.
 */
sealed class AvstemmingKlient(
    url: URI,
    restClient: RestClient,
    private val fagsystem: String,
) {
    private val kall = OppdragBackendKall(url, restClient, KlientRetryProperties(enabled = false))

    /** Samme [avstemmingId] for en allerede fullført avstemming ignoreres av familie-oppdrag-backend. */
    fun grensesnittavstem(
        fra: LocalDateTime,
        til: LocalDateTime,
        avstemmingId: UUID? = null,
    ) {
        kall.post(
            OppdragKlientOperasjon.GRENSESNITTAVSTEM,
            kall.uri("/api/grensesnittavstemming"),
            GrensesnittavstemmingRequest(fagsystem = fagsystem, fra = fra, til = til, avstemmingId = avstemmingId),
            object : ParameterizedTypeReference<Ressurs<String>>() {},
        )
    }

    /** Sender startmelding for en konsistensavstemming som er delt i flere kall med samme [transaksjonsId]. */
    fun konsistensavstemStart(
        avstemmingstidspunkt: LocalDateTime,
        transaksjonsId: UUID,
    ) = konsistensavstem(
        OppdragKlientOperasjon.KONSISTENSAVSTEM_START,
        avstemmingstidspunkt,
        emptyList(),
        transaksjonsId,
        sendStartmelding = true,
        sendAvsluttmelding = false,
    )

    /** Sender én del av periodene i en konsistensavstemming. */
    fun konsistensavstemData(
        avstemmingstidspunkt: LocalDateTime,
        perioderForBehandlinger: List<PerioderForBehandling>,
        transaksjonsId: UUID,
    ) = konsistensavstem(
        OppdragKlientOperasjon.KONSISTENSAVSTEM_DATA,
        avstemmingstidspunkt,
        perioderForBehandlinger,
        transaksjonsId,
        sendStartmelding = false,
        sendAvsluttmelding = false,
    )

    /** Sender avsluttmelding for konsistensavstemmingen med [transaksjonsId]. */
    fun konsistensavstemAvslutt(
        avstemmingstidspunkt: LocalDateTime,
        transaksjonsId: UUID,
    ) = konsistensavstem(
        OppdragKlientOperasjon.KONSISTENSAVSTEM_AVSLUTT,
        avstemmingstidspunkt,
        emptyList(),
        transaksjonsId,
        sendStartmelding = false,
        sendAvsluttmelding = true,
    )

    fun hentSisteUtbetalingsoppdragForFagsaker(fagsakIder: Set<String>): List<UtbetalingsoppdragForKonsistensavstemming> =
        kall.post(
            OppdragKlientOperasjon.HENT_SISTE_UTBETALINGSOPPDRAG,
            kall.uri("/api/{fagsystem}/fagsaker/siste-utbetalingsoppdrag", fagsystem),
            fagsakIder,
            object : ParameterizedTypeReference<Ressurs<List<UtbetalingsoppdragForKonsistensavstemming>>>() {},
        )

    private fun konsistensavstem(
        operasjon: OppdragKlientOperasjon,
        avstemmingstidspunkt: LocalDateTime,
        perioderForBehandlinger: List<PerioderForBehandling>,
        transaksjonsId: UUID,
        sendStartmelding: Boolean,
        sendAvsluttmelding: Boolean,
    ) {
        kall.post(
            operasjon,
            kall.uri(
                "/api/v2/konsistensavstemming",
                query =
                    mapOf(
                        "sendStartmelding" to sendStartmelding,
                        "sendAvsluttmelding" to sendAvsluttmelding,
                        "transaksjonsId" to transaksjonsId,
                    ),
            ),
            KonsistensavstemmingRequestV2(
                fagsystem = fagsystem,
                perioderForBehandlinger = perioderForBehandlinger,
                avstemmingstidspunkt = avstemmingstidspunkt,
            ),
            object : ParameterizedTypeReference<Ressurs<String>>() {},
        )
    }
}

class AvstemmingMaskinKlient(
    url: URI,
    restClient: RestClient,
    fagsystem: String,
) : AvstemmingKlient(url, restClient, fagsystem)
