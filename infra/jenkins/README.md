# 로컬 CI (Jenkins)

내 PC의 Docker에서 Jenkins를 띄워 **dev 브랜치와 PR**마다 백엔드 테스트, 프론트 테스트, 빌드를 돌린다. 결과는 GitHub PR에 체크(✓/✗)로 남는다.

- **들어오는 연결이 없다.** GitHub webhook 대신 Jenkins가 2분마다 저장소를 확인한다. 방화벽·포트 설정이 필요 없다.
- **내 PC가 켜져 있을 때만 돈다.** 꺼져 있던 동안의 변경은 다시 켜면 확인해서 돌린다.
- 화면은 http://localhost:8081 (127.0.0.1에만 열림. 앱 8080과 겹치지 않게)

## 구성

```
jenkins (컨트롤러) ── SSH ──> agent (빌드 에이전트) ── 내부 네트워크 ──> ci-db (CI 전용 PostgreSQL)
 화면·GitHub 확인·PR 체크       빌드·테스트만                          테스트 전용 계정 safeoo_ci
 실행기 0개(빌드 안 함)          비밀값 없음                            PC 포트로 열리지 않음, 메모리(tmpfs)
```

- **개발 DB(루트 `docker-compose.yml`)와 연결하지 않는다.** 개발 DB가 꺼져 있어도 CI는 돌고, Jenkins는 개발 계정 비밀번호를 모른다.
- **빌드는 에이전트에서만 돈다.** 에이전트에는 비밀값이 없다. CI DB 비밀번호는 백엔드 테스트 단계에서만 환경 변수로 받는다. GitHub 토큰은 저장소를 내려받을 때만 잠깐 쓰이고 빌드 명령에는 넘어가지 않는다.
- **비밀값은 컨트롤러에만** Docker secrets(`/run/secrets` 파일)로 들어가고, 컨테이너 환경 변수에는 없다.

| 파일 | 내용 |
|---|---|
| `Dockerfile` | 컨트롤러: Jenkins + 플러그인 |
| `Dockerfile.agent` | 빌드 에이전트: SSH 에이전트 + JDK 17(백엔드 Gradle 툴체인) + Node 22(프론트) |
| `plugins.txt` | 플러그인 목록 |
| `docker-compose.yml` | 세 컨테이너와 네트워크. `ci-db`는 에이전트만 닿는 내부 네트워크에 둔다 |
| `ci-db-init/` | CI DB 초기화: 테스트 계정 `safeoo_ci`를 만들어 DB 소유자로 지정(개발 DB의 앱 계정과 같은 권한 범위) |
| `init-secrets.sh` | 에이전트 SSH 키와 CI DB 비밀번호를 `secrets/`에 만든다(Git 제외) |
| `casc/jenkins.yaml` | Jenkins 설정(Configuration as Code): 관리자 계정, 자격 증명, 빌드 에이전트 |
| `casc/jobs.groovy` | 멀티브랜치 파이프라인 `Safeoo CI`(dev와 `PR-*`만, 2분마다 확인), 배포 작업 `Safeoo 배포 (AWS)` |
| `Jenkinsfile` | 파이프라인: 백엔드 테스트 → 프론트 테스트 → 빌드(jar 보관) |
| `Jenkinsfile.deploy` | 배포 작업(수동): 테스트 → 빌드 → AWS 배포 → 확인 |
| `sync-aws.sh` | AWS 자격 증명 사본과 Terraform 출력값을 `secrets/`에 넣고 컨트롤러에 반영 |

## 처음 한 번

1. **GitHub 토큰을 만든다**: GitHub → Settings → Developer settings → Fine-grained tokens
   - Resource owner: `Safeoo`, Repository: `Safeoo/safeoo`만
   - 권한: Contents·Pull requests·Metadata **읽기**, Commit statuses **쓰기**(PR에 결과 표시)
   - 조직 설정에 따라 조직 관리자의 승인이 필요할 수 있다
2. **`infra/jenkins/.env`를 만든다**: `.env.example`을 복사해 `GITHUB_USER`, `GITHUB_TOKEN`, `JENKINS_ADMIN_PASSWORD`를 채운다. Git에 올라가지 않는다(`.gitignore`의 `.env`).
3. **나머지 비밀값을 만든다**: `./init-secrets.sh` (Git Bash). 에이전트 SSH 키와 CI DB 비밀번호를 `secrets/`에 무작위로 만들고 화면에 출력하지 않는다. 이미 있으면 건드리지 않는다.

## 실행

`infra/jenkins/`에서:

```bash
docker compose up -d --build
```

- http://localhost:8081 → `admin` / `JENKINS_ADMIN_PASSWORD`
- `Safeoo CI`가 자동으로 만들어지고 저장소를 확인한다. 처음 확인이 끝나면 dev와 열린 PR을 하나씩 빌드한다.
- 에이전트 연결 확인: 화면의 **Jenkins 관리 → Nodes**에서 `build-agent`가 온라인이면 정상
- 끄기: `docker compose down` (빌드 기록·캐시까지 지우려면 `down -v`). CI DB는 메모리라 내리면 비워진다.
- 토큰·비밀번호를 바꿨으면 같은 `up -d` 명령을 다시 실행한다(설정을 다시 읽음).

## 파이프라인 (`Jenkinsfile`)

| 단계 | 명령 | 비고 |
|---|---|---|
| 백엔드 테스트 | `./gradlew test` | 실제 PostgreSQL(`ci-db:5432/safeoo_ci`, 계정 `safeoo_ci`). 결과는 JUnit 보고서로 표시 |
| 프론트 테스트 | `npm ci && npm test` | |
| 빌드 | `npm run build` → `./gradlew bootJar` | 프론트가 jar 안에 들어간다. jar를 빌드 결과로 보관 |

- 빌드는 한 번에 하나만 돈다(에이전트 실행기 1개). 테스트가 같은 CI DB를 비우므로 PR끼리 섞이지 않게 하려는 것이다. 실행기를 늘리려면 빌드마다 DB를 따로 두는 방식을 먼저 검토한다.
- CI DB 연결 한도는 300이다. 테스트가 설정이 다른 Spring 컨텍스트를 캐시해 두고 각자 커넥션 풀을 잡아서 기본값(100)으로는 모자란다.
- Gradle·npm 캐시는 에이전트 볼륨(`agent-cache`)에 둬서 두 번째 빌드부터 빨라진다.
- AI 설정(`SAFEOO_AI_ENABLED` 등)은 넘기지 않는다. 테스트는 기본값(AI 구현)을 전제로 가짜 서버를 쓰고 외부 API를 부르지 않는다. 끄면 AI 테스트 18개가 실패한다.

## 대상 브랜치

- **dev**와 **PR**만 빌드한다. PR은 dev와 합친 결과로 빌드한다(merge 뒤 깨지는지 미리 확인).
- 멀티브랜치는 `infra/jenkins/Jenkinsfile`이 있는 브랜치만 인식한다. 이 파일이 dev에 들어간 뒤 분기했거나 dev를 반영한 PR부터 빌드된다.

## 배포 (CD, `Jenkinsfile.deploy`)

`Safeoo 배포 (AWS)`(`safeoo-deploy`)는 **버튼으로만** 실행한다. AWS는 측정할 때만 띄우므로, merge했다고 자동으로 배포하지 않는다. 배포 절차는 로컬에서 쓰던 `infra/scripts/deploy-backend.sh`, `deploy-frontend.sh`를 그대로 실행한다.

**AWS를 띄울 때마다 한 번** (Git Bash, `infra/jenkins`에서)
```bash
./sync-aws.sh
```
- **값 채우기:** `secrets/aws_credentials`에 `~/.aws/credentials` 사본을, `secrets/tf_outputs.json`에 `terraform output -json` 결과를 넣는다. 값은 화면에 출력하지 않는다.
- **반영:** 컨트롤러를 다시 만들어 Jenkins 자격 증명에 반영한다. 빌드 에이전트와 CI DB는 그대로 둔다.
- **destroy한 뒤:** 출력값이 옛 값으로 남는다. 다시 apply하면 `sync-aws.sh`를 다시 실행한다.

**실행:** Jenkins 화면 → `Safeoo 배포 (AWS)` → Build with Parameters

| 매개변수 | 기본값 | 내용 |
|---|---|---|
| `BRANCH` | `dev` | 배포할 브랜치. merge 전에 확인할 때만 작업 브랜치를 넣는다 |
| `TARGET` | `both` | `both`(백엔드+프론트), `backend`, `frontend`, `monitoring`(Prometheus·Grafana 구성, 빌드 없음) |
| `RUN_TESTS` | 켬 | 배포 전에 백엔드·프론트 테스트를 돌린다 |

| 단계 | 내용 |
|---|---|
| 백엔드 테스트, 프론트 준비 | CI와 같다(`RUN_TESTS`를 끄면 테스트만 건너뜀) |
| 백엔드 빌드 | `./gradlew bootJar`. 프론트는 S3에서 서빙하므로 jar에 넣지 않는다 |
| 배포 | `deploy-backend.sh --skip-build`(jar → S3 → 앱 EC2 재시작 → ALB 정상 확인), `deploy-frontend.sh`(빌드 → S3 → `/index.html` 무효화), `deploy-monitoring.sh`(`monitoring`일 때) |
| 확인 | CloudFront 경유로 화면 200, 인증 없는 API 401, Grafana `/grafana/api/health` 200 |

- **AWS 자격 증명:** 기존 자격 증명(`~/.aws/credentials`)을 그대로 쓴다. 컨트롤러에는 Docker secret으로 들어가고, 빌드 에이전트는 **배포 단계에서만** 파일로 받는다(`withCredentials`). 테스트·빌드 단계와 에이전트 이미지에는 없다.
- **Terraform 출력값:** 스크립트는 `TF_OUTPUTS_FILE`이 있으면 `terraform` 대신 그 파일에서 출력값을 읽는다. 에이전트에는 Terraform 상태가 없기 때문이다. 로컬에서 직접 실행하면 전처럼 `terraform output`을 쓴다.
- **AWS가 꺼져 있을 때:** 출력값이 비어 있다는 메시지를 남기고 배포 단계에서 멈춘다.
- **배포 작업이 목록에 없을 때:** 이 작업을 처음 만드는 재시작에서, Jenkins가 작업 목록을 읽는 시점과 겹쳐 화면에 안 보일 수 있다(설정 파일은 만들어짐). **Jenkins 관리 → Configuration as Code → Reload existing configuration**을 누르면 나타난다. 그 뒤 재시작부터는 정상이다.
- **백엔드 배포 확인:** 재시작 직후에는 ALB가 아직 이전 상태(healthy)로 보고 있다. 그래서 스크립트가 먼저 앱 EC2 안에서 새 프로세스의 health가 `UP`이 될 때까지 기다리고(최대 5분), 그다음 ALB를 확인한다.

## 하지 않는 것 (다음 단계)

- 모니터링 배포(`deploy-monitoring.sh`), 데이터 적재(`load-data.sh`)는 배포 작업에 넣지 않았다. 측정 준비 단계라 로컬에서 실행한다.
