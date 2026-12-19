FROM golang:1.23-alpine AS builder
WORKDIR /src
COPY go.mod ./
COPY cmd ./cmd
COPY internal ./internal
RUN CGO_ENABLED=0 GOOS=linux go build -trimpath -ldflags="-s -w" -o /out/instaflow-server ./cmd/server

FROM alpine:3.20
RUN apk add --no-cache ffmpeg ca-certificates && \
    addgroup -S instaflow && adduser -S instaflow -G instaflow && \
    mkdir -p /tmp/instaflow-media && chown -R instaflow:instaflow /tmp/instaflow-media
USER instaflow
WORKDIR /app
COPY --from=builder /out/instaflow-server /app/instaflow-server
EXPOSE 8080
ENV GO_SERVER_ADDR=":8080" TEMP_DIR="/tmp/instaflow-media"
ENTRYPOINT ["/app/instaflow-server"]
