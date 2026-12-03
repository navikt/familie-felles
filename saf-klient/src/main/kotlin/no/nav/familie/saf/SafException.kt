package no.nav.familie.saf

import no.nav.familie.felles.klient.Feiltype
import no.nav.familie.felles.klient.KlientException

class SafException(
    errors: List<SafFeil> = emptyList(),
    feiltype: Feiltype,
    cause: Throwable? = null,
    httpStatus: Int? = null,
    message: String? = null,
) : KlientException(
    feiltype = feiltype,
    httpStatus = httpStatus,
    cause = cause,
    message = message ?: "Kall mot Saf feilet",
)
