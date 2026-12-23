package com.okulservisi.backend.billing.api;

/** docs/API.md "12. Aylık ücret / tahakkuk" — {@code BillingController} mapping sabitleri. */
public final class BillingApiPaths {

    private BillingApiPaths() {
    }

    public static final String BASE = "/api/billing";
    public static final String RUN = "/run";
    public static final String CHARGES = "/charges";
    /** §32 borçlu listesi (SADECE ADMIN). */
    public static final String DEBTORS = "/debtors";
    /** §32 elle ödeme hatırlatması (SADECE ADMIN). */
    public static final String DEBTOR_REMINDERS = "/debtors/reminders";
}
