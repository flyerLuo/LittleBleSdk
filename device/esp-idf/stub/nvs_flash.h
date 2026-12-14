/* nvs_flash.h — ESP-IDF 桩（仅用于语法检查） */
#ifndef STUB_NVS_FLASH_H
#define STUB_NVS_FLASH_H

#include "esp_bt.h"

#define ESP_ERR_NVS_NO_FREE_PAGES        ((esp_err_t)0x1103)
#define ESP_ERR_NVS_NEW_VERSION_FOUND    ((esp_err_t)0x1104)

esp_err_t nvs_flash_init(void);
esp_err_t nvs_flash_erase(void);

#endif /* STUB_NVS_FLASH_H */
