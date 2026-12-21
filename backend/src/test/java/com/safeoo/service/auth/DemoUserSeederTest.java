package com.safeoo.service.auth;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;

import com.safeoo.dao.AppUserDao;
import com.safeoo.dao.AppUserDao.AppUser;
import com.safeoo.dao.AppUserDao.NewAppUser;

/** 시연 계정 seed (F08-01 "seed 계정 3종"). */
class DemoUserSeederTest {

    private final PasswordEncoder encoder = new BCryptPasswordEncoder();
    private final FakeAppUserDao dao = new FakeAppUserDao();

    @Test
    @DisplayName("비밀번호를 주면 역할별 계정 3개를 그 비밀번호의 해시로 만든다")
    void seed_withPassword_createsThreeRoles() {
        int created = new DemoUserSeeder(dao, encoder, "demo-pass").seed();

        assertThat(created).isEqualTo(3);
        assertThat(dao.users).containsOnlyKeys("inventory", "quality", "admin");
        assertThat(dao.users.get("inventory").role()).isEqualTo("INVENTORY_MANAGER");
        assertThat(dao.users.get("quality").role()).isEqualTo("QUALITY_MANAGER");
        assertThat(dao.users.get("admin").role()).isEqualTo("ADMIN");
        assertThat(dao.users.get("admin").name()).isEqualTo("시스템 관리자");
        assertThat(dao.users.values()).allSatisfy(u -> {
            assertThat(u.passwordHash()).isNotEqualTo("demo-pass");
            assertThat(encoder.matches("demo-pass", u.passwordHash())).isTrue();
        });
    }

    @Test
    @DisplayName("비밀번호가 비어 있으면 계정을 만들지 않는다")
    void seed_blankPassword_createsNothing() {
        assertThat(new DemoUserSeeder(dao, encoder, " ").seed()).isZero();
        assertThat(new DemoUserSeeder(dao, encoder, null).seed()).isZero();
        assertThat(dao.users).isEmpty();
    }

    @Test
    @DisplayName("다시 실행해도 계정이 늘지 않고 기존 비밀번호를 바꾸지 않는다")
    void seed_twiceWithOtherPassword_keepsExisting() {
        new DemoUserSeeder(dao, encoder, "first").seed();

        int created = new DemoUserSeeder(dao, encoder, "second").seed();

        assertThat(created).isZero();
        assertThat(dao.users).hasSize(3);
        assertThat(encoder.matches("first", dao.users.get("quality").passwordHash())).isTrue();
    }

    /** {@code INSERT … ON CONFLICT (username) DO NOTHING}과 같은 동작. */
    private static class FakeAppUserDao implements AppUserDao {
        final Map<String, NewAppUser> users = new LinkedHashMap<>();

        @Override
        public Optional<AppUser> findByUsername(String username) {
            return Optional.empty();
        }

        @Override
        public int insertIfAbsent(NewAppUser user) {
            return users.putIfAbsent(user.username(), user) == null ? 1 : 0;
        }
    }
}
