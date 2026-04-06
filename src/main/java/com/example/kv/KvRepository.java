package com.example.kv;

import java.util.function.Consumer;

public interface KvRepository extends AutoCloseable {
    boolean put(String key, byte[] value);

    StoredValue get(String key);

    boolean delete(String key);

    void range(String keySince, String keyTo, Consumer<RangeEntry> consumer);

    long count();

    @Override
    void close();
}
