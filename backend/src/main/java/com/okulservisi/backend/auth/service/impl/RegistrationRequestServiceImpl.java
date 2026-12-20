package com.okulservisi.backend.auth.service.impl;

import com.okulservisi.backend.notification.entity.NotificationCategory;
import com.okulservisi.backend.notification.service.NotificationLinks;
import com.okulservisi.backend.notification.service.OperationalNotificationService;
import com.okulservisi.backend.trip.policy.TripAudienceResolver;
import com.okulservisi.backend.common.validation.TrPhone;
import com.okulservisi.backend.auth.entity.OAuthIdentity;
import com.okulservisi.backend.auth.repository.OAuthIdentityRepository;
import com.okulservisi.backend.auth.entity.RegistrationRequest;
import com.okulservisi.backend.auth.repository.RegistrationRequestRepository;
import com.okulservisi.backend.auth.entity.RegistrationRequestStatus;
import com.okulservisi.backend.auth.entity.RegistrationVerificationToken;
import com.okulservisi.backend.auth.repository.RegistrationVerificationTokenRepository;
import com.okulservisi.backend.auth.dto.request.RegistrationRequestApproveRequest;
import com.okulservisi.backend.auth.dto.request.RegistrationRequestCreateRequest;
import com.okulservisi.backend.auth.dto.request.RegistrationRequestRejectRequest;
import com.okulservisi.backend.auth.security.AuthenticatedUser;
import com.okulservisi.backend.auth.service.RateLimitBucket;
import com.okulservisi.backend.auth.service.RateLimiterService;
import com.okulservisi.backend.auth.dto.request.VerifyEmailRequest;
import com.okulservisi.backend.auth.service.RegistrationRequestService;
import com.okulservisi.backend.auth.service.RegistrationVerificationIssuer;
import com.okulservisi.backend.auth.security.OpaqueTokenGenerator;
import com.okulservisi.backend.common.exception.BadRequestException;
import com.okulservisi.backend.common.service.AuditLogService;
import com.okulservisi.backend.common.exception.ConflictException;
import com.okulservisi.backend.common.exception.NotFoundException;
import com.okulservisi.backend.common.exception.TooManyRequestsException;
import com.okulservisi.backend.common.exception.UnauthorizedException;
import com.okulservisi.backend.driver.entity.Driver;
import com.okulservisi.backend.driver.repository.DriverRepository;
import com.okulservisi.backend.hostess.entity.Hostess;
import com.okulservisi.backend.hostess.repository.HostessRepository;
import com.okulservisi.backend.parent.entity.Parent;
import com.okulservisi.backend.parent.repository.ParentRepository;
import com.okulservisi.backend.user.entity.Role;
import com.okulservisi.backend.user.entity.User;
import com.okulservisi.backend.user.repository.UserRepository;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Public kayıt talebi + ADMIN onay/red akışı (bkz. docs/SECURITY.md "Kayıt talebi ve ADMIN
 * onayı", docs/API.md §1 ve §18). {@link PasswordManagementService}/{@link AuthService} ile AYNI
 * token-claim deseni, ayrı bir sorumluluk (kayıt talebi yaşam döngüsü) olduğu için ayrı sınıf.
 */
@Service
@RequiredArgsConstructor
public class RegistrationRequestServiceImpl implements RegistrationRequestService {

    private static final String GENERIC_VERIFY_ERROR = "Token geçersiz veya süresi dolmuş.";
    /** Sonuçlanmamış (açık) talep durumları; aynı e-posta için en fazla bir açık talep olabilir. */
    private static final List<RegistrationRequestStatus> OPEN_STATUSES =
            List.of(RegistrationRequestStatus.PENDING_EMAIL_VERIFICATION, RegistrationRequestStatus.EMAIL_VERIFIED);
    /** Yeniden gönderim sınırı: aynı talep için 15 dakikada en fazla 3 doğrulama e-postası. */
    private static final java.time.Duration RESEND_WINDOW = java.time.Duration.ofMinutes(15);
    private static final long MAX_LINKS_PER_WINDOW = 3;

    private final RegistrationRequestRepository registrationRequestRepository;
    private final RegistrationVerificationTokenRepository registrationVerificationTokenRepository;
    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;
    private final OpaqueTokenGenerator opaqueTokenGenerator;
    private final RateLimiterService rateLimiterService;
    private final RegistrationVerificationIssuer registrationVerificationIssuer;
    private final OAuthIdentityRepository oAuthIdentityRepository;
    private final ParentRepository parentRepository;
    private final DriverRepository driverRepository;
    private final HostessRepository hostessRepository;
    private final com.okulservisi.backend.auth.service.PasswordManagementService passwordManagementService;
    private final AuditLogService auditLogService;
    private final TripAudienceResolver audienceResolver;
    private final OperationalNotificationService notificationService;

    /**
     * §28 "Yeni hesap kayıt talebi" → aktif ADMIN'ler. Talep ADMIN için ancak e-postası doğrulanınca
     * işlenebilir hale gelir ({@code EMAIL_VERIFIED}; kuyruk ekranı da yalnız bunları gösterir), bu yüzden
     * bildirim doğrulama anında yazılır; doğrulanmamış (kimliği belirsiz) başvurular yöneticiyi rahatsız etmez.
     */
    private void notifyAdminsOfNewRequest(RegistrationRequest request) {
        notificationService.notify(audienceResolver.adminUsers(), NotificationCategory.REQUESTS,
                "Yeni hesap kayıt talebi",
                request.getFirstName() + " " + request.getLastName() + " hesap açılması için kayıt talebi gönderdi.",
                "registration-request:" + request.getId() + ":created", NotificationLinks.REGISTRATION_QUEUE);
    }

    /**
     * docs/SECURITY.md: kullanıcı var/yok fark etmeksizin her zaman 202 — bu metot (rate limit
     * dışında) asla istisna fırlatmaz.
     *
     * <p>Güvenlik denetimi Y-1: talep parola TAŞIMAZ ve mevcut açık bir talebin hiçbir alanı sessizce
     * değiştirilmez.
     * <ul>
     *   <li>Aynı e-postada {@code PENDING_EMAIL_VERIFICATION} talep varsa yalnızca e-posta sahibine yeni
     *       bir doğrulama bağlantısı gönderilir (sınırlı sayıda); ad/soyad/e-posta değişmez.</li>
     *   <li>{@code EMAIL_VERIFIED} talep varsa hiçbir şey yapılmaz (ADMIN kararı bekleniyor).</li>
     *   <li>Önceki talep {@code REJECTED} ise geçmiş korunarak YENİ bir talep açılır.</li>
     * </ul>
     * Aynı e-postaya eşzamanlı istekler e-posta bazlı danışma kilidiyle sıralanır; ayrıca açık talep
     * tekilliği veritabanında {@code uq_registration_request_open_email} ile garanti edilir.
     */
    @Transactional
    @Override
    public void createRequest(RegistrationRequestCreateRequest request, String clientIp) {
        String email = request.email().trim();
        if (!rateLimiterService.tryConsume(RateLimitBucket.REGISTER_CLIENT, clientIp)
                || !rateLimiterService.tryConsume(RateLimitBucket.REGISTER_ACCOUNT_CLIENT, clientIp, email)) {
            throw new TooManyRequestsException("Çok fazla deneme yapıldı, lütfen daha sonra tekrar deneyin.");
        }
        registrationRequestRepository.lockEmail(email);
        if (userRepository.findByEmailIgnoreCase(email).filter(User::isActive).isPresent()) {
            // E-posta zaten AKTİF bir app_user'a ait - mevcut hesaba dokunulmaz, yeni talep açılmaz.
            return;
        }
        List<RegistrationRequest> open = registrationRequestRepository.findByEmailIgnoreCaseAndStatusIn(email, OPEN_STATUSES);
        if (!open.isEmpty()) {
            RegistrationRequest existing = open.get(0);
            if (existing.getStatus() == RegistrationRequestStatus.PENDING_EMAIL_VERIFICATION
                    && registrationVerificationTokenRepository.countIssuedSince(existing.getId(),
                            Instant.now().minus(RESEND_WINDOW)) < MAX_LINKS_PER_WINDOW) {
                // Yeni bağlantı yalnızca e-posta sahibine gider; eski bağlantılar da süreleri dolana kadar geçerlidir.
                registrationVerificationIssuer.issueAndSend(existing);
            }
            return;
        }

        RegistrationRequest registrationRequest = new RegistrationRequest();
        registrationRequest.setFirstName(request.firstName().trim());
        registrationRequest.setLastName(request.lastName().trim());
        registrationRequest.setEmail(email);
        registrationRequest.setPasswordHash(null);
        registrationRequest.setStatus(RegistrationRequestStatus.PENDING_EMAIL_VERIFICATION);
        RegistrationRequest saved = registrationRequestRepository.save(registrationRequest);
        registrationVerificationIssuer.issueAndSend(saved);
    }

    /**
     * E-posta sahipliği doğrulanır ve parola BU ADIMDA belirlenir (Y-1). Token tek kullanımlıktır
     * (atomik claim), süresi dolmuş/kullanılmış/geçersiz token genel bir 401 alır; talep satırı
     * kilitlenir, talebe ait diğer kullanılmamış bağlantılar geçersiz kılınır. Parola kuralı ve
     * tekrar eşleşmesi token tüketilmeden ÖNCE kontrol edilir (hatalı form bağlantıyı yakmaz).
     */
    @Transactional
    @Override
    public void verifyEmail(VerifyEmailRequest request, String clientIp) {
        if (!rateLimiterService.tryConsume(RateLimitBucket.VERIFY_EMAIL_CLIENT, clientIp)) {
            throw new TooManyRequestsException("Çok fazla deneme yapıldı, lütfen daha sonra tekrar deneyin.");
        }
        if (!request.password().equals(request.passwordConfirm())) {
            throw new BadRequestException("Şifreler eşleşmiyor.");
        }
        String tokenHash = opaqueTokenGenerator.hash(request.token());
        RegistrationVerificationToken verificationToken = registrationVerificationTokenRepository
                .findByTokenHash(tokenHash)
                .orElseThrow(() -> new UnauthorizedException(GENERIC_VERIFY_ERROR));
        Instant now = Instant.now();
        if (verificationToken.getExpiresAt().isBefore(now) || verificationToken.getUsedAt() != null) {
            throw new UnauthorizedException(GENERIC_VERIFY_ERROR);
        }
        // Eşzamanlı çift kullanım engeli: atomik UPDATE ... WHERE used_at IS NULL (password_reset_token ile AYNI desen).
        int claimed = registrationVerificationTokenRepository.claim(tokenHash, now);
        if (claimed == 0) {
            throw new UnauthorizedException(GENERIC_VERIFY_ERROR);
        }
        RegistrationRequest registrationRequest = registrationRequestRepository
                .findByIdForUpdate(verificationToken.getRegistrationRequest().getId())
                .orElseThrow(() -> new UnauthorizedException(GENERIC_VERIFY_ERROR));
        // Talep bu token üretildikten SONRA reddedilmiş/onaylanmış/başka bir bağlantıyla doğrulanmış
        // olabilir: yalnızca hâlâ PENDING_EMAIL_VERIFICATION ise ilerlenir.
        if (registrationRequest.getStatus() != RegistrationRequestStatus.PENDING_EMAIL_VERIFICATION) {
            throw new UnauthorizedException(GENERIC_VERIFY_ERROR);
        }
        registrationRequest.setPasswordHash(passwordEncoder.encode(request.password()));
        registrationRequest.setStatus(RegistrationRequestStatus.EMAIL_VERIFIED);
        registrationRequest.setEmailVerifiedAt(now);
        registrationRequestRepository.save(registrationRequest);
        registrationVerificationTokenRepository.invalidateAllUnusedForRequest(registrationRequest.getId(), now);
        notifyAdminsOfNewRequest(registrationRequest);
    }

    @Override
    public Page<RegistrationRequest> list(RegistrationRequestStatus status, Pageable pageable) {
        if (status != null) {
            return registrationRequestRepository.findByStatus(status, pageable);
        }
        // docs/API.md §18: status verilmezse tümü döner.
        return registrationRequestRepository.findAll(pageable);
    }

    @Override
    public RegistrationRequest getById(Long id) {
        return registrationRequestRepository.findById(id)
                .orElseThrow(() -> NotFoundException.of("Kayıt talebi", id));
    }

    @Transactional
    @Override
    public User approve(Long id, RegistrationRequestApproveRequest request, AuthenticatedUser admin) {
        RegistrationRequest registrationRequest = getById(id);
        if (registrationRequest.getStatus() != RegistrationRequestStatus.EMAIL_VERIFIED) {
            throw new ConflictException(
                    "Bu talep ancak e-posta doğrulaması tamamlandıktan sonra onaylanabilir.");
        }
        // Talep oluşturulduktan sonra ADMIN aynı e-postayla manuel kullanıcı oluşturmuş olabilir - burada da kontrol edilir.
        if (userRepository.existsByEmailIgnoreCase(registrationRequest.getEmail())) {
            throw new ConflictException("Bu e-posta ile zaten bir kullanıcı var.");
        }
        // driver.license_no NOT NULL olduğu için Driver satırı licenseNo olmadan güvenle
        // oluşturulamaz - hiçbir satır yazılmadan ÖNCE kontrol edilir (bkz. docs/KNOWN_LIMITATIONS.md).
        if (request.role() == Role.DRIVER && (request.licenseNo() == null || request.licenseNo().isBlank())) {
            throw new BadRequestException("DRIVER rolü için ehliyet numarası (licenseNo) zorunludur.");
        }
        User adminUser = userRepository.findById(admin.getUserId())
                .orElseThrow(() -> new UnauthorizedException("Kullanıcı bulunamadı."));

        User user = new User();
        user.setFullName(registrationRequest.getFirstName() + " " + registrationRequest.getLastName());
        user.setEmail(registrationRequest.getEmail());
        user.setPhone(TrPhone.normalize(request.phone()));
        user.setRole(request.role());
        user.setActive(true);
        // Y-1 geçişi: parolası doğrulama bağlantısıyla belirlenmemiş (V15 öncesi) taleplerde hesap
        // kullanılamaz rastgele bir parolayla açılır ve e-posta sahibine parola belirleme bağlantısı gider.
        boolean needsPasswordSetup = registrationRequest.getPasswordHash() == null;
        user.setPasswordHash(needsPasswordSetup
                ? passwordEncoder.encode(opaqueTokenGenerator.generate())
                : registrationRequest.getPasswordHash());
        User savedUser = userRepository.save(user);

        // Role'e özgü domain profili burada oluşturulur — ADMIN'in eski iki adımlı akışında
        // (POST /api/users + POST /api/{parents|drivers|hostesses}) ikinci adımı kimse yapmadığı
        // için bu satır olmadan onaylanan kullanıcılar GERÇEKTE domain tablosuna sahip olmuyordu
        // (2026-10-25'te PARENT için ilk kez fark edildi — ParentService.getByUserId 404 atıyordu).
        switch (request.role()) {
            case PARENT -> {
                Parent parent = new Parent();
                parent.setUser(savedUser);
                parent.setFullName(savedUser.getFullName());
                parent.setPhone(savedUser.getPhone());
                parentRepository.save(parent);
            }
            case DRIVER -> {
                Driver driver = new Driver();
                driver.setUser(savedUser);
                driver.setLicenseNo(request.licenseNo());
                driver.setActive(true);
                driverRepository.save(driver);
            }
            case HOSTESS -> {
                Hostess hostess = new Hostess();
                hostess.setUser(savedUser);
                hostess.setActive(true);
                hostessRepository.save(hostess);
            }
            default -> { /* ADMIN/STUDENT: ayrı bir domain profil tablosu yok. */ }
        }

        registrationRequest.setStatus(RegistrationRequestStatus.APPROVED);
        registrationRequest.setApprovedAt(Instant.now());
        registrationRequest.setApprovedByUser(adminUser);
        registrationRequest.setCreatedUser(savedUser);
        registrationRequestRepository.save(registrationRequest);

        // Bu talep sosyal girişten geldiyse (bkz. SocialAuthService#socialLogin), ona bağlı
        // oauth_identity satırları yeni oluşturulan app_user'a TAŞINIR; aksi halde onay sonrası
        // aynı sosyal kimlikle tekrar giriş denendiğinde hâlâ "pending" dalına düşerdi. XOR CHECK
        // kısıtına uymak için registrationRequest alanı null'a çekilir (bkz. docs/DATABASE_DESIGN.md
        // "oauth_identity").
        List<OAuthIdentity> socialIdentities =
                oAuthIdentityRepository.findByRegistrationRequestId(registrationRequest.getId());
        for (OAuthIdentity identity : socialIdentities) {
            identity.setUser(savedUser);
            identity.setRegistrationRequest(null);
        }
        oAuthIdentityRepository.saveAll(socialIdentities);

        if (needsPasswordSetup) {
            passwordManagementService.sendPasswordSetupLink(savedUser);
        }
        auditLogService.record(admin.getUserId(), "REGISTRATION_REQUEST_APPROVED", "registration_request",
                registrationRequest.getId(), java.util.Map.of("createdUserId", savedUser.getId(),
                        "role", request.role().name(), "passwordSetupLinkSent", needsPasswordSetup));
        return savedUser;
    }

    @Transactional
    @Override
    public RegistrationRequest reject(Long id, RegistrationRequestRejectRequest request, AuthenticatedUser admin) {
        RegistrationRequest registrationRequest = getById(id);
        if (registrationRequest.getStatus() != RegistrationRequestStatus.PENDING_EMAIL_VERIFICATION
                && registrationRequest.getStatus() != RegistrationRequestStatus.EMAIL_VERIFIED) {
            throw new ConflictException("Bu talep zaten sonuçlandırılmış (onaylanmış veya reddedilmiş).");
        }
        registrationRequest.setStatus(RegistrationRequestStatus.REJECTED);
        registrationRequest.setRejectedAt(Instant.now());
        registrationRequest.setRejectionReason(request.reason());
        RegistrationRequest saved = registrationRequestRepository.save(registrationRequest);
        // Reddedilmeden ÖNCE issue edilmiş, henüz kullanılmamış doğrulama token'ı varsa iptal edilir
        // - aksi halde kullanıcı eski e-postasındaki linke tıklayarak reddedilen talebi
        // verifyEmail() üzerinden sessizce EMAIL_VERIFIED'a geri döndürebilirdi.
        registrationVerificationTokenRepository.invalidateAllUnusedForRequest(id, Instant.now());
        auditLogService.record(admin.getUserId(), "REGISTRATION_REQUEST_REJECTED", "registration_request", id,
                java.util.Map.of());
        return saved;
    }
}
