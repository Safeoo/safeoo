package com.safeoo.service.ingest;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.batch.infrastructure.item.Chunk;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import com.safeoo.batch.ingest.MasterCodes;
import com.safeoo.batch.ingest.RowValidationException;
import com.safeoo.batch.ingest.RowValidator;
import com.safeoo.batch.ingest.RowValidator.ValidationContext;
import com.safeoo.batch.ingest.TxnRow;
import com.safeoo.batch.ingest.TxnRowLineMapper;
import com.safeoo.batch.ingest.TxnWriter;
import com.safeoo.batch.ingest.ValidTxn;
import com.safeoo.batch.ingest.ValidateProcessor;
import com.safeoo.dao.IngestErrorDao;
import com.safeoo.dao.IngestErrorDao.NewIngestError;
import com.safeoo.dao.IngestErrorDao.OpenError;
import com.safeoo.dao.IngestFileDao;
import com.safeoo.dao.IngestFileDao.IngestFile;
import com.safeoo.dao.IngestTxnDao;
import com.safeoo.dao.MasterCodeDao;

/**
 * 오류 행 재처리 (F02-06, docs/RECOVERY_SCENARIOS.md RC-06). 마스터를 보정한 뒤 OPEN 오류 행을 다시 적재한다.
 *
 * <p>적재와 같은 규칙을 쓴다: 원문 줄을 같은 LineMapper·검증기(지금 마스터 기준)로 읽고, 같은 {@link TxnWriter}로 쓴다. 그래서
 * 거래 멱등(같은 거래 ID는 한 번만), 내용 충돌, 음수 잔량 차단, 원장·잔량 같은 트랜잭션이 그대로 지켜진다. 파일 하나가 한
 * 트랜잭션이다.
 * <ul>
 *   <li>반영됐거나 이미 원장에 같은 거래가 있으면 {@code REPROCESSED}</li>
 *   <li>아직 반영할 수 없으면(검증 실패, Writer가 다시 격리) {@code OPEN}으로 두고 사유만 최신으로 바꾼다. 새 오류 행은 만들지 않는다</li>
 * </ul>
 * 다시 실행해도 대상이 OPEN뿐이고 원장 삽입이 멱등이라 재고는 한 번만 반영된다. 적재와 겹치지 않게 같은 적재 잠금 안에서 돈다.
 */
@Service
public class IngestReprocessService {

    private static final Logger log = LoggerFactory.getLogger(IngestReprocessService.class);
    private static final int MESSAGE_LIMIT = 500;

    /** @param reprocessed 원장에 반영된 행 수, stillOpen 여전히 반영할 수 없는 행 수 */
    public record Result(int targets, int reprocessed, int stillOpen) {
    }

    private final IngestLock lock;
    private final IngestErrorDao errorDao;
    private final IngestFileDao fileDao;
    private final IngestTxnDao txnDao;
    private final MasterCodeDao masterDao;
    private final List<RowValidator> validators;
    private final TransactionTemplate transaction;

    public IngestReprocessService(IngestLock lock, IngestErrorDao errorDao, IngestFileDao fileDao,
                                  IngestTxnDao txnDao, MasterCodeDao masterDao, List<RowValidator> validators,
                                  PlatformTransactionManager transactionManager) {
        this.lock = lock;
        this.errorDao = errorDao;
        this.fileDao = fileDao;
        this.txnDao = txnDao;
        this.masterDao = masterDao;
        this.validators = validators;
        this.transaction = new TransactionTemplate(transactionManager);
    }

    /**
     * @param fileId null이면 모든 파일의 OPEN 오류 행
     * @throws IngestAlreadyRunningException 적재가 돌고 있다
     */
    public Result reprocess(Long fileId) throws Exception {
        return lock.runExclusively(() -> reprocessAll(fileId));
    }

    private Result reprocessAll(Long fileId) {
        Map<Long, List<OpenError>> byFile = new LinkedHashMap<>();
        for (OpenError e : errorDao.findOpen(fileId)) {
            byFile.computeIfAbsent(e.fileId(), k -> new ArrayList<>()).add(e);
        }
        int targets = 0;
        int reprocessed = 0;
        int stillOpen = 0;
        for (var entry : byFile.entrySet()) {
            IngestFile file = fileDao.findById(entry.getKey()).orElseThrow();
            int[] counts = transaction.execute(s -> reprocessFile(file, entry.getValue()));
            targets += entry.getValue().size();
            reprocessed += counts[0];
            stillOpen += counts[1];
        }
        log.info("오류 행 재처리 대상 {} 반영 {} 미반영 {}", targets, reprocessed, stillOpen);
        return new Result(targets, reprocessed, stillOpen);
    }

    /** @return {반영 수, 미반영 수} */
    private int[] reprocessFile(IngestFile file, List<OpenError> errors) {
        ValidateProcessor processor = new ValidateProcessor(validators,
                new ValidationContext(file.siteCode(), MasterCodes.load(masterDao)));
        TxnRowLineMapper mapper = new TxnRowLineMapper();
        Map<Integer, OpenError> byLine = new LinkedHashMap<>();
        List<ValidTxn> valid = new ArrayList<>();
        int stillOpen = 0;
        for (OpenError e : errors) {
            if (byLine.putIfAbsent(e.lineNo(), e) != null) {
                continue;   // 같은 줄의 오류가 둘 이상이면 한 번만 처리한다
            }
            try {
                valid.add(processor.process(mapper.mapLine(e.rawLine(), e.lineNo())));
            } catch (RowValidationException ex) {
                errorDao.updateOpenReason(e.errorId(), ex.error().code().name(), truncate(ex.error().message()));
                stillOpen++;
            }
        }

        CapturedErrors rejected = new CapturedErrors(errorDao);
        if (!valid.isEmpty()) {
            new TxnWriter(txnDao, rejected, file.fileId()).write(new Chunk<>(valid));
        }
        Set<Integer> doneLines = new HashSet<>();
        for (ValidTxn row : valid) {
            NewIngestError again = rejected.byLine.get(row.lineNo());
            if (again != null) {
                errorDao.updateOpenReason(byLine.get(row.lineNo()).errorId(), again.errorCode(),
                        truncate(again.message()));
                stillOpen++;
            } else {
                doneLines.add(row.lineNo());
            }
        }
        // 반영된 줄의 OPEN 오류는 모두 닫는다(같은 줄의 오류가 둘 이상일 수 있다)
        List<Long> done = errors.stream().filter(e -> doneLines.contains(e.lineNo())).map(OpenError::errorId).toList();
        if (!done.isEmpty()) {
            errorDao.markReprocessed(done);
        }
        return new int[] {valid.size() - rejected.byLine.size(), stillOpen};
    }

    private static String truncate(String s) {
        return s == null || s.length() <= MESSAGE_LIMIT ? s : s.substring(0, MESSAGE_LIMIT);
    }

    /** Writer가 다시 격리한 행을 새 오류 행으로 쓰지 않고 모은다. 원래 오류 행의 사유만 바꾼다 */
    private static final class CapturedErrors implements IngestErrorDao {

        private final IngestErrorDao delegate;
        private final Map<Integer, NewIngestError> byLine = new HashMap<>();

        CapturedErrors(IngestErrorDao delegate) {
            this.delegate = delegate;
        }

        @Override
        public void insert(NewIngestError error) {
            byLine.putIfAbsent(error.lineNo(), error);
        }

        @Override
        public int countByFile(long fileId) {
            return delegate.countByFile(fileId);
        }

        @Override
        public List<OpenError> findOpen(Long fileId) {
            return delegate.findOpen(fileId);
        }

        @Override
        public int markReprocessed(List<Long> errorIds) {
            return delegate.markReprocessed(errorIds);
        }

        @Override
        public int updateOpenReason(long errorId, String errorCode, String message) {
            return delegate.updateOpenReason(errorId, errorCode, message);
        }
    }
}
