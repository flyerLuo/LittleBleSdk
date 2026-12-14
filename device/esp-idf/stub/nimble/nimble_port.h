/* nimble_port.h — NimBLE 桩（仅用于语法检查） */
#ifndef STUB_NIMBLE_PORT_H
#define STUB_NIMBLE_PORT_H

struct ble_npl_eventq;
int nimble_port_init(void);
int nimble_port_deinit(void);
struct ble_npl_eventq *nimble_port_get_dflt_eventq(void);
void nimble_port_run(void);
void nimble_port_freertos_init(void (*task)(void *));
void nimble_port_freertos_deinit(void);

#endif /* STUB_NIMBLE_PORT_H */
