package com.vocalstack;

import com.vocalstack.model.ServerFrame;
import java.time.Duration;
import java.util.function.Consumer;
import java.util.function.LongConsumer;
import org.jspecify.annotations.Nullable;

public record RealtimeOptions(
        @Nullable Duration readyDeadline,
        @Nullable Consumer<ServerFrame> onFrame,
        double resendBufferS,
        @Nullable Long resendBufferBytes,
        @Nullable LongConsumer onAudioLost,
        int bytesPerSecond,
        @Nullable String inputKind,
        boolean refile,
        boolean heartbeat,
        boolean opus) {

    public static final double RESEND_BUFFER_S = 30.0;

    public static RealtimeOptions defaults() {
        return builder().build();
    }

    public static Builder builder() {
        return new Builder();
    }

    public Builder toBuilder() {
        Builder b = new Builder();
        b.readyDeadline = readyDeadline;
        b.onFrame = onFrame;
        b.resendBufferS = resendBufferS;
        b.resendBufferBytes = resendBufferBytes;
        b.onAudioLost = onAudioLost;
        b.bytesPerSecond = bytesPerSecond;
        b.inputKind = inputKind;
        b.refile = refile;
        b.heartbeat = heartbeat;
        b.opus = opus;
        return b;
    }

    public static final class Builder {
        private @Nullable Duration readyDeadline;
        private @Nullable Consumer<ServerFrame> onFrame;
        private double resendBufferS = RESEND_BUFFER_S;
        private @Nullable Long resendBufferBytes;
        private @Nullable LongConsumer onAudioLost;
        private int bytesPerSecond = 64000;
        private @Nullable String inputKind;
        private boolean refile;
        private boolean heartbeat = true;
        private boolean opus;

        private Builder() {
        }

        public Builder readyDeadline(@Nullable Duration readyDeadline) {
            this.readyDeadline = readyDeadline;
            return this;
        }

        public Builder onFrame(@Nullable Consumer<ServerFrame> onFrame) {
            this.onFrame = onFrame;
            return this;
        }

        public Builder resendBufferS(double seconds) {
            this.resendBufferS = seconds;
            return this;
        }

        public Builder resendBufferBytes(@Nullable Long bytes) {
            this.resendBufferBytes = bytes;
            return this;
        }

        public Builder onAudioLost(@Nullable LongConsumer onAudioLost) {
            this.onAudioLost = onAudioLost;
            return this;
        }

        public Builder bytesPerSecond(int bytesPerSecond) {
            this.bytesPerSecond = bytesPerSecond;
            return this;
        }

        public Builder inputKind(@Nullable String inputKind) {
            this.inputKind = inputKind;
            return this;
        }

        public Builder refile(boolean refile) {
            this.refile = refile;
            return this;
        }

        public Builder heartbeat(boolean heartbeat) {
            this.heartbeat = heartbeat;
            return this;
        }

        public Builder opus(boolean opus) {
            this.opus = opus;
            return this;
        }

        public RealtimeOptions build() {
            return new RealtimeOptions(readyDeadline, onFrame, resendBufferS, resendBufferBytes, onAudioLost, bytesPerSecond, inputKind, refile, heartbeat, opus);
        }
    }
}
