package com.okulservisi.backend.push.controller;

import com.okulservisi.backend.auth.security.AuthenticatedUser;
import com.okulservisi.backend.push.api.PushApiPaths;
import com.okulservisi.backend.push.dto.request.NotificationPreferenceUpdateRequest;
import com.okulservisi.backend.push.dto.response.NotificationPreferenceResponse;
import com.okulservisi.backend.push.service.NotificationPreferenceService;
import com.okulservisi.backend.security.annotation.AnyRole;
import jakarta.validation.Valid;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** docs/API.md §29 — kendi anlık bildirim tercihleri (tüm roller). */
@RestController
@RequestMapping(PushApiPaths.PREFERENCES_BASE)
@RequiredArgsConstructor
public class NotificationPreferenceController {

    private final NotificationPreferenceService preferenceService;

    @GetMapping
    @AnyRole
    public List<NotificationPreferenceResponse> list(@AuthenticationPrincipal AuthenticatedUser principal) {
        return preferenceService.list(principal.getUserId());
    }

    @PutMapping
    @AnyRole
    public List<NotificationPreferenceResponse> update(@Valid @RequestBody NotificationPreferenceUpdateRequest request,
            @AuthenticationPrincipal AuthenticatedUser principal) {
        return preferenceService.update(principal.getUserId(), request);
    }
}
