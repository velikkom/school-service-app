"use client";

import { createContext, useCallback, useContext, useEffect, useMemo, useRef } from "react";
import { usePathname, useRouter } from "next/navigation";
import { useQuery, useQueryClient } from "@tanstack/react-query";
import { authService } from "@/features/auth/service/authService";
import { authKeys } from "@/features/auth/hooks/keys";
import { unsubscribeThisDevice } from "@/features/push/lib/pushDevice";
import { pushService } from "@/features/push/service/pushService";
import { clearUserFieldQueues, countUserPendingFieldItems, pendingLogoutWarning } from "@/features/trips/lib/userQueues";
import { confirmAction } from "@/components/feedback/feedback";
import { UNAUTHORIZED_EVENT } from "@/lib/http/client";

const AuthContext = createContext(null);

const PUBLIC_PREFIXES = ["/login", "/kayit-talebi", "/e-posta-dogrula", "/sifremi-unuttum", "/sifre-sifirla"];
// "/" oturumsuzken herkese açık veli landing sayfasıdır (oturum varsa sunucu /dashboard'a yönlendirir).
const isPublicPath = (p) => p === "/" || PUBLIC_PREFIXES.some((x) => p === x || p.startsWith(`${x}/`));

/**
 * Oturumdaki kullanıcıyı (GET /api/auth/me) paylaşır. Kullanıcı kimliği değiştiğinde (çıkış, başka
 * hesapla giriş) önceki hesabın sorgu önbelleği tamamen temizlenir. Yalnızca UX içindir.
 */
export default function AuthProvider({ children }) {
  const queryClient = useQueryClient();
  const router = useRouter();
  const pathname = usePathname();
  const onPublic = isPublicPath(pathname || "");

  const meQuery = useQuery({
    queryKey: authKeys.me(),
    queryFn: authService.me,
    enabled: !onPublic,
    retry: false,
    staleTime: 5 * 60_000,
  });

  const user = meQuery.data ?? null;
  const lastUserId = useRef(null);
  // Çıkış sırasında temizlenen önbelleğin tetiklediği 401'ler "oturum doldu" yönlendirmesine dönüşmesin.
  const loggingOut = useRef(false);

  useEffect(() => {
    const id = user?.id ?? null;
    if (lastUserId.current !== null && id !== null && id !== lastUserId.current) {
      // Farklı hesaba geçildi: önceki hesabın verileri görünmesin.
      queryClient.removeQueries({ predicate: (q) => q.queryKey[0] !== "auth" });
    }
    if (id !== null) lastUserId.current = id;
  }, [user?.id, queryClient]);

  const resetSession = useCallback(() => {
    lastUserId.current = null;
    queryClient.cancelQueries();
    queryClient.clear();
  }, [queryClient]);

  useEffect(() => {
    function onUnauthorized() {
      if (loggingOut.current || isPublicPath(window.location.pathname)) return;
      resetSession();
      const from = `${window.location.pathname}${window.location.search}`;
      const target = `/login?from=${encodeURIComponent(from)}&expired=1`;
      router.replace(target);
      // Sprint 3 düzeltmesi: oturum ilk sayfa yüklemesinde düşerse (ör. refresh token iptal edilmiş, access
      // çerezi dolmuş) istemci yönlendirmesi uygulanmayabiliyor ve ekran "Oturum bilgisi yükleniyor"da
      // kalıyordu. Kısa süre sonra hâlâ korumalı sayfadaysak tam sayfa yönlendirme yapılır.
      setTimeout(() => {
        if (!isPublicPath(window.location.pathname)) window.location.replace(target);
      }, 1500);
    }
    window.addEventListener(UNAUTHORIZED_EVENT, onUnauthorized);
    return () => window.removeEventListener(UNAUTHORIZED_EVENT, onUnauthorized);
  }, [router, resetSession]);

  // Çıkış yapan kullanıcı varsayılan olarak herkese açık landing sayfasına (/) döner. Yeniden giriş gerektiren
  // akışlar (ör. şifre değişikliği) { to: "/login" } verir. onClick olayı argüman olarak gelirse yok sayılır.
  //
  // Sprint 13 F1: açık çıkışta kullanıcının cihazdaki bekleyen yoklama/konum kuyrukları silinir; bekleyen kayıt
  // varsa önce onay istenir (Vazgeç → çıkış yapılmaz, false döner). { keepFieldQueues: true } (oturumun zaten
  // kapandığı zorunlu çıkış, ör. şifre değişikliği) onay sormaz ve kuyrukları korur (aynı kullanıcı girince gider).
  const logout = useCallback(async (options) => {
    const to = typeof options?.to === "string" ? options.to : "/";
    const keepFieldQueues = options?.keepFieldQueues === true;
    const uid = lastUserId.current;
    if (!keepFieldQueues) {
      const warning = pendingLogoutWarning(countUserPendingFieldItems(uid));
      if (warning && !(await confirmAction(warning))) return false;
    }
    loggingOut.current = true;
    // Hedef sayfa yüklenene kadar gelen 401'ler yok sayılır; sonra bayrak kalkar (aynı sekmede yeniden giriş).
    setTimeout(() => {
      loggingOut.current = false;
    }, 10_000);
    // Paylaşılan cihazda bir sonraki hesap öncekinin anlık bildirimlerini almasın (Sprint 9; hata fırlatmaz).
    await unsubscribeThisDevice({ deleteOnServer: pushService.unsubscribe });
    // Paylaşılan telefonda bir sonraki hesap öncekinin bekleyen yoklama/konum kayıtlarını göndermesin
    // (Sprint 13 F1). Yalnız açık çıkışta; oturum kendiliğinden düşerse kuyruk korunur.
    if (!keepFieldQueues) clearUserFieldQueues(uid);
    try {
      await authService.logout();
    } catch {
      // Çerezler BFF'te her durumda temizlenir.
    }
    resetSession();
    router.replace(to);
    router.refresh();
    return true;
  }, [resetSession, router]);

  const value = useMemo(
    () => ({
      user,
      role: user?.role ?? null,
      isLoading: meQuery.isLoading,
      isError: meQuery.isError,
      error: meQuery.error,
      refetch: meQuery.refetch,
      logout,
      resetSession,
    }),
    [user, meQuery.isLoading, meQuery.isError, meQuery.error, meQuery.refetch, logout, resetSession]
  );

  return <AuthContext.Provider value={value}>{children}</AuthContext.Provider>;
}

export function useAuth() {
  const ctx = useContext(AuthContext);
  if (!ctx) throw new Error("useAuth, AuthProvider içinde kullanılmalıdır.");
  return ctx;
}
