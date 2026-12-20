import { createDomainProxy } from "@/lib/auth/proxyHandler";

// Allowlist: sadece backend /api/push/** (config, subscriptions) — docs/API.md §29.
export const { GET, POST, DELETE } = createDomainProxy("/api/push");
