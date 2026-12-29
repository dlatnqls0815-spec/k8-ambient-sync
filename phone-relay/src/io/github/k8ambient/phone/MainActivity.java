package io.github.k8ambient.phone;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothManager;
import android.bluetooth.le.BluetoothLeScanner;
import android.bluetooth.le.ScanCallback;
import android.bluetooth.le.ScanRecord;
import android.bluetooth.le.ScanResult;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Insets;
import android.graphics.Typeface;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.ParcelUuid;
import android.text.InputType;
import android.util.SparseArray;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.CompoundButton;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;
import io.github.k8ambient.core.ColorOrder;
import io.github.k8ambient.core.CustomLampProfile;
import io.github.k8ambient.core.CustomRgbTemplate;
import io.github.k8ambient.core.DayNightBrightness;
import io.github.k8ambient.core.VehicleProfile;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Setup and live dashboard for the plan B phone relay, styled after Samsung One UI 7/8.
 * Programmatic UI, no XML resources, automatic Light/Dark mode.
 */
public final class MainActivity extends Activity {
    private static final String[] PERMISSIONS = {
            Manifest.permission.BLUETOOTH_CONNECT,
            Manifest.permission.BLUETOOTH_SCAN,
            Manifest.permission.POST_NOTIFICATIONS
    };

    private final Handler ui = new Handler(Looper.getMainLooper());
    private Prefs prefs;
    private OneUiStyle st;
    private BluetoothAdapter adapter;

    // Header & master toggle
    private TextView headerPermBadge;
    private LinearLayout masterCard;
    private TextView masterTitle, masterSub;
    private Switch masterSwitch;
    private boolean syncingMaster, pendingTonePush;

    // Live dashboard card
    private View colorSwatch;
    private TextView liveColorTitle, liveColorSub, liveWarningPill;
    private View dotCar, dotLotus, dotZengge;
    private TextView statusCar, statusLotus, statusZengge;
    private LinearLayout customStatusBox;

    // Device rows
    private OneUiStyle.SettingRow rowCar, rowBasicLamps, rowZenggeOrder, rowManageCustom, rowVehicleProfile, rowDayNightMode;
    private EditText themeColor;
    private TextView diagText;

    @Override protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        prefs = new Prefs(this);
        st = new OneUiStyle(this);
        DiagLog.init(this);
        BluetoothManager manager = getSystemService(BluetoothManager.class);
        adapter = manager == null ? null : manager.getAdapter();

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(st.bg);
        root.setPadding(st.dp(16), st.dp(14), st.dp(16), st.dp(32));

        buildHeader(root);
        buildMasterToggleCard(root);
        buildLiveStatusCard(root);
        buildBehaviorCard(root);
        buildDeviceCard(root);
        buildBrightnessAndColorCards(root);
        buildAdvancedThemeAndVehicleCard(root);
        buildDiagnosticsCard(root);

        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(st.bg);
        scroll.setFillViewport(true);
        scroll.addView(root);
        if (getActionBar() != null) getActionBar().hide();
        scroll.setOnApplyWindowInsetsListener(new View.OnApplyWindowInsetsListener() {
            public WindowInsets onApplyWindowInsets(View view, WindowInsets insets) {
                Insets bars = insets.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
                view.setPadding(bars.left, bars.top, bars.right, bars.bottom);
                return WindowInsets.CONSUMED;
            }
        });
        setContentView(scroll);
        applySystemBars(scroll);
    }

    private void applySystemBars(View rootView) {
        final Window window = getWindow();
        if (window == null) return;
        window.setStatusBarColor(st.bg);
        window.setNavigationBarColor(st.bg);
        rootView.post(new Runnable() {
            public void run() {
                View decor = window.peekDecorView();
                if (decor == null) return;
                WindowInsetsController ctrl = decor.getWindowInsetsController();
                if (ctrl != null) {
                    int lightFlags = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
                            | WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS;
                    ctrl.setSystemBarsAppearance(st.dark ? 0 : lightFlags, lightFlags);
                }
            }
        });
    }

    private void buildHeader(LinearLayout root) {
        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setPadding(st.dp(8), st.dp(18), st.dp(8), st.dp(18));

        LinearLayout left = new LinearLayout(this);
        left.setOrientation(LinearLayout.VERTICAL);
        left.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView title = new TextView(this);
        title.setText("K8 앰비언트");
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 28);
        title.setTextColor(st.textPrimary);
        title.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        left.addView(title);

        TextView sub = new TextView(this);
        sub.setText("순정 앰비언트 실시간 연동 · v" + versionName());
        sub.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        sub.setTextColor(st.textSecondary);
        sub.setPadding(0, st.dp(3), 0, 0);
        left.addView(sub);
        header.addView(left);

        headerPermBadge = new TextView(this);
        headerPermBadge.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        headerPermBadge.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        headerPermBadge.setPadding(st.dp(12), st.dp(7), st.dp(12), st.dp(7));
        headerPermBadge.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                if (!granted()) requestPermissions(PERMISSIONS, 1);
                else toast("블루투스 권한이 정상적으로 허용되어 있습니다");
            }
        });
        header.addView(headerPermBadge);
        root.addView(header);
    }

    private void buildMasterToggleCard(LinearLayout root) {
        masterCard = new LinearLayout(this);
        masterCard.setOrientation(LinearLayout.HORIZONTAL);
        masterCard.setGravity(Gravity.CENTER_VERTICAL);
        masterCard.setPadding(st.dp(22), st.dp(18), st.dp(18), st.dp(18));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMargins(0, 0, 0, st.dp(12));
        masterCard.setLayoutParams(lp);

        LinearLayout texts = new LinearLayout(this);
        texts.setOrientation(LinearLayout.VERTICAL);
        texts.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        masterTitle = new TextView(this);
        masterTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18);
        masterTitle.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        texts.addView(masterTitle);

        masterSub = new TextView(this);
        masterSub.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        masterSub.setPadding(0, st.dp(3), 0, 0);
        texts.addView(masterSub);
        masterCard.addView(texts);

        masterSwitch = new Switch(this);
        st.styleSwitch(masterSwitch);
        masterSwitch.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
            public void onCheckedChanged(CompoundButton b, boolean checked) {
                if (syncingMaster) return;
                if (checked) {
                    if (!granted()) {
                        toast("먼저 블루투스 권한을 허용해 주세요");
                        requestPermissions(PERMISSIONS, 1);
                        syncMasterUi(false);
                        return;
                    }
                    if (prefs.car() == null || !prefs.anyLamp()) {
                        toast("아래에서 차량과 조명을 먼저 선택해 주세요");
                        syncMasterUi(false);
                        return;
                    }
                    prefs.setAuto(true);
                    startForegroundService(new Intent(MainActivity.this, RelayService.class));
                    syncMasterUi(true);
                } else {
                    prefs.setAuto(false);
                    stopService(new Intent(MainActivity.this, RelayService.class));
                    syncMasterUi(false);
                }
            }
        });
        masterCard.addView(masterSwitch);
        masterCard.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { masterSwitch.toggle(); }
        });
        root.addView(masterCard);
        syncMasterUi(RelayStatus.running);
    }

    private void syncMasterUi(boolean active) {
        syncingMaster = true;
        masterSwitch.setChecked(active);
        syncingMaster = false;
        if (active) {
            int activeBg = st.dark ? 0xFF1A5BC2 : 0xFF0381FE;
            masterCard.setBackground(st.rippleRounded(activeBg, 26));
            masterTitle.setText("중계 사용 중");
            masterTitle.setTextColor(0xFFFFFFFF);
            masterSub.setText("시동 걸면 자동으로 차량과 조명에 연결됩니다");
            masterSub.setTextColor(0xDDF0F6FF);
            masterSwitch.setTrackTintList(android.content.res.ColorStateList.valueOf(0x55FFFFFF));
            masterSwitch.setThumbTintList(android.content.res.ColorStateList.valueOf(0xFFFFFFFF));
        } else {
            masterCard.setBackground(st.rippleRounded(st.cardBg, 26));
            masterTitle.setText("중계 꺼짐");
            masterTitle.setTextColor(st.textPrimary);
            masterSub.setText("켜면 순정 앰비언트 색상을 사제 조명에 맞춥니다");
            masterSub.setTextColor(st.textSecondary);
            st.styleSwitch(masterSwitch);
        }
    }

    private void buildLiveStatusCard(LinearLayout root) {
        LinearLayout card = st.card(root);

        // Live ambient color banner
        LinearLayout colorRow = new LinearLayout(this);
        colorRow.setOrientation(LinearLayout.HORIZONTAL);
        colorRow.setGravity(Gravity.CENTER_VERTICAL);
        colorRow.setPadding(st.dp(20), st.dp(18), st.dp(20), st.dp(16));

        colorSwatch = new View(this);
        LinearLayout.LayoutParams swatchLp = new LinearLayout.LayoutParams(st.dp(44), st.dp(44));
        swatchLp.setMarginEnd(st.dp(14));
        colorSwatch.setLayoutParams(swatchLp);
        colorSwatch.setBackground(st.circle(st.cardSubtle, st.dividerColor, 1));
        colorRow.addView(colorSwatch);

        LinearLayout colorInfo = new LinearLayout(this);
        colorInfo.setOrientation(LinearLayout.VERTICAL);
        colorInfo.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        liveColorTitle = new TextView(this);
        liveColorTitle.setText("차량 신호 대기 중");
        liveColorTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        liveColorTitle.setTextColor(st.textPrimary);
        liveColorTitle.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        colorInfo.addView(liveColorTitle);

        liveColorSub = new TextView(this);
        liveColorSub.setText("차량과 연결되면 현재 색상이 표시됩니다");
        liveColorSub.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        liveColorSub.setTextColor(st.textSecondary);
        liveColorSub.setPadding(0, st.dp(2), 0, 0);
        colorInfo.addView(liveColorSub);
        colorRow.addView(colorInfo);

        liveWarningPill = new TextView(this);
        liveWarningPill.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        liveWarningPill.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        liveWarningPill.setPadding(st.dp(10), st.dp(5), st.dp(10), st.dp(5));
        liveWarningPill.setVisibility(View.GONE);
        colorRow.addView(liveWarningPill);
        card.addView(colorRow);

        st.divider(card);

        // Connection status list inside hero card
        LinearLayout statusBox = new LinearLayout(this);
        statusBox.setOrientation(LinearLayout.VERTICAL);
        statusBox.setPadding(st.dp(20), st.dp(12), st.dp(20), st.dp(16));

        View[] carViews = addConnectionLine(statusBox, "차량 중계");
        dotCar = carViews[0];
        statusCar = (TextView) carViews[1];

        View[] lotusViews = addConnectionLine(statusBox, "조명 1 (Lotus)");
        dotLotus = lotusViews[0];
        statusLotus = (TextView) lotusViews[1];

        View[] zenggeViews = addConnectionLine(statusBox, "조명 2 (Zengge)");
        dotZengge = zenggeViews[0];
        statusZengge = (TextView) zenggeViews[1];

        customStatusBox = new LinearLayout(this);
        customStatusBox.setOrientation(LinearLayout.VERTICAL);
        statusBox.addView(customStatusBox);

        LinearLayout actionRow = horizontalRow(st.dp(12));
        Button resendBtn = st.tonalButton(actionRow, "색·밝기 다시 맞추기", new View.OnClickListener() {
            public void onClick(View v) {
                if (!RelayStatus.running) {
                    toast("먼저 위에서 중계를 켜 주세요");
                    return;
                }
                sendServiceAction(RelayService.ACTION_RESEND_NOW);
                toast("현재 색·밝기를 조명에 다시 보냈습니다");
            }
        });
        setWeight(resendBtn, 1f, 0, st.dp(4));

        Button reconnectBtn = st.subtleButton(actionRow, "조명 다시 연결", new View.OnClickListener() {
            public void onClick(View v) {
                if (!RelayStatus.running) {
                    toast("먼저 위에서 중계를 켜 주세요");
                    return;
                }
                sendServiceAction(RelayService.ACTION_RECONNECT_LAMPS);
                toast("조명 블루투스를 끊고 새로 연결합니다 (약 5초 소요)");
            }
        });
        setWeight(reconnectBtn, 1f, st.dp(4), 0);
        statusBox.addView(actionRow);

        card.addView(statusBox);
    }

    private View[] addConnectionLine(LinearLayout parent, String nameLabel) {
        LinearLayout line = new LinearLayout(this);
        line.setOrientation(LinearLayout.HORIZONTAL);
        line.setGravity(Gravity.CENTER_VERTICAL);
        line.setPadding(0, st.dp(6), 0, st.dp(6));

        View dot = new View(this);
        LinearLayout.LayoutParams dotLp = new LinearLayout.LayoutParams(st.dp(10), st.dp(10));
        dotLp.setMarginEnd(st.dp(10));
        dot.setLayoutParams(dotLp);
        dot.setBackground(st.circle(st.textMuted, 0, 0));
        line.addView(dot);

        TextView name = new TextView(this);
        name.setText(nameLabel);
        name.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        name.setTextColor(st.textPrimary);
        name.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        name.setLayoutParams(new LinearLayout.LayoutParams(st.dp(122), ViewGroup.LayoutParams.WRAP_CONTENT));
        line.addView(name);

        TextView value = new TextView(this);
        value.setText("-");
        value.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        value.setTextColor(st.textSecondary);
        value.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        value.setGravity(Gravity.END);
        line.addView(value);

        parent.addView(line);
        return new View[] {dot, value};
    }

    private void buildBehaviorCard(LinearLayout root) {
        st.sectionTitle(root, "동작 설정");
        LinearLayout card = st.card(root);

        st.switchRow(card,
                "과속 단속 때 깜빡이기",
                "끄면 깜빡이지 않고 빨간색을 유지합니다",
                prefs.alertBlink(),
                new CompoundButton.OnCheckedChangeListener() {
                    public void onCheckedChanged(CompoundButton b, boolean checked) {
                        prefs.setAlertBlink(checked);
                        notifyProfileChanged();
                    }
                });

        st.divider(card);

        st.switchRow(card,
                "순정 꺼짐 때 Lotus 조명도 끄기",
                "순정 앰비언트를 끄면 전원 명령으로 같이 끕니다 (재시작 후 적용)",
                prefs.power(),
                new CompoundButton.OnCheckedChangeListener() {
                    public void onCheckedChanged(CompoundButton b, boolean checked) {
                        prefs.setPower(checked);
                        toast("중계를 껐다 켜면 적용됩니다");
                    }
                });
    }

    private void buildDeviceCard(LinearLayout root) {
        st.sectionTitle(root, "기기 연결");
        LinearLayout card = st.card(root);

        rowCar = st.settingRow(card, "차량 헤드유닛 선택", mask(prefs.car()), new View.OnClickListener() {
            public void onClick(View v) { chooseCar(); }
        });
        st.divider(card);

        rowBasicLamps = st.settingRow(card, "기본 조명 찾기 (Lotus · Zengge)", basicLampSummary(), new View.OnClickListener() {
            public void onClick(View v) { scanLamp(); }
        });
        st.divider(card);

        rowZenggeOrder = st.settingRow(card, "Zengge 색 순서",
                "현재 " + prefs.zenggeOrder().name() + " (빨강·초록이 바뀌어 보이면 GRB)",
                new View.OnClickListener() {
                    public void onClick(View v) { chooseOrder(); }
                });
        st.divider(card);

        st.settingRow(card, "저장된 기본 조명 지우기", "Lotus 또는 Zengge 등록 해제", new View.OnClickListener() {
            public void onClick(View v) { clearLamp(); }
        });
        st.divider(card);

        st.settingRow(card, "다른 사제 엠비언트 추가", "BLE 스캔 · RGB 형식 등록 및 테스트", new View.OnClickListener() {
            public void onClick(View v) { scanCustomLamp(); }
        });
        st.divider(card);

        rowManageCustom = st.settingRow(card, "등록된 사제 엠비언트 관리", "", new View.OnClickListener() {
            public void onClick(View v) { manageCustomLamps(); }
        });
        updateDeviceLabels();
    }

    private void buildBrightnessAndColorCards(LinearLayout root) {
        st.sectionTitle(root, "밝기 · 전환 속도");
        LinearLayout mainSliders = st.card(root);
        mainSliders.setPadding(st.dp(20), st.dp(14), st.dp(20), st.dp(14));

        slider(mainSliders, "색 전환 속도", Prefs.FADE_MS, 0, 3000, 100, "ms", 0);
        slider(mainSliders, "색 깊이 (감마, 높을수록 진함)", Prefs.GAMMA, 10, 30, 1, "", 0);
        slider(mainSliders, "Lotus 최대 밝기", Prefs.MAX, 5, 50, 1, "%", 0);
        TextView lotusHint = new TextView(this);
        lotusHint.setText("권장 15~25% · 너무 높이면 전력 부족으로 조명이 무지개 모드로 초기화될 수 있어요");
        lotusHint.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        lotusHint.setTextColor(st.textSecondary);
        lotusHint.setPadding(st.dp(2), 0, st.dp(2), st.dp(6));
        mainSliders.addView(lotusHint);
        slider(mainSliders, "Zengge 최대 밝기", Prefs.ZENGGE_MAX, 5, 100, 1, "%", 0);

        LinearLayout autoCard = st.card(root);
        rowDayNightMode = st.settingRow(autoCard, "주간/야간 자동 밝기 연동", dayNightModeSubtitle(), new View.OnClickListener() {
            public void onClick(View v) { chooseDayNightMode(); }
        });
        st.divider(autoCard);
        LinearLayout autoSliders = new LinearLayout(this);
        autoSliders.setOrientation(LinearLayout.VERTICAL);
        autoSliders.setPadding(st.dp(20), st.dp(10), st.dp(20), st.dp(14));
        slider(autoSliders, "주간 밝기 배율 (낮에 더 밝게)", Prefs.DAY_RATIO,
                DayNightBrightness.MIN_DAY_RATIO, 180, 5, "%", 0xFFFFB300);
        slider(autoSliders, "야간 밝기 배율 (밤·터널에서 낮춤)", Prefs.NIGHT_RATIO,
                DayNightBrightness.MIN_NIGHT_RATIO, DayNightBrightness.MAX_NIGHT_RATIO, 5, "%", 0xFF5C6BC0);
        TextView autoHint = new TextView(this);
        autoHint.setText("차량 조도 센서 우선 적용(미수신 시 07~18시 기준 자동 전환) · 주간에도 Lotus 과밝기 주의");
        autoHint.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        autoHint.setTextColor(st.textSecondary);
        autoHint.setPadding(st.dp(2), st.dp(4), st.dp(2), 0);
        autoSliders.addView(autoHint);
        autoCard.addView(autoSliders);

        LinearLayout detailBox = st.collapsibleCard(root,
                "세부 색 보정 (RGB 비율 · 색별 밝기)",
                "조명 색감이나 특정 색 밝기가 다를 때만 조절하세요",
                false);
        detailBox.setPadding(st.dp(20), st.dp(12), st.dp(20), st.dp(14));

        slider(detailBox, "빨강 비율", Prefs.RED, 0, 100, 1, "%", 0xFFE53935);
        slider(detailBox, "초록 비율", Prefs.GREEN, 0, 100, 1, "%", 0xFF2EB872);
        slider(detailBox, "파랑 비율", Prefs.BLUE, 0, 100, 1, "%", 0xFF2979FF);

        TextView hueNote = new TextView(this);
        hueNote.setText("색별 밝기 (최대 밝기 대비 비율, 100% = 기본)");
        hueNote.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        hueNote.setTextColor(st.textSecondary);
        hueNote.setPadding(0, st.dp(12), 0, st.dp(6));
        detailBox.addView(hueNote);

        String[] hueNames = {"빨강 밝기", "따뜻한 색(주황·노랑)", "초록 밝기", "하늘 밝기", "파랑 밝기", "보라 밝기"};
        int[] hueColors = {0xFFE53935, 0xFFFF9800, 0xFF2EB872, 0xFF00B8D4, 0xFF2979FF, 0xFF9C27B0};
        for (int i = 0; i < hueNames.length; i++) {
            slider(detailBox, hueNames[i], Prefs.HUE_KEYS[i], 20, 300, 5, "%", hueColors[i]);
        }
    }

    private void buildAdvancedThemeAndVehicleCard(LinearLayout root) {
        st.sectionTitle(root, "테마 · 차종 고급 설정");
        LinearLayout adv = st.collapsibleCard(root,
                "순정 테마 색 · 드라이브 모드 · 타 차종 설정",
                "평소엔 건드리지 않아도 자동으로 맞춰집니다",
                false);

        // Vehicle profile & brightness range rows
        rowVehicleProfile = st.settingRow(adv, "차종 프로필", prefs.vehicleProfile().name, new View.OnClickListener() {
            public void onClick(View v) { chooseVehicleProfile(); }
        });
        st.divider(adv);
        st.settingRow(adv, "순정 밝기 원시값 범위 설정", "K8 외 현대·기아·제네시스 Gen5W 밝기 맞춤", new View.OnClickListener() {
            public void onClick(View v) { openBrightnessRangeDialog(); }
        });
        st.divider(adv);

        LinearLayout inner = new LinearLayout(this);
        inner.setOrientation(LinearLayout.VERTICAL);
        inner.setPadding(st.dp(20), st.dp(14), st.dp(20), st.dp(18));

        // Theme color assignment
        subLabel(inner, "순정 테마(드림퍼플 등)일 때 사제 색 지정 (R,G,B)");
        themeColor = st.editField("예: 126,0,255", "");
        themeColor.setInputType(InputType.TYPE_CLASS_TEXT);
        inner.addView(themeColor);

        LinearLayout themeBtns = horizontalRow(st.dp(8));
        Button saveTheme = st.primaryButton(themeBtns, "지금 테마에 지정", new View.OnClickListener() {
            public void onClick(View v) { assignTheme(Prefs.parseRgb(themeColor.getText().toString()), true); }
        });
        setWeight(saveTheme, 1f, 0, st.dp(4));
        Button clearTheme = st.subtleButton(themeBtns, "지정 색 지우기", new View.OnClickListener() {
            public void onClick(View v) { assignTheme(null, false); }
        });
        setWeight(clearTheme, 1f, st.dp(4), 0);
        inner.addView(themeBtns);

        // Drive mode colors
        subLabel(inner, "드라이브 모드 연동 색 (순정 연동 켜짐일 때)");
        driveColorRow(inner, "에코 색", Prefs.DRIVE_ECO);
        driveColorRow(inner, "스포츠 색", Prefs.DRIVE_SPORT);

        // Quick mode code assign
        subLabel(inner, "타 차종용: 현재 수신된 드라이브 모드 코드 원터치 지정");
        LinearLayout modeRow = horizontalRow(st.dp(4));
        quickModeAssignButton(modeRow, "→ 에코", VehicleProfile.ROLE_ECO, "에코");
        quickModeAssignButton(modeRow, "→ 스포츠", VehicleProfile.ROLE_SPORT, "스포츠");
        quickModeAssignButton(modeRow, "→ 일반", VehicleProfile.ROLE_NORMAL, "일반(사용자색)");
        inner.addView(modeRow);

        adv.addView(inner);
    }

    private void buildDiagnosticsCard(LinearLayout root) {
        st.sectionTitle(root, "진단");
        LinearLayout diagBox = st.collapsibleCard(root,
                "상세 진단 정보",
                "순정 원시값 · 보낸 패킷 수 · 진단 로그 경로",
                false);

        diagText = new TextView(this);
        diagText.setTextIsSelectable(true);
        diagText.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        diagText.setTextColor(st.textSecondary);
        diagText.setTypeface(Typeface.MONOSPACE);
        diagText.setLineSpacing(st.dp(3), 1f);
        diagText.setPadding(st.dp(20), st.dp(14), st.dp(20), st.dp(18));
        diagBox.addView(diagText);
    }

    private void subLabel(LinearLayout parent, String text) {
        TextView view = new TextView(this);
        view.setText(text);
        view.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        view.setTextColor(st.textSecondary);
        view.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        view.setPadding(0, st.dp(14), 0, st.dp(6));
        parent.addView(view);
    }

    private LinearLayout horizontalRow(int topMarginPx) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = topMarginPx;
        row.setLayoutParams(lp);
        return row;
    }

    private void setWeight(View v, float weight, int startPx, int endPx) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, weight);
        lp.setMarginStart(startPx);
        lp.setMarginEnd(endPx);
        v.setLayoutParams(lp);
    }

    @Override protected void onResume() {
        super.onResume();
        updateDeviceLabels();
        ui.post(refresh);
    }

    @Override protected void onPause() {
        ui.removeCallbacks(refresh);
        ui.removeCallbacks(pushTone);
        if (pendingTonePush) {
            pendingTonePush = false;
            sendServiceAction(RelayService.ACTION_RELOAD_THEMES);
        }
        super.onPause();
    }

    private String basicLampSummary() {
        String l = prefs.lamp() == null ? "미등록" : mask(prefs.lamp());
        String z = prefs.zengge() == null ? "미등록" : mask(prefs.zengge());
        return "Lotus " + l + "  ·  Zengge " + z;
    }

    private void updateDeviceLabels() {
        if (headerPermBadge != null) {
            if (granted()) {
                st.applyBadge(headerPermBadge, "권한 허용됨", st.successSoft, st.success);
            } else {
                st.applyBadge(headerPermBadge, "권한 필요", st.dangerSoft, st.danger);
            }
        }
        if (rowCar != null) rowCar.subtitle.setText(prefs.car() == null ? "미선택 (눌러서 선택)" : mask(prefs.car()));
        if (rowBasicLamps != null) rowBasicLamps.subtitle.setText(basicLampSummary());
        if (rowZenggeOrder != null) {
            rowZenggeOrder.subtitle.setText("현재 " + prefs.zenggeOrder().name() + " (빨강·초록이 바뀌어 보이면 GRB)");
        }
        if (rowVehicleProfile != null) rowVehicleProfile.subtitle.setText(prefs.vehicleProfile().name);
        if (rowDayNightMode != null) rowDayNightMode.subtitle.setText(dayNightModeSubtitle());
        if (rowManageCustom != null) {
            List<CustomLampProfile> all = prefs.customLamps();
            int active = 0;
            for (CustomLampProfile p : all) if (p.enabled) active++;
            rowManageCustom.subtitle.setText(all.isEmpty()
                    ? "등록된 추가 조명 없음"
                    : all.size() + "개 중 " + active + "개 연동 중");
        }
    }

    private final Runnable refresh = new Runnable() {
        public void run() {
            syncMasterUi(RelayStatus.running);
            updateDeviceLabels();
            updateLiveDashboard();
            updateDiagnosticsText();
            ui.postDelayed(this, 1000);
        }
    };

    private void updateLiveDashboard() {
        VehicleProfile vp = prefs.vehicleProfile();
        // Live color swatch & headline
        if (!RelayStatus.running) {
            colorSwatch.setBackground(st.circle(st.cardSubtle, st.dividerColor, 1));
            liveColorTitle.setText("중계가 꺼져 있습니다");
            liveColorSub.setText("위 스위치를 켜면 차량과 자동으로 연결됩니다");
            liveWarningPill.setVisibility(View.GONE);
        } else if (RelayStatus.currentWarning) {
            int warnRgb = OneUiStyle.rgbColor(RelayStatus.currentR, RelayStatus.currentG, RelayStatus.currentB);
            colorSwatch.setBackground(st.circle(RelayStatus.currentOn ? warnRgb : st.cardSubtle, st.danger, 2));
            liveColorTitle.setText("과속 단속 경고 중");
            liveColorSub.setText(prefs.alertBlink() ? "순정에 맞춰 깜빡이는 중" : "깜빡임 끔 · 빨간색 유지");
            st.applyBadge(liveWarningPill, "단속 경고", st.dangerSoft, st.danger);
        } else if (RelayStatus.raw != null && !"-".equals(RelayStatus.raw)) {
            int liveRgb = RelayStatus.currentOn
                    ? OneUiStyle.rgbColor(RelayStatus.currentR, RelayStatus.currentG, RelayStatus.currentB)
                    : st.cardSubtle;
            colorSwatch.setBackground(st.circle(liveRgb, st.dividerColor, 1));
            liveColorTitle.setText(RelayStatus.currentOn
                    ? "켜짐 · 밝기 " + RelayStatus.currentBrightness + "%"
                    : "순정 앰비언트 꺼짐");
            String modeText = vp.modeLabel(RelayStatus.driveMode);
            String linkText = RelayStatus.driveLinked ? "모드 연동 켜짐" : "모드 연동 꺼짐";
            String dn = RelayStatus.dayNightSummary;
            liveColorSub.setText(modeText + " · " + linkText
                    + (dn != null && !"-".equals(dn) && !"꺼짐".equals(dn) ? " · " + dn : ""));
            liveWarningPill.setVisibility(View.GONE);
        } else {
            colorSwatch.setBackground(st.circle(st.cardSubtle, st.dividerColor, 1));
            liveColorTitle.setText("차량 신호 대기 중");
            liveColorSub.setText("시동이 걸리면 자동으로 색상이 동기화됩니다");
            liveWarningPill.setVisibility(View.GONE);
        }

        // Connection status lines
        applyConnState(dotCar, statusCar, prefs.car() != null, RelayStatus.car);
        applyConnState(dotLotus, statusLotus, prefs.lamp() != null, RelayStatus.lamp[RelayStatus.LOTUS]);
        applyConnState(dotZengge, statusZengge, prefs.zengge() != null, RelayStatus.lamp[RelayStatus.ZENGGE]);

        // Custom lamps live status
        customStatusBox.removeAllViews();
        for (CustomLampProfile p : prefs.customLamps()) {
            View[] row = addConnectionLine(customStatusBox, p.name);
            String stateText = p.enabled ? RelayStatus.customLamp.get(p.id) : "비활성";
            applyConnState(row[0], (TextView) row[1], p.enabled, stateText == null ? "-" : stateText);
        }
    }

    private void applyConnState(View dot, TextView label, boolean configured, String rawStatus) {
        if (!configured) {
            dot.setBackground(st.circle(st.textMuted, 0, 0));
            label.setText("미등록");
            label.setTextColor(st.textMuted);
            return;
        }
        String text = rawStatus == null ? "-" : rawStatus;
        if (text.contains("연결됨") || text.contains("준비됨")) {
            dot.setBackground(st.circle(st.success, 0, 0));
            label.setTextColor(st.success);
        } else if (text.contains("연결 중") || text.contains("대기")) {
            dot.setBackground(st.circle(st.warning, 0, 0));
            label.setTextColor(st.warning);
        } else if (text.contains("끊김") || text.contains("실패") || text.contains("없음") || text.contains("부족") || text.contains("오류")) {
            dot.setBackground(st.circle(st.danger, 0, 0));
            label.setTextColor(st.danger);
        } else {
            dot.setBackground(st.circle(st.textMuted, 0, 0));
            label.setTextColor(st.textSecondary);
        }
        label.setText(text);
    }

    private void updateDiagnosticsText() {
        VehicleProfile vp = prefs.vehicleProfile();
        StringBuilder s = new StringBuilder();
        s.append("차종 프로필: ").append(vp.summary()).append('\n');
        s.append("순정 원시값: ").append(RelayStatus.raw).append('\n');
        s.append("순정 밝기 raw: ");
        if (RelayStatus.brightnessRaw < 0) {
            s.append("아직 모름");
        } else {
            int effMax = RelayStatus.effectiveMaxRaw > 0 ? RelayStatus.effectiveMaxRaw : vp.maxOnRaw;
            s.append(RelayStatus.brightnessRaw)
                    .append(" (범위 ").append(vp.minOnRaw).append("~").append(effMax)
                    .append(", 꺼짐=").append(vp.offRaw < 0 ? "없음" : String.valueOf(vp.offRaw)).append(")");
        }
        s.append('\n');
        s.append("목표 상태: ").append(RelayStatus.target).append('\n');
        s.append("드라이브 모드: ").append(vp.modeLabel(RelayStatus.driveMode))
                .append(RelayStatus.driveLinked ? " (연동 켜짐)" : " (연동 꺼짐)").append('\n');
        s.append("자동 밝기 연동: ").append(dayNightModeSubtitle()).append('\n');
        s.append("마이 드라이브: ").append(RelayStatus.myDrive).append('\n');
        s.append("현재 테마: ").append(RelayStatus.themeKey == null ? "직접색 또는 없음" : RelayStatus.themeKey).append('\n');
        s.append("Lotus 패킷: ").append(RelayStatus.packets[RelayStatus.LOTUS])
                .append(" / ").append(RelayStatus.lastSent[RelayStatus.LOTUS]).append('\n');
        s.append("Zengge 패킷: ").append(RelayStatus.packets[RelayStatus.ZENGGE])
                .append(" / ").append(RelayStatus.lastSent[RelayStatus.ZENGGE]).append('\n');
        if (prefs.zengge() != null) {
            s.append("Zengge 경고 전송 (켜짐/꺼짐): ").append(RelayStatus.zenggeWarningWrites).append('\n');
        }
        for (CustomLampProfile p : prefs.customLamps()) {
            Long cnt = RelayStatus.customPackets.get(p.id);
            String last = RelayStatus.customLastSent.get(p.id);
            if (cnt != null && cnt.longValue() > 0) {
                s.append("사제[").append(p.name).append("] 패킷: ").append(cnt)
                        .append(" / ").append(last == null ? "-" : last).append('\n');
            }
        }
        s.append("진단 기록: ").append(DiagLog.path()).append('\n');
        Map<String, int[]> themes = prefs.themes();
        s.append("저장된 테마 색: ").append(themes.isEmpty() ? "없음" : "");
        for (Map.Entry<String, int[]> e : themes.entrySet()) {
            int[] c = e.getValue();
            s.append('\n').append("  ").append(e.getKey()).append(" → ").append(c[0]).append(',').append(c[1]).append(',').append(c[2]);
        }
        diagText.setText(s.toString());
    }

    static String modeName(int mode) {
        return VehicleProfile.K8_GL3.modeLabel(mode);
    }

    private String dayNightModeSubtitle() {
        DayNightBrightness policy = prefs.dayNightBrightness();
        int hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY);
        String active = RelayService.formatDayNightSummary(policy, RelayStatus.carDayNight, hour);
        if (policy.mode == DayNightBrightness.MODE_OFF) return "꺼짐 (기존 최대 밝기 그대로 사용)";
        if (policy.mode == DayNightBrightness.MODE_CAR_AUTO) return "차량 조도 우선 · 현재 " + active;
        return "시간대 기준(07~18시) · 현재 " + active;
    }

    private void chooseDayNightMode() {
        final int current = prefs.dayNightMode();
        String[] labels = {
                "꺼짐" + (current == DayNightBrightness.MODE_OFF ? "  (현재)" : "")
                        + "\n  주간/야간 구분 없이 기존 밝기 유지",
                "차량 조도 우선 (권장)" + (current == DayNightBrightness.MODE_CAR_AUTO ? "  (현재)" : "")
                        + "\n  차량 자동 밝기 센서 연동 · 미수신 시 07~18시 폴백",
                "시간대만 사용" + (current == DayNightBrightness.MODE_SCHEDULE ? "  (현재)" : "")
                        + "\n  차량 신호와 무관하게 07~18시 주간 / 그 외 야간"
        };
        new AlertDialog.Builder(this)
                .setTitle("주간/야간 자동 밝기 연동")
                .setItems(labels, new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface d, int which) {
                        prefs.setDayNightMode(which);
                        updateDeviceLabels();
                        notifyProfileChanged();
                        toast(which == DayNightBrightness.MODE_OFF ? "주간/야간 자동 밝기를 껐습니다"
                                : which == DayNightBrightness.MODE_CAR_AUTO ? "차량 조도 우선 자동 밝기를 켰습니다"
                                : "시간대 기준 자동 밝기를 켰습니다");
                    }
                })
                .setNegativeButton("닫기", null)
                .show();
    }

    private void chooseVehicleProfile() {
        final List<VehicleProfile> presets = VehicleProfile.PRESETS;
        String currentId = prefs.vehicleProfileId();
        String[] labels = new String[presets.size()];
        for (int i = 0; i < presets.size(); i++) {
            VehicleProfile p = presets.get(i);
            labels[i] = p.name + (p.id.equals(currentId) ? "  (현재)" : "") + "\n  " + p.description;
        }
        new AlertDialog.Builder(this)
                .setTitle("차종 프로필 선택")
                .setItems(labels, new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface d, int which) {
                        VehicleProfile chosen = presets.get(which);
                        prefs.selectVehicleProfile(chosen.id);
                        updateDeviceLabels();
                        notifyProfileChanged();
                        toast(chosen.name + " 적용 완료");
                    }
                })
                .setNegativeButton("닫기", null)
                .show();
    }

    private void quickModeAssignButton(LinearLayout row, String label, final String role, final String roleLabel) {
        Button btn = st.tonalButton(row, label, new View.OnClickListener() {
            public void onClick(View v) {
                int code = RelayStatus.driveMode;
                if (code <= 0) {
                    toast("수신된 드라이브 모드 코드가 없습니다. 차에서 모드를 한 번 바꾼 뒤 눌러 주세요.");
                    return;
                }
                prefs.assignDriveModeCode(role, code);
                notifyProfileChanged();
                toast("현재 코드 " + VehicleProfile.formatCode(code) + " → " + roleLabel + " 지정 완료");
            }
        });
        setWeight(btn, 1f, st.dp(3), st.dp(3));
    }

    private void openBrightnessRangeDialog() {
        VehicleProfile current = prefs.vehicleProfile();
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(st.dp(20), st.dp(12), st.dp(20), st.dp(8));

        String currentRawText = RelayStatus.brightnessRaw < 0
                ? "현재 수신된 순정 밝기 원시값: 없음 (중계 연결 후 순정 밝기를 움직여 확인)"
                : "현재 수신된 순정 밝기 원시값: raw=" + RelayStatus.brightnessRaw;
        dialogText(box, currentRawText + "\n아래 빠른 선택을 누르거나 차종에 맞게 직접 입력하세요.");

        final EditText offEdit = dialogField(box, "꺼짐 원시값 (-1이면 꺼짐 없음, 예: 1 또는 0)", String.valueOf(current.offRaw));
        offEdit.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_SIGNED);
        final EditText minEdit = dialogField(box, "켜짐 최소 밝기 원시값 (예: 2 또는 1)", String.valueOf(current.minOnRaw));
        minEdit.setInputType(InputType.TYPE_CLASS_NUMBER);
        final EditText maxEdit = dialogField(box, "켜짐 최대 밝기 원시값 (예: 11, 10 또는 100)", String.valueOf(current.maxOnRaw));
        maxEdit.setInputType(InputType.TYPE_CLASS_NUMBER);

        final CheckBox adaptiveCheck = new CheckBox(this);
        adaptiveCheck.setText("범위 밖 원시값 자동 정규화·최대값 학습 (다른 차종 권장)");
        adaptiveCheck.setChecked(current.allowAdaptiveRange);
        adaptiveCheck.setPadding(0, st.dp(8), 0, st.dp(8));
        box.addView(adaptiveCheck);

        LinearLayout presetRow = horizontalRow(st.dp(6));
        brightnessPresetButton(presetRow, "1~11 (K8)", 1, 2, 11, false, offEdit, minEdit, maxEdit, adaptiveCheck);
        brightnessPresetButton(presetRow, "0~10", 0, 1, 10, true, offEdit, minEdit, maxEdit, adaptiveCheck);
        brightnessPresetButton(presetRow, "0~100", 0, 1, 100, true, offEdit, minEdit, maxEdit, adaptiveCheck);
        box.addView(presetRow);

        ScrollView scroll = new ScrollView(this);
        scroll.addView(box);

        final AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle("순정 밝기 원시값 범위 설정")
                .setView(scroll)
                .setPositiveButton("저장 및 적용", null)
                .setNegativeButton("취소", null)
                .create();
        dialog.setOnShowListener(new DialogInterface.OnShowListener() {
            public void onShow(DialogInterface d) {
                dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(new View.OnClickListener() {
                    public void onClick(View v) {
                        try {
                            int off = Integer.parseInt(offEdit.getText().toString().trim());
                            int min = Integer.parseInt(minEdit.getText().toString().trim());
                            int max = Integer.parseInt(maxEdit.getText().toString().trim());
                            prefs.setCustomBrightnessRange(off, min, max, adaptiveCheck.isChecked());
                            notifyProfileChanged();
                            toast("밝기 원시값 범위를 저장했습니다");
                            dialog.dismiss();
                        } catch (NumberFormatException error) {
                            toast("숫자만 입력하세요 (예: 꺼짐 1, 최소 2, 최대 11)");
                        } catch (IllegalArgumentException error) {
                            toast("확인 필요: " + error.getMessage());
                        }
                    }
                });
            }
        });
        dialog.show();
    }

    private void brightnessPresetButton(LinearLayout row, String label, final int off, final int min, final int max,
                                        final boolean adaptive, final EditText offEdit, final EditText minEdit,
                                        final EditText maxEdit, final CheckBox adaptiveCheck) {
        Button btn = st.tonalButton(row, label, new View.OnClickListener() {
            public void onClick(View v) {
                offEdit.setText(String.valueOf(off));
                minEdit.setText(String.valueOf(min));
                maxEdit.setText(String.valueOf(max));
                adaptiveCheck.setChecked(adaptive);
            }
        });
        setWeight(btn, 1f, st.dp(3), st.dp(3));
    }

    private void notifyProfileChanged() {
        sendServiceAction(RelayService.ACTION_RELOAD_THEMES);
    }

    private void driveColorRow(LinearLayout layout, String label, final String key) {
        LinearLayout row = horizontalRow(st.dp(8));
        int[] c = prefs.driveColor(key);

        final View dot = new View(this);
        LinearLayout.LayoutParams dotLp = new LinearLayout.LayoutParams(st.dp(24), st.dp(24));
        dotLp.setMarginEnd(st.dp(10));
        dot.setLayoutParams(dotLp);
        dot.setBackground(st.circle(OneUiStyle.rgbColor(c[0], c[1], c[2]), st.dividerColor, 1));
        row.addView(dot);

        final EditText field = st.editField(label + " R,G,B", c[0] + "," + c[1] + "," + c[2]);
        field.setInputType(InputType.TYPE_CLASS_TEXT);
        setWeight(field, 1f, 0, st.dp(8));
        row.addView(field);

        st.tonalButton(row, label + " 저장", new View.OnClickListener() {
            public void onClick(View v) {
                int[] rgb = Prefs.parseRgb(field.getText().toString());
                if (rgb == null) { toast("R,G,B를 0~255로 입력하세요"); return; }
                prefs.setDriveColor(key, rgb);
                dot.setBackground(st.circle(OneUiStyle.rgbColor(rgb[0], rgb[1], rgb[2]), st.dividerColor, 1));
                notifyProfileChanged();
                toast("저장했습니다");
            }
        });
        layout.addView(row);
    }

    private void assignTheme(int[] rgb, boolean requireColor) {
        String key = RelayStatus.themeKey;
        if (key == null) { toast("지금 순정이 테마 상태일 때 눌러 주세요"); return; }
        if (requireColor && rgb == null) { toast("R,G,B를 0~255로 입력하세요"); return; }
        prefs.setTheme(key, rgb);
        notifyProfileChanged();
        toast(rgb == null ? "지웠습니다" : "저장했습니다. 다음 상태 변경부터 적용됩니다");
    }

    private void chooseCar() {
        if (!granted() || adapter == null) { toast("권한을 먼저 허용하세요"); return; }
        try {
            Set<BluetoothDevice> bonded = adapter.getBondedDevices();
            final List<BluetoothDevice> devices = new ArrayList<BluetoothDevice>(bonded);
            String[] labels = new String[devices.size()];
            for (int i = 0; i < labels.length; i++) labels[i] = name(devices.get(i)) + "  " + mask(devices.get(i).getAddress());
            new AlertDialog.Builder(this).setTitle("차량 헤드유닛 선택").setItems(labels, new DialogInterface.OnClickListener() {
                public void onClick(DialogInterface d, int which) {
                    prefs.setCar(devices.get(which).getAddress());
                    updateDeviceLabels();
                    toast("차량 저장 완료");
                }
            }).show();
        } catch (SecurityException error) {
            toast("권한 없음");
        }
    }

    private void scanLamp() {
        if (!granted() || adapter == null) { toast("권한을 먼저 허용하세요"); return; }
        final BluetoothLeScanner scanner = adapter.getBluetoothLeScanner();
        if (scanner == null) { toast("블루투스를 켜세요"); return; }
        final Map<String, String> found = new LinkedHashMap<String, String>();
        final Set<String> zenggeFound = new HashSet<String>();
        final ScanCallback callback = new ScanCallback() {
            @Override public void onScanResult(int type, ScanResult result) {
                BluetoothDevice device = result.getDevice();
                boolean lotus = false, zengge = false;
                ScanRecord record = result.getScanRecord();
                List<ParcelUuid> uuids = record == null ? null : record.getServiceUuids();
                if (uuids != null) for (ParcelUuid id : uuids) lotus |= GattTransport.LOTUS_SERVICE.equals(id.getUuid());
                SparseArray<byte[]> makers = record == null ? null : record.getManufacturerSpecificData();
                if (makers != null) for (int i = 0; i < makers.size(); i++) zengge |= (makers.keyAt(i) & 0xff00) == 0x5a00;
                String deviceName = name(device);
                zengge |= deviceName.startsWith("LEDnetWF");
                String label = (lotus ? "[Lotus] " : zengge ? "[Zengge] " : "") + deviceName + "  " + mask(device.getAddress())
                        + "  " + result.getRssi() + "dBm";
                if (lotus || zengge || !deviceName.startsWith("(")) {
                    found.put(device.getAddress(), label);
                    if (zengge) zenggeFound.add(device.getAddress());
                }
            }
        };
        try {
            scanner.startScan(callback);
        } catch (SecurityException error) {
            toast("권한 없음");
            return;
        }
        toast("8초간 조명 찾는 중... 기존 조명 앱은 닫아 두세요");
        ui.postDelayed(new Runnable() {
            public void run() {
                try { scanner.stopScan(callback); } catch (SecurityException ignored) { }
                final List<String> addresses = new ArrayList<String>(found.keySet());
                if (addresses.isEmpty()) { toast("찾은 조명 없음"); return; }
                String[] labels = found.values().toArray(new String[0]);
                new AlertDialog.Builder(MainActivity.this)
                        .setTitle("조명 선택 ([Zengge]는 Zengge 칸, 나머지는 Lotus 칸)")
                        .setItems(labels, new DialogInterface.OnClickListener() {
                            public void onClick(DialogInterface d, int which) {
                                String address = addresses.get(which);
                                if (zenggeFound.contains(address)) {
                                    prefs.setZengge(address);
                                    toast("Zengge 조명 저장 (중계를 껐다 켜면 적용)");
                                } else {
                                    prefs.setLamp(address);
                                    toast("Lotus 조명 저장 (중계를 껐다 켜면 적용)");
                                }
                                updateDeviceLabels();
                            }
                        }).show();
            }
        }, 8000);
    }

    /** Scans BLE devices to add any third-party aftermarket ambient lamp. */
    private void scanCustomLamp() {
        if (!granted() || adapter == null) { toast("먼저 블루투스 권한을 허용하세요"); return; }
        final BluetoothLeScanner scanner = adapter.getBluetoothLeScanner();
        if (scanner == null) { toast("블루투스를 켜세요"); return; }
        final Map<String, String> foundLabels = new LinkedHashMap<String, String>();
        final Map<String, String> foundNames = new LinkedHashMap<String, String>();
        final ScanCallback callback = new ScanCallback() {
            @Override public void onScanResult(int type, ScanResult result) {
                BluetoothDevice device = result.getDevice();
                ScanRecord record = result.getScanRecord();
                String badge = detectBadge(device, record);
                String deviceName = name(device);
                if (badge.length() == 0 && deviceName.startsWith("(")) return;
                String addr = device.getAddress();
                foundNames.put(addr, deviceName.startsWith("(") ? "사제 엠비언트" : deviceName);
                foundLabels.put(addr, (badge.length() > 0 ? badge + " " : "[BLE] ")
                        + deviceName + "  " + mask(addr) + "  " + result.getRssi() + "dBm");
            }
        };
        try {
            scanner.startScan(callback);
        } catch (SecurityException error) {
            toast("권한 없음");
            return;
        }
        toast("6초간 주변 BLE 사제 엠비언트를 찾는 중...");
        ui.postDelayed(new Runnable() {
            public void run() {
                try { scanner.stopScan(callback); } catch (SecurityException ignored) { }
                final List<String> addresses = new ArrayList<String>(foundLabels.keySet());
                List<String> items = new ArrayList<String>(foundLabels.values());
                items.add("▶ MAC 주소·RGB 형식 직접 입력");
                new AlertDialog.Builder(MainActivity.this)
                        .setTitle("추가할 사제 엠비언트 선택 (" + addresses.size() + "개 발견)")
                        .setItems(items.toArray(new String[0]), new DialogInterface.OnClickListener() {
                            public void onClick(DialogInterface d, int which) {
                                if (which >= addresses.size()) {
                                    openCustomLampEditor(null, "", "", null);
                                } else {
                                    String addr = addresses.get(which);
                                    String devName = foundNames.get(addr);
                                    inspectAndOpenCustomEditor(addr, devName);
                                }
                            }
                        })
                        .setNegativeButton("닫기", null)
                        .show();
            }
        }, 6000);
    }

    private String detectBadge(BluetoothDevice device, ScanRecord record) {
        String deviceName = name(device);
        String upper = deviceName.toUpperCase(Locale.US);
        if (upper.startsWith("LEDNETWF")) return "[Zengge]";
        if (upper.contains("GOVEE")) return "[Govee]";
        if (upper.contains("TRIONES") || upper.contains("HAPPY")) return "[Triones]";
        if (upper.contains("ELK-BLEDOM") || upper.contains("MELK")) return "[Lotus]";
        if (record != null) {
            List<ParcelUuid> uuids = record.getServiceUuids();
            if (uuids != null) {
                for (ParcelUuid id : uuids) {
                    if (GattTransport.LOTUS_SERVICE.equals(id.getUuid())) return "[Lotus]";
                    if (GattTransport.TRIONES_SERVICE.equals(id.getUuid())) return "[Triones]";
                    if (GattTransport.MAGIC_SERVICE.equals(id.getUuid())) return "[MagicBlue]";
                }
            }
            SparseArray<byte[]> makers = record.getManufacturerSpecificData();
            if (makers != null) {
                for (int i = 0; i < makers.size(); i++) {
                    if ((makers.keyAt(i) & 0xff00) == 0x5a00) return "[Zengge]";
                }
            }
        }
        return "";
    }

    private void inspectAndOpenCustomEditor(final String address, final String deviceName) {
        final AlertDialog progress = new AlertDialog.Builder(this)
                .setTitle("사제 엠비언트 BLE 탐색")
                .setMessage(deviceName + " (" + mask(address) + ")의 쓰기 가능한 GATT 특성을 자동으로 찾는 중...")
                .setCancelable(false)
                .show();
        BleLampProbe.inspect(this, adapter, address, new BleLampProbe.InspectCallback() {
            public void onResult(List<BleLampProbe.WritableTarget> targets, String error) {
                if (progress.isShowing()) progress.dismiss();
                if (error != null) toast(error + " — 수동으로 UUID를 선택/입력할 수 있습니다");
                openCustomLampEditor(null, deviceName, address, targets);
            }
        });
    }

    private void manageCustomLamps() {
        final List<CustomLampProfile> list = prefs.customLamps();
        if (list.isEmpty()) {
            toast("등록된 사제 엠비언트가 없습니다. '다른 사제 엠비언트 추가'를 눌러 등록하세요.");
            return;
        }
        String[] labels = new String[list.size()];
        for (int i = 0; i < list.size(); i++) {
            CustomLampProfile p = list.get(i);
            labels[i] = (p.enabled ? "[연동중] " : "[꺼짐] ") + p.name + " (" + mask(p.address) + ")\n"
                    + "  " + p.colorOrder + " / 최대 " + p.maxBrightness + "% / RGB "
                    + p.redGain + "," + p.greenGain + "," + p.blueGain + "%";
        }
        new AlertDialog.Builder(this)
                .setTitle("등록된 사제 엠비언트")
                .setItems(labels, new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface d, int which) {
                        showCustomLampActions(list.get(which));
                    }
                })
                .setPositiveButton("+ 새로 추가", new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface d, int which) { scanCustomLamp(); }
                })
                .setNegativeButton("닫기", null)
                .show();
    }

    private void showCustomLampActions(final CustomLampProfile profile) {
        String toggleLabel = profile.enabled ? "연동 끄기 (임시 비활성화)" : "연동 켜기";
        String[] actions = {toggleLabel, "RGB 설정 · 패킷 수정 및 테스트", "삭제"};
        new AlertDialog.Builder(this)
                .setTitle(profile.name + " (" + mask(profile.address) + ")")
                .setItems(actions, new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface d, int which) {
                        if (which == 0) {
                            prefs.setCustomLampEnabled(profile.id, !profile.enabled);
                            updateDeviceLabels();
                            notifyCustomLampsChanged();
                            toast(profile.enabled ? "연동을 껐습니다" : "연동을 켰습니다");
                        } else if (which == 1) {
                            openCustomLampEditor(profile, profile.name, profile.address, null);
                        } else {
                            prefs.removeCustomLamp(profile.id);
                            RelayStatus.clearCustom(profile.id);
                            updateDeviceLabels();
                            notifyCustomLampsChanged();
                            toast("삭제했습니다");
                        }
                    }
                })
                .setNegativeButton("닫기", null)
                .show();
    }

    private void openCustomLampEditor(final CustomLampProfile existing, String initialName, String initialAddress,
                                      final List<BleLampProbe.WritableTarget> discovered) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(st.dp(20), st.dp(12), st.dp(20), st.dp(8));

        final EditText nameEdit = dialogField(box, "조명 이름 (예: 풋등, 도어몰딩)",
                existing != null ? existing.name : (initialName == null || initialName.length() == 0 ? "사제 엠비언트" : initialName));
        final EditText macEdit = dialogField(box, "BLE MAC 주소 (AA:BB:CC:DD:EE:FF)",
                existing != null ? existing.address : (initialAddress == null ? "" : initialAddress));

        BleLampProbe.WritableTarget firstTarget = discovered != null && !discovered.isEmpty() ? discovered.get(0) : null;
        int matchedIdx = CustomLampProfile.matchPresetIndex(
                firstTarget != null ? firstTarget.serviceUuid : (existing != null ? existing.serviceUuid : ""),
                firstTarget != null ? firstTarget.writeUuid : (existing != null ? existing.writeUuid : ""),
                initialName);
        CustomLampProfile.Preset initialPreset = CustomLampProfile.PRESETS.get(matchedIdx);

        String initSvc = existing != null ? CustomLampProfile.shortUuid(existing.serviceUuid)
                : (firstTarget != null ? CustomLampProfile.shortUuid(firstTarget.serviceUuid)
                : (initialPreset.serviceUuid.length() > 0 ? CustomLampProfile.shortUuid(initialPreset.serviceUuid) : "fff0"));
        String initWrt = existing != null ? CustomLampProfile.shortUuid(existing.writeUuid)
                : (firstTarget != null ? CustomLampProfile.shortUuid(firstTarget.writeUuid)
                : (initialPreset.writeUuid.length() > 0 ? CustomLampProfile.shortUuid(initialPreset.writeUuid) : "fff3"));
        String initNtf = existing != null ? (existing.notifyUuid.length() == 0 ? "" : CustomLampProfile.shortUuid(existing.notifyUuid))
                : (firstTarget != null && firstTarget.notifyUuid.length() > 0 ? CustomLampProfile.shortUuid(firstTarget.notifyUuid)
                : (initialPreset.notifyUuid.length() > 0 ? CustomLampProfile.shortUuid(initialPreset.notifyUuid) : ""));
        String initTpl = existing != null ? existing.template : initialPreset.template;
        final ColorOrder[] chosenOrder = {existing != null ? existing.colorOrder : ColorOrder.RGB};
        int initMax = existing != null ? existing.maxBrightness : initialPreset.defaultMaxBrightness;
        String initGains = existing != null
                ? (existing.redGain + "," + existing.greenGain + "," + existing.blueGain) : "100,100,100";
        boolean initResp = existing != null ? existing.writeWithResponse : (firstTarget != null && firstTarget.preferResponse());
        boolean initInstant = existing != null ? existing.instant : initialPreset.instant;

        final EditText svcEdit = dialogField(box, "GATT 서비스 UUID (4자리 또는 전체, 예: fff0)", initSvc);
        final EditText wrtEdit = dialogField(box, "GATT 쓰기 특성 UUID (4자리 또는 전체, 예: fff3)", initWrt);
        final EditText ntfEdit = dialogField(box, "GATT 알림 UUID (선택, 없으면 비움)", initNtf);

        final CheckBox respCheck = new CheckBox(this);
        respCheck.setText("응답 쓰기 (Write With Response — 자동 감지됨)");
        respCheck.setChecked(initResp);

        final CheckBox instantCheck = new CheckBox(this);
        instantCheck.setText("즉시 전송 모드 (중간 페이드 생략 — Zengge류)");
        instantCheck.setChecked(initInstant);

        if (discovered != null && !discovered.isEmpty()) {
            dialogButton(box, "발견된 BLE 쓰기 특성 선택 (" + discovered.size() + "개)", new View.OnClickListener() {
                public void onClick(View v) {
                    String[] labels = new String[discovered.size()];
                    for (int i = 0; i < discovered.size(); i++) labels[i] = discovered.get(i).label();
                    new AlertDialog.Builder(MainActivity.this)
                            .setTitle("BLE 쓰기 특성 선택")
                            .setItems(labels, new DialogInterface.OnClickListener() {
                                public void onClick(DialogInterface d, int which) {
                                    BleLampProbe.WritableTarget t = discovered.get(which);
                                    svcEdit.setText(CustomLampProfile.shortUuid(t.serviceUuid));
                                    wrtEdit.setText(CustomLampProfile.shortUuid(t.writeUuid));
                                    ntfEdit.setText(t.notifyUuid.length() == 0 ? "" : CustomLampProfile.shortUuid(t.notifyUuid));
                                    respCheck.setChecked(t.preferResponse());
                                }
                            }).show();
                }
            });
        }

        final EditText tplEdit = dialogField(box, "RGB 패킷 형식 (RR GG BB 필수, 선택: SQ/CS/XR)", initTpl);
        final EditText maxEdit = dialogField(box, "최대 밝기 (1~100%)", String.valueOf(initMax));
        maxEdit.setInputType(InputType.TYPE_CLASS_NUMBER);
        final EditText gainEdit = dialogField(box, "RGB 비율 R,G,B (0~100%, 예: 100,100,100)", initGains);

        dialogButton(box, "프로토콜 프리셋 선택 (추천: " + initialPreset.label + ")", new View.OnClickListener() {
            public void onClick(View v) {
                String[] labels = new String[CustomLampProfile.PRESETS.size()];
                for (int i = 0; i < labels.length; i++) {
                    CustomLampProfile.Preset p = CustomLampProfile.PRESETS.get(i);
                    labels[i] = p.label + "\n  " + p.template;
                }
                new AlertDialog.Builder(MainActivity.this)
                        .setTitle("사제 엠비언트 프리셋")
                        .setItems(labels, new DialogInterface.OnClickListener() {
                            public void onClick(DialogInterface d, int which) {
                                CustomLampProfile.Preset p = CustomLampProfile.PRESETS.get(which);
                                tplEdit.setText(p.template);
                                maxEdit.setText(String.valueOf(p.defaultMaxBrightness));
                                instantCheck.setChecked(p.instant);
                                if (discovered == null || discovered.isEmpty()) {
                                    if (p.serviceUuid.length() > 0) svcEdit.setText(CustomLampProfile.shortUuid(p.serviceUuid));
                                    if (p.writeUuid.length() > 0) wrtEdit.setText(CustomLampProfile.shortUuid(p.writeUuid));
                                    ntfEdit.setText(p.notifyUuid.length() == 0 ? "" : CustomLampProfile.shortUuid(p.notifyUuid));
                                }
                                toast("프리셋 적용: " + p.label);
                            }
                        }).show();
            }
        });

        dialogButton(box, "샘플 RGB 값으로 패킷 자동 추출 (마법사)", new View.OnClickListener() {
            public void onClick(View v) { openSampleInferDialog(tplEdit); }
        });

        final Button orderButton = dialogButton(box, "색 순서: " + chosenOrder[0].name() + " (변경)", null);
        orderButton.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                final ColorOrder[] orders = ColorOrder.values();
                String[] labels = new String[orders.length];
                for (int i = 0; i < orders.length; i++) {
                    labels[i] = orders[i].name() + (orders[i] == chosenOrder[0] ? " (현재)" : "");
                }
                new AlertDialog.Builder(MainActivity.this).setTitle("색 순서 선택").setItems(labels,
                        new DialogInterface.OnClickListener() {
                            public void onClick(DialogInterface d, int which) {
                                chosenOrder[0] = orders[which];
                                orderButton.setText("색 순서: " + chosenOrder[0].name() + " (변경)");
                            }
                        }).show();
            }
        });

        box.addView(respCheck);
        box.addView(instantCheck);

        dialogText(box, "\n실시간 RGB 테스트 (등록 전에 조명이 색대로 켜지는지 바로 확인)");
        final EditText testRgbEdit = dialogField(box, "테스트 RGB (R,G,B, 예: 255,0,0)", "255,0,0");
        final TextView testInfo = new TextView(this);
        testInfo.setText("테스트 버튼을 누르면 설정된 패킷을 조명에 1회 전송합니다.");
        testInfo.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        testInfo.setTextColor(st.textSecondary);
        testInfo.setPadding(0, st.dp(4), 0, st.dp(6));
        box.addView(testInfo);

        LinearLayout testRow = horizontalRow(st.dp(4));
        quickTestButton(testRow, "빨강", 255, 0, 0, macEdit, svcEdit, wrtEdit, ntfEdit, tplEdit, chosenOrder, respCheck, testInfo);
        quickTestButton(testRow, "초록", 0, 255, 0, macEdit, svcEdit, wrtEdit, ntfEdit, tplEdit, chosenOrder, respCheck, testInfo);
        quickTestButton(testRow, "파랑", 0, 0, 255, macEdit, svcEdit, wrtEdit, ntfEdit, tplEdit, chosenOrder, respCheck, testInfo);
        box.addView(testRow);

        dialogButton(box, "입력한 RGB 값으로 테스트 전송", new View.OnClickListener() {
            public void onClick(View v) {
                int[] rgb = Prefs.parseRgb(testRgbEdit.getText().toString());
                if (rgb == null) { toast("테스트 RGB를 0~255 범위 R,G,B로 입력하세요"); return; }
                runLiveTest(macEdit, svcEdit, wrtEdit, ntfEdit, tplEdit, chosenOrder[0], respCheck.isChecked(),
                        rgb[0], rgb[1], rgb[2], testInfo);
            }
        });

        ScrollView scroll = new ScrollView(this);
        scroll.addView(box);

        final AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle(existing == null ? "새 사제 엠비언트 등록" : "사제 엠비언트 수정")
                .setView(scroll)
                .setPositiveButton("등록 및 연동", null)
                .setNegativeButton("취소", null)
                .create();

        dialog.setOnShowListener(new DialogInterface.OnShowListener() {
            public void onShow(DialogInterface d) {
                dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(new View.OnClickListener() {
                    public void onClick(View v) {
                        try {
                            int maxB = Integer.parseInt(maxEdit.getText().toString().trim());
                            int[] gains = Prefs.parseTriple(gainEdit.getText().toString(), 0, 100);
                            if (gains == null) throw new IllegalArgumentException("RGB 비율을 0~100 범위 R,G,B로 입력하세요");
                            String id = existing != null ? existing.id : prefs.nextCustomId();
                            boolean enabled = existing == null || existing.enabled;
                            CustomLampProfile profile = new CustomLampProfile(
                                    id,
                                    nameEdit.getText().toString(),
                                    macEdit.getText().toString(),
                                    svcEdit.getText().toString(),
                                    wrtEdit.getText().toString(),
                                    ntfEdit.getText().toString(),
                                    tplEdit.getText().toString(),
                                    chosenOrder[0],
                                    maxB, gains[0], gains[1], gains[2],
                                    respCheck.isChecked(),
                                    instantCheck.isChecked(),
                                    enabled);
                            prefs.saveCustomLamp(profile);
                            updateDeviceLabels();
                            notifyCustomLampsChanged();
                            toast("'" + profile.name + "' 등록 완료!"
                                    + (RelayStatus.running ? " 즉시 연동합니다." : " 중계를 켜면 연동됩니다."));
                            dialog.dismiss();
                        } catch (IllegalArgumentException error) {
                            toast("확인 필요: " + error.getMessage());
                        }
                    }
                });
            }
        });
        dialog.show();
    }

    private void quickTestButton(LinearLayout row, String label, final int r, final int g, final int b,
                                 final EditText macEdit, final EditText svcEdit, final EditText wrtEdit,
                                 final EditText ntfEdit, final EditText tplEdit,
                                 final ColorOrder[] chosenOrder, final CheckBox respCheck,
                                 final TextView testInfo) {
        Button btn = st.tonalButton(row, label, new View.OnClickListener() {
            public void onClick(View v) {
                runLiveTest(macEdit, svcEdit, wrtEdit, ntfEdit, tplEdit, chosenOrder[0], respCheck.isChecked(),
                        r, g, b, testInfo);
            }
        });
        setWeight(btn, 1f, st.dp(3), st.dp(3));
    }

    private void runLiveTest(EditText macEdit, EditText svcEdit, EditText wrtEdit, EditText ntfEdit,
                             EditText tplEdit, ColorOrder order, boolean writeWithResponse,
                             int r, int g, int b, final TextView testInfo) {
        if (!granted() || adapter == null) { toast("블루투스 권한이 필요합니다"); return; }
        try {
            String mac = CustomLampProfile.normalizeMac(macEdit.getText().toString());
            String svc = CustomLampProfile.normalizeUuid(svcEdit.getText().toString());
            String wrt = CustomLampProfile.normalizeUuid(wrtEdit.getText().toString());
            String ntfRaw = ntfEdit.getText().toString().trim();
            String ntf = ntfRaw.length() == 0 ? "" : CustomLampProfile.normalizeUuid(ntfRaw);
            CustomRgbTemplate tpl = CustomRgbTemplate.parse(tplEdit.getText().toString());
            int[] wire = order.toWire(r, g, b);
            byte[] packet = tpl.format(wire[0], wire[1], wire[2], 1);
            final String hex = toHex(packet);
            testInfo.setText("전송 중... RGB(" + r + "," + g + "," + b + ") → " + hex);
            BleLampProbe.testWrite(this, adapter, mac, svc, wrt, ntf, writeWithResponse, packet,
                    new BleLampProbe.TestCallback() {
                        public void onResult(boolean ok, String message) {
                            testInfo.setText((ok ? "[성공] " : "[실패] ") + message + "\n패킷: " + hex);
                            toast(message);
                        }
                    });
        } catch (IllegalArgumentException error) {
            testInfo.setText("입력 오류: " + error.getMessage());
            toast("입력 오류: " + error.getMessage());
        }
    }

    /** Wizard that infers an RGB template automatically from 1 distinct sample or 2~3 RGB samples. */
    private void openSampleInferDialog(final EditText targetTemplateField) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(st.dp(20), st.dp(12), st.dp(20), st.dp(8));
        dialogText(box, "사제 앱에서 보낸 RGB 값과 패킷(Hex)을 넣으면 RR, GG, BB 위치와 체크섬을 자동으로 찾습니다.\n"
                + "• 1개만 넣을 때: 서로 다른 R,G,B 값 (예: 18,52,86)\n"
                + "• 2~3개 넣을 때: 255,0,0 / 0,128,0 / 0,0,64 권장");

        final EditText rgb1 = dialogField(box, "샘플 1 RGB (예: 255,0,0 또는 18,52,86)", "255,0,0");
        final EditText hex1 = dialogField(box, "샘플 1 패킷 Hex (예: 56 ff 00 00 00 f0 aa)", "");
        final EditText rgb2 = dialogField(box, "샘플 2 RGB (선택, 예: 0,128,0)", "0,128,0");
        final EditText hex2 = dialogField(box, "샘플 2 패킷 Hex (선택)", "");
        final EditText rgb3 = dialogField(box, "샘플 3 RGB (선택, 예: 0,0,64)", "0,0,64");
        final EditText hex3 = dialogField(box, "샘플 3 패킷 Hex (선택)", "");

        ScrollView scroll = new ScrollView(this);
        scroll.addView(box);

        final AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle("샘플 RGB로 패킷 자동 추출")
                .setView(scroll)
                .setPositiveButton("자동 추출", null)
                .setNegativeButton("취소", null)
                .create();

        dialog.setOnShowListener(new DialogInterface.OnShowListener() {
            public void onShow(DialogInterface d) {
                dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(new View.OnClickListener() {
                    public void onClick(View v) {
                        try {
                            List<String> hexes = new ArrayList<String>();
                            List<int[]> rgbs = new ArrayList<int[]>();
                            EditText[] rFields = {rgb1, rgb2, rgb3};
                            EditText[] hFields = {hex1, hex2, hex3};
                            for (int i = 0; i < 3; i++) {
                                String h = hFields[i].getText().toString().trim();
                                if (h.length() == 0) continue;
                                int[] c = Prefs.parseRgb(rFields[i].getText().toString());
                                if (c == null) throw new IllegalArgumentException("샘플 " + (i + 1) + " RGB 형식 오류 (0~255 R,G,B)");
                                hexes.add(h);
                                rgbs.add(c);
                            }
                            if (hexes.isEmpty()) throw new IllegalArgumentException("샘플 1 패킷 Hex를 입력하세요");
                            CustomRgbTemplate inferred;
                            if (hexes.size() == 1) {
                                int[] c = rgbs.get(0);
                                inferred = CustomRgbTemplate.inferFromSample(hexes.get(0), c[0], c[1], c[2]);
                            } else {
                                inferred = CustomRgbTemplate.inferFromSamples(
                                        hexes.toArray(new String[0]),
                                        rgbs.toArray(new int[0][]));
                            }
                            targetTemplateField.setText(inferred.normalized());
                            toast("추출 완료: " + inferred.normalized());
                            dialog.dismiss();
                        } catch (IllegalArgumentException error) {
                            toast("추출 실패: " + error.getMessage());
                        }
                    }
                });
            }
        });
        dialog.show();
    }

    private void notifyCustomLampsChanged() {
        sendServiceAction(RelayService.ACTION_RELOAD_LAMPS);
    }

    private void clearLamp() {
        new AlertDialog.Builder(this).setTitle("지울 기본 조명").setItems(new String[] {"Lotus", "Zengge"},
                new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface d, int which) {
                        if (which == 0) prefs.setLamp(null); else prefs.setZengge(null);
                        updateDeviceLabels();
                        toast("지웠습니다 (중계를 껐다 켜면 적용)");
                    }
                }).show();
    }

    private void chooseOrder() {
        final ColorOrder[] orders = ColorOrder.values();
        String[] labels = new String[orders.length];
        for (int i = 0; i < orders.length; i++) labels[i] = orders[i].name() + (orders[i] == prefs.zenggeOrder() ? "  (현재)" : "");
        new AlertDialog.Builder(this).setTitle("Zengge 색 순서").setItems(labels, new DialogInterface.OnClickListener() {
            public void onClick(DialogInterface d, int which) {
                prefs.setZenggeOrder(orders[which]);
                updateDeviceLabels();
                toast(orders[which] + " 저장 (중계를 껐다 켜면 적용)");
            }
        }).show();
    }

    private boolean granted() {
        return checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED
                && checkSelfPermission(Manifest.permission.BLUETOOTH_SCAN) == PackageManager.PERMISSION_GRANTED;
    }

    private static String name(BluetoothDevice device) {
        try {
            String name = device.getName();
            return name == null ? "(이름 없음)" : name;
        } catch (SecurityException error) {
            return "(권한 없음)";
        }
    }

    /** Shows only the last two octets on screen. */
    static String mask(String address) {
        if (address == null) return "미선택";
        return address.length() == 17 ? "…" + address.substring(12) : address;
    }

    private static String toHex(byte[] packet) {
        StringBuilder sb = new StringBuilder();
        for (byte b : packet) sb.append(String.format(Locale.US, "%02x", b & 0xff));
        return sb.toString();
    }

    private String versionName() {
        try { return getPackageManager().getPackageInfo(getPackageName(), 0).versionName; }
        catch (Exception error) { return "?"; }
    }

    private final Runnable pushTone = new Runnable() {
        public void run() {
            pendingTonePush = false;
            sendServiceAction(RelayService.ACTION_RELOAD_THEMES);
        }
    };

    private void sendServiceAction(String action) {
        if (!RelayStatus.running) return;
        try {
            startService(new Intent(MainActivity.this, RelayService.class).setAction(action));
        } catch (IllegalStateException ignored) {
            // Activity moved to background right before a delayed slider flush; service stays running.
        }
    }

    private void slider(LinearLayout layout, final String label, final String key, final int min, int max,
                        final int step, final String unit, int colorDot) {
        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setPadding(0, st.dp(8), 0, st.dp(2));

        if (colorDot != 0) {
            View dot = new View(this);
            LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(st.dp(10), st.dp(10));
            dlp.setMarginEnd(st.dp(8));
            dot.setLayoutParams(dlp);
            dot.setBackground(st.circle(colorDot, 0, 0));
            header.addView(dot);
        }

        TextView title = new TextView(this);
        title.setText(label);
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        title.setTextColor(st.textPrimary);
        title.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        title.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        header.addView(title);

        final TextView valueBadge = new TextView(this);
        valueBadge.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        valueBadge.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        valueBadge.setPadding(st.dp(10), st.dp(3), st.dp(10), st.dp(3));
        header.addView(valueBadge);
        layout.addView(header);

        SeekBar bar = new SeekBar(this);
        st.styleSeekBar(bar);
        bar.setMax((max - min) / step);
        int value = prefs.get(key);
        bar.setProgress(Math.max(0, Math.min(bar.getMax(), (value - min) / step)));
        st.applyBadge(valueBadge, value + unit, st.accentSoft, st.accent);
        bar.setPadding(st.dp(4), st.dp(6), st.dp(4), st.dp(8));
        bar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                int chosen = min + progress * step;
                st.applyBadge(valueBadge, chosen + unit, st.accentSoft, st.accent);
                if (!fromUser) return;
                prefs.set(key, chosen);
                pendingTonePush = true;
                ui.removeCallbacks(pushTone);
                ui.postDelayed(pushTone, 250);
            }
            public void onStartTrackingTouch(SeekBar seekBar) { }
            public void onStopTrackingTouch(SeekBar seekBar) {
                if (!pendingTonePush) return;
                ui.removeCallbacks(pushTone);
                pendingTonePush = false;
                sendServiceAction(RelayService.ACTION_RELOAD_THEMES);
            }
        });
        layout.addView(bar);
    }

    private EditText dialogField(LinearLayout layout, String label, String value) {
        dialogText(layout, label);
        EditText edit = st.editField("", value);
        edit.setInputType(InputType.TYPE_CLASS_TEXT);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = st.dp(8);
        edit.setLayoutParams(lp);
        layout.addView(edit);
        return edit;
    }

    private void dialogText(LinearLayout layout, String value) {
        TextView view = new TextView(this);
        view.setText(value);
        view.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        view.setTextColor(st.textSecondary);
        view.setPadding(0, st.dp(4), 0, st.dp(4));
        layout.addView(view);
    }

    private Button dialogButton(LinearLayout layout, String label, View.OnClickListener listener) {
        Button btn = st.tonalButton(layout, label, listener);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = st.dp(4);
        lp.bottomMargin = st.dp(6);
        btn.setLayoutParams(lp);
        return btn;
    }

    private void toast(String text) {
        Toast.makeText(this, text, Toast.LENGTH_SHORT).show();
    }
}
