package com.example.kv;

import com.example.kv.proto.CountResponse;
import com.example.kv.proto.DeleteRequest;
import com.example.kv.proto.DeleteResponse;
import com.example.kv.proto.GetRequest;
import com.example.kv.proto.GetResponse;
import com.example.kv.proto.KvServiceGrpc;
import com.example.kv.proto.PutRequest;
import com.example.kv.proto.PutResponse;
import com.example.kv.proto.RangeItem;
import com.example.kv.proto.RangeRequest;
import com.google.protobuf.ByteString;
import com.google.protobuf.Empty;
import com.google.protobuf.NullValue;
import io.grpc.ManagedChannel;
import io.grpc.Status;
import io.grpc.StatusRuntimeException;
import io.grpc.netty.shaded.io.grpc.netty.NettyServerBuilder;
import io.grpc.protobuf.services.ProtoReflectionService;
import io.grpc.Server;
import io.tarantool.client.box.TarantoolBoxClient;
import io.tarantool.client.factory.TarantoolFactory;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.MountableFile;
import org.testcontainers.containers.wait.strategy.Wait;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

@Testcontainers
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class KvServiceIntegrationTest {
    private static final String SPACE = "KV_TEST";

    @Container
    @SuppressWarnings("resource")
    static GenericContainer<?> tarantool = new GenericContainer<>("tarantool/tarantool:3.2")
            .withExposedPorts(3301)
            .withCopyFileToContainer(
                    MountableFile.forClasspathResource("tarantool/init.lua"),
                    "/opt/tarantool/init.lua"
            )
            .withCommand("tarantool", "/opt/tarantool/init.lua")
            .waitingFor(Wait.forLogMessage(".*Tarantool KV initialized.*", 1))
            .withStartupTimeout(Duration.ofSeconds(30));

    private TarantoolBoxClient adminClient;
    private TarantoolKvRepository repository;
    private Server grpcServer;
    private ManagedChannel channel;
    private KvServiceGrpc.KvServiceBlockingStub stub;

    @BeforeAll
    void setup() throws Exception {
        tarantool.start();
        String host = tarantool.getHost();
        int port = tarantool.getMappedPort(3301);

        adminClient = TarantoolFactory.box()
                .withHost(host)
                .withPort(port)
                .build();
        ensureTestSpace();

        repository = new TarantoolKvRepository(SPACE, host, port);
        grpcServer = NettyServerBuilder.forPort(0)
                .addService(new KvGrpcService(repository))
                .addService(ProtoReflectionService.newInstance())
                .build()
                .start();

        channel = io.grpc.ManagedChannelBuilder
                .forAddress("127.0.0.1", grpcServer.getPort())
                .usePlaintext()
                .build();
        stub = KvServiceGrpc.newBlockingStub(channel);
    }

    @AfterAll
    void teardown() throws Exception {
        if (channel != null) {
            channel.shutdownNow();
        }
        if (grpcServer != null) {
            grpcServer.shutdownNow();
        }
        if (repository != null) {
            repository.close();
        }
        if (adminClient != null) {
            adminClient.close();
        }
    }

    @BeforeEach
    void truncateSpace() {
        adminClient.eval("box.space." + SPACE + ":truncate()").join();
    }

    @Test
    void putNewKeyReturnsReplacedFalse() {
        PutResponse response = stub.put(PutRequest.newBuilder()
                .setKey("k1")
                .setData(ByteString.copyFrom(new byte[]{1, 2, 3}))
                .build());

        assertFalse(response.getReplacedExisting());
    }

    @Test
    void putExistingKeyReturnsReplacedTrue() {
        stub.put(PutRequest.newBuilder()
                .setKey("k1")
                .setData(ByteString.copyFromUtf8("v1"))
                .build());

        PutResponse response = stub.put(PutRequest.newBuilder()
                .setKey("k1")
                .setData(ByteString.copyFromUtf8("v2"))
                .build());

        assertTrue(response.getReplacedExisting());
    }

    @Test
    void getExistingKeyReturnsData() {
        byte[] payload = new byte[]{10, 20, 30};
        stub.put(PutRequest.newBuilder()
                .setKey("k1")
                .setData(ByteString.copyFrom(payload))
                .build());

        GetResponse response = stub.get(GetRequest.newBuilder().setKey("k1").build());

        assertTrue(response.getFound());
        assertEquals(GetResponse.ValueCase.DATA, response.getValueCase());
        assertArrayEquals(payload, response.getData().toByteArray());
    }

    @Test
    void getMissingKeyReturnsFoundFalse() {
        GetResponse response = stub.get(GetRequest.newBuilder().setKey("missing").build());

        assertFalse(response.getFound());
        assertEquals(GetResponse.ValueCase.VALUE_NOT_SET, response.getValueCase());
    }

    @Test
    void putAndGetNullValueWorks() {
        stub.put(PutRequest.newBuilder()
                .setKey("k-null")
                .setNullValue(NullValue.NULL_VALUE)
                .build());

        GetResponse response = stub.get(GetRequest.newBuilder().setKey("k-null").build());

        assertTrue(response.getFound());
        assertEquals(GetResponse.ValueCase.NULL_VALUE, response.getValueCase());
        assertEquals(NullValue.NULL_VALUE, response.getNullValue());
    }

    @Test
    void deleteExistingKeyReturnsTrue() {
        stub.put(PutRequest.newBuilder()
                .setKey("k1")
                .setData(ByteString.copyFromUtf8("value"))
                .build());

        DeleteResponse response = stub.delete(DeleteRequest.newBuilder().setKey("k1").build());

        assertTrue(response.getDeleted());
    }

    @Test
    void deleteMissingKeyReturnsFalse() {
        DeleteResponse response = stub.delete(DeleteRequest.newBuilder().setKey("missing").build());

        assertFalse(response.getDeleted());
    }

    @Test
    void countReturnsExpectedNumber() {
        stub.put(PutRequest.newBuilder().setKey("k1").setData(ByteString.copyFromUtf8("a")).build());
        stub.put(PutRequest.newBuilder().setKey("k2").setData(ByteString.copyFromUtf8("b")).build());
        stub.put(PutRequest.newBuilder().setKey("k3").setNullValue(NullValue.NULL_VALUE).build());

        CountResponse response = stub.count(Empty.getDefaultInstance());

        assertEquals(3, response.getCount());
    }

    @Test
    void rangeStreamsExpectedKeys() {
        stub.put(PutRequest.newBuilder().setKey("a1").setData(ByteString.copyFromUtf8("A1")).build());
        stub.put(PutRequest.newBuilder().setKey("a2").setNullValue(NullValue.NULL_VALUE).build());
        stub.put(PutRequest.newBuilder().setKey("a3").setData(ByteString.copyFromUtf8("A3")).build());
        stub.put(PutRequest.newBuilder().setKey("b1").setData(ByteString.copyFromUtf8("B1")).build());

        RangeRequest request = RangeRequest.newBuilder()
                .setKeySince("a1")
                .setKeyTo("a3")
                .build();

        List<RangeItem> items = new ArrayList<>();
        stub.range(request).forEachRemaining(items::add);

        assertEquals(3, items.size());
        assertEquals("a1", items.get(0).getKey());
        assertEquals("A1", items.get(0).getData().toStringUtf8());
        assertEquals("a2", items.get(1).getKey());
        assertEquals(RangeItem.ValueCase.NULL_VALUE, items.get(1).getValueCase());
        assertEquals("a3", items.get(2).getKey());
        assertEquals("A3", items.get(2).getData().toStringUtf8());
    }

    @Test
    void emptyRangeReturnsNoItems() {
        stub.put(PutRequest.newBuilder().setKey("a1").setData(ByteString.copyFromUtf8("A1")).build());

        RangeRequest request = RangeRequest.newBuilder()
                .setKeySince("z1")
                .setKeyTo("z9")
                .build();

        List<RangeItem> items = new ArrayList<>();
        stub.range(request).forEachRemaining(items::add);

        assertTrue(items.isEmpty());
    }

    @Test
    void putWithEmptyKeyReturnsInvalidArgument() {
        StatusRuntimeException error = assertThrows(StatusRuntimeException.class, () ->
                stub.put(PutRequest.newBuilder()
                        .setKey("")
                        .setData(ByteString.copyFromUtf8("value"))
                        .build()));

        assertEquals(Status.Code.INVALID_ARGUMENT, error.getStatus().getCode());
    }

    private void ensureTestSpace() {
        String script = """
                local name = '%s'
                local space = box.space[name]
                if space == nil then
                  space = box.schema.space.create(name, { if_not_exists = true })
                end
                space:format({
                  { name = 'key', type = 'string' },
                  { name = 'value', type = 'varbinary', is_nullable = true }
                })
                space:create_index('primary', {
                  parts = { { field = 'key', type = 'string' } },
                  if_not_exists = true
                })
                return true
                """.formatted(SPACE);
        adminClient.eval(script).join();
    }
}
