package com.fxinternet.android.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Clear
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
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

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(fx.bg)
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            // Compact sticky header
            Surface(
                color = fx.surface,
                border = BorderStroke(1.dp, fx.border)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = "按应用白名单",
                            color = fx.text,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "已选 ${selected.size} 个走代理 · 其余 100% 直连",
                            color = fx.dim,
                            fontSize = 11.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        if (selected.isNotEmpty()) {
                            Text(
                                text = "清空",
                                color = fx.dim,
                                fontSize = 12.sp,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(6.dp))
                                    .clickable { onClearAll() }
                                    .padding(horizontal = 6.dp, vertical = 2.dp)
                            )
                        }
                    }

                    // Compact 38dp search box
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(38.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(fx.surface2)
                            .border(1.dp, fx.border, RoundedCornerShape(10.dp))
                            .padding(horizontal = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Search,
                            contentDescription = null,
                            tint = fx.dim,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                            if (query.isEmpty()) {
                                Text("搜索应用名或包名…", color = fx.dim, fontSize = 13.sp)
                            }
                            BasicTextField(
                                value = query,
                                onValueChange = { query = it },
                                singleLine = true,
                                textStyle = TextStyle(color = fx.text, fontSize = 13.sp),
                                cursorBrush = SolidColor(fx.accent),
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                        if (query.isNotEmpty()) {
                            Icon(
                                imageVector = Icons.Outlined.Clear,
                                contentDescription = "清除",
                                tint = fx.dim,
                                modifier = Modifier
                                    .size(16.dp)
                                    .clickable { query = "" }
                            )
                        }
                    }

                    // Single compact horizontal bar: presets + view filters
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        CompactPillChip(
                            label = "仅已选 (${selected.size})",
                            selected = selectedOnly,
                            onClick = { selectedOnly = !selectedOnly }
                        )
                        PresetApps.groups.forEach { group ->
                            val installedInGroup = group.packages.filter { it in installedPkgSet }
                            val selectedInGroup = installedInGroup.count { it in selected }
                            val allChecked = installedInGroup.isNotEmpty() && selectedInGroup == installedInGroup.size
                            CompactPillChip(
                                label = "${group.title} $selectedInGroup/${installedInGroup.size}",
                                selected = allChecked,
                                onClick = { onApplyPreset(group) }
                            )
                        }
                        CompactPillChip(
                            label = "系统应用",
                            selected = showSystem,
                            onClick = { showSystem = !showSystem }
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
                    contentPadding = PaddingValues(
                        top = 6.dp,
                        bottom = if (pendingChanges) 78.dp else 16.dp
                    )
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
                }
            }
        }

        // Floating bottom hot-apply pill (easy one-handed tap, doesn't squeeze list height)
        if (pendingChanges) {
            Surface(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                shape = RoundedCornerShape(14.dp),
                shadowElevation = 6.dp,
                color = fx.accent
            ) {
                Button(
                    onClick = onReapplyTunnel,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = fx.accent,
                        contentColor = MaterialTheme.colorScheme.onPrimary
                    ),
                    contentPadding = PaddingValues(vertical = 12.dp)
                ) {
                    Text(
                        text = "分流列表已修改 · 点击热更新隧道（不中断内核）",
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        }
    }
}

@Composable
private fun CompactPillChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    val fx = LocalFxPalette.current
    val bg = if (selected) fx.accent.copy(alpha = 0.14f) else fx.surface
    val border = if (selected) fx.accent.copy(alpha = 0.45f) else fx.border
    val fg = if (selected) fx.accent else fx.dim
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(99.dp))
            .background(bg)
            .border(1.dp, border, RoundedCornerShape(99.dp))
            .clickable { onClick() }
            .padding(horizontal = 10.dp, vertical = 5.dp)
    ) {
        Text(
            text = label,
            color = fg,
            fontSize = 11.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium
        )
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
            .padding(horizontal = 14.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (iconBitmap != null) {
            Image(
                bitmap = iconBitmap.asImageBitmap(),
                contentDescription = null,
                modifier = Modifier
                    .size(34.dp)
                    .clip(RoundedCornerShape(8.dp))
            )
        } else {
            Box(
                modifier = Modifier
                    .size(34.dp)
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
