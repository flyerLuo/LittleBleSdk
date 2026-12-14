package com.littleble.sdk.transport

import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothManager
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import android.os.Build
import com.littleble.sdk.api.BleSdkError
import com.littleble.sdk.api.BlePermissions
import com.littleble.sdk.api.BleOperation
import com.littleble.sdk.api.BleAvailability
import com.littleble.sdk.diagnostics.SdkLogger
import com.littleble.sdk.core.BleAvailabilityChecker
import java.util.concurrent.ConcurrentHashMap
import com.littleble.sdk.api.Device
import com.littleble.sdk.api.ScanFilter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.flowOn

/**
 * Android BLE 平台适配。封装 BluetoothManager / BluetoothLeScanner / BluetoothGatt。
 * 业务层不直接接触平台 API。
 * @author jokerLuo
 */
@SuppressLint("MissingPermission")
internal class AndroidBleClient(private val context: Context) {

    private val bluetoothManager =
        context.getSystemService(BluetoothManager::class.java)
    private val environment = AndroidBleEnvironment(context)
    private val availability = BleAvailabilityChecker(environment)

    /** 内部维护 SDK Device ID -> BluetoothDevice 的映射（扫描时填充）。 */
    private val deviceRegistry = ConcurrentHashMap<String, BluetoothDevice>()
    private val connectability = ConcurrentHashMap<String, Boolean>()

    /** 返回系统 BLE 是否可用。 */
    fun isBluetoothAvailable(): Boolean = environment.isBleSupported()

    /** 检查指定操作的系统前置条件。 */
    fun checkAvailability(operation: BleOperation): BleAvailability = availability.check(operation)

    /** 校验前置条件，不满足时抛出对应错误。 */
    fun requireAvailable(operation: BleOperation) {
        when (val state = checkAvailability(operation)) {
            BleAvailability.Available -> SdkLogger.v(TAG, "available: operation=${operation.name}")
            BleAvailability.Unsupported, BleAvailability.BluetoothDisabled -> {
                SdkLogger.w(TAG, "unavailable: operation=${operation.name}, state=$state")
                throw BleSdkError.BluetoothUnavailable
            }
            BleAvailability.LocationServicesDisabled -> {
                SdkLogger.w(TAG, "location services disabled: operation=${operation.name}")
                throw BleSdkError.LocationServicesDisabled
            }
            is BleAvailability.PermissionRequired -> {
                SdkLogger.w(
                    TAG,
                    "missing permissions: operation=${operation.name}, permissions=${state.permissions}",
                )
                throw BleSdkError.PermissionDenied(state.permissions, operation.name)
            }
        }
    }

    /** 扫描 BLE 设备，收集期间持续扫描，取消收集即停止。 */
    fun scan(filter: ScanFilter): Flow<Device> = callbackFlow {
        requireAvailable(BleOperation.SCAN)
        SdkLogger.d(TAG, "scan start")
        val scanner = try { bluetoothManager?.adapter?.bluetoothLeScanner }
            catch (_: SecurityException) { throw BleSdkError.PermissionDenied(BlePermissions.requiredForScan(), "scan") }
        if (scanner == null) {
            SdkLogger.e(TAG, "BLE scanner unavailable")
            close(BleSdkError.BluetoothUnavailable)
            return@callbackFlow
        }

        val callback = object : ScanCallback() {
            /** 转换扫描结果并登记可用设备。 */
            override fun onScanResult(callbackType: Int, result: ScanResult) {
                val device = try {
                    SdkLogger.v(TAG, describeScanResult(result))
                    result.toDevice(filter)
                } catch (e: SecurityException) {
                    SdkLogger.e(TAG, "scan result requires permission")
                    close(BleSdkError.PermissionDenied(operation = "scan")); return
                }
                if (device != null) {
                    deviceRegistry[device.id] = result.device
                    device.isConnectable?.let { connectability[device.id] = it }
                    SdkLogger.v(TAG, "scan result accepted")
                    trySend(device)
                }
            }

            /** 以平台错误码结束扫描流。 */
            override fun onScanFailed(errorCode: Int) {
                SdkLogger.e(TAG, "scan failed: code=$errorCode")
                close(BleSdkError.PlatformError(errorCode, "scan failed"))
            }
        }

        val settings = ScanSettings.Builder()
            .setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY)
            .build()

        try { scanner.startScan(null, settings, callback) }
        catch (e: SecurityException) { throw BleSdkError.PermissionDenied(operation = "scan") }
        SdkLogger.d(TAG, "scan started")
        awaitClose {
            SdkLogger.d(TAG, "scan stop")
            try { scanner.stopScan(callback) } catch (_: SecurityException) { }
        }
    }.flowOn(Dispatchers.IO)

    /** 建立 GATT 连接。返回 gatt，连接状态由 [GattCallbackAdapter] 回调。 */
    fun connect(
        deviceId: String,
        autoConnect: Boolean,
        callback: GattCallbackAdapter,
    ): BluetoothGatt? {
        requireAvailable(BleOperation.CONNECT)
        SdkLogger.d(TAG, "connectGatt: autoConnect=$autoConnect")
        if (connectability[deviceId] == false) throw BleSdkError.Unsupported("此设备广播为不可连接，无法建立 GATT 连接")
        val btDevice = deviceRegistry[deviceId]
        if (btDevice == null) {
            SdkLogger.w(TAG, "device not found in scan registry")
            return null
        }
        return btDevice.connectGatt(context, autoConnect, callback, BluetoothDevice.TRANSPORT_LE)
    }

    /** 根据地址恢复 BluetoothDevice（设备已绑定或已知地址时）。 */
    fun getRemoteDevice(address: String): BluetoothDevice? {
        val device = bluetoothManager?.adapter?.getRemoteDevice(address)
        SdkLogger.v(TAG, "getRemoteDevice: found=${device != null}")
        return device
    }

    /** 拼装一条原始扫描结果的描述信息。 */
    private fun describeScanResult(result: ScanResult): String {
        val connectable = if (Build.VERSION.SDK_INT >= 26) result.isConnectable else null
        return "scan result: rssi=${result.rssi}, connectable=$connectable"
    }

    /** 将扫描结果映射为设备并按过滤条件筛选。 */
    private fun ScanResult.toDevice(filter: ScanFilter): Device? {
        val record = scanRecord
        filter.manufacturerId?.let { manufacturerId ->
            if (record?.getManufacturerSpecificData(manufacturerId) == null) {
                SdkLogger.v(TAG, "scan result filtered: reason=manufacturer, id=$manufacturerId")
                return null
            }
        }
        val advertisedUuids = record?.serviceUuids?.map { it.uuid.toString().uppercase() } ?: emptyList()

        // Service UUID 过滤
        filter.serviceUuid?.let { target ->
            val normalized = target.uppercase()
            if (normalized !in advertisedUuids) {
                SdkLogger.v(TAG, "scan result filtered: reason=service, target=$target")
                return null
            }
        }

        // 名称前缀过滤
        filter.namePrefix?.let { prefix ->
            val name = record?.deviceName ?: device.name ?: ""
            if (!name.startsWith(prefix)) {
                SdkLogger.v(TAG, "scan result filtered: reason=namePrefix")
                return null
            }
        }

        val id = device.address ?: record?.deviceName ?: device.name ?: "unknown"
        return Device(
            id = id,
            name = record?.deviceName ?: device.name,
            address = device.address,
            rssi = rssi,
            serviceUuids = advertisedUuids,
            isConnectable = if (Build.VERSION.SDK_INT >= 26) isConnectable else null,
        )
    }

    private companion object {
        const val TAG = "LittleBle.Client"
    }
}
