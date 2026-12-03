package no.nav.familie.felles.klient

open class KlientException(
    val feiltype: Feiltype,
    val httpStatus: Int? = null,
    cause: Throwable? = null,
    message: String,
) : RuntimeException(message, cause)
