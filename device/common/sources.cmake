# Source list shared by host builds and ESP-IDF components.
set(littleble_core "${CMAKE_CURRENT_LIST_DIR}")
set(littleble_nanopb "${littleble_core}/third_party/nanopb")
set(littleble_proto "${littleble_core}/protocol/generated")
set(littleble_core_sources
    "${littleble_core}/hal/hal.c"
    "${littleble_core}/hal/stub/hal_stub.c"
    "${littleble_core}/gatt/vendor_service.c"
    "${littleble_core}/core/device_manager.c"
    "${littleble_core}/core/command_router.c"
    "${littleble_core}/core/session_manager.c"
    "${littleble_core}/core/capability_manager.c"
    "${littleble_core}/transport/fragment_transport.c"
    "${littleble_core}/protocol/envelope_codec.c"
    "${littleble_core}/protocol/protobuf_adapter.c"
    "${littleble_core}/protocol/protocol_dispatcher.c"
    "${littleble_core}/security/device_identity.c"
    "${littleble_core}/security/auth_manager.c"
    "${littleble_core}/security/replay_guard.c"
    "${littleble_core}/config/config_manager.c"
    "${littleble_core}/ota/ota_manager.c"
    "${littleble_nanopb}/pb_common.c"
    "${littleble_nanopb}/pb_encode.c"
    "${littleble_nanopb}/pb_decode.c"
)
foreach(schema command common config device ota telemetry)
    list(APPEND littleble_core_sources "${littleble_proto}/${schema}.pb.c")
endforeach()
set(littleble_core_includes
    "${littleble_core}"
    "${littleble_core}/include"
    "${littleble_core}/../../protocol/uuid"
    "${littleble_proto}"
    "${littleble_nanopb}"
)
