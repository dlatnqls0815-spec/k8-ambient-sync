package io.github.k8ambient.core;

import java.util.Arrays;

/**
 * Drops late camera-alert red SML frames that arrive right after {@code ALERT 0}.
 *
 * <p>Observed on the car (2026-12-24 19:18, 19:29, 19:43): {@code LightService} logs the alert end
 * about 150-210 ms before the last {@code SYS_SML_STATUS_M_RESP} red alert frame arrives from
 * {@code SystemService}. Without this guard, the phone treats that stale red frame as a normal
 * color change and flashes red after already starting recovery. Java 7, no Android classes.
 */
public final class AlertTailFilter {
    public static final long DEFAULT_WINDOW_MS = 600;

    private final long windowMs;
    private boolean alertActive;
    private byte[] alertRgb;
    private long endedAt = -1;

    public AlertTailFilter() {
        this(DEFAULT_WINDOW_MS);
    }

    public AlertTailFilter(long windowMs) {
        if (windowMs < 0) throw new IllegalArgumentException("Window must not be negative");
        this.windowMs = windowMs;
    }

    public void onAlertStart() {
        alertActive = true;
        alertRgb = null;
        endedAt = -1;
    }

    /** Records the alert's red RGB bytes (bytes 0..5) seen while the camera alert is active. */
    public void onAlertStatus(SmlStatus status) {
        if (!alertActive || status == null) return;
        alertRgb = Arrays.copyOf(status.rawBytes(), 6);
    }

    public void onAlertEnd(long nowMs) {
        alertActive = false;
        endedAt = alertRgb == null ? -1 : nowMs;
    }

    /**
     * Returns true when a normal (non-alert) SML status right after {@code ALERT 0} still carries
     * the alert's RGB and should be ignored. Any other color immediately closes the guard window.
     */
    public boolean shouldDropPostAlert(SmlStatus status, long nowMs) {
        if (alertActive || endedAt < 0 || alertRgb == null || status == null) return false;
        if (nowMs < endedAt || nowMs - endedAt > windowMs) {
            endedAt = -1;
            return false;
        }
        byte[] rgb = Arrays.copyOf(status.rawBytes(), 6);
        if (Arrays.equals(alertRgb, rgb)) return true;
        endedAt = -1;
        return false;
    }
}
