package no.nav.familie.foedselsnummer

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.time.LocalDate

class FoedselsNrTest {
    @Test
    fun kjoenn() {
        val mann = FoedselsNr("00000000191")
        val kvinne = FoedselsNr("00000000272")

        assertThat(mann.kjoenn).isEqualTo(Kjoenn.MANN)
        assertThat(kvinne.kjoenn).isEqualTo(Kjoenn.KVINNE)
    }

    @Test
    fun kontrollsifferSomInneholder0() {
        FoedselsNr("01410151940")
        FoedselsNr("01410154907")
    }

    @Test
    fun foedselsdato() {
        // 000-499 // 1900-1999
        testFdato("054200 000 59", 1900)
        testFdato("284200 499 96", 1900)
        testFdato("244299 000 73", 1999)
        testFdato("254299 499 90", 1999)

        // 500-999, overlapper alt under // 2000-2039
        testFdato("064200 500 01", 2000) // 500: overlapp 1854-1899
        testFdato("044200 749 19", 2000) // 749: overlapp 1854-1899
        testFdato("244200 900 36", 2000) // 900: overlapp 1940-1999
        testFdato("244200 999 63", 2000) // 999: overlapp 1940-1999

        testFdato("064239 500 54", 2039) // 500: overlapp 1854-1899
        testFdato("224239 749 35", 2039) // 749: overlapp 1854-1899
        testFdato("094239 900 12", 2039) // 900: overlapp 1940-1999
        testFdato("274239 999 13", 2039) // 999: overlapp 1940-1999

        // 500-749, overlapp // 1854-1899
        testFdato("034254 500 09", 1854) // 500: overlapp 2000-2039
        testFdato("074254 749 30", 1854) // 749: overlapp 2000-2039
        testFdato("074299 500 52", 1899) // 500: overlapp 2000-2039
        testFdato("074299 749 38", 1899) // 749: overlapp 2000-2039

        // 900-999, overlapp // 1940-1999
        testFdato("264240 900 17", 1940) // 900: overlapp 2000-2039
        testFdato("114240 999 98", 1940) // 999: overlapp 2000-2039
        testFdato("234299 900 09", 1999) // 900: overlapp 2000-2039
        testFdato("094299 999 09", 1999) // 999: overlapp 2000-2039
    }

    @Test
    fun `syntetiske fødselsnummer fra NAV og Skatt`() {
        testFdato("104200 000 44", 1900) // Nav/Dolly har +40 på måned
        testFdato("108200 000 27", 1900) // Skatt har +80 på måned
    }

    fun testFdato(
        fnr: String,
        year: Int,
    ) {
        assertThat(FoedselsNr(fnr.filter { it != ' ' }).foedselsdato.year).isEqualTo(year)
    }

    @Test
    fun foedseldatoDnummer() {
        val fnr = FoedselsNr("41421597586")
        val dato = LocalDate.of(2015, 2, 1)

        assertThat(fnr.foedselsdato).isEqualTo(dato)
        assertThat(FoedselsNr("41021597500").foedselsdato).isEqualTo(dato)
    }
}
