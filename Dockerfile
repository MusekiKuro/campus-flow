FROM node:24.21.0-bookworm-slim@sha256:0e0ff40c39bc087845bfb27465a0df4ea419520094bc35842ff83dd8cbe6f9b6 AS ui-build
WORKDIR /workspace
COPY package.json package-lock.json ./
RUN npm ci
COPY . .
RUN npm run build:ui

FROM maven:3.9.16-eclipse-temurin-21@sha256:99e61abcff91a9b1333463bd8451fb18495d6eba9250ac66a338b518f8278320 AS app-build
WORKDIR /workspace
COPY . .
COPY --from=ui-build /workspace/target/classes/static /workspace/target/classes/static
RUN ./mvnw -ntp --batch-mode -Pprod,!webapp -DskipTests -Dskip.npm=true -Dskip.installnodenpm=true package

FROM eclipse-temurin:21.0.12_8-jre-noble@sha256:86883d2dc1d0e57d4fb2c539f5fd3a2155749c0bdcdccb9cb452828bdc8b0caf AS app
WORKDIR /app
RUN mkdir -p /var/lib/campusflow/attachments && chown 10001:10001 /var/lib/campusflow/attachments
COPY --from=app-build --chown=10001:10001 /workspace/target/campusflow-0.0.1-SNAPSHOT.jar /app/campusflow.jar
ENV CAMPUSFLOW_ATTACHMENTS_DIR=/var/lib/campusflow/attachments
USER 10001:10001
EXPOSE 8080
ENTRYPOINT ["java", "-jar", "/app/campusflow.jar"]

FROM node:24.21.0-bookworm-slim@sha256:0e0ff40c39bc087845bfb27465a0df4ea419520094bc35842ff83dd8cbe6f9b6 AS gateway
WORKDIR /workspace
COPY scripts/notification-mail-fixture/server.mjs ./scripts/notification-mail-fixture/server.mjs
COPY scripts/notification-mail-fixture/src/ ./scripts/notification-mail-fixture/src/
ENV MAIL_FIXTURE_PORT=8787
USER node
CMD ["node", "scripts/notification-mail-fixture/server.mjs"]

FROM node:24.21.0-bookworm-slim@sha256:0e0ff40c39bc087845bfb27465a0df4ea419520094bc35842ff83dd8cbe6f9b6 AS preview
WORKDIR /workspace
COPY scripts/mailpit-preview/preview.mjs scripts/mailpit-preview/server.mjs ./scripts/mailpit-preview/
RUN install -d -o node -g node /var/lib/mailpit-preview
USER node
CMD ["node", "scripts/mailpit-preview/server.mjs"]
