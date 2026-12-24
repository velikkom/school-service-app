// @ts-check
// Sprint 11 — Yönetici raporları (API §31): ADMIN her sekmeyi açar (Günlük özet, Devam, Dakiklik, Doluluk,
// Aylık özet), sekme adresi `?tab=` ile korunur; "Excel'e aktar" CSV indirir (BOM + Türkçe başlık + `;`).
const fs = require("node:fs");
const { test, expect } = require("@playwright/test");
const { login, loadSeed } = require("./support/helpers");

const TABS = [
  { name: "Günlük özet", key: "ozet", heading: "Günlük operasyon özeti" },
  { name: "Devam", key: "devam", heading: "Öğrenci devamı" },
  { name: "Dakiklik", key: "dakiklik", heading: "Dakiklik özeti" },
  { name: "Doluluk", key: "doluluk", heading: "Araç doluluğu" },
  { name: "Aylık özet", key: "aylik", heading: "Operasyon" },
];

test("raporlar: ADMIN tüm sekmeleri açar ve devam raporunu CSV olarak indirir", async ({ page }) => {
  const seed = loadSeed();
  await login(page, seed.users.admin);
  await page.goto("/raporlar");

  for (const t of TABS) {
    await page.getByRole("tab", { name: t.name }).click();
    await expect(page).toHaveURL(new RegExp(`[?&]tab=${t.key}`));
    await expect(page.getByRole("tab", { name: t.name })).toHaveAttribute("aria-selected", "true");
    await expect(page.getByText(t.heading, { exact: true }).first()).toBeVisible();
    // Sorgu bitmiş olmalı: ne yükleniyor iskeleti ne de hata kartı.
    await expect(page.getByRole("tabpanel").getByText(/beklenmeyen bir hata/i)).toHaveCount(0);
  }

  // Adres doğrudan açılınca sekme korunur.
  await page.goto("/raporlar?tab=devam");
  await expect(page.getByRole("tab", { name: "Devam" })).toHaveAttribute("aria-selected", "true");

  // Geçersiz aralık: uyarı görünür, dışa aktarma kapalı.
  const from = page.locator("#rep-range-from");
  const to = page.locator("#rep-range-to");
  const originalFrom = await from.inputValue();
  await from.fill("2099-01-01");
  await expect(page.locator("#icerik").getByRole("alert")).toContainText("Başlangıç tarihi bitişten sonra olamaz.");
  await expect(page.getByRole("button", { name: "Excel'e aktar" })).toBeDisabled();
  await from.fill(originalFrom);
  await expect(page.locator("#icerik").getByRole("alert")).toHaveCount(0);

  // CSV indirme.
  const toValue = await to.inputValue();
  const [download] = await Promise.all([
    page.waitForEvent("download"),
    page.getByRole("button", { name: "Excel'e aktar" }).click(),
  ]);
  // Toast kısa ömürlü: dosya okunmadan önce kontrol edilir.
  await expect(page.locator(".p-toast").getByText("Dosya indirildi").first()).toBeVisible();
  expect(download.suggestedFilename()).toBe(`rapor-devam-${originalFrom}_${toValue}.csv`);
  const file = await download.path();
  expect(file).toBeTruthy();
  const bytes = fs.readFileSync(/** @type {string} */ (file));
  expect([...bytes.subarray(0, 3)]).toEqual([0xef, 0xbb, 0xbf]);
  const text = bytes.subarray(3).toString("utf8");
  expect(text.split("\r\n")[0]).toBe("Öğrenci ID;Ad Soyad;Okul;Güzergâhlar;Sefer;Bindi;Gelmedi;Kayıt yok;Devamsızlık oranı");
});
