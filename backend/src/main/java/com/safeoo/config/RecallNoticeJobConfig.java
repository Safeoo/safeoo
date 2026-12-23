package com.safeoo.config;

import java.time.LocalDate;
import java.util.List;

import org.springframework.batch.core.configuration.annotation.StepScope;
import org.springframework.batch.core.job.Job;
import org.springframework.batch.core.job.builder.JobBuilder;
import org.springframework.batch.core.repository.JobRepository;
import org.springframework.batch.core.step.Step;
import org.springframework.batch.core.step.builder.StepBuilder;
import org.springframework.batch.infrastructure.item.support.ListItemReader;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.transaction.PlatformTransactionManager;

import com.safeoo.ai.NoticeMatcher;
import com.safeoo.ai.NoticeSummarizer;
import com.safeoo.batch.notice.AiMatchOutcome;
import com.safeoo.batch.notice.AiMatchProcessor;
import com.safeoo.batch.notice.AiMatchWriter;
import com.safeoo.batch.notice.AiSummaryOutcome;
import com.safeoo.batch.notice.AiSummaryProcessor;
import com.safeoo.batch.notice.AiSummaryWriter;
import com.safeoo.batch.notice.NoticeFetchTasklet;
import com.safeoo.batch.notice.PdfReportTasklet;
import com.safeoo.batch.notice.RuleMatchTasklet;
import com.safeoo.dao.AiCallLogDao;
import com.safeoo.dao.ItemDao;
import com.safeoo.dao.MatchCandidateDao;
import com.safeoo.dao.RecallNoticeDao;
import com.safeoo.service.notice.ItemFinder;
import com.safeoo.service.notice.NoticeFetcher;
import com.safeoo.service.notice.NoticeRuleMatcher;
import com.safeoo.service.report.ReportService;

import tools.jackson.databind.json.JsonMapper;

/**
 * {@code recallNoticeJob(runDate)}: 회수 공고 수집 → 규칙 매칭 → AI 요약 → AI 후보 매칭 → 위험 브리핑 PDF
 * (PROJECT_SPEC §10.3, SF-02).
 * runDate가 식별 파라미터라 날짜 하나 = JobInstance 하나다. 실패하면 같은 runDate로 재시작한다(RC-11·12·14).
 * 완료된 날짜를 다시 돌리는 방법은 {@code RecallNoticeService}에 있다(RC-15).
 *
 * <p>Step마다 대상을 DB 상태(match_status, ai_status)로 정하므로 어느 Step에서 멈춰도 다시 돌리면 남은 것만 처리한다.
 * pdfReportStep(F09-01)은 그날 브리핑을 다시 만들어 덮어쓴다.
 */
@Configuration
public class RecallNoticeJobConfig {

    public static final String JOB_NAME = "recallNoticeJob";
    public static final String RUN_DATE = "runDate";
    /** 요약은 공고당 LLM 1회(최대 30s)라 작게 커밋한다(§10.3) */
    static final int AI_SUMMARY_CHUNK = 10;
    /** 매칭은 Tool 호출이 여러 번 오가 요약보다 오래 걸린다. 공고 하나씩 커밋한다 */
    static final int AI_MATCH_CHUNK = 1;

    @Bean
    Job recallNoticeJob(JobRepository jobRepository, Step noticeFetchStep, Step ruleMatchStep, Step aiSummaryStep,
                        Step aiMatchStep, Step pdfReportStep) {
        return new JobBuilder(JOB_NAME, jobRepository)
                .start(noticeFetchStep)
                .next(ruleMatchStep)
                .next(aiSummaryStep)
                .next(aiMatchStep)
                .next(pdfReportStep)
                .build();
    }

    /** 그날 위험 브리핑 PDF(F09-01). 실패하면 이 Step만 재시작된다 */
    @Bean
    Step pdfReportStep(JobRepository jobRepository, PlatformTransactionManager transactionManager,
                       PdfReportTasklet pdfReportTasklet) {
        return new StepBuilder("pdfReportStep", jobRepository)
                .tasklet(pdfReportTasklet, transactionManager)
                .build();
    }

    @Bean
    @StepScope
    PdfReportTasklet pdfReportTasklet(@Value("#{jobParameters['runDate']}") LocalDate runDate,
                                      ReportService reportService) {
        return new PdfReportTasklet(reportService, runDate);
    }

    @Bean
    Step noticeFetchStep(JobRepository jobRepository, PlatformTransactionManager transactionManager,
                         NoticeFetchTasklet noticeFetchTasklet) {
        return new StepBuilder("noticeFetchStep", jobRepository)
                .tasklet(noticeFetchTasklet, transactionManager)
                .build();
    }

    @Bean
    @StepScope
    NoticeFetchTasklet noticeFetchTasklet(@Value("#{jobParameters['runDate']}") LocalDate runDate,
                                          NoticeFetcher fetcher, RecallNoticeDao noticeDao,
                                          MatchCandidateDao candidateDao) {
        return new NoticeFetchTasklet(fetcher, noticeDao, candidateDao, runDate);
    }

    @Bean
    Step ruleMatchStep(JobRepository jobRepository, PlatformTransactionManager transactionManager,
                       RecallNoticeDao noticeDao, MatchCandidateDao candidateDao, NoticeRuleMatcher matcher,
                       ItemFinder itemFinder) {
        return new StepBuilder("ruleMatchStep", jobRepository)
                .tasklet(new RuleMatchTasklet(noticeDao, candidateDao, matcher, itemFinder), transactionManager)
                .build();
    }

    @Bean
    Step aiSummaryStep(JobRepository jobRepository, PlatformTransactionManager transactionManager,
                       ListItemReader<Long> aiSummaryTargets, RecallNoticeDao noticeDao, NoticeSummarizer summarizer,
                       AiCallLogDao callLogDao, JsonMapper jsonMapper,
                       @Value("${spring.ai.openai.chat.model:}") String model) {
        return new StepBuilder("aiSummaryStep", jobRepository)
                .<Long, AiSummaryOutcome>chunk(AI_SUMMARY_CHUNK)
                .transactionManager(transactionManager)
                .reader(aiSummaryTargets)
                .processor(new AiSummaryProcessor(noticeDao, summarizer))
                .writer(new AiSummaryWriter(noticeDao, callLogDao, jsonMapper, model))
                .build();
    }

    /** 규칙 매칭이 없는 공고를 AI로 후보 매칭한다(F06-02). 요약 다음에 돌아 요약문을 입력으로 쓴다 */
    @Bean
    Step aiMatchStep(JobRepository jobRepository, PlatformTransactionManager transactionManager,
                     ListItemReader<Long> aiMatchTargets, RecallNoticeDao noticeDao, NoticeMatcher matcher,
                     MatchCandidateDao candidateDao, ItemDao itemDao, AiCallLogDao callLogDao, JsonMapper jsonMapper,
                     @Value("${spring.ai.openai.chat.model:}") String model) {
        return new StepBuilder("aiMatchStep", jobRepository)
                .<Long, AiMatchOutcome>chunk(AI_MATCH_CHUNK)
                .transactionManager(transactionManager)
                .reader(aiMatchTargets)
                .processor(new AiMatchProcessor(noticeDao, matcher))
                .writer(new AiMatchWriter(noticeDao, candidateDao, itemDao, callLogDao, jsonMapper, model))
                .build();
    }

    /** AI 매칭 대상 ID. 요약과 같은 방식(Step 시작 때 DB 상태로 정함, AI가 꺼져 있으면 없음) */
    @Bean
    @StepScope
    ListItemReader<Long> aiMatchTargets(RecallNoticeDao noticeDao,
                                        @Value("${safeoo.ai.enabled:true}") boolean aiEnabled) {
        return new ListItemReader<>(aiEnabled ? noticeDao.findIdsForAiMatch() : List.of());
    }

    /**
     * 요약 대상 ID를 Step 시작 때 한 번 읽는다. 재시작하면 다시 읽으므로 이미 요약된 공고는 빠진다.
     * AI가 꺼져 있으면 대상이 없다(RC-26: LLM 호출 0, 호출 로그 0).
     */
    @Bean
    @StepScope
    ListItemReader<Long> aiSummaryTargets(RecallNoticeDao noticeDao,
                                          @Value("${safeoo.ai.enabled:true}") boolean aiEnabled) {
        return new ListItemReader<>(aiEnabled ? noticeDao.findIdsForAiSummary() : List.of());
    }
}
