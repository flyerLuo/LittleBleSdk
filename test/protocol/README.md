# 协议测试

- Protobuf 编解码、字段兼容、错误码。
- 分包：MTU 23 / 较大 MTU / 乱序 / 重复 / 缺片 / 超长消息。
- 跨语言 Golden Test：同一份二进制在 Kotlin/Swift/C 解析结果一致。
- 解析器模糊测试。

向量存放于 `protocol/test-vectors/`。
