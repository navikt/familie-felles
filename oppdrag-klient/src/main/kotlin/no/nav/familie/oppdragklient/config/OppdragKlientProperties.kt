package no.nav.familie.oppdragklient.config

import jakarta.validation.Valid
import jakarta.validation.constraints.NotNull
import jakarta.validation.constraints.Pattern
import no.nav.familie.felles.klient.KlientMiljø
import no.nav.familie.felles.klient.KlientMiljø.PREPROD
import no.nav.familie.felles.klient.KlientMiljø.PROD
import no.nav.familie.felles.klient.retry.RetryKlientProperties
import org.hibernate.validator.constraints.URL
import org.hibernate.validator.constraints.time.DurationMax
import org.hibernate.validator.constraints.time.DurationMin
import org.springframework.boot.context.properties.ConfigurationProperties
import org.springframework.validation.annotation.Validated
import java.time.Duration

@Validated
@ConfigurationProperties("familie.felles.klient.oppdrag")
class OppdragKlientProperties(
    @field:Pattern(regexp = ".*\\S.*")
    @field:URL(regexp = "^https?://.*")
    val url: String? = null,
    @field:Pattern(regexp = "api://[a-z0-9-]+\\.[a-z0-9-]+\\.[a-z0-9-]+/\\.default")
    val scope: String? = null,
    @field:NotNull
    @field:Pattern(regexp = "[A-Z0-9]+")
    val fagsystem: String? = null,
    @field:DurationMin(millis = 1)
    @field:DurationMax(millis = Int.MAX_VALUE.toLong())
    val connectTimeout: Duration = Duration.ofSeconds(2),
    @field:DurationMin(millis = 1)
    @field:DurationMax(millis = Int.MAX_VALUE.toLong())
    val readTimeout: Duration = Duration.ofSeconds(30),
    @field:DurationMin(millis = 1)
    @field:DurationMax(millis = Int.MAX_VALUE.toLong())
    val simuleringReadTimeout: Duration = Duration.ofSeconds(60),
    @field:DurationMin(millis = 1)
    @field:DurationMax(millis = Int.MAX_VALUE.toLong())
    val avstemmingReadTimeout: Duration = Duration.ofSeconds(150),
    @field:Valid
    val retry: RetryKlientProperties = RetryKlientProperties(),
) {
    internal fun hentUrl(): String = url ?: STANDARD_URL

    internal fun hentScope(miljø: KlientMiljø?): String =
        scope
            ?: when (miljø) {
                PREPROD -> "api://dev-gcp.teamfamilie.familie-oppdrag-backend/.default"

                PROD -> "api://prod-gcp.teamfamilie.familie-oppdrag-backend/.default"

                null -> throw IllegalStateException(
                    "Konfigurer familie.felles.klient.miljo eller familie.felles.klient.oppdrag.scope",
                )
            }

    internal fun hentFagsystem(): String = fagsystem ?: throw IllegalStateException("Konfigurer familie.felles.klient.oppdrag.fagsystem")

    private companion object {
        const val STANDARD_URL = "http://familie-oppdrag-backend.teamfamilie"
    }
}
