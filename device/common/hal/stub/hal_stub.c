/*
 * hal_stub.c — HAL 默认空实现（最小可跑）。
 *
 * 参考 LLSync 移植思路：新厂商先拷贝本文件，逐步填充即可「先跑通再完善」。
 * flash/timer 等可先留空，配对/超时功能后补。
 */

#include "hal/ble_hal.h"
#include "hal/gatt_hal.h"
#include "hal/storage_hal.h"
#include "hal/timer_hal.h"
#include "hal/log_hal.h"
#include "hal/crypto_hal.h"
#include "hal/ota_hal.h"

#include <stddef.h>

/* ---- BLE 空实现 ---- */
/** BLE 空实现：初始化直接返回成功。 */
static int stub_ble_init(void) { return 0; }
/** BLE 空实现：忽略广播参数并返回成功。 */
static int stub_adv_start(const uint8_t *data, size_t len) { (void)data; (void)len; return 0; }
/** BLE 空实现：停止广播返回成功。 */
static int stub_adv_stop(void) { return 0; }
/** BLE 空实现：忽略发送数据并返回成功。 */
static int stub_send(device_conn_id_t conn, device_attr_handle_t attr,
                     const uint8_t *data, size_t len)
{ (void)conn; (void)attr; (void)data; (void)len; return 0; }
/** BLE 空实现：断开连接返回成功。 */
static int stub_disconnect(device_conn_id_t conn) { (void)conn; return 0; }

const device_ble_ops_t device_hal_stub_ble = {
    stub_ble_init,
    stub_adv_start,
    stub_adv_stop,
    stub_send,
    stub_send,
    stub_disconnect,
};

/* ---- GATT 空实现 ---- */
/** GATT 空实现：忽略服务表并返回成功。 */
static int stub_register_services(const device_service_def_t *svcs, size_t count)
{ (void)svcs; (void)count; return 0; }

const device_gatt_ops_t device_hal_stub_gatt = {
    stub_register_services,
};

/* ---- Storage 空实现 ---- */
/** 存储空实现：初始化直接返回成功。 */
static int stub_storage_init(void) { return 0; }
/** 存储空实现：输出长度置 0 并返回成功。 */
static int stub_storage_read(const char *key, uint8_t *buf, size_t *len)
{ (void)key; (void)buf; if (len) *len = 0; return 0; }
/** 存储空实现：忽略写入数据并返回成功。 */
static int stub_storage_write(const char *key, const uint8_t *buf, size_t len)
{ (void)key; (void)buf; (void)len; return 0; }
/** 存储空实现：忽略键值并返回成功。 */
static int stub_storage_erase(const char *key) { (void)key; return 0; }

const device_storage_ops_t device_hal_stub_storage = {
    stub_storage_init,
    stub_storage_read,
    stub_storage_write,
    stub_storage_erase,
};

/* ---- Timer 空实现 ---- */
/** 定时器空实现：返回无效定时器句柄。 */
static device_timer_t stub_timer_create(uint8_t type, device_timer_cb_t cb, void *arg)
{ (void)type; (void)cb; (void)arg; return DEVICE_TIMER_INVALID; }
/** 定时器空实现：启动失败返回 -1。 */
static int stub_timer_start(device_timer_t id, uint32_t period)
{ (void)id; (void)period; return -1; }
/** 定时器空实现：停止失败返回 -1。 */
static int stub_timer_stop(device_timer_t id) { (void)id; return -1; }
/** 定时器空实现：销毁失败返回 -1。 */
static int stub_timer_destroy(device_timer_t id) { (void)id; return -1; }

const device_timer_ops_t device_hal_stub_timer = {
    stub_timer_create,
    stub_timer_start,
    stub_timer_stop,
    stub_timer_destroy,
};

/* ---- Log 空实现 ---- */
/** 日志空实现：丢弃全部日志输出。 */
static void stub_log(device_log_level_t level, const char *tag, const char *fmt, ...)
{ (void)level; (void)tag; (void)fmt; }

const device_log_ops_t device_hal_stub_log = {
    stub_log,
};

/* ---- Crypto 空实现（L0 可全部留空） ---- */
/** 加密空实现：随机数生成失败返回 -1。 */
static int stub_random(uint8_t *out, size_t len) { (void)out; (void)len; return -1; }
/** 加密空实现：SHA256 计算失败返回 -1。 */
static int stub_sha256(const uint8_t *in, size_t in_len, uint8_t out[DEVICE_SHA256_LEN])
{ (void)in; (void)in_len; (void)out; return -1; }
/** 加密空实现：HMAC 计算失败返回 -1。 */
static int stub_hmac(const uint8_t *key, size_t key_len, const uint8_t *in, size_t in_len,
                     uint8_t out[DEVICE_SHA256_LEN])
{ (void)key; (void)key_len; (void)in; (void)in_len; (void)out; return -1; }
/** 加密空实现：AES 加密失败返回 -1。 */
static int stub_aes_enc(const uint8_t *key, const uint8_t *nonce, size_t nonce_len,
                        const uint8_t *plain, size_t plain_len,
                        uint8_t *cipher, uint8_t *tag, size_t tag_len)
{ (void)key; (void)nonce; (void)nonce_len; (void)plain; (void)plain_len; (void)cipher; (void)tag; (void)tag_len; return -1; }
/** 加密空实现：AES 解密失败返回 -1。 */
static int stub_aes_dec(const uint8_t *key, const uint8_t *nonce, size_t nonce_len,
                        const uint8_t *cipher, size_t cipher_len,
                        const uint8_t *tag, size_t tag_len, uint8_t *plain)
{ (void)key; (void)nonce; (void)nonce_len; (void)cipher; (void)cipher_len; (void)tag; (void)tag_len; (void)plain; return -1; }
/** 加密空实现：ECDH 协商失败返回 -1。 */
static int stub_ecdh(const uint8_t *peer, size_t peer_len, const uint8_t *priv,
                     uint8_t *shared, size_t *shared_len)
{ (void)peer; (void)peer_len; (void)priv; (void)shared; if (shared_len) *shared_len = 0; return -1; }

const device_crypto_ops_t device_hal_stub_crypto = {
    stub_random,
    stub_sha256,
    stub_hmac,
    stub_aes_enc,
    stub_aes_dec,
    stub_ecdh,
};

/* ---- OTA 空实现 ---- */
/** OTA 空实现：开始升级失败返回 -1。 */
static int stub_ota_begin(uint32_t total) { (void)total; return -1; }
/** OTA 空实现：写入分片失败返回 -1。 */
static int stub_ota_write(uint32_t off, const uint8_t *data, size_t len)
{ (void)off; (void)data; (void)len; return -1; }
/** OTA 空实现：完成升级失败返回 -1。 */
static int stub_ota_finish(void) { return -1; }
/** OTA 空实现：取消升级失败返回 -1。 */
static int stub_ota_abort(void) { return -1; }
/** OTA 空实现：提交镜像失败返回 -1。 */
static int stub_ota_commit(void) { return -1; }
/** OTA 空实现：回滚镜像失败返回 -1。 */
static int stub_ota_rollback(void) { return -1; }

const device_ota_ops_t device_hal_stub_ota = {
    stub_ota_begin,
    stub_ota_write,
    stub_ota_finish,
    stub_ota_abort,
    stub_ota_commit,
    stub_ota_rollback,
};
