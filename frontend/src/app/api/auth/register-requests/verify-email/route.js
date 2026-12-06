import { callBackend, passthrough } from "@/lib/auth/proxyHandler";
import { rejectUntrustedPublicPost } from "@/lib/auth/publicPostGuard";
import { badGateway } from "@/lib/auth/serverApiError";

/**
 * POST /api/auth/register-requests/verify-email — docs/API.md §1. Public; oturum öncesi CSRF koruması: lib/auth/publicPostGuard.js (O-1).
 * Body: { "token", "password", "passwordConfirm" } (Y-1: şifre e-posta sahipliği kanıtlanınca belirlenir).
 * Token tek kullanımlık/süreli — backend yanıtı olduğu gibi iletilir.
 */
export async function POST(request) {
  const path = "/api/auth/register-requests/verify-email";
  const rejected = rejectUntrustedPublicPost(request, path);
  if (rejected) return rejected;
  const body = await request.text();

  let backendRes;
  try {
    backendRes = await callBackend(path, { method: "POST", body, request });
  } catch {
    return badGateway(path);
  }

  return await passthrough(backendRes);
}
