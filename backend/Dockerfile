FROM golang:1.24-alpine AS builder
WORKDIR /app
COPY go.mod ./
RUN go mod download
COPY . .
RUN CGO_ENABLED=0 GOOS=linux go build -o /docverse-server ./cmd/server

FROM alpine:3.21
RUN adduser -D -u 10001 docverse
USER docverse
WORKDIR /home/docverse
COPY --from=builder /docverse-server /usr/local/bin/docverse-server
EXPOSE 8080
ENTRYPOINT ["docverse-server"]
