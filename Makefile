.PHONY: up down build run test clean

up:
	docker compose up -d

down:
	docker compose down

build:
	./gradlew clean build

run:
	./gradlew run

test:
	./gradlew test

clean:
	./gradlew clean
