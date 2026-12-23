package com.fxinternet.android.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.PowerSettingsNew
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Speed
import androidx.compose.material.icons.outlined.Wifi
import androidx.compose.material.icons.outlined.SignalCellularAlt
import androidx.compose.material.icons.outlined.SignalWifiOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.fxinternet.android.data.AppSettings
import com.fxinternet.android.data.GatewayUiState
import com.fxinternet.android.data.HealthLevel
import com.fxinternet.android.data.NetworkKind
import com.fxinternet.android.data.NodeSnapshot
import com.fxinternet.android.data.PatrolEvent
import com.fxinternet.android.data.RoutingMode

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun OverviewScreen(
    state: GatewayUiState,
    settings: AppSettings,
    onToggleVpn: () -> Unit,
    onSelectMode: (RoutingMode) -> Unit,
    onSelectNode: (String) -> Unit,
    onManualDelay: () -> Unit,
    onManualSweep: () -> Unit,
    onHandoffAuto: () -> Unit,
    onRefreshSub: () -> Unit,
    onGoToApps: () -> Unit,
    onGoToSettings: () -> Unit
) {
    val fx = LocalFxPalette.current
    var showHistory by remember { mutableStateOf(false) }
    var showStopConfirm by remember { mutableStateOf(false) }

    val needsSub = settings.subscriptionUrl.isBlank()
    val needsApps = settings.allowedPackages.isEmpty()

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(fx.bg),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // 1. Top status strip: Proxy chip + Direct chip + Network badge
        item {
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = fx.surface,
                border = BorderStroke(1.dp, fx.border)
            ) {
                Column {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(fx.surface2)
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        StatusChip(
                            label = when {
                                !state.vpnRunning -> "代理未开"
                                state.proxyOk == true -> "代理通"
                                state.proxyOk == false -> "代理不通"
                                else -> "代理…"
                            },
                            dotColor = when {
                                !state.vpnRunning -> fx.dim
                                state.proxyOk == true -> fx.ok
                                state.proxyOk == false -> fx.bad
                                else -> fx.dim
                            },
                            textColor = when {
                                !state.vpnRunning -> fx.dim
                                state.proxyOk == true -> fx.ok
                                state.proxyOk == false -> fx.bad
                                else -> fx.dim
                            }
                        )
                        StatusChip(
                            label = when (state.directOk) {
                                true -> "直连通"
                                false -> "直连不通"
                                null -> "直连…"
                            },
                            dotColor = when (state.directOk) {
                                true -> fx.ok
                                false -> fx.bad
                                null -> fx.dim
                            },
                            textColor = when (state.directOk) {
                                true -> fx.ok
                                false -> fx.bad
                                null -> fx.dim
                            }
                        )
                        Spacer(modifier = Modifier.weight(1f))
                        NetworkBadge(state.networkKind)
                    }

                    // Error banner (when hard down)
                    if (!state.bannerMessage.isNullOrBlank()) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(fx.bad.copy(alpha = 0.10f))
                                .padding(horizontal = 14.dp, vertical = 10.dp)
                        ) {
                            Text(
                                text = state.bannerMessage,
                                color = fx.text,
                                fontSize = 12.sp,
                                lineHeight = 18.sp
                            )
                        }
                    }

                    // Hero status + restrained running control
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 16.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        val titleColor = when (state.level) {
                            HealthLevel.GREEN -> fx.ok
                            HealthLevel.YELLOW -> fx.warn
                            HealthLevel.RED -> fx.bad
                            HealthLevel.IDLE -> fx.dim
                        }
                        Text(
                            text = state.statusTitle,
                            color = titleColor,
                            fontSize = 22.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = state.statusSubtitle,
                            color = fx.dim,
                            fontSize = 12.sp,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )

                        if (!state.vpnRunning) {
                            Spacer(modifier = Modifier.height(14.dp))
                            Button(
                                onClick = onToggleVpn,
                                enabled = !state.vpnStarting,
                                shape = RoundedCornerShape(99.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = fx.accent,
                                    contentColor = MaterialTheme.colorScheme.onPrimary
                                ),
                                contentPadding = PaddingValues(horizontal = 28.dp, vertical = 12.dp)
                            ) {
                                if (state.vpnStarting) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(18.dp),
                                        strokeWidth = 2.dp
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text("正在启动…", fontWeight = FontWeight.SemiBold)
                                } else {
                                    Icon(
                                        imageVector = Icons.Outlined.PowerSettingsNew,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text(
                                        text = "启动全自动代理",
                                        fontWeight = FontWeight.SemiBold,
                                        fontSize = 15.sp
                                    )
                                }
                            }
                        }

                        Spacer(modifier = Modifier.height(14.dp))

                        // Live metrics strip
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceEvenly
                        ) {
                            MetricItem(
                                value = if (state.vpnRunning) "${state.speedMbps} Mbps" else "—",
                                label = "代理实时速率"
                            )
                            MetricItem(
                                value = if (state.vpnRunning) "${state.proxyConns}" else "—",
                                label = "活跃代理连接"
                            )
                            MetricItem(
                                value = "${settings.allowedPackages.size} 个",
                                label = "分流白名单"
                            )
                        }

                        if (state.vpnRunning) {
                            Spacer(modifier = Modifier.height(6.dp))
                            TextButton(
                                onClick = { showStopConfirm = true },
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 2.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.PowerSettingsNew,
                                    contentDescription = null,
                                    tint = fx.dim,
                                    modifier = Modifier.size(14.dp)
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                                Text(
                                    text = "暂停分流服务",
                                    color = fx.dim,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Medium
                                )
                            }
                        }
                    }

                    HorizontalDivider(color = fx.border)

                    // Mode segmented control (按延迟 / 按实测 / 按手动)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "选路策略",
                            color = fx.dim,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium
                        )
                        Spacer(modifier = Modifier.weight(1f))
                        ModeSegmentedControl(
                            current = state.routingMode,
                            onSelect = onSelectMode
                        )
                    }
                }
            }
        }

        // 2. First-time setup guide card if missing subscription or apps
        if (needsSub || needsApps) {
            item {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = fx.surface,
                    border = BorderStroke(1.dp, fx.accent.copy(alpha = 0.4f))
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = "首次使用只需两步",
                            color = fx.text,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 14.sp
                        )
                        if (needsSub) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "1. 填入 Clash/Mihomo 订阅链接",
                                    color = fx.dim,
                                    fontSize = 13.sp,
                                    modifier = Modifier.weight(1f)
                                )
                                TextButton(onClick = onGoToSettings) {
                                    Text("去配置")
                                }
                            }
                        }
                        if (needsApps) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "2. 勾选需要走代理的软件（其余全部直连）",
                                    color = fx.dim,
                                    fontSize = 13.sp,
                                    modifier = Modifier.weight(1f)
                                )
                                TextButton(onClick = onGoToApps) {
                                    Text("去勾选")
                                }
                            }
                        }
                    }
                }
            }
        }

        // 3. Node overview table (matching Mac gateway/ui/index.html)
        item {
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = fx.surface,
                border = BorderStroke(1.dp, fx.border)
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    // Header row
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(fx.surface2)
                            .padding(horizontal = 14.dp, vertical = 9.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "节点总览",
                            color = fx.text,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.weight(1.8f)
                        )
                        Text(
                            text = "延迟(${state.lastHealthAt ?: "—"})",
                            color = fx.dim,
                            fontSize = 11.sp,
                            modifier = Modifier.weight(0.85f)
                        )
                        Text(
                            text = "实测(${state.lastSweepAt ?: "—"})",
                            color = fx.dim,
                            fontSize = 11.sp,
                            modifier = Modifier.weight(0.9f)
                        )
                    }

                    if (state.nodes.isEmpty()) {
                        Text(
                            text = if (state.vpnRunning) "正在获取节点列表…" else "启动服务后在此展示所有节点延迟与实测吞吐",
                            color = fx.dim,
                            fontSize = 12.sp,
                            modifier = Modifier.padding(16.dp)
                        )
                    } else {
                        state.nodes.forEachIndexed { idx, node ->
                            NodeRow(
                                node = node,
                                manualSelectable = state.routingMode == RoutingMode.MANUAL,
                                onClick = { onSelectNode(node.fullName) }
                            )
                            if (idx < state.nodes.lastIndex) {
                                HorizontalDivider(color = fx.border.copy(alpha = 0.5f))
                            }
                        }
                    }

                    HorizontalDivider(color = fx.border)

                    // Action bar
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 8.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        TextButton(
                            onClick = onManualDelay,
                            enabled = state.vpnRunning && !state.patrolRunning,
                            contentPadding = PaddingValues(horizontal = 8.dp)
                        ) {
                            Icon(Icons.Outlined.Refresh, null, modifier = Modifier.size(15.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("测延迟", fontSize = 12.sp)
                        }
                        TextButton(
                            onClick = onManualSweep,
                            enabled = state.vpnRunning && !state.patrolRunning,
                            contentPadding = PaddingValues(horizontal = 8.dp)
                        ) {
                            Icon(Icons.Outlined.Speed, null, modifier = Modifier.size(15.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(if (state.patrolRunning) "实测中…" else "测速度", fontSize = 12.sp)
                        }
                        if (state.pinned && state.routingMode == RoutingMode.SWEEP) {
                            TextButton(
                                onClick = onHandoffAuto,
                                enabled = state.vpnRunning,
                                contentPadding = PaddingValues(horizontal = 8.dp)
                            ) {
                                Text("恢复自动", fontSize = 12.sp)
                            }
                        } else {
                            TextButton(
                                onClick = onRefreshSub,
                                enabled = state.vpnRunning,
                                contentPadding = PaddingValues(horizontal = 8.dp)
                            ) {
                                Text("刷订阅", fontSize = 12.sp)
                            }
                        }
                        Spacer(modifier = Modifier.weight(1f))
                        TextButton(
                            onClick = { showHistory = true },
                            contentPadding = PaddingValues(horizontal = 8.dp)
                        ) {
                            Icon(Icons.Outlined.History, null, modifier = Modifier.size(15.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("历史", fontSize = 12.sp)
                        }
                    }
                }
            }
        }
    }

    if (showStopConfirm) {
        AlertDialog(
            onDismissRequest = { showStopConfirm = false },
            containerColor = fx.surface,
            title = { Text("暂停全自动分流服务？", color = fx.text, fontSize = 17.sp, fontWeight = FontWeight.Bold) },
            text = {
                Text(
                    text = "暂停后，白名单内的软件将恢复直连，后台巡检也将同步暂停。",
                    color = fx.dim,
                    fontSize = 13.sp,
                    lineHeight = 19.sp
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showStopConfirm = false
                        onToggleVpn()
                    }
                ) {
                    Text("确认暂停", color = fx.bad, fontWeight = FontWeight.SemiBold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showStopConfirm = false }) {
                    Text("取消", color = fx.dim)
                }
            }
        )
    }

    if (showHistory) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { showHistory = false },
            sheetState = sheetState,
            containerColor = fx.surface
        ) {
            PatrolHistorySheet(
                events = state.events,
                costTodayMb = state.costTodayMb,
                quotaMb = state.quotaMb,
                nextPatrolAt = state.nextPatrolAt
            )
        }
    }
}

@Composable
private fun StatusChip(label: String, dotColor: Color, textColor: Color) {
    val fx = LocalFxPalette.current
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(99.dp))
            .background(fx.surface)
            .border(1.dp, fx.border, RoundedCornerShape(99.dp))
            .padding(horizontal = 10.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        Box(
            modifier = Modifier
                .size(7.dp)
                .clip(CircleShape)
                .background(dotColor)
        )
        Text(
            text = label,
            color = textColor,
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold
        )
    }
}

@Composable
private fun NetworkBadge(kind: NetworkKind) {
    val fx = LocalFxPalette.current
    val icon = when (kind) {
        NetworkKind.WIFI -> Icons.Outlined.Wifi
        NetworkKind.CELLULAR -> Icons.Outlined.SignalCellularAlt
        else -> Icons.Outlined.SignalWifiOff
    }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Icon(icon, contentDescription = null, tint = fx.dim, modifier = Modifier.size(15.dp))
        Text(text = kind.label, color = fx.dim, fontSize = 11.sp, fontWeight = FontWeight.Medium)
    }
}

@Composable
private fun MetricItem(value: String, label: String) {
    val fx = LocalFxPalette.current
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(text = value, color = fx.text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
        Text(text = label, color = fx.dim, fontSize = 11.sp)
    }
}

@Composable
private fun ModeSegmentedControl(
    current: RoutingMode,
    onSelect: (RoutingMode) -> Unit
) {
    val fx = LocalFxPalette.current
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(99.dp))
            .background(fx.surface2)
            .border(1.dp, fx.border, RoundedCornerShape(99.dp))
    ) {
        RoutingMode.entries.forEach { mode ->
            val selected = mode == current
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(99.dp))
                    .background(if (selected) fx.accent else Color.Transparent)
                    .clickable { onSelect(mode) }
                    .padding(horizontal = 12.dp, vertical = 6.dp)
            ) {
                Text(
                    text = mode.label,
                    color = if (selected) MaterialTheme.colorScheme.onPrimary else fx.dim,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold
                )
            }
        }
    }
}

@Composable
private fun NodeRow(
    node: NodeSnapshot,
    manualSelectable: Boolean,
    onClick: () -> Unit
) {
    val fx = LocalFxPalette.current
    val rowBg = if (node.isCurrent) fx.accent.copy(alpha = 0.08f) else Color.Transparent
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(rowBg)
            .clickable(enabled = manualSelectable) { onClick() }
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(
            modifier = Modifier.weight(1.8f),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            val dotColor = when {
                !node.checked -> fx.dim
                node.alive && node.delayMs != null -> fx.ok
                node.alive -> fx.ok
                else -> fx.bad
            }
            val isDead = node.checked && !node.alive
            Box(
                modifier = Modifier
                    .size(7.dp)
                    .clip(CircleShape)
                    .background(dotColor)
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = node.displayLabel,
                    color = if (isDead) fx.bad else fx.text,
                    fontSize = 13.sp,
                    fontWeight = if (node.isCurrent) FontWeight.SemiBold else FontWeight.Normal,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (node.isCurrent || node.isFastest) {
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        if (node.isCurrent) {
                            TinyPill("使用中", fx.accent)
                        }
                        if (node.isFastest) {
                            TinyPill("最快", fx.ok)
                        }
                    }
                }
            }
        }
        val delayText = when {
            node.delayMs != null -> "${node.delayMs}ms"
            !node.checked -> "待测"
            else -> "超时"
        }
        val delayColor = when {
            node.delayMs != null -> fx.dim
            !node.checked -> fx.dim
            else -> fx.bad
        }
        Text(
            text = delayText,
            color = delayColor,
            fontSize = 12.sp,
            modifier = Modifier.weight(0.85f)
        )
        Text(
            text = node.measuredMbps?.let { if (it > 0) "${it}M" else "失败" } ?: "—",
            color = when {
                node.measuredMbps == null -> fx.dim
                node.measuredMbps <= 0.0 -> fx.bad
                else -> fx.text
            },
            fontSize = 12.sp,
            fontWeight = if (node.isFastest) FontWeight.SemiBold else FontWeight.Normal,
            modifier = Modifier.weight(0.9f)
        )
    }
}

@Composable
private fun TinyPill(text: String, tint: Color) {
    Box(
        modifier = Modifier
            .padding(top = 2.dp)
            .clip(RoundedCornerShape(99.dp))
            .background(tint.copy(alpha = 0.14f))
            .padding(horizontal = 6.dp, vertical = 1.dp)
    ) {
        Text(text = text, color = tint, fontSize = 10.sp, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
internal fun PatrolHistorySheet(
    events: List<PatrolEvent>,
    costTodayMb: Double,
    quotaMb: Int,
    nextPatrolAt: String?
) {
    val fx = LocalFxPalette.current
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
            .padding(bottom = 28.dp)
    ) {
        Text(
            text = "巡检与测试历史",
            color = fx.text,
            fontSize = 17.sp,
            fontWeight = FontWeight.Bold
        )
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = "今日实测已用 ${costTodayMb}MB / 每日额度 ${quotaMb}MB · 下次整点巡检 ${nextPatrolAt ?: "—"}（移动网络默认零流量省流）",
            color = fx.dim,
            fontSize = 12.sp,
            lineHeight = 18.sp
        )
        Spacer(modifier = Modifier.height(12.dp))
        HorizontalDivider(color = fx.border)
        if (events.isEmpty()) {
            Text(
                text = "暂无巡检记录",
                color = fx.dim,
                fontSize = 13.sp,
                modifier = Modifier.padding(vertical = 24.dp)
            )
        } else {
            LazyColumn(
                modifier = Modifier.height(380.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                items(events) { ev ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.Top
                    ) {
                        val timeShort = if (ev.ts.length >= 16) ev.ts.substring(5, 16).replace("T", " ") else ev.ts
                        Text(
                            text = timeShort,
                            color = fx.dim,
                            fontSize = 11.sp,
                            modifier = Modifier.width(80.dp)
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = ev.summary.ifBlank { ev.type },
                                color = fx.text,
                                fontSize = 12.sp,
                                lineHeight = 17.sp
                            )
                            if (ev.manual) {
                                Text("手动触发（不计额度）", color = fx.accent, fontSize = 10.sp)
                            }
                        }
                        if (ev.costMb > 0.0) {
                            Text(
                                text = "${ev.costMb}M",
                                color = fx.dim,
                                fontSize = 11.sp
                            )
                        }
                    }
                    HorizontalDivider(color = fx.border.copy(alpha = 0.4f))
                }
            }
        }
    }
}
