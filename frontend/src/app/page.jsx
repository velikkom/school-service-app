import { redirect } from "next/navigation";
import { cookies } from "next/headers";
import { COOKIE_ACCESS_TOKEN, COOKIE_CSRF_TOKEN } from "@/lib/auth/cookieNames";
import LandingPage from "@/features/landing/components/LandingPage";

export const metadata = {
  title: { absolute: "ServisFlow · Veliler için" },
  description: "Çocuğunuzun servise biniş ve iniş kayıtlarını ServisFlow veli panelinizden görün.",
};

/**
 * Kök: oturum varsa rolün ana ekranına (/dashboard yönlendirir), yoksa herkese açık veli landing sayfası.
 * Sprint 3 düzeltmesi: access çerezi (15 dk) dolmuş ama oturum sürüyorsa (ssp_csrf refresh çereziyle aynı ömrü
 * paylaşır, bkz. proxy.js) kullanıcı da ana ekrana gider; ilk GET /api/auth/me BFF'te oturumu yeniler. Oturum
 * gerçekten bittiyse istemci girişe yönlendirir.
 */
export default async function RootPage() {
  const store = await cookies();
  const hasSession = Boolean(store.get(COOKIE_ACCESS_TOKEN)?.value || store.get(COOKIE_CSRF_TOKEN)?.value);
  if (hasSession) redirect("/dashboard");
  return <LandingPage />;
}
