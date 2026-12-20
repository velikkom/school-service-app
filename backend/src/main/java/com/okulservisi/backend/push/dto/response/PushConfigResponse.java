package com.okulservisi.backend.push.dto.response;

/** docs/API.md §29 {@code GET /api/push/config} → {@code { enabled, publicKey }}. */
public record PushConfigResponse(boolean enabled, String publicKey) {
}
