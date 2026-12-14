package com.littleble.sdk.diagnostics

import com.littleble.sdk.api.BleSdkConfig
import com.littleble.sdk.api.LogLevel
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class SdkLoggerTest {

    private val records = mutableListOf<String>()

    @After
    fun resetLogger() {
        SdkLogger.configure(false, LogLevel.INFO)
    }

    @Test
    fun loggingIsDisabledInDefaultConfig() {
        assertFalse(BleSdkConfig().logEnabled)
    }

    @Test
    fun disabledLoggerDropsAllLevels() {
        SdkLogger.configure(false, LogLevel.VERBOSE)
        SdkLogger.sink = { level, tag, message -> records += "$level:$tag:$message" }
        SdkLogger.v("Test", "verbose")
        SdkLogger.d("Test", "debug")
        SdkLogger.i("Test", "info")
        SdkLogger.w("Test", "warn")
        SdkLogger.e("Test", "error")
        assertEquals(emptyList<String>(), records)
    }

    @Test
    fun enabledLoggerFiltersBelowConfiguredLevel() {
        SdkLogger.configure(true, LogLevel.INFO)
        SdkLogger.sink = { level, tag, message -> records += "$level:$tag:$message" }
        SdkLogger.v("Test", "verbose")
        SdkLogger.d("Test", "debug")
        SdkLogger.i("Test", "info")
        SdkLogger.e("Test", "error")
        assertEquals(listOf("INFO:Test:info", "ERROR:Test:error"), records)
    }
}
