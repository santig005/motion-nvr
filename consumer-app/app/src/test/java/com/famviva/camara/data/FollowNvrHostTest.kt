package com.famviva.camara.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Live view follows a camera's LAN move (2026-09-29: Camara2 .23 -> .19) and nothing else. */
class FollowNvrHostTest {

    @Test fun `a LAN move is followed`() {
        assertEquals("192.168.101.19", followNvrHost("192.168.101.23", "192.168.101.19"))
        assertEquals("192.168.101.19", followNvrHost(" 192.168.101.23 ", "192.168.101.19"))
    }

    @Test fun `same address or nothing reported keeps the stored host`() {
        assertNull(followNvrHost("192.168.101.19", "192.168.101.19"))
        assertNull(followNvrHost("192.168.101.23", null))
        assertNull(followNvrHost("192.168.101.23", ""))
    }

    @Test fun `a host the user set up elsewhere is never overwritten`() {
        assertNull(followNvrHost("100.101.102.103", "192.168.101.19"))   // Tailscale / remote
        assertNull(followNvrHost("camara.local", "192.168.101.19"))      // hostname
        assertNull(followNvrHost("192.168.0.23", "192.168.101.19"))      // another subnet
    }

    @Test fun `garbage from the NVR is ignored`() {
        assertNull(followNvrHost("192.168.101.23", "192.168.101"))
        assertNull(followNvrHost("192.168.101.23", "192.168.101.999"))
        assertNull(followNvrHost("192.168.101.23", "192.168.101.1a"))
        assertNull(followNvrHost("192.168.101.23", "192.168.101.-1"))
    }
}
