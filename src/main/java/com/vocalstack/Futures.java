package com.vocalstack;

import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ExecutionException;
import java.util.function.Function;

final class Futures {
    private Futures() {
    }

    static <T> T await(CompletableFuture<T> f) {
        try {
            return f.get();
        } catch (InterruptedException e) {
            f.cancel(true);
            Thread.currentThread().interrupt();
            CancellationException c = new CancellationException("interrupted");
            c.initCause(e);
            throw c;
        } catch (ExecutionException e) {
            throw rethrow(e.getCause());
        }
    }

    static RuntimeException rethrow(Throwable t) {
        while ((t instanceof CompletionException || t instanceof ExecutionException) && t.getCause() != null) {
            t = t.getCause();
        }
        if (t instanceof RuntimeException r) {
            return r;
        }
        if (t instanceof Error e) {
            throw e;
        }
        return new VocalStackException("internal", String.valueOf(t), false, null, null, null, null, t);
    }

    static Throwable unwrap(Throwable t) {
        while ((t instanceof CompletionException || t instanceof ExecutionException) && t.getCause() != null) {
            t = t.getCause();
        }
        return t;
    }

    static <A, B> CompletableFuture<B> map(CompletableFuture<A> src, Function<? super A, ? extends B> fn) {
        CompletableFuture<B> out = src.thenApply(fn);
        out.whenComplete((v, e) -> {
            if (out.isCancelled()) {
                src.cancel(true);
            }
        });
        return out;
    }

    static <A, B> CompletableFuture<B> then(CompletableFuture<A> src, Function<? super A, ? extends CompletableFuture<B>> fn) {
        CompletableFuture<B> out = new CompletableFuture<>();
        out.whenComplete((v, e) -> {
            if (out.isCancelled()) {
                src.cancel(true);
            }
        });
        src.whenComplete((a, err) -> {
            if (err != null) {
                out.completeExceptionally(unwrap(err));
                return;
            }
            if (out.isDone()) {
                return;
            }
            CompletableFuture<B> next;
            try {
                next = fn.apply(a);
            } catch (Throwable t) {
                out.completeExceptionally(t);
                return;
            }
            out.whenComplete((v, e) -> {
                if (out.isCancelled()) {
                    next.cancel(true);
                }
            });
            next.whenComplete((b, e2) -> {
                if (e2 != null) {
                    out.completeExceptionally(unwrap(e2));
                } else {
                    out.complete(b);
                }
            });
        });
        return out;
    }

    static <T> CompletableFuture<T> failed(Throwable t) {
        CompletableFuture<T> f = new CompletableFuture<>();
        f.completeExceptionally(t);
        return f;
    }
}
