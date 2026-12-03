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
        cause = cause,
        httpStatus = httpStatus,
        message =
            message ?: (
                "Kall mot Saf feilet: feiltype $feiltype, httpStatus: $httpStatus" +
                    errors
                        .mapNotNull { feil ->
                            feil.message
                                // Matcher Unicode-kontrolltegn (Cc), linjeskilletegn (U+2028) og avsnittsskilletegn (U+2029)
                                ?.replace(Regex("[\\p{Cc}\\u2028\\u2029]"), " ")
                                ?.trim()
                                ?.takeIf(String::isNotBlank)
                        }.takeIf { it.isNotEmpty() }
                        ?.joinToString("; ", prefix = ", errors: ")
                        .orEmpty()
            ),
    )
