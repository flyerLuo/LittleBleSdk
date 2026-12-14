/*
 * golden_test.c — 跨语言 Golden Test 的 C 端实现（nanopb）。
 *
 * 解析 protocol/test-vectors/hello_envelope.bin，校验与 Python 参照实现
 * 相同的字段值。同一份 .bin 在 Kotlin / Swift / C 中解析结果必须一致。
 *
 * 构建（需要 C 编译器）：
 *   将 nanopb 运行时（pb_decode.c / pb_common.c）与本文件、生成的 *.pb.c 一起编译。
 */

#include <stdio.h>
#include <string.h>
#include <stdint.h>

#include "pb_decode.h"
#include "pb_common.h"
#include "common.pb.h"
#include "command.pb.h"

/* 捕获 bytes 字段的回调上下文 */
typedef struct {
    uint8_t buf[256];
    size_t len;
} bytes_capture_t;

/* nanopb 解码回调：把 bytes/string 字段内容复制到捕获缓冲区 */
static bool capture_bytes(pb_istream_t *stream, const pb_field_iter_t *field, void **arg)
{
    bytes_capture_t *cap = (bytes_capture_t *)*arg;
    size_t len = stream->bytes_left; /* 必须先记录，pb_read 后 bytes_left 归零 */
    (void)field;
    if (len > sizeof(cap->buf)) {
        return false; /* 超长，拒绝 */
    }
    if (!pb_read(stream, cap->buf, len)) {
        return false;
    }
    cap->len = len;
    return true;
}

static int failures = 0;

static void check(const char *name, int condition)
{
    if (condition) {
        printf("  [OK]   %s\n", name);
    } else {
        printf("  [FAIL] %s\n", name);
        failures++;
    }
}

static int read_file(const char *path, uint8_t *buf, size_t cap, size_t *out_len)
{
    FILE *f = fopen(path, "rb");
    if (!f) {
        fprintf(stderr, "cannot open %s\n", path);
        return -1;
    }
    size_t n = fread(buf, 1, cap, f);
    fclose(f);
    if (n == 0) {
        fprintf(stderr, "empty file %s\n", path);
        return -1;
    }
    *out_len = n;
    return 0;
}

int main(int argc, char **argv)
{
    const char *path = (argc > 1) ? argv[1] : "hello_envelope.bin";

    uint8_t raw[1024];
    size_t raw_len = 0;
    if (read_file(path, raw, sizeof(raw), &raw_len) != 0) {
        return 2;
    }

    printf("Golden Test: %s (%u bytes)\n", path, (unsigned)raw_len);

    /* ---- 1) 解码 Envelope ---- */
    bytes_capture_t payload_cap = {{0}, 0};
    device_protocol_v1_Envelope env = device_protocol_v1_Envelope_init_default;
    env.payload.arg = &payload_cap;
    env.payload.funcs.decode = capture_bytes;

    pb_istream_t env_stream = pb_istream_from_buffer(raw, raw_len);
    if (!pb_decode(&env_stream, device_protocol_v1_Envelope_fields, &env)) {
        fprintf(stderr, "envelope decode failed: %s\n", PB_GET_ERROR(&env_stream));
        return 1;
    }

    check("envelope.protocol_major == 1", env.protocol_major == 1);
    check("envelope.protocol_minor == 0", env.protocol_minor == 0);
    check("envelope.request_id == 1", env.request_id == 1);
    check("envelope.type == HELLO", env.type == device_protocol_v1_MessageType_HELLO);
    check("envelope.device_counter == 0", env.device_counter == 0);

    /* ---- 2) 解码 payload（Hello） ---- */
    bytes_capture_t nonce_cap = {{0}, 0};
    device_protocol_v1_Hello hello = device_protocol_v1_Hello_init_default;
    hello.client_nonce.arg = &nonce_cap;
    hello.client_nonce.funcs.decode = capture_bytes;

    pb_istream_t hello_stream = pb_istream_from_buffer(payload_cap.buf, payload_cap.len);
    if (!pb_decode(&hello_stream, device_protocol_v1_Hello_fields, &hello)) {
        fprintf(stderr, "hello decode failed: %s\n", PB_GET_ERROR(&hello_stream));
        return 1;
    }

    check("hello.protocol_major == 1", hello.protocol_major == 1);
    check("hello.protocol_minor == 0", hello.protocol_minor == 0);
    check("hello.client_nonce == \"0123456789abcdef\"",
          nonce_cap.len == 16 &&
          memcmp(nonce_cap.buf, "0123456789abcdef", 16) == 0);

    if (failures == 0) {
        printf("RESULT: PASS\n");
        return 0;
    }
    printf("RESULT: FAIL (%d checks)\n", failures);
    return 1;
}
