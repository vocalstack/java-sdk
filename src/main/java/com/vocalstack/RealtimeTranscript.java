package com.vocalstack;

import com.vocalstack.model.CommittedSegment;
import com.vocalstack.model.SessionStats;
import java.util.List;
import java.util.stream.Collectors;
import org.jspecify.annotations.Nullable;

public record RealtimeTranscript(List<CommittedSegment> segments, @Nullable String doneReason, @Nullable SessionStats stats) {
    public String text() {
        return segments.stream().map(CommittedSegment::text).collect(Collectors.joining(" "));
    }
}
