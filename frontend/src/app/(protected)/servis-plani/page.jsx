"use client";

import { useAuth } from "@/providers/AuthProvider";
import RoleRedirect from "@/components/layout/RoleRedirect";
import ServicePlanScreen from "@/features/service-plan/components/ServicePlanScreen";

/** Servis planı ve aylık takvim — yalnız ADMIN (docs/API.md §33). */
export default function Page() {
  const { role } = useAuth();
  if (role === "ADMIN") return <ServicePlanScreen />;
  return <RoleRedirect />;
}
