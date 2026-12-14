package com.littleble.sdk.api

import android.content.Context
import com.littleble.sdk.core.BleSdkImpl
import kotlinx.coroutines.flow.Flow

/**
 * Mobile SDK 门面。业务 App 只需面向此接口，无需了解 BluetoothGatt。
 *
 * 用法：
 * ```
 * val sdk = BleSdk.initialize(applicationContext, BleSdkConfig(...))
 * sdk.scan(ScanFilter(serviceUuid = DeviceUuids.MAIN_SERVICE)).collect { device -> ... }
 * val session = sdk.connect(device.id).getOrThrow()
 * ```
 * @author jokerLuo
 */
interface BleSdk {

    /** 是否支持 BLE；不要求运行时授权，不代表蓝牙已开启。 */
    fun isBleSupported(): Boolean

    /** 即时检查操作前置条件；不会申请权限，结果可能随系统状态变化。 */
    fun checkAvailability(operation: BleOperation): BleAvailability

    /**
     * 扫描 BLE 设备，返回发现设备的冷流。
     * 停止收集即停止扫描。
     */
    fun scan(filter: ScanFilter = ScanFilter()): Flow<Device>

    /**
     * 连接指定设备并返回会话。普通 BLE 返回 CONNECTED，LittleBle 能力握手完成后返回 READY。
     * 调用前需扫描发现设备。内部完成连接、服务发现、MTU/CCCD 协商与能力查询。
     * READY 仅表示协议可用，当前未配置的认证与敏感操作返回 Unsupported。
     */
    suspend fun connect(deviceId: String): Result<DeviceSession>

    /** 带阶段反馈的连接；回调须快速返回，不应阻塞蓝牙操作。 */
    suspend fun connect(deviceId: String, onProgress: (ConnectionStage) -> Unit): Result<DeviceSession> = connect(deviceId)

    /**
     * 释放 SDK 全局资源。
     */
    fun shutdown()

    companion object {
        /** 创建 SDK 实例；宿主应复用实例，并在不再使用时调用 [shutdown]。 */
        fun initialize(context: Context, config: BleSdkConfig): BleSdk =
            BleSdkImpl(context.applicationContext, config)
    }
}
