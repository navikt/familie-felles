package no.nav.familie.oppdragklient.internal

import no.nav.familie.felles.klient.Feiltype
import no.nav.familie.felles.klient.KlientException
import no.nav.familie.felles.klient.retry.RetryKlientProperties
import no.nav.familie.kontrakter.felles.Ressurs
import no.nav.familie.oppdragklient.OppdragException
import no.nav.familie.oppdragklient.OppdragKlientOperasjon
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Nested
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource
import org.springframework.core.ParameterizedTypeReference
import org.springframework.http.HttpHeaders
import org.springframework.http.HttpMethod
import org.springframework.http.HttpStatus
import org.springframework.http.MediaType
import org.springframework.test.web.client.MockRestServiceServer
import org.springframework.test.web.client.match.MockRestRequestMatchers.content
import org.springframework.test.web.client.match.MockRestRequestMatchers.header
import org.springframework.test.web.client.match.MockRestRequestMatchers.method
import org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo
import org.springframework.test.web.client.response.MockRestResponseCreators.withStatus
import org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess
import org.springframework.web.client.RestClient
import java.net.URI
import java.time.Duration
import java.util.UUID

class OppdragBackendKallTest {
    private lateinit var server: MockRestServiceServer
    private lateinit var kall: OppdragBackendKall

    @BeforeEach
    fun setUp() {
        val builder = RestClient.builder()
        server = MockRestServiceServer.bindTo(builder).build()
        kall = OppdragBackendKall(URI.create(BASE_URL), builder.build(), RetryKlientProperties(delay = Duration.ofMillis(1)))
    }

    @AfterEach
    fun verifyServer() {
        server.verify()
    }

    @Nested
    inner class UriBygging {
        @Test
        fun `uri beholder sti i base-url og koder stivariabler`() {
            // Act
            val uri = kall.uri("/api/samhandler/{id}", "a b/æ")

            // Assert
            assertThat(uri.toString()).isEqualTo("$BASE_URL/api/samhandler/a%20b%2F%C3%A6")
        }

        @Test
        fun `uri legger til query-parametere i rekkefølge`() {
            // Arrange
            val id = UUID.fromString("00000000-0000-0000-0000-000000000001")

            // Act
            val uri =
                kall.uri(
                    "/api/avstem/{fagsystem}",
                    "ITGS",
                    query = linkedMapOf("sendStartmelding" to true, "transaksjonsId" to id),
                )

            // Assert
            assertThat(uri.toString()).isEqualTo("$BASE_URL/api/avstem/ITGS?sendStartmelding=true&transaksjonsId=$id")
        }
    }

    @Nested
    inner class VellykkedeKall {
        @Test
        fun `post sender JSON og pakker ut data`() {
            // Arrange
            server
                .expect(requestTo(TEST_URL))
                .andExpect(method(HttpMethod.POST))
                .andExpect(header(HttpHeaders.ACCEPT, MediaType.APPLICATION_JSON_VALUE))
                .andExpect(header(HttpHeaders.CONTENT_TYPE, MediaType.APPLICATION_JSON_VALUE))
                .andExpect(content().json("""{"verdi":"inn"}"""))
                .andRespond(withSuccess(ressurs(data = "\"ut\""), MediaType.APPLICATION_JSON))

            // Act
            val svar = kall.post(OPERASJON, URI.create(TEST_URL), mapOf("verdi" to "inn"), STRENG)

            // Assert
            assertThat(svar).isEqualTo("ut")
        }

        @Test
        fun `get sender Accept JSON og pakker ut data`() {
            // Arrange
            server
                .expect(requestTo(TEST_URL))
                .andExpect(method(HttpMethod.GET))
                .andExpect(header(HttpHeaders.ACCEPT, MediaType.APPLICATION_JSON_VALUE))
                .andRespond(withSuccess(ressurs(data = "\"ut\""), MediaType.APPLICATION_JSON))

            // Act
            val svar = kall.get(OPERASJON, URI.create(TEST_URL), STRENG)

            // Assert
            assertThat(svar).isEqualTo("ut")
        }
    }

    @Nested
    inner class Feilhåndtering {
        @Test
        fun `svar med ukjent content-type gir UGYLDIG_RESPONS`() {
            // Arrange
            server.expect(requestTo(TEST_URL)).andRespond(withSuccess("<html/>", MediaType.TEXT_HTML))

            // Act
            val feil = assertThrows<OppdragException> { kall.get(OPERASJON, URI.create(TEST_URL), STRENG) }

            // Assert
            assertThat(feil.feiltype).isEqualTo(Feiltype.UGYLDIG_RESPONS)
            assertThat(feil.httpStatus).isNull()
        }

        @Test
        fun `ugyldig JSON gir UGYLDIG_RESPONS`() {
            // Arrange
            server.expect(requestTo(TEST_URL)).andRespond(withSuccess("{ikke json", MediaType.APPLICATION_JSON))

            // Act
            val feil = assertThrows<OppdragException> { kall.get(OPERASJON, URI.create(TEST_URL), STRENG) }

            // Assert
            assertThat(feil.feiltype).isEqualTo(Feiltype.UGYLDIG_RESPONS)
        }

        @ParameterizedTest
        @ValueSource(strings = ["""{"melding":""}""", """{"melding":123}""", """{"annet":"x"}"""])
        fun `HTTP-feil uten melding som tekst gir standardmelding`(body: String) {
            // Arrange
            server
                .expect(requestTo(TEST_URL))
                .andRespond(withStatus(HttpStatus.BAD_REQUEST).contentType(MediaType.APPLICATION_JSON).body(body))

            // Act
            val feil = assertThrows<OppdragException> { kall.get(OPERASJON, URI.create(TEST_URL), STRENG) }

            // Assert
            val klientFeil: KlientException = feil
            assertThat(klientFeil.feiltype).isEqualTo(Feiltype.HTTP)
            assertThat(klientFeil.httpStatus).isEqualTo(400)
            assertThat(feil.message).startsWith("Kall mot familie-oppdrag-backend feilet")
        }

        @Test
        fun `InterruptedException gir TRANSPORT og gjenoppretter interrupt-flagget`() {
            // Arrange
            server.expect(requestTo(TEST_URL)).andRespond { throw InterruptedException() }

            // Act
            val feil = assertThrows<OppdragException> { kall.get(OPERASJON, URI.create(TEST_URL), STRENG) }

            // Assert
            assertThat(feil.feiltype).isEqualTo(Feiltype.TRANSPORT)
            assertThat(Thread.interrupted()).isTrue()
        }

        @Test
        fun `Error pakkes ikke inn i OppdragException`() {
            // Arrange
            server.expect(requestTo(TEST_URL)).andRespond { throw StackOverflowError("test") }

            // Act & Assert
            assertThrows<StackOverflowError> { kall.get(OPERASJON, URI.create(TEST_URL), STRENG) }
        }
    }

    private fun ressurs(data: String) = """{"data":$data,"status":"SUKSESS","melding":"OK","stacktrace":null}"""

    private companion object {
        const val BASE_URL = "https://oppdrag.test/kontekst"
        const val TEST_URL = "$BASE_URL/api/test"
        val OPERASJON = OppdragKlientOperasjon.HENT_STATUS
        val STRENG = object : ParameterizedTypeReference<Ressurs<String>>() {}
    }
}
