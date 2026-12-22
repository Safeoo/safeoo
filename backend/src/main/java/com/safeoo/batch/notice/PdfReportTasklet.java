package com.safeoo.batch.notice;

import java.time.LocalDate;

import org.springframework.batch.core.scope.context.ChunkContext;
import org.springframework.batch.core.step.StepContribution;
import org.springframework.batch.core.step.tasklet.Tasklet;
import org.springframework.batch.infrastructure.repeat.RepeatStatus;

import com.safeoo.service.report.ReportService;

/**
 * pdfReportStep: 그날 위험 브리핑 PDF를 만든다(F09-01, recallNoticeJob 마지막 Step).
 *
 * <p>실패하면 보고서를 실패로 기록하고 Step을 실패시킨다. 같은 runDate로 재시작하면 앞 Step(수집·매칭·요약)은 완료 상태라
 * 다시 돌지 않고 이 Step만 다시 돈다. LLM도 다시 부르지 않는다.
 */
public class PdfReportTasklet implements Tasklet {

    private final ReportService reportService;
    private final LocalDate reportDate;

    public PdfReportTasklet(ReportService reportService, LocalDate reportDate) {
        this.reportService = reportService;
        this.reportDate = reportDate;
    }

    @Override
    public RepeatStatus execute(StepContribution contribution, ChunkContext chunkContext) {
        long jobExecutionId = contribution.getStepExecution().getJobExecutionId();
        try {
            reportService.generate(reportDate, jobExecutionId);
        } catch (RuntimeException e) {
            reportService.markFailed(reportDate, jobExecutionId);
            throw e;
        }
        contribution.incrementWriteCount(1);
        return RepeatStatus.FINISHED;
    }
}
