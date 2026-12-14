/* esp_log.h — ESP-IDF 桩（仅用于语法检查） */
#ifndef STUB_ESP_LOG_H
#define STUB_ESP_LOG_H

#include <stdio.h>

/* 桩日志：求值参数（避免真实代码局部变量被误报未使用），但不输出 */
static inline void esp_log_noop(const char *tag, const char *fmt, ...)
{
    (void)tag;
    (void)fmt;
}

#define ESP_LOGD(tag, fmt, ...) esp_log_noop(tag, fmt, ##__VA_ARGS__)
#define ESP_LOGI(tag, fmt, ...) esp_log_noop(tag, fmt, ##__VA_ARGS__)
#define ESP_LOGW(tag, fmt, ...) esp_log_noop(tag, fmt, ##__VA_ARGS__)
#define ESP_LOGE(tag, fmt, ...) esp_log_noop(tag, fmt, ##__VA_ARGS__)

#endif /* STUB_ESP_LOG_H */
