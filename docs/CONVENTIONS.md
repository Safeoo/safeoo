# Safeoo 코드·설계·테스트 규칙 (CONVENTIONS)

> 상태: ⓪ 초안(2026-12-11), 팀 합의 중. 변경은 PR로 합의한다.
> 코드를 쓰기 전에 읽는다. 요약은 `AGENTS.md` §5에 있다.
> 아래 Java 코드는 규칙을 보여주기 위한 **예시**다. 이름·시그니처는 실제 설계(①~④)에 맞춰 바꾼다.

---

## 1. 구조

### 1.1 패키지: `PROJECT_SPEC.md` §11 그대로

계층형 패키지를 따른다(명세 R-02: 기술 적용이 드러나는 소스 구조).

```
com.safeoo
├── config
├── scheduler
├── batch
│   ├── tasklet
│   └── ingest
├── pdf
├── ai          tool, config
├── domain
├── dao         MyBatis 매퍼
├── service
└── controller
```

목록에 없는 패키지가 필요하면 PR로 제안한다.

### 1.2 데이터 접근

- 거래 적재 Batch는 **SQL 중심**: `INSERT … ON CONFLICT DO NOTHING RETURNING` + 잔량 UPSERT (`PROJECT_SPEC.md` §10.3). 행마다 객체를 불러오지 않는다.
- LOT 추적, 대시보드, 재고 조회는 조회 SQL → DTO 직결.
- 명세와 같은 용어를 쓴다 (`txn_type` → `TxnType`, `recall_case` → `RecallCase…`).

---

## 2. 디자인 패턴: 쓸 자리가 있는 것만

### 2.1 거래 8종: enum에 부호·규칙

클래스 8개로 Strategy를 만들지 않는다.

```java
public enum TxnType {
    MATERIAL_RECEIPT(+1, true),
    PRODUCTION_CONSUME(-1, false),
    PRODUCTION_OUTPUT(+1, true),
    TRANSFER_OUT(-1, false),
    TRANSFER_IN(+1, false),
    DELIVERY(-1, false),
    RETURN(+1, false),
    DISPOSAL(-1, false);

    private final int sign;
    private final boolean createsLot;   // mfg_date·expiry_date 필수 (§7.1)

    TxnType(int sign, boolean createsLot) { this.sign = sign; this.createsLot = createsLot; }

    /** CSV의 qty(항상 > 0)를 재고 증감 qty_delta로 바꾼다. 출고는 음수. */
    public BigDecimal toDelta(BigDecimal qty) {
        return sign > 0 ? qty : qty.negate();
    }

    public boolean createsLot() { return createsLot; }
}
```

### 2.2 상태: enum에 허용 전이 표 + `transitTo(next)`

대상: 회수 건, 공고 후보, 공고 매칭(`match_status`), 차단 요청. 불가능한 전이는 예외, API에서는 409(`INVALID_STATE`).

```java
public enum RecallCaseStatus {
    REGISTERED, IN_PROGRESS, COMPLETED, CANCELLED;

    // §7.4: REGISTERED → IN_PROGRESS → COMPLETED; REGISTERED/IN_PROGRESS → CANCELLED
    private static final Map<RecallCaseStatus, Set<RecallCaseStatus>> ALLOWED = Map.of(
            REGISTERED,  Set.of(IN_PROGRESS, CANCELLED),
            IN_PROGRESS, Set.of(COMPLETED, CANCELLED),
            COMPLETED,   Set.of(),
            CANCELLED,   Set.of());

    public RecallCaseStatus transitTo(RecallCaseStatus next) {
        if (!ALLOWED.get(this).contains(next)) {
            throw new InvalidStateTransitionException(this, next);   // 예외 처리기에서 409
        }
        return next;
    }
}

// service: 상태를 바꾸는 곳은 반드시 transitTo를 거친다
@Transactional
public void changeStatus(long caseId, RecallCaseStatus target) {
    RecallCaseStatus current = recallCaseDao.findStatus(caseId).orElseThrow(NotFoundException::new);
    current.transitTo(target);
    recallCaseDao.updateStatus(caseId, target);
}
```

### 2.3 검증기 묶음

`RowValidator` 여러 개를 리스트로 주입받아 `ValidateProcessor`가 차례로 실행한다. **검증기마다 오류 코드 하나.**

```java
public interface RowValidator {
    Optional<RowError> validate(TxnRow row);
}

@Component
class UnitValidator implements RowValidator {          // 오류 코드: UNIT_MISMATCH
    public Optional<RowError> validate(TxnRow row) { ... }
}

@Component
class TxnTypeValidator implements RowValidator {       // 오류 코드: UNSUPPORTED_TYPE
    public Optional<RowError> validate(TxnRow row) { ... }
}

public class ValidateProcessor implements ItemProcessor<TxnRow, ValidTxn> {
    private final List<RowValidator> validators;       // Spring이 전부 주입

    public ValidTxn process(TxnRow row) {
        for (RowValidator v : validators) {
            v.validate(row).ifPresent(e -> { throw new RowValidationException(e); }); // Skip → ingest_error
        }
        return ValidTxn.from(row);
    }
}
```

### 2.4 외부 데이터 변환 (Adapter)

식약처 I0490 응답과 LLM 응답을 내부 객체로 바꾸는 일은 **변환 클래스 한 곳에서만** 한다. 외부 필드명(`PRDTNM`, `RTRVLDSUSE_SEQ` 등)이 service·controller 코드에 나오지 않게 한다.

```
I0490Client (HTTP) → I0490Row (외부 DTO, 필드명 그대로) → I0490NoticeMapper → RecallNotice
LLM 호출 → AiSummaryResponse (JSON 스키마 검증) → AiSummaryMapper → NoticeSummary
```

### 2.5 인터페이스 + 대체 구현

AI 기능(`NoticeSummarizer` 등)은 인터페이스 하나에 구현 셋을 둔다. `safeoo.ai.enabled=false`와 수동 대체(F06-05)에 쓴다.

```java
public interface NoticeSummarizer {
    SummaryResult summarize(RecallNotice notice);
}

@Component
@ConditionalOnProperty(name = "safeoo.ai.enabled", havingValue = "true")
class SpringAiNoticeSummarizer implements NoticeSummarizer { ... }    // AI 구현

@Component
@ConditionalOnProperty(name = "safeoo.ai.enabled", havingValue = "false")
class DisabledNoticeSummarizer implements NoticeSummarizer {         // AI 꺼짐 구현
    public SummaryResult summarize(RecallNotice n) { return SummaryResult.disabled(); }
}

// src/test: 고정 응답·실패를 흉내 내는 가짜
class FakeNoticeSummarizer implements NoticeSummarizer { ... }
```

### 2.6 금지

- 구현이 하나뿐인 인터페이스. 예외: 외부 경계(외부 API, LLM, 시간, 파일). MyBatis 매퍼 인터페이스는 프레임워크가 구현하므로 해당하지 않는다.
- `BaseService`, 제네릭 `BaseDao<T, ID>`
- 추상 팩토리, Visitor, 다단계 상속
- PR에 한 줄로 이유를 설명하지 못하는 패턴

---

## 3. 테스트

### 3.1 계층

| 계층 | 양 | 도구 | 대상 |
|---|---|---|---|
| 단위 | **가장 많이** | 순수 JUnit 5 (Spring 없음) | 거래 유형 규칙, 상태 전이, 검증기, AI 응답 검증기 |
| 배치 통합 | 규칙·시나리오마다 | spring-batch-test + 실제 PostgreSQL (Testcontainers 또는 Docker) | `transactionIngestJob`, `reconciliationJob`, `recallNoticeJob` |
| API | 권한·상태 | MockMvc | 권한 매트릭스(§3.2) 전 항목, 409 |
| AI 품질 | - | **테스트가 아니라 평가 스크립트** (`PROJECT_SPEC.md` §12.4) | Recall@5, 오탐률, 환각 ID |

### 3.2 DB·외부 API·시간

- **H2 등 메모리 DB 금지.** `ON CONFLICT`, `RETURNING`, `pg_trgm`은 H2에서 PostgreSQL과 다르게 동작한다.
- 테스트에서 **실제 외부 API를 호출하지 않는다.** I0490은 fixture JSON, LLM은 가짜 구현이나 고정 응답.
- 시간은 `Clock`을 주입한다(19:30 실행, 소비기한 임박 판정).

```java
var clock = Clock.fixed(Instant.parse("2026-12-14T10:30:00Z"), ZoneId.of("Asia/Seoul")); // 19:30 KST
```

### 3.3 무엇을 테스트하나: 커버리지 % 대신 규칙마다

- 상태마다 허용 전이와 금지 전이
- 검증 오류 코드마다 하나 이상
- `PROJECT_SPEC.md` §12.3 이상 시나리오 **각각**을 배치 통합 테스트로

### 3.4 배치 테스트

- 끝날 때 **불변식 SQL**을 확인한다(거래 합계 = 잔량, 음수 재고 0). 공통 헬퍼로 재사용한다.
- DB 정리는 **테스트 전 truncate**. chunk 커밋 때문에 `@Transactional` 롤백이 안 된다.

```java
@BeforeEach
void setUp() { dbCleaner.truncateAll(); }

@Test
@DisplayName("같은 파일을 두 번 받아도 재고는 한 번만 반영된다")
void ingest_sameFileTwice_appliedOnce() throws Exception {
    // given
    givenInbox("F01", "F01_20261214093000_000001.csv");
    // when
    launchIngest(); launchIngest();
    // then
    invariants.assertLedgerEqualsBalance();   // §12.2 거래 합계 = 잔량, 0행
    invariants.assertNoNegativeStock();       // §12.2 음수 재고 0
}
```

### 3.5 버그 수정과 merge

- 버그 수정은 **재현 테스트를 먼저** 추가한다.
- 실패 테스트나 `@Disabled`가 있으면 merge하지 않는다.

### 3.6 AI가 테스트를 쓸 때

- 통과시키려고 테스트를 고치지 않는다.
- 기대값을 구현에서 복사하지 않는다. **명세에서 계산한다.**
- 로직을 일부러 망가뜨리면 테스트가 실제로 실패하는지 가끔 확인한다.

### 3.7 형식

- 메서드명: `메서드_조건_결과`
- `@DisplayName`: 한국어 문장
- 본문: given / when / then 구분
- 테스트 데이터: 도메인별 `XxxFixtures`의 빌더

```java
class RecallCaseStatusTest {

    @Test
    @DisplayName("완료된 회수 건은 다시 진행 중으로 바꿀 수 없다")
    void transitTo_completedToInProgress_throws() {
        // given
        RecallCaseStatus completed = RecallCaseStatus.COMPLETED;
        // when / then
        assertThatThrownBy(() -> completed.transitTo(RecallCaseStatus.IN_PROGRESS))
                .isInstanceOf(InvalidStateTransitionException.class);
    }
}

// 행 데이터는 빌더로: TxnRowFixtures.aTxnRow().txnType(DELIVERY).qty("30").build()
```
