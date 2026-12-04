package no.nav.familie.oppgave

import no.nav.familie.felles.klient.Feiltype
import no.nav.familie.felles.klient.KlientException

enum class OppgaveOperasjon {
    FINN_OPPGAVER,
    OPPRETT_OPPGAVE,
    HENT_OPPGAVE,
    PATCH_OPPGAVE,
}

/**
 * Kan inneholde sensitive opplysninger i message, cause og stacktrace.
 * Klienten logger ikke exceptionen automatisk. Ikke serialiser den som et svar til sluttbrukeren.
 */
class OppgaveException(
    val operasjon: OppgaveOperasjon,
    val korrelasjonsId: String,
    feiltype: Feiltype,
    httpStatus: Int? = null,
    cause: Throwable? = null,
    message: String? = null,
) : KlientException(
        feiltype = feiltype,
        httpStatus = httpStatus,
        cause = cause,
        message =
            message ?: (
                "Kall mot oppgave feilet: operasjon=$operasjon, feiltype=$feiltype, " +
                    "httpStatus=$httpStatus, korrelasjonsId=$korrelasjonsId"
            ),
    )
