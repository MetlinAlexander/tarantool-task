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
import com.google.protobuf.Empty;
import com.google.protobuf.NullValue;
import com.google.protobuf.UnsafeByteOperations;
import io.grpc.Status;
import io.grpc.stub.StreamObserver;

import java.util.Objects;

public class KvGrpcService extends KvServiceGrpc.KvServiceImplBase {
    private final KvRepository repository;

    public KvGrpcService(KvRepository repository) {
        this.repository = Objects.requireNonNull(repository, "repository");
    }

    @Override
    public void put(PutRequest request, StreamObserver<PutResponse> responseObserver) {
        try {
            validateKey(request.getKey());
            byte[] value = extractNullableValue(request);
            boolean replaced = repository.put(request.getKey(), value);
            responseObserver.onNext(PutResponse.newBuilder().setReplacedExisting(replaced).build());
            responseObserver.onCompleted();
        } catch (IllegalArgumentException e) {
            responseObserver.onError(Status.INVALID_ARGUMENT.withDescription(e.getMessage()).asRuntimeException());
        } catch (Exception e) {
            responseObserver.onError(Status.INTERNAL.withDescription(e.getMessage()).asRuntimeException());
        }
    }

    @Override
    public void get(GetRequest request, StreamObserver<GetResponse> responseObserver) {
        try {
            validateKey(request.getKey());
            StoredValue stored = repository.get(request.getKey());
            GetResponse.Builder builder = GetResponse.newBuilder().setFound(stored.found());
            if (stored.found()) {
                if (stored.value() == null) {
                    builder.setNullValue(NullValue.NULL_VALUE);
                } else {
                    builder.setData(UnsafeByteOperations.unsafeWrap(stored.value()));
                }
            }
            responseObserver.onNext(builder.build());
            responseObserver.onCompleted();
        } catch (IllegalArgumentException e) {
            responseObserver.onError(Status.INVALID_ARGUMENT.withDescription(e.getMessage()).asRuntimeException());
        } catch (Exception e) {
            responseObserver.onError(Status.INTERNAL.withDescription(e.getMessage()).asRuntimeException());
        }
    }

    @Override
    public void delete(DeleteRequest request, StreamObserver<DeleteResponse> responseObserver) {
        try {
            validateKey(request.getKey());
            boolean deleted = repository.delete(request.getKey());
            responseObserver.onNext(DeleteResponse.newBuilder().setDeleted(deleted).build());
            responseObserver.onCompleted();
        } catch (IllegalArgumentException e) {
            responseObserver.onError(Status.INVALID_ARGUMENT.withDescription(e.getMessage()).asRuntimeException());
        } catch (Exception e) {
            responseObserver.onError(Status.INTERNAL.withDescription(e.getMessage()).asRuntimeException());
        }
    }

    @Override
    public void range(RangeRequest request, StreamObserver<RangeItem> responseObserver) {
        try {
            validateKey(request.getKeySince());
            validateKey(request.getKeyTo());
            repository.range(request.getKeySince(), request.getKeyTo(), entry -> {
                RangeItem.Builder builder = RangeItem.newBuilder().setKey(entry.key());
                if (entry.value() == null) {
                    builder.setNullValue(NullValue.NULL_VALUE);
                } else {
                    builder.setData(UnsafeByteOperations.unsafeWrap(entry.value()));
                }
                responseObserver.onNext(builder.build());
            });
            responseObserver.onCompleted();
        } catch (IllegalArgumentException e) {
            responseObserver.onError(Status.INVALID_ARGUMENT.withDescription(e.getMessage()).asRuntimeException());
        } catch (Exception e) {
            responseObserver.onError(Status.INTERNAL.withDescription(e.getMessage()).asRuntimeException());
        }
    }

    @Override
    public void count(Empty request, StreamObserver<CountResponse> responseObserver) {
        try {
            long count = repository.count();
            responseObserver.onNext(CountResponse.newBuilder().setCount(count).build());
            responseObserver.onCompleted();
        } catch (Exception e) {
            responseObserver.onError(Status.INTERNAL.withDescription(e.getMessage()).asRuntimeException());
        }
    }

    private static byte[] extractNullableValue(PutRequest request) {
        return switch (request.getValueCase()) {
            case DATA -> request.getData().toByteArray();
            case NULL_VALUE -> null;
            case VALUE_NOT_SET -> throw new IllegalArgumentException("PutRequest.value must be set (data or null_value)");
        };
    }

    private static void validateKey(String key) {
        if (key == null || key.isBlank()) {
            throw new IllegalArgumentException("key must be non-empty");
        }
    }
}
