# protocol-cli

协议命令行工具：从 `.proto` 生成多语言代码、生成/校验 Golden Test 向量、编解码调试。

## 环境准备

在 `tools/protocol-cli` 目录创建独立 Python 环境，安装与所用 `protoc` 生成代码兼容的 Protobuf 运行库。

```powershell
python -m venv .venv
.venv\Scripts\python.exe -m pip install -r requirements.txt
```

## 命令

```powershell
# 生成 Python 代码（供 Golden Test）
.venv\Scripts\python.exe generate.py python

# 生成 Java (lite) 参考代码（Android 构建实际走 gradle 插件）
.venv\Scripts\python.exe generate.py java --out ../../protocol/generated/java

# 生成 nanopb C 代码（需 pip install nanopb）
.venv\Scripts\python.exe generate.py c --out ../../test/protocol/golden/generated

# 生成 iOS SwiftProtobuf 源码（PATH 需包含 protoc-gen-swift 1.41.0）
.venv\Scripts\python.exe generate.py swift

# 生成并校验 Golden Test 向量
.venv\Scripts\python.exe golden_test.py
```

C 端 Golden Test 的运行：`test/protocol/golden/build.cmd`（需 gcc/clang/zig）。

## 规划

- `golden_test.py`：以 Python 为参照生成 `.bin` + 规范 `.json` 向量；同一 `.bin` 在
  Kotlin/Swift/C 解析结果必须一致。
- `decode`：二进制 -> JSON 调试（待实现）。

## 版本注意

- 硬件工程使用仓库中的 nanopb 0.4.9.3 运行时及生成文件。更新共享协议后，在独立 Python 环境安装 `nanopb==0.4.9.3` 和 `protobuf==7.35.1`，从仓库根目录运行 `python tools/protocol-cli/generate.py c --out device/common/protocol/generated`。使用 `protoc` 编译 .proto 描述，构建固件时直接链接已生成的 C 文件。

- Android 构建由 protobuf-gradle-plugin 锁定 protoc 3.25.2 + javalite 3.25.2，与
  Python 参照实现的 protoc 32 / protobuf 6 相互独立；跨语言一致性由 Golden Test
  向量兜底，不要求生成器版本一致。
