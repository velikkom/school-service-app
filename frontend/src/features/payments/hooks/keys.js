export const paymentKeys = {
  all: ["payments"],
  list: () => ["payments", "list"],
  debtors: (params) => ["billing", "debtors", params ?? {}],
};

/** Ödeme kaydı/iptali ekstre bakiyesini ve borçlu listesini değiştirir. */
export const PAYMENT_INVALIDATE = [["payments"], ["students", "statement"], ["billing", "debtors"]];
