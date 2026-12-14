# Zephyr 模块构建

zephyr_library()
zephyr_library_sources(zephyr_ble_port.c)
zephyr_library_include_directories(.)
zephyr_library_link_libraries(device_sdk_core)
