package com.okulservisi.backend.parent.repository;
import com.okulservisi.backend.parent.entity.Parent;

import org.springframework.data.jpa.domain.Specification;

public final class ParentSpecifications {

    private ParentSpecifications() {
    }

    public static Specification<Parent> matchesQuery(String q) {
        return (root, query, cb) -> {
            if (q == null || q.isBlank()) {
                return null;
            }
            String pattern = "%" + q.trim().toLowerCase() + "%";
            return cb.or(
                    cb.like(cb.lower(root.get("fullName")), pattern),
                    cb.like(root.get("phone"), "%" + phoneSearchDigits(q) + "%"));
        };
    }

    /**
     * Telefon {@code 0XXXXXXXXXX} biçiminde saklanır; "0 532 123", "+90 532..." gibi aramalar ayraçlar ve
     * önek atılarak eşleştirilir. Rakam dışı içerikli aramalar olduğu gibi kullanılır.
     */
    static String phoneSearchDigits(String q) {
        String s = q.trim().replaceAll("[\\s\\-.()]", "");
        if (!s.matches("\\+?\\d+")) {
            return q.trim();
        }
        if (s.startsWith("+90")) {
            return s.substring(3);
        }
        if (s.startsWith("0090")) {
            return s.substring(4);
        }
        return s.startsWith("0") ? s.substring(1) : s;
    }
}
