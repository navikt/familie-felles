package no.nav.familie.oppdragklient

import no.nav.familie.felles.klient.Feiltype
import no.nav.familie.felles.klient.KlientException
import no.nav.familie.felles.klient.retry.RetryKlientProperties
import no.nav.familie.kontrakter.felles.oppdrag.OppdragId
import no.nav.familie.kontrakter.felles.oppdrag.Utbetalingsoppdrag
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Nested
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource
import org.springframework.http.HttpStatus
import org.springframework.http.MediaType
import org.springframework.test.web.client.ExpectedCount.once
import org.springframework.test.web.client.ExpectedCount.times
import org.springframework.test.web.client.MockRestServiceServer
import org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo
import org.springframework.test.web.client.response.MockRestResponseCreators.withException
import org.springframework.test.web.client.response.MockRestResponseCreators.withStatus
import org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess
import org.springframework.web.client.RestClient
import java.net.SocketTimeoutException
import java.net.URI
import java.time.Duration
import java.time.LocalDateTime

class OppdragFeilhåndteringTest {
    private lateinit var server: MockRestServiceServer
    private lateinit var klient: OppdragHybridKlient
    private lateinit var simuleringKlient: SimuleringHybridKlient

    @BeforeEach
    fun setUp() {
        val builder = RestClient.builder()
        server = MockRestServiceServer.bindTo(builder).build()
        klient =
            OppdragHybridKlient(
                URI.create(BASE_URL),
                builder.build(),
                FAGSYSTEM,
                RetryKlientProperties(delay = Duration.ofMillis(1)),
            )
        simuleringKlient =
            SimuleringHybridKlient(
                URI.create(BASE_URL),
                builder.build(),
                FAGSYSTEM,
                RetryKlientProperties(delay = Duration.ofMillis(1)),
            )
    }

    @AfterEach
    fun verifyServer() = server.verify()

    @Nested
    inner class Feilklassifisering {
        @Test
        fun `Ressurs med feilstatus og HTTP 200 gir RESSURS_FEIL med melding fra backend`() {
            // Arrange
            server
                .expect(requestTo("$BASE_URL/api/status"))
                .andRespond(withSuccess(ressurs(status = "FEILET", melding = "Fant ikke oppdrag"), MediaType.APPLICATION_JSON))

            // Act
            val feil = assertThrows<OppdragException> { klient.hentStatus(OPPDRAG_ID) }

            // Assert
            val klientFeil: KlientException = feil
            assertThat(klientFeil.feiltype).isEqualTo(Feiltype.RESSURS_FEIL)
            assertThat(klientFeil.httpStatus).isNull()
            assertThat(klientFeil.cause).isNull()
            assertThat(feil.operasjon).isEqualTo(OppdragKlientOperasjon.HENT_STATUS)
            assertThat(feil.httpStatus).isNull()
            assertThat(feil.message).isEqualTo("Fant ikke oppdrag")
        }

        @ParameterizedTest
        @ValueSource(ints = [404, 409, 500])
        fun `HTTP-feil gir HTTP med status og melding fra Ressurs-body`(status: Int) {
            // Arrange
            server
                .expect(once(), requestTo("$BASE_URL/api/oppdrag/manuell-kvittering"))
                .andRespond(
                    withStatus(HttpStatus.valueOf(status))
                        .contentType(MediaType.APPLICATION_JSON)
                        .body(ressurs(status = "FEILET", melding = "Feil fra backend")),
                )

            // Act
            val feil = assertThrows<OppdragException> { klient.opprettManuellKvittering(OPPDRAG_ID) }

            // Assert
            val klientFeil: KlientException = feil
            assertThat(klientFeil.feiltype).isEqualTo(Feiltype.HTTP)
            assertThat(klientFeil.httpStatus).isEqualTo(status)
            assertThat(feil.message).isEqualTo("Feil fra backend")
            assertThat(feil.message).doesNotContain("stacktrace-fra-backend")
        }

        @Test
        fun `HTTP-feil uten lesbar body gir standardmelding uten personident`() {
            // Arrange
            server
                .expect(requestTo("$BASE_URL/api/status"))
                .andRespond(withStatus(HttpStatus.NOT_FOUND).body("ikke json"))

            // Act
            val feil = assertThrows<OppdragException> { klient.hentStatus(OPPDRAG_ID) }

            // Assert
            assertThat(feil.message).startsWith("Kall mot familie-oppdrag-backend feilet").doesNotContain(IDENT)
        }

        @Test
        fun `timeout gir TRANSPORT`() {
            // Arrange
            server
                .expect(requestTo("$BASE_URL/api/oppdrag"))
                .andRespond(withException(SocketTimeoutException("timeout")))

            // Act
            val feil = assertThrows<OppdragException> { klient.iverksettOppdrag(utbetalingsoppdrag()) }

            // Assert
            assertThat(feil.feiltype).isEqualTo(Feiltype.TRANSPORT)
            assertThat(feil.operasjon).isEqualTo(OppdragKlientOperasjon.IVERKSETT_OPPDRAG)
        }

        @ParameterizedTest
        @ValueSource(strings = ["", """{"data":null,"status":"SUKSESS","melding":"OK"}"""])
        fun `tom body eller data null gir UGYLDIG_RESPONS`(body: String) {
            // Arrange
            server
                .expect(requestTo("$BASE_URL/api/status"))
                .andRespond(withSuccess(body, MediaType.APPLICATION_JSON))

            // Act
            val feil = assertThrows<OppdragException> { klient.hentStatus(OPPDRAG_ID) }

            // Assert
            assertThat(feil.feiltype).isEqualTo(Feiltype.UGYLDIG_RESPONS)
        }
    }

    @Nested
    inner class Retry {
        @ParameterizedTest
        @ValueSource(ints = [502, 503, 504])
        fun `simuler gjentas ved midlertidige HTTP-feil`(status: Int) {
            // Arrange
            server
                .expect(times(2), requestTo("$BASE_URL/api/simulering/v1"))
                .andRespond(withStatus(HttpStatus.valueOf(status)))
            server
                .expect(requestTo("$BASE_URL/api/simulering/v1"))
                .andRespond(withSuccess(ressurs(data = """{"simuleringMottaker":[]}"""), MediaType.APPLICATION_JSON))

            // Act
            val resultat = simuleringKlient.simuler(utbetalingsoppdrag())

            // Assert
            assertThat(resultat.simuleringMottaker).isEmpty()
        }

        @ParameterizedTest
        @ValueSource(ints = [400, 403, 500])
        fun `simuler gjentas ikke ved andre HTTP-feil`(status: Int) {
            // Arrange
            server
                .expect(once(), requestTo("$BASE_URL/api/simulering/v1"))
                .andRespond(withStatus(HttpStatus.valueOf(status)))

            // Act
            val feil = assertThrows<OppdragException> { simuleringKlient.simuler(utbetalingsoppdrag()) }

            // Assert
            assertThat(feil.feiltype).isEqualTo(Feiltype.HTTP)
            assertThat(feil.httpStatus).isEqualTo(status)
            assertThat(feil.operasjon).isEqualTo(OppdragKlientOperasjon.SIMULER)
        }

        @Test
        fun `simuler gir HTTP-feil når retry er brukt opp`() {
            // Arrange
            server
                .expect(times(3), requestTo("$BASE_URL/api/simulering/v1"))
                .andRespond(withStatus(HttpStatus.SERVICE_UNAVAILABLE))

            // Act
            val feil = assertThrows<OppdragException> { simuleringKlient.simuler(utbetalingsoppdrag()) }

            // Assert
            assertThat(feil.feiltype).isEqualTo(Feiltype.HTTP)
            assertThat(feil.httpStatus).isEqualTo(503)
            assertThat(feil.operasjon).isEqualTo(OppdragKlientOperasjon.SIMULER)
        }

        @Test
        fun `simuler gjentas ikke når retry er deaktivert`() {
            // Arrange
            val builder = RestClient.builder()
            server = MockRestServiceServer.bindTo(builder).build()
            val klientUtenRetry =
                SimuleringHybridKlient(URI.create(BASE_URL), builder.build(), FAGSYSTEM, RetryKlientProperties(enabled = false))
            server
                .expect(once(), requestTo("$BASE_URL/api/simulering/v1"))
                .andRespond(withStatus(HttpStatus.SERVICE_UNAVAILABLE))

            // Act
            val feil = assertThrows<OppdragException> { klientUtenRetry.simuler(utbetalingsoppdrag()) }

            // Assert
            assertThat(feil.httpStatus).isEqualTo(503)
        }

        @Test
        fun `simuler gjentas ikke ved timeout`() {
            // Arrange
            server
                .expect(once(), requestTo("$BASE_URL/api/simulering/v1"))
                .andRespond(withException(SocketTimeoutException("timeout")))

            // Act
            val feil = assertThrows<OppdragException> { simuleringKlient.simuler(utbetalingsoppdrag()) }

            // Assert
            assertThat(feil.feiltype).isEqualTo(Feiltype.TRANSPORT)
            assertThat(feil.operasjon).isEqualTo(OppdragKlientOperasjon.SIMULER)
        }

        @Test
        fun `hentStatus gjentas ved 503`() {
            // Arrange
            server
                .expect(times(2), requestTo("$BASE_URL/api/status"))
                .andRespond(withStatus(HttpStatus.SERVICE_UNAVAILABLE))
            server
                .expect(requestTo("$BASE_URL/api/status"))
                .andRespond(withSuccess(ressurs(data = "\"KVITTERT_OK\""), MediaType.APPLICATION_JSON))

            // Act & Assert
            assertThat(klient.hentStatus(OPPDRAG_ID)).isNotNull()
        }

        @Test
        fun `iverksettOppdrag gjentas ikke ved 503`() {
            // Arrange
            server
                .expect(once(), requestTo("$BASE_URL/api/oppdrag"))
                .andRespond(withStatus(HttpStatus.SERVICE_UNAVAILABLE))

            // Act
            val feil = assertThrows<OppdragException> { klient.iverksettOppdrag(utbetalingsoppdrag()) }

            // Assert
            assertThat(feil.httpStatus).isEqualTo(503)
        }
    }

    private fun ressurs(
        data: String = "null",
        status: String = "SUKSESS",
        melding: String = "OK",
    ) = """{"data":$data,"status":"$status","melding":"$melding","stacktrace":"stacktrace-fra-backend"}"""

    private fun utbetalingsoppdrag() =
        Utbetalingsoppdrag(
            kodeEndring = Utbetalingsoppdrag.KodeEndring.NY,
            fagSystem = FAGSYSTEM,
            saksnummer = "sak-1",
            aktoer = IDENT,
            saksbehandlerId = "Z999999",
            avstemmingTidspunkt = LocalDateTime.of(2026, 1, 1, 0, 0),
            utbetalingsperiode = emptyList(),
        )

    private companion object {
        const val BASE_URL = "https://oppdrag.test"
        const val FAGSYSTEM = "ITGS"
        const val IDENT = "00000000000"
        val OPPDRAG_ID = OppdragId(fagsystem = FAGSYSTEM, personIdent = IDENT, behandlingsId = "1")
    }
}
