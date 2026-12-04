FROM maven:3.9.9-eclipse-temurin-21@sha256:3a4ab3276a087bf276f79cae96b1af04f53731bec53fb2e651aca79e4b10211e AS build
WORKDIR /w
COPY pom.xml ./
RUN mvn -B -ntp -Dmaven.artifact.threads=5 -Dmaven.resolver.transport=wagon -Dmaven.wagon.http.retryHandler.count=5 -DincludeScope=runtime dependency:resolve
COPY src ./src
RUN mvn -B -ntp -Dmaven.artifact.threads=5 -Dmaven.resolver.transport=wagon -Dmaven.wagon.http.retryHandler.count=5 -Dmaven.test.skip=true -Djacoco.skip=true package

FROM eclipse-temurin:21-jre@sha256:6685f53f44eb3e4878625c6995e05384066e9d400df2eb18fcc7888740492ec7
RUN useradd --system --uid 10001 --no-create-home app \
    && mkdir -p /app/out && chown 10001:10001 /app/out
WORKDIR /app
COPY --from=build /w/target/bond-engine.jar /app/app.jar
ENV SPRING_PROFILES_ACTIVE=eval \
    JAVA_TOOL_OPTIONS="-XX:MaxRAMPercentage=75 -XX:+ExitOnOutOfMemoryError"
USER 10001
EXPOSE 8080
ENTRYPOINT ["java","-jar","/app/app.jar"]
