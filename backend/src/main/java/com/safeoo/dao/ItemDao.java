package com.safeoo.dao;

import org.apache.ibatis.annotations.Mapper;

import com.safeoo.service.notice.ItemFinder;

/** {@code item} 조회. 지금은 공고 규칙 매칭(F05-03)에 쓰는 정확 일치 조회만 있다. */
@Mapper
public interface ItemDao extends ItemFinder {
}
