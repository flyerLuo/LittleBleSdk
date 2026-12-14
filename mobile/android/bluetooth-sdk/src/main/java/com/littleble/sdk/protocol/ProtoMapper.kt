package com.littleble.sdk.protocol

import com.google.protobuf.ByteString
import com.littleble.sdk.api.CommandResult
import com.littleble.sdk.api.ConfigEntry
import com.littleble.sdk.api.ConfigResult
import com.littleble.sdk.api.ConfigSnapshot
import com.littleble.sdk.api.DeviceCapabilities
import com.littleble.sdk.api.DeviceCommand
import com.littleble.sdk.api.DeviceEvent
import com.littleble.sdk.api.DeviceStatus
import com.littleble.sdk.api.DeviceTelemetry
import com.littleble.sdk.api.DiagnosticRead
import com.littleble.sdk.api.ExecAction
import com.littleble.sdk.api.SetConfigCommand
import com.littleble.sdk.api.SubscribeCommand
import com.littleble.sdk.protocol.CommonProto
import com.littleble.sdk.protocol.CommandProto
import com.littleble.sdk.protocol.ConfigProto
import com.littleble.sdk.protocol.DeviceProto
import com.littleble.sdk.protocol.TelemetryProto

/**
 * Protobuf 映射器：在业务 API 类型与生成的 protobuf 消息之间转换。
 * 生成代码来自 protocol/proto 目录下的 proto 文件（由 protobuf-gradle-plugin 生成 javalite）。
 * @author jokerLuo
 */
internal class ProtoMapper {

    /** 构造协议信封字节。 */
    fun toEnvelope(
        type: CommonProto.MessageType,
        requestId: Int,
        payload: ByteArray,
        deviceCounter: Long = 0,
    ): ByteArray = CommonProto.Envelope.newBuilder()
        .setProtocolMajor(1)
        .setProtocolMinor(0)
        .setRequestId(requestId)
        .setType(type)
        .setDeviceCounter(deviceCounter)
        .setPayload(ByteString.copyFrom(payload))
        .build()
        .toByteArray()

    /** 解析信封字节为内部结构。 */
    fun fromEnvelope(bytes: ByteArray): DecodedEnvelope {
        val e = CommonProto.Envelope.parseFrom(bytes)
        return DecodedEnvelope(
            protocolMajor = e.protocolMajor,
            protocolMinor = e.protocolMinor,
            requestId = e.requestId,
            type = e.type,
            payload = e.payload.toByteArray(),
        )
    }

    /** 解析设备能力响应。 */
    fun toCapabilities(payload: ByteArray): DeviceCapabilities {
        val caps = DeviceProto.DeviceCapabilities.parseFrom(payload)
        return DeviceCapabilities(
            productId = caps.productId,
            model = caps.model,
            hardwareRevision = caps.hardwareRevision,
            protocolMajor = caps.protocolMajor,
            protocolMinor = caps.protocolMinor,
            features = caps.featuresList,
            maxMessageSize = caps.maxMessageSize,
            maxConnections = caps.maxConnections,
            supportsOta = caps.supportsOta,
            supportsConfigRevision = caps.supportsConfigRevision,
        )
    }

    /** 解析设备状态响应。 */
    fun toDeviceStatus(payload: ByteArray): DeviceStatus {
        val s = DeviceProto.DeviceStatus.parseFrom(payload)
        return DeviceStatus(timestampMs = s.timestampMs, state = s.state.toByteArray())
    }

    /** 将业务命令编码为对应 protobuf payload。 */
    fun toCommandPayload(command: DeviceCommand): ByteArray = when (command) {
        is ExecAction -> {
            val builder = CommandProto.ExecAction.newBuilder()
                .setActionId(command.actionId)
                .setArguments(ByteString.copyFrom(command.arguments))
            command.idempotencyKey?.let { builder.setIdempotencyKey(ByteString.copyFrom(it)) }
            builder.build().toByteArray()
        }

        is SubscribeCommand -> CommandProto.Subscribe.newBuilder()
            .addAllTopics(command.topics)
            .setIntervalMs(command.intervalMs)
            .build()
            .toByteArray()

        is DiagnosticRead -> CommandProto.DiagnosticRead.newBuilder()
            .addAllCodes(command.codes)
            .build()
            .toByteArray()
    }

    /** 解析命令结果响应（Response.result）。 */
    fun toCommandResult(payload: ByteArray): CommandResult {
        val resp = CommonProto.Response.parseFrom(payload)
        return CommandResult(
            code = resp.code.number,
            message = resp.message,
            result = if (resp.result.isEmpty) null else resp.result.toByteArray(),
        )
    }

    /** 将配置写入命令编码为 protobuf。 */
    fun toSetConfigPayload(command: SetConfigCommand): ByteArray {
        val builder = ConfigProto.SetConfigCommand.newBuilder()
            .setExpectedRevision(command.expectedRevision)
        command.changes.forEach { entry ->
            builder.addChanges(
                ConfigProto.ConfigEntry.newBuilder()
                    .setKey(entry.key)
                    .setValue(ByteString.copyFrom(entry.value))
                    .setValueType(entry.valueType)
            )
        }
        return builder.build().toByteArray()
    }

    /** 解析配置快照响应。 */
    fun toConfigSnapshot(payload: ByteArray): ConfigSnapshot {
        val snap = ConfigProto.ConfigSnapshot.parseFrom(payload)
        return ConfigSnapshot(
            revision = snap.revision,
            updatedAt = snap.updatedAt,
            entries = snap.entriesList.map {
                ConfigEntry(key = it.key, value = it.value.toByteArray(), valueType = it.valueType)
            },
        )
    }

    /** 解析配置写入结果。 */
    fun toConfigResult(payload: ByteArray): ConfigResult {
        val result = ConfigProto.ConfigResult.parseFrom(payload)
        return ConfigResult(newRevision = result.newRevision, code = result.status.code)
    }

    /** 解析遥测通知。 */
    fun toTelemetry(payload: ByteArray): DeviceTelemetry {
        val t = TelemetryProto.Telemetry.parseFrom(payload)
        return DeviceTelemetry(
            timestampMs = t.timestampMs,
            sequence = t.sequence.toLong(),
            topic = t.topic,
            sample = t.sample.toByteArray(),
        )
    }

    /** 解析设备事件通知。 */
    fun toEvent(payload: ByteArray): DeviceEvent {
        val e = TelemetryProto.Event.parseFrom(payload)
        return DeviceEvent(
            timestampMs = e.timestampMs,
            eventId = e.eventId.toLong(),
            type = e.type,
            payload = e.payload.toByteArray(),
        )
    }
}

/**
 * @author jokerLuo
 */
internal data class DecodedEnvelope(
    val protocolMajor: Int,
    val protocolMinor: Int,
    val requestId: Int,
    val type: CommonProto.MessageType,
    val payload: ByteArray,
)
