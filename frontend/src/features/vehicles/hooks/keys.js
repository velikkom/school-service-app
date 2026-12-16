export const vehicleKeys = {
  all: ["vehicles"],
  list: () => ["vehicles", "list"],
  detail: () => ["vehicles", "detail"],
};

/** Araç değişince sefer formunun seçim listeleri (sabit şoför önerisi dahil) de tazelenir. */
export const VEHICLE_INVALIDATE = [["vehicles"], ["lookup", "vehicles"], ["trips", "lookups"]];
