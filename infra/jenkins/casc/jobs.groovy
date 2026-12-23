// 멀티브랜치 파이프라인: dev 브랜치와 PR만 빌드한다(작업 브랜치는 PR로 올라온 뒤).
// GitHub webhook 없이 2분마다 저장소를 확인한다(내 PC로 들어오는 연결이 필요 없음).
multibranchPipelineJob('safeoo') {
    displayName('Safeoo CI')
    branchSources {
        branchSource {
            source {
                github {
                    id('safeoo-github')
                    repoOwner('Safeoo')
                    repository('safeoo')
                    repositoryUrl('https://github.com/Safeoo/safeoo')
                    configuredByUrl(true)
                    credentialsId('github-token')
                    traits {
                        // 1: PR로 올라온 브랜치는 브랜치로 따로 빌드하지 않음
                        gitHubBranchDiscovery { strategyId(1) }
                        // 1: PR을 대상 브랜치(dev)와 합친 결과로 빌드
                        gitHubPullRequestDiscovery { strategyId(1) }
                        headWildcardFilter {
                            includes('dev PR-*')
                            excludes('')
                        }
                    }
                }
            }
        }
    }
    factory {
        workflowBranchProjectFactory {
            scriptPath('infra/jenkins/Jenkinsfile')
        }
    }
    triggers {
        periodicFolderTrigger { interval('2m') }
    }
    orphanedItemStrategy {
        discardOldItems { numToKeep(10) }
    }
}

// 배포(CD): 버튼으로만 실행한다(자동 실행 없음). 기본은 dev(BRANCH는 merge 전 확인용). AWS는 측정할 때만 띄우므로 apply → sync-aws.sh 후에 쓴다.
pipelineJob('safeoo-deploy') {
    displayName('Safeoo 배포 (AWS)')
    description('dev를 테스트·빌드해 AWS(앱 EC2, S3·CloudFront, 모니터링 EC2)에 배포한다. 먼저 terraform apply와 infra/jenkins/sync-aws.sh를 실행한다.')
    parameters {
        stringParam('BRANCH', 'dev', '배포할 브랜치. 평소에는 dev. merge 전 확인할 때만 작업 브랜치')
        choiceParam('TARGET', ['both', 'backend', 'frontend', 'monitoring'], '배포 대상: both(백엔드+프론트), backend, frontend, monitoring(Prometheus·Grafana)')
        booleanParam('RUN_TESTS', true, '배포 전에 백엔드·프론트 테스트를 돌린다(끄면 빌드만)')
    }
    logRotator { numToKeep(20) }
    definition {
        cpsScm {
            scm {
                git {
                    remote {
                        url('https://github.com/Safeoo/safeoo.git')
                        credentials('github-token')
                    }
                    branch('*/${BRANCH}')
                }
            }
            scriptPath('infra/jenkins/Jenkinsfile.deploy')
            // 경량 체크아웃은 브랜치 이름의 매개변수를 풀지 못해 전체 체크아웃을 쓴다
            lightweight(false)
        }
    }
}
