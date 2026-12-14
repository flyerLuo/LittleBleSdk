# Golden Test（跨语言一致性）

同一份二进制向量 `protocol/test-vectors/hello_envelope.bin` 在 Kotlin / Swift / C 中解析结果必须一致。

## 目录

- `device/common/third_party/nanopb/`：与设备 SDK 共用的 nanopb 0.4.9.3 运行时。
- `generated/`：从 `protocol/proto/*.proto` 生成的 nanopb C 代码（`*.pb.c` / `*.pb.h`）。
- `golden_test.c`：C 端测试程序（解析向量 + 字段校验）。
- `build.cmd`：编译并运行 C 端测试。

## 生成 nanopb C 代码

```powershell
cd tools/protocol-cli
.venv\Scripts\python.exe generate.py c
```

## 运行各端

| 端 | 命令 | 状态 |
|---|---|---|
| Python（参照） | `.venv\Scripts\python.exe golden_test.py` | ✅ 可运行 |
| C（nanopb） | `build.cmd`（自动探测 w64devkit/gcc/clang） | ✅ 可运行（8/8 通过） |
| Kotlin / Java | Android `ProtoMapper` 解析（javalite，构建已验证） | 待 JVM 单测 |
| Swift | `SwiftProtobuf` 解析（待接入） | 待实现 |

## 向量

`hello_envelope.bin`（28 字节）：`Envelope{protocol_major=1, request_id=1, type=HELLO, payload=Hello{client_nonce="0123456789abcdef", protocol_major=1}}`。

protobuf wire format 跨版本稳定（字段按编号升序、缺省字段省略），因此不同 protoc/runtime 版本
生成的解析结果一致，Golden Test 向量可作为跨语言一致性基准。

## 说明

C 端测试已用 w64devkit gcc 编译运行通过（8/8），Python 参照实现亦通过往返校验，
两端对同一 28 字节向量的解析结果一致。`build.cmd` 自动探测编译器（w64devkit/LLVM/gcc/clang/zig）。
曾发现并修复一个真实 bug：nanopb 回调需在 `pb_read` 前记录字段长度。
