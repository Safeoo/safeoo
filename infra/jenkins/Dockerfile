# 로컬 CI 컨트롤러. 화면·GitHub 확인·PR 체크 표시만 하고 빌드는 하지 않는다(실행기 0개).
# 빌드 도구(JDK 17, Node 22)는 빌드 에이전트(Dockerfile.agent)에만 있다.
FROM jenkins/jenkins:lts-jdk21

COPY plugins.txt /usr/share/jenkins/ref/plugins.txt
RUN jenkins-plugin-cli --plugin-file /usr/share/jenkins/ref/plugins.txt
