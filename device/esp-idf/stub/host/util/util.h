#ifndef STUB_NIMBLE_UTIL_H
#define STUB_NIMBLE_UTIL_H
#include <stdint.h>
int ble_hs_util_ensure_addr(int prefer_random);
int ble_hs_id_infer_auto(int privacy, uint8_t *out_addr_type);
#endif
