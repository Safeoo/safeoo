package com.safeoo.service.auth;

import java.util.List;

import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.userdetails.User;

import com.safeoo.domain.auth.Role;

/** 세션에 저장되는 로그인 사용자. 화면 메뉴 구성에 필요한 ID·이름·역할을 함께 담는다. */
public class LoginUser extends User {

    private final Integer userId;
    private final String displayName;
    private final Role role;

    public LoginUser(Integer userId, String username, String passwordHash, String displayName, Role role,
                     boolean active) {
        super(username, passwordHash, active, true, true, true,
                role == null ? List.of() : List.of(new SimpleGrantedAuthority(role.authority())));
        this.userId = userId;
        this.displayName = displayName;
        this.role = role;
    }

    public Integer userId() {
        return userId;
    }

    public String displayName() {
        return displayName;
    }

    public Role role() {
        return role;
    }
}
