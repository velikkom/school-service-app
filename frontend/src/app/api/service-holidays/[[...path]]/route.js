import { createDomainProxy } from "@/lib/auth/proxyHandler";

// Allowlist: sadece backend /api/service-holidays/** (tatil takvimi) — docs/API.md §33.
export const { GET, POST, PATCH, PUT, DELETE } = createDomainProxy("/api/service-holidays");
