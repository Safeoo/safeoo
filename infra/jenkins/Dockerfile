# 로컬 CI용 Jenkins. 백엔드 빌드는 JDK 17(Gradle 툴체인), 프론트는 Node 22가 필요하다.
# Jenkins 자체는 이미지 기본 JDK로 돌고, 빌드는 Jenkinsfile에서 JAVA_HOME=/opt/jdk17을 쓴다.
FROM jenkins/jenkins:lts-jdk21

USER root
COPY --from=eclipse-temurin:17-jdk /opt/java/openjdk /opt/jdk17
RUN apt-get update \
 && apt-get install -y --no-install-recommends ca-certificates curl gnupg \
 && curl -fsSL https://deb.nodesource.com/setup_22.x | bash - \
 && apt-get install -y --no-install-recommends nodejs \
 && rm -rf /var/lib/apt/lists/*
USER jenkins

COPY plugins.txt /usr/share/jenkins/ref/plugins.txt
RUN jenkins-plugin-cli --plugin-file /usr/share/jenkins/ref/plugins.txt
