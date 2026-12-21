package com.safeoo.dao;

import java.util.Optional;

import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Select;

/** 로그인 계정 (F08). 사용자 관리 화면은 없고 계정은 seed로 넣는다(F08-03 제외). */
@Mapper
public interface AppUserDao {

    @Select("""
            SELECT user_id, username, password_hash, role, name, active
            FROM app_user
            WHERE username = #{username}
            """)
    Optional<AppUser> findByUsername(String username);

    /** 같은 아이디가 있으면 아무것도 바꾸지 않는다. 기존 비밀번호를 덮어쓰지 않기 위해서다. */
    @Insert("""
            INSERT INTO app_user (username, password_hash, role, name, active)
            VALUES (#{username}, #{passwordHash}, #{role}, #{name}, TRUE)
            ON CONFLICT (username) DO NOTHING
            """)
    int insertIfAbsent(NewAppUser user);

    record AppUser(Integer userId, String username, String passwordHash, String role, String name, boolean active) {}

    record NewAppUser(String username, String passwordHash, String role, String name) {}
}
