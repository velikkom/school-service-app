import { createDomainProxy } from "@/lib/auth/proxyHandler";

// Allowlist: sadece backend /api/notification-preferences — docs/API.md §29.
export const { GET, PUT } = createDomainProxy("/api/notification-preferences");
