package com.littleble.sdk.core

import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothGattService
import android.bluetooth.BluetoothProfile
import com.littleble.sdk.api.BleSdkConfig
import com.littleble.sdk.api.BleSdkError
import com.littleble.sdk.api.DeviceUuids
import com.littleble.sdk.api.LogLevel
import com.littleble.sdk.diagnostics.SdkLogger
import com.littleble.sdk.transport.AndroidBleClient
import com.littleble.sdk.transport.GattCallbackAdapter
import java.util.UUID
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Test
import org.mockito.ArgumentMatchers.any
import org.mockito.ArgumentMatchers.eq
import org.mockito.Mockito.`when`
import org.mockito.Mockito.mock
import org.mockito.Mockito.verify

class ConnectionManagerTest {
    @Test
    fun connectionLogsOmitDeviceIdAndPlatformErrorDetails() = runBlocking {
        val client = mock(AndroidBleClient::class.java)
        val deviceId = "02:00:00:00:00:01"
        val gatt = mock(BluetoothGatt::class.java)
        val fallback = GattCallbackAdapter()
        `when`(client.connect(eq(deviceId) ?: deviceId, eq(false), any(GattCallbackAdapter::class.java) ?: fallback))
            .thenAnswer {
                val callback = it.getArgument<GattCallbackAdapter>(2)
                callback.onConnectionStateChange(gatt, BluetoothGatt.GATT_SUCCESS, BluetoothProfile.STATE_CONNECTED)
                gatt
            }
        `when`(gatt.discoverServices()).thenThrow(SecurityException("private-name $deviceId"))
        val records = mutableListOf<String>()
        SdkLogger.configure(true, LogLevel.VERBOSE)
        SdkLogger.sink = { _, _, message -> records += message }
        try {
            val result = ConnectionManager(client, BleSdkConfig()).connect(deviceId)
            assertTrue(result.exceptionOrNull() is BleSdkError.PermissionDenied)
            assertTrue(records.any { it.contains("failed at stage=DISCOVER_SERVICES") })
            assertTrue(records.none { it.contains(deviceId) || it.contains("private-name") })
        } finally {
            SdkLogger.configure(false, LogLevel.INFO)
        }
    }

    @Test
    fun permissionRevocationDuringCapabilitiesRemainsATypedPermissionError() = runBlocking {
        val client = mock(AndroidBleClient::class.java)
        val gatt = mock(BluetoothGatt::class.java)
        val service = mock(BluetoothGattService::class.java)
        val command = mock(BluetoothGattCharacteristic::class.java)
        val response = mock(BluetoothGattCharacteristic::class.java)
        val descriptor = mock(BluetoothGattDescriptor::class.java)
        val adapter = GattCallbackAdapter()
        val commandUuid = UUID.fromString(DeviceUuids.COMMAND)
        val responseUuid = UUID.fromString(DeviceUuids.RESPONSE)
        val cccdUuid = UUID.fromString(CCCD_UUID)

        `when`(gatt.services).thenReturn(listOf(service))
        `when`(gatt.getService(UUID.fromString(DeviceUuids.MAIN_SERVICE))).thenReturn(service)
        `when`(service.getCharacteristic(commandUuid)).thenReturn(command)
        `when`(service.getCharacteristic(responseUuid)).thenReturn(response)
        `when`(command.uuid).thenReturn(commandUuid)
        `when`(command.properties).thenReturn(BluetoothGattCharacteristic.PROPERTY_WRITE)
        `when`(response.uuid).thenReturn(responseUuid)
        `when`(response.properties).thenReturn(BluetoothGattCharacteristic.PROPERTY_NOTIFY)
        `when`(response.getDescriptor(cccdUuid)).thenReturn(descriptor)
        `when`(descriptor.uuid).thenReturn(cccdUuid)
        `when`(descriptor.characteristic).thenReturn(response)
        `when`(client.connect(eq("test") ?: "test", eq(false), any(GattCallbackAdapter::class.java) ?: adapter))
            .thenAnswer {
                val actualAdapter = it.getArgument<GattCallbackAdapter>(2)
                // Forward callbacks to the adapter that ConnectionManager owns.
                `when`(gatt.discoverServices()).thenAnswer {
                    actualAdapter.onServicesDiscovered(gatt, BluetoothGatt.GATT_SUCCESS)
                    true
                }
                `when`(gatt.writeDescriptor(descriptor)).thenAnswer {
                    actualAdapter.onDescriptorWrite(gatt, descriptor, BluetoothGatt.GATT_SUCCESS)
                    true
                }
                actualAdapter.onConnectionStateChange(gatt, BluetoothGatt.GATT_SUCCESS, BluetoothProfile.STATE_CONNECTED)
                gatt
            }
        `when`(gatt.setCharacteristicNotification(response, true)).thenReturn(true)
        `when`(gatt.writeCharacteristic(command)).thenThrow(SecurityException("revoked during handshake"))

        val result = ConnectionManager(client, BleSdkConfig(commandTimeoutMs = 1_000)).connect("test")

        assertTrue("Expected PermissionDenied, got ${result.exceptionOrNull()}",
            result.exceptionOrNull() is BleSdkError.PermissionDenied)
        verify(gatt).close()
    }
}
