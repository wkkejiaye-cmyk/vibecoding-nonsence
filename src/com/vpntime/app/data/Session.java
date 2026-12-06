package com.vpntime.app.data;

/** One VPN session. {@code endMs == 0} means the session is still open. */
public final class Session {
    public final long id;
    public final long startMs;
    public final long endMs;
    public final String source;
    public final String note;
    public final long lastSeenMs;

    public Session(long id, long startMs, long endMs, String source, String note, long lastSeenMs) {
        this.id = id;
        this.startMs = startMs;
        this.endMs = endMs;
        this.source = source == null ? "auto" : source;
        this.note = note == null ? "" : note;
        this.lastSeenMs = lastSeenMs;
    }

    public boolean isOpen() {
        return endMs <= 0;
    }

    public boolean isManual() {
        return "manual".equals(source);
    }

    public long effectiveEnd(long now) {
        if (!isOpen()) return Math.max(startMs, endMs);
        return Math.max(startMs, now);
    }

    public long duration(long now) {
        return Math.max(0, effectiveEnd(now) - startMs);
    }
}
