# LittleBleSdk

[![JitPack](https://jitpack.io/v/flyerLuo/LittleBleSdk.svg)](https://jitpack.io/#flyerLuo/LittleBleSdk)
[![CI](https://github.com/flyerLuo/LittleBleSdk/actions/workflows/ci.yml/badge.svg)](https://github.com/flyerLuo/LittleBleSdk/actions/workflows/ci.yml)
[![License](https://img.shields.io/badge/License-Apache%202.0-blue.svg)](LICENSE)
[![API](https://img.shields.io/badge/API-24%2B-brightgreen.svg)](https://developer.android.com/about/versions/nougat)

[English](README.md) | 简体中文

**LittleBleSdk** 是一套基于 **Kotlin 协程与 Flow** 的开源 Android 蓝牙（BLE）客户端 SDK，封装底层 `BluetoothGatt`，提供通用 GATT 通信与 LittleBle 协议会话能力。

## 项目能力

- **设备扫描与过滤**：支持按服务 UUID、Bluetooth SIG 厂商编号、设备名称前缀过滤；内置结果去重、RSSI 平滑与扫描超时控制（默认 10 秒），停止收集或主动取消即可停止扫描。
- **连接与会话管理**：封装平台 BLE 状态机，自动完成连接、服务发现、MTU/CCCD 协商与设备能力查询；普通 BLE 外设进入 `CONNECTED` 状态，支持 LittleBle 协议的设备握手完成后进入 `READY` 状态（表示能力协商完成）；支持断连清理与指数退避策略重连（`ReconnectPolicy`）。
- **可用性与权限检测**：提供蓝牙硬件支持、系统开关、定位服务（Android 11 及以下）及运行时权限的即时检测接口，权限申请与系统引导由宿主 App 自主控制。
- **通用 GATT 通信**：支持获取已发现的服务与特征列表、订阅/取消订阅原始通知、单次有响应或无响应写入，并提供 `GattPayloadCodec` 进行 HEX / UTF-8 编解码。
- **LittleBle 协议会话**：支持读取设备状态快照与配置快照、主题订阅、诊断数据读取、OTA 进度查询、白名单内的通用 Protobuf 命令发送，以及遥测数据流、关键事件流和原始通知流接收。
- **分片与校验传输**：协议消息自动分片与重组，内置序号、总长度与 CRC32 校验，以及有界缓存与过期清理机制。

## Android 集成

环境要求：Android API 24+、JDK 17、Kotlin/JVM 17。

### 1. 添加 JitPack 仓库

在宿主项目的 `settings.gradle.kts` 中添加 JitPack 仓库：

```kotlin
dependencyResolutionManagement {
    repositories {
        google()
        mavenCentral()
        maven { url = uri("https://jitpack.io") }
    }
}
```

### 2. 添加 SDK 依赖

在 App 模块的 `build.gradle.kts` 中添加依赖（将版本号替换为实际发布的 Git Tag）：

```kotlin
dependencies {
    implementation("com.github.flyerLuo:LittleBleSdk:1.0.0")
}
```

### 3. 权限说明

SDK 清单已声明 BLE 所需权限（包括 Android 12+ 的 `BLUETOOTH_SCAN`、`BLUETOOTH_CONNECT` 及 Android 11 及以下的蓝牙与定位权限）。运行时权限申请与蓝牙开关引导由宿主 App 自行处理。

## 使用与调用示例

### 1. 初始化与可用性检查

```kotlin
import com.littleble.sdk.api.BleAvailability
import com.littleble.sdk.api.BleOperation
import com.littleble.sdk.api.BleSdk
import com.littleble.sdk.api.BleSdkConfig

val sdk = BleSdk.initialize(applicationContext, BleSdkConfig())

val supported = sdk.isBleSupported()
when (val availability = sdk.checkAvailability(BleOperation.SCAN)) {
    BleAvailability.Available -> { /* 可以开始扫描 */ }
    BleAvailability.Unsupported -> { /* 设备不支持 BLE */ }
    BleAvailability.BluetoothDisabled -> { /* 引导用户开启蓝牙 */ }
    BleAvailability.LocationServicesDisabled -> { /* Android 11 及以下引导开启定位服务 */ }
    is BleAvailability.PermissionRequired -> {
        // 向用户申请缺失权限：availability.permissions
    }
}
```

### 2. 扫描与连接

```kotlin
import com.littleble.sdk.api.DeviceSession
import com.littleble.sdk.api.DeviceUuids
import com.littleble.sdk.api.ScanFilter
import kotlinx.coroutines.flow.first

suspend fun scanAndConnect(sdk: BleSdk): DeviceSession {
    val filter = ScanFilter(
        serviceUuid = DeviceUuids.MAIN_SERVICE,
        // 可选：manufacturerId = 0x004C, namePrefix = "MyDevice"
    )
    val device = sdk.scan(filter).first()

    // 连接前可按需调用 sdk.checkAvailability(BleOperation.CONNECT)
    return sdk.connect(device.id) { stage ->
        // 连接阶段：CONNECT / DISCOVER_SERVICES / MTU / SUBSCRIBE / CAPABILITIES
    }.getOrThrow()
}
```

### 3. 通用 GATT 读写与通知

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
    // 查看已发现的服务与特征
    val services = session.gattServices
    val characteristics = session.gattCharacteristics

    // 订阅通知并接收数据
    session.setNotifications(serviceUuid, txCharUuid, enabled = true)
    val job = scope.launch {
        session.notifications.collect { notification ->
            val payload: ByteArray = notification.value
        }
    }

    // 单次写入特征值（支持有响应 / 无响应）
    session.writeCharacteristic(
        serviceUuid = serviceUuid,
        characteristicUuid = rxCharUuid,
        value = byteArrayOf(0x01, 0x02),
        withResponse = true,
    )

    // 取消订阅
    session.setNotifications(serviceUuid, txCharUuid, enabled = false)
    job.cancel()
}
```

### 4. LittleBle 协议会话调用

```kotlin
import com.littleble.sdk.api.DiagnosticRead
import com.littleble.sdk.api.MessageTypes
import com.littleble.sdk.api.SubscribeCommand
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

suspend fun useProtocolSession(session: DeviceSession, scope: CoroutineScope) {
    // 读取能力、状态与配置快照
    val capabilities = session.capabilities
    val status = session.getStatus()
    val config = session.getConfig()

    // 订阅遥测与读取诊断数据
    session.execute(SubscribeCommand(topics = listOf("battery"), intervalMs = 1000))
    val diagResult = session.execute(DiagnosticRead(codes = listOf("temp")))

    // 查询 OTA 进度与发送通用协议命令
    val otaProgress = session.queryOta()
    val deviceInfo = session.sendCommand(MessageTypes.GET_DEVICE_INFO, ByteArray(0))

    // 监听连接状态、遥测流与关键事件流
    scope.launch { session.connectionState.collect { state -> /* 处理连接状态 */ } }
    scope.launch { session.telemetry.collect { sample -> /* 处理高频遥测 */ } }
    scope.launch { session.events.collect { event -> /* 处理关键事件 */ } }
}
```

### 5. 断开连接与释放资源

```kotlin
session.disconnect()
sdk.shutdown()
```
