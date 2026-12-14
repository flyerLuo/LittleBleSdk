# 协议测试向量（Golden Test Vectors）

跨语言一致性测试的二进制向量。每次协议变更都运行 Golden Test：同一份二进制数据在
Kotlin、Swift、C 中解析结果必须一致。

## 目录约定

- `*.bin`：用于解析的原始二进制（Protobuf 编码）。
- `*.json`：期望的规范 JSON 表示（字段名、类型、值）。

## 示例

见 `hello_envelope.json`（含 `hello_envelope.bin` 的期望内容描述）。
生产环境通过 `tools/protocol-cli` 生成与校验向量。
