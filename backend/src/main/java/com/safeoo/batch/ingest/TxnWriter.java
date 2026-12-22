package com.safeoo.batch.ingest;

import java.util.ArrayList;
import java.util.Comparator;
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
import com.safeoo.dao.IngestTxnDao.InsertedTxn;
import com.safeoo.dao.IngestTxnDao.LotId;
import com.safeoo.dao.IngestTxnDao.LotKey;
import com.safeoo.dao.IngestTxnDao.NewLot;
import com.safeoo.dao.IngestTxnDao.ProductionKey;
import com.safeoo.dao.IngestTxnDao.TxnInsert;
import com.safeoo.domain.ingest.RowErrorCode;
import com.safeoo.domain.ingest.TxnType;

/**
 * 거래 적재 Writer (F02-03, F02-04, PROJECT_SPEC §10.3). chunk 하나가 한 트랜잭션이다.
 * <ol>
 *   <li>LOT: 새 LOT를 만드는 유형(입고·생산)의 LOT를 먼저 만들고, chunk의 LOT ID를 한 번에 찾는다</li>
 *   <li>원장: {@code INSERT … ON CONFLICT DO NOTHING RETURNING}. 돌려받은 행만 새 거래다</li>
 *   <li>잔량: 새 거래만 (site, lot)별로 합산해 UPSERT. 원장과 같은 트랜잭션이라 둘 중 하나만 반영되는 일이 없다</li>
 * </ol>
 * ⑩에서 1과 2 사이에 판정 단계(TXN_CONFLICT 내용 비교, NEGATIVE_STOCK 잔량 누적)가 들어간다.
 * 원장에 이미 있는 거래 ID는 지금은 중복(dup_rows)으로만 센다.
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
        List<? extends ValidTxn> items = chunk.getItems();
        Map<LotKey, Long> lotIds = resolveLots(items);

        List<TxnInsert> inserts = new ArrayList<>(items.size());
        for (ValidTxn txn : items) {
            Long lotId = lotIds.get(new LotKey(txn.itemId(), txn.lotNo()));
            if (lotId == null) {
                // 입고·생산이 아닌 거래가 아직 없는 LOT를 가리킴(지연 도착 등). 정식 규칙은 ⑩에서 정한다
                errorDao.insert(new NewIngestError(fileId, txn.lineNo(), txn.rawLine(),
                        RowErrorCode.UNKNOWN_CODE.name(), "미등록 LOT: " + txn.lotNo()));
                continue;
            }
            inserts.add(txn.toInsert(lotId, fileId));
        }

        List<InsertedTxn> inserted = inserts.isEmpty() ? List.of() : txnDao.insertTxns(inserts);
        if (!inserted.isEmpty()) {
            txnDao.upsertBalances(sumBySiteAndLot(inserted));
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
        count(inserted.size(), inserts.size() - inserted.size());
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
