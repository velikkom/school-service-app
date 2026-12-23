// @ts-check
// Sprint 12 — Ödeme hatırlatmaları ve borçlu listesi (API §32): ADMIN Ayarlar'da son ödeme gününü belirler,
// /odemeler "Borçlu veliler" sekmesinde kendi borçlu öğrencisini gecikme günüyle görür, ona elle hatırlatma
// gönderir (aynı gün ikinci kez atlanır) ve listeyi CSV olarak indirir. Kurum ayarı paylaşılan tek satır olduğu
// için test sonunda eski değerlere döner.
//
// İzolasyon: öğrencinin sözleşmesi 2020-01 ile sınırlı ve tahakkuk yalnız "2020-01" dönemi için çalıştırılır;
// seed'deki diğer sözleşmeler bu dönemi kapsamadığından başka öğrencilere borç yazılmaz.
const fs = require("node:fs");
const { test, expect } = require("@playwright/test");
const { login, loadSeed } = require("./support/helpers");
const { adminApi } = require("./support/e2eEnv");
const { expectToast, acceptConfirm, shortTag } = require("./support/ui");

test.describe.configure({ mode: "serial" });

test("ödeme hatırlatmaları: son ödeme günü, borçlu veliler, elle hatırlatma ve CSV", async ({ page }) => {
  const seed = loadSeed();
  const tag = shortTag();
  const api = await adminApi();
  const original = await api("GET", "/api/settings");

  try {
    // ── Fixture: 2020-01 dönemi borçlu öğrenci + velisi ──
    const student = await api("POST", "/api/students", { fullName: `S12 Borçlu ${tag}`, birthDate: "2015-03-01", grade: "3" });
    await api("POST", "/api/contracts", { studentId: student.id, monthlyFee: "1250.00", startDate: "2020-01-01", endDate: "2020-01-31" });
    await api("POST", "/api/billing/run", { period: "2020-01" });
    const { user: parentUser } = await api("POST", "/api/users", {
      fullName: `S12 Veli ${tag}`,
      email: `s12e2e.parent.${tag.toLowerCase()}@example.test`,
      role: "PARENT",
      password: "S12-Veli-Parola-123!",
      phone: "05321234567",
    });
    // Seed ile aynı: rol ataması veli kaydını (telefon kullanıcıdan) oluşturur.
    const parent = await api("POST", `/api/users/${parentUser.id}/role`, { role: "PARENT" })
      .then(() => api("GET", "/api/parents?size=100&sort=id,desc"))
      .then((pg) => pg.content.find((x) => x.userId === parentUser.id));
    await api("POST", "/api/parent-student-links", { parentId: parent.id, studentId: student.id, relationType: "MOTHER" });

    // Ayar başlangıçta kapalı olsun (uyarı + bağlantı görünür).
    await api("PATCH", "/api/settings", { paymentDueDay: 0, reminderDaysBefore: 3 });

    await login(page, seed.users.admin);
    await page.goto("/odemeler?tab=borclular");
    await expect(page.getByRole("tab", { name: "Borçlu veliler" })).toHaveAttribute("aria-selected", "true");
    await expect(page.getByText("Son ödeme günü ayarlanmadığı için gecikme hesaplanmıyor")).toBeVisible();

    // ── Ayarlar: son ödeme günü 5 ──
    await page.getByRole("link", { name: "Ayarlara git" }).click();
    await expect(page).toHaveURL(/\/ayarlar/);
    const form = page.getByRole("form", { name: "Ödeme hatırlatmaları" });
    await form.getByLabel(/Son ödeme günü/).fill("5");
    await form.getByLabel(/Kaç gün önce/).fill("2");
    await form.getByRole("button", { name: "Kaydet" }).click();
    await expectToast(page, "Ödeme hatırlatma ayarları kaydedildi");
    await expect(form.getByText("Otomatik hatırlatmalar açık")).toBeVisible();

    // ── Borçlu veliler ──
    await page.goto("/odemeler");
    await page.getByRole("tab", { name: "Borçlu veliler" }).click();
    await expect(page).toHaveURL(/[?&]tab=borclular/);
    await page.getByLabel("Ara", { exact: true }).fill(`S12 Borçlu ${tag}`);
    const row = page.getByRole("row", { name: new RegExp(`S12 Borçlu ${tag}`) });
    await expect(row).toBeVisible({ timeout: 15_000 });
    await expect(row.getByText(/1\.250,00\s*TL/).first()).toBeVisible();
    await expect(row.getByText(/\d+ gün/).first()).toBeVisible();
    await expect(row.getByText(`S12 Veli ${tag}`)).toBeVisible();
    await expect(row.getByText("Gönderilmedi")).toBeVisible();
    await expect(page.getByText("Her ayın 5. günü")).toBeVisible();

    // ── Elle hatırlatma (satır) → ikinci kez aynı gün atlanır ──
    await row.getByRole("button", { name: /hatırlatma gönder/ }).click();
    await expectToast(page, "Hatırlatma gönderildi");
    await expect(row.getByText("Gönderilmedi")).toHaveCount(0);
    await row.getByRole("button", { name: /hatırlatma gönder/ }).click();
    await expectToast(page, "bugün zaten hatırlatıldı");

    // Toplu seçim onay ister.
    await row.locator("input[type=checkbox]").check();
    await page.getByRole("button", { name: "Seçilenlere hatırlat (1)" }).click();
    await acceptConfirm(page, "Hatırlatma gönder");
    await expectToast(page, "Hatırlatma gönderilmedi");

    // ── CSV ──
    const [download] = await Promise.all([page.waitForEvent("download"), page.getByRole("button", { name: "Excel'e aktar" }).click()]);
    expect(download.suggestedFilename()).toMatch(/^borclu-veliler-\d{4}-\d{2}-\d{2}\.csv$/);
    const bytes = fs.readFileSync(/** @type {string} */ (await download.path()));
    expect([...bytes.subarray(0, 3)]).toEqual([0xef, 0xbb, 0xbf]);
    const lines = bytes.subarray(3).toString("utf8").split("\r\n");
    expect(lines[0]).toBe("Öğrenci ID;Öğrenci;Okul;Veliler;Telefon;Bakiye;Geciken tutar;Ödenmemiş dönemler;En eski dönem;Gecikme (gün);Son hatırlatma");
    const line = lines.find((l) => l.startsWith(`${student.id};`));
    expect(line).toBeTruthy();
    expect(line).toContain("0532 123 45 67");
    expect(line).toContain(";1250,00;1250,00;2020-01;2020-01;");
    await expect(page.locator(".p-toast").getByText("Dosya indirildi").first()).toBeVisible();
  } finally {
    await api("PATCH", "/api/settings", {
      paymentDueDay: original.paymentDueDay ?? 0,
      reminderDaysBefore: original.reminderDaysBefore ?? 3,
    });
  }
});
