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
