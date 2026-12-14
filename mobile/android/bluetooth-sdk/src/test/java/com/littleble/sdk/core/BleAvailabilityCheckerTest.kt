package com.littleble.sdk.core

import com.littleble.sdk.api.BleAvailability
import com.littleble.sdk.api.BleOperation
import org.junit.Assert.*
import org.junit.Test

class BleAvailabilityCheckerTest {
    private class Environment : BleEnvironment {
        var supported = true
        var enabled = true
        var missing = emptyList<String>()
        var locationRequired = false
        var locationEnabled = true
        var enabledReads = 0
        var revoked = false
        override fun isBleSupported() = supported
        override fun requiredPermissions(operation: BleOperation) = listOf(operation.name)
        override fun missingPermissions(operation: BleOperation) = missing
        override fun isBluetoothEnabled(): Boolean {
            enabledReads++
            if (revoked) throw SecurityException("revoked")
            return enabled
        }
        override fun requiresLocationServices() = locationRequired
        override fun isLocationEnabled() = locationEnabled
    }

    @Test fun unsupportedDoesNotReadProtectedState() {
        val env = Environment().apply { supported = false; revoked = true }
        assertEquals(BleAvailability.Unsupported, BleAvailabilityChecker(env).check(BleOperation.SCAN))
        assertEquals(0, env.enabledReads)
    }
    @Test fun missingPermissionTakesPrecedenceOverDisabledBluetooth() {
        val env = Environment().apply { missing = listOf("SCAN"); enabled = false }
        assertEquals(BleAvailability.PermissionRequired(listOf("SCAN")), BleAvailabilityChecker(env).check(BleOperation.SCAN))
        assertEquals(0, env.enabledReads)
    }
    @Test fun disabledBluetoothIsReported() {
        val env = Environment().apply { enabled = false }
        assertEquals(BleAvailability.BluetoothDisabled, BleAvailabilityChecker(env).check(BleOperation.CONNECT))
    }
    @Test fun oldAndroidScanRequiresLocationButConnectDoesNot() {
        val env = Environment().apply { locationRequired = true; locationEnabled = false }
        val checker = BleAvailabilityChecker(env)
        assertEquals(BleAvailability.LocationServicesDisabled, checker.check(BleOperation.SCAN))
        assertEquals(BleAvailability.Available, checker.check(BleOperation.CONNECT))
    }
    @Test fun checksReflectChangesInsteadOfCachingState() {
        val env = Environment()
        val checker = BleAvailabilityChecker(env)
        assertEquals(BleAvailability.Available, checker.check(BleOperation.SCAN))
        env.missing = listOf("SCAN")
        assertEquals(BleAvailability.PermissionRequired(listOf("SCAN")), checker.check(BleOperation.SCAN))
    }
    @Test fun permissionRevokedDuringQueryDoesNotEscapeAsPlatformException() {
        val env = Environment().apply { revoked = true }
        assertEquals(BleAvailability.PermissionRequired(listOf("CONNECT")), BleAvailabilityChecker(env).check(BleOperation.CONNECT))
    }
}
