#ifndef LITTLEBLE_ESP_H
#define LITTLEBLE_ESP_H

#include "device_sdk.h"

#ifdef __cplusplus
extern "C" {
#endif

/** Initialize the SDK for a dedicated NimBLE peripheral. Copies the advertising name (1–29 bytes). */
int littleble_esp_init(device_sdk_t **out, const device_sdk_config_t *config, const char *name);

/** After registering read handlers, start NimBLE. The SDK is owned for the firmware lifetime. */
int littleble_esp_start(device_sdk_t *sdk);

#ifdef __cplusplus
}
#endif

#endif
