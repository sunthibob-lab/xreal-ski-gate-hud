package com.skigatehud.core.gps

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class GpsDiagnosisTest {
    private val now = 100_000_000_000L
    private fun fix(acc: Double, ageS: Double = 0.5, src: FixSource = FixSource.GPS) =
        GpsFix(0, now - (ageS * 1e9).toLong(), 47.0, 10.0, 1500.0, acc, source = src)
    private fun env(
        perm: LocationPermission = LocationPermission.PRECISE, on: Boolean? = true, hw: Boolean = true,
        providers: List<String> = listOf("gps", "network", "passive"), enabled: List<String> = providers,
        searching: Double? = 5.0, sats: SatelliteInfo? = null, gps: GpsFix? = null, net: GpsFix? = null,
    ) = GpsDiagnosis.of(GpsEnvironment(perm, on, hw, providers, enabled, searching, sats, gps, net, now))

    @Test fun permissionAndSettings() {
        assertEquals(GpsCause.NO_PERMISSION, env(perm = LocationPermission.NONE).cause)
        assertEquals(GpsCause.LOCATION_OFF, env(on = false).cause)
        val a = env(perm = LocationPermission.APPROXIMATE, gps = fix(1200.0))
        assertEquals(GpsCause.APPROXIMATE_ONLY, a.cause)
        assertEquals(GpsAction.GRANT_PRECISE, a.action)
        assertTrue(!a.usable)
    }

    @Test fun noReceiverMentionsNetworkFallback() {
        val d = env(hw = false, providers = listOf("network", "passive"), net = fix(800.0, src = FixSource.NETWORK))
        assertEquals(GpsCause.NO_GNSS_HARDWARE, d.cause)
        assertTrue(d.detail.contains("Network location"), d.detail)
        assertEquals(GpsCause.GPS_PROVIDER_OFF, env(enabled = listOf("network")).cause)
    }

    @Test fun searchingStatesNameTheCause() {
        assertEquals(GpsCause.STARTING, env(searching = 3.0).cause)
        assertEquals(GpsCause.NO_SATELLITE_DATA, env(searching = 40.0).cause)
        val indoors = env(searching = 45.0, sats = SatelliteInfo(0, 0))
        assertEquals(GpsCause.NO_SATELLITES, indoors.cause)
        assertTrue(indoors.detail.contains("indoors"))
        val weak = env(searching = 45.0, sats = SatelliteInfo(2, 7, 31.0))
        assertEquals(GpsCause.WEAK_SIGNAL, weak.cause)
        assertTrue(weak.detail.contains("7 satellites in view") && weak.detail.contains("31 dB-Hz"), weak.detail)
    }

    @Test fun fixGrades() {
        assertEquals(GpsCause.GOOD, env(gps = fix(3.0)).cause)
        assertTrue(env(gps = fix(3.0)).usable)
        assertEquals(GpsCause.FAIR, env(gps = fix(9.0)).cause)
        assertEquals(GpsCause.POOR_ACCURACY, env(gps = fix(40.0)).cause)
        assertEquals(GpsCause.SIGNAL_LOST, env(gps = fix(3.0, ageS = 20.0)).cause)
    }
}
