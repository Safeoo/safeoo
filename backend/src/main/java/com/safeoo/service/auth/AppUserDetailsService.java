package com.safeoo.service.auth;

import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.stereotype.Service;

import com.safeoo.dao.AppUserDao;
import com.safeoo.domain.auth.Role;

/** {@code app_user}에서 로그인 계정을 읽는다. 비활성 계정은 로그인할 수 없다. */
@Service
public class AppUserDetailsService implements UserDetailsService {

    private final AppUserDao appUserDao;

    public AppUserDetailsService(AppUserDao appUserDao) {
        this.appUserDao = appUserDao;
    }

    @Override
    public LoginUser loadUserByUsername(String username) {
        return appUserDao.findByUsername(username)
                .map(u -> new LoginUser(u.userId(), u.username(), u.passwordHash(), u.name(), Role.fromDb(u.role()),
                        u.active()))
                .orElseThrow(() -> new UsernameNotFoundException("등록되지 않은 아이디"));
    }
}
