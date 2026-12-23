package com.fxinternet.android.core

import com.fxinternet.android.data.TunnelSplitMode
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MihomoConfigBuilderTest {

    @Test
    fun `smart hybrid config keeps subscription direct and includes cn rules`() {
        val url = "https://example.com/sub?id=123&token=a&b=c&format=clash"
        val yaml = MihomoConfigBuilder.buildMihomoYaml(
            subscriptionUrl = url,
            controllerSecret = "sec123",
            splitMode = TunnelSplitMode.SMART_HYBRID
        )

        assertTrue(yaml.contains("url: \"$url\""))
        assertTrue(yaml.contains("proxy: DIRECT"))
        assertTrue(yaml.contains("enhanced-mode: normal"))
        assertTrue(yaml.contains("sniffer:"))
        assertTrue(yaml.contains("- GEOSITE,cn,DIRECT"))
        assertTrue(yaml.contains("- GEOSITE,geolocation-!cn,PROXY"))
        assertTrue(yaml.contains("- GEOIP,CN,DIRECT"))
        assertTrue(yaml.contains("- MATCH,PROXY"))
    }

    @Test
    fun `all proxy mode omits cn direct rules while preserving private direct`() {
        val yaml = MihomoConfigBuilder.buildMihomoYaml(
            subscriptionUrl = "https://example.com/sub",
            controllerSecret = "sec123",
            splitMode = TunnelSplitMode.ALL_PROXY
        )

        assertTrue(yaml.contains("- GEOSITE,private,DIRECT"))
        assertTrue(yaml.contains("- GEOIP,private,DIRECT,no-resolve"))
        assertTrue(yaml.contains("- MATCH,PROXY"))
        assertFalse(yaml.contains("- GEOSITE,cn,DIRECT"))
    }

    @Test(expected = IllegalArgumentException::class)
    fun `rejects non-http subscription url`() {
        MihomoConfigBuilder.buildMihomoYaml(
            subscriptionUrl = "ftp://bad.example.com/sub",
            controllerSecret = "sec",
            splitMode = TunnelSplitMode.SMART_HYBRID
        )
    }

    @Test
    fun `tunnel yaml configures mapdns and local socks5`() {
        val tproxy = MihomoConfigBuilder.buildTunnelYaml()
        assertTrue(tproxy.contains("port: 7897"))
        assertTrue(tproxy.contains("address: 127.0.0.1"))
        assertTrue(tproxy.contains("address: 198.18.0.2"))
        assertTrue(tproxy.contains("network: 100.64.0.0"))
    }
}
