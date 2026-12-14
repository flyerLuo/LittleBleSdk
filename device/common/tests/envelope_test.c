#include "device_sdk_internal.h"
#include <assert.h>
#include <string.h>
int main(void) {
    uint8_t out[128]; size_t n = 0, payload_len = 0;
    const uint8_t *payload = NULL;
    uint32_t id = 0; uint16_t major = 0, type = 0;
    const uint8_t message[] = {1, 2, 3};
    assert(envelope_codec_encode(out, sizeof(out), 1, 0, 42, 4, 0, message, 3, NULL, 0, &n) == 0);
    assert(envelope_codec_decode(out, n, &major, NULL, &id, &type, NULL, &payload, &payload_len, NULL, NULL) == 0);
    assert(major == 1 && id == 42 && type == 4 && payload_len == 3 && memcmp(payload, message, 3) == 0);
    assert(envelope_codec_decode(out, n - 1, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL) != 0);
    assert(envelope_codec_encode(out, 1, 1, 0, 42, 4, 0, message, 3, NULL, 0, &n) != 0);
    return 0;
}
