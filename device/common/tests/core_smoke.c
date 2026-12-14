/*
 * core_smoke.c — Device SDK C 核心自测。
 *
 * 编译（需要 C 编译器，如 w64devkit / gcc / clang / zig cc）：
 *   在 device/common 目录下，将 include/transport/config/ota 加入头文件搜索路径，
 *   把 core/transport/protocol/security/config/ota 下所有 .c 与本文件一起编译链接。
 */

#include <stdio.h>
#include <string.h>

#include "device_sdk_internal.h"

static int failures = 0;

#define CHECK(name, cond) \
    do { \
        if (cond) { printf("  [OK]   %s\n", name); } \
        else { printf("  [FAIL] %s\n", name); failures++; } \
    } while (0)

/* 一个测试命令处理器：返回 request_id */
static int test_handler(uint32_t request_id, const uint8_t *payload, size_t payload_len)
{
    (void)payload;
    (void)payload_len;
    return (int)request_id;
}

int main(void)
{
    printf("Device SDK core smoke test\n");

    /* ---- 1) 命令路由（有界表） ---- */
    CHECK("register handler", command_router_register(100, test_handler) == 0);
    CHECK("dispatch -> handler returns request_id",
          command_router_dispatch(100, 42, NULL, 0) == 42);
    CHECK("dispatch unknown -> UNSUPPORTED_COMMAND(1002)",
          command_router_dispatch(999, 0, NULL, 0) == 1002);

    /* ---- 2) 会话管理（有界连接表） ---- */
    CHECK("on_connected", session_manager_on_connected(1) == 0);
    CHECK("not authenticated initially", session_manager_is_authenticated(1) == 0);
    CHECK("set authenticated", session_manager_set_authenticated(1, 1) == 0);
    CHECK("is authenticated", session_manager_is_authenticated(1) == 1);
    CHECK("on_disconnected", session_manager_on_disconnected(1) == 0);
    CHECK("after disconnect, gone", session_manager_is_authenticated(1) == 0);

    /* ---- 3) 能力管理（有界缓冲） ---- */
    {
        uint8_t caps[16] = {1, 2, 3, 4};
        size_t len = 0;
        const uint8_t *got;

        CHECK("update capabilities", capability_manager_update(caps, 4) == 0);
        got = capability_manager_get(&len);
        CHECK("capabilities len == 4", len == 4);
        CHECK("capabilities content matches", got != NULL && memcmp(got, caps, 4) == 0);
    }

    if (failures == 0) {
        printf("RESULT: PASS\n");
        return 0;
    }
    printf("RESULT: FAIL (%d checks)\n", failures);
    return 1;
}
