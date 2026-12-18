package com.vocalstack;

import com.vocalstack.model.SearchResults;
import com.vocalstack.model.VectorResults;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import org.jspecify.annotations.Nullable;

public final class Search {
    private final Transport t;

    Search(Transport t) {
        this.t = t;
    }

    public static final class QueryOptions {
        private @Nullable List<String> broadcasts;
        private @Nullable List<String> listenerTokens;
        private @Nullable String transcription;
        private @Nullable String lang;
        private @Nullable Integer limit;
        private @Nullable TranscriptionFilters filters;

        public static QueryOptions create() {
            return new QueryOptions();
        }

        public QueryOptions broadcasts(@Nullable List<String> broadcasts) {
            this.broadcasts = broadcasts;
            return this;
        }

        public QueryOptions listenerTokens(@Nullable List<String> listenerTokens) {
            this.listenerTokens = listenerTokens;
            return this;
        }

        public QueryOptions transcription(@Nullable String transcription) {
            this.transcription = transcription;
            return this;
        }

        public QueryOptions lang(@Nullable String lang) {
            this.lang = lang;
            return this;
        }

        public QueryOptions limit(@Nullable Integer limit) {
            this.limit = limit;
            return this;
        }

        public QueryOptions filters(@Nullable TranscriptionFilters filters) {
            this.filters = filters;
            return this;
        }
    }

    public CompletableFuture<SearchResults> queryAsync(String q, @Nullable QueryOptions options) {
        QueryOptions o = options == null ? new QueryOptions() : options;
        Req r = Req.get("/v1/search").q("q", q)
                .q("broadcasts", o.broadcasts == null || o.broadcasts.isEmpty() ? null : String.join(",", o.broadcasts))
                .q("listenerTokens", o.listenerTokens == null || o.listenerTokens.isEmpty() ? null : String.join(",", o.listenerTokens))
                .q("transcription", o.transcription)
                .q("lang", o.lang)
                .q("limit", o.limit);
        if (o.filters != null) {
            r.q(o.filters.query(false));
        }
        return t.json(r, SearchResults.class);
    }

    public SearchResults query(String q, @Nullable QueryOptions options) {
        return Futures.await(queryAsync(q, options));
    }

    public SearchResults query(String q) {
        return query(q, null);
    }

    public CompletableFuture<VectorResults> vectorAsync(String q, @Nullable String transcription, @Nullable TranscriptionFilters filters) {
        Req r = Req.get("/v1/search/vector").q("q", q).q("transcription", transcription);
        if (filters != null) {
            r.q(filters.query(false));
        }
        return t.json(r, VectorResults.class);
    }

    public VectorResults vector(String q, @Nullable String transcription, @Nullable TranscriptionFilters filters) {
        return Futures.await(vectorAsync(q, transcription, filters));
    }

    public VectorResults vector(String q) {
        return vector(q, null, null);
    }
}
