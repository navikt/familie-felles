package no.nav.familie.felles.klient

enum class Feiltype {
    HTTP,
    TRANSPORT,
    UGYLDIG_RESPONS,

    /** HTTP 2xx, men `Ressurs.status` var ikke `SUKSESS`. */
    RESSURS_FEIL,
}
