package com.okulservisi.backend.push.controller;

import com.okulservisi.backend.auth.security.AuthenticatedUser;
import com.okulservisi.backend.push.api.PushApiPaths;
import com.okulservisi.backend.push.dto.request.PushSubscriptionRequest;
import com.okulservisi.backend.push.dto.response.PushConfigResponse;
import com.okulservisi.backend.push.dto.response.PushSubscriptionResponse;
import com.okulservisi.backend.push.entity.PushSubscription;
import com.okulservisi.backend.push.service.PushSettings;
import com.okulservisi.backend.push.service.PushSubscriptionService;
import com.okulservisi.backend.security.annotation.AnyRole;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** docs/API.md §29 — Web Push yapılandırması ve abonelikler (tüm roller, yalnız kendi kayıtları). */
@RestController
@RequestMapping(PushApiPaths.PUSH_BASE)
@RequiredArgsConstructor
public class PushController {

    private final PushSettings pushSettings;
    private final PushSubscriptionService subscriptionService;

    @GetMapping(PushApiPaths.CONFIG)
    @AnyRole
    public PushConfigResponse config() {
        return new PushConfigResponse(pushSettings.isEnabled(), pushSettings.getPublicKey());
    }

    @PostMapping(PushApiPaths.SUBSCRIPTIONS)
    @AnyRole
    public ResponseEntity<PushSubscriptionResponse> subscribe(@Valid @RequestBody PushSubscriptionRequest request,
            @AuthenticationPrincipal AuthenticatedUser principal) {
        PushSubscriptionService.SaveResult result = subscriptionService.subscribe(principal.getUserId(), request);
        PushSubscription s = result.subscription();
        PushSubscriptionResponse body =
                new PushSubscriptionResponse(s.getId(), s.getEndpoint(), s.getUserAgent(), s.getCreatedAt());
        return ResponseEntity.status(result.created() ? HttpStatus.CREATED : HttpStatus.OK).body(body);
    }

    @DeleteMapping(PushApiPaths.SUBSCRIPTIONS)
    @AnyRole
    public ResponseEntity<Void> unsubscribe(@RequestParam String endpoint,
            @AuthenticationPrincipal AuthenticatedUser principal) {
        subscriptionService.unsubscribe(principal.getUserId(), endpoint);
        return ResponseEntity.noContent().build();
    }
}
