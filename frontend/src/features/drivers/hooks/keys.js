export const driverKeys = {
  all: ["drivers"],
  list: () => ["drivers", "list"],
  detail: () => ["drivers", "detail"],
  lookup: ["lookup", "drivers"],
};

export const DRIVER_INVALIDATE = [["drivers"], ["lookup", "drivers"], ["lookup", "users"], ["users"], ["trips", "lookups"]];

/** Şoförün araç ataması değişince araç listeleri de tazelenir. */
export const DRIVER_VEHICLES_INVALIDATE = [...DRIVER_INVALIDATE, ["vehicles"], ["lookup", "vehicles"]];
