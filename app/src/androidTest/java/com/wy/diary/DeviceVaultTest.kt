package com.wy.diary

import com.wy.diary.data.repository.DeviceVault
import org.junit.Assert.*
import org.junit.Test
import androidx.datastore.preferences.core.*
import com.wy.diary.data.repository.*

class DeviceVaultTest {
    @Test fun freshProfileIsIndependentOfAddressAndPairing() {
        val prefs = mutablePreferencesOf()
        val pending = prefs.ensureProfile("A")
        assertFalse(pending.active)
        assertEquals(pending,prefs.ensureProfile("B"))
        prefs.activateOffline("B")
        val local = pending.copy(active = true)
        assertEquals(local,prefs.bind("C","owner"))
        assertEquals(local,prefs.ensureProfile("D"))
        assertEquals(ServerBinding("C","owner"),prefs.binding())
        assertTrue(runCatching { prefs.bind("D","owner") }.isFailure)
        assertTrue(runCatching { prefs.bind("C","another") }.isFailure)
        assertEquals(local,prefs.profile())
        assertEquals(ServerBinding("C","owner"),prefs.binding())
    }

    @Test fun legacyFixedIdentityKeepsOwnerWithoutGrant() {
        val prefs = mutablePreferencesOf(loggedIn to true,localId to "legacy")
        val migrated = prefs.ensureProfile("A")
        assertEquals(accountKey("A","legacy"),migrated.storageKey)
        assertEquals(migrated,prefs.ensureProfile("B"))
        assertEquals(ServerBinding("A","legacy"),prefs.binding())
        assertEquals(migrated,prefs.bind("A","legacy"))
    }

    @Test fun pairedOfflineSpaceKeepsItsKeyAndOriginalBinding() {
        val prefs = mutablePreferencesOf(space("A") to "local-only",
            stringPreferencesKey("device_owner:A") to "remote")
        val profile = prefs.ensureProfile("B")
        assertEquals(accountKey("A","local-only"),profile.storageKey)
        assertEquals(ServerBinding("A","remote"),prefs.binding())
        assertTrue(runCatching { prefs.bind("B","remote") }.isFailure)
    }

    @Test fun ambiguousLegacyProfilesFailClosedWithoutRewritingEither() {
        val prefs = mutablePreferencesOf(space("A") to "first",space("B") to "second")
        assertTrue(runCatching { prefs.ensureProfile("C") }.isFailure)
        assertNull(prefs.profile())
        assertEquals("second",prefs[space("B")])
        assertEquals(accountKey("A","first"),prefs.ensureProfile("A").storageKey)
    }

    @Test fun credentialIsBoundToServerAndLocalSpace() {
        val first = DeviceVault.seal("fixture","serverA/owner")
        assertNotEquals(first,DeviceVault.seal("fixture","serverA/owner"))
        assertEquals("fixture",DeviceVault.open(first,"serverA/owner"))
        assertTrue(runCatching { DeviceVault.open(first,"serverB/owner") }.isFailure)
        assertTrue(runCatching { DeviceVault.open(first,"serverA/other") }.isFailure)
    }

    @Test fun detachPreservesLocalSpaceAndRemovesCredential() {
        val prefs = mutablePreferencesOf()
        val local = prefs.bind("A","first")
        val secret = stringPreferencesKey("device_grant:A")
        prefs[secret] = "sealed"
        assertTrue(runCatching { prefs.detach(ServerBinding("B","first")) }.isFailure)
        assertEquals("sealed",prefs[secret])
        prefs.detach(ServerBinding("A","first"))
        assertNull(prefs[secret])
        assertNull(prefs.binding())
        assertNotNull(prefs[bindingGeneration])
        assertEquals(local,prefs.bind("B","second"))
    }
}
