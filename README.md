# gRPC + Tarantool KV (Java 17)

Рабочий прототип key-value сервиса на:
- Java 17
- gRPC (`grpc-java`, Netty)
- Tarantool `3.2.x`
- tarantool-java-sdk `1.5.0`

## Реализованный API

Сервис `kv.KvService`:
1. `Put(PutRequest) -> PutResponse`
2. `Get(GetRequest) -> GetResponse`
3. `Delete(DeleteRequest) -> DeleteResponse`
4. `Range(RangeRequest) -> stream RangeItem`
5. `Count(google.protobuf.Empty) -> CountResponse`

## Требования

- Java 17
- Docker (Docker Desktop)
- `grpcurl`

## Локальный запуск

1. Поднять Tarantool:

```bash
docker compose up -d
docker compose logs -f tarantool
```

2. Собрать проект:

```bash
./gradlew clean build
```

3. Запустить gRPC сервер:

```bash
./gradlew run
```

Сервер по умолчанию слушает `localhost:9090`.

## Запуск тестов

Интеграционные тесты используют:
- JUnit 5
- Testcontainers
- отдельный контейнер Tarantool 3.2
- реальный gRPC сервер + blocking stub

Запуск:

```bash
./gradlew test
```

## grpcurl: ручная проверка

Проверка reflection:

```bash
grpcurl -plaintext localhost:9090 list
grpcurl -plaintext localhost:9090 describe kv.KvService
```

`Put` (bytes):

```bash
grpcurl -plaintext -d '{"key":"k1","data":"AQID"}' \
  localhost:9090 kv.KvService/Put
```

`Get`:

```bash
grpcurl -plaintext -d '{"key":"k1"}' \
  localhost:9090 kv.KvService/Get
```

`Delete`:

```bash
grpcurl -plaintext -d '{"key":"k1"}' \
  localhost:9090 kv.KvService/Delete
```

`Count`:

```bash
grpcurl -plaintext -d '{}' \
  localhost:9090 kv.KvService/Count
```

`Range`:

```bash
grpcurl -plaintext -d '{"key":"a1","data":"QQ=="}' localhost:9090 kv.KvService/Put
grpcurl -plaintext -d '{"key":"a2","nullValue":"NULL_VALUE"}' localhost:9090 kv.KvService/Put
grpcurl -plaintext -d '{"key":"a3","data":"Qw=="}' localhost:9090 kv.KvService/Put

grpcurl -plaintext -d '{"keySince":"a1","keyTo":"a3"}' \
  localhost:9090 kv.KvService/Range
```

`Put/Get` для `null_value`:

```bash
grpcurl -plaintext -d '{"key":"k-null","nullValue":"NULL_VALUE"}' \
  localhost:9090 kv.KvService/Put

grpcurl -plaintext -d '{"key":"k-null"}' \
  localhost:9090 kv.KvService/Get
```

## Переменные окружения

- `GRPC_PORT` (default `9090`)
- `TARANTOOL_SPACE` (default `KV`)
- `TARANTOOL_HOST` (default `127.0.0.1`)
- `TARANTOOL_PORT` (default `3301`)

Пример:

```bash
GRPC_PORT=9191 TARANTOOL_SPACE=KV TARANTOOL_HOST=127.0.0.1 TARANTOOL_PORT=3301 ./gradlew run
```

## Вспомогательные команды

Можно использовать `Makefile`:

```bash
make up
make build
make run
make test
make down
```
