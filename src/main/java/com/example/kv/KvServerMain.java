package com.example.kv;

import io.grpc.Server;
import io.grpc.netty.shaded.io.grpc.netty.NettyServerBuilder;
import io.grpc.protobuf.services.ProtoReflectionService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.util.concurrent.TimeUnit;

public final class KvServerMain {
    private static final Logger log = LoggerFactory.getLogger(KvServerMain.class);

    private KvServerMain() {
    }

    public static void main(String[] args) throws IOException, InterruptedException {
        AppConfig config = AppConfig.fromEnv();
        TarantoolKvRepository repository = new TarantoolKvRepository(config.tarantoolSpace());

        Server server = NettyServerBuilder.forPort(config.grpcPort())
                .addService(new KvGrpcService(repository))
                .addService(ProtoReflectionService.newInstance())
                .build()
                .start();

        log.info("gRPC server started on port {}", config.grpcPort());
        log.info("Using Tarantool space '{}'", config.tarantoolSpace());

        Runtime.getRuntime().addShutdownHook(new Thread(() -> {
            log.info("Shutting down server...");
            server.shutdown();
            try {
                if (!server.awaitTermination(5, TimeUnit.SECONDS)) {
                    server.shutdownNow();
                }
            } catch (InterruptedException ignored) {
                server.shutdownNow();
                Thread.currentThread().interrupt();
            }
            repository.close();
        }));

        server.awaitTermination();
    }
}
