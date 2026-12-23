package com.fxinternet.android.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.ContentPaste
import androidx.compose.material.icons.outlined.RadioButtonUnchecked
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.fxinternet.android.data.AppSettings
import com.fxinternet.android.data.GatewayUiState
import com.fxinternet.android.data.TunnelSplitMode

@Composable
fun SettingsScreen(
    state: GatewayUiState,
    settings: AppSettings,
    keepAlive: KeepAliveStatus,
    onSaveSubscription: (String, String) -> Unit,
    onSelectSplitMode: (TunnelSplitMode) -> Unit,
    onToggleAutoStart: (Boolean) -> Unit,
    onToggleCellularPatrol: (Boolean) -> Unit,
    onToggleQuietHours: (Boolean) -> Unit,
    onSelectQuota: (Int) -> Unit,
    onRestartKernel: () -> Unit,
    onRefreshKeepAlive: () -> Unit
) {
    val fx = LocalFxPalette.current
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current

    var subInput by remember(settings.subscriptionUrl) { mutableStateOf(settings.subscriptionUrl) }
    var filterInput by remember(settings.nodeFilter) { mutableStateOf(settings.nodeFilter) }
    var showSubUrl by remember { mutableStateOf(false) }
    var showLogs by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) { onRefreshKeepAlive() }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(fx.bg),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // 1. Subscription settings
        item {
            SectionCard(title = "订阅配置（直连自动每 30 分钟更新）") {
                OutlinedTextField(
                    value = subInput,
                    onValueChange = { subInput = it },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("Clash / Mihomo 订阅链接") },
                    placeholder = { Text("https://...") },
                    singleLine = true,
                    visualTransformation = if (showSubUrl) VisualTransformation.None else PasswordVisualTransformation(),
                    trailingIcon = {
                        Row {
                            IconButton(onClick = {
                                val pasted = clipboard.getText()?.text?.trim()
                                if (!pasted.isNullOrBlank()) subInput = pasted
                            }) {
                                Icon(Icons.Outlined.ContentPaste, contentDescription = "粘贴", modifier = Modifier.size(18.dp))
                            }
                            IconButton(onClick = { showSubUrl = !showSubUrl }) {
                                Icon(
                                    imageVector = if (showSubUrl) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility,
                                    contentDescription = "显示/隐藏",
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    },
                    shape = RoundedCornerShape(10.dp)
                )
                Spacer(modifier = Modifier.height(8.dp))
                OutlinedTextField(
                    value = filterInput,
                    onValueChange = { filterInput = it },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("节点名称过滤关键词（选填，留空=全部节点）") },
                    placeholder = { Text("例如 JMS") },
                    singleLine = true,
                    shape = RoundedCornerShape(10.dp)
                )
                Spacer(modifier = Modifier.height(10.dp))
                Button(
                    onClick = { onSaveSubscription(subInput, filterInput) },
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(10.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = fx.accent, contentColor = Color.White)
                ) {
                    Text(if (state.vpnRunning) "保存并重载内核配置" else "保存订阅配置")
                }
            }
        }

        // 2. Tunnel internal split mode
        item {
            SectionCard(title = "白名单应用内分流策略") {
                TunnelSplitMode.entries.forEach { mode ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .clickable { onSelectSplitMode(mode) }
                            .padding(vertical = 6.dp),
                        verticalAlignment = Alignment.Top
                    ) {
                        RadioButton(
                            selected = settings.tunnelSplitMode == mode,
                            onClick = { onSelectSplitMode(mode) }
                        )
                        Column(modifier = Modifier.padding(top = 8.dp)) {
                            Text(mode.label, color = fx.text, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                            Text(mode.description, color = fx.dim, fontSize = 12.sp, lineHeight = 17.sp)
                        }
                    }
                }
            }
        }

        // 3. Automation & Mobile Patrol Settings
        item {
            SectionCard(title = "全自动与省流巡检策略") {
                SettingSwitchRow(
                    title = "开机自动启动代理",
                    subtitle = "重启手机或更新 App 后自动恢复后台运行",
                    checked = settings.autoStartOnBoot,
                    onCheckedChange = onToggleAutoStart
                )
                HorizontalDivider(color = fx.border.copy(alpha = 0.5f))
                SettingSwitchRow(
                    title = "移动网络 (4G/5G) 允许吞吐下载实测",
                    subtitle = "关闭时移动网络零流量：仅做免费延迟测活与故障秒切（推荐关闭）",
                    checked = settings.cellularThroughputPatrol,
                    onCheckedChange = onToggleCellularPatrol
                )
                HorizontalDivider(color = fx.border.copy(alpha = 0.5f))
                SettingSwitchRow(
                    title = "夜间静默 (00:00–07:59)",
                    subtitle = "夜间只检查连通性与故障切换，不跑下载测速",
                    checked = settings.quietHoursEnabled,
                    onCheckedChange = onToggleQuietHours
                )
                HorizontalDivider(color = fx.border.copy(alpha = 0.5f))
                Spacer(modifier = Modifier.height(8.dp))
                Text("每日自动实测流量配额（Wi-Fi 下生效）", color = fx.text, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                Spacer(modifier = Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(150, 250, 400).forEach { mb ->
                        FilterChip(
                            selected = settings.dailyQuotaMb == mb,
                            onClick = { onSelectQuota(mb) },
                            label = { Text("${mb} MB", fontSize = 12.sp) }
                        )
                    }
                }
            }
        }

        // 4. Xiaomi HyperOS 4 24/7 Keep-Alive Checklist
        item {
            SectionCard(title = "小米 HyperOS 全天候保活清单") {
                Text(
                    text = "当前设备：${keepAlive.romSummary}\n完成以下一次性设置，即可在 HyperOS 上 7×24 稳定常驻：",
                    color = fx.dim,
                    fontSize = 12.sp,
                    lineHeight = 18.sp
                )
                Spacer(modifier = Modifier.height(10.dp))

                ChecklistItem(
                    done = keepAlive.ignoringBatteryOpt,
                    title = "1. 忽略系统电池优化",
                    subtitle = if (keepAlive.ignoringBatteryOpt) "已开启，不会被系统 Doze 杀掉" else "点击授予电池优化白名单",
                    actionLabel = if (keepAlive.ignoringBatteryOpt) "已就绪" else "去开启",
                    onAction = { HyperOsHelper.openIgnoreBatteryOptimization(context) }
                )
                HorizontalDivider(color = fx.border.copy(alpha = 0.4f))

                ChecklistItem(
                    done = null,
                    title = "2. 开启小米「自启动」权限",
                    subtitle = "在应用权限管理中打开自启动，保障重启和异常后拉起",
                    actionLabel = "去设置",
                    onAction = { HyperOsHelper.openXiaomiAutoStart(context) }
                )
                HorizontalDivider(color = fx.border.copy(alpha = 0.4f))

                ChecklistItem(
                    done = null,
                    title = "3. 小米省电策略设为「无限制」",
                    subtitle = "防止 HyperOS 息屏后冻结后台进程与网络套接字",
                    actionLabel = "去设置",
                    onAction = { HyperOsHelper.openXiaomiBatteryStrategy(context) }
                )
                HorizontalDivider(color = fx.border.copy(alpha = 0.4f))

                ChecklistItem(
                    done = null,
                    title = "4. 开启系统「始终开启的 VPN」",
                    subtitle = "在系统 VPN 里点 fx-internet 右侧齿轮打开「始终开启的 VPN」。⚠️ 切勿勾选「阻断未经 VPN 的连接」，否则直连软件会断网！",
                    actionLabel = "打开 VPN 设置",
                    onAction = { HyperOsHelper.openSystemVpnSettings(context) }
                )
                HorizontalDivider(color = fx.border.copy(alpha = 0.4f))

                ChecklistItem(
                    done = keepAlive.notificationsEnabled,
                    title = "5. 保留常驻通知 + 最近任务加锁",
                    subtitle = "在多任务界面长按 fx-internet 卡片点「小锁」图标，防止一键清理误杀",
                    actionLabel = "应用详情",
                    onAction = { HyperOsHelper.openAppDetails(context) }
                )
            }
        }

        // 5. Diagnostics & Logs
        item {
            SectionCard(title = "内核与运行日志") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "内核：${state.kernelVersion ?: "未运行"}",
                        color = fx.dim,
                        fontSize = 12.sp,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedButton(
                        onClick = onRestartKernel,
                        enabled = state.vpnRunning,
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)
                    ) {
                        Text("重启内核", fontSize = 12.sp)
                    }
                    TextButton(onClick = { showLogs = !showLogs }) {
                        Text(if (showLogs) "收起日志" else "查看日志", fontSize = 12.sp)
                    }
                }
                if (showLogs) {
                    Spacer(modifier = Modifier.height(8.dp))
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .background(fx.surface2)
                            .padding(10.dp)
                    ) {
                        val logText = if (state.recentLogs.isEmpty()) {
                            "暂无日志"
                        } else {
                            state.recentLogs.takeLast(45).joinToString("\n")
                        }
                        Text(
                            text = logText,
                            color = fx.text,
                            fontSize = 10.sp,
                            lineHeight = 14.sp,
                            fontFamily = FontFamily.Monospace
                        )
                    }
                }
            }
        }

        item { Spacer(modifier = Modifier.height(20.dp)) }
    }
}

@Composable
private fun SectionCard(
    title: String,
    content: @Composable () -> Unit
) {
    val fx = LocalFxPalette.current
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = fx.surface,
        border = BorderStroke(1.dp, fx.border)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp)
        ) {
            Text(
                text = title,
                color = fx.text,
                fontSize = 14.sp,
                fontWeight = FontWeight.Bold
            )
            Spacer(modifier = Modifier.height(10.dp))
            content()
        }
    }
}

@Composable
private fun SettingSwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    val fx = LocalFxPalette.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(title, color = fx.text, fontSize = 13.sp, fontWeight = FontWeight.Medium)
            Text(subtitle, color = fx.dim, fontSize = 11.sp, lineHeight = 16.sp)
        }
        Spacer(modifier = Modifier.width(8.dp))
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

@Composable
private fun ChecklistItem(
    done: Boolean?,
    title: String,
    subtitle: String,
    actionLabel: String,
    onAction: () -> Unit
) {
    val fx = LocalFxPalette.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.Top
    ) {
        Icon(
            imageVector = if (done == true) Icons.Outlined.CheckCircle else Icons.Outlined.RadioButtonUnchecked,
            contentDescription = null,
            tint = if (done == true) fx.ok else fx.dim,
            modifier = Modifier
                .padding(top = 2.dp)
                .size(18.dp)
        )
        Spacer(modifier = Modifier.width(8.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(title, color = fx.text, fontSize = 13.sp, fontWeight = FontWeight.Medium)
            Text(subtitle, color = fx.dim, fontSize = 11.sp, lineHeight = 16.sp)
        }
        Spacer(modifier = Modifier.width(6.dp))
        TextButton(
            onClick = onAction,
            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
        ) {
            Text(actionLabel, fontSize = 12.sp)
        }
    }
}
