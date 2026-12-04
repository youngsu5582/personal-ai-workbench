# syntax=docker/dockerfile:1

FROM node:22-alpine AS frontend
WORKDIR /frontend
COPY frontend/package*.json ./
RUN npm ci
COPY frontend/ ./
RUN npm run build

FROM eclipse-temurin:21-jdk AS build
WORKDIR /workspace

COPY gradlew settings.gradle.kts build.gradle.kts ./
COPY gradle ./gradle
RUN chmod +x ./gradlew

COPY module-authserver ./module-authserver
COPY src ./src
COPY --from=frontend /frontend/dist ./frontend/dist
RUN ./gradlew bootJar --no-daemon \
    && find build/libs -maxdepth 1 -type f -name '*.jar' -not -name '*-plain.jar' -exec cp {} /tmp/app.jar \;

FROM eclipse-temurin:21-jre
WORKDIR /app

# 결과 이미지의 썸네일을 libvips 명령어 프로그램(vipsthumbnail)으로 만든다 — VipsImageResizer.
# 앱과 같은 컨테이너라 메모리 한도를 나눠 쓴다. 그래서 앱은 한 번에 하나만 실행한다.
RUN apt-get update \
    && apt-get install -y --no-install-recommends libvips-tools \
    && rm -rf /var/lib/apt/lists/*

RUN useradd --system --create-home --uid 10001 workbench \
    && mkdir -p /app/var/assets \
    && chown -R workbench:workbench /app
COPY --from=build --chown=workbench:workbench /tmp/app.jar /app/app.jar

USER 10001:10001
EXPOSE 8080

ENTRYPOINT ["java", "-XX:MaxRAMPercentage=75", "-jar", "/app/app.jar"]
