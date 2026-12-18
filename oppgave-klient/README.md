# oppgave-klient

Typet REST-klient for å opprette, søke etter, hente og endre oppgaver i Oppgaves v1-API.
Klienten har egne request- og responsmodeller. Appen har ansvar for tilgang, validering og skrivekonflikter.

## Dokumentasjon for tjenesten

Tilgang til Oppgave og aktuelle temaer må avtales med Team Oppgavehåndtering.
Appen har ansvar for behandlingsgrunnlag og for om kallet skal bruke saksbehandlerens eller systemets tilgang.

## Kom i gang

Legg til avhengigheten under familie-felles sin versjonsstyring:

```xml

<dependency>
    <groupId>no.nav.familie.felles</groupId>
    <artifactId>oppgave-klient</artifactId>
</dependency>
```

Modulen slås på når avhengigheten legges til. Sett miljø:

```yaml
familie:
  felles:
    klient:
      miljo: preprod # eller prod
```

| Miljø     | URL                                 | Scope                                               |
|-----------|-------------------------------------|-----------------------------------------------------|
| `preprod` | `https://oppgave.intern.dev.nav.no` | `api://dev-fss.oppgavehandtering.oppgave/.default`  |
| `prod`    | `https://oppgave.intern.nav.no`     | `api://prod-fss.oppgavehandtering.oppgave/.default` |

| Property                                        | Påkrevd                                 | Beskrivelse                                                                              |
|-------------------------------------------------|-----------------------------------------|------------------------------------------------------------------------------------------|
| `familie.felles.klient.miljo`                   | Ja, med mindre `url` og `scope` er satt | `preprod` eller `prod`. Velger URL og scope.                                             |
| `familie.felles.klient.oppgave.enabled`         | Nei                                     | `false` slår av autokonfigurasjonen. Standard er `true`.                                 |
| `familie.felles.klient.oppgave.url`             | Nei                                     | Overstyrer URL-en fra miljøet. HTTP og HTTPS støttes. Bruk HTTP bare lokalt og i tester. |
| `familie.felles.klient.oppgave.scope`           | Nei                                     | Overstyrer scope på formatet `api://<cluster>.<namespace>.<app>/.default`.               |
| `familie.felles.klient.oppgave.connect-timeout` | Nei                                     | Standard 2 sekunder. Mellom 1 ms og `Int.MAX_VALUE` ms.                                  |
| `familie.felles.klient.oppgave.read-timeout`    | Nei                                     | Standard 10 sekunder. Mellom 1 ms og `Int.MAX_VALUE` ms.                                 |

Uten miljø må både URL og scope settes. Klienten bruker Apache HttpClient fra `ApacheRequestFactory` i `klient-felles`
og støtter PATCH. Den følger ikke redirects, med mindre appen setter `spring.http.clients.redirects`, og lagrer ikke
cookies.
Bruk HTTPS i produksjon og en baseadresse uten query, fragment eller brukerinformasjon.

Klienten henter token gjennom `token-klient`. Appen trenger derfor miljøvariablene `NAIS_TOKEN_ENDPOINT` og
`NAIS_TOKEN_EXCHANGE_ENDPOINT`, som Nais setter når Entra ID er aktivert.

Appen må ha outbound-tilgang til riktig Oppgave-host i Nais-manifestet:

```yaml
accessPolicy:
  outbound:
    external:
      - host: oppgave.intern.dev.nav.no # oppgave.intern.nav.no i prod
```

Biblioteket oppretter ingen Nais-ressurser. Appen beholder sitt eget auth-oppsett og sin egen inbound-policy.

## Klientene

Autokonfigurasjonen lager én klasse per tokenvariant. Appen velger klient ved å injisere klassen:

| Klasse                | Token                                                | Uten brukertoken                      | Krever                                |
|-----------------------|------------------------------------------------------|---------------------------------------|---------------------------------------|
| `OppgaveOboKlient`    | OBO                                                  | Kallet stopper med `OppgaveException` | En `KlientTokenProvider`-bean i appen |
| `OppgaveHybridKlient` | OBO når tokenet har `preferred_username`, ellers M2M | Bruker maskintoken                    | En `KlientTokenProvider`-bean i appen |
| `OppgaveMaskinKlient` | M2M                                                  | Bruker alltid maskintoken             | Ingenting ekstra                      |

Bruk `OppgaveOboKlient` for handlinger på vegne av en saksbehandler, `OppgaveMaskinKlient` for systemkall og
`OppgaveHybridKlient` der samme kode kjører i begge situasjonene.

```kotlin
class OppgaveService(
    private val oppgaveKlient: OppgaveOboKlient,
)
```

Alle tre arver fra `OppgaveKlient`, og ingen er `@Primary`. Injiser ikke `OppgaveKlient` direkte. Den sier ikke
hvilken tokenvariant appen bruker, og Spring finner flere kandidater når flere klientbeans finnes.

`OppgaveOboKlient` og `OppgaveHybridKlient` opprettes bare når appen har registrert en `KlientTokenProvider`-bean.
Provideren skal levere brukertoken fra en allerede validert Entra ID-kontekst. OBO stopper før tokenveksling hvis
tokenet er null eller blankt. Injiserer appen en av disse to klassene uten provider, feiler oppstarten.

> **Hybridklienten kan bruke systemtilgang uten brukerkontekst.** Den bruker M2M hvis tokenet mangler, ikke kan
> parses som JWT eller mangler `preferred_username`. Dette er tokenvalg, ikke tokenvalidering. Appen må autorisere
> kallet og tilgangen til oppgaven. Velg OBO når handlingen alltid skal utføres på vegne av en medarbeider.
> Feil ved OBO-utveksling eller avslag fra Oppgave gir ikke et nytt forsøk med M2M.

En klient kan erstattes med en egen bean av samme konkrete klasse. Ved manuell oppretting har appen ansvar for
tokenvariant og timeouts på den injiserte `RestClient`. I tester kan du mocke den konkrete klienttypen.

## Bruk

| Klientmetode     | HTTP-kall                     | Returtype             |
|------------------|-------------------------------|-----------------------|
| `opprettOppgave` | `POST /api/v1/oppgaver`       | `Oppgave`             |
| `finnOppgaver`   | `GET /api/v1/oppgaver`        | `SokOppgaverResponse` |
| `hentOppgave`    | `GET /api/v1/oppgaver/{id}`   | `Oppgave`             |
| `patchOppgave`   | `PATCH /api/v1/oppgaver/{id}` | `Oppgave`             |

### Opprette en oppgave

Appen må lage og lagre én UUID per logisk oppretting før første POST. Gjenbruk UUID-en ved retry og etter omstart.
Ikke utled den fra personopplysninger eller korrelasjons-ID. `uuid` er obligatorisk og har ingen standardverdi.

```kotlin
val oppgave = oppgaveKlient.opprettOppgave(
    OpprettOppgaveRequest(
        aktivDato = LocalDate.now(),
        oppgavetype = "TEST",
        prioritet = Prioritet.NORM,
        tema = "BID",
        uuid = lagretOpprettingsUuid,
    ),
)
```

Bruk tema og oppgavetype som er gyldige for appen. Serveren avgjør hvilke felt og kombinasjoner som kreves.

Ved POST 409 med et gyldig, positivt heltall `oppgaveId` i feilresponsen henter klienten eksisterende oppgave med GET.
Den returnerer GET-resultatet som en vanlig `Oppgave`, med samme klientvariant og korrelasjons-ID.
POST og påfølgende GET har hvert sitt retry-budsjett, som standard maksimalt tre kall hver.

Serveren sammenligner UUID-en, ikke requestinnholdet. En gjenfunnet oppgave returneres i sin nåværende tilstand.
Gjenbruk av UUID for et annet formål kan derfor returnere feil oppgave. Klienten garanterer ikke «exactly once»
eller beskyttelse mot samtidige opprettinger.

Andre 409-svar eller en uleselig duplikatrespons gir original POST-feil uten GET. Hvis GET feiler, kastes GET-feilen.
En ukjent enumverdi i POST- eller GET-responsen gir `UGYLDIG_RESPONS`, selv om oppgaven er lagret.
Ved uklart utfall må appen undersøke resultatet og beholde samme UUID ved et nytt opprettingsforsøk.

### Søke og hente

```kotlin
val treff = oppgaveKlient.finnOppgaver(
    FinnOppgaverRequest(
        statuskategori = Oppgavestatuskategori.AAPEN,
        limit = 100,
    ),
)

val oppgave = oppgaveKlient.hentOppgave(oppgaveId)
```

Et søk henter én side. Appen styrer `limit` og `offset`. Utelatte verdier velger Oppgave.
`SokOppgaverResponse` inneholder `antallTreffTotalt` og `oppgaver`. Søkefiltre sendes i URL-en og kan inneholde
personopplysninger. Se [Logging og personopplysninger](#logging-og-personopplysninger).

### Endre en oppgave

Fordeling, ferdigstilling og andre endringer gjøres med PATCH. Requesten krever oppgavens `versjon`:

```kotlin
val oppgave = oppgaveKlient.hentOppgave(oppgaveId)
val endret = oppgaveKlient.patchOppgave(
    id = oppgave.id,
    request = PatchOppgaveRequest(
        versjon = oppgave.versjon,
        status = PatchFelt.Verdi(Oppgavestatus.AAPNET),
    ),
)
```

Øvrige PATCH-felt bruker `PatchFelt<T>`:

| Verdi i Kotlin                 | JSON            | Betydning                                    |
|--------------------------------|-----------------|----------------------------------------------|
| `PatchFelt.Utelatt` (standard) | Feltet mangler  | Behold eksisterende verdi.                   |
| `PatchFelt.Null`               | `"felt": null`  | Be om nullstilling der Oppgave tillater det. |
| `PatchFelt.Verdi(verdi)`       | `"felt": verdi` | Sett ny verdi.                               |

Bare `Utelatt` utelates ved serialisering. Tom streng og `false` beholdes. Bruk `Null`, ikke `Verdi(null)`,
for nullstilling. Serialiseringen endrer ikke appens globale `ObjectMapper`.

Ved PATCH 409 må appen håndtere konflikten. Klienten henter ikke ny versjon eller overskriver automatisk.
Retry bruker samme body og versjon. Hvis endringen ble lagret før serveren svarte med 502, 503 eller 504,
kan neste forsøk gi versjonskonflikt. Undersøk utfallet før et nytt skriveforsøk.

`mappeId` støttes i oppretting, PATCH, søk og respons. v1-PATCH støtter strukturert kommentar, men klienten har
ingen egne mappe-, kommentar-, bulk- eller v2-operasjoner.

### Modeller og validering

Modellene ligger i `no.nav.familie.oppgave.modell`. Responsene ignorerer ukjente felt, men avviser ukjente enumverdier.
Status og prioritet bruker enums. Tema, oppgavetype og behandlingskategorier er strenger fra eksterne kodeverk.
Datoer bruker `LocalDate`, responstidspunkter `OffsetDateTime` og tidsgrenser i søk `LocalDateTime`.
Jackson 3 kan normalisere offset til UTC ved lesing. Tidspunktet beholdes, men ikke nødvendigvis original offset.

Bruk `personident` for personkobling ved oppretting. `aktoerId` finnes også for den eldre serverkontrakten.
`personident` er et skrivefelt, ikke et responsfelt. Metadata bruker `Map<MetadataKey, String>` med enum-navn som
JSON-nøkler, for eksempel `NORM_DATO`. At `kommentar` finnes i responsmodellen, garanterer ikke at serveren fyller
feltet.

Klienten validerer ikke requests lokalt. Appen må selv utløse Jakarta-feltannotasjonene, for eksempel med
`Validator.validate(request)` eller `@Validated` og `@Valid` på sin egen Spring-bean. Klientmetodene er `final`
og har ingen proxybasert requestvalidering. PATCH har ingen Jakarta-valideringsregler for `PatchFelt`.
Serveren validerer felt, kodeverk og tilgang; lokale valideringsfeil håndteres ikke av klienten.

### Korrelasjons-ID

Alle fire metodene tar en valgfri `korrelasjonsId`. Verdien sendes som `X-Correlation-ID`. Klienten bruker
eksplisitt verdi, ellers MDC-verdien `callId`, ellers en ny tilfeldig UUID. Verdien beholdes ved retry og i
`OppgaveException.korrelasjonsId`. Bruk tekniske verdier, aldri personopplysninger eller verdier utledet fra dem.

Klienten skriver ikke til MDC. Appen må videreføre konteksten ved trådbytte og i coroutines. En eksplisitt
`X-Correlation-ID` overstyrer ikke klientfabrikkens `Nav-Call-Id` eller MDC-kontekst.

## Feil

Feil fra HTTP-operasjonene kastes som `OppgaveException`, med `operasjon`, `feiltype`, eventuell `httpStatus`
og `korrelasjonsId`.

`OppgaveException` bruker argumentrekkefølgen `operasjon`, `korrelasjonsId`, `feiltype`, `httpStatus`,
`cause`, `message`. `httpStatus` har null som standardverdi. Oppdater posisjonelle konstruktørkall og kompiler på nytt.

| Situasjon                                       | `feiltype`        | `httpStatus` | `cause`                                   |
|-------------------------------------------------|-------------------|--------------|-------------------------------------------|
| HTTP 4xx eller 5xx                              | `HTTP`            | Statuskoden  | Opprinnelig `RestClientResponseException` |
| Timeout, nettverksfeil eller annen teknisk feil | `TRANSPORT`       | `null`       | Opprinnelig exception                     |
| Svaret har tom body                             | `UGYLDIG_RESPONS` | `null`       | `null`                                    |
| Ugyldig JSON, ukjent enum eller innholdstype    | `UGYLDIG_RESPONS` | `null`       | Opprinnelig lesefeil                      |

Ved HTTP-feil brukes feilresponsens `feilmelding` som `message` når feltet er en ikke-blank JSON-streng.
Ellers brukes en generell melding med metadata og prefikset `Kall mot oppgave feilet`.
Meldingen bevares uendret, også med linjeskift og kontrolltegn.
Behandle den som data, ikke som en ferdig logglinje.

HTTP-statusen kan komme fra Oppgave eller tokenendepunktet. Klienten skiller ikke mellom disse og oversetter
ikke 404 til `null`. Etter retry brukes siste feil. Tidligere forsøk legges ikke til som suppressed exceptions.
En direkte `InterruptedException` bevares som `cause`, og klienten setter interrupt-flagget. `Error` kastes videre
uendret.

## Logging og personopplysninger

Appen har ansvar for logging og instrumentering. Klientens egen feilhåndtering logger ikke exceptions eller
serialiserer dem som API-svar, men Spring og eksterne verktøy kan gjøre det.

- Hele `OppgaveException` er potensielt sensitiv, inkludert `message`, `cause`, headere, response body og stacktrace.
  Feil kan inneholde personidentifikatorer, Nav-ident og fritekst. Ikke logg eller eksponer dem ukritisk.
- Request- og responsmodellene skjuler feltinnhold i `toString()`. Det beskytter ikke JSON, URL-er, headere,
  response body eller direkte logging av felt. Passord, tokens og nøkler skal aldri logges, heller ikke i secureLogs.
- **Avklar metadata og søkefilteret `metadataverdi` med Team Oppgavehåndtering før bruk.** Innhold, datakategorier
  og behandlingsgrunnlag må være avklart. Verdiene behandles som potensielt sensitive personopplysninger.

Hold `org.springframework.web.client.DefaultRestClient` og `org.springframework.core.retry` på INFO eller høyere.
Ved OBO-utveksling kan DEBUG-loggen vise `user_token` fra tokenrequestens body. Spring Retry kan logge
exception og stacktrace, inkludert sensitiv feilrespons. En egen secureLogger beskytter ikke Springs logger.

```yaml
logging:
  level:
    root: INFO
    org.springframework.web.client: INFO
    org.springframework.web.client.DefaultRestClient: INFO
    org.springframework.http: INFO
    org.springframework.core.retry: INFO
    org.apache.hc.client5.http: INFO
```

Søk sender filterverdier i query-parametere. Klienten bruker en verdifri URI-mal i Spring-observasjoner, men
instrumentering kan fortsatt registrere hele URL-en. Rens eller deaktiver sensitive attributter som `url.full`,
`url.query` og `http.url`, samt body-, header- og exception-opptak i APM, proxy- og transportlogger.
Hold hele `org.apache.hc.client5.http` på INFO eller høyere. På DEBUG logger Apache hele URL-en med query, og
`org.apache.hc.client5.http.wire` og `org.apache.hc.client5.http.headers` logger headere og innhold, inkludert token.
Tokenendepunktets trafikk må også beskyttes mot sensitiv logging.
Bruk operasjonsnavn, rutemal, status og varighet i telemetri, ikke faktisk URL, query eller oppgaveinnhold.

`uriForLogging` gir en URI uten query, fragment og brukerinformasjon:

```kotlin
val uri = oppgaveKlient.uriForLogging()
val uriMedOppgaveId = oppgaveKlient.uriForLogging(oppgaveId)
```

Oppgave-ID beholdes i stien. Metoden gjør ingen HTTP-kall og endrer ikke faktisk request-URI eller feilmeldinger.

## Retry

Retry er på som standard for alle fire operasjoner og alle tre klientvarianter. `OppgaveKlient` arver fra
`RetryKlient` i `klient-felles`, som bruker Spring `RetryTemplate` og `RetryPolicy`. Det krever ingen Spring-proxy.

Innstillingene ligger under `familie.felles.klient.oppgave.retry`:

| Property      | Standard | Betydning                                                              |
|---------------|----------|------------------------------------------------------------------------|
| `enabled`     | `true`   | `false` gir bare ett kall.                                             |
| `max-retries` | `2`      | 1–5 nye forsøk etter første kall, altså tre kall totalt som standard.  |
| `delay`       | `100ms`  | Første ventetid. Mellom 1 ms og 1 sekund.                              |

```yaml
familie:
  felles:
    klient:
      oppgave:
        retry:
          enabled: false
```

Ved manuell oppretting tar klientene en valgfri `retry` av typen `RetryKlientProperties`.
Innstillingene bindes og valideres ved oppstart. Ugyldige retry-verdier gjør at oppstarten feiler.
Manuell oppretting utløser ikke Bean Validation automatisk.

Klienten gjentar hele HTTP-kallet ved 502, 503 og 504, også hvis feilen kommer fra tokeninnhenting.
Bare toppnivåfeilen vurderes. Andre statuser, transportfeil, timeout og ugyldige responser gjentas ikke.
Samme request og korrelasjons-ID brukes ved hvert forsøk. For skrivekall gjelder forbeholdene om UUID og
versjonskonflikter under [Bruk](#bruk).

Ventetiden og jitteren øker med faktor 2 mellom forsøkene. Med standardoppsettet venter klienten 100–150 ms
før første nye forsøk og 100–300 ms før det andre. Avbrudd under ventetiden stopper nye forsøk og beholder
interrupt-flagget. En pågående socket-lesing avbrytes ikke nødvendigvis.

Hvert nytt forsøk kjører interceptorene på nytt, inkludert tokeninnhenting. Tokenhenteren har i tillegg ett eget
nytt forsøk ved transportfeil eller HTTP 5xx. Ved vedvarende 502, 503 eller 504 fra tokenendepunktet kan
standardoppsettet gi opptil seks tokenkall. Egen retry i appen multipliserer antallet kall.

Spring Retry kan logge sensitive feil på DEBUG. Følg loggoppsettet under
[Logging og personopplysninger](#logging-og-personopplysninger).
