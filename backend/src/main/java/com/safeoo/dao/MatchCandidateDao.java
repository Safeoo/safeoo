package com.safeoo.dao;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

/** {@code match_candidate}: 공고별 품목 후보 (PROJECT_SPEC §7.4). 후보는 PENDING으로만 넣는다. */
@Mapper
public interface MatchCandidateDao {

    /**
     * 같은 (공고, 품목) 후보가 이미 있으면 넣지 않는다. 재실행·재시작해도 후보가 늘지 않고, 사람이 검토한 상태도 그대로 둔다.
     *
     * @return 새로 넣은 행 수(0 또는 1)
     */
    int insertIfAbsent(@Param("noticeId") long noticeId, @Param("itemId") long itemId,
                       @Param("method") String method, @Param("evidence") String evidence);

    /** AI 후보. confidence를 함께 넣는다. 이미 있는 (공고, 품목) 후보는 그대로 둔다 */
    int insertAiIfAbsent(@Param("noticeId") long noticeId, @Param("itemId") long itemId,
                         @Param("confidence") java.math.BigDecimal confidence, @Param("evidence") String evidence);
}
