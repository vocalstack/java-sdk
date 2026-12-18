package com.vocalstack;

import com.vocalstack.model.CompleteFileUpload;
import com.vocalstack.model.CreateFileUpload;
import com.vocalstack.model.FileUpload;
import com.vocalstack.model.FileUploadPart;
import com.vocalstack.model.FileUploadedPart;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.io.UncheckedIOException;
import java.net.URI;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Semaphore;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.BiConsumer;
import org.jspecify.annotations.Nullable;

public final class Uploads {
    private final Transport t;

    Uploads(Transport t) {
        this.t = t;
    }

    public CompletableFuture<FileUpload> createAsync(String name, long bytes, @Nullable String mime) {
        return t.json(Req.post("/v1/uploads").body(new CreateFileUpload(bytes, mime, name)), FileUpload.class);
    }

    public FileUpload create(String name, long bytes, @Nullable String mime) {
        return Futures.await(createAsync(name, bytes, mime));
    }

    public FileUpload create(String name, long bytes) {
        return create(name, bytes, null);
    }

    public CompletableFuture<FileUpload> completeAsync(String id, List<FileUploadedPart> parts) {
        return t.json(Req.post("/v1/uploads/" + Req.seg(id) + "/complete").body(new CompleteFileUpload(parts)), FileUpload.class);
    }

    public FileUpload complete(String id, List<FileUploadedPart> parts) {
        return Futures.await(completeAsync(id, parts));
    }

    public static final class SendOptions {
        private @Nullable String fileName;
        private @Nullable String mime;
        private int concurrency = 4;
        private @Nullable BiConsumer<Long, Long> onProgress;

        public static SendOptions create() {
            return new SendOptions();
        }

        public SendOptions fileName(@Nullable String fileName) {
            this.fileName = fileName;
            return this;
        }

        public SendOptions mime(@Nullable String mime) {
            this.mime = mime;
            return this;
        }

        public SendOptions concurrency(int concurrency) {
            this.concurrency = concurrency;
            return this;
        }

        public SendOptions onProgress(@Nullable BiConsumer<Long, Long> onProgress) {
            this.onProgress = onProgress;
            return this;
        }
    }

    public FileUpload send(Upload file) {
        return send(file, null);
    }

    public CompletableFuture<FileUpload> sendAsync(Upload file, @Nullable SendOptions options) {
        return CompletableFuture.supplyAsync(() -> send(file, options));
    }

    public FileUpload send(Upload file, @Nullable SendOptions options) {
        SendOptions o = options == null ? new SendOptions() : options;
        byte[] data = file.path() == null ? file.read() : null;
        long size = data != null ? data.length : file.size();
        String name = o.fileName != null ? o.fileName : file.name("upload");
        FileUpload up = create(name, size, o.mime);
        Map<Long, String> etags = new ConcurrentHashMap<>();
        Map<Long, Long> sent = new ConcurrentHashMap<>();
        AtomicLong total = new AtomicLong();
        Semaphore gate = new Semaphore(Math.max(1, o.concurrency));
        List<CompletableFuture<Void>> all = new ArrayList<>();
        for (FileUploadPart part : up.parts() == null ? List.<FileUploadPart>of() : up.parts()) {
            all.add(CompletableFuture.runAsync(() -> {
                gate.acquireUninterruptibly();
                try {
                    byte[] body = chunk(file, data, (part.number() - 1) * up.partBytes(), part.bytes());
                    String etag = put(part, body);
                    etags.put(part.number(), etag);
                    sent.put(part.number(), part.bytes());
                    long now = total.addAndGet(part.bytes());
                    if (o.onProgress != null) {
                        o.onProgress.accept(now, size);
                    }
                } finally {
                    gate.release();
                }
            }));
        }
        Futures.await(CompletableFuture.allOf(all.toArray(new CompletableFuture<?>[0])));
        List<FileUploadedPart> parts = new ArrayList<>();
        for (Map.Entry<Long, String> e : new TreeMap<>(etags).entrySet()) {
            parts.add(new FileUploadedPart(e.getValue(), e.getKey()));
        }
        return complete(up.id(), parts);
    }

    private static byte[] chunk(Upload file, byte @Nullable [] data, long start, long n) {
        if (data != null) {
            return Arrays.copyOfRange(data, (int) start, (int) Math.min(data.length, start + n));
        }
        try (RandomAccessFile fh = new RandomAccessFile(java.util.Objects.requireNonNull(file.path()).toFile(), "r")) {
            fh.seek(start);
            byte[] buf = new byte[(int) n];
            int off = 0;
            while (off < n) {
                int r = fh.read(buf, off, (int) n - off);
                if (r < 0) {
                    break;
                }
                off += r;
            }
            return off == n ? buf : Arrays.copyOf(buf, off);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private String put(FileUploadPart part, byte[] body) {
        for (int attempt = 0; ; attempt++) {
            HttpResponse<Void> resp;
            try {
                HttpRequest req = HttpRequest.newBuilder(URI.create(part.url())).timeout(t.timeout).PUT(HttpRequest.BodyPublishers.ofByteArray(body)).build();
                resp = t.http.send(req, HttpResponse.BodyHandlers.discarding());
            } catch (IOException e) {
                if (attempt == 2) {
                    throw new VocalStackException("unavailable", "part " + part.number() + " could not reach storage", true, null, null, null, null, e);
                }
                continue;
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new java.util.concurrent.CancellationException("interrupted");
            }
            if (resp.statusCode() < 300) {
                String etag = resp.headers().firstValue("etag").orElse(null);
                if (etag == null || etag.isEmpty()) {
                    throw new VocalStackException("unavailable", "part " + part.number() + " was sent but storage gave no ETag");
                }
                return etag;
            }
            if (resp.statusCode() < 500 || attempt == 2) {
                throw new VocalStackException("invalid_state", "storage refused part " + part.number() + " (" + resp.statusCode() + ")");
            }
        }
    }
}
