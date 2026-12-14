package com.littleble.sdk.transport

import android.annotation.SuppressLint
import android.bluetooth.BluetoothManager
import android.content.Context
import android.content.pm.PackageManager
import android.location.LocationManager
import android.os.Build
import com.littleble.sdk.api.BleOperation
import com.littleble.sdk.api.BlePermissions
import com.littleble.sdk.core.BleEnvironment

/**
 * @author jokerLuo
 */
internal class AndroidBleEnvironment(private val context: Context) : BleEnvironment {
    private val manager get() = context.getSystemService(BluetoothManager::class.java)

    /** 返回系统是否支持 BLE。 */
    override fun isBleSupported(): Boolean =
        context.packageManager.hasSystemFeature(PackageManager.FEATURE_BLUETOOTH_LE) && manager?.adapter != null

    /** 返回指定操作所需的权限。 */
    override fun requiredPermissions(operation: BleOperation): List<String> = when (operation) {
        BleOperation.SCAN -> BlePermissions.requiredForScan()
        BleOperation.CONNECT -> BlePermissions.requiredForConnect()
    }

    /** 返回指定操作尚未授予的权限。 */
    override fun missingPermissions(operation: BleOperation): List<String> =
        BlePermissions.missing(context, requiredPermissions(operation))

    /** 返回系统蓝牙是否已开启。 */
    @SuppressLint("MissingPermission") // Checker verifies permissions immediately before this read.
    override fun isBluetoothEnabled(): Boolean = manager?.adapter?.isEnabled == true

    /** 扫描是否需要系统定位服务（API 30 及以下）。 */
    override fun requiresLocationServices(): Boolean = Build.VERSION.SDK_INT <= 30

    /** 返回系统定位服务是否已开启。 */
    override fun isLocationEnabled(): Boolean {
        val location = context.getSystemService(LocationManager::class.java) ?: return false
        return if (Build.VERSION.SDK_INT >= 28) location.isLocationEnabled else
            location.isProviderEnabled(LocationManager.GPS_PROVIDER) ||
                location.isProviderEnabled(LocationManager.NETWORK_PROVIDER)
    }
}
