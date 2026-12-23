import { describe, it, expect } from "vitest";
import { ROLES, canAccessPath } from "@/lib/rbac/access";
import { findActiveItem, getMenuItems } from "@/lib/rbac/menus";

describe("/servis-plani erişimi (API §33: yalnız ADMIN)", () => {
  it("doğrudan URL yalnız ADMIN'e açık (alt yollar dahil)", () => {
    for (const role of ROLES) {
      const expected = role === "ADMIN";
      expect(canAccessPath(role, "/servis-plani")).toBe(expected);
      expect(canAccessPath(role, "/servis-plani/takvim")).toBe(expected);
    }
    expect(canAccessPath(null, "/servis-plani")).toBe(false);
    // Önek benzerliği başka yolu etkilemez.
    expect(canAccessPath("DRIVER", "/seferler")).toBe(true);
  });

  it("menü öğesi yalnız ADMIN menüsünde", () => {
    for (const role of ROLES) {
      const has = getMenuItems(role).some((i) => i.href === "/servis-plani");
      expect(has).toBe(role === "ADMIN");
    }
    expect(findActiveItem("ADMIN", "/servis-plani")?.key).toBe("servis-plani");
  });
});
