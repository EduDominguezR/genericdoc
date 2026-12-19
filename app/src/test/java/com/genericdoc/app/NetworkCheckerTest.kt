package com.genericdoc.app

import com.genericdoc.app.net.NetworkCapabilitiesProvider
import com.genericdoc.app.net.NetworkChecker
import com.genericdoc.app.net.NetworkState
import org.junit.Assert.assertEquals
import org.junit.Test

class NetworkCheckerTest {

    private class FakeProvider(
        private val active: Boolean,
        private val validated: Boolean,
        private val wifiOrEthernet: Boolean,
        private val notMetered: Boolean
    ) : NetworkCapabilitiesProvider {
        override fun hasActiveNetwork(): Boolean = active
        override fun isValidated(): Boolean = validated
        override fun isWifiOrEthernet(): Boolean = wifiOrEthernet
        override fun isNotMetered(): Boolean = notMetered
    }

    @Test
    fun `returns NONE when there is no active network`() {
        val checker = NetworkChecker(FakeProvider(active = false, validated = true, wifiOrEthernet = true, notMetered = true))
        assertEquals(NetworkState.NONE, checker.getNetworkState())
    }

    @Test
    fun `returns NONE for unvalidated Wi-Fi`() {
        val checker = NetworkChecker(FakeProvider(active = true, validated = false, wifiOrEthernet = true, notMetered = true))
        assertEquals(NetworkState.NONE, checker.getNetworkState())
    }

    @Test
    fun `returns UNMETERED for validated unmetered Wi-Fi or Ethernet`() {
        val checker = NetworkChecker(FakeProvider(active = true, validated = true, wifiOrEthernet = true, notMetered = true))
        assertEquals(NetworkState.UNMETERED, checker.getNetworkState())
    }

    @Test
    fun `returns METERED for validated mobile data`() {
        val checker = NetworkChecker(FakeProvider(active = true, validated = true, wifiOrEthernet = false, notMetered = false))
        assertEquals(NetworkState.METERED, checker.getNetworkState())
    }

    @Test
    fun `returns METERED for validated metered Wi-Fi or hotspot`() {
        val checker = NetworkChecker(FakeProvider(active = true, validated = true, wifiOrEthernet = true, notMetered = false))
        assertEquals(NetworkState.METERED, checker.getNetworkState())
    }

    @Test
    fun `returns METERED for validated cellular even if notMetered flag is set`() {
        val checker = NetworkChecker(FakeProvider(active = true, validated = true, wifiOrEthernet = false, notMetered = true))
        assertEquals(NetworkState.METERED, checker.getNetworkState())
    }

    @Test
    fun `formatMegabytes formats edge and typical APK sizes`() {
        assertEquals("0.0", NetworkState.formatMegabytes(0L))
        assertEquals("0.0", NetworkState.formatMegabytes(-50L))
        assertEquals("0.1", NetworkState.formatMegabytes(10_000L))
        assertEquals("1.0", NetworkState.formatMegabytes(1024L * 1024L))
        assertEquals("24.5", NetworkState.formatMegabytes((24.5 * 1024 * 1024).toLong()))
    }
}
