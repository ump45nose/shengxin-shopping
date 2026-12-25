# 在仓库根目录先执行 ./gradlew :server:installDist，构建上下文为 server/
FROM eclipse-temurin:21-jre-jammy
ARG GIT_SHA=dev
ENV GIT_SHA=${GIT_SHA} LISTEN_HOST=container
WORKDIR /opt/shengxin
COPY build/install/server/lib/ lib/
EXPOSE 18330
ENTRYPOINT ["java", "-Xmx256m", "-cp", "lib/*", "app.shengxin.server.ServerKt"]
