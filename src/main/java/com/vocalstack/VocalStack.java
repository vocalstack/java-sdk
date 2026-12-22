package com.vocalstack;

import java.net.http.HttpClient;
import java.time.Duration;
import java.util.function.Supplier;
import org.jspecify.annotations.Nullable;

public final class VocalStack implements AutoCloseable {
    public static final String DEFAULT_BASE_URL = "https://api.vocalstack.com";
    public static final String VERSION = "2.9.3";

    private final Transport t;
    private final Realtime realtime;
    private final Broadcasts broadcasts;
    private final Transcriptions transcriptions;
    private final Uploads uploads;
    private final Corrections corrections;
    private final ShareLinks shareLinks;
    private final Tags tags;
    private final Notion notion;
    private final MetadataFields metadataFields;
    private final Speakers speakers;
    private final SpeakerInvites speakerInvites;
    private final Voices voices;
    private final Search search;
    private final Support support;
    private final Me me;
    private final Connect connect;
    private final Billing billing;
    private final Languages languages;
    private final Rtmp rtmp;
    private final Events events;
    private final Meta meta;

    private VocalStack(Builder b) {
        if (b.apiKey != null && b.token != null) {
            throw new IllegalArgumentException("VocalStack: pass apiKey (a server) or token (a client app), not both");
        }
        this.t = new Transport(b.baseUrl, b.apiKey, b.token, b.httpClient, b.actingPrincipal, b.deviceId, b.maxRetries, b.timeout);
        this.realtime = new Realtime(t, b.readyDeadline);
        this.broadcasts = new Broadcasts(t);
        this.transcriptions = new Transcriptions(t, b.readyDeadline);
        this.uploads = new Uploads(t);
        this.corrections = new Corrections(t);
        this.shareLinks = new ShareLinks(t);
        this.tags = new Tags(t);
        this.notion = new Notion(t);
        this.metadataFields = new MetadataFields(t);
        this.speakers = new Speakers(t);
        this.speakerInvites = new SpeakerInvites(t);
        this.voices = new Voices(t);
        this.search = new Search(t);
        this.support = new Support(t);
        this.me = new Me(t);
        this.connect = new Connect(t);
        this.billing = new Billing(t);
        this.languages = new Languages(t);
        this.rtmp = new Rtmp(t);
        this.events = new Events(t);
        this.meta = new Meta(t);
    }

    public static Builder builder() {
        return new Builder();
    }

    public static VocalStack withApiKey(String apiKey) {
        return builder().apiKey(apiKey).build();
    }

    public static VocalStack fromEnv() {
        Builder b = builder().apiKey(System.getenv("VOCALSTACK_API_KEY"));
        String base = System.getenv("VOCALSTACK_BASE_URL");
        if (base != null && !base.isBlank()) {
            b.baseUrl(base);
        }
        return b.build();
    }

    public String baseUrl() {
        return t.baseUrl;
    }

    public Realtime realtime() {
        return realtime;
    }

    public Broadcasts broadcasts() {
        return broadcasts;
    }

    public Transcriptions transcriptions() {
        return transcriptions;
    }

    public Uploads uploads() {
        return uploads;
    }

    public Corrections corrections() {
        return corrections;
    }

    public ShareLinks shareLinks() {
        return shareLinks;
    }

    public Tags tags() {
        return tags;
    }

    public Notion notion() {
        return notion;
    }

    public MetadataFields metadataFields() {
        return metadataFields;
    }

    public Speakers speakers() {
        return speakers;
    }

    public SpeakerInvites speakerInvites() {
        return speakerInvites;
    }

    public Voices voices() {
        return voices;
    }

    public Search search() {
        return search;
    }

    public Support support() {
        return support;
    }

    public Me me() {
        return me;
    }

    public Connect connect() {
        return connect;
    }

    public Billing billing() {
        return billing;
    }

    public Languages languages() {
        return languages;
    }

    public Rtmp rtmp() {
        return rtmp;
    }

    public Events events() {
        return events;
    }

    public Meta meta() {
        return meta;
    }

    @Override
    public void close() {
        if (t.ownHttp && t.http instanceof AutoCloseable c) {
            try {
                c.close();
            } catch (Exception ignored) {
            }
        }
    }

    public static final class Builder {
        private @Nullable String baseUrl;
        private @Nullable String apiKey;
        private @Nullable Supplier<@Nullable String> token;
        private @Nullable String actingPrincipal;
        private @Nullable String deviceId;
        private @Nullable HttpClient httpClient;
        private int maxRetries = 2;
        private Duration timeout = Duration.ofSeconds(300);
        private Duration readyDeadline = Duration.ofSeconds(30);

        private Builder() {
        }

        public Builder baseUrl(@Nullable String baseUrl) {
            this.baseUrl = baseUrl;
            return this;
        }

        public Builder apiKey(@Nullable String apiKey) {
            this.apiKey = apiKey == null || apiKey.isEmpty() ? null : apiKey;
            return this;
        }

        public Builder token(@Nullable String token) {
            this.token = token == null || token.isEmpty() ? null : () -> token;
            return this;
        }

        public Builder token(@Nullable Supplier<@Nullable String> token) {
            this.token = token;
            return this;
        }

        public Builder actingPrincipal(@Nullable String actingPrincipal) {
            this.actingPrincipal = actingPrincipal;
            return this;
        }

        public Builder deviceId(@Nullable String deviceId) {
            this.deviceId = deviceId;
            return this;
        }

        public Builder httpClient(@Nullable HttpClient httpClient) {
            this.httpClient = httpClient;
            return this;
        }

        public Builder maxRetries(int maxRetries) {
            this.maxRetries = Math.max(0, maxRetries);
            return this;
        }

        public Builder timeout(Duration timeout) {
            this.timeout = timeout;
            return this;
        }

        public Builder readyDeadline(Duration readyDeadline) {
            this.readyDeadline = readyDeadline;
            return this;
        }

        public VocalStack build() {
            return new VocalStack(this);
        }
    }
}
