package com.example.kv;

public record StoredValue(
        boolean found,
        byte[] value
) {
    public static StoredValue notFound() {
        return new StoredValue(false, null);
    }

    public static StoredValue found(byte[] value) {
        return new StoredValue(true, value);
    }
}
