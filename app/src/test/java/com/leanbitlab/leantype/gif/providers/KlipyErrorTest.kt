package com.leanbitlab.leantype.gif.providers

import com.leanbitlab.leantype.gif.Contract
import org.junit.Assert.assertEquals
import org.junit.Test

class KlipyErrorTest {
    private fun code(http: Int, body: String = "") = KlipyProvider.httpError(http, body).errorCode

    @Test fun invalidKeyIsNotANetworkError() {
        val body = """{"result":false,"errors":{"message":["The provided API key is invalid."]}}"""
        assertEquals(Contract.ERR_NOT_CONFIGURED, code(404, body))
    }

    @Test fun otherErrorsKeepTheirMeaning() {
        assertEquals(Contract.ERR_NETWORK, code(404, """{"result":false,"errors":{"message":["Route not found"]}}"""))
        assertEquals(Contract.ERR_NETWORK, code(500))
        assertEquals(Contract.ERR_NOT_CONFIGURED, code(401))
        assertEquals(Contract.ERR_NOT_CONFIGURED, code(403))
        assertEquals(Contract.ERR_RATE_LIMITED, code(429))
    }
}
