package com.littleble.sdk.core

import com.littleble.sdk.api.BleAvailability
import com.littleble.sdk.api.BleOperation

/**
 * 平台读取与状态决策分离，保证缺少权限时不会读取受保护的蓝牙状态。
 * @author jokerLuo
 */
internal interface BleEnvironment {
    /** 平台是否支持 BLE。 */
    fun isBleSupported(): Boolean
    /** 返回指定操作所需的权限。 */
    fun requiredPermissions(operation: BleOperation): List<String>
    /** 返回指定操作尚未授予的权限。 */
    fun missingPermissions(operation: BleOperation): List<String>
    /** 系统蓝牙是否已开启。 */
    fun isBluetoothEnabled(): Boolean
    /** 扫描是否依赖系统定位服务。 */
    fun requiresLocationServices(): Boolean
    /** 系统定位服务是否已开启。 */
    fun isLocationEnabled(): Boolean
}

internal class BleAvailabilityChecker(private val environment: BleEnvironment) {
    /** 检查指定操作的系统前置条件。 */
    fun check(operation: BleOperation): BleAvailability {
        if (!environment.isBleSupported()) return BleAvailability.Unsupported
        val missing = environment.missingPermissions(operation)
        if (missing.isNotEmpty()) return BleAvailability.PermissionRequired(missing)
        return try {
            when {
                !environment.isBluetoothEnabled() -> BleAvailability.BluetoothDisabled
                operation == BleOperation.SCAN && environment.requiresLocationServices() &&
                    !environment.isLocationEnabled() -> BleAvailability.LocationServicesDisabled
                else -> BleAvailability.Available
            }
        } catch (_: SecurityException) {
            BleAvailability.PermissionRequired(environment.requiredPermissions(operation))
        }
    }
}
