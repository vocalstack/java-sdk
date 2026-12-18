package com.vocalstack;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.time.temporal.Temporal;
import java.util.LinkedHashMap;
import java.util.Map;
import org.jspecify.annotations.Nullable;

public final class TranscriptionFilters {
    private @Nullable String q;
    private @Nullable String site;
    private @Nullable String language;
    private @Nullable String kind;
    private @Nullable String origin;
    private @Nullable String tag;
    private @Nullable String broadcast;
    private @Nullable String createdAfter;
    private @Nullable String createdBefore;
    private @Nullable Boolean shared;
    private final Map<String, String> metadata = new LinkedHashMap<>();

    public static TranscriptionFilters create() {
        return new TranscriptionFilters();
    }

    public TranscriptionFilters q(@Nullable String q) {
        this.q = q;
        return this;
    }

    public TranscriptionFilters site(@Nullable String site) {
        this.site = site;
        return this;
    }

    public TranscriptionFilters language(@Nullable String language) {
        this.language = language;
        return this;
    }

    public TranscriptionFilters kind(@Nullable String kind) {
        this.kind = kind;
        return this;
    }

    public TranscriptionFilters origin(@Nullable String origin) {
        this.origin = origin;
        return this;
    }

    public TranscriptionFilters tag(@Nullable String tag) {
        this.tag = tag;
        return this;
    }

    public TranscriptionFilters broadcast(@Nullable String broadcast) {
        this.broadcast = broadcast;
        return this;
    }

    public TranscriptionFilters createdAfter(@Nullable String createdAfter) {
        this.createdAfter = createdAfter;
        return this;
    }

    public TranscriptionFilters createdAfter(@Nullable Temporal createdAfter) {
        this.createdAfter = date(createdAfter);
        return this;
    }

    public TranscriptionFilters createdBefore(@Nullable String createdBefore) {
        this.createdBefore = createdBefore;
        return this;
    }

    public TranscriptionFilters createdBefore(@Nullable Temporal createdBefore) {
        this.createdBefore = date(createdBefore);
        return this;
    }

    public TranscriptionFilters shared(@Nullable Boolean shared) {
        this.shared = shared;
        return this;
    }

    public TranscriptionFilters metadata(String key, String value) {
        this.metadata.put(key, value);
        return this;
    }

    public TranscriptionFilters metadata(Map<String, String> values) {
        this.metadata.putAll(values);
        return this;
    }

    static @Nullable String date(@Nullable Temporal t) {
        if (t == null) {
            return null;
        }
        if (t instanceof LocalDate d) {
            return d.toString();
        }
        if (t instanceof LocalDateTime d) {
            return d.atOffset(ZoneOffset.UTC).toString();
        }
        if (t instanceof Instant i) {
            return i.atOffset(ZoneOffset.UTC).toString();
        }
        if (t instanceof OffsetDateTime o) {
            return o.toString();
        }
        if (t instanceof ZonedDateTime z) {
            return z.toOffsetDateTime().toString();
        }
        return t.toString();
    }

    Map<String, @Nullable Object> query(boolean forList) {
        Map<String, @Nullable Object> out = new LinkedHashMap<>();
        if (forList) {
            out.put("q", q);
        }
        out.put("site", site);
        out.put("language", language);
        out.put("kind", kind);
        out.put("origin", origin);
        out.put("tag", tag);
        if (forList) {
            out.put("broadcast", broadcast);
        }
        out.put("createdAfter", createdAfter);
        out.put("createdBefore", createdBefore);
        out.put("shared", shared);
        if (forList) {
            for (Map.Entry<String, String> e : metadata.entrySet()) {
                out.put("metadata[" + e.getKey() + "]", e.getValue());
            }
        }
        return out;
    }
}
