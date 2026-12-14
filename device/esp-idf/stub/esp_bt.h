/* esp_bt.h — ESP-IDF 桩（仅用于语法检查，非真实实现） */
#ifndef STUB_ESP_BT_H
#define STUB_ESP_BT_H

typedef int esp_err_t;
#define ESP_OK 0

esp_err_t esp_nimble_hci_and_controller_init(void);

#define ESP_ERROR_CHECK(x) ((void)(x))

#endif /* STUB_ESP_BT_H */
