package com.fxinternet.android.core

import com.fxinternet.android.data.displayNodeLabel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MihomoClientTest {

    @Test
    fun `parses provider leaf nodes with extra gstatic history and top-level history`() {
        val json = """
            {
              "name": "SUB",
              "proxies": [
                {
                  "name": "JMS-123@c51s4.portablesubmarines.com:443",
                  "type": "Shadowsocks",
                  "alive": true,
                  "history": [
                    {"time": "2026-12-23T16:10:00+08:00", "delay": 180}
                  ],
                  "extra": {
                    "https://www.gstatic.com/generate_204": {
                      "alive": true,
                      "history": [
                        {"time": "2026-12-23T16:18:12+08:00", "delay": 142}
                      ]
                    }
                  }
                },
                {
                  "name": "JMS-123@c51s801.portablesubmarines.com:443",
                  "type": "Shadowsocks",
                  "alive": false,
                  "history": [
                    {"time": "2026-12-23T16:18:12+08:00", "delay": 0}
                  ]
                },
                {
                  "name": "JMS-123@c51s5.portablesubmarines.com:443",
                  "type": "Shadowsocks",
                  "alive": true,
                  "history": []
                }
              ]
            }
        """.trimIndent()

        val parsed = OkHttpMihomoClient.parseProviderProxiesJson(json)
        assertEquals(3, parsed.size)

        val s4 = parsed["JMS-123@c51s4.portablesubmarines.com:443"]!!
        assertTrue(s4.alive)
        assertEquals(142, s4.lastDelayMs)
        assertEquals("2026-12-23T16:18:12+08:00", s4.lastCheckTime)

        val s801 = parsed["JMS-123@c51s801.portablesubmarines.com:443"]!!
        assertFalse(s801.alive)
        assertNull(s801.lastDelayMs)

        val s5 = parsed["JMS-123@c51s5.portablesubmarines.com:443"]!!
        assertTrue(s5.alive)
        assertNull(s5.lastDelayMs)
        assertNull(s5.lastCheckTime)
    }

    @Test
    fun `displayNodeLabel compacts fqdn hostnames while keeping custom labels intact`() {
        assertEquals("c51s4", displayNodeLabel("JMS-123@c51s4.portablesubmarines.com:443"))
        assertEquals("c51s1 :10858", displayNodeLabel("JMS-123@c51s1.portablesubmarines.com:10858"))
        assertEquals("c51s2", displayNodeLabel("c51s2.portablesubmarines.com"))
        assertEquals("香港 IEPL 01", displayNodeLabel("香港 IEPL 01"))
        assertEquals("c59s1-LA-CN2", displayNodeLabel("JMS@c59s1-LA-CN2"))
    }
}
