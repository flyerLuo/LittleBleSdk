include("${CMAKE_CURRENT_LIST_DIR}/../common/sources.cmake")

idf_component_register(
    SRCS "esp32_ble_port.c" ${littleble_core_sources}
    INCLUDE_DIRS "." ${littleble_core_includes}
    PRIV_REQUIRES bt nvs_flash
)
target_compile_features(${COMPONENT_LIB} PRIVATE c_std_99)
