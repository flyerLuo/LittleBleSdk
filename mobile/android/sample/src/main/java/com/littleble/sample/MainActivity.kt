package com.littleble.sample

import android.bluetooth.BluetoothAdapter
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.littleble.sdk.api.BleAvailability
import com.littleble.sdk.api.BleOperation
import com.littleble.sdk.api.BlePermissions
import com.littleble.sdk.api.DiagnosticRead
import com.littleble.sdk.api.MessageTypes

/**
 * @author jokerLuo
 */
private enum class PermissionDialog(val message: String, val confirmLabel: String) {
    RATIONALE(
        message = "需要附近设备权限扫描和连接 BLE 设备；旧版 Android 需要定位权限。",
        confirmLabel = "继续",
    ),
    SETTINGS(
        message = "蓝牙权限未授予，可到应用设置开启，返回后点击扫描重试。",
        confirmLabel = "打开设置",
    ),
    LOCATION(
        message = "此版本 Android 扫描 BLE 需要开启系统定位服务，开启后请再次点击扫描。",
        confirmLabel = "打开设置",
    ),
}

/**
 * @author jokerLuo
 */
class MainActivity : ComponentActivity() {

    private var permissionDialog by mutableStateOf<PermissionDialog?>(null)
    private lateinit var model: SampleViewModel

    private val permissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
            if (result.values.all { granted -> granted }) {
                startScan()
                return@registerForActivityResult
            }
            model.log("权限未授予，请重试或到设置中授权")
            val permanentlyDenied = result.keys.any { permission ->
                !shouldShowRequestPermissionRationale(permission) && result[permission] != true
            }
            if (permanentlyDenied) {
                permissionDialog = PermissionDialog.SETTINGS
            }
        }

    private val bluetoothEnableLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
            when (model.checkAvailability(BleOperation.SCAN)) {
                BleAvailability.BluetoothDisabled -> model.log("蓝牙尚未开启")
                BleAvailability.Unsupported -> model.log("此设备不支持 BLE")
                else -> startScan()
            }
        }

    private val firmwarePicker =
        registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            if (uri != null) {
                model.inspectFirmware(contentResolver, uri)
            }
        }

    /** 创建 ViewModel 并搭建示例界面。 */
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        model = ViewModelProvider(this)[SampleViewModel::class.java]

        setContent {
            val state by model.state.collectAsStateWithLifecycle()

            if (state.showCommunication) {
                CommunicationScreen(
                    state = state,
                    onBack = model::closeCommunication,
                    onDisconnect = model::disconnect,
                    onToggleNotifications = model::toggleNotifications,
                    onSend = model::sendMessage,
                    onClear = model::clearMessages,
                )
            } else {
                SampleScreen(state, SampleActions(
                    scan = ::startScan,
                    stopScan = model::stopScan,
                    connect = model::connect,
                    disconnect = model::disconnect,
                    clearLogs = model::clearLogs,
                    readInfo = {
                        model.command {
                            val response = sendCommand(MessageTypes.GET_DEVICE_INFO, byteArrayOf())
                            "设备信息: code=${response.code}，${response.result?.size ?: 0} 字节"
                        }
                    },
                    readStatus = { model.command { "状态: ${getStatus().state.size} 字节" } },
                    readConfig = model::readConfig,
                    subscribe = model::subscribe,
                    unsubscribe = model::unsubscribe,
                    diagnostic = { model.command { "诊断: code=${execute(DiagnosticRead(emptyList())).code}" } },
                    queryOta = { model.command { "OTA: ${queryOta().state}" } },
                    pickFirmware = {
                        firmwarePicker.launch(arrayOf("application/octet-stream", "*/*"))
                    },
                ))
            }

            permissionDialog?.let { dialog ->
                MaterialTheme {
                    AlertDialog(
                        onDismissRequest = { permissionDialog = null },
                        title = { Text("扫描前准备") },
                        text = { Text(dialog.message) },
                        confirmButton = {
                            TextButton(onClick = {
                                permissionDialog = null
                                handlePermissionDialogAction(dialog)
                            }) {
                                Text(dialog.confirmLabel)
                            }
                        },
                        dismissButton = {
                            TextButton(onClick = { permissionDialog = null }) { Text("取消") }
                        },
                    )
                }
            }
        }
    }

    /** 按弹窗类型申请权限或跳转系统设置。 */
    private fun handlePermissionDialogAction(dialog: PermissionDialog) {
        when (dialog) {
            PermissionDialog.RATIONALE -> {
                val missing = BlePermissions.missing(
                    this,
                    BlePermissions.requiredForScan(),
                )
                permissionLauncher.launch(missing.toTypedArray())
            }
            PermissionDialog.SETTINGS -> startActivity(
                Intent(
                    Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    Uri.parse("package:$packageName"),
                )
            )
            PermissionDialog.LOCATION -> startActivity(
                Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS)
            )
        }
    }

    /** 检查蓝牙状态与权限后开始扫描。 */
    private fun startScan() {
        when (val availability = model.checkAvailability(BleOperation.SCAN)) {
            BleAvailability.Available -> model.scan()
            BleAvailability.Unsupported -> model.log("此设备不支持 BLE")
            BleAvailability.BluetoothDisabled -> bluetoothEnableLauncher.launch(
                Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE)
            )
            BleAvailability.LocationServicesDisabled ->
                permissionDialog = PermissionDialog.LOCATION
            is BleAvailability.PermissionRequired -> {
                val needsRationale = availability.permissions.any {
                    shouldShowRequestPermissionRationale(it)
                }
                if (needsRationale) {
                    permissionDialog = PermissionDialog.RATIONALE
                } else {
                    permissionLauncher.launch(availability.permissions.toTypedArray())
                }
            }
        }
    }

    /** 页面不可见时停止扫描以节省电量。 */
    override fun onStop() {
        if (!isChangingConfigurations) {
            model.stopScan()
        }
        super.onStop()
    }
}
