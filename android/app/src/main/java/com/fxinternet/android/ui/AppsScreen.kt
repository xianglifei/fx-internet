package com.fxinternet.android.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Clear
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.fxinternet.android.data.AppPresetGroup
import com.fxinternet.android.data.AppSettings
import com.fxinternet.android.data.GatewayUiState
import com.fxinternet.android.data.InstalledAppInfo
import com.fxinternet.android.data.PresetApps

@Composable
fun AppsScreen(
    state: GatewayUiState,
    settings: AppSettings,
    installedApps: List<InstalledAppInfo>,
    loading: Boolean,
    onTogglePackage: (String) -> Unit,
    onApplyPreset: (AppPresetGroup) -> Unit,
    onClearAll: () -> Unit,
    onReapplyTunnel: () -> Unit
) {
    val fx = LocalFxPalette.current
    var query by remember { mutableStateOf("") }
    var showSystem by remember { mutableStateOf(false) }
    var selectedOnly by remember { mutableStateOf(false) }

    val selected = settings.allowedPackages
    val installedPkgSet = remember(installedApps) { installedApps.map { it.packageName }.toSet() }
    val pendingChanges = state.vpnRunning &&
        selected.intersect(installedPkgSet) != state.activeAllowedPackages

    val filtered = remember(installedApps, selected, query, showSystem, selectedOnly) {
        val q = query.trim().lowercase()
        installedApps.asSequence()
            .filter { app ->
                val isSel = app.packageName in selected
                if (selectedOnly && !isSel) return@filter false
                // Always show selected apps and preset Google/system apps even when showSystem is off
                if (!showSystem && app.isSystem && !isSel && app.presetCategory == null) {
                    return@filter false
                }
                if (q.isEmpty()) true
                else app.label.lowercase().contains(q) || app.packageName.lowercase().contains(q)
            }
            .sortedWith(
                compareByDescending<InstalledAppInfo> { it.packageName in selected }
                    .thenByDescending { it.presetCategory != null }
                    .thenBy { it.label.lowercase() }
            )
            .toList()
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(fx.bg)
    ) {
        // Summary + Hot-apply bar
        Surface(
            color = fx.surface,
            border = BorderStroke(1.dp, fx.border)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "按应用白名单分流",
                            color = fx.text,
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "已勾选 ${selected.size} 个软件走代理，其余所有软件 100% 系统直连",
                            color = fx.dim,
                            fontSize = 12.sp
                        )
                    }
                    if (selected.isNotEmpty()) {
                        TextButton(onClick = onClearAll) {
                            Text("清空", fontSize = 12.sp, color = fx.dim)
                        }
                    }
                }

                if (pendingChanges) {
                    Button(
                        onClick = onReapplyTunnel,
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(10.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = fx.accent,
                            contentColor = Color.White
                        )
                    ) {
                        Text("分流列表已修改 · 点击热更新隧道（不中断内核）", fontSize = 13.sp)
                    }
                }

                // One-tap preset chips
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    PresetApps.groups.forEach { group ->
                        val installedInGroup = group.packages.filter { it in installedPkgSet }
                        val selectedInGroup = installedInGroup.count { it in selected }
                        val allChecked = installedInGroup.isNotEmpty() && selectedInGroup == installedInGroup.size
                        FilterChip(
                            selected = allChecked,
                            onClick = { onApplyPreset(group) },
                            label = {
                                Text(
                                    text = "${group.title} ($selectedInGroup/${installedInGroup.size})",
                                    fontSize = 12.sp
                                )
                            }
                        )
                    }
                }

                // Search bar
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    placeholder = { Text("搜索应用名或包名…", fontSize = 13.sp) },
                    leadingIcon = { Icon(Icons.Outlined.Search, null, modifier = Modifier.size(18.dp)) },
                    trailingIcon = {
                        if (query.isNotEmpty()) {
                            IconButton(onClick = { query = "" }) {
                                Icon(Icons.Outlined.Clear, null, modifier = Modifier.size(18.dp))
                            }
                        }
                    },
                    shape = RoundedCornerShape(10.dp)
                )

                // Filter toggles
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = selectedOnly,
                        onClick = { selectedOnly = !selectedOnly },
                        label = { Text("仅看已勾选 (${selected.size})", fontSize = 12.sp) }
                    )
                    FilterChip(
                        selected = showSystem,
                        onClick = { showSystem = !showSystem },
                        label = { Text("显示全部系统应用", fontSize = 12.sp) }
                    )
                }
            }
        }

        if (loading && installedApps.isEmpty()) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(vertical = 8.dp)
            ) {
                items(filtered, key = { it.packageName }) { app ->
                    val checked = app.packageName in selected
                    AppRow(
                        app = app,
                        checked = checked,
                        onToggle = { onTogglePackage(app.packageName) }
                    )
                    HorizontalDivider(color = fx.border.copy(alpha = 0.4f))
                }
                item { Spacer(modifier = Modifier.height(24.dp)) }
            }
        }
    }
}

@Composable
private fun AppRow(
    app: InstalledAppInfo,
    checked: Boolean,
    onToggle: () -> Unit
) {
    val fx = LocalFxPalette.current
    val context = LocalContext.current
    val iconBitmap = remember(app.packageName) {
        runCatching {
            val d = context.packageManager.getApplicationIcon(app.packageName)
            drawableToBitmap(d, 72)
        }.getOrNull()
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(if (checked) fx.accent.copy(alpha = 0.06f) else fx.surface)
            .clickable { onToggle() }
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (iconBitmap != null) {
            Image(
                bitmap = iconBitmap.asImageBitmap(),
                contentDescription = null,
                modifier = Modifier
                    .size(36.dp)
                    .clip(RoundedCornerShape(8.dp))
            )
        } else {
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(fx.surface2)
            )
        }

        Spacer(modifier = Modifier.width(12.dp))

        Column(modifier = Modifier.weight(1f)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    text = app.label,
                    color = fx.text,
                    fontSize = 14.sp,
                    fontWeight = if (checked) FontWeight.SemiBold else FontWeight.Normal,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false)
                )
                if (app.presetCategory != null) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(99.dp))
                            .background(fx.accent.copy(alpha = 0.12f))
                            .padding(horizontal = 6.dp, vertical = 1.dp)
                    ) {
                        Text(
                            text = app.presetCategory,
                            color = fx.accent,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Medium
                        )
                    }
                }
            }
            Text(
                text = app.packageName,
                color = fx.dim,
                fontSize = 11.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }

        Checkbox(checked = checked, onCheckedChange = { onToggle() })
    }
}

private fun drawableToBitmap(drawable: Drawable, sizePx: Int): Bitmap {
    if (drawable is BitmapDrawable && drawable.bitmap != null) {
        return Bitmap.createScaledBitmap(drawable.bitmap, sizePx, sizePx, true)
    }
    val bmp = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bmp)
    drawable.setBounds(0, 0, canvas.width, canvas.height)
    drawable.draw(canvas)
    return bmp
}
