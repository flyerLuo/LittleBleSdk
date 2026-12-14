package com.littleble.sample

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import com.littleble.sdk.api.GattCharacteristicInfo
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class CommunicationScreenTest {
    @get:Rule val compose = createComposeRule()
    private val notify = GattCharacteristicInfo("0000fff0-0000-1000-8000-00805f9b34fb", "0000fff2-0000-1000-8000-00805f9b34fb", 0x10)
    private val write = GattCharacteristicInfo(notify.serviceUuid, "0000fff1-0000-1000-8000-00805f9b34fb", 0x08)
    private val state = SampleState(connected = true, hasSession = true,
        characteristics = listOf(notify, write), showCommunication = true)

    private fun open(c: GattCharacteristicInfo) {
        compose.onNodeWithTag("communication_screen").performScrollToNode(hasTestTag("characteristic_${c.key}"))
        compose.onNodeWithTag("characteristic_${c.key}").performClick()
        compose.onNodeWithTag("characteristic_screen").assertExists()
    }
    private fun detailNode(tag: String): SemanticsNodeInteraction {
        compose.onNodeWithTag("characteristic_screen").performScrollToNode(hasTestTag(tag))
        return compose.onNodeWithTag(tag)
    }
    @Test fun enablesSelectedNotificationCharacteristic() {
        var selected: GattCharacteristicInfo? = null
        compose.setContent { CommunicationScreen(state, {}, {}, { selected = it }, { _, _, _, _ -> }, {}) }
        open(notify)
        detailNode("toggle_notifications").performClick()
        compose.runOnIdle { assertEquals(notify, selected) }
    }
    @Test fun sendsTextToSelectedWritableCharacteristic() {
        var payload = ""
        compose.setContent { CommunicationScreen(state, {}, {}, {}, { c, text, hex, response ->
            assertEquals(write, c); assertFalse(hex); assertTrue(response); payload = text
        }, {}) }
        open(write)
        detailNode("write_new_value").performClick()
        compose.onNodeWithText("UTF-8").performClick()
        compose.onNodeWithTag("message_input").performTextInput("hello")
        compose.onNodeWithTag("send_message").performClick()
        compose.runOnIdle { assertEquals("hello", payload) }
    }
    @Test fun disablesMessagingAfterDisconnect() {
        compose.setContent { CommunicationScreen(state.copy(connected = false, hasSession = false), {}, {}, {}, { _, _, _, _ -> }, {}) }
        open(notify)
        detailNode("toggle_notifications").assertIsNotEnabled()
    }
    @Test fun sdkManagedNotificationCannotBeManuallyDisabled() {
        compose.setContent { CommunicationScreen(state.copy(characteristics = listOf(notify.copy(notificationManagedBySdk = true))), {}, {}, {}, { _, _, _, _ -> }, {}) }
        open(notify)
        detailNode("toggle_notifications").assertIsNotEnabled()
        compose.onNodeWithText("SDK 自动接收").assertIsDisplayed()
    }
    @Test fun invalidHexCannotBeSent() {
        compose.setContent { CommunicationScreen(state, {}, {}, {}, { _, _, _, _ -> }, {}) }
        open(write)
        detailNode("write_new_value").performClick()
        compose.onNodeWithTag("message_input").performTextInput("GG")
        compose.onNodeWithTag("send_message").assertIsNotEnabled()
    }
    @Test fun returningFromCharacteristicKeepsConnectionAndSubscription() {
        var disconnects = 0
        compose.setContent { CommunicationScreen(state.copy(subscribed = setOf(notify.key)), { disconnects++ }, { disconnects++ }, {}, { _, _, _, _ -> }, {}) }
        open(notify)
        compose.onNodeWithTag("characteristic_back").performClick()
        compose.onNodeWithTag("communication_screen").assertExists()
        open(notify)
        detailNode("toggle_notifications").assertIsDisplayed()
        compose.onNodeWithText("Unsubscribe · 关闭通知").assertIsDisplayed()
        compose.runOnIdle { assertEquals(0, disconnects) }
    }
    @Test fun detailsFilterMessagesByServiceAndCharacteristic() {
        compose.setContent { CommunicationScreen(state.copy(messages = listOf(
            CommunicationMessage(1, "12:00:00", "RX", notify.uuid, "AA", "matching", notify.serviceUuid),
            CommunicationMessage(2, "12:00:01", "RX", notify.uuid, "BB", "other service", "other"),
            CommunicationMessage(3, "12:00:02", "TX", write.uuid, "CC", "other characteristic", write.serviceUuid),
        )), {}, {}, {}, { _, _, _, _ -> }, {}) }
        open(notify)
        detailNode("message_1").assertIsDisplayed()
        compose.onNodeWithTag("message_2").assertDoesNotExist()
        compose.onNodeWithTag("message_3").assertDoesNotExist()
    }

    @Test fun rxWritesHexAndHasNoNotificationControlsWhenUnsupported() {
        var sent = false
        compose.setContent { CommunicationScreen(state, {}, {}, {}, { c, text, hex, response ->
            assertEquals(write, c)
            assertEquals("01 FF A0", text)
            assertTrue(hex)
            assertTrue(response)
            sent = true
        }, {}) }
        open(write)
        compose.onNodeWithTag("toggle_notifications").assertDoesNotExist()
        detailNode("write_new_value").performClick()
        compose.onNodeWithTag("message_input").performTextInput("01 FF A0")
        compose.onNodeWithTag("send_message").performClick()
        compose.runOnIdle { assertTrue(sent) }
    }
    @Test fun clearTargetsOnlyTheOpenedCharacteristic() {
        var cleared: GattCharacteristicInfo? = null
        compose.setContent { CommunicationScreen(state.copy(messages = listOf(
            CommunicationMessage(1, "12:00:00", "RX", notify.uuid, "AA", "data", notify.serviceUuid),
        )), {}, {}, {}, { _, _, _, _ -> }, { cleared = it }) }
        open(notify)
        compose.onNodeWithTag("characteristic_screen").performScrollToNode(hasText("清空"))
        compose.onNodeWithText("清空").performClick()
        compose.runOnIdle { assertEquals(notify, cleared) }
    }

}
