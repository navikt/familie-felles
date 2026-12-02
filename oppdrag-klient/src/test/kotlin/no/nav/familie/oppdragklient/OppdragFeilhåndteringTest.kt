package no.nav.familie.oppdragklient

import no.nav.familie.felles.klient.retry.RetryKlientProperties
import no.nav.familie.kontrakter.felles.oppdrag.OppdragId
import no.nav.familie.kontrakter.felles.oppdrag.Utbetalingsoppdrag
import no.nav.familie.log.interceptor.MdcValuesPropagatingClientInterceptor
import no.nav.familie.log.mdc.MDCConstants
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Nested
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource
import org.slf4j.MDC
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
    private lateinit var klient: OppdragMaskinKlient
    private var originalCallId: String? = null

    @BeforeEach
    fun setUp() {
        originalCallId = MDC.get(MDCConstants.MDC_CALL_ID)
        MDC.remove(MDCConstants.MDC_CALL_ID)
        val builder = RestClient.builder().requestInterceptor(MdcValuesPropagatingClientInterceptor())
        server = MockRestServiceServer.bindTo(builder).build()
        klient =
            OppdragMaskinKlient(
                URI.create(BASE_URL),
                builder.build(),
                FAGSYSTEM,
                RetryKlientProperties(delay = Duration.ofMillis(1)),
            )
    }

    @AfterEach
    fun verifyServer() {
        try {
            server.verify()
        } finally {
            if (originalCallId == null) {
                MDC.remove(MDCConstants.MDC_CALL_ID)
            } else {
                MDC.put(MDCConstants.MDC_CALL_ID, originalCallId)
            }
        }
    }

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
            assertThat(feil.feiltype).isEqualTo(OppdragKlientFeiltype.RESSURS_FEIL)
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
            assertThat(feil.feiltype).isEqualTo(OppdragKlientFeiltype.HTTP)
            assertThat(feil.httpStatus).isEqualTo(status)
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
            assertThat(feil.feiltype).isEqualTo(OppdragKlientFeiltype.TRANSPORT)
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
            assertThat(feil.feiltype).isEqualTo(OppdragKlientFeiltype.UGYLDIG_RESPONS)
        }
    }

    @Nested
    inner class KorrelasjonsId {
        @Test
        fun `korrelasjonsId hentes fra eksisterende callId i MDC, som beholdes`() {
            // Arrange
            MDC.put(MDCConstants.MDC_CALL_ID, "call-id-fra-mdc")
            server
                .expect(requestTo("$BASE_URL/api/status"))
                .andExpect { assertThat(it.headers["Nav-Call-Id"]).containsExactly("call-id-fra-mdc") }
                .andRespond(withStatus(HttpStatus.NOT_FOUND))

            // Act
            val feil = assertThrows<OppdragException> { klient.hentStatus(OPPDRAG_ID) }

            // Assert
            assertThat(feil.korrelasjonsId).isEqualTo("call-id-fra-mdc")
            assertThat(MDC.get(MDCConstants.MDC_CALL_ID)).isEqualTo("call-id-fra-mdc")
        }

        @Test
        fun `uten callId i MDC er korrelasjonsId null og klienten skriver ikke til MDC`() {
            // Arrange
            server
                .expect(requestTo("$BASE_URL/api/status"))
                .andRespond(withStatus(HttpStatus.NOT_FOUND))

            // Act
            val feil = assertThrows<OppdragException> { klient.hentStatus(OPPDRAG_ID) }

            // Assert
            assertThat(feil.korrelasjonsId).isNull()
            assertThat(MDC.get(MDCConstants.MDC_CALL_ID)).isNull()
        }
    }

    @Nested
    inner class Retry {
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
