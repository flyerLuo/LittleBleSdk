package com.littleble.sdk.api

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build

/**
 * 权限交互由宿主负责；SDK 只提供查询与调用前检查。
 * @author jokerLuo
 */
object BlePermissions {
    /** 返回扫描 BLE 所需的权限列表。 */
    fun requiredForScan(): List<String> = if (Build.VERSION.SDK_INT >= 31) {
        listOf(Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT)
    } else listOf(Manifest.permission.ACCESS_FINE_LOCATION)

    /** 返回连接 BLE 设备所需的权限列表。 */
    fun requiredForConnect(): List<String> = if (Build.VERSION.SDK_INT >= 31)
        listOf(Manifest.permission.BLUETOOTH_CONNECT) else emptyList()

    /** 返回列表中尚未授予的权限。 */
    fun missing(context: Context, permissions: List<String>): List<String> =
        permissions.filter { context.checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }

    /** 校验权限，缺失时抛出权限错误。 */
    internal fun check(context: Context, permissions: List<String>, operation: String) {
        val missing = missing(context, permissions)
        if (missing.isNotEmpty()) throw BleSdkError.PermissionDenied(missing, operation)
    }
}
