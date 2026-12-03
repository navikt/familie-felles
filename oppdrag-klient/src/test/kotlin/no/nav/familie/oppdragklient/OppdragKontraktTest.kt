package no.nav.familie.oppdragklient

import no.nav.familie.kontrakter.felles.oppdrag.OppdragId
import no.nav.familie.kontrakter.felles.oppdrag.OppdragStatus
import no.nav.familie.kontrakter.felles.oppdrag.PerioderForBehandling
import no.nav.familie.kontrakter.felles.oppdrag.Utbetalingsoppdrag
import no.nav.familie.kontrakter.felles.oppdrag.Utbetalingsperiode
import no.nav.familie.kontrakter.felles.tss.SøkSamhandlerInfoRequest
import no.nav.familie.oppdragklient.samhandler.SamhandlerHybridKlient
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Nested
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource
import org.springframework.http.HttpMethod
import org.springframework.http.MediaType
import org.springframework.test.web.client.MockRestServiceServer
import org.springframework.test.web.client.match.MockRestRequestMatchers.content
import org.springframework.test.web.client.match.MockRestRequestMatchers.jsonPath
import org.springframework.test.web.client.match.MockRestRequestMatchers.method
import org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo
import org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess
import org.springframework.web.client.RestClient
import java.math.BigDecimal
import java.net.URI
import java.time.LocalDate
import java.time.LocalDateTime
import java.util.UUID

class OppdragKontraktTest {
    private lateinit var server: MockRestServiceServer
    private lateinit var oppdragKlient: OppdragHybridKlient
    private lateinit var simuleringKlient: SimuleringHybridKlient
    private lateinit var avstemmingKlient: AvstemmingMaskinKlient
    private lateinit var samhandlerKlient: SamhandlerHybridKlient

    @BeforeEach
    fun setUp() {
        val builder = RestClient.builder()
        server = MockRestServiceServer.bindTo(builder).build()
        val restClient = builder.build()
        val url = URI.create(BASE_URL)
        oppdragKlient = OppdragHybridKlient(url, restClient, FAGSYSTEM)
        simuleringKlient = SimuleringHybridKlient(url, restClient, FAGSYSTEM)
        avstemmingKlient = AvstemmingMaskinKlient(url, restClient, FAGSYSTEM)
        samhandlerKlient = SamhandlerHybridKlient(url, restClient)
    }

    @AfterEach
    fun verifyServer() = server.verify()

    @Nested
    inner class Oppdrag {
        @Test
        fun `iverksettOppdrag poster utbetalingsoppdraget`() {
            // Arrange
            server
                .expect(requestTo("$BASE_URL/api/oppdrag"))
                .andExpect(method(HttpMethod.POST))
                .andExpect(content().contentType(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.fagSystem").value(FAGSYSTEM))
                .andExpect(jsonPath("$.saksnummer").value("sak-1"))
                .andExpect(jsonPath("$.utbetalingsperiode[0].periodeId").value(1))
                .andRespond(suksess("\"Oppdrag sendt OK\""))

            // Act & Assert
            oppdragKlient.iverksettOppdrag(utbetalingsoppdrag())
        }

        @Test
        fun `hentStatus og opprettManuellKvittering poster OppdragId og returnerer status`() {
            // Arrange
            server
                .expect(requestTo("$BASE_URL/api/status"))
                .andExpect(method(HttpMethod.POST))
                .andExpect(jsonPath("$.fagsystem").value(FAGSYSTEM))
                .andExpect(jsonPath("$.personIdent").value(IDENT))
                .andExpect(jsonPath("$.behandlingsId").value("1"))
                .andRespond(suksess("\"KVITTERT_OK\""))
            server
                .expect(requestTo("$BASE_URL/api/oppdrag/manuell-kvittering"))
                .andExpect(method(HttpMethod.POST))
                .andExpect(jsonPath("$.behandlingsId").value("1"))
                .andRespond(suksess("\"KVITTERT_OK\""))

            // Act
            val status = oppdragKlient.hentStatus(oppdragId())
            val manuellStatus = oppdragKlient.opprettManuellKvittering(oppdragId())

            // Assert
            assertThat(status).isEqualTo(OppdragStatus.KVITTERT_OK)
            assertThat(manuellStatus).isEqualTo(OppdragStatus.KVITTERT_OK)
        }
    }

    @Nested
    inner class Simulering {
        @Test
        fun `simuler poster utbetalingsoppdraget til v1 og pakker ut resultatet`() {
            // Arrange
            server
                .expect(requestTo("$BASE_URL/api/simulering/v1"))
                .andExpect(method(HttpMethod.POST))
                .andExpect(jsonPath("$.fagSystem").value(FAGSYSTEM))
                .andRespond(suksess("""{"simuleringMottaker":[]}"""))

            // Act
            val resultat = simuleringKlient.simuler(utbetalingsoppdrag())

            // Assert
            assertThat(resultat.simuleringMottaker).isEmpty()
        }
    }

    @Nested
    inner class Fagsystemvalidering {
        @Test
        fun `fagsystem som ikke matcher konfigurasjonen avvises før HTTP-kall`() {
            // Arrange
            // Lager oppdrag med annet fagSystem enn hva klient er konfigurert med.
            val utbetalingsoppdragMedAnnetFagsystem = utbetalingsoppdrag().copy(fagSystem = "BA")
            val annenOppdragId = oppdragId().copy(fagsystem = "BA")

            // Act & Assert
            assertThrows<IllegalArgumentException> { oppdragKlient.iverksettOppdrag(utbetalingsoppdragMedAnnetFagsystem) }
            assertThrows<IllegalArgumentException> { oppdragKlient.hentStatus(annenOppdragId) }
            assertThrows<IllegalArgumentException> { oppdragKlient.opprettManuellKvittering(annenOppdragId) }
            assertThrows<IllegalArgumentException> { simuleringKlient.simuler(utbetalingsoppdragMedAnnetFagsystem) }
        }
    }

    @Nested
    inner class Avstemming {
        @Test
        fun `grensesnittavstem sender konfigurert fagsystem og periode`() {
            // Arrange
            val avstemmingId = UUID.randomUUID()
            server
                .expect(requestTo("$BASE_URL/api/grensesnittavstemming"))
                .andExpect(method(HttpMethod.POST))
                .andExpect(jsonPath("$.fagsystem").value(FAGSYSTEM))
                .andExpect(jsonPath("$.fra").value("2026-01-01T00:00:00"))
                .andExpect(jsonPath("$.til").value("2026-01-02T00:00:00"))
                .andExpect(jsonPath("$.avstemmingId").value(avstemmingId.toString()))
                .andRespond(suksess("\"Grensesnittavstemming sendt ok\""))

            // Act & Assert
            avstemmingKlient.grensesnittavstem(FRA, FRA.plusDays(1), avstemmingId)
        }

        @Test
        fun `konsistensavstemming sender start, data og avslutt med samme transaksjonsId`() {
            // Arrange
            val transaksjonsId = UUID.randomUUID()
            val v2 = "$BASE_URL/api/v2/konsistensavstemming"
            server
                .expect(requestTo("$v2?sendStartmelding=true&sendAvsluttmelding=false&transaksjonsId=$transaksjonsId"))
                .andExpect(method(HttpMethod.POST))
                .andExpect(jsonPath("$.fagsystem").value(FAGSYSTEM))
                .andExpect(jsonPath("$.perioderForBehandlinger").isEmpty)
                .andRespond(suksess("\"OK\""))
            server
                .expect(requestTo("$v2?sendStartmelding=false&sendAvsluttmelding=false&transaksjonsId=$transaksjonsId"))
                .andExpect(jsonPath("$.perioderForBehandlinger[0].behandlingId").value("1"))
                .andExpect(jsonPath("$.avstemmingstidspunkt").value("2026-01-01T00:00:00"))
                .andRespond(suksess("\"OK\""))
            server
                .expect(requestTo("$v2?sendStartmelding=false&sendAvsluttmelding=true&transaksjonsId=$transaksjonsId"))
                .andExpect(jsonPath("$.perioderForBehandlinger").isEmpty)
                .andRespond(suksess("\"OK\""))

            // Act & Assert
            avstemmingKlient.konsistensavstemStart(FRA, transaksjonsId)
            avstemmingKlient.konsistensavstemData(
                FRA,
                listOf(PerioderForBehandling(behandlingId = "1", perioder = setOf(1L), aktivFødselsnummer = IDENT)),
                transaksjonsId,
            )
            avstemmingKlient.konsistensavstemAvslutt(FRA, transaksjonsId)
        }

        @Test
        fun `hentSisteUtbetalingsoppdragForFagsaker bruker fagsystem i stien`() {
            // Arrange
            server
                .expect(requestTo("$BASE_URL/api/$FAGSYSTEM/fagsaker/siste-utbetalingsoppdrag"))
                .andExpect(method(HttpMethod.POST))
                .andExpect(content().json("""["sak-1"]"""))
                .andRespond(
                    suksess(
                        """[{"fagsakId":"sak-1","behandlingId":"1","utbetalingsoppdrag":${UTBETALINGSOPPDRAG_JSON}}]""",
                    ),
                )

            // Act
            val resultat = avstemmingKlient.hentSisteUtbetalingsoppdragForFagsaker(setOf("sak-1"))

            // Assert
            assertThat(resultat).singleElement().satisfies({
                assertThat(it.fagsakId).isEqualTo("sak-1")
                assertThat(it.utbetalingsoppdrag.fagSystem).isEqualTo(FAGSYSTEM)
            })
        }
    }

    @Nested
    inner class Samhandler {
        @Test
        fun `samhandler hentes på orgnr og tssnr og søkes på navn`() {
            // Arrange
            val samhandler = """{"tssEksternId":"80000000001","navn":"Byrå AS","orgNummer":"123456789"}"""
            server
                .expect(requestTo("$BASE_URL/api/tss/orgnr/123456789"))
                .andExpect(method(HttpMethod.GET))
                .andRespond(suksess(samhandler))
            server
                .expect(requestTo("$BASE_URL/api/tss/tssnr/80000000001"))
                .andExpect(method(HttpMethod.GET))
                .andRespond(suksess(samhandler))
            server
                .expect(requestTo("$BASE_URL/api/tss/navn"))
                .andExpect(method(HttpMethod.POST))
                .andExpect(jsonPath("$.navn").value("Byrå"))
                .andExpect(jsonPath("$.side").value(1))
                .andRespond(suksess("""{"finnesMerInfo":false,"samhandlere":[$samhandler]}"""))

            // Act
            val medOrgnr = samhandlerKlient.hentSamhandler("123456789")
            val medTssnr = samhandlerKlient.hentSamhandlerMedTssNr("80000000001")
            val søk = samhandlerKlient.søkSamhandlere(SøkSamhandlerInfoRequest(navn = "Byrå", side = 1))

            // Assert
            assertThat(medOrgnr.tssEksternId).isEqualTo("80000000001")
            assertThat(medTssnr.orgNummer).isEqualTo("123456789")
            assertThat(søk.samhandlere).singleElement().extracting { it.navn }.isEqualTo("Byrå AS")
        }

        @ParameterizedTest
        @ValueSource(strings = ["", "12345678a", "../1", "1 2"])
        fun `ugyldig orgnr eller tssnr avvises før HTTP-kall`(ident: String) {
            // Act & Assert
            assertThrows<IllegalArgumentException> { samhandlerKlient.hentSamhandler(ident) }
            assertThrows<IllegalArgumentException> { samhandlerKlient.hentSamhandlerMedTssNr(ident) }
        }
    }

    private fun suksess(data: String) =
        withSuccess(
            """{"data":$data,"status":"SUKSESS","melding":"OK","frontendFeilmelding":null,"stacktrace":null}""",
            MediaType.APPLICATION_JSON,
        )

    private companion object {
        const val BASE_URL = "https://oppdrag.test"
        const val FAGSYSTEM = "ITGS"
        const val IDENT = "00000000000"
        val FRA: LocalDateTime = LocalDateTime.of(2026, 1, 1, 0, 0)
        val UTBETALINGSOPPDRAG_JSON =
            """
            {"kodeEndring":"NY","fagSystem":"$FAGSYSTEM","saksnummer":"sak-1","aktoer":"$IDENT",
            "saksbehandlerId":"Z999999","avstemmingTidspunkt":"2026-01-01T00:00:00","utbetalingsperiode":[]}
            """.trimIndent()

        fun oppdragId() = OppdragId(fagsystem = FAGSYSTEM, personIdent = IDENT, behandlingsId = "1")

        fun utbetalingsoppdrag() =
            Utbetalingsoppdrag(
                kodeEndring = Utbetalingsoppdrag.KodeEndring.NY,
                fagSystem = FAGSYSTEM,
                saksnummer = "sak-1",
                aktoer = IDENT,
                saksbehandlerId = "Z999999",
                avstemmingTidspunkt = FRA,
                utbetalingsperiode =
                    listOf(
                        Utbetalingsperiode(
                            erEndringPåEksisterendePeriode = false,
                            periodeId = 1,
                            datoForVedtak = LocalDate.of(2026, 1, 1),
                            klassifisering = "GRAVFERD",
                            vedtakdatoFom = LocalDate.of(2026, 1, 1),
                            vedtakdatoTom = LocalDate.of(2026, 1, 31),
                            sats = BigDecimal("1000"),
                            satsType = Utbetalingsperiode.SatsType.ENG,
                            utbetalesTil = IDENT,
                            behandlingId = 1,
                        ),
                    ),
            )
    }
}
