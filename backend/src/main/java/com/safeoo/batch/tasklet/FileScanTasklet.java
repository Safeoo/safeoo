package com.safeoo.batch.tasklet;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.batch.core.scope.context.ChunkContext;
import org.springframework.batch.core.step.StepContribution;
import org.springframework.batch.core.step.tasklet.Tasklet;
import org.springframework.batch.infrastructure.item.ExecutionContext;
import org.springframework.batch.infrastructure.repeat.RepeatStatus;

import com.safeoo.batch.ingest.IngestFileMover;
import com.safeoo.batch.ingest.IngestFileName;
import com.safeoo.batch.ingest.TxnRow;
import com.safeoo.config.IngestProperties;
import com.safeoo.dao.IngestFileDao;
import com.safeoo.dao.IngestFileDao.IngestFile;
import com.safeoo.dao.IngestFileDao.NewIngestFile;
import com.safeoo.dao.MasterCodeDao;
import com.safeoo.dao.MasterCodeDao.SiteCode;
import com.safeoo.domain.ingest.FileErrorCode;
import com.safeoo.domain.ingest.IngestFileStatus;

import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;

/**
 * fileScanJob의 scanStep (F02-01, PROJECT_SPEC §8.2 파일, §10.3).
 * {@code inbox/{SITE}/}에서 {@code .done}이 있는 CSV만 검사해 {@code ingest_file}에 등록한다.
 *
 * <p>검사 순서: 같은 이름의 기존 파일(중복·충돌) → 파일명 → 헤더 → 행 수 → 해시.
 * 기존 파일을 먼저 보는 이유: 거부된 파일이 같은 이름으로 다시 오면 {@code file_name} UNIQUE 위반으로 스캔 전체가 멈춘다.
 *
 * <ul>
 *   <li>통과: {@code RECEIVED}로 등록, 파일은 inbox에 둔다(transactionIngestJob이 읽는다)</li>
 *   <li>거부: {@code REJECTED}로 등록하고 사유를 message에 남긴 뒤 {@code rejected/}로 옮긴다</li>
 *   <li>DUPLICATE_FILE·FILE_CONFLICT: 같은 이름이 이미 있어 등록할 수 없다. 로그만 남기고 {@code rejected/}로 옮긴다</li>
 *   <li>이미 등록했고 아직 적재가 끝나지 않은 파일(RECEIVED·PROCESSING·FAILED)과 내용이 같으면 그대로 둔다. 실패한 파일은
 *       inbox에 남아 있다가 같은 fileId로 재시작된다(⑪). 이 파일을 중복으로 보고 옮기면 재시작이 읽을 파일이 없어진다</li>
 * </ul>
 */
public class FileScanTasklet implements Tasklet {

    private static final Logger log = LoggerFactory.getLogger(FileScanTasklet.class);
    private static final String HEADER_LINE = String.join(",", TxnRow.HEADER);
    /** {@code ingest_file.file_name} VARCHAR(100) */
    private static final int FILE_NAME_LIMIT = 100;
    /** 등록은 됐고 적재가 아직 끝나지 않은 상태. 이 파일은 inbox에 있어야 적재·재시작할 수 있다 */
    private static final Set<String> AWAITING_LOAD = Set.of(IngestFileStatus.RECEIVED.name(),
            IngestFileStatus.PROCESSING.name(), IngestFileStatus.FAILED.name());

    /** {@code .done} 내용 (§8.2) */
    record DoneMarker(String file, Integer rows, String sha256) {
    }

    private final IngestProperties properties;
    private final IngestFileDao fileDao;
    private final MasterCodeDao masterDao;
    private final IngestFileMover mover;
    private final JsonMapper jsonMapper = JsonMapper.builder().build();

    public FileScanTasklet(IngestProperties properties, IngestFileDao fileDao, MasterCodeDao masterDao,
                           IngestFileMover mover) {
        this.properties = properties;
        this.fileDao = fileDao;
        this.masterDao = masterDao;
        this.mover = mover;
    }

    @Override
    public RepeatStatus execute(StepContribution contribution, ChunkContext chunkContext) throws IOException {
        Path inbox = properties.inboxDir();
        Map<String, SiteCode> sites = masterDao.findSites().stream()
                .collect(Collectors.toMap(SiteCode::siteCode, Function.identity()));
        Map<String, Integer> counts = new TreeMap<>();
        for (Path siteDir : list(inbox, Files::isDirectory)) {
            for (Path csv : list(siteDir, p -> p.getFileName().toString().endsWith(".csv"))) {
                scanFile(csv, siteDir.getFileName().toString(), sites)
                        .ifPresent(result -> counts.merge(result, 1, Integer::sum));
            }
        }
        ExecutionContext context = contribution.getStepExecution().getExecutionContext();
        counts.forEach(context::putInt);
        log.info("파일 스캔 완료: {}", counts);
        return RepeatStatus.FINISHED;
    }

    /** @return 결과 이름(RECEIVED, REJECTED, 파일 오류 코드). 아직 처리할 수 없는 파일은 빈 값 */
    private Optional<String> scanFile(Path csv, String folderSite, Map<String, SiteCode> sites) {
        String name = csv.getFileName().toString();
        Path done = IngestFileMover.doneOf(csv);
        if (!Files.exists(done)) {
            return Optional.empty();   // 아직 쓰는 중(§8.2 작성 절차: .done이 마지막)
        }
        IncomingFileStats stats;
        try {
            stats = IncomingFileStats.read(csv);
        } catch (IOException e) {
            log.warn("파일을 읽지 못해 다음 스캔으로 미룸: {}", csv, e);
            return Optional.empty();
        }

        if (name.length() > FILE_NAME_LIMIT) {
            return Optional.of(skipWithoutRegistering(csv, FileErrorCode.FILE_NAME_INVALID, "파일명이 100자를 넘음"));
        }
        Optional<IngestFile> existing = fileDao.findByFileName(name);
        if (existing.isPresent() && AWAITING_LOAD.contains(existing.get().status())
                && stats.sha256().equals(existing.get().sha256())) {
            return Optional.empty();   // 적재·재시작을 기다리는 파일 자신이다
        }
        if (existing.isPresent()) {
            FileErrorCode code = stats.sha256().equals(existing.get().sha256())
                    ? FileErrorCode.DUPLICATE_FILE : FileErrorCode.FILE_CONFLICT;
            return Optional.of(skipWithoutRegistering(csv, code, "기존 file_id=" + existing.get().fileId()));
        }

        Optional<IngestFileName> parsed = IngestFileName.parse(name);
        Integer seq = parsed.map(IngestFileName::seq).orElse(null);
        SiteCode site = sites.get(folderSite);
        Integer siteId = site == null ? null : site.siteId();
        if (parsed.isEmpty() || !parsed.get().siteCode().equals(folderSite)) {
            return reject(csv, siteId, seq, stats, null, FileErrorCode.FILE_NAME_INVALID,
                    "파일명 형식 또는 폴더 사업장(" + folderSite + ") 불일치");
        }
        if (site == null) {
            return reject(csv, null, seq, stats, null, FileErrorCode.FILE_NAME_INVALID, "미등록 사업장: " + folderSite);
        }
        if (!stats.header().equals(HEADER_LINE)) {
            return reject(csv, siteId, seq, stats, null, FileErrorCode.HEADER_INVALID, "헤더가 컬럼 순서와 다름");
        }
        DoneMarker marker;
        try {
            marker = jsonMapper.readValue(Files.readAllBytes(done), DoneMarker.class);
        } catch (IOException | JacksonException e) {
            return reject(csv, siteId, seq, stats, null, FileErrorCode.HASH_MISMATCH, ".done을 읽을 수 없음");
        }
        if (marker.rows() == null || marker.rows() != stats.dataRows()) {
            return reject(csv, siteId, seq, stats, marker.rows(), FileErrorCode.ROW_COUNT_MISMATCH,
                    ".done rows=" + marker.rows() + ", 실제 " + stats.dataRows());
        }
        if (!stats.sha256().equals(marker.sha256())) {
            return reject(csv, siteId, seq, stats, marker.rows(), FileErrorCode.HASH_MISMATCH,
                    ".done sha256과 실제 해시가 다름");
        }

        fileDao.insert(new NewIngestFile(siteId, name, seq, stats.sha256(), marker.rows(),
                IngestFileStatus.RECEIVED.name(), null));
        return Optional.of(IngestFileStatus.RECEIVED.name());
    }

    private Optional<String> reject(Path csv, Integer siteId, Integer seq, IncomingFileStats stats, Integer expectedRows,
                                    FileErrorCode code, String detail) {
        String name = csv.getFileName().toString();
        fileDao.insert(new NewIngestFile(siteId, name, seq, stats.sha256(), expectedRows,
                IngestFileStatus.REJECTED.name(), code.name() + ": " + detail));
        mover.moveAfterCommit(csv, properties.rejectedDir());
        log.warn("파일 거부 {} {}: {}", code, name, detail);
        return Optional.of(code.name());
    }

    private String skipWithoutRegistering(Path csv, FileErrorCode code, String detail) {
        mover.moveAfterCommit(csv, properties.rejectedDir());
        log.warn("파일 미등록 {} {}: {}", code, csv.getFileName(), detail);
        return code.name();
    }

    private static List<Path> list(Path dir, Predicate<Path> filter) throws IOException {
        if (!Files.isDirectory(dir)) {
            return List.of();
        }
        try (Stream<Path> paths = Files.list(dir)) {
            return paths.filter(filter).sorted().toList();
        }
    }
}
