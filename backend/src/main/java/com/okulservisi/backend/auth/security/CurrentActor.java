package com.okulservisi.backend.auth.security;

import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;

/** Denetim kaydı (D-8) için isteği yapan kullanıcının id'si; kimlik doğrulanmamış/sistem işlemi için null. */
public final class CurrentActor {

    private CurrentActor() {
    }

    public static Long userIdOrNull() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth != null && auth.getPrincipal() instanceof AuthenticatedUser user) {
            return user.getUserId();
        }
        return null;
    }
}
