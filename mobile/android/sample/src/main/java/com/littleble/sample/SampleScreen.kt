package com.littleble.sample

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.littleble.sdk.api.Device

/**
 * 设备列表页对外暴露的用户操作。
 * @author jokerLuo
 */
internal data class SampleActions(
    val scan: () -> Unit = {},
    val stopScan: () -> Unit = {},
    val connect: (Device) -> Unit = {},
    val disconnect: () -> Unit = {},
    val clearLogs: () -> Unit = {},
    val readInfo: () -> Unit = {},
    val readStatus: () -> Unit = {},
    val readConfig: () -> Unit = {},
    val subscribe: (String) -> Unit = {},
    val unsubscribe: () -> Unit = {},
    val diagnostic: () -> Unit = {},
    val queryOta: () -> Unit = {},
    val pickFirmware: () -> Unit = {},
)

/** 展示附近 BLE 设备列表页。 */
@Composable
internal fun SampleScreen(state: SampleState, actions: SampleActions) {
    MaterialTheme(colorScheme = lightColorScheme(primary = Color(0xFF2159A8))) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            LazyColumn(
                modifier = Modifier.safeDrawingPadding().testTag("device_list"),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                item(key = "header") { ScanHeader(state, actions) }

                if (state.devices.isEmpty()) {
                    item(key = "empty") { EmptyDevicesCard(state.scanning) }
                }
                items(state.devices, key = { it.id }, contentType = { "device" }) { device ->
                    val isSelected = state.selected == device.id
                    DeviceCard(
                        device = device,
                        selected = isSelected,
                        connected = isSelected && state.connected,
                        busy = isSelected && state.busy,
                        canConnect = !state.busy && !state.hasSession,
                        onConnect = { actions.connect(device) },
                        status = state.status.takeIf { isSelected },
                        canDisconnect = isSelected && (state.busy || state.hasSession),
                        onDisconnect = actions.disconnect,
                    )
                }
                if (state.busy || state.hasSession) {
                    item(key = "session") { CurrentSessionCard(state, actions) }
                }

                item(key = "tools") { DeviceTools(state, actions) }
                item(key = "logs") { OperationLogs(state, actions) }
            }
        }
    }
}

/** 展示标题、扫描按钮与设备数量。 */
@Composable
private fun ScanHeader(state: SampleState, actions: SampleActions) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("附近蓝牙", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
        Text("发现周围所有可扫描的 BLE 设备", style = MaterialTheme.typography.bodyMedium)
        Text(state.status, color = MaterialTheme.colorScheme.primary)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(
                onClick = actions.scan,
                enabled = !state.busy && !state.scanning && !state.hasSession,
            ) {
                Text(if (state.scanning) "正在扫描…" else "扫描设备")
            }
            OutlinedButton(onClick = actions.stopScan, enabled = state.scanning) {
                Text("停止扫描")
            }
        }
        if (state.scanning) {
            LinearProgressIndicator(Modifier.fillMaxWidth())
        }
        Text(
            "已发现 ${state.devices.size} 台设备 · 按信号强度排序",
            style = MaterialTheme.typography.labelLarge,
        )
        Text(
            "仅支持 BLE 扫描；设备调试需要支持 LittleBle 协议，普通 BLE 可建立 GATT 连接。",
            style = MaterialTheme.typography.bodySmall,
        )
    }
}

/** 展示设备列表为空时的占位提示。 */
@Composable
private fun EmptyDevicesCard(scanning: Boolean) {
    OutlinedCard(Modifier.fillMaxWidth()) {
        Text(
            if (scanning) "正在寻找附近设备…" else "暂无设备，点击扫描开始发现。",
            Modifier.padding(20.dp),
        )
    }
}

/** 展示当前设备与断开连接入口。 */
@Composable
private fun CurrentSessionCard(state: SampleState, actions: SampleActions) {
    OutlinedCard(Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text("当前设备", style = MaterialTheme.typography.titleMedium)
            SelectionContainer { Text(state.selected) }
            if (state.capabilities.isNotEmpty()) {
                Text(state.capabilities, style = MaterialTheme.typography.bodySmall)
            }
            OutlinedButton(onClick = actions.disconnect) {
                Text("取消连接 / 断开连接")
            }
        }
    }
}

/** 展示操作日志与清空按钮。 */
@Composable
private fun OperationLogs(state: SampleState, actions: SampleActions) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("操作日志", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
            TextButton(onClick = actions.clearLogs) { Text("清空") }
        }
        SelectionContainer {
            Text(
                state.logs.takeLast(50).joinToString("\n").ifEmpty { "操作结果会显示在这里" },
                style = MaterialTheme.typography.bodySmall,
            )
        }
    }
}

/** 展示单台设备信息与连接操作。 */
@Composable
internal fun DeviceCard(
    device: Device,
    selected: Boolean,
    connected: Boolean,
    busy: Boolean,
    canConnect: Boolean,
    onConnect: () -> Unit,
    status: String? = null,
    canDisconnect: Boolean = false,
    onDisconnect: () -> Unit = {},
) {
    var detailsExpanded by rememberSaveable(device.id) { mutableStateOf(false) }

    OutlinedCard(Modifier.fillMaxWidth().testTag("device_${device.id}")) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Column(Modifier.weight(1f)) {
                    Text(
                        device.name?.takeIf { it.isNotBlank() } ?: "未命名设备",
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(device.address ?: device.id, style = MaterialTheme.typography.bodySmall)
                    Text(
                        "${device.rssi} dBm",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
                Button(
                    onClick = onConnect,
                    enabled = canConnect && device.isConnectable != false,
                    modifier = Modifier.testTag("connect_${device.id}"),
                ) {
                    Text(connectionButtonLabel(device, selected, connected, busy, canConnect))
                }
            }
            if (busy && !connected) {
                LinearProgressIndicator(Modifier.fillMaxWidth())
            }
            if (status != null) {
                Text(
                    status,
                    modifier = Modifier.testTag("connection_status_${device.id}"),
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (status.contains("失败")) MaterialTheme.colorScheme.error
                    else MaterialTheme.colorScheme.primary,
                )
            }
            if (canDisconnect) {
                OutlinedButton(
                    onClick = onDisconnect,
                    modifier = Modifier.testTag("disconnect_${device.id}"),
                ) {
                    Text(if (connected) "断开连接" else "取消连接")
                }
            }
            if (device.isConnectable == false) {
                Text("仅广播，不接受 GATT 连接", style = MaterialTheme.typography.bodySmall)
            }
            TextButton(
                onClick = { detailsExpanded = !detailsExpanded },
                modifier = Modifier.testTag("expand_${device.id}"),
            ) {
                Text(if (detailsExpanded) "收起基本信息 ▴" else "展开基本信息 ▾")
            }
            AnimatedVisibility(detailsExpanded) {
                DeviceDetails(device)
            }
        }
    }
}

/** 按设备状态返回连接按钮文案。 */
private fun connectionButtonLabel(
    device: Device,
    selected: Boolean,
    connected: Boolean,
    busy: Boolean,
    canConnect: Boolean,
): String = when {
    connected -> "已连接"
    busy -> "连接中"
    device.isConnectable == false -> "不可连接"
    selected && !canConnect -> "恢复中"
    else -> "连接"
}

/** 展开显示设备广播的详细信息。 */
@Composable
private fun DeviceDetails(device: Device) {
    Column(
        modifier = Modifier.fillMaxWidth().testTag("details_${device.id}"),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        HorizontalDivider()
        SelectionContainer {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Detail("名称", device.name?.takeIf { it.isNotBlank() } ?: "未广播名称")
                Detail("地址", device.address ?: "不可用")
                Detail("设备 ID", device.id)
                Detail("信号强度", "${device.rssi} dBm")
                Detail(
                    "可连接",
                    when (device.isConnectable) {
                        true -> "是"
                        false -> "否（仅广播）"
                        null -> "系统未提供"
                    },
                )
                Detail(
                    "广播服务 UUID",
                    device.serviceUuids.joinToString("\n").ifEmpty { "未广播服务 UUID" },
                )
            }
        }
        Text(
            "以上为扫描时获得的信息，完整 GATT 服务需连接后发现。",
            style = MaterialTheme.typography.bodySmall,
        )
    }
}

/** 展示一行标签与取值。 */
@Composable
private fun Detail(label: String, value: String) {
    Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    Text(value, style = MaterialTheme.typography.bodyMedium)
}

/** 展开显示协议调试与固件检查入口。 */
@Composable
private fun DeviceTools(state: SampleState, actions: SampleActions) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    var topic by rememberSaveable { mutableStateOf("") }
    val enabled = state.protocolReady && !state.busy

    OutlinedCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            TextButton(onClick = { expanded = !expanded }) {
                Text(if (expanded) "收起设备调试" else "展开设备调试")
            }
            AnimatedVisibility(expanded) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(actions.readInfo, enabled = enabled) { Text("读取设备信息") }
                    OutlinedButton(actions.readStatus, enabled = enabled) { Text("读取设备状态") }
                    OutlinedButton(actions.readConfig, enabled = enabled) { Text("读取配置") }
                    OutlinedTextField(
                        value = topic,
                        onValueChange = { topic = it },
                        label = { Text("遥测主题") },
                        placeholder = { Text("telemetry.vehicle") },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                    )
                    OutlinedButton(
                        onClick = { actions.subscribe(topic) },
                        enabled = enabled && topic.isNotBlank(),
                    ) {
                        Text("订阅遥测 / 事件")
                    }
                    OutlinedButton(actions.unsubscribe, enabled = enabled) { Text("停止订阅") }
                    OutlinedButton(actions.diagnostic, enabled = enabled) { Text("读取诊断") }
                    OutlinedButton(actions.queryOta, enabled = enabled) { Text("查询 OTA 状态") }
                    OutlinedButton(actions.pickFirmware) { Text("选择固件并检查") }
                    Text(
                        "设备身份与签名信任尚未配置，写配置、动作和 OTA 传输暂不可用。",
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
        }
    }
}

/** 渲染设备列表页的预览示例。 */
@Preview(name = "Phone", widthDp = 360, heightDp = 800, showBackground = true)
@Preview(name = "Tablet", widthDp = 800, heightDp = 1000, showBackground = true)
@Composable
private fun SampleScreenPreview() {
    SampleScreen(
        SampleState(
            devices = listOf(
                Device("AA:BB:CC:DD:EE:01", "LittleBle Sensor", "AA:BB:CC:DD:EE:01", -48, listOf("180F")),
                Device("AA:BB:CC:DD:EE:02", null, "AA:BB:CC:DD:EE:02", -76),
            )
        ),
        SampleActions(),
    )
}
