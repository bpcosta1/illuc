# Build the distribution and web bundle once on the host. Both are portable.
FROM eclipse-temurin:21-jre-jammy@sha256:c49679030e6d840bd2ec87f6f0fe4bef44f788db4b80128c2b09f71563aa1a7f
WORKDIR /app
RUN install -d -o 10001 -g 10001 -m 0700 /run/illuc-secrets
COPY backend/build/install/illuc/ ./
COPY web/dist/ ./web/
COPY --chmod=0755 scripts/docker-entrypoint.sh /app/docker-entrypoint.sh
ARG VERSION=0.1.0-dev
ARG REPOSITORY=bpcosta1/illuc
ENV WEB_DIR=/app/web \
    ILLUC_VERSION=$VERSION \
    ILLUC_UPDATE_REPOSITORY=$REPOSITORY \
    ILLUC_DEFAULT_UPDATE_REPOSITORY=$REPOSITORY \
    ILLUC_SECRETS_DIR=/run/illuc-secrets
USER 10001:10001
EXPOSE 8080
ENTRYPOINT ["/app/docker-entrypoint.sh"]
