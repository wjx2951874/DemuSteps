# syntax=docker/dockerfile:1
FROM golang:1.26 AS build
WORKDIR /src

COPY go.mod go.sum ./
RUN go mod download

COPY . .
# modernc.org/sqlite 是纯 Go 实现，关掉 CGO 也能编，产物可以直接跑在 alpine 上。
RUN CGO_ENABLED=0 GOOS=linux go build -trimpath -ldflags="-s -w" -o /out/demupay ./cmd/demupay

FROM alpine:3.20
RUN apk add --no-cache ca-certificates tzdata \
 && adduser -D -u 10001 demupay
WORKDIR /app
COPY --from=build /out/demupay /app/demupay
RUN mkdir -p /app/data && chown -R demupay:demupay /app
USER demupay

ENV DEMUPAY_ADDR=:8080 \
    DEMUPAY_DB=/app/data/demupay.db \
    TZ=Asia/Shanghai

EXPOSE 8080
ENTRYPOINT ["/app/demupay"]