#!/usr/bin/env python3
"""protocol-cli: 协议代码生成工具。

从 protocol/proto/*.proto（唯一协议真源）生成多语言代码。

用法：
    python generate.py python            # 生成 Python（供 Golden Test / 调试）
    python generate.py java --out <dir>  # 生成 Java (lite) 参考代码
    python generate.py swift            # 生成 iOS 的 SwiftProtobuf 代码
    python generate.py c --out <dir>     # 生成 nanopb C 代码
    python generate.py all               # 全部生成

注意：
- Android 构建不走本脚本，而是由 protobuf-gradle-plugin 在 build 时从
  protocol/proto 生成（版本由 Gradle 锁定），保证单一真源。
- C 端使用 nanopb 生成器（需 pip install nanopb）。
"""

import argparse
import shutil
import subprocess
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]          # LittleBleSdk 根目录
PROTO_DIR = ROOT / "protocol" / "proto"
GENERATED_DIR = ROOT / "tools" / "protocol-cli" / "generated"
DEFAULT_JAVA_OUT = ROOT / "protocol" / "generated" / "java"
DEFAULT_C_OUT = ROOT / "test" / "protocol" / "golden" / "generated"
DEFAULT_SWIFT_OUT = (
    ROOT / "mobile" / "ios" / "DeviceBluetoothSDK" / "Sources" / "DeviceBluetoothSDK" / "Generated"
)


def find_protos():
    return sorted(str(p) for p in PROTO_DIR.glob("*.proto"))


def run(cmd, cwd=None):
    print("  $ " + " ".join(cmd))
    subprocess.run(cmd, check=True, cwd=cwd)


def gen_python():
    GENERATED_DIR.mkdir(parents=True, exist_ok=True)
    run(["protoc",
         f"--proto_path={PROTO_DIR}",
         f"--python_out={GENERATED_DIR}",
         *find_protos()])
    print(f"[OK] Python 代码 -> {GENERATED_DIR}")


def gen_java(out_dir: Path):
    out_dir = Path(out_dir)
    out_dir.mkdir(parents=True, exist_ok=True)
    run(["protoc",
         f"--proto_path={PROTO_DIR}",
         f"--java_out=lite:{out_dir}",
         *find_protos()])
    print(f"[OK] Java (lite) 代码 -> {out_dir}")


def gen_nanopb(out_dir: Path):
    out_dir = Path(out_dir).resolve()
    out_dir.mkdir(parents=True, exist_ok=True)
    proto_names = [p.name for p in PROTO_DIR.glob("*.proto")]
    # nanopb 生成器独立模式，需从 proto 目录以相对路径运行
    run([sys.executable, "-m", "nanopb.generator.nanopb_generator",
         f"--output-dir={out_dir}",
         *proto_names],
        cwd=str(PROTO_DIR))
    print(f"[OK] nanopb C 代码 -> {out_dir}")


def gen_swift(out_dir: Path):
    plugin = shutil.which("protoc-gen-swift")
    if plugin is None:
        sys.exit("protoc-gen-swift not found on PATH")
    out_dir = Path(out_dir)
    out_dir.mkdir(parents=True, exist_ok=True)
    run(["protoc",
         f"--plugin=protoc-gen-swift={plugin}",
         f"--proto_path={PROTO_DIR}",
         f"--swift_out={out_dir}",
         *find_protos()])
    print(f"[OK] SwiftProtobuf 代码 -> {out_dir}")


def main():
    p = argparse.ArgumentParser(description="协议代码生成工具")
    sub = p.add_subparsers(dest="cmd", required=True)

    sub.add_parser("python", help="生成 Python 代码")

    j = sub.add_parser("java", help="生成 Java (lite) 代码")
    j.add_argument("--out", default=str(DEFAULT_JAVA_OUT))

    swift = sub.add_parser("swift", help="生成 SwiftProtobuf 代码")
    swift.add_argument("--out", default=str(DEFAULT_SWIFT_OUT))

    c = sub.add_parser("c", help="生成 nanopb C 代码")
    c.add_argument("--out", default=str(DEFAULT_C_OUT))

    sub.add_parser("all", help="生成 Python、Java、C 代码")

    args = p.parse_args()

    if args.cmd in ("python", "all"):
        gen_python()
    if args.cmd in ("java", "all"):
        gen_java(args.out if args.cmd == "java" else DEFAULT_JAVA_OUT)
    if args.cmd in ("c", "all"):
        gen_nanopb(args.out if args.cmd == "c" else DEFAULT_C_OUT)
    if args.cmd == "swift":
        gen_swift(args.out)


if __name__ == "__main__":
    try:
        main()
    except subprocess.CalledProcessError as e:
        sys.exit(e.returncode)
