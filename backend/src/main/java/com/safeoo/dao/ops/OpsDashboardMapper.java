package com.safeoo.dao.ops;

import java.time.LocalDateTime;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

/**
 * 대시보드 공고 카드 집계 (F07-01, PROJECT_SPEC §9.1). 재고 카드는 상세 목록과 같은 조회(InventoryQueryService)를 쓴다.
 * 공고 목록 API(F05-02, `GET /api/notices`)가 생기면 같은 조건으로 세야 카드 = 목록 total이 된다.
 */
@Mapper
public interface OpsDashboardMapper {

    /** 최근 수집 공고: 최초 수집 시각이 [from, to]에 든 공고. 기존 공고의 수정(last_changed_at)은 세지 않는다 */
    @Select("""
            SELECT COUNT(*) FROM recall_notice
            WHERE first_seen_at >= #{from} AND first_seen_at <= #{to}
            """)
    long countNewNotices(@Param("from") LocalDateTime from, @Param("to") LocalDateTime to);

    /** 검토 대기: PENDING 후보가 하나 이상 있는 공고. 후보가 여러 개여도 공고 한 건으로 센다 */
    @Select("""
            SELECT COUNT(*) FROM recall_notice n
            WHERE EXISTS (SELECT 1 FROM match_candidate c WHERE c.notice_id = n.notice_id AND c.status = 'PENDING')
            """)
    long countPendingReviewNotices();

    /**
     * 공고 원천 기준 시각: 공고가 마지막으로 수집·변경된 시각과 공고 수집 Job이 마지막으로 끝난 시각 중 늦은 것.
     * 새 공고가 없어도 수집이 돌았으면 그 시각까지는 최신이다.
     */
    @Select("""
            SELECT GREATEST(
                (SELECT MAX(GREATEST(first_seen_at, last_changed_at)) FROM recall_notice),
                (SELECT MAX(e.end_time) FROM batch_job_execution e
                   JOIN batch_job_instance i ON i.job_instance_id = e.job_instance_id
                  WHERE i.job_name = 'recallNoticeJob' AND e.status = 'COMPLETED'))
            """)
    LocalDateTime findNoticeDataAsOf();

    /**
     * 검토 대기 기준 시각: 공고 기준 시각과 후보가 마지막으로 검토된 시각 중 늦은 것 (§10.1).
     * match_candidate에 생성 시각이 없어 수동 추가(F06-05) 시각은 반영하지 못한다.
     */
    @Select("""
            SELECT GREATEST(
                (SELECT MAX(GREATEST(first_seen_at, last_changed_at)) FROM recall_notice),
                (SELECT MAX(e.end_time) FROM batch_job_execution e
                   JOIN batch_job_instance i ON i.job_instance_id = e.job_instance_id
                  WHERE i.job_name = 'recallNoticeJob' AND e.status = 'COMPLETED'),
                (SELECT MAX(reviewed_at) FROM match_candidate))
            """)
    LocalDateTime findPendingReviewDataAsOf();
}
