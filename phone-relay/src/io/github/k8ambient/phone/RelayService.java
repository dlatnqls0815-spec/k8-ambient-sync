package io.github.k8ambient.phone;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothManager;
import android.bluetooth.BluetoothSocket;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.ServiceInfo;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.IBinder;
import android.os.SystemClock;
import io.github.k8ambient.core.AlertTailFilter;
import io.github.k8ambient.core.AmbientState;
import io.github.k8ambient.core.ColorTone;
import io.github.k8ambient.core.CustomLampProfile;
import io.github.k8ambient.core.DayNightBrightness;
import io.github.k8ambient.core.DriveModeLight;
import io.github.k8ambient.core.Fader;
import io.github.k8ambient.core.HueBrightness;
import io.github.k8ambient.core.K8LotusMapping;
import io.github.k8ambient.core.RelayProtocol;
import io.github.k8ambient.core.SmlStatus;
import io.github.k8ambient.core.SportBaseColor;
import io.github.k8ambient.core.SyncEngine;
import io.github.k8ambient.core.VehicleProfile;
import io.github.k8ambient.core.ZenggeFrames;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Plan B phone relay: receives raw K8 SML status from the car relay over RFCOMM, maps it, and
 * drives the saved lamps over BLE: LotusLamp X, Zengge (LEDnetWF), and any user-registered
 * {@link CustomLampProfile} aftermarket lamps, each on its own thread so a slow or missing lamp
 * never delays the others.
 */
public final class RelayService extends Service {
    static final String ACTION_RELOAD_THEMES = "io.github.k8ambient.phone.RELOAD_THEMES";
    static final String ACTION_RELOAD_LAMPS = "io.github.k8ambient.phone.RELOAD_LAMPS";
    static final String ACTION_RESEND_NOW = "io.github.k8ambient.phone.RESEND_NOW";
    static final String ACTION_RECONNECT_LAMPS = "io.github.k8ambient.phone.RECONNECT_LAMPS";
    private static final String CHANNEL = "relay";
    private static final long TICK_MS = 25, LINK_TIMEOUT_MS = 30000;
    private static final long STARTUP_FADE_MS = 600;
    /** Reconnect pacing for lamps: fast while the car is live, slow (60 s) while parked to avoid BLE stack churn. */
    private static final long LAMP_RETRY_CAR_ON_MS = 3000, LAMP_RETRY_CAR_OFF_MS = 60000;
    /** Confirming resends: speed-camera alert (0.18 s), post-reconnect (0.9 s + 2.5 s), Lotus anti-rainbow keepalive (15 s). */
    private static final long ALERT_CONFIRM_RESEND_MS = 180;
    private static final long RECONNECT_CONFIRM_1_MS = 900, RECONNECT_CONFIRM_2_MS = 2500;
    private static final long LOTUS_KEEPALIVE_MS = 15000;
    /** Debounce car illumination transitions (2 s) and poll local schedule fallback every minute. */
    private static final long DAYNIGHT_DEBOUNCE_MS = 2000, SCHEDULE_CHECK_MS = 60000;
    private static final SyncEngine.Clock ELAPSED_CLOCK = new SyncEngine.Clock() {
        public long nowMillis() { return SystemClock.elapsedRealtime(); }
    };

    private final List<Lamp> lamps = new CopyOnWriteArrayList<Lamp>();
    private boolean started;
    private BluetoothAdapter btAdapter;
    private Thread carThread, watchdog;
    private volatile boolean stopping, reloadThemes, carConnected;
    private volatile BluetoothSocket socket;
    private volatile long lastLineAt;
    private volatile AmbientState lastPushedState;
    private volatile boolean lastPushedWarning;
    private volatile Boolean carDayNight;
    /**
     * While the car is off the retry interval grows to 30 s, so at ignition the phone used to reach the
     * relay up to 30 s late (2026-11-11: relay ready 17:46:34, phone 17:47:01). When the phone's
     * Bluetooth reconnects to the car, retry at once and then every 3 s for 2 minutes.
     */
    private static final long FAST_RETRY_MS = 3000, FAST_WINDOW_MS = 120000, SLOW_RETRY_MAX_MS = 30000;
    private final Object carWake = new Object();
    private volatile long fastRetryUntil;
    private BroadcastReceiver carAclReceiver;

    /** One lamp: its engine, fader and tone are owned by its own thread. */
    private final class Lamp {
        final HandlerThread thread;
        final Handler handler;
        final SyncEngine engine;
        final Fader fader = new Fader();
        ColorTone tone = ColorTone.NEUTRAL;
        HueBrightness hue = HueBrightness.NEUTRAL;
        DayNightBrightness dayNight = DayNightBrightness.OFF;
        long fadeMs;
        AmbientState lastMapped;
        boolean cameraWarning, recoveryFade, wasConnected;
        Boolean lastEffectiveDay;
        long warningOnWrites, warningOffWrites, lastLotusKeepaliveAt, lastScheduleCheckAt;

        final boolean lotus;
        final boolean zengge;
        final boolean instant;
        final String customId;
        final String logName;

        Lamp(String name, boolean zengge, boolean instant, String customId, SyncEngine engine) {
            this.engine = engine;
            this.lotus = !zengge && customId == null;
            this.zengge = zengge;
            this.instant = instant;
            this.customId = customId;
            this.logName = customId != null ? "custom:" + customId : (zengge ? "zengge" : "lotus");
            engine.setClock(ELAPSED_CLOCK);
            engine.setMaxRetryDelayMs(carConnected ? LAMP_RETRY_CAR_ON_MS : LAMP_RETRY_CAR_OFF_MS);
            if (lotus) engine.setResendColorAfterBrightness(true);
            thread = new HandlerThread(name);
            thread.start();
            handler = new Handler(thread.getLooper());
            handler.post(new Runnable() { public void run() { Lamp.this.engine.setEnabled(true); } });
            handler.post(reloadTone);
            handler.post(tick);
        }

        /** One extra color write shortly after alert start so a dropped no-response packet never leaves one lamp behind. */
        final Runnable warningResend = new Runnable() {
            public void run() {
                if (stopping || !cameraWarning || lastMapped == null || !lastMapped.on) return;
                engine.requestColorResend();
                render(SystemClock.elapsedRealtime());
            }
        };

        /** Full brightness + static color resend after reconnect, recovering controllers whose boot rainbow ignored early packets. */
        final Runnable reconnectResend = new Runnable() {
            public void run() {
                if (stopping || !engine.isConnected()) return;
                engine.requestFullResend();
                render(SystemClock.elapsedRealtime());
            }
        };

        /** Second confirming resend after reconnect (2.5 s) to outlast Lotus power-on rainbow welcome animations. */
        final Runnable reconnectResendLate = new Runnable() {
            public void run() {
                if (stopping || !engine.isConnected()) return;
                engine.requestFullResend();
                render(SystemClock.elapsedRealtime());
            }
        };

        void resendNow() {
            handler.post(new Runnable() {
                public void run() {
                    if (stopping || lastMapped == null) return;
                    long now = SystemClock.elapsedRealtime();
                    lastLotusKeepaliveAt = now;
                    fader.target(toned(lastMapped), now, 0);
                    engine.requestFullResend();
                    render(now);
                }
            });
        }

        void reconnectNow() {
            handler.post(new Runnable() {
                public void run() {
                    if (stopping) return;
                    long now = SystemClock.elapsedRealtime();
                    handler.removeCallbacks(reconnectResend);
                    handler.removeCallbacks(reconnectResendLate);
                    wasConnected = false;
                    lastLotusKeepaliveAt = now;
                    if (lastMapped != null) fader.target(toned(lastMapped), now, 0);
                    engine.setMaxRetryDelayMs(LAMP_RETRY_CAR_ON_MS);
                    engine.requestReconnect();
                }
            });
        }

        void onCarActive(final boolean resendIfConnected) {
            handler.post(new Runnable() {
                public void run() {
                    engine.setMaxRetryDelayMs(LAMP_RETRY_CAR_ON_MS);
                    engine.resetRetry();
                    if (resendIfConnected && engine.isConnected() && lastMapped != null) {
                        long now = SystemClock.elapsedRealtime();
                        lastLotusKeepaliveAt = now;
                        fader.target(toned(lastMapped), now, 0);
                        engine.requestFullResend();
                    }
                }
            });
        }

        void onCarIdle() {
            handler.post(new Runnable() {
                public void run() {
                    engine.setMaxRetryDelayMs(LAMP_RETRY_CAR_OFF_MS);
                }
            });
        }

        /** Debounced day/night brightness transition when car illumination or local schedule changes. */
        final Runnable dayNightApply = new Runnable() {
            public void run() {
                if (stopping) return;
                long now = SystemClock.elapsedRealtime();
                int hour = currentHour();
                Boolean eff = dayNight.effectiveIsDay(carDayNight, hour);
                RelayStatus.dayNightSummary = formatDayNightSummary(dayNight, carDayNight, hour);
                if (eff == null ? lastEffectiveDay == null : eff.equals(lastEffectiveDay)) return;
                lastEffectiveDay = eff;
                if (lastMapped == null || cameraWarning) return;
                AmbientState next = toned(lastMapped);
                lastLotusKeepaliveAt = now;
                fader.target(next, now, instant ? 0 : fadeMs);
                if (instant) render(now);
                DiagLog.event("daynight", logName + " " + RelayStatus.dayNightSummary + " → 출력 " + next.brightness + "%");
            }
        };

        void onCarDayNightChanged() {
            handler.removeCallbacks(dayNightApply);
            handler.postDelayed(dayNightApply, DAYNIGHT_DEBOUNCE_MS);
        }

        final Runnable tick = new Runnable() {
            public void run() {
                if (stopping) return;
                long now = SystemClock.elapsedRealtime();
                if (dayNight.mode != DayNightBrightness.MODE_OFF && now - lastScheduleCheckAt >= SCHEDULE_CHECK_MS) {
                    lastScheduleCheckAt = now;
                    int hour = currentHour();
                    Boolean eff = dayNight.effectiveIsDay(carDayNight, hour);
                    RelayStatus.dayNightSummary = formatDayNightSummary(dayNight, carDayNight, hour);
                    if (eff != null && !eff.equals(lastEffectiveDay)) {
                        dayNightApply.run();
                        now = SystemClock.elapsedRealtime();
                    }
                }
                render(now);
                handler.postDelayed(this, TICK_MS);
            }
        };

        private void render(long now) {
            AmbientState shown = fader.current(now);
            if (shown == null) return;
            engine.onState(shown);
            // Periodic idempotent static-color refresh for Lotus while driving: snaps out of rainbow/demo mode
            // if the lamp MCU ever glitched without dropping BLE, and detects silent zombie links faster.
            if (lotus && carConnected && wasConnected && engine.isConnected() && !cameraWarning
                    && shown.on && !fader.active(now)) {
                if (lastLotusKeepaliveAt == 0) {
                    lastLotusKeepaliveAt = now;
                } else if (now - lastLotusKeepaliveAt >= LOTUS_KEEPALIVE_MS) {
                    lastLotusKeepaliveAt = now;
                    engine.requestColorResend();
                }
            } else {
                lastLotusKeepaliveAt = now;
            }
            long startupFade = fadeMs == 0 || cameraWarning ? 0 : STARTUP_FADE_MS;
            long sentBefore = engine.getSuccessfulWrites();
            try { engine.tick(now, startupFade); } catch (RuntimeException error) {
                RelayStatus.target = RelayStatus.stamp("오류 " + error.getClass().getSimpleName());
                DiagLog.event("error", logName + " " + error);
            }
            boolean connectedNow = engine.isConnected();
            if (connectedNow && !wasConnected) {
                lastLotusKeepaliveAt = now;
                handler.removeCallbacks(reconnectResend);
                handler.removeCallbacks(reconnectResendLate);
                handler.postDelayed(reconnectResend, RECONNECT_CONFIRM_1_MS);
                handler.postDelayed(reconnectResendLate, RECONNECT_CONFIRM_2_MS);
            } else if (!connectedNow && wasConnected) {
                handler.removeCallbacks(reconnectResend);
                handler.removeCallbacks(reconnectResendLate);
            }
            wasConnected = connectedNow;
            if (zengge && cameraWarning && engine.getSuccessfulWrites() != sentBefore) {
                if (shown.on) warningOnWrites++;
                else warningOffWrites++;
                RelayStatus.zenggeWarningWrites = warningOnWrites + " / " + warningOffWrites;
            }
        }

        /** Re-reads tone and fade settings and re-applies the last state at once (live preview). */
        final Runnable reloadTone = new Runnable() {
            public void run() {
                Prefs prefs = new Prefs(RelayService.this);
                if (customId != null) {
                    CustomLampProfile profile = findCustom(prefs, customId);
                    if (profile != null) tone = prefs.toneForCustom(profile);
                } else {
                    tone = prefs.tone(zengge);
                }
                hue = prefs.hueBrightness();
                dayNight = prefs.dayNightBrightness();
                fadeMs = prefs.fadeMs();
                int hour = currentHour();
                lastEffectiveDay = dayNight.effectiveIsDay(carDayNight, hour);
                RelayStatus.dayNightSummary = formatDayNightSummary(dayNight, carDayNight, hour);
                if (lastMapped != null) {
                    long now = SystemClock.elapsedRealtime();
                    AmbientState next = toned(lastMapped);
                    lastLotusKeepaliveAt = now;
                    fader.target(next, now, 0);
                    if (lotus) engine.requestFullResend();
                    DiagLog.event("tone", logName + " 최대 " + tone.maxBrightness + "% (" + RelayStatus.dayNightSummary
                            + ") → 출력 밝기 " + next.brightness + "%");
                }
            }
        };

        /** Tone correction, hue brightness ratio, then day/night auto-brightness multiplier. */
        AmbientState toned(AmbientState state) {
            AmbientState out = hue.apply(state, tone.apply(state));
            out = dayNight.apply(out, carDayNight, currentHour());
            if (lotus && out.on && out.brightness < 1) {
                out = new AmbientState(out.red, out.green, out.blue, 1, true);
            }
            return out;
        }

        void show(final AmbientState state, final boolean warningFrame) {
            handler.post(new Runnable() {
                public void run() {
                    long now = SystemClock.elapsedRealtime();
                    // During a steady camera alert (blink off), the car still repeats red-ON every second.
                    // Refreshing the color frame once per second heals any lamp that missed the first write.
                    if (state.equals(lastMapped) && warningFrame == cameraWarning) {
                        if (warningFrame && state.on) {
                            engine.requestColorResend();
                            render(now);
                        }
                        return;
                    }
                    handler.removeCallbacks(warningResend);
                    recoveryFade = !warningFrame && (cameraWarning || (recoveryFade && fader.active(now)));
                    lastMapped = state;
                    cameraWarning = warningFrame;
                    lastLotusKeepaliveAt = now;
                    // The factory alert blinks once a second; a fade would blur and delay it.
                    // Instant lamps (Zengge / instant custom) send one ordinary color immediately.
                    long duration = warningFrame || (instant && !recoveryFade) ? 0 : fadeMs;
                    fader.target(toned(state), now, duration);
                    // Send immediately for all lamps on camera alerts so Lotus and Zengge stay in lockstep.
                    if (instant || warningFrame) render(now);
                    if (warningFrame && state.on) {
                        handler.postDelayed(warningResend, ALERT_CONFIRM_RESEND_MS);
                    }
                }
            });
        }

        void stop() {
            handler.removeCallbacksAndMessages(null);
            handler.post(new Runnable() { public void run() { engine.setEnabled(false); } });
            thread.quitSafely();
        }
    }

    private static int currentHour() {
        return Calendar.getInstance().get(Calendar.HOUR_OF_DAY);
    }

    static String formatDayNightSummary(DayNightBrightness policy, Boolean carDay, int hour) {
        if (policy.mode == DayNightBrightness.MODE_OFF) return "꺼짐";
        Boolean isDay = policy.effectiveIsDay(carDay, hour);
        int ratio = policy.ratioFor(carDay, hour);
        String source = policy.usingCarSignal(carDay)
                ? "차량 조도"
                : (policy.mode == DayNightBrightness.MODE_CAR_AUTO ? "시간대 폴백" : "시간대");
        return (Boolean.TRUE.equals(isDay) ? "주간 " : "야간 ") + ratio + "% (" + source + ")";
    }

    private static CustomLampProfile findCustom(Prefs prefs, String id) {
        for (CustomLampProfile p : prefs.customLamps()) {
            if (p.id.equals(id)) return p;
        }
        return null;
    }

    @Override public IBinder onBind(Intent intent) { return null; }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null && ACTION_RELOAD_THEMES.equals(intent.getAction())) {
            reloadThemes = true;
            for (Lamp lamp : lamps) lamp.handler.post(lamp.reloadTone);
            return START_STICKY;
        }
        if (intent != null && ACTION_RELOAD_LAMPS.equals(intent.getAction())) {
            if (started && btAdapter != null) reloadCustomLamps(new Prefs(this));
            return START_STICKY;
        }
        if (intent != null && ACTION_RESEND_NOW.equals(intent.getAction())) {
            DiagLog.event("app", "수동 색·밝기 재전송 요청");
            for (Lamp lamp : lamps) lamp.resendNow();
            return START_STICKY;
        }
        if (intent != null && ACTION_RECONNECT_LAMPS.equals(intent.getAction())) {
            DiagLog.event("app", "수동 조명 BLE 재연결 요청");
            for (Lamp lamp : lamps) lamp.reconnectNow();
            return START_STICKY;
        }
        // startForegroundService() requires startForeground() on every start, even one that exits at once.
        startInForeground();
        DiagLog.init(this);
        if (started) return START_STICKY;
        final Prefs prefs = new Prefs(this);
        BluetoothManager manager = getSystemService(BluetoothManager.class);
        final BluetoothAdapter adapter = manager == null ? null : manager.getAdapter();
        if (adapter == null || prefs.car() == null || !prefs.anyLamp()) {
            RelayStatus.car("차량/조명 선택 필요");
            stopForeground(STOP_FOREGROUND_REMOVE);
            stopSelf();
            return START_NOT_STICKY;
        }
        btAdapter = adapter;
        started = true;
        List<CustomLampProfile> customEnabled = prefs.enabledCustomLamps();
        DiagLog.event("app", "중계 시작 " + versionName()
                + (prefs.lamp() != null ? " Lotus" : "") + (prefs.zengge() != null ? " Zengge" : "")
                + (customEnabled.isEmpty() ? "" : " 커스텀" + customEnabled.size() + "개")
                + (prefs.power() ? " 전원옵션" : ""));
        RelayStatus.reset();
        RelayStatus.running = true;

        // ColorTone already scales brightness to the lamp maximum, so the engines pass it through.
        if (prefs.lamp() != null) {
            GattTransport lotus = GattTransport.lotus(this, adapter, prefs.lamp());
            lamps.add(new Lamp("lotus-sync", false, false, null, prefs.power()
                    ? SyncEngine.forLotusWithStaticPower(lotus, 100) : SyncEngine.forObservedLotus(lotus, 100)));
        }
        if (prefs.zengge() != null) {
            GattTransport zengge = GattTransport.zengge(this, adapter, prefs.zengge());
            lamps.add(new Lamp("zengge-sync", true, true, null,
                    SyncEngine.forScaledColor(zengge, new ZenggeFrames.Codec(prefs.zenggeOrder()), 100)));
        }
        for (CustomLampProfile profile : customEnabled) {
            startCustomLamp(adapter, profile);
        }

        carThread = new Thread(new Runnable() {
            public void run() { carLoop(adapter, prefs); }
        }, "car-link");
        carThread.start();
        final String carAddress = prefs.car();
        carAclReceiver = new BroadcastReceiver() {
            @Override public void onReceive(Context context, Intent intent) {
                BluetoothDevice device = intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE, BluetoothDevice.class);
                if (device == null || !carAddress.equalsIgnoreCase(device.getAddress())) return;
                fastRetryUntil = SystemClock.elapsedRealtime() + FAST_WINDOW_MS;
                DiagLog.event("car", "차량 블루투스 연결 감지 → 즉시 재접속");
                for (Lamp lamp : lamps) lamp.onCarActive(false);
                synchronized (carWake) { carWake.notifyAll(); }
            }
        };
        registerReceiver(carAclReceiver, new IntentFilter(BluetoothDevice.ACTION_ACL_CONNECTED), Context.RECEIVER_EXPORTED);
        watchdog = new Thread(new Runnable() {
            public void run() { watchCarLink(); }
        }, "car-watchdog");
        watchdog.start();
        return START_STICKY;
    }

    private void startCustomLamp(BluetoothAdapter adapter, CustomLampProfile profile) {
        GattTransport transport = GattTransport.custom(this, adapter, profile);
        Lamp lamp = new Lamp("custom-" + profile.id, false, profile.instant, profile.id,
                SyncEngine.forScaledColor(transport, profile.newCodec(), 100));
        lamps.add(lamp);
        AmbientState current = lastPushedState;
        if (current != null) lamp.show(current, lastPushedWarning);
    }

    private void reloadCustomLamps(Prefs prefs) {
        List<Lamp> oldCustom = new ArrayList<Lamp>();
        for (Lamp lamp : lamps) {
            if (lamp.customId != null) oldCustom.add(lamp);
        }
        for (Lamp lamp : oldCustom) {
            lamps.remove(lamp);
            lamp.stop();
            RelayStatus.clearCustom(lamp.customId);
        }
        List<CustomLampProfile> enabled = prefs.enabledCustomLamps();
        DiagLog.event("app", "사제 조명 재적용 (" + enabled.size() + "개 활성)");
        for (CustomLampProfile profile : enabled) {
            startCustomLamp(btAdapter, profile);
        }
    }

    /** Closes a silent car link so the car loop reconnects. */
    private void watchCarLink() {
        while (!stopping) {
            BluetoothSocket open = socket;
            if (open != null && SystemClock.elapsedRealtime() - lastLineAt > LINK_TIMEOUT_MS) {
                RelayStatus.car("응답 없음, 재연결");
                try { open.close(); } catch (IOException ignored) { }
            }
            try { Thread.sleep(1000); } catch (InterruptedException e) { return; }
        }
    }

    private void carLoop(BluetoothAdapter adapter, Prefs prefs) {
        VehicleProfile profile = prefs.vehicleProfile();
        K8LotusMapping mapping = prefs.createMapping();
        DriveModeLight driveLight = prefs.driveModeLight();
        boolean alertBlink = prefs.alertBlink();
        int driveMode = 0;
        long backoff = 3000;
        while (!stopping) {
            try {
                BluetoothDevice car = adapter.getRemoteDevice(prefs.car());
                RelayStatus.car("연결 중");
                BluetoothSocket opened = car.createRfcommSocketToServiceRecord(RelayProtocol.SERVICE_UUID);
                lastLineAt = SystemClock.elapsedRealtime();
                socket = opened;
                opened.connect();
                lastLineAt = SystemClock.elapsedRealtime();
                carConnected = true;
                for (Lamp lamp : lamps) lamp.onCarActive(true);
                RelayStatus.car("연결됨");
                backoff = 3000;
                BufferedReader reader = new BufferedReader(new InputStreamReader(opened.getInputStream(), "US-ASCII"));
                SmlStatus lastNormalStatus = null;
                // Base color without the My Drive Auto sport red, for the end of a camera alert.
                SportBaseColor sportBase = new SportBaseColor();
                AlertTailFilter alertTail = new AlertTailFilter();
                sportBase.onDriveMode(driveMode);
                boolean warning = false;
                String line;
                while (!stopping && (line = reader.readLine()) != null) {
                    lastLineAt = SystemClock.elapsedRealtime();
                    if (reloadThemes) {
                        reloadThemes = false;
                        profile = prefs.vehicleProfile();
                        mapping = prefs.createMapping();
                        driveLight = prefs.driveModeLight();
                        alertBlink = prefs.alertBlink();
                        if (!warning && lastNormalStatus != null)
                            handleStatus(profile, mapping, driveLight, driveMode, lastNormalStatus, false);
                    }
                    Integer mode = RelayProtocol.decodeDriveMode(line);
                    if (mode != null) {
                        DiagLog.event("rx", line.trim());
                        driveMode = mode.intValue();
                        sportBase.onDriveMode(driveMode);
                        RelayStatus.driveMode = driveMode;
                        if (!warning && lastNormalStatus != null)
                            handleStatus(profile, mapping, driveLight, driveMode, lastNormalStatus, false);
                        continue;
                    }
                    int[] feedback = RelayProtocol.decodeMyDrive(line);
                    if (feedback != null) {
                        DiagLog.event("rx", line.trim());
                        sportBase.onMyDrive(feedback);
                        RelayStatus.myDrive = RelayStatus.stamp("엔진 " + feedback[0] + " / 서스 " + feedback[1]
                                + " / 핸들 " + feedback[2]);
                        continue;
                    }
                    Boolean day = RelayProtocol.decodeDayNight(line);
                    if (day != null) {
                        DiagLog.event("rx", line.trim());
                        carDayNight = day;
                        RelayStatus.carDayNight = day;
                        for (Lamp lamp : lamps) lamp.onCarDayNightChanged();
                        continue;
                    }
                    Boolean alert = RelayProtocol.decodeAlert(line);
                    if (alert != null) {
                        DiagLog.event("rx", line.trim());
                        boolean ended = warning && !alert.booleanValue();
                        warning = alert.booleanValue();
                        if (warning) alertTail.onAlertStart();
                        else alertTail.onAlertEnd(SystemClock.elapsedRealtime());
                        RelayStatus.target = RelayStatus.stamp(warning ? "과속 카메라 경고 시작" : "과속 카메라 경고 끝");
                        // Restore promptly even if the relay deduplicates the next normal SML.
                        // If we joined mid-alert, wait for the first normal SML instead.
                        if (ended && lastNormalStatus != null) {
                            // A sport red kept from before the alert is stale once sport ended during it.
                            SmlStatus restore = sportBase.afterAlert(lastNormalStatus);
                            if (restore != lastNormalStatus) {
                                DiagLog.event("alert", "경고 끝: 스포츠가 끝나 기본색으로 복귀");
                                lastNormalStatus = restore;
                            }
                            handleStatus(profile, mapping, driveLight, driveMode, restore, false);
                        }
                        continue;
                    }
                    byte[] raw;
                    try { raw = RelayProtocol.decodeLine(line); }
                    catch (IllegalArgumentException bad) { continue; }
                    if (raw == null) continue;
                    DiagLog.event("rx", line.trim());
                    SmlStatus status = SmlStatus.parse(raw);
                    if (warning) {
                        alertTail.onAlertStatus(status);
                    } else if (alertTail.shouldDropPostAlert(status, SystemClock.elapsedRealtime())) {
                        DiagLog.event("alert", "경고 끝 직후 잔여 빨강 무시");
                        continue;
                    }
                    // 0.5.9: 깜빡임을 끈 경우 경고 중 빨강 켜짐 프레임만 따라가고 꺼짐 프레임은 버린다 → 깜빡이지 않고 빨강 유지.
                    // (순정 경고 = 빨강 상태 1초 간격 켜짐/꺼짐. 경고 끝 복귀는 위 ALERT 0 처리 그대로.)
                    if (warning && !alertBlink) {
                        AmbientState frame = mapping.map(status);
                        if (frame == null || !frame.on) continue;
                    }
                    if (!warning) {
                        lastNormalStatus = status;
                        sportBase.onNormalStatus(status);
                    }
                    handleStatus(profile, mapping, driveLight, driveMode, status, warning);
                }
                RelayStatus.car("연결 끊김");
            } catch (IOException error) {
                RelayStatus.car("연결 실패, " + (SystemClock.elapsedRealtime() < fastRetryUntil ? FAST_RETRY_MS : backoff) / 1000
                        + "초 후 재시도 (시동 시 즉시)");
            } catch (SecurityException error) {
                RelayStatus.car("블루투스 권한 없음");
            } catch (IllegalArgumentException error) {
                RelayStatus.car("차량 주소 오류");
            } finally {
                carConnected = false;
                carDayNight = null;
                RelayStatus.carDayNight = null;
                for (Lamp lamp : lamps) lamp.onCarIdle();
                BluetoothSocket open = socket;
                socket = null;
                if (open != null) try { open.close(); } catch (IOException ignored) { }
            }
            if (stopping) break;
            boolean fast = SystemClock.elapsedRealtime() < fastRetryUntil;
            long wait = fast ? FAST_RETRY_MS : backoff;
            synchronized (carWake) {
                // An ACL connection to the car (ignition on) wakes this wait early.
                long wokeBefore = fastRetryUntil;
                try { carWake.wait(wait); } catch (InterruptedException e) { if (stopping) break; }
                if (fastRetryUntil != wokeBefore) backoff = FAST_RETRY_MS;
            }
            backoff = SystemClock.elapsedRealtime() < fastRetryUntil ? FAST_RETRY_MS : Math.min(SLOW_RETRY_MAX_MS, backoff * 2);
        }
    }

    private void handleStatus(VehicleProfile profile, K8LotusMapping mapping, DriveModeLight driveLight,
                              int driveMode, SmlStatus status, boolean warning) {
        RelayStatus.raw = RelayStatus.stamp(RelayProtocol.encodeStatus(status.rawBytes()).substring(4));
        RelayStatus.brightnessRaw = status.brightnessRaw;
        RelayStatus.themeKey = K8LotusMapping.isDirectColor(status) ? null : K8LotusMapping.themeKey(status);
        AmbientState mapped = mapping.map(status);
        RelayStatus.effectiveMaxRaw = mapping.effectiveMaxOnRaw();
        boolean linked = DriveModeLight.linked(status, profile);
        RelayStatus.driveLinked = linked;
        // My Drive changes arrive as confirmed SML. Item feedback is only diagnostic.
        AmbientState state = warning ? mapped : driveLight.apply(mapped, status, driveMode, profile);
        if (state == null) {
            RelayStatus.target = RelayStatus.stamp("알 수 없는 밝기 raw=" + status.brightnessRaw + " (밝기 범위 설정 필요)");
            return;
        }
        String target = (state.on ? "켜짐 " + state.brightness + "%" : "꺼짐")
                + " RGB " + state.red + "," + state.green + "," + state.blue
                + (warning ? " (경고)" : "") + " 모드 " + VehicleProfile.formatCode(driveMode) + (linked ? " 연동" : "");
        RelayStatus.target = RelayStatus.stamp(target);
        RelayStatus.currentOn = state.on;
        RelayStatus.currentR = state.red;
        RelayStatus.currentG = state.green;
        RelayStatus.currentB = state.blue;
        RelayStatus.currentBrightness = state.brightness;
        RelayStatus.currentWarning = warning;
        DiagLog.event("target", target);
        lastPushedState = state;
        lastPushedWarning = warning;
        for (Lamp lamp : lamps) lamp.show(state, warning);
    }

    private void startInForeground() {
        NotificationManager notifications = getSystemService(NotificationManager.class);
        notifications.createNotificationChannel(new NotificationChannel(CHANNEL, "앰비언트 중계", NotificationManager.IMPORTANCE_LOW));
        Notification notification = new Notification.Builder(this, CHANNEL)
                .setSmallIcon(android.R.drawable.stat_sys_data_bluetooth)
                .setContentTitle("K8 앰비언트 중계 실행 중")
                .setContentText("차량 순정 조명을 사제 조명에 맞춥니다")
                .setOngoing(true)
                .build();
        startForeground(1, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE);
    }

    private String versionName() {
        try { return getPackageManager().getPackageInfo(getPackageName(), 0).versionName; }
        catch (Exception error) { return "?"; }
    }

    @Override public void onDestroy() {
        DiagLog.event("app", "중계 중지");
        stopping = true;
        RelayStatus.running = false;
        BluetoothSocket open = socket;
        if (open != null) try { open.close(); } catch (IOException ignored) { }
        if (carAclReceiver != null) try { unregisterReceiver(carAclReceiver); } catch (IllegalArgumentException ignored) { }
        synchronized (carWake) { carWake.notifyAll(); }
        if (carThread != null) carThread.interrupt();
        if (watchdog != null) watchdog.interrupt();
        for (Lamp lamp : lamps) lamp.stop();
        lamps.clear();
        super.onDestroy();
    }
}
