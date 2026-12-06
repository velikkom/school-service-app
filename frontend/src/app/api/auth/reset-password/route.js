import { callBackend, passthrough } from "@/lib/auth/proxyHandler";
import { rejectUntrustedPublicPost } from "@/lib/auth/publicPostGuard";
import { badGateway } from "@/lib/auth/serverApiError";

/**
 * POST /api/auth/reset-password — docs/API.md §1. Public; oturum öncesi CSRF koruması: lib/auth/publicPostGuard.js (O-1).
 * Body: { "token": "...", "newPassword": "..." }
 * Ham fetch + response passthrough, lib/proxyHandler.js'teki callBackend/passthrough'a delege edilir.
 */
export async function POST(request) {
  const path = "/api/auth/reset-password";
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
