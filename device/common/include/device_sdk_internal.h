#ifndef DEVICE_SDK_INTERNAL_H
#define DEVICE_SDK_INTERNAL_H

/*
 * Device SDK 内部跨模块接口。供 device/common 各模块与平台适配层互相调用，
 * 不对外发布。
 */

#include <stddef.h>
#include <stdint.h>

#include "device_sdk_types.h"
#include "device_sdk_config.h"
#include "device_sdk.h"

#define DEVICE_SDK_MAX_CONNECTIONS 4u
#define DEVICE_SDK_MAX_MESSAGE_SIZE 4096u
#define DEVICE_SDK_MAX_RESULT_SIZE 512u

#ifdef __cplusplus
extern "C" {
#endif

/* ---- core/command_router.c ---- */
typedef int (*command_handler_t)(uint32_t request_id,
                                 const uint8_t *payload, size_t payload_len);

int command_router_register(uint16_t message_type, command_handler_t handler);
int command_router_dispatch(uint16_t message_type,
                            uint32_t request_id,
                            const uint8_t *payload, size_t payload_len);
int command_router_register_read(uint16_t message_type,
                                 device_read_handler_t handler, void *user_data);
int command_router_dispatch_read(device_conn_id_t conn_id, uint16_t message_type,
                                 const uint8_t *payload, size_t payload_len,
                                 uint8_t *result, size_t capacity, size_t *result_len);
void command_router_reset(void);

/* ---- core/session_manager.c ---- */
int session_manager_on_connected(device_conn_id_t conn_id);
int session_manager_on_disconnected(device_conn_id_t conn_id);
int session_manager_on_subscribe(device_conn_id_t conn_id,
                                 device_attr_handle_t attr_handle,
                                 uint8_t enable);
int session_manager_on_mtu_changed(device_conn_id_t conn_id, uint16_t mtu);
int session_manager_set_authenticated(device_conn_id_t conn_id, uint8_t auth);
uint8_t session_manager_is_authenticated(device_conn_id_t conn_id);
void session_manager_init(uint8_t limit);
size_t session_manager_connections(device_conn_id_t *ids);
uint16_t session_manager_mtu(device_conn_id_t conn_id);
int session_manager_can_notify(device_conn_id_t conn_id, device_attr_handle_t attr_handle);

/* ---- core/capability_manager.c ---- */
int capability_manager_initialize(const device_sdk_config_t *config);
int capability_manager_update(const uint8_t *data, size_t len);
const uint8_t *capability_manager_get(size_t *len);
size_t capability_manager_on_read(device_conn_id_t conn_id,
                                  device_attr_handle_t attr_handle,
                                  uint8_t *out, size_t out_cap);

/* ---- transport/fragment_transport.c ---- */
const uint8_t *fragment_transport_receive(uint16_t transaction_id,
                                          uint16_t fragment_index,
                                          const uint8_t *data, size_t len,
                                          size_t *out_len);
void fragment_transport_release(uint16_t transaction_id);

/* ---- protocol/envelope_codec.c ---- */
int envelope_codec_encode(uint8_t *buf, size_t buf_len,
                          uint16_t protocol_major, uint16_t protocol_minor,
                          uint32_t request_id, uint16_t type,
                          uint64_t device_counter,
                          const uint8_t *payload, size_t payload_len,
                          const uint8_t *auth_tag, size_t auth_tag_len,
                          size_t *out_len);
int envelope_codec_decode(const uint8_t *buf, size_t len,
                          uint16_t *protocol_major, uint16_t *protocol_minor,
                          uint32_t *request_id, uint16_t *type,
                          uint64_t *device_counter,
                          const uint8_t **payload, size_t *payload_len,
                          const uint8_t **auth_tag, size_t *auth_tag_len);

/* ---- protocol/protobuf_adapter.c ---- */
int protobuf_adapter_decode(const uint8_t *buf, size_t len,
                            void *msg, size_t msg_size);
int protobuf_adapter_encode(uint8_t *buf, size_t buf_len,
                            const void *msg, size_t *out_len);

/* ---- protocol/protocol_dispatcher.c ---- */
/* HAL 通过 device_ble_event_cb_t::on_write 回调进入；按 attr_handle 路由。 */
int protocol_dispatcher_on_write(device_conn_id_t conn_id,
                                 device_attr_handle_t attr_handle,
                                 const uint8_t *data, size_t len);

void protocol_dispatcher_reset(device_conn_id_t conn_id);
int protocol_dispatcher_publish(uint16_t message_type, const uint8_t *data, size_t len,
                                int require_auth);

/* ---- security/device_identity.c ---- */
const char *device_identity_get_id(void);
const uint8_t *device_identity_get_certificate(size_t *len);
int device_identity_sign(const uint8_t *digest, size_t digest_len,
                         uint8_t *sig, size_t *sig_len);

/* ---- security/auth_manager.c ---- */
int auth_manager_handle(uint16_t step, const uint8_t *payload, size_t len,
                        uint8_t *out, size_t *out_len);
int auth_manager_derive_session_keys(uint8_t *enc_key, size_t enc_key_len,
                                     uint8_t *mac_key, size_t mac_key_len);

/* ---- security/replay_guard.c ---- */
int replay_guard_check(uint16_t conn_id, uint64_t counter);

/* ---- config/config_manager.c ---- */
int config_manager_get_snapshot(uint64_t *revision, uint8_t *buf, size_t *len);
int config_manager_apply(uint64_t expected_revision,
                         const uint8_t *changes, size_t changes_len,
                         uint64_t *new_revision);

/* ---- ota/ota_manager.c ---- */
int ota_manager_query(uint8_t *session_id, size_t session_id_len,
                      uint32_t *received_offset, uint32_t *total_size,
                      uint8_t *state);
int ota_manager_write(uint32_t offset, const uint8_t *data, size_t len);
int ota_manager_finish(void);
int ota_manager_abort(void);

#ifdef __cplusplus
}
#endif

#endif /* DEVICE_SDK_INTERNAL_H */
