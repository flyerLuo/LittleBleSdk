package com.littleble.sdk.core

import android.bluetooth.*
import com.littleble.sdk.api.*
import com.littleble.sdk.diagnostics.SdkLogger
import com.littleble.sdk.protocol.ProtoMapper
import com.littleble.sdk.transport.GattCallbackAdapter
import java.util.UUID
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import org.junit.Assert.*
import org.junit.Test
import org.mockito.Mockito.*

/** Tests the real session against controllable Android callbacks, without radio hardware. */
class RawGattSessionTest {
    private class Fixture(vendor: Boolean = false, reconnectPolicy: ReconnectPolicy = ReconnectPolicy.Disabled) {
        val gatt = mock(BluetoothGatt::class.java)
        val service = mock(BluetoothGattService::class.java)
        val chr = mock(BluetoothGattCharacteristic::class.java)
        val cccd = mock(BluetoothGattDescriptor::class.java)
        val adapter = GattCallbackAdapter()
        val serviceId = UUID.fromString(if (vendor) DeviceUuids.MAIN_SERVICE else "0000180f-0000-1000-8000-00805f9b34fb")
        val charId = UUID.fromString("00002a19-0000-1000-8000-00805f9b34fb")
        val cccdId = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb")
        val session: DeviceSessionImpl
        init {
            `when`(service.uuid).thenReturn(serviceId)
            `when`(service.characteristics).thenReturn(listOf(chr))
            `when`(service.getCharacteristic(charId)).thenReturn(chr)
            `when`(gatt.services).thenReturn(listOf(service))
            `when`(gatt.getService(serviceId)).thenReturn(service)
            `when`(chr.uuid).thenReturn(charId)
            `when`(chr.service).thenReturn(service)
            `when`(chr.properties).thenReturn(0x18)
            `when`(chr.descriptors).thenReturn(listOf(cccd))
            `when`(chr.getDescriptor(cccdId)).thenReturn(cccd)
            `when`(cccd.uuid).thenReturn(cccdId)
            `when`(cccd.characteristic).thenReturn(chr)
            session = DeviceSessionImpl(
                ConnInfo(gatt, adapter, if (vendor) chr else null, if (vendor) chr else null, null, null), ProtoMapper(),
                BleSdkConfig(reconnectPolicy = reconnectPolicy, commandTimeoutMs = 500))
        }
    }
    @Test fun protocolCharacteristicsExposeTheirManagedRestrictions() {
        val f = Fixture(vendor = true)
        try {
            val info = f.session.gattCharacteristics.single()
            assertTrue(info.notificationManagedBySdk)
            assertFalse(info.allowsRawWrite)
        } finally { f.session.close() }
    }
    @Test fun characteristicSnapshotIncludesDiscoveredDescriptors() {
        val f = Fixture()
        try {
            assertEquals(listOf(f.cccdId.toString()), f.session.gattCharacteristics.single().descriptorUuids)
            verify(f.gatt, never()).readDescriptor(f.cccd)
        } finally { f.session.close() }
    }
    @Test fun ordinaryBinaryNotificationDoesNotEnterProtocolDecoder() = runBlocking<Unit> {
        val f = Fixture()
        try {
            f.session.initialize()
            val received = async(start = CoroutineStart.UNDISPATCHED) { withTimeout(2000) { f.session.notifications.first() } }
            f.adapter.onCharacteristicChanged(f.gatt, f.chr, byteArrayOf(0, -1))
            assertArrayEquals(byteArrayOf(0, -1), received.await().value)
            assertEquals(ConnectionState.CONNECTED, f.session.connectionState.value)
        } finally { f.session.close() }
    }
    @Test fun writeAwaitsCallbackAndKeepsConnectionUsable() = runBlocking<Unit> {
        val f = Fixture()
        try {
            f.session.initialize()
            `when`(f.gatt.writeCharacteristic(f.chr)).thenAnswer {
                f.adapter.characteristicWrite.trySend(GattCallbackAdapter.CharWrite(f.gatt, f.chr, 0)); true
            }
            f.session.writeCharacteristic(f.serviceId.toString(), f.charId.toString(), byteArrayOf(1), true)
            assertEquals(ConnectionState.CONNECTED, f.session.connectionState.value)
            verify(f.chr).setValue(byteArrayOf(1))
        } finally { f.session.close() }
    }
    @Test fun failedRepeatedEnableRestoresPreviouslyEnabledLocalNotification() = runBlocking<Unit> {
        val f = Fixture()
        try {
            f.session.initialize()
            val enabledCalls = mutableListOf<Boolean>()
            `when`(f.gatt.setCharacteristicNotification(eq(f.chr), anyBoolean())).thenAnswer {
                enabledCalls += it.getArgument<Boolean>(1); true
            }
            var status = 0
            `when`(f.gatt.writeDescriptor(f.cccd)).thenAnswer {
                f.adapter.descriptorWrite.trySend(GattCallbackAdapter.DescWrite(f.gatt, f.cccd, status)); true
            }
            f.session.setNotifications(f.serviceId.toString(), f.charId.toString(), true)
            status = 3
            try { f.session.setNotifications(f.serviceId.toString(), f.charId.toString(), true); fail("expected CCCD failure") }
            catch (e: BleSdkError.PlatformError) { assertEquals(3, e.code) }
            assertEquals(listOf(true, true, true), enabledCalls)
        } finally { f.session.close() }
    }
    @Test fun oversizedWritesAreRejectedBeforeCallingAndroid() = runBlocking<Unit> {
        val f = Fixture()
        try {
            f.session.initialize()
            try { f.session.writeCharacteristic(f.serviceId.toString(), f.charId.toString(), ByteArray(21)); fail("expected size validation") }
            catch (_: IllegalArgumentException) { }
            verify(f.gatt, never()).writeCharacteristic(f.chr)
        } finally { f.session.close() }
    }
    @Test fun writeWithoutResponseUsesTheAdvertisedWriteMode() = runBlocking<Unit> {
        val f = Fixture()
        try {
            f.session.initialize()
            `when`(f.chr.properties).thenReturn(0x14)
            `when`(f.gatt.writeCharacteristic(f.chr)).thenAnswer {
                f.adapter.characteristicWrite.trySend(GattCallbackAdapter.CharWrite(f.gatt, f.chr, 0)); true
            }
            f.session.writeCharacteristic(f.serviceId.toString(), f.charId.toString(), byteArrayOf(1), false)
            verify(f.chr).setWriteType(BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE)
        } finally { f.session.close() }
    }
    @Test fun permissionRevocationClosesSessionAndReturnsTypedError() = runBlocking<Unit> {
        val f = Fixture()
        try {
            f.session.initialize()
            `when`(f.gatt.writeCharacteristic(f.chr)).thenThrow(SecurityException("revoked"))
            try { f.session.writeCharacteristic(f.serviceId.toString(), f.charId.toString(), byteArrayOf(1)); fail("expected permission error") }
            catch (_: BleSdkError.PermissionDenied) { }
            assertEquals(ConnectionState.DISCONNECTED, f.session.connectionState.value)
            verify(f.gatt).close()
        } finally { f.session.close() }
    }

    @Test fun notificationPermissionRevocationClosesSessionAndReturnsTypedError() = runBlocking<Unit> {
        val f = Fixture()
        try {
            f.session.initialize()
            `when`(f.gatt.setCharacteristicNotification(f.chr, true))
                .thenThrow(SecurityException("revoked"))
            try {
                f.session.setNotifications(f.serviceId.toString(), f.charId.toString(), true)
                fail("expected permission error")
            } catch (_: BleSdkError.PermissionDenied) { }
            assertEquals(ConnectionState.DISCONNECTED, f.session.connectionState.value)
            verify(f.gatt).close()
        } finally { f.session.close() }
    }

    @Test fun cleanupStillClosesGattWhenDisconnectLosesPermission() {
        val f = Fixture()
        doThrow(SecurityException("revoked")).`when`(f.gatt).disconnect()
        f.session.close()
        assertEquals(ConnectionState.DISCONNECTED, f.session.connectionState.value)
        verify(f.gatt).close()
    }

    @Test fun genericCommandEntryCannotBypassAuthenticationRestrictions() = runBlocking<Unit> {
        val f = Fixture(vendor = true)
        try {
            val blockedTypes = listOf(
                MessageTypes.HELLO, MessageTypes.AUTH_START, MessageTypes.AUTH_FINISH,
                MessageTypes.SET_CONFIG, MessageTypes.EXEC_ACTION,
                MessageTypes.OTA_PREPARE, MessageTypes.OTA_START, MessageTypes.OTA_DATA,
                MessageTypes.OTA_FINISH, MessageTypes.OTA_ABORT,
            )
            for (type in blockedTypes) {
                try {
                    f.session.sendCommand(type, byteArrayOf())
                    fail("expected Unsupported for command $type")
                } catch (_: BleSdkError.Unsupported) { }
            }
            verify(f.gatt, never()).writeCharacteristic(f.chr)
        } finally { f.session.close() }
    }

    @Test fun permissionFailuresEndAutomaticReconnectAfterOneAttempt() = runBlocking<Unit> {
        val errors = listOf(BleSdkError.PermissionDenied(operation = "connect"), SecurityException("revoked"))
        for (error in errors) {
            val f = Fixture(reconnectPolicy = ReconnectPolicy.Custom(1, 1, 10, 0))
            val attempts = java.util.concurrent.atomic.AtomicInteger()
            try {
                f.session.attachReconnect {
                    attempts.incrementAndGet()
                    throw error
                }
                f.session.initialize()
                f.adapter.onConnectionStateChange(f.gatt, BluetoothGatt.GATT_SUCCESS, BluetoothProfile.STATE_DISCONNECTED)
                withTimeout(2_000) {
                    f.session.connectionState.first { it == ConnectionState.FAILED }
                }
                assertEquals(1, attempts.get())
            } finally { f.session.close() }
        }
    }

    @Test fun logsKeySessionOperations() = runBlocking<Unit> {
        val f = Fixture()
        val records = mutableListOf<String>()
        SdkLogger.configure(true, LogLevel.VERBOSE)
        SdkLogger.sink = { _, _, message -> records += message }
        try {
            f.session.initialize()
            `when`(f.gatt.writeCharacteristic(f.chr)).thenAnswer {
                f.adapter.characteristicWrite.trySend(GattCallbackAdapter.CharWrite(f.gatt, f.chr, 0)); true
            }
            f.session.writeCharacteristic(f.serviceId.toString(), f.charId.toString(), byteArrayOf(1), true)
        } finally {
            f.session.close()
            SdkLogger.configure(false, LogLevel.INFO)
        }
        assertTrue(records.any { it.contains("initialize:") })
        assertTrue(records.any { it.contains("ready:") })
        assertTrue(records.any { it.contains("raw write:") })
        assertTrue(records.any { it.contains("write done:") })
        assertTrue(records.any { it.contains("close:") })
    }
}
