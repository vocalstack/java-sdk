package com.vocalstack;

import com.vocalstack.model.VoiceCatalogue;
import java.util.concurrent.CompletableFuture;
import org.jspecify.annotations.Nullable;

public final class Voices {
    private final Transport t;

    Voices(Transport t) {
        this.t = t;
    }

    public CompletableFuture<VoiceCatalogue> availableAsync(String lang, @Nullable String transcription, @Nullable ListenerAccess access, boolean asOwner) {
        Req r = Req.get("/v1/voices/available").listener(access).q("lang", lang).q("transcription", transcription).anon(!asOwner);
        return t.json(r, VoiceCatalogue.class);
    }

    public VoiceCatalogue available(String lang, @Nullable String transcription, @Nullable ListenerAccess access, boolean asOwner) {
        return Futures.await(availableAsync(lang, transcription, access, asOwner));
    }

    public VoiceCatalogue available(String lang) {
        return available(lang, null, null, true);
    }

    public CompletableFuture<byte[]> previewAsync(String voice, String lang, @Nullable String format) {
        return t.bytes(Req.get("/v1/voices/preview").q("voice", voice).q("lang", lang).q("format", format));
    }

    public byte[] preview(String voice, String lang, @Nullable String format) {
        return Futures.await(previewAsync(voice, lang, format));
    }

    public byte[] preview(String voice, String lang) {
        return preview(voice, lang, null);
    }
}
