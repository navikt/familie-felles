package no.nav.familie.saf

import no.nav.familie.felles.klient.Feiltype
import no.nav.familie.felles.klient.KlientException

class SafException(
    feiltype: Feiltype,
    message: String = "Kall mot Saf feilet",
    val errors: List<SafFeil> = emptyList(),
    httpStatus: Int? = null,
    cause: Throwable? = null,
) : KlientException(feiltype = feiltype, httpStatus = httpStatus, cause = cause, message = message)
