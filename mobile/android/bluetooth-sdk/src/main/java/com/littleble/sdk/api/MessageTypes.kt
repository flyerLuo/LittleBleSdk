package com.littleble.sdk.api

/**
 * 协议消息类型编号，与 protocol/proto/common.proto 的 `MessageType` 枚举一致。
 * 供 [DeviceSession.sendCommand] 使用，避免业务代码硬编码魔法数字。
 * @author jokerLuo
 */
object MessageTypes {
    const val HELLO = 1
    const val AUTH_START = 2
    const val AUTH_FINISH = 3
    const val GET_CAPABILITIES = 4
    const val GET_DEVICE_INFO = 5
    const val GET_STATUS = 6
    const val SET_CONFIG = 7
    const val GET_CONFIG = 8
    const val EXEC_ACTION = 9
    const val SUBSCRIBE = 10
    const val DIAGNOSTIC_READ = 11

    const val OTA_PREPARE = 20
    const val OTA_START = 21
    const val OTA_DATA = 22
    const val OTA_QUERY = 23
    const val OTA_FINISH = 24
    const val OTA_ABORT = 25

    const val RESPONSE = 100
    const val EVENT = 101
    const val TELEMETRY = 102
}
