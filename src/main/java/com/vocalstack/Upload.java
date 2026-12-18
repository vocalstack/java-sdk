package com.vocalstack;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.jspecify.annotations.Nullable;

public final class Upload {
    private final @Nullable Path path;
    private final byte @Nullable [] bytes;
    private final @Nullable InputStream stream;
    private final @Nullable String name;

    private Upload(@Nullable Path path, byte @Nullable [] bytes, @Nullable InputStream stream, @Nullable String name) {
        this.path = path;
        this.bytes = bytes;
        this.stream = stream;
        this.name = name;
    }

    public static Upload of(Path path) {
        return new Upload(path, null, null, null);
    }

    public static Upload of(Path path, String name) {
        return new Upload(path, null, null, name);
    }

    public static Upload of(byte[] bytes, String name) {
        return new Upload(null, bytes, null, name);
    }

    public static Upload of(InputStream stream, String name) {
        return new Upload(null, null, stream, name);
    }

    public @Nullable Path path() {
        return path;
    }

    String name(String fallback) {
        if (name != null && !name.isEmpty()) {
            return name;
        }
        if (path != null && path.getFileName() != null) {
            return path.getFileName().toString();
        }
        return fallback;
    }

    long size() {
        try {
            if (bytes != null) {
                return bytes.length;
            }
            if (path != null) {
                return Files.size(path);
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return -1;
    }

    byte[] read() {
        try {
            if (bytes != null) {
                return bytes;
            }
            if (path != null) {
                return Files.readAllBytes(path);
            }
            return stream == null ? new byte[0] : stream.readAllBytes();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
