# Oppdrag-klient

Typede REST-klienter mot familie-oppdrag-backend for oppdrag, simulering, avstemming og samhandleroppslag i TSS.
Request- og responstypene kommer fra `no.nav.familie.kontrakter:felles`. Modulen har ingen egne DTO-er.

## Operasjoner

### `OppdragKlient`

| Klientmetode                           | HTTP-kall                              | Returtype       | Retry |
|----------------------------------------|----------------------------------------|-----------------|-------|
| `iverksettOppdrag(Utbetalingsoppdrag)` | `POST /api/oppdrag`                    | `Unit`          | Nei   |
| `hentStatus(OppdragId)`                | `POST /api/status`                     | `OppdragStatus` | Ja    |
| `opprettManuellKvittering(OppdragId)`  | `POST /api/oppdrag/manuell-kvittering` | `OppdragStatus` | Nei   |

HTTP 409 fra `iverksettOppdrag` betyr at oppdraget allerede er mottatt. HTTP 409 fra `opprettManuellKvittering` betyr at
oppdraget allerede er kvittert. `hentStatus` gir HTTP 404 bare når oppdraget ikke finnes. Andre feil i backend, også
databasefeil, gir HTTP 500. Kvitteringsfeil fra Oppdrag, som `KVITTERT_FUNKSJONELL_FEIL`, `KVITTERT_TEKNISK_FEIL`,
`KVITTERT_MED_MANGLER` og `KVITTERT_UKJENT`, returneres som vanlig `OppdragStatus` og ikke som exception. `LAGT_PÅ_KØ`
betyr at kvitteringen ikke er mottatt ennå.

### `SimuleringKlient`

| Klientmetode                  | HTTP-kall                 | Returtype                     | Retry |
|-------------------------------|---------------------------|-------------------------------|-------|
| `simuler(Utbetalingsoppdrag)` | `POST /api/simulering/v1` | `DetaljertSimuleringResultat` | Ja    |

### `AvstemmingKlient`

| Klientmetode                                                | HTTP-kall                                                                                            | Returtype                                         | Retry |
|-------------------------------------------------------------|------------------------------------------------------------------------------------------------------|---------------------------------------------------|-------|
| `grensesnittavstem(fra, til, avstemmingId)`                 | `POST /api/grensesnittavstemming`                                                                    | `Unit`                                            | Nei   |
| `konsistensavstemStart(tidspunkt, transaksjonsId)`          | `POST /api/v2/konsistensavstemming?sendStartmelding=true&sendAvsluttmelding=false&transaksjonsId=…`  | `Unit`                                            | Nei   |
| `konsistensavstemData(tidspunkt, perioder, transaksjonsId)` | `POST /api/v2/konsistensavstemming?sendStartmelding=false&sendAvsluttmelding=false&transaksjonsId=…` | `Unit`                                            | Nei   |
| `konsistensavstemAvslutt(tidspunkt, transaksjonsId)`        | `POST /api/v2/konsistensavstemming?sendStartmelding=false&sendAvsluttmelding=true&transaksjonsId=…`  | `Unit`                                            | Nei   |
| `hentSisteUtbetalingsoppdragForFagsaker(fagsakIder)`        | `POST /api/{fagsystem}/fagsaker/siste-utbetalingsoppdrag`                                            | `List<UtbetalingsoppdragForKonsistensavstemming>` | Nei   |

En konsistensavstemming består av ett startkall, ett eller flere datakall og ett avslutningskall med samme
`transaksjonsId`. Konsumenten styrer oppdelingen og lagrer `transaksjonsId` slik at en avbrutt avstemming kan fullføres.

### `SamhandlerKlient`

| Klientmetode                               | HTTP-kall                    | Returtype           | Retry |
|--------------------------------------------|------------------------------|---------------------|-------|
| `hentSamhandler(orgnr)`                    | `GET /api/tss/orgnr/{orgnr}` | `SamhandlerInfo`    | Ja    |
| `hentSamhandlerMedTssNr(tssnr)`            | `GET /api/tss/tssnr/{tssnr}` | `SamhandlerInfo`    | Ja    |
| `søkSamhandlere(SøkSamhandlerInfoRequest)` | `POST /api/tss/navn`         | `SøkSamhandlerInfo` | Ja    |

`orgnr` og `tssnr` må bare inneholde siffer. Andre verdier gir `IllegalArgumentException` før noe HTTP-kall sendes.

Retry gjelder bare HTTP 502, 503 og 504, og styres av `retry`-properties. Kall som endrer tilstand i Oppdrag, gjentas
aldri automatisk.

## Fagsystem

Klienten er låst til ett fagsystem fra `familie.felles.klient.oppdrag.fagsystem`, for eksempel `ITGS`.
Avstemmingskallene bruker verdien i request og URL-sti. `OppdragKlient` og `SimuleringKlient` sjekker at
`Utbetalingsoppdrag.fagSystem` og `OppdragId.fagsystem` er lik den konfigurerte verdien. Avvik gir
`IllegalArgumentException` før noe HTTP-kall sendes.

familie-oppdrag-backend må kjenne fagsystemet og gi konsumentappen tilgang til det.

## Klientvarianter

Avstemming finnes bare som M2M-klient. Oppdrag, simulering og samhandler finnes bare som hybridklienter. Vi kan legge
til egne OBO- eller M2M-varianter for disse klientene ved behov.

Hver klient er en forseglet basisklasse med én konkret variant for tokenflyt. Ingen variant er `@Primary`. Injiser den
konkrete typen, uten `@Qualifier`:

```kotlin
class Konsument(
    private val oppdragKlient: OppdragHybridKlient,
    private val avstemmingKlient: AvstemmingMaskinKlient,
)
```

| Basistype          | Konkret variant          | Tokenflyt |
|--------------------|--------------------------|-----------|
| `OppdragKlient`    | `OppdragHybridKlient`    | Hybrid    |
| `SimuleringKlient` | `SimuleringHybridKlient` | Hybrid    |
| `AvstemmingKlient` | `AvstemmingMaskinKlient` | M2M       |
| `SamhandlerKlient` | `SamhandlerHybridKlient` | Hybrid    |

| Variant | Tokenflyt                                             |
|---------|-------------------------------------------------------|
| Hybrid  | OBO når tokenet har `preferred_username`, ellers M2M. |
| Maskin  | Bruker alltid M2M.                                    |

Avstemming kjøres fra batchjobber og finnes derfor bare som maskinvariant.

Hybridklientene opprettes bare når det finnes en `KlientTokenProvider`-bean. Den skal levere token fra en allerede
validert Entra ID-kontekst. Uten en slik bean opprettes bare avstemmingsklienten.

**Hybrid gir systemtilgang når token mangler, ikke kan parses som JWT eller mangler `preferred_username`.** Konsumenten
må selv autorisere disse kallene. Handlinger som alltid skal utføres på vegne av en saksbehandler, krever at konsumenten
sikrer brukerkonteksten før kallet.

Egne beans av en konkret type erstatter bare den varianten. Hele autokonfigurasjonen kan slås av med
`familie.felles.klient.oppdrag.enabled=false`.

## Konfigurasjon

Miljø angis med `familie.felles.klient.miljo` (`PREPROD` eller `PROD`). URL er lik i begge miljøer fordi
familie-oppdrag-backend kalles internt i GCP.

| Miljø     | URL                                          | Scope                                                         |
|-----------|----------------------------------------------|---------------------------------------------------------------|
| `PREPROD` | `http://familie-oppdrag-backend.teamfamilie` | `api://dev-gcp.teamfamilie.familie-oppdrag-backend/.default`  |
| `PROD`    | `http://familie-oppdrag-backend.teamfamilie` | `api://prod-gcp.teamfamilie.familie-oppdrag-backend/.default` |

Properties under `familie.felles.klient.oppdrag`:

| Property                  | Standard         | Beskrivelse                                                                     |
|---------------------------|------------------|---------------------------------------------------------------------------------|
| `enabled`                 | `true`           | Slår autokonfigurasjonen av eller på.                                           |
| `fagsystem`               | Ingen, påkrevd   | Fagsystemkode, store bokstaver og siffer. Appen starter ikke uten gyldig verdi. |
| `url`                     | Se tabellen over | Valgfri overstyring.                                                            |
| `scope`                   | Fra miljø        | Valgfri overstyring på formatet `api://cluster.namespace.app/.default`.         |
| `connect-timeout`         | `2s`             | Tilkoblingstimeout for alle klientene.                                          |
| `read-timeout`            | `30s`            | Lesetimeout for oppdrag og samhandler.                                          |
| `simulering-read-timeout` | `60s`            | Lesetimeout for simulering.                                                     |
| `avstemming-read-timeout` | `150s`           | Lesetimeout for avstemming.                                                     |
| `retry.enabled`           | `true`           | Slår retry av eller på for kallene som støtter det.                             |
| `retry.max-retries`       | `2`              | Antall nye forsøk etter første kall.                                            |
| `retry.delay`             | `100ms`          | Ventetid før første nye forsøk. Dobles for hvert forsøk etter det, med jitter.  |

Uten miljø må `scope` settes. Klientene bruker Apache HttpClient fra `ApacheRequestFactory` i `klient-felles`. De følger
ikke redirects, med mindre appen setter `spring.http.clients.redirects`, og lagrer ikke cookies.

Konsumentappen må ha outbound-regel til `familie-oppdrag-backend` i namespace `teamfamilie`, og familie-oppdrag-backend
må ha inbound-regel for appen.

## Feil og personopplysninger

Alle feil fra HTTP-kallet gir `OppdragException` med operasjon, feiltype og eventuell HTTP-status. Original exception
bevares som `cause`.

| Feiltype          | Betydning                                                                      |
|-------------------|--------------------------------------------------------------------------------|
| `HTTP`            | HTTP-feil fra familie-oppdrag-backend eller tokenendepunktet. Status beholdes. |
| `TRANSPORT`       | Kallet kunne ikke gjennomføres, for eksempel ved timeout.                      |
| `UGYLDIG_RESPONS` | Svaret manglet body, manglet `data` eller kunne ikke leses.                    |
| `RESSURS_FEIL`    | Backend svarte med en `Ressurs` med annen status enn `SUKSESS`.                |

Ved `HTTP` og `RESSURS_FEIL` brukes `melding` fra backendens `Ressurs` som `message` når feltet finnes. Ellers brukes en
generell melding med metadata. Backendens `stacktrace` brukes ikke.

**`message` og stacktrace i `OppdragException` kan inneholde personopplysninger.** Det gjelder også `cause` og response
body. `message` er ofte meldingen fra backend, og den kan inneholde personidenter, saksnummer, organisasjonsnummer eller
navn på samhandlere. Cause-kjeden kan inneholde request- og responsdata, også fra tokenhentingen.

Biblioteket logger ikke exceptionen, og serialiserer den ikke som et API-svar. **Konsumenten har ansvaret for at
personopplysninger ikke lekker ved logging.** Det gjelder applikasjonslogger, feilmiddleware, Sentry/APM og feilsvar til
sluttbrukere. Logg for eksempel `operasjon`, `feiltype` og `httpStatus` i standardloggen, og send `message` og
stacktrace bare til `secureLogger`. Tokens, passord og nøkler skal aldri logges, heller ikke med `secureLogger`.

## Telemetri og konsumentoppsett

**Hold `org.springframework.web.client.DefaultRestClient` på INFO eller høyere.** På DEBUG logger Spring request-bodyen
med `toString()`. Det gjelder også tokenklientens OBO-kall, der brukertokenet er en del av bodyen. Kontrakt-DTO-ene som
`Utbetalingsoppdrag` og `PerioderForBehandling` inneholder personidenter og maskerer dem ikke i `toString()`.

Hold også `org.apache.hc.client5.http` på INFO eller høyere. På DEBUG logger Apache hele URL-en, og
`org.apache.hc.client5.http.wire` og `org.apache.hc.client5.http.headers` logger headere og body, inkludert token.

```yaml
logging:
  level:
    org.springframework.web.client: INFO
    org.springframework.web.client.DefaultRestClient: INFO
    org.springframework.http: INFO
    org.apache.hc.client5.http: INFO
```

URL-ene inneholder orgnr, tssnr og fagsystem, men ikke personidenter. Forretningsmetrikker og alarmer hører hjemme i
konsumentappen.

## Verifikasjon

Kjør modulens og avhengighetenes tester fra repoets rot:

```shell
mvn -pl oppdrag-klient -am verify
```

| Testklasse                           | Hva den verifiserer                                                                                                                                                                    |
|--------------------------------------|----------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|
| `OppdragKontraktTest`                | HTTP-metode, sti, query-parametere, JSON-body og utpakking av `Ressurs` for alle endepunktene, og validering av fagsystem og identer før kall.                                         |
| `OppdragFeilhåndteringTest`          | Feiltyper, backendmelding og retry for status og simulering, men ikke iverksetting.                                                                                                    |
| `OppdragBackendKallTest`             | URI-bygging med koding og query-parametere, JSON-headere, ukjent content-type og ugyldig JSON, standardmelding når `melding` mangler, interrupt-flagget og at `Error` ikke pakkes inn. |
| `OppdragKlientAutoConfigurationTest` | Beanvalg med og uten `KlientTokenProvider`, scope til tokenfabrikken, egne overstyringer og påkrevd fagsystem.                                                                         |
| `OppdragKlientPropertiesTest`        | Standardverdier, overstyringer og manglende konfigurasjon.                                                                                                                             |

Testene mocker HTTP-transporten og tokenfabrikken. Tilgang i familie-oppdrag-backend, Nais-policyer og ekte tokenflyt må
verifiseres i PREPROD med syntetiske testdata.

## Rollback

En konsument ruller tilbake ved å gå til forrige bibliotekversjon og forrige kallsti. Rollback av biblioteket trekker
ikke tilbake oppdrag som allerede er sendt, og angrer ikke avstemminger som allerede er kjørt.
