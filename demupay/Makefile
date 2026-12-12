.PHONY: build run test fmt vet clean docker

BIN=demupay

build:
	CGO_ENABLED=0 go build -trimpath -ldflags="-s -w" -o $(BIN) ./cmd/demupay

run:
	go run ./cmd/demupay

test:
	go test ./... -count=1

fmt:
	go fmt ./...

vet:
	go vet ./...

docker:
	docker compose up -d --build

clean:
	rm -f $(BIN)