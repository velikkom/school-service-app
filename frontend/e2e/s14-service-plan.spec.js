// @ts-check
// Sprint 14 — Servis planı (API §33): ADMIN seed'deki sabah güzergâhı için arayüzden kalıcı plan girer, aylık
// takvimde önümüzdeki günlerin hücrelerini görür, bir günün şoförünü hücre dialogundan değiştirir (plan aynı kalır)
// ve tatil ekleyince o günün sütunu "Tatil" olarak işaretlenir, sefer kaldırılır.
//
// İzolasyon: plan, bu teste özel araç + şoförle girilir (seed'in araç/şoförü sonraki spec'lerde sefer açarken
// çakışmasın). Bugün seed'in elle açılmış seferi olduğu için üretici bugünü atlar. Test sonunda plan silinir (bugün
// başladığı için kayıt silinir, üretilen seferler kaldırılır), elle değiştirilen gün iptal edilir ve tatil silinir.
const { test, expect } = require("@playwright/test");
const { login, loadSeed } = require("./support/helpers");
const { adminApi } = require("./support/e2eEnv");
const { expectToast, shortTag } = require("./support/ui");

test.describe.configure({ mode: "serial" });

/** "YYYY-MM-DD" + n gün (UTC aritmetiği; yalnız tarih). */
function addDays(iso, n) {
  const d = new Date(`${iso}T12:00:00Z`);
  d.setUTCDate(d.getUTCDate() + n);
  return d.toISOString().slice(0, 10);
}
const isWeekday = (iso) => {
  const wd = new Date(`${iso}T12:00:00Z`).getUTCDay();
  return wd !== 0 && wd !== 6;
};
/** Bugünden sonraki ilk `count` hafta içi gün. */
function nextWeekdays(today, count) {
  const out = [];
  for (let i = 1; out.length < count; i++) {
    const d = addDays(today, i);
    if (isWeekday(d)) out.push(d);
  }
  return out;
}

/** Etiketiyle bulunan PrimeReact Dropdown'dan (kapsam içinde) seçenek seçer; filtre kutusu varsa önce arar. */
async function chooseIn(page, scope, label, optionName, search) {
  const input = scope.getByLabel(label).first();
  const id = await input.getAttribute("id");
  await scope.locator(`.p-dropdown:has([id="${id}"])`).click();
  const panel = page.locator(".p-dropdown-panel");
  await expect(panel).toBeVisible();
  const filterBox = panel.locator("input.p-dropdown-filter");
  if (await filterBox.count()) await filterBox.fill(search);
  await panel.getByRole("option", { name: optionName }).first().click();
  await expect(panel).toHaveCount(0);
}

/** Takvim sekmesi açıldığında bu aydadır; verilen tarihin ayına ileri gider, gösterilen ayı döndürür. */
async function gotoMonth(page, shownMonth, iso) {
  const target = iso.slice(0, 7);
  const diff = (Number(target.slice(0, 4)) - Number(shownMonth.slice(0, 4))) * 12 + Number(target.slice(5, 7)) - Number(shownMonth.slice(5, 7));
  for (let i = 0; i < diff; i++) await page.getByRole("button", { name: "Sonraki ay" }).click();
  return diff > 0 ? target : shownMonth;
}

test("servis planı: plan oluştur, takvimde gör, bir günün şoförünü değiştir, tatil ekle", async ({ page }) => {
  const seed = loadSeed();
  const today = seed.today;
  const tag = shortTag();
  const api = await adminApi();
  const route = await api("GET", `/api/routes/${seed.ids.morningRoute}`);

  // ── Fixture: teste özel araç + iki şoför ──
  const n = Math.floor(Math.random() * 900) + 100;
  const vehicle = await api("POST", "/api/vehicles", { plate: `35 SP ${n}`, capacity: 16, model: "S14 Minibüs" });
  const mkDriver = async (label) => {
    const fullName = `S14 ${label} ${tag}`;
    const { user } = await api("POST", "/api/users", {
      fullName,
      email: `s14e2e.${label.toLowerCase()}.${tag.toLowerCase()}@example.test`,
      role: "DRIVER",
      password: `S14-Sofor-${tag}-Parola!`,
      phone: "05550000000",
    });
    await api("POST", `/api/users/${user.id}/role`, { role: "DRIVER", licenseNo: `S14${label}${tag}` });
    const drivers = await api("GET", "/api/drivers?size=100&sort=id,desc");
    return { ...drivers.content.find((d) => d.userId === user.id), fullName };
  };
  const driverA = await mkDriver("Asil");
  const driverB = await mkDriver("Yedek");

  const [editDay, holidayDay] = nextWeekdays(today, 2);
  const holidayName = `S14 Tatil ${tag}`;
  let planId = null;
  let holidayId = null;

  try {
    await page.setViewportSize({ width: 1600, height: 900 });
    await login(page, seed.users.admin);

    // ── Plan oluştur (Planlar sekmesi) ──
    await page.goto("/servis-plani?tab=planlar");
    await expect(page.getByRole("tab", { name: "Planlar" })).toHaveAttribute("aria-selected", "true");
    await page.getByRole("button", { name: "Yeni plan" }).first().click();
    const dialog = page.getByRole("dialog");
    await expect(dialog.getByText("Yeni servis planı", { exact: true })).toBeVisible();
    // Varsayılan Pzt–Cum.
    for (const day of ["Pazartesi", "Salı", "Çarşamba", "Perşembe", "Cuma"]) {
      await expect(dialog.getByRole("button", { name: day, exact: true })).toHaveAttribute("aria-pressed", "true");
    }
    await expect(dialog.getByRole("button", { name: "Cumartesi", exact: true })).toHaveAttribute("aria-pressed", "false");
    await chooseIn(page, dialog, /^Güzergâh/, new RegExp(route.name), route.name);
    await chooseIn(page, dialog, /^Araç/, new RegExp(vehicle.plate), vehicle.plate);
    await chooseIn(page, dialog, /^Şoför/, driverA.fullName, driverA.fullName);
    await dialog.locator('input[type="time"]').fill("06:40");
    await dialog.getByRole("button", { name: "Planı oluştur" }).click();
    await expectToast(page, "Plan oluşturuldu");
    await expect(page.getByRole("dialog")).toHaveCount(0);

    const plans = await api("GET", `/api/service-plans?routeId=${route.id}`);
    expect(plans).toHaveLength(1);
    planId = plans[0].id;
    expect(plans[0].weekdays).toEqual(["MONDAY", "TUESDAY", "WEDNESDAY", "THURSDAY", "FRIDAY"]);
    expect(plans[0].validFrom).toBe(today);
    const planRow = page.getByRole("row", { name: new RegExp(route.name) });
    await expect(planRow).toBeVisible();
    await expect(planRow.getByText("Pzt–Cum")).toBeVisible();

    // ── Aylık takvim: önümüzdeki hafta içi günlerinde plandan hücreler ──
    await page.getByRole("tab", { name: "Aylık takvim" }).click();
    await expect(page.getByRole("tab", { name: "Aylık takvim" })).toHaveAttribute("aria-selected", "true");
    let shown = await gotoMonth(page, today.slice(0, 7), editDay);
    const cell = (iso) => page.getByRole("button", { name: new RegExp(`^${route.name} · ${iso}:`) });
    await expect(cell(editDay)).toBeVisible({ timeout: 15_000 });
    await expect(cell(editDay)).toHaveAccessibleName(/Plandan oluşturuldu/);
    await expect(cell(editDay)).toHaveAccessibleName(new RegExp(`şoför ${driverA.fullName}`));

    // ── Tek gün: hücre dialogundan şoför değiştir ──
    await cell(editDay).click();
    const dayDialog = page.getByRole("dialog");
    await expect(dayDialog.getByText("Bu günün seferi", { exact: true })).toBeVisible();
    await expect(dayDialog.getByText("Plandan", { exact: true })).toBeVisible();
    await chooseIn(page, dayDialog, /^Şoför/, driverB.fullName, driverB.fullName);
    await dayDialog.getByRole("button", { name: "Bu günü kaydet" }).click();
    await expectToast(page, "Bu günün seferi güncellendi");
    await expect(cell(editDay)).toHaveAccessibleName(/Bu gün değiştirildi/);
    await expect(cell(editDay)).toHaveAccessibleName(new RegExp(`şoför ${driverB.fullName}`));
    // Plan aynı kaldı.
    expect((await api("GET", `/api/service-plans/${planId}`)).driverId).toBe(driverA.id);

    // ── Tatil ekle → takvimde o gün işaretli, sefer kaldırıldı ──
    shown = await gotoMonth(page, shown, holidayDay);
    await expect(cell(holidayDay)).toBeVisible();
    await page.getByRole("tab", { name: "Tatiller" }).click();
    await page.locator('input[type="date"]').first().fill(holidayDay);
    await page.getByPlaceholder(/Yılbaşı, Yarıyıl/).fill(holidayName);
    await page.getByRole("button", { name: "Tatil ekle" }).click();
    await expectToast(page, "1 tatil günü eklendi");
    await expect(page.getByRole("cell", { name: holidayName, exact: true })).toBeVisible();
    const holidays = await api("GET", `/api/service-holidays?year=${holidayDay.slice(0, 4)}`);
    holidayId = holidays.find((h) => h.date === holidayDay)?.id ?? null;
    expect(holidayId).not.toBeNull();

    await page.getByRole("tab", { name: "Aylık takvim" }).click();
    shown = await gotoMonth(page, today.slice(0, 7), holidayDay);
    await expect(page.locator(`th[title="Tatil: ${holidayName}"]`)).toBeVisible();
    await expect(page.locator(`th[title="Tatil: ${holidayName}"]`)).toContainText("Tatil");
    await expect(cell(holidayDay)).toHaveCount(0);
    if (editDay.slice(0, 7) === shown) await expect(cell(editDay)).toBeVisible();
  } finally {
    // Temizlik: sonraki spec'ler seed güzergâhında sefer açıyor.
    if (planId != null) await api("DELETE", `/api/service-plans/${planId}`).catch(() => {});
    // Plan silinince elle değiştirilen gün plansız sefer olarak kalır; teste özel araçla açılmış tüm planlı seferler iptal.
    const trips = await api("GET", `/api/trips?vehicleId=${vehicle.id}&status=PLANNED&size=100`).catch(() => ({ content: [] }));
    for (const t of trips.content ?? []) {
      await api("POST", `/api/trips/${t.id}/cancel`, { reason: "S14 E2E temizlik" }).catch(() => {});
    }
    if (holidayId != null) await api("DELETE", `/api/service-holidays/${holidayId}`).catch(() => {});
  }
});
