package com.safeoo.domain.auth;

/**
 * 사용자 역할 (PROJECT_SPEC §3.2, DEC-011). {@code app_user.role}에 이름 그대로 저장한다.
 * Spring Security 권한은 {@code ROLE_} 접두어를 붙인 값이다({@link #authority()}).
 */
public enum Role {
    INVENTORY_MANAGER("재고관리 담당자"),
    QUALITY_MANAGER("품질관리 담당자"),
    ADMIN("시스템 관리자");

    private final String label;

    Role(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }

    public String authority() {
        return "ROLE_" + name();
    }

    /** DB 값이 역할 목록에 없으면 null. 알 수 없는 역할은 어떤 권한도 받지 않는다. */
    public static Role fromDb(String value) {
        if (value == null) {
            return null;
        }
        for (Role role : values()) {
            if (role.name().equals(value)) {
                return role;
            }
        }
        return null;
    }
}
