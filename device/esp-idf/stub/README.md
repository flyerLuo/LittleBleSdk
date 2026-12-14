# ESP-IDF 桩头文件

本目录用于对适配器和示例进行 C 语法检查。桩声明只覆盖代码引用的接口，不能链接为固件。ESP-IDF 组件的构建入口不引用本目录。

在仓库根目录使用本机 C 编译器检查。

```sh
gcc -std=c99 -Wall -Wextra -Werror -fsyntax-only \
  -I device/esp-idf/stub -I device/esp-idf \
  -I device/common -I device/common/include -I protocol/uuid \
  -I device/common/protocol/generated -I device/common/third_party/nanopb \
  device/esp-idf/esp32_ble_port.c device/esp-idf/example/main/main.c
```

目标工具链和开发板验证步骤见 [ESP-IDF 接入说明](../README.md)。
