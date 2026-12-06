-- Güvenlik denetimi D-8: ödeme iptalini kimin yaptığı kalıcı olarak saklanır (ayrıntılı iz audit_log'da).
-- Geçmiş iptallerde aktör bilinmediği için NULL kalır.
ALTER TABLE payment ADD COLUMN cancelled_by_user_id BIGINT REFERENCES app_user (id);
