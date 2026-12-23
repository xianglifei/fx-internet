package com.fxinternet.android.core

import com.fxinternet.android.data.TunnelSplitMode

object MihomoConfigBuilder {
    const val MIXED_PORT = 7897
    const val CONTROLLER_PORT = 19090
    const val TUN_IPV4 = "10.10.10.1"
    const val TUN_IPV6 = "fc00::1"
    const val TUN_MTU = 8500
    const val MAPDNS_ADDR = "198.18.0.2"
    const val PROVIDER_NAME = "SUB"

    fun yamlQuote(raw: String): String {
        val escaped = raw
            .replace("\\", "\\\\")
            .replace("\"", "\\\"")
            .replace("\r", "")
            .replace("\n", "")
        return "\"$escaped\""
    }

    fun buildMihomoYaml(
        subscriptionUrl: String,
        controllerSecret: String,
        splitMode: TunnelSplitMode,
        mixedPort: Int = MIXED_PORT,
        controllerPort: Int = CONTROLLER_PORT
    ): String {
        val cleanUrl = subscriptionUrl.trim()
        require(cleanUrl.startsWith("http://") || cleanUrl.startsWith("https://")) {
            "订阅链接必须以 http:// 或 https:// 开头"
        }

        val rulesBlock = when (splitMode) {
            TunnelSplitMode.SMART_HYBRID -> """
                |rules:
                |  - DOMAIN,invite.linuxdo.org,DIRECT
                |  - GEOSITE,private,DIRECT
                |  - GEOSITE,cn,DIRECT
                |  - GEOSITE,geolocation-!cn,PROXY
                |  - GEOIP,private,DIRECT,no-resolve
                |  - GEOIP,CN,DIRECT
                |  - MATCH,PROXY
            """.trimMargin()

            TunnelSplitMode.ALL_PROXY -> """
                |rules:
                |  - GEOSITE,private,DIRECT
                |  - GEOIP,private,DIRECT,no-resolve
                |  - MATCH,PROXY
            """.trimMargin()
        }

        return """
            |# ==== fx-internet Android 托管配置（自动生成，勿手改）====
            |mixed-port: $mixedPort
            |allow-lan: false
            |ipv6: true
            |mode: rule
            |log-level: info
            |unified-delay: true
            |tcp-concurrent: true
            |external-controller: 127.0.0.1:$controllerPort
            |secret: ${yamlQuote(controllerSecret)}
            |
            |profile:
            |  store-selected: true
            |  store-fake-ip: false
            |
            |sniffer:
            |  enable: true
            |  parse-pure-ip: true
            |  sniff:
            |    HTTP:
            |      ports: [80, 8080-8880]
            |      override-destination: true
            |    TLS:
            |      ports: [443, 8443]
            |    QUIC:
            |      ports: [443, 8443]
            |
            |dns:
            |  enable: true
            |  enhanced-mode: normal
            |  default-nameserver:
            |    - 223.5.5.5
            |    - 119.29.29.29
            |  proxy-server-nameserver:
            |    - 223.5.5.5
            |    - 119.29.29.29
            |  nameserver:
            |    - https://223.5.5.5/dns-query
            |    - https://120.53.53.53/dns-query
            |
            |proxy-providers:
            |  $PROVIDER_NAME:
            |    type: http
            |    url: ${yamlQuote(cleanUrl)}
            |    interval: 1800
            |    # 订阅拉取强制直连，避免全节点失效时无法拉取新 IP 自愈
            |    proxy: DIRECT
            |    path: ./providers/sub.yaml
            |    health-check:
            |      enable: true
            |      url: https://www.gstatic.com/generate_204
            |      interval: 300
            |      timeout: 3000
            |
            |proxy-groups:
            |  - name: PROXY
            |    type: select
            |    proxies:
            |      - AUTO
            |    use:
            |      - $PROVIDER_NAME
            |  - name: AUTO
            |    type: url-test
            |    use:
            |      - $PROVIDER_NAME
            |    url: https://www.gstatic.com/generate_204
            |    interval: 300
            |    tolerance: 50
            |
            |$rulesBlock
            |
        """.trimMargin()
    }

    fun buildTunnelYaml(mixedPort: Int = MIXED_PORT): String {
        return """
            |tunnel:
            |  mtu: $TUN_MTU
            |  ipv4: $TUN_IPV4
            |  ipv6: '$TUN_IPV6'
            |
            |socks5:
            |  port: $mixedPort
            |  address: 127.0.0.1
            |  udp: 'udp'
            |
            |mapdns:
            |  address: $MAPDNS_ADDR
            |  port: 53
            |  network: 100.64.0.0
            |  netmask: 255.192.0.0
            |  cache-size: 10000
            |
            |misc:
            |  task-stack-size: 81920
            |  connect-timeout: 10000
            |  tcp-read-write-timeout: 300000
            |  udp-read-write-timeout: 60000
            |  log-level: warn
            |
        """.trimMargin()
    }
}
