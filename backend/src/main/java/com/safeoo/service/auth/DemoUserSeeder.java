package com.safeoo.service.auth;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;

import com.safeoo.dao.AppUserDao;
import com.safeoo.dao.AppUserDao.NewAppUser;
import com.safeoo.domain.auth.Role;

/**
 * 역할별 시연 계정 3개를 앱 시작 때 넣는다 (F08-01 "seed 계정 3종").
 * 비밀번호는 저장소에 두지 않고 루트 .env의 DEMO_USER_PASSWORD에서 읽는다. 비어 있으면 넣지 않는다.
 * 이미 있는 아이디는 건드리지 않는다(비밀번호를 바꾸려면 해당 행을 지우고 다시 시작한다).
 */
@Component
public class DemoUserSeeder implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(DemoUserSeeder.class);

    static final String INVENTORY_USERNAME = "inventory";
    static final String QUALITY_USERNAME = "quality";
    static final String ADMIN_USERNAME = "admin";

    private final AppUserDao appUserDao;
    private final PasswordEncoder passwordEncoder;
    private final String demoPassword;

    public DemoUserSeeder(AppUserDao appUserDao, PasswordEncoder passwordEncoder,
                          @Value("${safeoo.auth.demo-password:}") String demoPassword) {
        this.appUserDao = appUserDao;
        this.passwordEncoder = passwordEncoder;
        this.demoPassword = demoPassword;
    }

    @Override
    public void run(ApplicationArguments args) {
        seed();
    }

    /** @return 새로 만든 계정 수 */
    int seed() {
        if (demoPassword == null || demoPassword.isBlank()) {
            log.info("DEMO_USER_PASSWORD가 비어 있어 시연 계정을 만들지 않는다");
            return 0;
        }
        int created = 0;
        created += insert(INVENTORY_USERNAME, Role.INVENTORY_MANAGER);
        created += insert(QUALITY_USERNAME, Role.QUALITY_MANAGER);
        created += insert(ADMIN_USERNAME, Role.ADMIN);
        if (created > 0) {
            log.info("시연 계정 {}개를 만들었다", created);
        }
        return created;
    }

    private int insert(String username, Role role) {
        return appUserDao.insertIfAbsent(
                new NewAppUser(username, passwordEncoder.encode(demoPassword), role.name(), role.label()));
    }
}
