package no.nav.familie.oppgave

import no.nav.familie.felles.klient.Feiltype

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
    val feiltype: Feiltype,
    val httpStatus: Int?,
    val korrelasjonsId: String,
    message: String? = null,
    cause: Throwable? = null,
) : RuntimeException(
        message ?: (
            "Oppgave-kall feilet: operasjon=$operasjon, feiltype=$feiltype, " +
                "httpStatus=$httpStatus, korrelasjonsId=$korrelasjonsId"
        ),
        cause,
    )
