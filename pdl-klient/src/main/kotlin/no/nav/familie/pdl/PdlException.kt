package no.nav.familie.pdl

import no.nav.familie.felles.klient.Feiltype
import no.nav.familie.felles.klient.KlientException

open class PdlException(
    feiltype: Feiltype,
    message: String = "Kall mot PDL feilet",
    val errors: List<PdlFeil> = emptyList(),
    httpStatus: Int? = null,
    cause: Throwable? = null,
) : KlientException(feiltype = feiltype, httpStatus = httpStatus, cause = cause, message = message) {
    val feilmelding: String
        get() =
            message +
                errors
                    .mapNotNull { it.message?.takeIf(String::isNotBlank) }
                    .takeIf { it.isNotEmpty() }
                    ?.joinToString(prefix = ": ", separator = "; ")
                    .orEmpty()
}
