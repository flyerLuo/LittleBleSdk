package com.littleble.sample

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.littleble.sdk.api.Device
import com.littleble.sdk.api.GattCharacteristicInfo
import com.littleble.sdk.api.GattPayloadCodec

private val AccentColor = Color(0xFF2185D0)
private val SectionBackground = Color(0xFFF3F8FC)
private val ConnectedBadgeBackground = Color(0xFFE9F3FD)
private val DisconnectedBadgeBackground = Color(0xFFF1F1F1)

private const val UUID_SUFFIX = "-0000-1000-8000-00805f9b34fb"
private const val REFERENCE_SERVICE_UUID = "0000fff0$UUID_SUFFIX"
private const val REFERENCE_RX_UUID = "0000fff1$UUID_SUFFIX"
private const val REFERENCE_TX_UUID = "0000fff2$UUID_SUFFIX"

/**
 * 设备通信页：设备/服务列表与单个特征值详情两级页面共享同一会话。
 * 从详情返回列表不会断开连接或关闭订阅。
 */
@Composable
internal fun CommunicationScreen(
    state: SampleState,
    onBack: () -> Unit,
    onDisconnect: () -> Unit,
    onToggleNotifications: (GattCharacteristicInfo) -> Unit,
    onSend: (GattCharacteristicInfo, String, Boolean, Boolean) -> Unit,
    onClear: (GattCharacteristicInfo) -> Unit,
) {
    var selectedKey by rememberSaveable(state.selected) { mutableStateOf<String?>(null) }
    val selectedCharacteristic = state.characteristics.find { it.key == selectedKey }
    val handleBack = {
        if (selectedKey != null) selectedKey = null else onBack()
    }
    BackHandler(onBack = handleBack)

    MaterialTheme(colorScheme = lightColorScheme(primary = AccentColor)) {
        Surface(Modifier.fillMaxSize()) {
            Column(Modifier.safeDrawingPadding()) {
                val showingCharacteristic = selectedCharacteristic != null
                PageBar(
                    title = if (showingCharacteristic) "Characteristic · 特征" else "Peripheral · 设备",
                    backLabel = if (showingCharacteristic) "返回服务列表" else "返回设备列表并断开",
                    backTag = if (showingCharacteristic) "characteristic_back" else "peripheral_back",
                    onBack = handleBack,
                )
                if (selectedCharacteristic == null) {
                    PeripheralContent(
                        state = state,
                        onDisconnect = onDisconnect,
                        onOpen = { selectedKey = it.key },
                    )
                } else {
                    key(state.selected, selectedCharacteristic.key) {
                        CharacteristicContent(
                            state = state,
                            characteristic = selectedCharacteristic,
                            onToggleNotifications = onToggleNotifications,
                            onSend = onSend,
                            onClear = onClear,
                        )
                    }
                }
            }
        }
    }
}

/** 展示顶部标题与返回按钮。 */
@Composable
private fun PageBar(
    title: String,
    backLabel: String,
    backTag: String,
    onBack: () -> Unit,
) {
    Surface(color = AccentColor, contentColor = Color.White) {
        Row(
            modifier = Modifier.fillMaxWidth().heightIn(min = 64.dp).padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TextButton(
                onClick = onBack,
                modifier = Modifier.testTag(backTag),
                colors = ButtonDefaults.textButtonColors(contentColor = Color.White),
            ) {
                Text("‹ 返回")
            }
            Text(title, style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
        }
    }
    // 系统返回键执行与顶部按钮相同的操作。
    Text(
        backLabel,
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
        style = MaterialTheme.typography.labelSmall,
    )
}

// ---- 设备 / 服务列表 ----

/** 展示设备、服务与特征值列表。 */
@Composable
private fun PeripheralContent(
    state: SampleState,
    onDisconnect: () -> Unit,
    onOpen: (GattCharacteristicInfo) -> Unit,
) {
    var advertisementExpanded by rememberSaveable { mutableStateOf(false) }
    val device = state.devices.find { it.id == state.selected }
    val serviceUuids = (state.gattServices + state.characteristics.map { it.serviceUuid }).distinct()

    LazyColumn(
        modifier = Modifier.fillMaxSize().testTag("communication_screen"),
        contentPadding = PaddingValues(bottom = 24.dp),
    ) {
        item("device") {
            DeviceHeader(state, device, onDisconnect)
            HorizontalDivider()
        }
        item("advertisement") {
            AdvertisementSection(
                device = device,
                expanded = advertisementExpanded,
                onToggleExpanded = { advertisementExpanded = !advertisementExpanded },
            )
            HorizontalDivider()
        }
        item("services") { SectionTitle("Services · 服务") }

        if (serviceUuids.isEmpty()) {
            item("empty") { InfoField("服务发现结果", "没有可显示的服务或特征") }
        }
        serviceUuids.forEach { serviceUuid ->
            item("service_$serviceUuid") {
                ServiceHeader(serviceUuid)
                HorizontalDivider()
            }
            items(
                items = state.characteristics.filter { it.serviceUuid == serviceUuid },
                key = { it.key },
            ) { characteristic ->
                CharacteristicRow(characteristic, state.subscribed, onOpen)
                HorizontalDivider()
            }
        }
        item("status") {
            Text(
                state.communicationStatus,
                modifier = Modifier.padding(16.dp),
                style = MaterialTheme.typography.bodySmall,
            )
        }
    }
}

/** 展示设备名称、连接状态与断开按钮。 */
@Composable
private fun DeviceHeader(state: SampleState, device: Device?, onDisconnect: () -> Unit) {
    Column(
        modifier = Modifier.padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(device?.name ?: "未命名设备", style = MaterialTheme.typography.titleLarge)
                SelectionContainer {
                    Text(device?.address ?: state.selected)
                }
            }
            ConnectionBadge(state.connected)
        }
        Text(state.status, style = MaterialTheme.typography.bodySmall)
        OutlinedButton(onClick = onDisconnect, enabled = state.hasSession || state.busy) {
            Text("断开连接")
        }
        if (state.busy) {
            LinearProgressIndicator(Modifier.fillMaxWidth())
        }
    }
}

/** 折叠展示设备广播数据。 */
@Composable
private fun AdvertisementSection(
    device: Device?,
    expanded: Boolean,
    onToggleExpanded: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onToggleExpanded)
            .padding(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text("Advertisement Data · 广播信息", color = AccentColor, modifier = Modifier.weight(1f))
        Text(if (expanded) "⌃" else "⌄")
    }
    if (!expanded) {
        return
    }
    InfoField("Advertised name · 广播名称", device?.name ?: "N/A")
    InfoField("RSSI · 最近扫描信号", device?.rssi?.let { "$it dBm" } ?: "N/A")
    InfoField(
        "Advertised service UUIDs",
        device?.serviceUuids?.takeIf { it.isNotEmpty() }?.joinToString("\n") ?: "N/A",
    )
}

/** 展示服务 UUID 标题栏。 */
@Composable
private fun ServiceHeader(serviceUuid: String) {
    Surface(color = SectionBackground) {
        SelectionContainer {
            Text(
                serviceUuid,
                modifier = Modifier.fillMaxWidth().padding(16.dp),
                color = AccentColor,
                style = MaterialTheme.typography.titleMedium,
            )
        }
    }
}

/** 展示单个特征值摘要并可点击进入详情。 */
@Composable
private fun CharacteristicRow(
    characteristic: GattCharacteristicInfo,
    subscribedKeys: Set<String>,
    onOpen: (GattCharacteristicInfo) -> Unit,
) {
    val displayName = characteristic.displayName()
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("characteristic_${characteristic.key}")
            .clickable { onOpen(characteristic) }
            .padding(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(displayName, style = MaterialTheme.typography.titleMedium)
            if (displayName != characteristic.uuid) {
                Text(characteristic.uuid, style = MaterialTheme.typography.bodySmall)
            }
            Text(
                "Properties: ${characteristic.propertyNames()}",
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodySmall,
            )
            if (characteristic.key in subscribedKeys) {
                Text("已订阅通知", color = AccentColor, style = MaterialTheme.typography.labelSmall)
            }
        }
        Text("›", modifier = Modifier.padding(start = 12.dp), style = MaterialTheme.typography.headlineMedium)
    }
}

// ---- 单个特征值详情 ----

/** 展示单个 GATT 特征值详情。 */
@Composable
private fun CharacteristicContent(
    state: SampleState,
    characteristic: GattCharacteristicInfo,
    onToggleNotifications: (GattCharacteristicInfo) -> Unit,
    onSend: (GattCharacteristicInfo, String, Boolean, Boolean) -> Unit,
    onClear: (GattCharacteristicInfo) -> Unit,
) {
    var writeDialogVisible by rememberSaveable { mutableStateOf(false) }
    val controlsEnabled = state.connected && !state.busy
    val displayName = characteristic.displayName()
    val messages = state.messages.filter {
        it.service.equals(characteristic.serviceUuid, ignoreCase = true) &&
            it.characteristic.equals(characteristic.uuid, ignoreCase = true)
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize().testTag("characteristic_screen"),
        contentPadding = PaddingValues(bottom = 24.dp),
    ) {
        item("identity") {
            CharacteristicIdentity(state, characteristic, displayName)
            InfoField(
                "Device · 设备",
                state.devices.find { it.id == state.selected }?.name
                    ?.let { "$it\n${state.selected}" } ?: state.selected,
            )
            InfoField("Service UUID", characteristic.serviceUuid)
        }
        if (characteristic.canWrite || characteristic.canWriteWithoutResponse) {
            item("write") {
                WriteSection(
                    characteristic = characteristic,
                    enabled = controlsEnabled,
                    onOpenWriteDialog = { writeDialogVisible = true },
                )
                HorizontalDivider()
            }
        }
        if (characteristic.canNotify || characteristic.canIndicate) {
            item("notify") {
                NotificationSection(
                    characteristic = characteristic,
                    subscribed = characteristic.key in state.subscribed,
                    enabled = controlsEnabled,
                    onToggle = { onToggleNotifications(characteristic) },
                )
                HorizontalDivider()
            }
        }
        item("result") {
            MessageResultHeader(
                state = state,
                messageCount = messages.size,
                onClear = { onClear(characteristic) },
            )
            if (messages.isEmpty()) {
                InfoField("No value · 暂无记录", emptyMessageHint(characteristic))
            }
        }
        items(messages.asReversed(), key = { it.id }) { message ->
            MessageRow(message)
            HorizontalDivider()
        }
        item("descriptors") { SectionTitle("Descriptors · 描述符") }
        if (characteristic.descriptorUuids.isEmpty()) {
            item("no_descriptors") { InfoField("描述符", "无") }
        }
        items(characteristic.descriptorUuids, key = { "descriptor_$it" }) { descriptorUuid ->
            InfoField("UUID", descriptorUuid)
        }
        item("properties") {
            SectionTitle("Properties · 属性")
            InfoField("Read", if (characteristic.canRead) "支持读取" else "Un-readable · 不支持读取")
            InfoField("Write", if (characteristic.canWrite) "支持 Write" else "不支持 Write")
            InfoField(
                "Write Without Response",
                if (characteristic.canWriteWithoutResponse) "支持" else "不支持",
            )
            InfoField(
                "Notify / Indicate",
                listOfNotNull(
                    "Notify".takeIf { characteristic.canNotify },
                    "Indicate".takeIf { characteristic.canIndicate },
                ).joinToString(" / ").ifEmpty { "不支持" },
            )
        }
    }

    if (writeDialogVisible) {
        WriteValueDialog(
            state = state,
            characteristic = characteristic,
            onDismiss = { writeDialogVisible = false },
            onSend = { text, hex, withResponse ->
                onSend(characteristic, text, hex, withResponse)
                writeDialogVisible = false
            },
        )
    }
}

/** 展示特征值名称、UUID 与连接状态。 */
@Composable
private fun CharacteristicIdentity(
    state: SampleState,
    characteristic: GattCharacteristicInfo,
    displayName: String,
) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(displayName, style = MaterialTheme.typography.titleLarge)
            SelectionContainer {
                Text("UUID: ${characteristic.uuid}", style = MaterialTheme.typography.bodySmall)
            }
        }
        ConnectionBadge(state.connected)
    }
    HorizontalDivider()
}

/** 展示写入新值的入口与说明。 */
@Composable
private fun WriteSection(
    characteristic: GattCharacteristicInfo,
    enabled: Boolean,
    onOpenWriteDialog: () -> Unit,
) {
    SectionTitle("Write · 写入指令")
    Column(
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text("RX 表示设备接收，手机向该特征写入指令。", style = MaterialTheme.typography.bodySmall)
        Button(
            onClick = onOpenWriteDialog,
            enabled = enabled && characteristic.allowsRawWrite,
            modifier = Modifier.testTag("write_new_value"),
        ) {
            Text("Write New Value · 写入新值")
        }
        if (!characteristic.allowsRawWrite) {
            Text("此特征由 LittleBle 协议管理，请使用 SDK 协议命令接口。")
        }
    }
}

/** 展示通知订阅开关。 */
@Composable
private fun NotificationSection(
    characteristic: GattCharacteristicInfo,
    subscribed: Boolean,
    enabled: Boolean,
    onToggle: () -> Unit,
) {
    SectionTitle("Read/Notified Values · 接收通知")
    Column(
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            "订阅后接收设备通过此特征上报的数据。返回服务列表后继续接收。",
            style = MaterialTheme.typography.bodySmall,
        )
        Button(
            onClick = onToggle,
            enabled = enabled && !characteristic.notificationManagedBySdk,
            modifier = Modifier.testTag("toggle_notifications"),
        ) {
            Text(
                when {
                    characteristic.notificationManagedBySdk -> "SDK 自动接收"
                    subscribed -> "Unsubscribe · 关闭通知"
                    else -> "Subscribe · 订阅通知"
                }
            )
        }
    }
}

/** 展示通信状态与收发记录数量。 */
@Composable
private fun MessageResultHeader(
    state: SampleState,
    messageCount: Int,
    onClear: () -> Unit,
) {
    if (state.busy) {
        LinearProgressIndicator(Modifier.fillMaxWidth())
    }
    Text(
        state.communicationStatus,
        modifier = Modifier.padding(16.dp).testTag("communication_status"),
        style = MaterialTheme.typography.bodySmall,
    )
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text("Values · 收发记录 ($messageCount)", style = MaterialTheme.typography.titleMedium)
        TextButton(onClick = onClear, enabled = messageCount > 0) { Text("清空") }
    }
}

/** 展示一条收发记录的 HEX 与文本。 */
@Composable
private fun MessageRow(message: CommunicationMessage) {
    SelectionContainer {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp)
                .testTag("message_${message.id}"),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            val directionLabel = if (message.direction == "TX") "发送 → 设备" else "接收 ← 设备"
            Text("${message.time}  $directionLabel", color = AccentColor)
            Text("HEX: ${message.hex}")
            Text("UTF-8: ${message.text}")
        }
    }
}

/** 按特征能力返回无数据时的提示语。 */
private fun emptyMessageHint(characteristic: GattCharacteristicInfo): String = when {
    characteristic.canNotify || characteristic.canIndicate -> "点击 Subscribe 后等待设备发送通知。"
    characteristic.canWrite || characteristic.canWriteWithoutResponse -> "点击 Write New Value 输入指令。"
    else -> "此特征仅展示属性信息。"
}

/** 弹出写入新值的输入对话框。 */
@Composable
private fun WriteValueDialog(
    state: SampleState,
    characteristic: GattCharacteristicInfo,
    onDismiss: () -> Unit,
    onSend: (String, Boolean, Boolean) -> Unit,
) {
    var input by rememberSaveable { mutableStateOf("") }
    var hexMode by rememberSaveable { mutableStateOf(true) }
    var preferResponse by rememberSaveable { mutableStateOf(true) }
    val encodedPayload = remember(input, hexMode, state.maxWriteBytes) {
        runCatching { GattPayloadCodec.encode(input, hexMode, state.maxWriteBytes) }
    }
    val payloadError = input.isNotEmpty() && encodedPayload.isFailure
    val payloadSize = encodedPayload.getOrNull()?.size ?: 0
    val supportsBothWriteModes = characteristic.canWrite && characteristic.canWriteWithoutResponse

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Write New Value") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(hexMode, { hexMode = true }, label = { Text("HEX") })
                    FilterChip(!hexMode, { hexMode = false }, label = { Text("UTF-8") })
                }
                OutlinedTextField(
                    value = input,
                    onValueChange = { input = it },
                    modifier = Modifier.fillMaxWidth().testTag("message_input"),
                    label = { Text(if (hexMode) "例如 01 FF A0" else "输入文本指令") },
                    minLines = 2,
                    isError = payloadError,
                    supportingText = {
                        Text(
                            if (payloadError) {
                                encodedPayload.exceptionOrNull()?.message.orEmpty()
                            } else {
                                "$payloadSize / ${state.maxWriteBytes} 字节"
                            }
                        )
                    },
                )
                if (supportsBothWriteModes) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(preferResponse, { preferResponse = it })
                        Text("Write（等待 ATT 应答）")
                    }
                } else {
                    Text(if (characteristic.canWrite) "Write" else "Write Without Response")
                }
                Text(
                    "单次最多 ${state.maxWriteBytes} 字节，不自动拆分。",
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    val withResponse = characteristic.canWrite &&
                        (!characteristic.canWriteWithoutResponse || preferResponse)
                    onSend(input, hexMode, withResponse)
                },
                enabled = state.connected && !state.busy &&
                    characteristic.allowsRawWrite && encodedPayload.isSuccess,
                modifier = Modifier.testTag("send_message"),
            ) {
                Text("写入")
            }
        },
        dismissButton = { TextButton(onDismiss) { Text("取消") } },
    )
}

// ---- 通用小组件 ----

/** 展示连接或断开状态徽标。 */
@Composable
private fun ConnectionBadge(connected: Boolean) {
    Surface(
        color = if (connected) ConnectedBadgeBackground else DisconnectedBadgeBackground,
        shape = MaterialTheme.shapes.extraLarge,
    ) {
        Text(
            if (connected) "Connected" else "Disconnected",
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
            color = if (connected) AccentColor else Color.Gray,
            style = MaterialTheme.typography.labelMedium,
        )
    }
}

/** 展示分组标题。 */
@Composable
private fun SectionTitle(title: String) {
    Text(
        title,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 20.dp),
        color = AccentColor,
        style = MaterialTheme.typography.titleLarge,
    )
}

/** 展示标签与取值并附分隔线。 */
@Composable
private fun InfoField(label: String, value: String) {
    Column(
        modifier = Modifier.fillMaxWidth().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        SelectionContainer { Text(value) }
    }
    HorizontalDivider()
}

/** 参考设备 FFF0 服务的 RX/TX 命名；未知特征保留真实 UUID。 */
private fun GattCharacteristicInfo.displayName(): String = when {
    serviceUuid.equals(REFERENCE_SERVICE_UUID, ignoreCase = true) &&
        uuid.equals(REFERENCE_RX_UUID, ignoreCase = true) -> "RX"
    serviceUuid.equals(REFERENCE_SERVICE_UUID, ignoreCase = true) &&
        uuid.equals(REFERENCE_TX_UUID, ignoreCase = true) -> "TX"
    else -> uuid
}

/** 拼接特征属性名称列表。 */
private fun GattCharacteristicInfo.propertyNames(): String = buildList {
    if (canRead) add("Read")
    if (canWrite) add("Write")
    if (canWriteWithoutResponse) add("Write Without Response")
    if (canNotify) add("Notify")
    if (canIndicate) add("Indicate")
}.joinToString(", ").ifEmpty { "0x${properties.toString(16)}" }

/** 渲染通信页的预览示例。 */
@Preview(showBackground = true, widthDp = 380, heightDp = 900)
@Composable
private fun CommunicationPreview() {
    val serviceUuid = "0000fff0-0000-1000-8000-00805f9b34fb"
    CommunicationScreen(
        state = SampleState(
            selected = "02:00:00:00:00:01",
            status = "CONNECTED",
            connected = true,
            hasSession = true,
            characteristics = listOf(
                GattCharacteristicInfo(serviceUuid, "0000fff1-0000-1000-8000-00805f9b34fb", 0x08),
                GattCharacteristicInfo(serviceUuid, "0000fff2-0000-1000-8000-00805f9b34fb", 0x10),
            ),
        ),
        onBack = {},
        onDisconnect = {},
        onToggleNotifications = {},
        onSend = { _, _, _, _ -> },
        onClear = {},
    )
}
