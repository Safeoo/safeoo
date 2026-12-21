package com.safeoo.service.report;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Optional;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import com.safeoo.dao.ReportDao;
import com.safeoo.dao.ReportDao.ReportRow;
import com.safeoo.dao.ReportDao.ReportUpsert;
import com.safeoo.dao.RiskBriefDao;
import com.safeoo.pdf.PdfRenderer;
import com.safeoo.pdf.RiskBriefHtml;
import com.safeoo.service.inventory.FreshnessService;

/**
 * 일일 위험 브리핑 PDF 생성(F09-01)과 보고서 목록·파일(F09-02).
 *
 * <p>파일은 임시 파일에 다 쓴 뒤 이름을 바꿔 넣는다. 쓰는 도중 멈춰도 반쯤 쓴 PDF가 보고서 자리에 남지 않는다.
 * 같은 날짜를 다시 만들면 파일과 {@code report} 행을 덮어쓴다(UNIQUE(type, date), §10.3). 만들다 실패하면 실패 상태를
 * 별도 트랜잭션으로 남겨(Step 트랜잭션은 롤백되므로) 보고서 화면이 "생성 실패"를 보여 주게 한다. 재시작하면 다시 만든다.
 */
@Service
public class ReportService {

    public static final String RISK_BRIEF = "RISK_BRIEF";
    public static final String SUCCESS = "SUCCESS";
    public static final String FAILED = "FAILED";

    private static final ZoneId KST = ZoneId.of("Asia/Seoul");
    private static final DateTimeFormatter FILE_DATE = DateTimeFormatter.ofPattern("yyyyMMdd");
    private static final Logger log = LoggerFactory.getLogger(ReportService.class);

    private final RiskBriefDao briefDao;
    private final ReportDao reportDao;
    private final FreshnessService freshness;
    private final PdfRenderer renderer;
    private final Clock clock;
    private final Path reportDir;
    private final boolean aiEnabled;
    private final TransactionTemplate newTransaction;

    public ReportService(RiskBriefDao briefDao, ReportDao reportDao, FreshnessService freshness, PdfRenderer renderer,
                         Clock clock, @Value("${safeoo.report.dir}") String reportDir,
                         @Value("${safeoo.ai.enabled:true}") boolean aiEnabled,
                         PlatformTransactionManager transactionManager) {
        this.briefDao = briefDao;
        this.reportDao = reportDao;
        this.freshness = freshness;
        this.renderer = renderer;
        this.clock = clock;
        this.reportDir = Path.of(reportDir).toAbsolutePath().normalize();
        this.aiEnabled = aiEnabled;
        this.newTransaction = new TransactionTemplate(transactionManager);
        this.newTransaction.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    /** 브리핑 내용을 모은다. 대상은 보고 일자 00:00(KST)부터 지금까지 수집·변경된 공고({@link RiskBriefDao}) */
    public RiskBrief brief(LocalDate reportDate) {
        LocalDateTime from = reportDate.atStartOfDay();
        return new RiskBrief(reportDate, LocalDateTime.now(clock), briefDao.findNotices(from),
                briefDao.countPendingReviewNotices(), briefDao.findAcceptedImpacts(from),
                freshness.read().content(), aiEnabled);
    }

    /**
     * PDF를 만들어 {@code {dir}/{yyyy}/{yyyyMMdd}_risk_brief.pdf}에 두고 {@code report}에 성공으로 기록한다.
     *
     * @return 보고서 폴더 기준 상대 경로
     */
    public String generate(LocalDate reportDate, Long jobExecutionId) {
        byte[] pdf = renderer.render(RiskBriefHtml.render(brief(reportDate)));
        String relative = reportDate.getYear() + "/" + FILE_DATE.format(reportDate) + "_risk_brief.pdf";
        writeAtomically(reportDir.resolve(relative), pdf);
        reportDao.upsert(new ReportUpsert(RISK_BRIEF, reportDate, relative, SUCCESS, jobExecutionId,
                LocalDateTime.now(clock)));
        log.info("위험 브리핑 생성 {} ({} bytes)", relative, pdf.length);
        return relative;
    }

    /** 실패를 Step 트랜잭션과 따로 남긴다. 기록 자체가 실패해도 원래 오류를 가리지 않게 삼킨다 */
    public void markFailed(LocalDate reportDate, Long jobExecutionId) {
        try {
            newTransaction.executeWithoutResult(s -> reportDao.upsert(
                    new ReportUpsert(RISK_BRIEF, reportDate, null, FAILED, jobExecutionId, LocalDateTime.now(clock))));
        } catch (RuntimeException e) {
            log.error("보고서 실패 상태를 기록하지 못했습니다 date={}", reportDate, e);
        }
    }

    public Page<ReportView> reports(LocalDate from, LocalDate to, int page, int size) {
        List<ReportView> content = reportDao.findPage(from, to, size, (long) page * size).stream()
                .map(ReportService::toView)
                .toList();
        return new Page<>(content, page, size, reportDao.count(from, to), kst(reportDao.findDataAsOf()));
    }

    public Optional<ReportRow> report(long reportId) {
        return reportDao.findById(reportId);
    }

    /**
     * 내려받을 파일. 경로는 DB 값이지만 보고서 폴더 밖을 가리키면 거부한다.
     *
     * @throws NotDownloadable 생성에 실패했거나 파일이 없는 보고서
     */
    public Path file(ReportRow report) {
        if (!SUCCESS.equals(report.status()) || report.filePath() == null) {
            throw new NotDownloadable("생성에 실패한 보고서입니다. 운영 화면에서 공고 수집을 다시 실행하세요.", true);
        }
        Path path = reportDir.resolve(report.filePath()).normalize();
        if (!path.startsWith(reportDir) || !Files.isRegularFile(path)) {
            throw new NotDownloadable("보고서 파일이 없습니다.", false);
        }
        return path;
    }

    private static void writeAtomically(Path target, byte[] bytes) {
        try {
            Files.createDirectories(target.getParent());
            Path temp = Files.createTempFile(target.getParent(), target.getFileName().toString(), ".tmp");
            try {
                Files.write(temp, bytes);
                try {
                    Files.move(temp, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
                } catch (AtomicMoveNotSupportedException e) {
                    Files.move(temp, target, StandardCopyOption.REPLACE_EXISTING);
                }
            } finally {
                Files.deleteIfExists(temp);
            }
        } catch (IOException e) {
            throw new UncheckedIOException("보고서 파일을 쓰지 못했습니다: " + target.getFileName(), e);
        }
    }

    private static ReportView toView(ReportRow r) {
        return new ReportView(r.reportId(), r.reportType(), r.reportDate(), r.status(), kst(r.createdAt()),
                r.jobExecutionId(), SUCCESS.equals(r.status()) && r.filePath() != null);
    }

    private static OffsetDateTime kst(LocalDateTime t) {
        return t == null ? null : t.atZone(KST).toOffsetDateTime();
    }

    public record Page<T>(List<T> content, int page, int size, long total, OffsetDateTime dataAsOf) {
    }

    /** @param downloadable 생성에 성공해 내려받을 수 있다 */
    public record ReportView(long reportId, String reportType, LocalDate reportDate, String status,
                             OffsetDateTime createdAt, Long jobExecutionId, boolean downloadable) {
    }

    /** @see #generationFailed() true면 생성 실패(409), false면 파일 없음(404) */
    public static class NotDownloadable extends RuntimeException {
        private final boolean generationFailed;

        NotDownloadable(String message, boolean generationFailed) {
            super(message);
            this.generationFailed = generationFailed;
        }

        public boolean generationFailed() {
            return generationFailed;
        }
    }

    /** 파일 이름: {@code 20261216_risk_brief.pdf} */
    public static String fileName(ReportRow report) {
        return FILE_DATE.format(report.reportDate()) + "_risk_brief.pdf";
    }
}
