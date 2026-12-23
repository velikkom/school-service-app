/** Servis planı sorgu anahtarları — kapsamı (ay/yıl/filtre) içerir. */
export const servicePlanKeys = {
  all: () => ["service-plans"],
  lists: () => ["service-plans", "list"],
  list: (params) => ["service-plans", "list", params ?? {}],
  calendars: () => ["service-plans", "calendar"],
  calendar: (month) => ["service-plans", "calendar", month],
  lookups: () => ["service-plans", "lookups"],
  holidaysAll: () => ["service-holidays"],
  holidays: (year) => ["service-holidays", Number(year)],
};

/** Başka feature'ların anahtarları (yalnız okuma/invalidation için; değerler trips/hooks/keys.js ile aynı). */
export const externalKeys = {
  trips: () => ["trips"],
  tripDetail: (id) => ["trips", "detail", Number(id)],
  dailyService: () => ["daily-service"],
};
