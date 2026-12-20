package com.safeoo.dao;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.UUID;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

import com.safeoo.dao.AppUserDao.AppUser;
import com.safeoo.dao.AppUserDao.NewAppUser;

/** 실제 PostgreSQL의 {@code app_user} (Docker DB 필요). 테스트 계정은 끝나면 지운다. */
@SpringBootTest
class AppUserDaoTest {

    @Autowired
    AppUserDao appUserDao;

    @Autowired
    JdbcTemplate jdbcTemplate;

    private final String username = "test-" + UUID.randomUUID().toString().substring(0, 8);

    @AfterEach
    void cleanUp() {
        jdbcTemplate.update("DELETE FROM app_user WHERE username = ?", username);
    }

    @Test
    @DisplayName("새 아이디는 넣고, 읽으면 모든 컬럼이 그대로 나온다")
    void insertIfAbsent_newUser_insertsAndReads() {
        int inserted = appUserDao.insertIfAbsent(new NewAppUser(username, "hash-1", "ADMIN", "테스트 관리자"));

        AppUser user = appUserDao.findByUsername(username).orElseThrow();
        assertThat(inserted).isEqualTo(1);
        assertThat(user.userId()).isNotNull();
        assertThat(user.username()).isEqualTo(username);
        assertThat(user.passwordHash()).isEqualTo("hash-1");
        assertThat(user.role()).isEqualTo("ADMIN");
        assertThat(user.name()).isEqualTo("테스트 관리자");
        assertThat(user.active()).isTrue();
    }

    @Test
    @DisplayName("같은 아이디를 다시 넣으면 0건이고 기존 비밀번호 해시를 덮어쓰지 않는다")
    void insertIfAbsent_existingUser_keepsOriginal() {
        appUserDao.insertIfAbsent(new NewAppUser(username, "hash-1", "ADMIN", "테스트 관리자"));

        int inserted = appUserDao.insertIfAbsent(new NewAppUser(username, "hash-2", "ADMIN", "테스트 관리자"));

        assertThat(inserted).isZero();
        assertThat(appUserDao.findByUsername(username).orElseThrow().passwordHash()).isEqualTo("hash-1");
    }

    @Test
    @DisplayName("없는 아이디는 빈 값이다")
    void findByUsername_unknown_isEmpty() {
        assertThat(appUserDao.findByUsername(username)).isEmpty();
    }
}
