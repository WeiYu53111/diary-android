package com.wy.diary

import com.wy.diary.data.repository.pairingIdentity
import org.junit.Assert.*
import com.wy.diary.data.repository.serverOrigin
import org.junit.Test

class DeviceIdentityTest {
    @Test fun firstLoginAndRenewalUseStableIdentity() {
        assertEquals("owner",pairingIdentity("",null,"owner"))
        assertEquals("owner",pairingIdentity("owner",null,"owner"))
        assertEquals("owner",pairingIdentity("owner","owner","owner"))
    }

    @Test fun offlineImportRetainsLocalSpaceAndLocksItsFirstOwner() {
        assertEquals("local-only",pairingIdentity("local-only",null,"owner"))
        assertEquals("local-only",pairingIdentity("local-only","owner","owner"))
        assertTrue(runCatching { pairingIdentity("local-only","owner","other") }.isFailure)
    }

    @Test fun rejectSwitchingLegacyAccount() {
        assertTrue(runCatching { pairingIdentity("legacy",null,"other") }.isFailure)
        assertTrue(runCatching { pairingIdentity("",null,"local-only") }.isFailure)
    }

    @Test fun normalizesOnlyServerOrigins() {
        assertEquals("https://example.org",serverOrigin(" https://EXAMPLE.org:443/ ",false))
        assertEquals("http://10.0.2.2:7080",serverOrigin("http://10.0.2.2:7080",true))
        for (value in listOf("http://example.org","https://user@example.org","https://example.org/api",
            "https://example.org?param=1","https://example.org#fragment","file:///tmp","https://example.org:90000")) {
            assertTrue(value,runCatching { serverOrigin(value,false) }.isFailure)
        }
    }
}
