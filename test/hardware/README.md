# 设备真机验收

以 [ESP-IDF NimBLE 示例](../../device/esp-idf/README.md) 和 Android、iOS SDK 为基线。每次验收记录芯片型号、ESP-IDF 版本、固件版本、手机型号、系统版本与 SDK 版本。

| 验收项 | 预期结果 |
| --- | --- |
| 烧录并重启 | 串口启动成功，扫描可见 LittleBle Demo，通过 Vendor UUID 过滤也可发现 |
| 服务发现 | Vendor Main Service 下有 8 个特征，Response、Event、Telemetry 可订阅 Notify |
| 能力协商 | GET_CAPABILITIES 返回 `littleble.demo`，两端进入 READY |
| 公开读取 | GET_STATUS、GET_CONFIG 和 OTA_QUERY 成功，诊断 `uptime_ms` 有结果 |
| 推送 | 发送 SUBSCRIBE，话题 `telemetry.demo`、周期 1000 ms，收到递增序号的遥测。取消订阅后停止推送 |
| 断连和重连 | 设备恢复广播。重新连接后重新查询能力、恢复协议 Notify，业务话题可再次订阅 |
| 失败路径 | 校验失败的分片不产生成功响应。写配置、动作和 OTA 写入被拒绝 |
| 资源测试 | 记录默认与协商 MTU 下的收发、连续连接、缓冲耗尽和错误日志 |

主机 C 测试和 ESP-IDF 编译分别验证核心行为和目标工具链。上述无线交互项需开发板和手机现场确认。
