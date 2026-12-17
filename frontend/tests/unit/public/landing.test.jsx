import { describe, expect, it, vi } from "vitest";
import { render, screen, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { QueryClient, QueryClientProvider } from "@tanstack/react-query";

let pathname = "/";
const replace = vi.fn();
vi.mock("next/navigation", () => ({
  useRouter: () => ({ push: vi.fn(), replace, refresh: vi.fn() }),
  usePathname: () => pathname,
  useSearchParams: () => new URLSearchParams(),
}));
const me = vi.fn(async () => {
  throw new Error("401");
});
vi.mock("@/features/auth/service/authService", () => ({
  authService: { me: (...a) => me(...a), logout: vi.fn(async () => {}) },
}));

import LandingPage from "@/features/landing/components/LandingPage";
import AuthProvider, { useAuth } from "@/providers/AuthProvider";

describe("veli landing sayfası (/)", () => {
  it("giriş, kayıt talebi ve şifremi unuttum bağlantıları uygulamanın gerçek sayfalarına gider", () => {
    render(<LandingPage />);
    expect(screen.getByRole("heading", { level: 1, name: /servis yolculuğundan haberdar olun/ })).toBeInTheDocument();
    const logins = screen.getAllByRole("link", { name: /^Giriş$/ });
    expect(logins.length).toBeGreaterThanOrEqual(3);
    for (const link of logins) expect(link).toHaveAttribute("href", "/login");
    // Her Giriş düğmesinin yanında Kayıt ol: üst menü, ilk ekran ve kapanış bölümü (+ dar ekran menüsü).
    const registers = screen.getAllByRole("link", { name: "Kayıt ol" });
    expect(registers.length).toBeGreaterThanOrEqual(3);
    for (const link of registers) expect(link).toHaveAttribute("href", "/kayit-talebi");
    expect(within(screen.getByRole("banner")).getByRole("link", { name: "Giriş" })).toHaveAttribute("href", "/login");
    for (const link of screen.getAllByRole("link", { name: "Kayıt talebi bırakın" })) {
      expect(link).toHaveAttribute("href", "/kayit-talebi");
    }
    expect(screen.getByRole("link", { name: "Şifremi unuttum" })).toHaveAttribute("href", "/sifremi-unuttum");
    expect(screen.getByRole("link", { name: /Ekip girişi/ })).toHaveAttribute("href", "/login");
  });

  it("önizlemeler örnek olarak etiketlidir ve tutar göstermez", () => {
    render(<LandingPage />);
    expect(screen.getByText("Örnek servis kaydı")).toBeInTheDocument();
    expect(screen.getByText("Örnek konum görünümü")).toBeInTheDocument();
    expect(screen.queryByText(/\d+[.,]?\d*\s?TL/)).not.toBeInTheDocument();
  });

  it("kayıt talebi adımları şifreyi doğrulama bağlantısında belirler (talep formunda şifre yok)", () => {
    render(<LandingPage />);
    const steps = screen.getByRole("heading", { name: "Kayıt talebi bırakın." }).closest(".signup__card");
    expect(within(steps).getByText(/adınızı, soyadınızı ve e-posta adresinizi yazın/)).toBeInTheDocument();
    expect(within(steps).getByText(/şifrenizi orada belirleyin/)).toBeInTheDocument();
  });

  it("iletişim bilgisi girilmemişse sahte/yer tutucu iletişim alanı göstermez", () => {
    render(<LandingPage />);
    expect(screen.queryByText("Telefon")).not.toBeInTheDocument();
    expect(screen.getByText(/servis firmanızla iletişime geçin/)).toBeInTheDocument();
  });

  it("mobil menü düğmesi aç/kapat durumunu bildirir, Esc ile kapanır", async () => {
    const user = userEvent.setup();
    render(<LandingPage />);
    const toggle = screen.getByRole("button", { name: "Menü" });
    expect(toggle).toHaveAttribute("aria-expanded", "false");
    await user.click(toggle);
    expect(toggle).toHaveAttribute("aria-expanded", "true");
    await user.keyboard("{Escape}");
    expect(toggle).toHaveAttribute("aria-expanded", "false");
    expect(toggle).toHaveFocus();
  });
});

describe("AuthProvider", () => {
  const renderAt = (path) => {
    pathname = path;
    const qc = new QueryClient({ defaultOptions: { queries: { retry: false } } });
    render(
      <QueryClientProvider client={qc}>
        <AuthProvider>
          <span>içerik</span>
        </AuthProvider>
      </QueryClientProvider>,
    );
  };

  it("landing (/) herkese açıktır: oturum sorgusu yapılmaz, 401 girişe yönlendirmez", () => {
    me.mockClear();
    renderAt("/");
    expect(screen.getByText("içerik")).toBeInTheDocument();
    expect(me).not.toHaveBeenCalled();
  });

  it("çıkış yapan kullanıcı landing sayfasına (/) döner; şifre değişikliği gibi akışlar /login seçebilir", async () => {
    const user = userEvent.setup();
    function Buttons() {
      const { logout } = useAuth();
      return (
        <>
          <button type="button" onClick={logout}>Çıkış yap</button>
          <button type="button" onClick={() => logout({ to: "/login" })}>Yeniden giriş</button>
        </>
      );
    }
    pathname = "/profil";
    const qc = new QueryClient({ defaultOptions: { queries: { retry: false } } });
    render(
      <QueryClientProvider client={qc}>
        <AuthProvider>
          <Buttons />
        </AuthProvider>
      </QueryClientProvider>,
    );
    replace.mockClear();
    await user.click(screen.getByRole("button", { name: "Çıkış yap" }));
    expect(replace).toHaveBeenLastCalledWith("/");
    await user.click(screen.getByRole("button", { name: "Yeniden giriş" }));
    expect(replace).toHaveBeenLastCalledWith("/login");
  });
});
