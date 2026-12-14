package com.littleble.publicationtest

import android.app.Activity
import android.os.Bundle
import android.util.Log
import com.littleble.sdk.api.BleAvailability
import com.littleble.sdk.api.BleOperation
import com.littleble.sdk.api.BleSdk
import com.littleble.sdk.api.BleSdkConfig
import com.littleble.sdk.api.ConnectionState
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/** Compile/R8 fixture; building this application does not run any BLE operations. */
class PublicationTestActivity : Activity() {
    private val scope = MainScope()
    private var sdk: BleSdk? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val instance = BleSdk.initialize(applicationContext, BleSdkConfig())
        sdk = instance
        if (instance.checkAvailability(BleOperation.SCAN) == BleAvailability.Available) {
            scope.launch {
                val device = instance.scan().first()
                val session = instance.connect(device.id).getOrThrow()
                try {
                    Log.i("PublicationTest", session.connectionState.value.name)
                    if (session.connectionState.value == ConnectionState.READY) {
                        Log.i("PublicationTest", session.getStatus().timestampMs.toString())
                    }
                } finally {
                    session.disconnect()
                }
            }
        }
    }

    override fun onDestroy() {
        scope.cancel()
        sdk?.shutdown()
        super.onDestroy()
    }
}
