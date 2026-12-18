package no.nav.familie.felles.tokenklient.tokenx

import no.nav.familie.felles.tokenklient.TokenHenter
import org.springframework.beans.factory.annotation.Value
import org.springframework.boot.http.client.HttpClientSettings
import org.springframework.stereotype.Component
import org.springframework.web.client.RestClient

@Component
class TokenXClient(
    @param:Value("\${NAIS_TOKEN_EXCHANGE_ENDPOINT}") private val tokenEndpoint: String,
    appInnstillinger: HttpClientSettings? = null,
) {
    private val restClient: RestClient = TokenHenter.lagRestKlient(appInnstillinger)

    fun hentToken(
        scope: String,
        brukerToken: String,
    ): String {
        val body =
            mapOf(
                "identity_provider" to "tokenx",
                "target" to scope,
                "user_token" to brukerToken,
            )
        return TokenHenter.hentToken(restClient, tokenEndpoint, body)
    }
}
