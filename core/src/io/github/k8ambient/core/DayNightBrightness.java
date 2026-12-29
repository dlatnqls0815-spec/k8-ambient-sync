package io.github.k8ambient.core;

/**
 * Automatic day/night brightness multiplier policy (pure Java 7, immutable).
 *
 * <p>Uses the car's illumination sensor day/night signal ({@code DAYNIGHT 1/0} from
 * {@code VideoSetupService}) when available, with an optional local-time fallback
 * (default 07:00..18:00 = day) so the feature also works before updating the car relay.
 * Applied on top of {@link ColorTone} and {@link HueBrightness}; ON states are clamped
 * to 1..100 % so low night multipliers never underflow to 0 %.
 */
public final class DayNightBrightness {
    public static final int MODE_OFF = 0;
    /** Prefer the car's VideoSetupService day/night signal; fall back to local schedule until received. */
    public static final int MODE_CAR_AUTO = 1;
    /** Always use local day/night hours regardless of car illumination signal. */
    public static final int MODE_SCHEDULE = 2;

    public static final int MIN_DAY_RATIO = 100, MAX_DAY_RATIO = 200, DEFAULT_DAY_RATIO = 120;
    public static final int MIN_NIGHT_RATIO = 20, MAX_NIGHT_RATIO = 100, DEFAULT_NIGHT_RATIO = 60;
    public static final int DEFAULT_DAY_START_HOUR = 7, DEFAULT_NIGHT_START_HOUR = 18;

    public static final DayNightBrightness OFF = new DayNightBrightness(
            MODE_OFF, DEFAULT_DAY_RATIO, DEFAULT_NIGHT_RATIO, DEFAULT_DAY_START_HOUR, DEFAULT_NIGHT_START_HOUR);
    public static final DayNightBrightness DEFAULT_AUTO = new DayNightBrightness(
            MODE_CAR_AUTO, DEFAULT_DAY_RATIO, DEFAULT_NIGHT_RATIO, DEFAULT_DAY_START_HOUR, DEFAULT_NIGHT_START_HOUR);

    public final int mode;
    public final int dayRatio;
    public final int nightRatio;
    public final int dayStartHour;
    public final int nightStartHour;

    public DayNightBrightness(int mode, int dayRatio, int nightRatio, int dayStartHour, int nightStartHour) {
        if (mode < MODE_OFF || mode > MODE_SCHEDULE) throw new IllegalArgumentException("Bad day/night mode");
        if (dayRatio < MIN_DAY_RATIO || dayRatio > MAX_DAY_RATIO)
            throw new IllegalArgumentException("Day ratio must be " + MIN_DAY_RATIO + ".." + MAX_DAY_RATIO);
        if (nightRatio < MIN_NIGHT_RATIO || nightRatio > MAX_NIGHT_RATIO)
            throw new IllegalArgumentException("Night ratio must be " + MIN_NIGHT_RATIO + ".." + MAX_NIGHT_RATIO);
        if (dayStartHour < 0 || dayStartHour > 23 || nightStartHour < 0 || nightStartHour > 23)
            throw new IllegalArgumentException("Hours must be 0..23");
        this.mode = mode;
        this.dayRatio = dayRatio;
        this.nightRatio = nightRatio;
        this.dayStartHour = dayStartHour;
        this.nightStartHour = nightStartHour;
    }

    /** True when {@code hourOfDay} (0..23) falls inside the configured daytime window. */
    public boolean isDayByHour(int hourOfDay) {
        if (hourOfDay < 0 || hourOfDay > 23) throw new IllegalArgumentException("Hour must be 0..23");
        if (dayStartHour == nightStartHour) return true;
        if (dayStartHour < nightStartHour) {
            return hourOfDay >= dayStartHour && hourOfDay < nightStartHour;
        }
        return hourOfDay >= dayStartHour || hourOfDay < nightStartHour;
    }

    /**
     * Resolves whether daytime brightness applies right now, or {@code null} when disabled.
     * {@code carDay}: {@code TRUE} = car reports DAY, {@code FALSE} = car reports NIGHT, {@code null} = unknown.
     */
    public Boolean effectiveIsDay(Boolean carDay, int hourOfDay) {
        if (mode == MODE_OFF) return null;
        if (mode == MODE_CAR_AUTO && carDay != null) return carDay;
        return Boolean.valueOf(isDayByHour(hourOfDay));
    }

    /** True when the effective state came directly from the car illumination signal. */
    public boolean usingCarSignal(Boolean carDay) {
        return mode == MODE_CAR_AUTO && carDay != null;
    }

    /** Effective brightness multiplier in percent (100 when disabled). */
    public int ratioFor(Boolean carDay, int hourOfDay) {
        Boolean day = effectiveIsDay(carDay, hourOfDay);
        if (day == null) return 100;
        return day.booleanValue() ? dayRatio : nightRatio;
    }

    /** Scales {@code state.brightness} by the active day/night multiplier while keeping ON states in 1..100 %. */
    public AmbientState apply(AmbientState state, Boolean carDay, int hourOfDay) {
        if (state == null) throw new IllegalArgumentException("State is required");
        if (!state.on || mode == MODE_OFF) return state;
        int ratio = ratioFor(carDay, hourOfDay);
        if (ratio == 100) return state;
        int scaled = (int) Math.round(state.brightness * ratio / 100.0);
        if (state.brightness > 0 && scaled < 1) scaled = 1;
        if (scaled > 100) scaled = 100;
        return new AmbientState(state.red, state.green, state.blue, scaled, true);
    }

    @Override public boolean equals(Object other) {
        if (!(other instanceof DayNightBrightness)) return false;
        DayNightBrightness o = (DayNightBrightness) other;
        return mode == o.mode && dayRatio == o.dayRatio && nightRatio == o.nightRatio
                && dayStartHour == o.dayStartHour && nightStartHour == o.nightStartHour;
    }

    @Override public int hashCode() {
        int h = mode;
        h = 31 * h + dayRatio;
        h = 31 * h + nightRatio;
        h = 31 * h + dayStartHour;
        h = 31 * h + nightStartHour;
        return h;
    }
}
