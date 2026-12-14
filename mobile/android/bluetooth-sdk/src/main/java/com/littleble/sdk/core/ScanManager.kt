package com.littleble.sdk.core

import com.littleble.sdk.api.BleSdkConfig
import com.littleble.sdk.api.Device
import com.littleble.sdk.api.ScanFilter
import com.littleble.sdk.diagnostics.SdkLogger
import com.littleble.sdk.transport.AndroidBleClient
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.math.abs

/**
 * 扫描管理：在同一设备多次广播之间做去重与 RSSI 平滑。
 *
 * - RSSI 使用指数滑动平均（alpha = 0.5），减少数值跳动；
 * - 同一设备首次发现时上报一次，之后仅在 RSSI 变化达到阈值或广播内容变化时上报。
 * @author jokerLuo
 */
internal class ScanManager(
    private val bleClient: AndroidBleClient,
    private val config: BleSdkConfig,
) {

    /**
     * 返回设备发现的冷流。收集期间持续扫描，取消收集即停止。
     */
    fun scan(filter: ScanFilter): Flow<Device> = flow {
        val seenDevices = HashSet<String>()
        val smoothedRssi = HashMap<String, Int>()
        val lastDevices = HashMap<String, Device>()
        val lastEmittedRssi = HashMap<String, Int>()

        SdkLogger.d(TAG, "scan start: timeoutMs=${config.scanTimeoutMs}")

        var timedOut = false
        try {
            val completed = withTimeoutOrNull(config.scanTimeoutMs) {
                bleClient.scan(filter).collect { device ->
                    val previousRssi = smoothedRssi[device.id]
                    val rssi = if (previousRssi == null) {
                        device.rssi
                    } else {
                        (previousRssi + device.rssi) / 2
                    }
                    smoothedRssi[device.id] = rssi

                    val isFirstDiscovery = seenDevices.add(device.id)
                    val lastRssi = lastEmittedRssi[device.id]
                    val rssiChanged = lastRssi != null &&
                        abs(rssi - lastRssi) >= RSSI_REPORT_THRESHOLD

                    val previousDevice = lastDevices[device.id]
                    val metadataChanged = previousDevice != null && (
                        previousDevice.name != device.name ||
                            previousDevice.address != device.address ||
                            previousDevice.serviceUuids != device.serviceUuids ||
                            previousDevice.isConnectable != device.isConnectable
                        )

                    if (isFirstDiscovery || rssiChanged || metadataChanged) {
                        lastDevices[device.id] = device
                        lastEmittedRssi[device.id] = rssi
                        SdkLogger.d(
                            TAG,
                            "device found: rssi=$rssi, connectable=${device.isConnectable}",
                        )
                        emit(device.copy(rssi = rssi))
                    }
                }
            }
            timedOut = completed == null
        } finally {
            SdkLogger.d(
                TAG,
                if (timedOut) {
                    "scan timeout: devices=${seenDevices.size}"
                } else {
                    "scan stopped: devices=${seenDevices.size}"
                },
            )
        }
    }

    private companion object {
        const val TAG = "LittleBle.Scan"
        const val RSSI_REPORT_THRESHOLD = 5
    }
}
