#ifndef STUB_NIMBLE_NPL_H
#define STUB_NIMBLE_NPL_H
#include <stdint.h>
struct ble_npl_callout { void *timer; };
struct ble_npl_event;
struct ble_npl_eventq;
void ble_npl_callout_init(struct ble_npl_callout *callout, struct ble_npl_eventq *queue,
                          void (*callback)(struct ble_npl_event *), void *context);
int ble_npl_callout_reset(struct ble_npl_callout *callout, uint32_t ticks);
void ble_npl_callout_stop(struct ble_npl_callout *callout);
uint32_t ble_npl_time_ms_to_ticks32(uint32_t ms);
#endif
