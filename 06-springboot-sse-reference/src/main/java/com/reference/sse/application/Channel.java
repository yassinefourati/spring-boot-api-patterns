package com.reference.sse.application;

/** The three streams. AUDIT is ADMIN-only. */
public enum Channel {
    METRICS, NOTIFICATIONS, AUDIT;

    public String path() { return name().toLowerCase(); }
}
