import "@testing-library/jest-dom/vitest";
import { beforeEach, describe, expect, it, vi } from "vitest";
import { screen } from "@testing-library/react";
import { renderWithClient, page } from "../management/testUtils";

vi.mock("next/navigation", () => ({
  useRouter: () => ({ push: vi.fn(), replace: vi.fn() }),
  usePathname: () => "/odemeler",
  useSearchParams: () => new URLSearchParams(),
}));
vi.mock("@/features/students/service/studentsService", () => ({
  studentsService: {
    list: vi.fn(),
    statement: vi.fn(),
    statementDocumentPath: (id) => `/students/${id}/statement/document`,
  },
}));
vi.mock("@/features/contracts/service/contractsService", () => ({ contractsService: { list: vi.fn() } }));
vi.mock("@/features/billing/service/billingService", () => ({ billingService: { charges: vi.fn() } }));
vi.mock("@/features/payments/service/paymentsService", () => ({
  paymentsService: { list: vi.fn(), receiptPath: (id) => `/payments/${id}/receipt` },
}));
vi.mock("@/components/feedback/feedback", () => ({
  FeedbackHost: () => null,
  toastSuccess: vi.fn(),
  toastError: vi.fn(),
  toastInfo: vi.fn(),
  confirmAction: vi.fn(),
}));

import { studentsService } from "@/features/students/service/studentsService";
import { contractsService } from "@/features/contracts/service/contractsService";
import { billingService } from "@/features/billing/service/billingService";
import { paymentsService } from "@/features/payments/service/paymentsService";
import FamilyFinanceScreen from "@/features/family/components/FamilyFinanceScreen";

const CHILD = { id: 7, fullName: "Ece Yılmaz", isActive: true };
const statement = (over) => ({ studentId: 7, entries: [], currentBalance: "2600.00", paymentDueDay: 10, overdueAmount: "1600.00", daysOverdue: 38, ...over });

beforeEach(() => {
  vi.clearAllMocks();
  studentsService.list.mockResolvedValue(page([CHILD]));
  contractsService.list.mockResolvedValue(page([]));
  billingService.charges.mockResolvedValue(page([]));
  paymentsService.list.mockResolvedValue(page([]));
});

describe("Veli /odemeler — gecikme uyarısı (§32 ekstre alanları)", () => {
  it("gecikmiş tutar varsa uyarı: tutar, gün ve son ödeme günü", async () => {
    studentsService.statement.mockResolvedValue(statement());
    renderWithClient(<FamilyFinanceScreen />);

    expect(await screen.findByText("Gecikmiş ödemeniz var")).toBeInTheDocument();
    const notice = screen.getByText("Gecikmiş ödemeniz var").closest("[role=status]");
    expect(notice).toHaveTextContent("Geciken tutar 1.600,00 TL · 38 gündür gecikmede. Son ödeme günü: her ayın 10'u.");
    expect(studentsService.statement).toHaveBeenCalledWith(7);
  });

  it("gecikme yok ama gün ayarlı → yalnız bilgi satırı", async () => {
    studentsService.statement.mockResolvedValue(statement({ overdueAmount: "0.00", daysOverdue: 0, paymentDueDay: 6 }));
    renderWithClient(<FamilyFinanceScreen />);

    expect(await screen.findByText("Son ödeme günü: her ayın 6'sı.")).toBeInTheDocument();
    expect(screen.queryByText("Gecikmiş ödemeniz var")).not.toBeInTheDocument();
  });

  it("gün ayarı yok ve gecikme yok → uyarı yok", async () => {
    studentsService.statement.mockResolvedValue(statement({ overdueAmount: "0.00", daysOverdue: 0, paymentDueDay: null }));
    renderWithClient(<FamilyFinanceScreen />);

    await screen.findByText("Sözleşme özeti").catch(() => null);
    await vi.waitFor(() => expect(studentsService.statement).toHaveBeenCalled());
    // Ekstre yüklendikten sonra da uyarı çıkmaz.
    await new Promise((r) => setTimeout(r, 50));
    expect(screen.queryByText("Gecikmiş ödemeniz var")).not.toBeInTheDocument();
    expect(screen.queryByText(/Son ödeme günü: her ayın/)).not.toBeInTheDocument();
  });
});
