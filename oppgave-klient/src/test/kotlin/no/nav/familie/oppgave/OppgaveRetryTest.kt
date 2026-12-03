package no.nav.familie.oppgave

import no.nav.familie.felles.klient.Feiltype
import no.nav.familie.log.mdc.MDCConstants
import no.nav.familie.oppgave.modell.FinnOppgaverRequest
import no.nav.familie.oppgave.modell.OpprettOppgaveRequest
import no.nav.familie.oppgave.modell.PatchOppgaveRequest
import no.nav.familie.oppgave.modell.Prioritet
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.EnumSource
import org.slf4j.MDC
import org.springframework.http.HttpMethod
import org.springframework.http.HttpStatus
import org.springframework.http.MediaType
import org.springframework.test.web.client.ExpectedCount.once
import org.springframework.test.web.client.MockRestServiceServer
import org.springframework.test.web.client.match.MockRestRequestMatchers.header
import org.springframework.test.web.client.match.MockRestRequestMatchers.jsonPath
import org.springframework.test.web.client.match.MockRestRequestMatchers.method
import org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo
import org.springframework.test.web.client.response.MockRestResponseCreators.withStatus
import org.springframework.web.client.RestClient
import org.springframework.web.client.RestClientResponseException
import java.net.URI
import java.time.LocalDate
import java.util.UUID

class OppgaveRetryTest {
    private lateinit var server: MockRestServiceServer
    private lateinit var klient: OppgaveMaskinKlient
    private var originalCallId: String? = null

    @BeforeEach
    fun setUp() {
        originalCallId = MDC.get(MDCConstants.MDC_CALL_ID)
        MDC.remove(MDCConstants.MDC_CALL_ID)
        val builder = RestClient.builder()
        server = MockRestServiceServer.bindTo(builder).build()
        klient = OppgaveMaskinKlient(URI.create(BASE_URL), builder.build())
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

    @ParameterizedTest
    @EnumSource(Operasjon::class)
    fun `alle operasjoner gjentar 503 og lykkes ved neste svar`(operasjon: Operasjon) {
        // Arrange
        kallForventet(operasjon, HttpStatus.SERVICE_UNAVAILABLE, body = FEIL_BODY)
        kallForventet(operasjon, HttpStatus.OK, body = suksessBody(operasjon))

        // Act
        val resultat = kall(operasjon)

        // Assert
        assertThat(resultat).isNotNull()
    }

    @Test
    fun `standardinnstillingene gir maks tre kall og beholder metadata fra siste feil`() {
        // Arrange
        repeat(3) { index ->
            kallForventet(Operasjon.HENT, HttpStatus.SERVICE_UNAVAILABLE, body = """{"feilmelding":"forsøk ${index + 1}"}""")
        }

        // Act
        val feil = assertThrows<OppgaveException> { klient.hentOppgave(321, CORRELATION_ID) }

        // Assert
        assertThat(feil.feiltype).isEqualTo(Feiltype.HTTP)
        assertThat(feil.httpStatus).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE.value())
        assertThat(feil.operasjon).isEqualTo(OppgaveOperasjon.HENT_OPPGAVE)
        assertThat(feil.korrelasjonsId).isEqualTo(CORRELATION_ID)
        assertThat(feil.message).isEqualTo("forsøk 3")
        assertThat(feil.cause).isInstanceOf(RestClientResponseException::class.java)
        assertThat((feil.cause as RestClientResponseException).responseBodyAsString)
            .isEqualTo("""{"feilmelding":"forsøk 3"}""")
    }

    @ParameterizedTest
    @EnumSource(value = Operasjon::class, names = ["OPPRETT", "PATCH"])
    fun `skrivekall beholder UUID eller versjon og automatisk korrelasjonsid ved retry`(operasjon: Operasjon) {
        // Arrange
        val korrelasjonsIder = mutableListOf<String>()
        repeat(2) {
            kallForventet(
                operasjon,
                response = withStatus(HttpStatus.SERVICE_UNAVAILABLE).contentType(MediaType.APPLICATION_JSON).body(FEIL_BODY),
                korrelasjonsId = null,
                korrelasjonsIdMatcher = { korrelasjonsIder.add(it) },
            )
        }
        kallForventet(
            operasjon,
            response = withStatus(HttpStatus.OK).contentType(MediaType.APPLICATION_JSON).body(suksessBody(operasjon)),
            korrelasjonsId = null,
            korrelasjonsIdMatcher = { korrelasjonsIder.add(it) },
        )

        // Act
        val resultat = kall(operasjon, korrelasjonsId = null)

        // Assert
        assertThat(resultat).isNotNull()
        assertThat(korrelasjonsIder).hasSize(3).doesNotContainNull()
        assertThat(korrelasjonsIder.distinct()).hasSize(1)
    }

    @Test
    fun `POST 503 etterfulgt av 409 med oppgaveId henter oppgaven`() {
        // Arrange
        kallForventet(Operasjon.OPPRETT, HttpStatus.SERVICE_UNAVAILABLE, body = FEIL_BODY)
        kallForventet(Operasjon.OPPRETT, HttpStatus.CONFLICT, body = """{"oppgaveId":321}""")
        kallForventet(Operasjon.HENT, HttpStatus.OK, body = OPPGAVE_BODY)

        // Act
        val oppgave = klient.opprettOppgave(opprettRequest(), CORRELATION_ID)

        // Assert
        assertThat(oppgave.id).isEqualTo(321)
    }

    @Test
    fun `PATCH 503 etterfulgt av 409 sender konflikt uten et tredje kall`() {
        // Arrange
        kallForventet(Operasjon.PATCH, HttpStatus.SERVICE_UNAVAILABLE, body = FEIL_BODY)
        kallForventet(Operasjon.PATCH, HttpStatus.CONFLICT, body = FEIL_BODY)

        // Act
        val feil =
            assertThrows<OppgaveException> {
                klient.patchOppgave(321, PatchOppgaveRequest(versjon = 7), CORRELATION_ID)
            }

        // Assert
        assertThat(feil.feiltype).isEqualTo(Feiltype.HTTP)
        assertThat(feil.httpStatus).isEqualTo(HttpStatus.CONFLICT.value())
        assertThat(feil.operasjon).isEqualTo(OppgaveOperasjon.PATCH_OPPGAVE)
    }

    private fun kallForventet(
        operasjon: Operasjon,
        status: HttpStatus,
        correlation: String = CORRELATION_ID,
        body: String,
    ) = kallForventet(
        operasjon,
        response = withStatus(status).contentType(MediaType.APPLICATION_JSON).body(body),
        korrelasjonsId = correlation,
    )

    private fun kallForventet(
        operasjon: Operasjon,
        response: org.springframework.test.web.client.ResponseCreator,
        korrelasjonsId: String? = CORRELATION_ID,
        korrelasjonsIdMatcher: ((String) -> Unit)? = null,
    ) {
        val expectation =
            server
                .expect(once(), requestTo("$BASE_URL${operasjon.sti}"))
                .andExpect(method(operasjon.httpMetode))
        when (operasjon) {
            Operasjon.OPPRETT -> expectation.andExpect(jsonPath("$.uuid").value(OPPRETT_UUID.toString()))
            Operasjon.PATCH -> expectation.andExpect(jsonPath("$.versjon").value(PATCH_VERSJON))
            else -> Unit
        }
        if (korrelasjonsIdMatcher != null) {
            expectation.andExpect { request ->
                val actual = request.headers.getFirst(CORRELATION_ID_HEADER)
                assertThat(actual).isNotBlank()
                korrelasjonsIdMatcher(actual!!)
            }
        } else if (korrelasjonsId != null) {
            expectation.andExpect(header(CORRELATION_ID_HEADER, korrelasjonsId))
        }
        expectation.andRespond(response)
    }

    private fun kall(
        operasjon: Operasjon,
        korrelasjonsId: String? = CORRELATION_ID,
    ): Any? =
        when (operasjon) {
            Operasjon.FINN -> klient.finnOppgaver(FinnOppgaverRequest(), korrelasjonsId)
            Operasjon.HENT -> klient.hentOppgave(321, korrelasjonsId)
            Operasjon.OPPRETT -> klient.opprettOppgave(opprettRequest(), korrelasjonsId)
            Operasjon.PATCH -> klient.patchOppgave(321, PatchOppgaveRequest(PATCH_VERSJON), korrelasjonsId)
        }

    private fun suksessBody(operasjon: Operasjon) =
        if (operasjon == Operasjon.FINN) """{"antallTreffTotalt":0,"oppgaver":[]}""" else OPPGAVE_BODY

    private fun opprettRequest() =
        OpprettOppgaveRequest(
            aktivDato = LocalDate.parse("2026-01-01"),
            oppgavetype = "TEST",
            prioritet = Prioritet.NORM,
            tema = "BID",
            uuid = OPPRETT_UUID,
            tildeltEnhetsnr = "0000",
        )

    enum class Operasjon(
        val sti: String,
        val httpMetode: HttpMethod,
    ) {
        FINN("/api/v1/oppgaver", HttpMethod.GET),
        HENT("/api/v1/oppgaver/321", HttpMethod.GET),
        OPPRETT("/api/v1/oppgaver", HttpMethod.POST),
        PATCH("/api/v1/oppgaver/321", HttpMethod.PATCH),
    }

    private companion object {
        const val BASE_URL = "https://oppgave.test"
        const val CORRELATION_ID = "f6d8b63d-552c-4bf8-a7bd-22f0b4d62127"
        const val CORRELATION_ID_HEADER = "X-Correlation-ID"
        const val FEIL_BODY = """{"feilmelding":"syntetisk utilgjengelig"}"""
        const val OPPGAVE_BODY =
            """{"id":321,"tildeltEnhetsnr":"0000","tema":"BID","oppgavetype":"TEST","versjon":1,"prioritet":"NORM","status":"OPPRETTET","aktivDato":"2026-01-01"}"""
        const val PATCH_VERSJON = 7
        val OPPRETT_UUID = UUID.fromString("123e4567-e89b-12d3-a456-426614174000")
    }
}
