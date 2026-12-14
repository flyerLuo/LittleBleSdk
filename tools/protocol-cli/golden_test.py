#!/usr/bin/env python3
"""golden_test.py: 跨语言 Golden Test 向量生成与校验。

以 Python 为参照实现，生成/校验 protocol/test-vectors 下的二进制向量与规范 JSON。
同一份 .bin 在 Kotlin / Swift / C 中解析结果必须与 JSON 一致。

用法：
    python golden_test.py                 # 生成并校验所有向量
    python golden_test.py --verify <file> # 校验指定向量（占位）
"""

import json
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
GENERATED_DIR = ROOT / "tools" / "protocol-cli" / "generated"
VECTORS_DIR = ROOT / "protocol" / "test-vectors"

sys.path.insert(0, str(GENERATED_DIR))

from google.protobuf import json_format  # noqa: E402

import common_pb2  # noqa: E402
import command_pb2  # noqa: E402


def hello_envelope_vector():
    """HELLO 消息的 Envelope 向量（协议 1.0, request_id=1）。"""
    hello = command_pb2.Hello(
        client_nonce=b"0123456789abcdef",
        protocol_major=1,
        protocol_minor=0,
    )

    envelope = common_pb2.Envelope(
        protocol_major=1,
        protocol_minor=0,
        request_id=1,
        type=common_pb2.HELLO,
        device_counter=0,
        payload=hello.SerializeToString(),
    )
    return envelope


VECTORS = [
    ("hello_envelope", hello_envelope_vector),
]


def write_vector(name, msg):
    binary = msg.SerializeToString()
    canonical = json.loads(json_format.MessageToJson(
        msg,
        preserving_proto_field_name=True,
        sort_keys=True,
        use_integers_for_enums=True,
    ))

    bin_path = VECTORS_DIR / f"{name}.bin"
    json_path = VECTORS_DIR / f"{name}.json"

    bin_path.write_bytes(binary)
    json_path.write_text(json.dumps(canonical, indent=2, sort_keys=True) + "\n",
                         encoding="utf-8")

    # 往返校验：解析回二进制，反序列化后与原文一致
    cls = type(msg)
    parsed = cls()
    parsed.ParseFromString(binary)
    assert parsed == msg, f"{name} 往返不一致"

    print(f"[OK] {name}: {len(binary)} bytes -> {bin_path.name} / {json_path.name}")


def main():
    VECTORS_DIR.mkdir(parents=True, exist_ok=True)
    for name, factory in VECTORS:
        write_vector(name, factory())
    print("\n全部 Golden Test 向量生成并校验通过。")


if __name__ == "__main__":
    main()
