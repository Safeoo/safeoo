# Safeoo (세이푸)

> 사업장마다 흩어진 생산·입출고·납품 데이터를 본사로 통합하고,
> 식약처 회수 공고가 나오면 **영향받는 자사 품목 → LOT → 재고 → 납품처**를 한 흐름으로 찾아내는 식품 회수 대응 시스템

`개발 중` · 2026-12-11 ~ 12-24 · 3인 팀

## 해결하려는 문제

가상의 중견 식품 제조기업 A사(공장 5곳, 물류센터 20곳, 품목 1,000종)는 사업장마다 시스템이 따로 돌아갑니다.

- 본사에서 전체 재고와 유통 이력을 한 번에 볼 수 없습니다.
- 위해식품 회수 공고가 나와도, 관련 원재료가 어느 완제품 LOT에 들어갔고 그 LOT가 지금 어디에 얼마나 있으며 어느 납품처로 나갔는지 파악이 늦습니다.

## 주요 기능

| 영역 | 내용 |
|---|---|
| 데이터 통합 | 사업장 거래 CSV를 Spring Batch로 주기 적재. 검증·표준화, 오류 행 격리, 중복 반영 방지 |
| 재고·추적 | 통합 재고, 소비기한 임박, 사업장 간 이동 불일치, LOT 정/역추적(원재료 ↔ 완제품 ↔ 납품처) |
| 회수 관리 | 식약처 회수 공고(Open API I0490) 매일 수집 → 자사 품목 후보 매칭 → 담당자 채택 → 회수 대상 LOT·납품처 산출 |
| AI 위험 분석 | Spring AI로 공고 요약, Tool Calling으로 자사 품목 후보 탐색과 근거 제시 |
| 보고서·운영 | 일일 위험 브리핑 PDF 자동 생성, 배치·파일·오류 모니터링 |

## 기술적으로 집중하는 것

세 명이 시스템 안정성을 한 축씩 맡아 기준을 세우고, 서로의 축을 교차 검증합니다. 아래 수치는 목표이며 측정 후 결과로 갱신합니다.

| 축 | 목표 |
|---|---|
| 처리 안정성 | 100만 건 초기 적재 30분 이내, 스케줄러 주기 실행, 같은 Job 동시 실행 방지, 배치 중에도 조회 API p95 2초 이내 |
| 데이터 정합성 | 재전송·재처리 후에도 중복 반영 0건, 거래 합계 = 재고 잔량, 음수 재고 0건, LOT 계보 누락 0건 |
| 장애 복구 | 적재 중 강제 종료 후 재시작해도 무중단 실행과 같은 결과, 외부 API·AI 실패 시 재시도와 수동 대체 |

**AI는 제안만 하고, 결정은 사람이 합니다.** AI에게는 읽기 전용 Tool만 주고, AI가 낸 품목 코드가 실제 조회 결과에 있었는지 서버가 검증합니다. AI가 실패하거나 꺼져 있어도 수동 검색으로 회수 업무가 이어집니다.

## 기술 스택

| 영역 | 기술 |
|---|---|
| Backend | Java 17, Spring Boot 4.1, Spring Batch 6, Spring Scheduler, MyBatis, Gradle |
| Database | PostgreSQL 18, Flyway |
| AI | Spring AI (OpenAI 호환) |
| PDF | Openhtmltopdf, Jsoup |
| Frontend | Vue 3, Vite |
| 데이터 생성 | Python 3.11 (가상 사업장 데이터 시뮬레이터) |
| 실행 환경 | Docker Compose |

## 팀

| 담당 | 안정성 책임 | 주요 개발 |
|---|---|---|
| 윤수 | 처리 안정성 | 데이터 설계, 개발 환경, 배치 적재·대량 처리, 운영 대시보드, 인증·권한 |
| 예원 | 데이터 정합성 | ERD·DB, 정합성 검증, 재고 관리, LOT 추적, 회수 관리 |
| 찬솔 | 장애 복구 | 식약처 API 연동, AI 요약·후보 매칭, 장애 복구, 위험 브리핑 PDF |

**개발 방식**: 명세(`PROJECT_SPEC.md`)를 기준으로 각자 AI 코딩 도구(Claude Code, Codex 등)로 구현하고, 모든 변경은 PR 교차 검수를 거칩니다. 설계 결정과 검증 결과는 `docs/logs/`에 기록합니다.

## 문서

| 문서 | 내용 |
|---|---|
| [PROJECT_SPEC.md](PROJECT_SPEC.md) | 요구사항 명세: 기능과 인수 조건, 데이터·API 계약, 의사결정 기록 |
| [docs/USE_CASE_DIAGRAM.md](docs/USE_CASE_DIAGRAM.md) | 유스케이스 다이어그램과 시스템 내부 흐름 |
| [docs/TEAM_PLAN.md](docs/TEAM_PLAN.md) | 개발 계획: 작업 순서, 역할 분담, 검수 방식 |
| [AGENTS.md](AGENTS.md) | 협업 규칙: Git·PR 규칙, AI 개발 지침 |
| [docs/CONVENTIONS.md](docs/CONVENTIONS.md) | 코드·설계·테스트 규칙 |
| [docs/logs/](docs/logs/) | 개발 기록: 설계 결정, 검증 결과, 트러블슈팅 |

## 저장소 구조

```
safeoo/
├── PROJECT_SPEC.md          요구사항 명세
├── AGENTS.md                협업 규칙·AI 개발 지침
├── CLAUDE.md                AGENTS.md를 불러오는 한 줄(Claude Code용)
├── .github/                 PR 템플릿
├── docs/
│   ├── CONVENTIONS.md  TEAM_PLAN.md  USE_CASE_DIAGRAM.md
│   ├── tasks/               담당별 현재 작업
│   └── logs/                담당별 개발 기록
├── backend/                 Spring Boot 애플리케이션
├── frontend/                Vue 3 화면 (빌드 결과를 backend가 제공)
├── simulator/               가상 사업장 데이터 생성기 (마스터 생성, 거래 생성은 예정)
├── docker/                  PostgreSQL 초기화 스크립트(앱 계정)
└── docker-compose.yml       PostgreSQL
```

## 실행 방법

JDK 17, Docker Desktop, Node.js 22 이상이 필요합니다.

```bash
cp .env.example .env          # DB_PASSWORD, DB_ADMIN_PASSWORD, DEMO_USER_PASSWORD 채우기
docker compose up -d          # PostgreSQL 18
cd backend
./gradlew bootRun             # http://localhost:8080/actuator/health
./gradlew test                # 테스트 (Docker DB 사용)
cd ../frontend
npm install
npm run dev                   # http://localhost:5173 (백엔드를 띄운 채)
```

자세한 명령은 [AGENTS.md](AGENTS.md) §7에 있습니다.
