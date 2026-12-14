cmake_minimum_required(VERSION 3.16)
project(device_sdk_bluez C)

# BlueZ D-Bus GATT Server 适配。
# 依赖 BlueZ 的 gdbus 与 GLib；通过 D-Bus 注册 GATT Service。

find_package(PkgConfig REQUIRED)
pkg_check_modules(BLUEZ REQUIRED bluez)
pkg_check_modules(GIO REQUIRED gio-2.0)

add_executable(device_sdk_bluez
    bluez_gatt_server.c
    bluez_ble_port.c
)

target_include_directories(device_sdk_bluez PRIVATE
    ${BLUEZ_INCLUDE_DIRS}
    ${GIO_INCLUDE_DIRS}
    ../common/include
)

target_link_libraries(device_sdk_bluez PRIVATE
    device_sdk_core
    ${BLUEZ_LIBRARIES}
    ${GIO_LIBRARIES}
)
