import { createDomainProxy } from "@/lib/auth/proxyHandler";

// Allowlist: sadece backend /api/service-plans/** (servis planı, aylık takvim, üretim) — docs/API.md §33.
export const { GET, POST, PATCH, PUT, DELETE } = createDomainProxy("/api/service-plans");
