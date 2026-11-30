package no.nav.familie.oppdragklient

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

enum class OppdragKlientFeiltype {
    /** HTTP-feil fra familie-oppdrag-backend eller tokenendepunktet. Se [OppdragKlientException.httpStatus]. */
    HTTP,

    /** Kallet kunne ikke gjennomføres, for eksempel ved timeout. */
    TRANSPORT,

    /** Svaret manglet body eller data, eller kunne ikke leses. */
    UGYLDIG_RESPONS,

    /** HTTP 2xx, men `Ressurs.status` var ikke `SUKSESS`. */
    RESSURS_FEIL,
}

/**
 * Kan inneholde sensitive opplysninger i message, cause og stacktrace.
 * Klienten logger ikke exceptionen automatisk. Ikke serialiser den som et svar til sluttbrukeren.
 */
class OppdragKlientException(
    val operasjon: OppdragKlientOperasjon,
    val feiltype: OppdragKlientFeiltype,
    val httpStatus: Int?,
    val korrelasjonsId: String?,
    message: String? = null,
    cause: Throwable? = null,
) : RuntimeException(
        message ?: (
            "Kall mot familie-oppdrag-backend feilet: operasjon=$operasjon, feiltype=$feiltype, " +
                "httpStatus=$httpStatus, korrelasjonsId=$korrelasjonsId"
        ),
        cause,
    )
