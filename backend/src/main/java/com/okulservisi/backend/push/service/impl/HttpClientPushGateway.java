package com.okulservisi.backend.push.service.impl;

import com.okulservisi.backend.push.service.PushEndpointPolicy;
import com.okulservisi.backend.push.service.PushGateway;
import com.okulservisi.backend.push.service.PushMessage;
import com.okulservisi.backend.push.service.PushSettings;
import com.zerodeplibs.webpush.PushSubscription;
import com.zerodeplibs.webpush.httpclient.PreparerBuilder;
import com.zerodeplibs.webpush.httpclient.StandardHttpClientRequestPreparer;
import java.io.IOException;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.concurrent.TimeUnit;
import org.springframework.stereotype.Component;

/**
 * {@link PushGateway} üretim uygulaması: zerodep-web-push-java ile RFC 8291 (aes128gcm) şifreleme + RFC 8292
 * VAPID başlığı, {@link HttpClient} ile gönderim. Endpoint her gönderimden önce {@link PushEndpointPolicy} ile
 * yeniden denetlenir; yönlendirme izlenmez; bağlantı 5 sn, istek 10 sn zaman aşımı.
 */
@Component
public class HttpClientPushGateway implements PushGateway {

    private static final Duration CONNECT_TIMEOUT = Duration.ofSeconds(5);
    private static final Duration REQUEST_TIMEOUT = Duration.ofSeconds(10);
    private static final int VAPID_JWT_HOURS = 12;

    private final PushSettings settings;
    private final PushEndpointPolicy endpointPolicy;
    private final HttpClient httpClient;

    public HttpClientPushGateway(PushSettings settings, PushEndpointPolicy endpointPolicy) {
        this.settings = settings;
        this.endpointPolicy = endpointPolicy;
        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(CONNECT_TIMEOUT)
                .followRedirects(HttpClient.Redirect.NEVER)
                .build();
    }

    @Override
    public int send(PushMessage message) throws IOException {
        if (!settings.isEnabled()) {
            throw new IOException("Web Push disabled");
        }
        // SSRF: kayıtta doğrulanmış olsa da (izin listesi sonradan daralmış olabilir) her gönderimde yeniden denetlenir.
        if (!endpointPolicy.isAllowed(message.endpoint())) {
            throw new IOException("Push endpoint host not allowed");
        }
        HttpRequest request;
        try {
            request = prepare(message).toRequestBuilder().timeout(REQUEST_TIMEOUT).build();
        } catch (RuntimeException ex) {
            // Geçersiz abonelik anahtarı (MessageEncryptionException vb.) veya bozuk endpoint.
            throw new IOException("Push request preparation failed: " + ex.getClass().getSimpleName(), ex);
        }
        try {
            HttpResponse<Void> response = httpClient.send(request, HttpResponse.BodyHandlers.discarding());
            return response.statusCode();
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new IOException("Push send interrupted", ex);
        }
    }

    private StandardHttpClientRequestPreparer prepare(PushMessage message) {
        PushSubscription.Keys keys = new PushSubscription.Keys();
        keys.setP256dh(message.p256dh());
        keys.setAuth(message.auth());
        PushSubscription subscription = new PushSubscription();
        subscription.setEndpoint(message.endpoint());
        subscription.setKeys(keys);

        PreparerBuilder<StandardHttpClientRequestPreparer> builder = StandardHttpClientRequestPreparer.getBuilder()
                .pushSubscription(subscription)
                .vapidJWTExpiresAfter(VAPID_JWT_HOURS, TimeUnit.HOURS)
                .vapidJWTSubject(settings.getSubject())
                .pushMessage(message.payload().getBytes(StandardCharsets.UTF_8))
                .ttl(message.ttlSeconds(), TimeUnit.SECONDS);
        builder = message.highUrgency() ? builder.urgencyHigh() : builder.urgencyNormal();
        return builder.build(settings.getKeyPair());
    }
}
