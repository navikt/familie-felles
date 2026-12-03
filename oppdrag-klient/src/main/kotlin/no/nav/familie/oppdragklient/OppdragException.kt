package no.nav.familie.oppdragklient

import no.nav.familie.felles.klient.Feiltype
import no.nav.familie.felles.klient.KlientException

enum class OppdragKlientOperasjon {
    IVERKSETT_OPPDRAG,
    HENT_STATUS,
    OPPRETT_MANUELL_KVITTERING,
    SIMULER,
    GRENSESNITTAVSTEM,
    KONSISTENSAVSTEM_START,
    KONSISTENSAVSTEM_DATA,
    KONSISTENSAVSTEM_AVSLUTT,
    HENT_SISTE_UTBETALINGSOPPDRAG,
    HENT_SAMHANDLER_ORGNR,
    HENT_SAMHANDLER_TSSNR,
    SOK_SAMHANDLERE,
}

/**
 * Kan inneholde personopplysninger i message, cause og stacktrace. Klienten logger ikke exceptionen. Konsumenten har
 * ansvaret for at personopplysninger ikke lekker ved logging. Ikke serialiser den som et svar til sluttbrukeren.
 */
class OppdragException(
    val operasjon: OppdragKlientOperasjon,
    feiltype: Feiltype,
    httpStatus: Int? = null,
    cause: Throwable? = null,
    message: String? = null,
) : KlientException(
        feiltype = feiltype,
        httpStatus = httpStatus,
        cause = cause,
        message =
            message
                ?: "Kall mot familie-oppdrag-backend feilet: operasjon=$operasjon, feiltype=$feiltype, httpStatus=$httpStatus",
    )
