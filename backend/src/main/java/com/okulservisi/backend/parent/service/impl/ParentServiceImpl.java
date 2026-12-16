package com.okulservisi.backend.parent.service.impl;

import com.okulservisi.backend.common.validation.TrPhone;
import com.okulservisi.backend.common.crypto.SensitiveDataCipher;
import com.okulservisi.backend.common.exception.ConflictException;
import com.okulservisi.backend.common.exception.NotFoundException;
import com.okulservisi.backend.parent.dto.request.ParentCreateRequest;
import com.okulservisi.backend.parent.dto.request.ParentUpdateRequest;
import com.okulservisi.backend.parent.entity.Parent;
import com.okulservisi.backend.parent.mapper.ParentMapper;
import com.okulservisi.backend.parent.repository.ParentRepository;
import com.okulservisi.backend.parent.repository.ParentSpecifications;
import com.okulservisi.backend.parent.service.ParentService;
import com.okulservisi.backend.user.entity.Role;
import com.okulservisi.backend.user.entity.User;
import com.okulservisi.backend.user.policy.UserProfileLinkValidator;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** docs/API.md "4. Veli" — ADMIN CRUD; her Parent bir User (role=PARENT) ile 1-1 (docs/DATABASE_DESIGN.md). */
@Service
@RequiredArgsConstructor
public class ParentServiceImpl implements ParentService {

    private final ParentRepository parentRepository;
    private final UserProfileLinkValidator userProfileLinkValidator;
    private final ParentMapper parentMapper;
    private final SensitiveDataCipher sensitiveDataCipher;

    @Override
    public Page<Parent> list(String q, Pageable pageable) {
        Specification<Parent> spec = Specification.allOf(ParentSpecifications.matchesQuery(q));
        return parentRepository.findAll(spec, pageable);
    }

    @Override
    public Parent getById(Long id) {
        return parentRepository.findById(id).orElseThrow(() -> NotFoundException.of("Veli", id));
    }

    @Override
    public Parent getByUserId(Long userId) {
        return parentRepository.findByUserId(userId).orElseThrow(() -> NotFoundException.of("Veli profili", userId));
    }

    @Override
    @Transactional
    public Parent create(ParentCreateRequest request) {
        User user = userProfileLinkValidator.validateUserForNewProfile(request.userId(), Role.PARENT);
        if (parentRepository.existsByUserId(user.getId())) {
            throw new ConflictException("Bu kullanıcı için zaten bir veli profili var.");
        }
        assertTcNoAvailable(request.tcNo(), null);
        Parent parent = new Parent();
        parent.setUser(user);
        parent.setFullName(request.fullName());
        parent.setPhone(TrPhone.normalize(request.phone()));
        parent.setTcNo(request.tcNo());
        return parentRepository.save(parent);
    }

    @Override
    @Transactional
    public Parent update(Long id, ParentUpdateRequest request) {
        Parent parent = getById(id);
        assertTcNoAvailable(request.tcNo(), id);
        parentMapper.updateFromRequest(parent, request);
        if (request.phone() != null) {
            parent.setPhone(TrPhone.normalize(request.phone()));
        }
        return parentRepository.save(parent);
    }

    /**
     * Güvenlik denetimi D-6/D-7: tekillik ihlali veritabanı hatasına (değer içeren PG ayrıntısı) düşmeden
     * kör indeksle önceden kontrol edilir; yanıt değeri içermez.
     */
    private void assertTcNoAvailable(String tcNo, Long selfId) {
        if (tcNo == null || tcNo.isBlank()) {
            return;
        }
        String hash = sensitiveDataCipher.blindIndex(tcNo);
        boolean taken = selfId == null ? parentRepository.existsByTcNoHash(hash)
                : parentRepository.existsByTcNoHashAndIdNot(hash, selfId);
        if (taken) {
            throw new ConflictException("Bu T.C. kimlik numarası başka bir veli kaydında kullanılıyor.");
        }
    }
}
