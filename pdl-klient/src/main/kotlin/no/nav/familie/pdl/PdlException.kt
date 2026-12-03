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
        message =
            message ?: (
                "Kall mot PDL feilet: feiltype=$feiltype, httpStatus=$httpStatus" +
                    errors
                        .mapNotNull { feil ->
                            feil.message
                                // Matcher Unicode-kontrolltegn (Cc), linjeskilletegn (U+2028) og avsnittsskilletegn (U+2029)
                                ?.replace(Regex("[\\p{Cc}\\u2028\\u2029]"), " ")
                                ?.trim()
                                ?.takeIf(String::isNotBlank)
                        }.takeIf { it.isNotEmpty() }
                        ?.joinToString("; ", prefix = ", errors=: ")
                        .orEmpty()
            ),
    )
