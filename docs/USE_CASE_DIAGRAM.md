# Safeoo 유스케이스 다이어그램

> 파생 문서: 원본은 `PROJECT_SPEC.md` §3(액터)과 §6(유스케이스). 수정은 원본에서 먼저 한다.
>
> **표현 방식**: Mermaid에는 UML 유스케이스 전용 문법이 없어 일반 `flowchart`로 UML 구조를 흉내 냈다. 표기 규칙은 아래와 같다.
> - 사각형 노드는 액터다.
> - 둥근(stadium) 노드는 유스케이스다.
> - `Safeoo 본사 업무 시스템` 서브그래프가 시스템 경계다.
> - 실선은 액터와 유스케이스의 연관이다.
> - 점선 라벨 `include`/`extend`는 UML의 «include»/«extend» 관계다. 화살표 방향은 UML과 같다: include는 기본 UC에서 포함 UC로, extend는 확장 UC에서 기본 UC로 향한다.

## 1. 다이어그램

```mermaid
flowchart LR
    INV["👤 재고관리 담당자"]
    QA["👤 품질관리 담당자"]
    ADM["👤 시스템 관리자"]

    subgraph SYS["Safeoo 본사 업무 시스템"]
        direction TB
        UC01(["UC-01 로그인·로그아웃"])
        UC02(["UC-02 통합 재고 조회"])
        UC03(["UC-03 소비기한 임박 재고 확인"])
        UC04History(["UC-04 재고 변동 이력 조회"])
        UC04Mismatch(["UC-04 이동 불일치 조회"])
        UC05(["UC-05 LOT 생산·유통 및 납품 추적"])
        UC06(["UC-06 회수 공고·후보 정보 조회"])
        UC07(["UC-07 위험 후보 검토"])
        UC08(["UC-08 AI 영향 분석 요청"])
        UC09Read(["UC-09 회수 건 조회"])
        UC09(["UC-09 회수 건 등록·관리"])
        UC10(["UC-10 출고 차단 요청"])
        UC11(["UC-11 위험 브리핑 보고서 열람"])
        UC12Dashboard(["UC-12 대시보드 조회"])
        UC12Batch(["UC-12 배치 모니터링"])
        UC13(["UC-13 배치 수동 실행·오류 재처리"])
        UC14(["UC-14 사업장 거래 데이터 제공"])
        UC15(["UC-15 회수 공고 제공"])
    end

    SITE["🖥 가상 사업장 시스템<br/>(Python Simulator)"]
    MFDS["🖥 식약처 Open API (I0490)"]
    LLM["🖥 LLM 제공자"]

    INV --- UC01
    INV --- UC02
    INV --- UC03
    INV --- UC04History
    INV --- UC04Mismatch
    INV --- UC05
    INV --- UC12Dashboard

    QA --- UC01
    QA --- UC02
    QA --- UC05
    QA --- UC06
    QA --- UC07
    QA --- UC08
    QA --- UC09Read
    QA --- UC09
    QA --- UC10
    QA --- UC11
    QA --- UC12Dashboard

    ADM --- UC01
    ADM --- UC02
    ADM --- UC03
    ADM --- UC04Mismatch
    ADM --- UC05
    ADM --- UC06
    ADM --- UC09Read
    ADM --- UC11
    ADM --- UC12Dashboard
    ADM --- UC12Batch
    ADM --- UC13

    UC07 -. include .-> UC06
    UC09 -. include .-> UC05
    UC08 -. extend .-> UC07
    UC10 -. extend .-> UC09

    UC14 --- SITE
    UC10 --- SITE
    UC15 --- MFDS
    UC15 --- LLM
    UC08 --- LLM
```

> UC-14와 UC-15는 외부 시스템이 시작하는 것처럼 표현했다. 실제로는 시스템 내부 Scheduler가 주기적으로 파일을 읽거나 API를 호출한다. Scheduler·Spring Batch·DB·AI 모듈은 내부 구성요소라 액터로 그리지 않았고, 상세 흐름은 아래 3절(SF-01~03)에 정리했다.

관리자에게 임박·불일치·LOT/납품 추적·공고/후보·회수 건은 읽기 전용이다. 대시보드 카드는 `PROJECT_SPEC.md` §9.1의 역할별 권한을 적용한다.

## 2. 액터-유스케이스-기능 매핑

| UC ID | 유스케이스 | 주 액터 | 보조 액터 | 기능 ID | 관계 |
|---|---|---|---|---|---|
| UC-01 | 로그인·로그아웃 | 재고관리, 품질관리, 관리자 | - | F08-01, F08-02 | - |
| UC-02 | 통합 재고 조회 | 재고관리, 품질관리, 관리자 | - | F03-01, F03-02, F03-06 | - |
| UC-03 | 소비기한 임박 재고 확인 | 재고관리, 관리자(읽기 전용) | - | F03-03 | - |
| UC-04 | 재고 변동·이동 불일치 확인 | 변동 이력: 재고관리 / 이동 불일치: 재고관리, 관리자(읽기 전용) | - | F03-04, F03-05 | - |
| UC-05 | LOT 생산·유통 및 납품 추적 | 재고관리, 품질관리, 관리자(읽기 전용) | - | F04-01, F04-02, F04-03 | - |
| UC-06 | 회수 공고·후보 정보 조회 | 품질관리, 관리자(읽기 전용) | - | F05-02, F06-01 | - |
| UC-07 | 위험 후보 검토 | 품질관리 | - | F05-03, F06-02, F06-04, F06-05 | UC-06 include |
| UC-08 | AI 영향 분석 요청 (SHOULD) | 품질관리 | LLM 제공자 | F06-03 | UC-07 extend (근거가 부족할 때) |
| UC-09 | 회수 건 조회·등록·관리 | 조회: 품질관리, 관리자(읽기 전용) / 등록·관리: 품질관리 | - | F05-04, F05-05, F05-07 | UC-05 include |
| UC-10 | 출고 차단 요청 (SHOULD) | 품질관리 | 가상 사업장 시스템 | F05-06, F01-08 | UC-09 extend (출고 중인 대상 LOT가 있을 때) |
| UC-11 | 위험 브리핑 보고서 열람 | 품질관리, 관리자 | - | F09-02 | - |
| UC-12 | 대시보드 조회·배치 모니터링 | 대시보드: 세 역할(§9.1 카드 권한 적용) / 배치 모니터링: 관리자 | - | F07-01, F07-02 | - |
| UC-13 | 배치 수동 실행·오류 재처리 | 관리자 | - | F07-03, F02-06 | - |
| UC-14 | 사업장 거래 데이터 제공 | 가상 사업장 시스템 | - | F01-01~05, F02-01~05, F02-07, F02-08, F03-05 | SF-01 |
| UC-15 | 회수 공고 제공 | 식약처 Open API | LLM 제공자 | F05-01, F05-03, F06-01, F06-02, F06-06, F09-01 | SF-02 |

**기능 커버리지 점검**: F01~F09의 MUST·SHOULD 세부 기능은 모두 하나 이상의 UC 또는 SF에 매핑했다. 예외는 다음 두 건이다.
- F01-06·F01-07(공고 연결 데이터·정답 라벨 생성)은 개발·평가용 데이터를 만드는 작업이라 유스케이스에서 뺐다. 시뮬레이터 확장 작업(⑩ 3-2)에서 다룬다.
- COULD·제외로 분류한 F07-04와 F08-03은 다이어그램에 넣지 않았다.

## 3. 시스템 내부 흐름 (유스케이스 보완)

```mermaid
flowchart TD
    subgraph SF01["SF-01 거래 적재 (Scheduler 주기 실행)"]
        A1[inbox 스캔: .done 확인·해시·행 수] --> A2{파일 중복/충돌?}
        A2 -- 신규 --> A3[transactionIngestJob: 검증·표준화·적재·재고 반영]
        A2 -- 중복 --> A9[DUPLICATE_FILE 기록]
        A2 -- 충돌 --> A8[REJECTED]
        A3 --> A4[오류 행 ingest_error 격리]
        A3 --> A5[reconciliationJob: 이동 매칭·최신성·seq 누락]
    end
    subgraph SF02["SF-02 공고 처리 (매일 19:30)"]
        B1[I0490 증분 수집 CHNG_DT] --> B2[신규/변경 upsert]
        B2 --> B3[규칙 매칭: 바코드·품목제조보고번호]
        B3 --> B4[AI 요약]
        B4 --> B5[AI 후보 매칭 - 미매칭 공고만]
        B5 --> B6[위험 브리핑 PDF 생성]
    end
    subgraph SF03["SF-03 차단 요청 ACK 수집 (SHOULD)"]
        C1[outbox 요청 파일] --> C2[Simulator ACK 파일] --> C3[block_request ACKED/FAILED]
    end
```
