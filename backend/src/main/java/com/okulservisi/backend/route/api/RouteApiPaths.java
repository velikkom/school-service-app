package com.okulservisi.backend.route.api;

/**
 * docs/API.md "7. Güzergâh/Durak" ve "8. Öğrenci atamaları" — route domain'indeki üç controller'ın
 * ({@code RouteController}, {@code StopController}, {@code AssignmentController}) mapping sabitleri.
 */
public final class RouteApiPaths {

    private RouteApiPaths() {
    }

    // --- RouteController: /api/routes ---
    public static final String ROUTE_BASE = "/api/routes";
    public static final String ROUTE_BY_ID = "/{id}";

    // --- StopController: /api/routes/{routeId}/stops ---
    public static final String STOP_BASE = "/api/routes/{routeId}/stops";
    public static final String STOP_BY_ID = "/{stopId}";
    public static final String STOP_ORDER = "/order";
    /** V22: duraklarını tek ortak durakta birleştir. */
    public static final String STOP_MERGE = "/merge";

    // --- AssignmentController: /api/assignments ---
    public static final String ASSIGNMENT_BASE = "/api/assignments";
    public static final String ASSIGNMENT_BY_ID = "/{id}";
    public static final String ASSIGNMENT_BOARD = "/board";
    public static final String ASSIGNMENT_BULK = "/bulk";
    public static final String ASSIGNMENT_BULK_REMOVE = "/bulk-remove";
    /** V24 (Sprint 7): otomatik atama önerisi (yalnız okur). */
    public static final String ASSIGNMENT_SUGGESTIONS = "/suggestions";
}
