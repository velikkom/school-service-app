package com.okulservisi.backend.driver.api;

/** docs/API.md "6. Şoför/Hostes" — {@code DriverController} mapping sabitleri. */
public final class DriverApiPaths {

    private DriverApiPaths() {
    }

    public static final String BASE = "/api/drivers";
    public static final String ME = "/me";
    public static final String BY_ID = "/{id}";
    /** 2026-12-13: şoförün sabit araçları (GET liste, PUT tam değiştir). */
    public static final String VEHICLES = "/{id}/vehicles";
}
