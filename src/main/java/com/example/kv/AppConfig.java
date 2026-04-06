package com.example.kv;

public record AppConfig(
        int grpcPort,
        String tarantoolSpace
) {
    public static AppConfig fromEnv() {
        int grpcPort = Integer.parseInt(System.getenv().getOrDefault("GRPC_PORT", "9090"));
        String tarantoolSpace = System.getenv().getOrDefault("TARANTOOL_SPACE", "KV");
        return new AppConfig(grpcPort, tarantoolSpace);
    }
}
