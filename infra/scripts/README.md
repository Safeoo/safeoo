# 배포·적재·부하 테스트 스크립트

`infra/terraform`으로 인프라를 만든 뒤, 저장소 루트에서 Git Bash로 실행한다. AWS CLI v2와 자격 증명, terraform(PATH 또는 `TERRAFORM=경로`)이 필요하다. 원격 작업은 SSH 없이 SSM으로 한다.

| 순서 | 스크립트 | 하는 일 |
|---|---|---|
| 1 | `deploy-backend.sh` | jar 빌드 → S3 → 앱 EC2 재시작 → ALB 헬스 확인. 첫 배포 때 Flyway가 테이블을 만든다 |
| 2 | `deploy-frontend.sh` | Vue 빌드(`data/frontend-dist`) → S3(assets 1년 캐시, 나머지 no-cache) → `/index.html` 무효화 |
| 3 | `load-data.sh start` → `status` → `finish` | 마스터 seed와 시뮬레이터 CSV를 1번 앱 EC2로 옮겨 앱 배치로 적재. `finish`는 적재가 끝났는지 먼저 확인하고(아니면 아무것도 바꾸지 않고 실패), 정합성 SQL이 어긋나도 실패. 성공했을 때만 RDS 스냅샷 |
| 4 | `deploy-monitoring.sh` | `infra/monitoring` 구성을 S3 → 모니터링 EC2에서 Prometheus·Grafana 실행. 수집 대상은 앱 EC2 사설 IP로 새로 만듦. Grafana 로그인을 켜고 `viewer` 계정을 맞춤(비밀번호는 Parameter Store `/safeoo/grafana/*`, 없으면 만듦). Grafana는 `https://<CloudFront>/grafana/`(운영 > 모니터링 탭). Jenkins `TARGET=monitoring`과 같음 |
| 5 | `run-loadtest.sh` | k6 스크립트를 S3로 올리고 부하 발생기에서 실행, 결과를 `data/loadtest/aws/`로 내려받음. 종료 코드는 k6 그대로(0 통과, 99 임계값 실패·자동 중단, 그 밖은 실행 오류). 실패해도 결과는 내려받음 |

- 1번 전에 앱 DB 계정과 비밀값을 만들어야 한다(`infra/terraform/README.md` §1, §3).
- 백엔드 테스트는 배포 스크립트에서 돌리지 않는다. 로컬 DB를 비우므로 PR 전에 따로 실행한다.
- 결과·빌드 산출물은 모두 `data/` 아래라 Git에 올라가지 않는다.

배포 후 확인(ARCHITECTURE.md §3):
- CloudFront 주소로 로그인, 화면 이동 후 새로고침해도 화면이 뜬다(SPA Function)
- 없는 API(`/api/nope`)는 HTML이 아니라 JSON 오류가 온다
- `run-loadtest.sh smoke`가 모두 통과
