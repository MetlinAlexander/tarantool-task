package com.example.kv;

import io.tarantool.client.box.TarantoolBoxClient;
import io.tarantool.client.factory.TarantoolFactory;
import io.tarantool.mapping.TarantoolResponse;

import java.nio.ByteBuffer;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.function.Consumer;

public class TarantoolKvRepository implements KvRepository {
    private static final int RANGE_BATCH_SIZE = 500;
    private final String spaceName;
    private final TarantoolBoxClient client;

    public TarantoolKvRepository(String spaceName) {
        this(
                spaceName,
                System.getenv().getOrDefault("TARANTOOL_HOST", "127.0.0.1"),
                Integer.parseInt(System.getenv().getOrDefault("TARANTOOL_PORT", "3301"))
        );
    }

    public TarantoolKvRepository(String spaceName, String host, int port) {
        this.spaceName = Objects.requireNonNull(spaceName, "spaceName");
        Objects.requireNonNull(host, "host");
        if (port <= 0) {
            throw new IllegalArgumentException("port must be > 0");
        }
        try {
            this.client = TarantoolFactory.box()
                    .withHost(host)
                    .withPort(port)
                    .build();
        } catch (Exception e) {
            throw new IllegalStateException("Failed to create Tarantool client", e);
        }
    }

    @Override
    public boolean put(String key, byte[] value) {
        Objects.requireNonNull(key, "key");
        List<?> data = call("kv_put", Arrays.asList(spaceName, key, value));
        return firstAsBoolean(data, "put");
    }

    @Override
    public StoredValue get(String key) {
        Objects.requireNonNull(key, "key");
        List<?> data = call("kv_get", List.of(spaceName, key));
        boolean found = getBoolean(data, 0, "get.found");
        if (!found) {
            return StoredValue.notFound();
        }
        boolean isNull = getBoolean(data, 1, "get.is_null");
        byte[] value = isNull ? null : toBytes(getAt(data, 2, "get.value"));
        return StoredValue.found(value);
    }

    @Override
    public boolean delete(String key) {
        Objects.requireNonNull(key, "key");
        List<?> data = call("kv_delete", List.of(spaceName, key));
        return firstAsBoolean(data, "delete");
    }

    @Override
    public void range(String keySince, String keyTo, Consumer<RangeEntry> consumer) {
        Objects.requireNonNull(keySince, "keySince");
        Objects.requireNonNull(keyTo, "keyTo");
        Objects.requireNonNull(consumer, "consumer");

        if (keySince.compareTo(keyTo) > 0) {
            return;
        }

        String afterKey = null;
        while (true) {
            List<?> data = call("kv_range", Arrays.asList(spaceName, keySince, keyTo, afterKey, RANGE_BATCH_SIZE));
            List<?> rows = extractRangeRows(data);
            if (rows.isEmpty()) {
                return;
            }

            String lastKey = null;
            for (Object row : rows) {
                List<?> tuple = extractTupleData(row);
                if (tuple.size() < 3) {
                    continue;
                }
                String key = Objects.toString(tuple.get(0));
                Object isNullRaw = tuple.get(1);
                boolean isNull = isNullRaw instanceof Boolean b && b;
                byte[] value = isNull ? null : toBytes(tuple.get(2));
                consumer.accept(new RangeEntry(key, value));
                lastKey = key;
            }

            if (rows.size() < RANGE_BATCH_SIZE || lastKey == null) {
                return;
            }
            afterKey = lastKey;
        }
    }

    @Override
    public long count() {
        List<?> data = call("kv_count", List.of(spaceName));
        Object raw = getAt(data, 0, "count");
        if (raw instanceof Number number) {
            return number.longValue();
        }
        throw new IllegalStateException("Unexpected count response type: " + raw.getClass());
    }

    @Override
    public void close() {
        try {
            client.close();
        } catch (Exception e) {
            throw new IllegalStateException("Failed to close Tarantool client", e);
        }
    }

    private List<?> call(String functionName, List<?> args) {
        TarantoolResponse<List<?>> response = client.call(functionName, args).join();
        if (response == null || response.get() == null) {
            return List.of();
        }
        return response.get();
    }

    private static boolean firstAsBoolean(List<?> data, String operation) {
        Object raw = getAt(data, 0, operation);
        if (raw instanceof Boolean value) {
            return value;
        }
        throw new IllegalStateException("Unexpected " + operation + " response type: " + raw.getClass());
    }

    private static boolean getBoolean(List<?> data, int index, String fieldName) {
        Object raw = getAt(data, index, fieldName);
        if (raw instanceof Boolean value) {
            return value;
        }
        throw new IllegalStateException("Unexpected " + fieldName + " type: " + raw.getClass());
    }

    private static Object getAt(List<?> data, int index, String operation) {
        if (data.size() <= index) {
            throw new IllegalStateException("Unexpected " + operation + " response shape: " + data);
        }
        return data.get(index);
    }

    private static byte[] toBytes(Object value) {
        if (value == null) {
            return null;
        }
        if (value instanceof byte[] bytes) {
            return bytes;
        }
        if (value instanceof ByteBuffer buffer) {
            ByteBuffer copy = buffer.asReadOnlyBuffer();
            byte[] bytes = new byte[copy.remaining()];
            copy.get(bytes);
            return bytes;
        }
        throw new IllegalStateException("Unsupported value type: " + value.getClass());
    }

    private static List<?> extractTupleData(Object tuple) {
        if (tuple instanceof List<?> list) {
            return list;
        }
        throw new IllegalStateException("Cannot extract tuple data from type: " + tuple.getClass());
    }

    private static List<?> extractRangeRows(List<?> data) {
        if (data.isEmpty()) {
            return List.of();
        }
        Object first = data.get(0);
        if (first instanceof List<?> firstList) {
            if (firstList.isEmpty()) {
                return firstList;
            }
            Object nestedFirst = firstList.get(0);
            if (nestedFirst instanceof List<?>) {
                return firstList;
            }
        }
        return data;
    }
}
