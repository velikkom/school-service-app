-- Sprint 10 (2026-12-21, docs/API.md §30, docs/DATABASE_DESIGN.md V27): bağlantısız yoklama.
-- İstemcinin (şoför/hostes telefonu) kayda verdiği kimlik; aynı kimlikle tekrar gönderim yeni satır yazmaz.
-- Kısmi tekil indeks: eski kayıtlar ve kimliksiz gönderimler NULL kalır. Geçersiz işaretlenen (voided) kayıtlar
-- da indekste kalır; aynı kimlik bir daha kullanılamaz.
ALTER TABLE attendance_event
    ADD COLUMN client_event_id UUID NULL;

-- Denetim: kaydın sunucuya ulaştığı an (recorded_at telefondan gelebilir; bu sütun her zaman sunucu saatidir).
ALTER TABLE attendance_event
    ADD COLUMN received_at TIMESTAMPTZ NOT NULL DEFAULT now();

CREATE UNIQUE INDEX uq_attendance_event_client_event_id
    ON attendance_event (client_event_id)
    WHERE client_event_id IS NOT NULL;
