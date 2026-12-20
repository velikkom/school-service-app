package com.okulservisi.backend.push.service;

import java.io.IOException;

/**
 * Push servisine gönderim sınırı (şifreleme + HTTP). Üretimde {@code HttpClientPushGateway}; testlerde sahte
 * bir bean ile değiştirilebilir ({@code @MockitoBean PushGateway} veya {@code @Primary} test bean'i).
 */
public interface PushGateway {

    /**
     * @return push servisinin HTTP durum kodu (2xx başarı; 404/410 abonelik geçersiz).
     * @throws IOException ağ/zaman aşımı/şifreleme hatası (abonelik silinmez, hata sayacı artar).
     */
    int send(PushMessage message) throws IOException;
}
