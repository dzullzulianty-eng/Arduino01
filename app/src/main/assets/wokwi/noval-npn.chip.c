#include "wokwi-api.h"
#include <stdlib.h>

/*
 * Educational digital-switch approximation of an NPN low-side transistor.
 * B HIGH sinks the collector node to E/GND; B LOW leaves C high-impedance.
 * The external circuit still requires a base resistor and LED current limiter.
 * This is not an analog BJT/SPICE model and does not calculate gain, base
 * current, saturation voltage, heat, or arbitrary load limits.
 */
typedef struct {
  pin_t base;
  pin_t collector;
  pin_t emitter;
} chip_state_t;

static void update_switch(void *user_data, pin_t pin, uint32_t value) {
  chip_state_t *chip = (chip_state_t *)user_data;
  if (pin != chip->base) return;
  if (value == HIGH) {
    pin_mode(chip->collector, OUTPUT_LOW);
  } else {
    pin_mode(chip->collector, INPUT);
  }
}

void chip_init(void) {
  chip_state_t *chip = (chip_state_t *)malloc(sizeof(chip_state_t));
  if (chip == NULL) return;
  chip->collector = pin_init("C", INPUT);
  chip->base = pin_init("B", INPUT);
  chip->emitter = pin_init("E", INPUT);
  const pin_watch_config_t watch_config = {
    .edge = BOTH,
    .pin_change = update_switch,
    .user_data = chip,
  };
  pin_watch(chip->base, &watch_config);
  update_switch(chip, chip->base, pin_read(chip->base));
}
