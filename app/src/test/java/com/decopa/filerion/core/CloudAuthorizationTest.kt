package com.decopa.filerion.core

import java.io.IOException
import java.net.URLEncoder
import java.security.MessageDigest
import java.util.Base64
import java.util.UUID
import org.junit.Assert.*
import org.junit.Test

class CloudAuthorizationTest {
    private val scope = UUID(0,1)
    private val issuer = "https://auth.example.invalid/issuer"
    private val redirect = "https://app.example.invalid/oauth"
    private fun enc(s: String) = URLEncoder.encode(s,"UTF-8")
    private fun callback(state: String) = "$redirect?state=$state&iss=${enc(issuer)}&code=example-code"
    private fun denied(action: () -> Unit) {
        try { action(); fail("Unexpected authorization") } catch (_: IOException) { }
    }

    @Test fun pkceChallengeAndHandoffAreExactOneShotAndWiped() {
        val auth = CloudAuthorization.start(scope,issuer,redirect)
        val request = auth.request()
        assertEquals("S256",request.method)
        assertEquals(43,request.state.length)
        assertEquals(43,request.challenge.length)
        assertNotEquals(request.state,request.challenge)
        val exchange = auth.accept(scope,callback(request.state))
        assertEquals(scope,exchange.scope)
        assertEquals(issuer,exchange.issuer)
        assertEquals(redirect,exchange.redirect)
        lateinit var code: CharArray
        lateinit var verifier: CharArray
        exchange.useOnce { c,v ->
            code=c; verifier=v
            assertEquals("example-code",String(c))
            assertEquals(43,v.size)
            val challenge = Base64.getUrlEncoder().withoutPadding().encodeToString(
                MessageDigest.getInstance("SHA-256").digest(String(v).toByteArray(Charsets.US_ASCII)))
            assertEquals(request.challenge,challenge)
        }
        assertTrue(code.all { it=='\u0000' })
        assertTrue(verifier.all { it=='\u0000' })
        denied { exchange.useOnce { _,_ -> fail("Reused handoff") } }
        denied { auth.accept(scope,callback(request.state)) }
    }

    @Test fun malformedCrossScopeAndMixupCallbacksAreTerminal() {
        val mutations: List<(String)->String> = listOf(
            { it.replace("https://app.example.invalid","https://other.example.invalid") },
            { it.replace("/oauth?","/oauth/?") },
            { "$it#fragment" },
            { "$it&state=duplicate" },
            { "$it&%73tate=duplicate" },
            { it.replace("iss=${enc(issuer)}","iss=${enc("https://other.example.invalid/issuer")}") },
            { it.replace("&iss=${enc(issuer)}","") },
            { it.replace("code=example-code","code=%FF") },
            { it.replace("code=example-code","error=access_denied") },
            { "$it&access_token=synthetic" },
            { it.replace("state=","state=wrong") }
        )
        for (mutate in mutations) {
            val auth = CloudAuthorization.start(scope,issuer,redirect)
            val request = auth.request()
            denied { auth.accept(scope,mutate(callback(request.state))) }
            denied { auth.accept(scope,callback(request.state)) }
        }
        val auth=CloudAuthorization.start(scope,issuer,redirect)
        val request=auth.request()
        denied { auth.accept(UUID(0,2),callback(request.state)) }
        denied { auth.accept(scope,callback(request.state)) }
    }

    @Test fun cancellationExpiryAndFailedExchangeNeverPermitRetry() {
        var clock = 0L
        val expired=CloudAuthorization.start(scope,issuer,redirect){clock}
        val request=expired.request()
        clock=300_000_000_000L
        denied { expired.accept(scope,callback(request.state)) }
        clock=0L
        val delayed=CloudAuthorization.start(scope,issuer,redirect){clock}
        val pending=delayed.accept(scope,callback(delayed.request().state))
        clock=300_000_000_000L
        denied { pending.useOnce { _,_ -> fail("Expired handoff") } }
        clock=0L
        denied { pending.useOnce { _,_ -> fail("Expired handoff revived") } }
        val cancelled=CloudAuthorization.start(scope,issuer,redirect)
        val before=cancelled.request()
        cancelled.close()
        denied { cancelled.accept(scope,callback(before.state)) }
        val duplicate=CloudAuthorization.start(scope,issuer,redirect)
        duplicate.request()
        denied { duplicate.request() }
        val valid=CloudAuthorization.start(scope,issuer,redirect)
        val exchange=valid.accept(scope,callback(valid.request().state))
        lateinit var captured: CharArray
        denied { exchange.useOnce { _,v -> captured=v; throw IOException("Synthetic failure") } }
        assertTrue(captured.all { it=='\u0000' })
        denied { exchange.useOnce { _,_ -> fail("Retry") } }
        for (bad in listOf("http://app.example.invalid/oauth",
            "https://app.example.invalid/oauth?x=y","https://user@app.example.invalid/oauth",
            "https://app.example.invalid/a/../oauth")) {
            try { CloudAuthorization.start(scope,issuer,bad); fail("Unsafe redirect") }
            catch (_: IllegalArgumentException) { }
        }
    }
}
