# fx-internet Android

`fx-internet` 的 Android 手机版（面向小米 HyperOS 4 / Android 15–16 优化）：**按应用白名单系统级分流 + 全天候后台常驻 + `mihomo` 吞吐巡检零人工闭环**。

## 架构设计

```
未勾选的国内 App ──────────────────────────────▶ Android 原生直连（不进 TUN，零损耗）

勾选的白名单 App ──VpnService(addAllowedApplication)──▶ hev-socks5-tunnel (JNI + mapdns)
                                                            │ SOCKS5 127.0.0.1:7897 (域名直传)
                                                            ▼
                                                     libmihomo.so (ARM64 独立进程)
                                                      ├── 规则引擎（智能混合：国内域名直连 / 境外走 PROXY；或全代理）
                                                      ├── proxy-provider SUB (每 30 分钟 proxy:DIRECT 自动拉订阅)
                                                      └── PROXY (select) ──▶ AUTO (url-test) + 节点池
                                                            ▲
                                                 PatrolEngine (Kotlin 协程状态机)
                                                 Wi-Fi：每小时轻测/定时实测，拥堵钉最快，消退自动交还 AUTO
                                                 4G/5G：默认零流量省流模式（免费测活 + 故障秒切）
                                                 切网 / 亮屏：自动清理僵尸连接 + 零流量自检
```

## 构建与复现

1. 下载预构建二进制与地理规则资产（`libmihomo.so`、`hev-socks5-tunnel.aar`、`geosite.dat`、`country.mmdb`）：
   ```bash
   ./scripts/fetch-payload.sh
   ```
2. 编译并运行单元测试：
   ```bash
   gradle testDebugUnitTest assembleRelease
   ```
   输出 APK 位于 `app/build/outputs/apk/release/app-release.apk`。

## 小米 HyperOS 4 首次安装保活清单

在 App 内的「设置与保活」页可一键跳转完成以下 5 项一次性设置：

1. **忽略电池优化**（已内置实时检测与一键授权）
2. **开启小米自启动权限**
3. **小米省电策略 → 无限制**
4. **系统 VPN 设置 → 开启「始终开启的 VPN」**（⚠️ **不要勾选**「阻断未经 VPN 的连接」，否则未进白名单的国内直连软件会断网）
5. **多任务卡片加锁**（防止一键清理误杀）+ 保留下拉通知栏状态条（也可把 `fx-internet` 快捷磁贴添加到控制中心）
