package no.nav.familie.oppdragklient.config

import no.nav.familie.felles.klient.KlientMiljø.PREPROD
import no.nav.familie.felles.klient.KlientMiljø.PROD
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import java.time.Duration

class OppdragKlientPropertiesTest {
    @Test
    fun `standard url er lik i alle miljøer og scope følger miljø`() {
        // Arrange
        val properties = OppdragKlientProperties(fagsystem = "ITGS")

        // Act & Assert
        assertThat(properties.hentUrl()).isEqualTo("http://familie-oppdrag-backend.teamfamilie")
        assertThat(properties.hentScope(PREPROD)).isEqualTo("api://dev-gcp.teamfamilie.familie-oppdrag-backend/.default")
        assertThat(properties.hentScope(PROD)).isEqualTo("api://prod-gcp.teamfamilie.familie-oppdrag-backend/.default")
        assertThat(properties.hentFagsystem()).isEqualTo("ITGS")
        assertThat(properties.connectTimeout).isEqualTo(Duration.ofSeconds(2))
        assertThat(properties.readTimeout).isEqualTo(Duration.ofSeconds(30))
        assertThat(properties.simuleringReadTimeout).isEqualTo(Duration.ofSeconds(60))
        assertThat(properties.avstemmingReadTimeout).isEqualTo(Duration.ofSeconds(150))
    }

    @Test
    fun `url og scope overstyrer standardverdier og kan brukes uten miljø`() {
        // Arrange
        val properties =
            OppdragKlientProperties(
                url = "https://oppdrag.test",
                scope = "api://dev-gcp.test.oppdrag/.default",
            )

        // Act & Assert
        assertThat(properties.hentUrl()).isEqualTo("https://oppdrag.test")
        assertThat(properties.hentScope(PROD)).isEqualTo("api://dev-gcp.test.oppdrag/.default")
        assertThat(properties.hentScope(null)).isEqualTo("api://dev-gcp.test.oppdrag/.default")
    }

    @Test
    fun `manglende miljø uten scope og manglende fagsystem gir feil`() {
        // Arrange
        val properties = OppdragKlientProperties()

        // Act
        val scopeFeil = assertThrows<IllegalStateException> { properties.hentScope(null) }
        val fagsystemFeil = assertThrows<IllegalStateException> { properties.hentFagsystem() }

        // Assert
        assertThat(scopeFeil.message).contains("familie.felles.klient.miljo", "familie.felles.klient.oppdrag.scope")
        assertThat(fagsystemFeil.message).contains("familie.felles.klient.oppdrag.fagsystem")
    }
}
