// @ts-check
// 2026-12-14 — Atama panosu: öğrenciler mahalleye göre gruplu; mahalle topluca seçilip güzergâha atanır,
// sabah/akşam ayrı yönetilir, tek öğrenci karta sürüklenerek atanır, ev durağı güzergâh sayfasında görünür.
const path = require("node:path");
const { test, expect } = require("@playwright/test");
const { login, loadSeed, bff } = require("./support/helpers");

const { choose, expectToast, shortTag } = require("./support/ui");

test("atama panosu: mahalle toplu seçimi, sabah/akşam ayrı, sürükle-bırak ve ev durağı", async ({ page }) => {
  const seed = loadSeed();
  const tag = shortTag();
  await page.setViewportSize({ width: 1440, height: 900 });
  await login(page, seed.users.admin);

  const mk = async (name, neighborhood, addressLine) => {
    const r = await bff(page, "POST", "/students", {
      fullName: `${name} ${tag}`,
      birthDate: "2016-03-01",
      city: "Adana",
      district: "Seyhan",
      neighborhood,
      addressLine,
    });
    expect(r.status).toBe(200);
    return r.body;
  };
  await mk("Pano Ayşe", `Pınar ${tag} Mah.`, "12. Sk. No:4");
  await mk("Pano Ali", `Pınar ${tag} Mah.`, "12. Sk. No:4");
  await mk("Pano Can", `Gürselpaşa ${tag} Mah.`, "3. Sk. No:9");
  const morning = (await bff(page, "POST", "/routes", { name: `Pano Sabah ${tag}`, direction: "MORNING" })).body;
  const evening = (await bff(page, "POST", "/routes", { name: `Pano Akşam ${tag}`, direction: "AFTERNOON" })).body;

  await page.goto("/atamalar");
  await page.getByLabel("Öğrenci ara").fill(tag);
  await expect(page.getByText(`Seyhan / Pınar ${tag} Mah.`)).toBeVisible();
  await expect(page.getByText(`Pano Can ${tag}`)).toBeVisible();

  // Pınar mahallesindeki iki çocuk topluca seçilip sabah güzergâhına atanır.
  const pinarHead = page.locator("tr", { hasText: `Seyhan / Pınar ${tag} Mah.` });
  await pinarHead.getByRole("button", { name: "Mahalledekileri seç" }).click();
  await expect(page.getByText("2 öğrenci seçili")).toBeVisible();
  await choose(page, "board-target", morning.name);
  await page.getByRole("button", { name: "Seçilenleri ata" }).click();
  await expectToast(page, "2 öğrenci atandı");
  await expect(page.locator("tr", { hasText: `Pano Ayşe ${tag}` }).getByText(morning.name)).toBeVisible();
  await expect(page.locator("tr", { hasText: `Pano Can ${tag}` }).getByText("Servisi yok")).toBeVisible();

  // Akşam ayrı yönetilir: sabah ataması akşamda görünmez; Can sürüklenip akşam güzergâhına bırakılır.
  await page.getByRole("button", { name: "Dağıtım (okul → ev)" }).click();
  await page.getByLabel("Öğrenci ara").fill(tag);
  await expect(page.locator("tr", { hasText: `Pano Ayşe ${tag}` }).getByText("Servisi yok")).toBeVisible();
  const handle = page.locator("tr", { hasText: `Pano Can ${tag}` }).locator("[draggable=true]");
  await handle.dragTo(page.getByRole("button", { name: new RegExp(`^${evening.name}`) }));
  await expectToast(page, "1 öğrenci atandı");
  await expect(page.locator("tr", { hasText: `Pano Can ${tag}` }).getByText(evening.name)).toBeVisible();
  await page.screenshot({ path: path.join(__dirname, "..", "test-results", "assignment-board.png"), fullPage: true });

  // Kalıcılık: yenilemeden sonra sunucudan okunur.
  await page.reload();
  await page.getByLabel("Öğrenci ara").fill(tag);
  await expect(page.locator("tr", { hasText: `Pano Ali ${tag}` }).getByText(morning.name)).toBeVisible();

  // Güzergâh sayfası: kardeşler tek ev durağında.
  await page.goto(`/guzergahlar/${morning.id}`);
  await expect(page.getByText(`Pano Ali ${tag}, Pano Ayşe ${tag}`).first()).toBeVisible();
  await page.screenshot({ path: path.join(__dirname, "..", "test-results", "route-home-stops.png"), fullPage: true });
});
