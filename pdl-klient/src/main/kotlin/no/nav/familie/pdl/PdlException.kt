package no.nav.familie.pdl

import no.nav.familie.felles.klient.Feiltype
import no.nav.familie.felles.klient.KlientException

open class PdlException(
    errors: List<PdlFeil> = emptyList(),
    feiltype: Feiltype,
    httpStatus: Int? = null,
    cause: Throwable? = null,
    message: String? = null,
) : KlientException(
        feiltype = feiltype,
        httpStatus = httpStatus,
        cause = cause,
        message = message ?: "Kall mot PDL feilet",
    )
