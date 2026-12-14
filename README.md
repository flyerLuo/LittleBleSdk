# LittleBleSdk

[![JitPack](https://jitpack.io/v/flyerLuo/LittleBleSdk.svg)](https://jitpack.io/#flyerLuo/LittleBleSdk)
[![CI](https://github.com/flyerLuo/LittleBleSdk/actions/workflows/ci.yml/badge.svg)](https://github.com/flyerLuo/LittleBleSdk/actions/workflows/ci.yml)
[![License](https://img.shields.io/badge/License-Apache%202.0-blue.svg)](LICENSE)
[![API](https://img.shields.io/badge/API-24%2B-brightgreen.svg)](https://developer.android.com/about/versions/nougat)

English | [简体中文](README_CN.md)

**LittleBleSdk** is an open-source **Android BLE (Bluetooth Low Energy) client SDK** built with **Kotlin Coroutines and Flow**. It wraps Android's `BluetoothGatt` into a clean, suspend/Flow API supporting both standard GATT communication and structured LittleBle protocol sessions.

## Capabilities

- **BLE Scanning & Filtering**: Filter peripherals by service UUID, Bluetooth SIG manufacturer ID, or device name prefix; includes result deduplication, RSSI smoothing, and scan timeout control (10s default). Canceling or stopping Flow collection automatically stops scanning.
- **Connection & Session State Machine**: Encapsulates the Android BLE lifecycle, sequentially handling connection, service discovery, MTU/CCCD negotiation, and capability handshake. Standard BLE devices reach `CONNECTED`; LittleBle protocol devices reach `READY` (indicating capability negotiation is complete). Supports automatic cleanup on disconnect and configurable exponential backoff reconnect (`ReconnectPolicy`).
- **Availability & Permission Checks**: Provides instant checks (`isBleSupported()`, `checkAvailability()`) for BLE hardware support, Bluetooth adapter state, location services (Android 11 and below), and runtime permissions (Android 12+ `BLUETOOTH_SCAN` / `BLUETOOTH_CONNECT`), leaving permission UI prompts fully under the host app's control.
- **Standard GATT Communication**: Inspect discovered `gattServices` and `gattCharacteristics`, enable/disable raw notifications (`setNotifications`), perform single write-with-response or write-without-response operations (`writeCharacteristic`), and encode/decode HEX or UTF-8 payloads with `GattPayloadCodec`.
- **LittleBle Protocol Sessions**: Read device status and configuration snapshots, subscribe to telemetry topics, read diagnostic metrics, query OTA progress, and send allowlisted Protobuf commands, with dedicated streams for high-frequency `telemetry`, critical `events`, and raw `notifications`.
- **Fragmented & Verified Transport**: Automatic message fragmentation and reassembly with sequence numbers, total length validation, CRC32 integrity verification, bounded buffers, and expiration cleanup.

## Android Integration

Requirements: **Android API 24+**, **JDK 17**, **Kotlin/JVM 17**.

### 1. Add the JitPack repository

Add JitPack to your root `settings.gradle.kts`:

```kotlin
dependencyResolutionManagement {
    repositories {
        google()
        mavenCentral()
        maven { url = uri("https://jitpack.io") }
    }
}
```

### 2. Add the SDK dependency

Add LittleBleSdk to your app module's `build.gradle.kts` (replace the version with the latest Git Tag / Release):

```kotlin
dependencies {
    implementation("com.github.flyerLuo:LittleBleSdk:1.0.0")
}
```

### 3. Permissions

The SDK manifest already declares the required BLE permissions (`BLUETOOTH_SCAN` and `BLUETOOTH_CONNECT` for Android 12+, plus legacy Bluetooth and location permissions for Android 11 and below). Request runtime permissions and prompt users to enable Bluetooth in your host app according to `checkAvailability()`.

## Usage Examples (Kotlin)

### 1. Initialize & Check Availability

```kotlin
import com.littleble.sdk.api.BleAvailability
import com.littleble.sdk.api.BleOperation
import com.littleble.sdk.api.BleSdk
import com.littleble.sdk.api.BleSdkConfig

val sdk = BleSdk.initialize(applicationContext, BleSdkConfig())

val supported = sdk.isBleSupported()
when (val availability = sdk.checkAvailability(BleOperation.SCAN)) {
    BleAvailability.Available -> { /* Ready to scan */ }
    BleAvailability.Unsupported -> { /* Device does not support BLE */ }
    BleAvailability.BluetoothDisabled -> { /* Prompt user to enable Bluetooth */ }
    BleAvailability.LocationServicesDisabled -> { /* Prompt user to enable Location on Android 11 and below */ }
    is BleAvailability.PermissionRequired -> {
        // Request missing runtime permissions: availability.permissions
    }
}
```

### 2. Scan & Connect

```kotlin
import com.littleble.sdk.api.DeviceSession
import com.littleble.sdk.api.DeviceUuids
import com.littleble.sdk.api.ScanFilter
import kotlinx.coroutines.flow.first

suspend fun scanAndConnect(sdk: BleSdk): DeviceSession {
    val filter = ScanFilter(
        serviceUuid = DeviceUuids.MAIN_SERVICE,
        // Optional: manufacturerId = 0x004C, namePrefix = "MyDevice"
    )
    val device = sdk.scan(filter).first()

    // Optionally call sdk.checkAvailability(BleOperation.CONNECT) before connecting
    return sdk.connect(device.id) { stage ->
        // Connection stages: CONNECT / DISCOVER_SERVICES / MTU / SUBSCRIBE / CAPABILITIES
    }.getOrThrow()
}
```

### 3. Standard GATT Read/Write & Notifications

```kotlin
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

suspend fun useRawGatt(
    session: DeviceSession,
    scope: CoroutineScope,
    serviceUuid: String,
    rxCharUuid: String,
    txCharUuid: String,
) {
    // Inspect discovered GATT services and characteristics
    val services = session.gattServices
    val characteristics = session.gattCharacteristics

    // Subscribe to notifications and collect incoming payloads
    session.setNotifications(serviceUuid, txCharUuid, enabled = true)
    val job = scope.launch {
        session.notifications.collect { notification ->
            val payload: ByteArray = notification.value
        }
    }

    // Write characteristic value (with or without response)
    session.writeCharacteristic(
        serviceUuid = serviceUuid,
        characteristicUuid = rxCharUuid,
        value = byteArrayOf(0x01, 0x02),
        withResponse = true,
    )

    // Unsubscribe when done
    session.setNotifications(serviceUuid, txCharUuid, enabled = false)
    job.cancel()
}
```

### 4. LittleBle Protocol Session

```kotlin
import com.littleble.sdk.api.DiagnosticRead
import com.littleble.sdk.api.MessageTypes
import com.littleble.sdk.api.SubscribeCommand
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

suspend fun useProtocolSession(session: DeviceSession, scope: CoroutineScope) {
    // Read negotiated capabilities, device status, and config snapshot
    val capabilities = session.capabilities
    val status = session.getStatus()
    val config = session.getConfig()

    // Subscribe to telemetry topics and read diagnostics
    session.execute(SubscribeCommand(topics = listOf("battery"), intervalMs = 1000))
    val diagResult = session.execute(DiagnosticRead(codes = listOf("temp")))

    // Query OTA progress and send allowlisted protocol commands
    val otaProgress = session.queryOta()
    val deviceInfo = session.sendCommand(MessageTypes.GET_DEVICE_INFO, ByteArray(0))

    // Observe connection state, telemetry stream, and critical events stream
    scope.launch { session.connectionState.collect { state -> /* Handle connection state */ } }
    scope.launch { session.telemetry.collect { sample -> /* Handle telemetry stream */ } }
    scope.launch { session.events.collect { event -> /* Handle critical events */ } }
}
```

### 5. Disconnect & Release Resources

```kotlin
session.disconnect()
sdk.shutdown()
```
