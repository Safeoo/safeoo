# 로컬 CI (Jenkins)

내 PC의 Docker에서 Jenkins를 띄워 **dev 브랜치와 PR**마다 백엔드 테스트, 프론트 테스트, 빌드를 돌린다. 결과는 GitHub PR에 체크(✓/✗)로 남는다.

- **들어오는 연결이 없다.** GitHub webhook 대신 Jenkins가 2분마다 저장소를 확인한다. 방화벽·포트 설정이 필요 없다.
- **내 PC가 켜져 있을 때만 돈다.** 꺼져 있던 동안의 변경은 다시 켜면 확인해서 돌린다.
- 화면은 http://localhost:8081 (127.0.0.1에만 열림. 앱 8080과 겹치지 않게)

| 파일 | 내용 |
|---|---|
| `Dockerfile` | Jenkins + JDK 17(백엔드 Gradle 툴체인) + Node 22(프론트) + 플러그인 |
| `plugins.txt` | 플러그인 목록 |
| `docker-compose.yml` | 실행 설정. 비밀값은 Docker secrets(`/run/secrets`)로만 넘김 |
| `casc/jenkins.yaml` | Jenkins 설정(Configuration as Code): 관리자 계정, 자격 증명, 실행기 1개 |
| `casc/jobs.groovy` | 멀티브랜치 파이프라인 `Safeoo CI`(dev와 `PR-*`만, 2분마다 확인) |
| `Jenkinsfile` | 파이프라인: 백엔드 테스트 → 프론트 테스트 → 빌드(jar 보관) |

## 처음 한 번

1. **로컬 DB를 띄운다**: 루트에서 `docker compose up -d`
2. **CI 전용 DB를 만든다**: 테스트가 DB를 비우므로 내가 쓰는 `safeoo`, `safeoo_test`와 나눈다.
   ```bash
   docker compose exec db sh -c 'psql -U "$POSTGRES_USER" -d postgres -c "CREATE DATABASE safeoo_ci OWNER \"$APP_DB_USER\"" && psql -U "$POSTGRES_USER" -d safeoo_ci -c "ALTER SCHEMA public OWNER TO \"$APP_DB_USER\""'
   ```
3. **GitHub 토큰을 만든다**: GitHub → Settings → Developer settings → Fine-grained tokens
   - Resource owner: `Safeoo`, Repository: `Safeoo/safeoo`만
   - 권한: Contents·Pull requests·Metadata **읽기**, Commit statuses **쓰기**(PR에 결과 표시)
   - 조직 설정에 따라 조직 관리자의 승인이 필요할 수 있다
4. **`infra/jenkins/.env`를 만든다**: `.env.example`을 복사해 `GITHUB_USER`, `GITHUB_TOKEN`, `JENKINS_ADMIN_PASSWORD`를 채운다. Git에 올라가지 않는다(`.gitignore`의 `.env`). DB 비밀번호는 루트 `.env`에서 읽는다.

## 실행

`infra/jenkins/`에서:

```bash
docker compose --env-file ../../.env --env-file .env up -d --build
```

- http://localhost:8081 → `admin` / `JENKINS_ADMIN_PASSWORD`
- `Safeoo CI`가 자동으로 만들어지고 저장소를 확인한다. 처음 확인이 끝나면 dev와 열린 PR을 하나씩 빌드한다.
- 끄기: `docker compose down` (빌드 기록·캐시까지 지우려면 `down -v`)
- 토큰·비밀번호를 바꿨으면 같은 `up -d` 명령을 다시 실행한다(설정을 다시 읽음).

## 파이프라인 (`Jenkinsfile`)

| 단계 | 명령 | 비고 |
|---|---|---|
| 백엔드 테스트 | `./gradlew test` | 실제 PostgreSQL(`host.docker.internal:5432/safeoo_ci`). 결과는 JUnit 보고서로 표시 |
| 프론트 테스트 | `npm ci && npm test` | |
| 빌드 | `npm run build` → `./gradlew bootJar` | 프론트가 jar 안에 들어간다. jar를 빌드 결과로 보관 |

- 빌드는 한 번에 하나만 돈다(테스트가 같은 DB를 비우므로).
- Gradle·npm 캐시는 Jenkins 홈(볼륨)에 둬서 두 번째 빌드부터 빨라진다.
- AI 설정(`SAFEOO_AI_ENABLED` 등)은 넘기지 않는다. 테스트는 기본값(AI 구현)을 전제로 가짜 서버를 쓰고 외부 API를 부르지 않는다. 끄면 AI 테스트 18개가 실패한다.

## 대상 브랜치

- **dev**와 **PR**만 빌드한다. PR은 dev와 합친 결과로 빌드한다(merge 뒤 깨지는지 미리 확인).
- 멀티브랜치는 `infra/jenkins/Jenkinsfile`이 있는 브랜치만 인식한다. 이 파일이 dev에 들어간 뒤 분기했거나 dev를 반영한 PR부터 빌드된다.

## 하지 않는 것 (다음 단계)

- AWS 배포(CD)는 아직 없다. 배포 스크립트(`infra/scripts/`)가 dev에 들어간 뒤 수동 실행 단계로 붙인다.
