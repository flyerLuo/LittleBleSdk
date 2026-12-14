# ota-package-tool

固件打包、签名、校验、升级工具。

## 功能

- 生成签名 Manifest（`FirmwareManifest`）。
- 使用 ECDSA P-256 + SHA-256 签名固件镜像。
- 校验 Manifest 与镜像摘要。
- 输出供 Mobile SDK / Device SDK 使用的升级包。

## 安全

Manifest 需由可信发布系统签名；设备端独立校验产品型号、硬件版本、Security Version、
镜像长度、摘要与签名。
