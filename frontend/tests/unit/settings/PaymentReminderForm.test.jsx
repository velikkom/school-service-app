import "@testing-library/jest-dom/vitest";
import { beforeAll, beforeEach, describe, expect, it, vi } from "vitest";
import { fireEvent, screen, waitFor, within } from "@testing-library/react";
import { installMatchMedia, renderWithClient, apiError } from "../management/testUtils";

vi.mock("next/navigation", () => ({
  useRouter: () => ({ push: vi.fn(), replace: vi.fn() }),
  usePathname: () => "/ayarlar",
  useSearchParams: () => new URLSearchParams(),
}));
vi.mock("@/features/settings/service/settingsService", () => ({ settingsService: { get: vi.fn(), update: vi.fn() } }));
vi.mock("@/components/feedback/feedback", () => ({
  FeedbackHost: () => null,
  toastSuccess: vi.fn(),
  toastError: vi.fn(),
  toastInfo: vi.fn(),
  confirmAction: vi.fn(),
}));

import { settingsService } from "@/features/settings/service/settingsService";
import { toastError, toastInfo, toastSuccess } from "@/components/feedback/feedback";
import SettingsScreen from "@/features/settings/components/SettingsScreen";

const SETTINGS = {
  id: 1,
  name: "ServisFlow Taşımacılık",
  address: "İzmir",
  phone: "02321234567",
  reportHeaderNote: null,
  defaultMonthlyFee: "1500.00",
  paymentDueDay: 10,
  reminderDaysBefore: 3,
};

beforeAll(() => installMatchMedia(false));
beforeEach(() => {
  vi.clearAllMocks();
  settingsService.get.mockResolvedValue(SETTINGS);
});

async function openForm() {
  renderWithClient(<SettingsScreen />);
  const form = await screen.findByRole("form", { name: "Ödeme hatırlatmaları" });
  return {
    form: within(form),
    dueInput: within(form).getByLabelText(/Son ödeme günü \(ayın kaçı\)/),
    beforeInput: within(form).getByLabelText(/Kaç gün önce hatırlatılsın/),
    save: within(form).getByRole("button", { name: "Kaydet" }),
  };
}

describe("Ayarlar → Ödeme hatırlatmaları (§32)", () => {
  it("kart #odeme-hatirlatmalari kimliğiyle; mevcut ayar özeti ve değerler", async () => {
    const { form, dueInput, beforeInput, save } = await openForm();
    expect(document.getElementById("odeme-hatirlatmalari")).toBeInTheDocument();
    expect(form.getByText("Otomatik hatırlatmalar açık")).toBeInTheDocument();
    expect(form.getByText("Açık — her ayın 10'u son ödeme günü; hatırlatma son ödeme gününden 3 gün önce başlar.")).toBeInTheDocument();
    expect(dueInput).toHaveValue("10");
    expect(beforeInput).toHaveValue("3");
    expect(save).toBeDisabled();
  });

  it("son ödeme günü boşaltılınca PATCH paymentDueDay: 0 gönderir", async () => {
    settingsService.update.mockResolvedValue({ ...SETTINGS, paymentDueDay: null });
    const { dueInput, save } = await openForm();

    fireEvent.change(dueInput, { target: { value: "" } });
    await waitFor(() => expect(save).toBeEnabled());
    fireEvent.click(save);

    await waitFor(() => expect(settingsService.update).toHaveBeenCalledWith({ paymentDueDay: 0 }));
    await waitFor(() =>
      expect(toastSuccess).toHaveBeenCalledWith("Ödeme hatırlatma ayarları kaydedildi", "Kapalı — son ödeme günü tanımlı değil.")
    );
  });

  it("yalnız değişen alan gönderilir (sayı olarak)", async () => {
    settingsService.update.mockResolvedValue({ ...SETTINGS, paymentDueDay: 5, reminderDaysBefore: 0 });
    const { dueInput, beforeInput, save } = await openForm();

    fireEvent.change(dueInput, { target: { value: "5" } });
    fireEvent.change(beforeInput, { target: { value: "0" } });
    await waitFor(() => expect(save).toBeEnabled());
    fireEvent.click(save);

    await waitFor(() => expect(settingsService.update).toHaveBeenCalledWith({ paymentDueDay: 5, reminderDaysBefore: 0 }));
  });

  it("aralık dışı değer: hata gösterir, PATCH yok", async () => {
    const { form, dueInput, beforeInput, save } = await openForm();

    fireEvent.change(dueInput, { target: { value: "29" } });
    fireEvent.change(beforeInput, { target: { value: "11" } });
    await waitFor(() => expect(save).toBeEnabled());
    fireEvent.click(save);

    expect(await form.findByText("Son ödeme günü 1–28 arasında olmalıdır.")).toBeInTheDocument();
    expect(form.getByText("0–10 gün arasında olmalıdır.")).toBeInTheDocument();
    expect(settingsService.update).not.toHaveBeenCalled();
  });

  it("değer aynı kalırsa 'Değişiklik yok'", async () => {
    const { dueInput, save } = await openForm();
    fireEvent.change(dueInput, { target: { value: "10 " } });
    await waitFor(() => expect(save).toBeEnabled());
    fireEvent.click(save);
    await waitFor(() => expect(toastInfo).toHaveBeenCalledWith("Değişiklik yok"));
    expect(settingsService.update).not.toHaveBeenCalled();
  });

  it("kapalı ayar: 'kapalı' bildirimi; sunucu hatası toast'a düşer", async () => {
    settingsService.get.mockResolvedValue({ ...SETTINGS, paymentDueDay: null });
    settingsService.update.mockRejectedValue(apiError(500, "Sunucu hatası"));
    const { form, dueInput, save } = await openForm();
    expect(form.getByText("Otomatik hatırlatmalar kapalı")).toBeInTheDocument();
    expect(dueInput).toHaveValue("");

    fireEvent.change(dueInput, { target: { value: "7" } });
    await waitFor(() => expect(save).toBeEnabled());
    fireEvent.click(save);
    await waitFor(() => expect(settingsService.update).toHaveBeenCalledWith({ paymentDueDay: 7 }));
    await waitFor(() => expect(toastError).toHaveBeenCalledWith("Ayarlar kaydedilemedi", expect.any(String)));
  });
});
