package com.littleble.sample

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import com.littleble.sdk.api.Device
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class SampleScreenTest {
    @get:Rule val compose = createComposeRule()
    private val device = Device("device-1", "Sensor", "AA:BB:CC:DD:EE:01", -50, listOf("180F"))

    @Test fun itemExpandsAndCollapsesIndependentlyOfConnection() {
        compose.setContent { SampleScreen(SampleState(devices = listOf(device)), SampleActions()) }
        compose.onNodeWithTag("details_device-1").assertDoesNotExist()
        compose.onNodeWithTag("expand_device-1").performScrollTo().performClick()
        compose.onNodeWithTag("details_device-1").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("180F").performScrollTo().assertIsDisplayed()
        compose.onNodeWithTag("expand_device-1").performScrollTo().performClick()
        compose.onNodeWithTag("details_device-1").assertDoesNotExist()
    }

    @Test fun connectionButtonTargetsItsOwnDevice() {
        var selected: String? = null
        compose.setContent {
            SampleScreen(SampleState(devices = listOf(device, device.copy(id = "device-2", name = "Other"))),
                SampleActions(connect = { selected = it.id }))
        }
        compose.onNodeWithTag("connect_device-2").performScrollTo().performClick()
        compose.runOnIdle { assertEquals("device-2", selected) }
    }

    @Test fun connectionFailureIsVisibleInsideTheSelectedItem() {
        compose.setContent {
            SampleScreen(SampleState(devices = listOf(device), selected = device.id,
                status = "GATT 建连失败（status=133）"), SampleActions())
        }
        compose.onNodeWithTag("connection_status_device-1").performScrollTo()
            .assertTextEquals("GATT 建连失败（status=133）")
        compose.onNodeWithTag("connect_device-1").assertIsEnabled()
    }

    @Test fun userCanCancelInsideTheConnectingItem() {
        var cancelled = false
        compose.setContent {
            SampleScreen(SampleState(devices = listOf(device), selected = device.id,
                busy = true, status = "正在建立 GATT 连接"), SampleActions(disconnect = { cancelled = true }))
        }
        compose.onNodeWithTag("disconnect_device-1").performScrollTo().performClick()
        compose.runOnIdle { assertEquals(true, cancelled) }
    }

    @Test fun nonConnectableAdvertisementsDoNotOfferAConnection() {
        compose.setContent { SampleScreen(SampleState(devices = listOf(device.copy(isConnectable = false))), SampleActions()) }
        compose.onNodeWithTag("connect_device-1").assertIsNotEnabled()
    }
}
