package com.safeoo.batch.ingest;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

import org.springframework.batch.core.listener.StepExecutionListener;
import org.springframework.batch.core.step.StepExecution;
import org.springframework.batch.infrastructure.item.Chunk;
import org.springframework.batch.infrastructure.item.ExecutionContext;
import org.springframework.batch.infrastructure.item.ItemWriter;

import com.safeoo.dao.IngestErrorDao;
import com.safeoo.dao.IngestErrorDao.NewIngestError;
import com.safeoo.dao.IngestTxnDao;
import com.safeoo.dao.IngestTxnDao.BalanceDelta;
import com.safeoo.dao.IngestTxnDao.BalanceKey;
import com.safeoo.dao.IngestTxnDao.InsertedTxn;
import com.safeoo.dao.IngestTxnDao.LotId;
import com.safeoo.dao.IngestTxnDao.LotKey;
import com.safeoo.dao.IngestTxnDao.NewLot;
import com.safeoo.dao.IngestTxnDao.ProductionKey;
import com.safeoo.dao.IngestTxnDao.StoredBalance;
import com.safeoo.dao.IngestTxnDao.TxnInsert;
import com.safeoo.dao.IngestTxnDao.TxnKey;
import com.safeoo.domain.ingest.RowErrorCode;
import com.safeoo.domain.ingest.TxnType;

/**
 * 거래 적재 Writer (F02-03, F02-04, PROJECT_SPEC §10.3). chunk 하나가 한 트랜잭션이다.
 * <ol>
 *   <li>기존 원장과 청크 내부에서 같은 거래 ID의 내용 해시를 비교해 중복과 충돌을 구분한다</li>
 *   <li>LOT: 새 LOT를 만드는 유형(입고·생산)의 LOT를 먼저 만들고, chunk의 LOT ID를 한 번에 찾는다</li>
 *   <li>원장: {@code INSERT … ON CONFLICT DO NOTHING RETURNING}. 돌려받은 행만 새 거래다</li>
 *   <li>잔량: 새 거래만 (site, lot)별로 합산해 UPSERT. 원장과 같은 트랜잭션이라 둘 중 하나만 반영되는 일이 없다</li>
 * </ol>
 * 기존 잔량과 청크 내 선행 거래를 반영해 음수 잔량 행은 원장 반영 전에 격리한다.
 */
public class TxnWriter implements ItemWriter<ValidTxn>, StepExecutionListener {

    /** loadStep ExecutionContext: chunk 커밋 때 같이 저장되어 재시작 후에도 이어서 센다 */
    public static final String OK_ROWS = "ingest.okRows";
    public static final String DUP_ROWS = "ingest.dupRows";

    private final IngestTxnDao txnDao;
    private final IngestErrorDao errorDao;
    private final long fileId;
    private StepExecution stepExecution;

    public TxnWriter(IngestTxnDao txnDao, IngestErrorDao errorDao, long fileId) {
        this.txnDao = txnDao;
        this.errorDao = errorDao;
        this.fileId = fileId;
    }

    @Override
    public void beforeStep(StepExecution stepExecution) {
        this.stepExecution = stepExecution;
    }

    @Override
    public void write(Chunk<? extends ValidTxn> chunk) {
        if (chunk.isEmpty()) {
            return;
        }

        List<? extends ValidTxn> rows = chunk.getItems();
        txnDao.lockSites(rows.stream().map(ValidTxn::siteId).distinct().toList());
        var keys = rows.stream().map(TxnWriter::txnKey).distinct().toList();
        Map<TxnKey, String> knownHashes = new HashMap<>();
        for (var stored : txnDao.findExistingTxns(keys)) {
            knownHashes.put(new TxnKey(stored.siteId(), stored.sourceTxnId()), stored.contentHash());
        }

        List<ValidTxn> items = new ArrayList<>(rows.size());
        int duplicates = 0;
        for (ValidTxn row : rows) {
            String previous = knownHashes.putIfAbsent(txnKey(row), row.contentHash());
            if (previous == null) {
                items.add(row);
            } else if (previous.equals(row.contentHash())) {
                duplicates++;
            } else {
                errorDao.insert(new NewIngestError(fileId, row.lineNo(), row.rawLine(),
                        RowErrorCode.TXN_CONFLICT.name(), "기존 거래와 내용이 다름: " + row.sourceTxnId()));
            }
        }

        Map<LotKey, Long> lotIds = resolveLots(items);

        Map<ValidTxn, TxnInsert> candidates = new LinkedHashMap<>();
        for (ValidTxn txn : items) {
            Long lotId = lotIds.get(new LotKey(txn.itemId(), txn.lotNo()));
            if (lotId == null) {
                // 입고·생산이 아닌 거래가 아직 없는 LOT를 가리킴(지연 도착 등). 정식 규칙은 ⑩에서 정한다
                errorDao.insert(new NewIngestError(fileId, txn.lineNo(), txn.rawLine(),
                        RowErrorCode.UNKNOWN_CODE.name(), "미등록 LOT: " + txn.lotNo()));
                continue;
            }
            candidates.put(txn, txn.toInsert(lotId, fileId));
        }

        rejectInvalidRows(candidates);

        List<TxnInsert> inserts = List.copyOf(candidates.values());
        List<InsertedTxn> inserted = inserts.isEmpty() ? List.of() : txnDao.insertTxns(inserts);
        if (!inserted.isEmpty()) {
            txnDao.upsertBalances(sumBySiteAndLot(inserted));
        }
        if (inserted.size() != inserts.size()) {
            throw new IllegalStateException("거래 판정 후 원장 키 충돌: 청크를 다시 실행해야 함");
        }
        Set<ProductionKey> productionKeys = new LinkedHashSet<>();
        for (TxnInsert txn : inserts) {
            if (TxnType.PRODUCTION_CONSUME.name().equals(txn.txnType())
                    || TxnType.PRODUCTION_OUTPUT.name().equals(txn.txnType())) {
                productionKeys.add(new ProductionKey(txn.siteId(), txn.refNo()));
            }
        }
        if (!productionKeys.isEmpty()) {
            txnDao.refreshGenealogy(List.copyOf(productionKeys));
        }
        count(inserted.size(), duplicates);
    }

    private void rejectInvalidRows(Map<ValidTxn, TxnInsert> candidates) {
        if (candidates.isEmpty()) {
            return;
        }
        List<BalanceKey> keys = candidates.values().stream()
                .map(txn -> new BalanceKey(txn.siteId(), txn.lotId())).distinct().toList();
        Map<BalanceKey, BigDecimal> projected = new HashMap<>();
        for (StoredBalance balance : txnDao.findBalances(keys)) {
            projected.put(new BalanceKey(balance.siteId(), balance.lotId()), balance.qty());
        }

        var iterator = candidates.entrySet().iterator();
        while (iterator.hasNext()) {
            var entry = iterator.next();
            ValidTxn row = entry.getKey();
            TxnInsert txn = entry.getValue();
            BalanceKey key = new BalanceKey(txn.siteId(), txn.lotId());
            BigDecimal next = projected.getOrDefault(key, BigDecimal.ZERO).add(txn.qtyDelta());
            if (next.signum() < 0) {
                errorDao.insert(new NewIngestError(fileId, row.lineNo(), row.rawLine(),
                        RowErrorCode.NEGATIVE_STOCK.name(), "반영 후 잔량이 음수임: " + next.toPlainString()));
                iterator.remove();
            } else if ((row.type() == TxnType.TRANSFER_OUT || row.type() == TxnType.TRANSFER_IN)
                    && (row.refNo() == null || !"SITE".equals(row.counterpartyType())
                        || row.counterpartyCode() == null || txnDao.recordTransferLeg(txn) == 0)) {
                errorDao.insert(new NewIngestError(fileId, row.lineNo(), row.rawLine(),
                        RowErrorCode.INVALID_FORMAT.name(), "이동 번호의 방향·사업장·LOT가 기존 거래와 맞지 않음: " + row.refNo()));
                iterator.remove();
            } else {
                projected.put(key, next);
            }
        }
    }

    private static TxnKey txnKey(ValidTxn row) {
        return new TxnKey(row.siteId(), row.sourceTxnId());
    }

    private Map<LotKey, Long> resolveLots(List<? extends ValidTxn> items) {
        Map<LotKey, NewLot> newLots = new LinkedHashMap<>();
        Set<LotKey> keys = new LinkedHashSet<>();
        for (ValidTxn txn : items) {
            LotKey key = new LotKey(txn.itemId(), txn.lotNo());
            keys.add(key);
            if (txn.type().createsLot()) {
                newLots.putIfAbsent(key, new NewLot(txn.itemId(), txn.lotNo(), txn.siteId(),
                        txn.mfgDate(), txn.expiryDate()));
            }
        }
        if (!newLots.isEmpty()) {
            txnDao.insertLots(List.copyOf(newLots.values()));
        }
        Map<LotKey, Long> ids = new LinkedHashMap<>();
        if (!keys.isEmpty()) {
            for (LotId lot : txnDao.findLotIds(List.copyOf(keys))) {
                ids.put(new LotKey(lot.itemId(), lot.lotNo()), lot.lotId());
            }
        }
        return ids;
    }

    /**
     * 같은 (site, lot)를 한 문장에서 두 번 갱신하지 않게 합산한다.
     * (site, lot) 순으로 정렬해 보내서, 동시에 도는 Writer끼리 행 잠금 순서가 같아 교착이 생기지 않게 한다.
     */
    static List<BalanceDelta> sumBySiteAndLot(List<InsertedTxn> inserted) {
        record Key(int siteId, long lotId) {
        }
        Map<Key, BalanceDelta> sums = new TreeMap<>(Comparator.comparingInt(Key::siteId).thenComparingLong(Key::lotId));
        for (InsertedTxn txn : inserted) {
            sums.merge(new Key(txn.siteId(), txn.lotId()),
                    new BalanceDelta(txn.siteId(), txn.lotId(), txn.qtyDelta(), txn.txnId()),
                    (a, b) -> new BalanceDelta(a.siteId(), a.lotId(), a.qtyDelta().add(b.qtyDelta()),
                            Math.max(a.lastTxnId(), b.lastTxnId())));
        }
        return List.copyOf(sums.values());
    }

    private void count(int ok, int dup) {
        if (stepExecution == null) {
            return;
        }
        ExecutionContext context = stepExecution.getExecutionContext();
        context.putInt(OK_ROWS, context.getInt(OK_ROWS, 0) + ok);
        context.putInt(DUP_ROWS, context.getInt(DUP_ROWS, 0) + dup);
    }
}
