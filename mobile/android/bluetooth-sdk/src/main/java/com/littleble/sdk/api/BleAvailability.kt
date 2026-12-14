package com.littleble.sdk.api

/**
 * 前置条件因操作而异；查询不申请权限或打开系统页面。
 * @author jokerLuo
 */
enum class BleOperation { SCAN, CONNECT }

/**
 * 当前操作的系统前置条件快照，不代表设备已连接或经过认证。
 * @author jokerLuo
 */
sealed interface BleAvailability {
    data object Available : BleAvailability
    data object Unsupported : BleAvailability
    data object BluetoothDisabled : BleAvailability
    data object LocationServicesDisabled : BleAvailability
    data class PermissionRequired(val permissions: List<String>) : BleAvailability
}
