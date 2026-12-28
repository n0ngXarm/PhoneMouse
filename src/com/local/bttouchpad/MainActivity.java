package com.local.bttouchpad;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothHidDevice;
import android.bluetooth.BluetoothHidDeviceAppSdpSettings;
import android.bluetooth.BluetoothManager;
import android.bluetooth.BluetoothProfile;
import android.content.BroadcastReceiver;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.res.Configuration;
import android.util.Log;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.text.Editable;
import android.text.TextWatcher;
import android.util.Log;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.SurfaceHolder;
import android.view.SurfaceView;
import android.view.View;
import android.view.WindowManager;
import android.view.inputmethod.BaseInputConnection;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputConnection;
import android.view.inputmethod.InputMethodManager;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;

public class MainActivity extends Activity implements TouchpadView.Listener, SensorEventListener {
    private static final String TAG = "BTTouchpad";
    private static final int REQ_BT_PERMS = 101;
    private static final int REQ_ENABLE_BT = 102;
    private static final String PREFS_NAME = "bt_touchpad_prefs";
    private static final String PREF_LAST_ADDR = "last_device_addr";
    private static final String PREF_STREAM_URL = "screen_stream_url";

    private BluetoothAdapter btAdapter;
    private volatile BluetoothHidDevice hidDevice;
    private volatile BluetoothDevice hostDevice;
    private volatile boolean appRegistered = false;
    private volatile boolean isConnected = false;
    private volatile boolean allowAutoReconnect = true;
    private volatile boolean registerRetryScheduled = false;
    private int registerAttempts = 0;

    private int physicalMask = 0;
    private int dragMask = 0;
    private int tapMask = 0;
    private int tapSeq = 0;
    private final Object reportLock = new Object();
    private boolean btReceiverRegistered = false;

    private final Executor executor = Executors.newSingleThreadExecutor();
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private Vibrator vibrator;
    private SharedPreferences prefs;

    private TextView statusText;
    private View statusDot;
    private TouchpadView touchpadView;
    private FrameLayout touchpadContainer;
    private Button mouseGraphicBtn;
    private boolean showMouseGraphic = true;
    private Button airBtn;
    private Button screenBtn;
    private Button langBadgeBtn;
    private LinearLayout rootLayout;
    private LinearLayout topBar;
    private LinearLayout liveBarLayout;
    private LinearLayout shortcutPanelLayout;
    private LinearLayout midRowLayout;
    private LinearLayout bottomBtnRow;
    private FrameLayout screenPane;
    private SurfaceView screenSurface;
    private volatile boolean surfaceReady = false;
    private TextView screenStatus;
    private Button screenExpandBtn;
    private boolean screenFullscreen = false;
    private final H264StreamClient h264Client = new H264StreamClient();
    private final NetInputClient netInput = new NetInputClient();
    private boolean screenPreviewEnabled = false;
    private String streamUrl = "";

    private SensorManager sensorManager;
    private Sensor gyroSensor;
    private boolean airMouseEnabled = false;
    private float airSpeed = 22f;
    private boolean invertAirX = false;
    private boolean invertAirY = false;
    private float airRemX = 0f;
    private float airRemY = 0f;

    private float sensitivity = 0.9f;
    private float scrollSensitivity = 0.08f;
    private boolean naturalScroll = true;
    private volatile boolean isThaiLayout = false;
    private int langSwitchMode = 0; // 0=Super+Space, 1=Alt+Shift, 2=Grave(`), 3=Manual/Off

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);

        prefs = getSharedPreferences(PREFS_NAME, MODE_PRIVATE);
        sensitivity = prefs.getFloat("sens", 0.9f);
        scrollSensitivity = prefs.getFloat("scroll_sens", 0.08f);
        airSpeed = prefs.getFloat("air_speed", 22f);
        invertAirX = prefs.getBoolean("invert_air_x", false);
        invertAirY = prefs.getBoolean("invert_air_y", false);
        naturalScroll = prefs.getBoolean("natural_scroll", true);
        showMouseGraphic = prefs.getBoolean("show_mouse_graphic", true);
        langSwitchMode = prefs.getInt("lang_switch_mode", 0);
        streamUrl = prefs.getString(PREF_STREAM_URL, "");

        sensorManager = (SensorManager) getSystemService(Context.SENSOR_SERVICE);
        if (sensorManager != null) {
            gyroSensor = sensorManager.getDefaultSensor(Sensor.TYPE_GYROSCOPE);
        }

        vibrator = (Vibrator) getSystemService(Context.VIBRATOR_SERVICE);
        BluetoothManager bm = (BluetoothManager) getSystemService(Context.BLUETOOTH_SERVICE);
        btAdapter = bm != null ? bm.getAdapter() : BluetoothAdapter.getDefaultAdapter();

        buildUi();
        registerBtStateReceiver();
        ensureBluetoothReady();
    }

    private void registerBtStateReceiver() {
        if (btReceiverRegistered) return;
        IntentFilter filter = new IntentFilter(BluetoothAdapter.ACTION_STATE_CHANGED);
        registerReceiver(btStateReceiver, filter);
        btReceiverRegistered = true;
    }

    private final BroadcastReceiver btStateReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            if (!BluetoothAdapter.ACTION_STATE_CHANGED.equals(intent.getAction())) return;
            int state = intent.getIntExtra(BluetoothAdapter.EXTRA_STATE, BluetoothAdapter.ERROR);
            Log.d(TAG, "Bluetooth adapter state -> " + state);
            if (state == BluetoothAdapter.STATE_OFF || state == BluetoothAdapter.STATE_TURNING_OFF) {
                resetButtons();
                isConnected = false;
                appRegistered = false;
                hostDevice = null;
                updateStatus("Bluetooth is off", 0xFFF59E0B, false);
            } else if (state == BluetoothAdapter.STATE_ON) {
                mainHandler.postDelayed(() -> {
                    if (hidDevice == null) {
                        ensureBluetoothReady();
                    } else if (!appRegistered) {
                        registerHidApp();
                    }
                }, 400);
            }
        }
    };

    private void buildUi() {
        float dp = getResources().getDisplayMetrics().density;

        rootLayout = new LinearLayout(this);
        LinearLayout root = rootLayout;
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(0xFF090B10);
        int pad = (int) (12 * dp);
        root.setPadding(pad, (int) (8 * dp), pad, pad);

        // Sleek floating top bar
        topBar = new LinearLayout(this);
        LinearLayout top = topBar;
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);
        top.setPadding(0, (int) (2 * dp), 0, (int) (10 * dp));

        // Status pill on left (tappable -> Connect / Pair / Disconnect)
        LinearLayout statusPill = new LinearLayout(this);
        statusPill.setOrientation(LinearLayout.HORIZONTAL);
        statusPill.setGravity(Gravity.CENTER_VERTICAL);
        GradientDrawable spBg = new GradientDrawable();
        spBg.setColor(0xFF121622);
        spBg.setCornerRadius(18 * dp);
        spBg.setStroke((int) (1 * dp), 0xFF273145);
        statusPill.setBackground(spBg);
        statusPill.setPadding((int) (12 * dp), (int) (7 * dp), (int) (14 * dp), (int) (7 * dp));
        statusPill.setOnClickListener(v -> showDevicePicker());

        statusDot = new View(this);
        GradientDrawable dotBg = new GradientDrawable();
        dotBg.setShape(GradientDrawable.OVAL);
        dotBg.setColor(0xFF6B7280);
        statusDot.setBackground(dotBg);
        LinearLayout.LayoutParams dotLp = new LinearLayout.LayoutParams((int) (8 * dp), (int) (8 * dp));
        dotLp.rightMargin = (int) (8 * dp);
        statusPill.addView(statusDot, dotLp);

        statusText = new TextView(this);
        statusText.setText("Initializing...");
        statusText.setTextColor(0xFFE2E8F0);
        statusText.setTextSize(12.5f);
        statusText.setSingleLine(true);
        statusPill.addView(statusText);

        top.addView(statusPill, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        // Flexible spacer
        View spacer = new View(this);
        top.addView(spacer, new LinearLayout.LayoutParams(0, 1, 1f));

        screenBtn = makePillButton("📺", 0xFF171D2D, v -> toggleScreenPreview());
        screenBtn.setOnLongClickListener(v -> {
            showStreamUrlDialog();
            return true;
        });
        top.addView(screenBtn, pillLp(dp));
        airBtn = makePillButton("Air", 0xFF171D2D, v -> toggleAirMouse());
        top.addView(airBtn, pillLp(dp));
        top.addView(makePillButton("Media", 0xFF171D2D, v -> showMediaDialog()), pillLp(dp));
        top.addView(makePillButton("⚙", 0xFF171D2D, v -> showSettingsDialog()), pillLp(dp));

        root.addView(top, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        // Minimal inline live typing bar: [ Type live... ]  [ 📋 ]  [ ⌨ ]
        liveBarLayout = new LinearLayout(this);
        LinearLayout liveBar = liveBarLayout;
        liveBar.setOrientation(LinearLayout.HORIZONTAL);
        liveBar.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams lbLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lbLp.bottomMargin = (int) (8 * dp);

        final StringBuilder visualBuf = new StringBuilder();
        final EditText liveInput = new EditText(this) {
            @Override
            public InputConnection onCreateInputConnection(EditorInfo outAttrs) {
                outAttrs.inputType = android.text.InputType.TYPE_CLASS_TEXT
                        | android.text.InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS;
                outAttrs.imeOptions = EditorInfo.IME_ACTION_SEND | EditorInfo.IME_FLAG_NO_EXTRACT_UI;
                return new BaseInputConnection(this, false) {
                    private String composing = "";

                    private void applyDiffToPc(String prev, String curr) {
                        int minLen = Math.min(prev.length(), curr.length());
                        int prefix = 0;
                        while (prefix < minLen && prev.charAt(prefix) == curr.charAt(prefix)) {
                            prefix++;
                        }
                        int bs = prev.length() - prefix;
                        String added = curr.substring(prefix);
                        if (bs > 0 || !added.isEmpty()) {
                            for (int i = 0; i < bs && visualBuf.length() > 0; i++) {
                                visualBuf.deleteCharAt(visualBuf.length() - 1);
                            }
                            visualBuf.append(added);
                            if (visualBuf.length() > 48) {
                                visualBuf.delete(0, visualBuf.length() - 48);
                            }
                            setText(visualBuf.toString());
                            syncTextDiff(bs, added);
                        }
                    }

                    @Override
                    public boolean setComposingText(CharSequence text, int newCursorPosition) {
                        String curr = text != null ? text.toString() : "";
                        applyDiffToPc(composing, curr);
                        composing = curr;
                        return true;
                    }

                    @Override
                    public boolean finishComposingText() {
                        composing = "";
                        return true;
                    }

                    @Override
                    public boolean commitText(CharSequence text, int newCursorPosition) {
                        String curr = text != null ? text.toString() : "";
                        applyDiffToPc(composing, curr);
                        composing = "";
                        return true;
                    }

                    @Override
                    public boolean deleteSurroundingText(int beforeLength, int afterLength) {
                        int count = Math.max(1, beforeLength);
                        if (!composing.isEmpty()) {
                            int trim = Math.min(count, composing.length());
                            composing = composing.substring(0, composing.length() - trim);
                        }
                        for (int i = 0; i < count && visualBuf.length() > 0; i++) {
                            visualBuf.deleteCharAt(visualBuf.length() - 1);
                        }
                        setText(visualBuf.toString());
                        syncTextDiff(count, "");
                        return true;
                    }

                    @Override
                    public boolean sendKeyEvent(KeyEvent event) {
                        if (event.getAction() == KeyEvent.ACTION_DOWN) {
                            int kc = event.getKeyCode();
                            if (kc == KeyEvent.KEYCODE_DEL) {
                                if (!composing.isEmpty()) {
                                    composing = composing.substring(0, composing.length() - 1);
                                }
                                if (visualBuf.length() > 0) {
                                    visualBuf.deleteCharAt(visualBuf.length() - 1);
                                }
                                setText(visualBuf.toString());
                                syncTextDiff(1, "");
                                return true;
                            } else if (kc == KeyEvent.KEYCODE_ENTER) {
                                hapticTick();
                                composing = "";
                                visualBuf.setLength(0);
                                setText("");
                                executor.execute(() -> sendKeyPress(0, HidKeyMap.KEY_ENTER));
                                return true;
                            } else {
                                int uni = event.getUnicodeChar();
                                if (uni > 0) {
                                    composing = "";
                                    String ch = String.valueOf((char) uni);
                                    visualBuf.append(ch);
                                    if (visualBuf.length() > 48) {
                                        visualBuf.delete(0, visualBuf.length() - 48);
                                    }
                                    setText(visualBuf.toString());
                                    syncTextDiff(0, ch);
                                    return true;
                                }
                            }
                        }
                        return super.sendKeyEvent(event);
                    }
                };
            }
        };
        liveInput.setHint("Tap to type live (TH/EN)...");
        liveInput.setHintTextColor(0xFF64748B);
        liveInput.setTextColor(0xFFF1F5F9);
        liveInput.setTextSize(13.5f);
        liveInput.setSingleLine(true);
        liveInput.setCursorVisible(false);
        GradientDrawable inBg = new GradientDrawable();
        inBg.setColor(0xFF121622);
        inBg.setCornerRadius(12 * dp);
        inBg.setStroke((int) (1 * dp), 0xFF232B3B);
        liveInput.setBackground(inBg);
        liveInput.setPadding((int) (12 * dp), (int) (7 * dp), (int) (12 * dp), (int) (7 * dp));

        liveInput.setOnEditorActionListener((tv, actionId, event) -> {
            if (actionId == EditorInfo.IME_ACTION_SEND || actionId == EditorInfo.IME_ACTION_DONE) {
                hapticTick();
                visualBuf.setLength(0);
                liveInput.setText("");
                executor.execute(() -> sendKeyPress(0, HidKeyMap.KEY_ENTER));
                return true;
            }
            return false;
        });

        final String[] lastText = new String[] { "" };
        final boolean[] suppressWatcher = new boolean[] { false };

        liveBar.addView(liveInput, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        Button pasteBtn = makePillButton("📋", 0xFF171D2D, v -> {
            hapticTick();
            pasteClipboardToPc();
        });
        liveBar.addView(pasteBtn, pillLp(dp));

        // Collapsible organized shortcut panel (2 clean rows)
        shortcutPanelLayout = new LinearLayout(this);
        LinearLayout shortcutPanel = shortcutPanelLayout;
        shortcutPanel.setOrientation(LinearLayout.VERTICAL);
        shortcutPanel.setVisibility(View.GONE);
        LinearLayout.LayoutParams scLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        scLp.bottomMargin = (int) (8 * dp);

        // Row 1: Quick Actions, Edit & Navigation
        HorizontalScrollView scrollEdit = new HorizontalScrollView(this);
        scrollEdit.setHorizontalScrollBarEnabled(false);
        LinearLayout rowEdit = new LinearLayout(this);
        rowEdit.setOrientation(LinearLayout.HORIZONTAL);
        rowEdit.setPadding(0, 0, 0, (int) (6 * dp));

        Button urlChip = makePillButton("URL", 0xFF059669, v -> {
            hapticTick();
            String txt = liveInput.getText().toString().trim();
            if (txt.isEmpty()) {
                executor.execute(() -> sendKeyPress(HidMouseDescriptor.MOD_LEFT_CTRL, HidKeyMap.KEY_L));
            } else {
                sendUrl(txt);
                visualBuf.setLength(0);
                liveInput.setText("");
            }
        });
        LinearLayout.LayoutParams chipLp1 = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, (int) (36 * dp));
        chipLp1.rightMargin = (int) (6 * dp);
        rowEdit.addView(urlChip, chipLp1);

        Button langChip = makePillButton("EN/TH", 0xFF1E3A8A, v -> {
            hapticTick();
            isThaiLayout = !isThaiLayout;
            executor.execute(this::sendPcLangSwitchHotkey);
        });
        LinearLayout.LayoutParams chipLp2 = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, (int) (36 * dp));
        chipLp2.rightMargin = (int) (6 * dp);
        rowEdit.addView(langChip, chipLp2);

        Button clearChip = makePillButton("Clear", 0xFF171D2D, v -> {
            visualBuf.setLength(0);
            liveInput.setText("");
        });
        LinearLayout.LayoutParams chipLp3 = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, (int) (36 * dp));
        chipLp3.rightMargin = (int) (6 * dp);
        rowEdit.addView(clearChip, chipLp3);

        addKeyChip(rowEdit, dp, "Copy", HidMouseDescriptor.MOD_LEFT_CTRL, HidKeyMap.KEY_C);
        addKeyChip(rowEdit, dp, "Paste", HidMouseDescriptor.MOD_LEFT_CTRL, HidKeyMap.KEY_V);
        addKeyChip(rowEdit, dp, "Cut", HidMouseDescriptor.MOD_LEFT_CTRL, HidKeyMap.KEY_X);
        addKeyChip(rowEdit, dp, "All", HidMouseDescriptor.MOD_LEFT_CTRL, HidKeyMap.KEY_A);
        addKeyChip(rowEdit, dp, "Undo", HidMouseDescriptor.MOD_LEFT_CTRL, HidKeyMap.KEY_Z);
        addKeyChip(rowEdit, dp, "Esc", 0, HidKeyMap.KEY_ESC);
        addKeyChip(rowEdit, dp, "Tab", 0, HidKeyMap.KEY_TAB);
        addKeyChip(rowEdit, dp, "Bksp", 0, HidKeyMap.KEY_BACKSPACE);
        addKeyChip(rowEdit, dp, "Enter", 0, HidKeyMap.KEY_ENTER);
        addKeyChip(rowEdit, dp, "←", 0, HidKeyMap.KEY_LEFT);
        addKeyChip(rowEdit, dp, "↑", 0, HidKeyMap.KEY_UP);
        addKeyChip(rowEdit, dp, "↓", 0, HidKeyMap.KEY_DOWN);
        addKeyChip(rowEdit, dp, "→", 0, HidKeyMap.KEY_RIGHT);
        scrollEdit.addView(rowEdit);
        shortcutPanel.addView(scrollEdit);

        // Row 2: Browser & Window
        HorizontalScrollView scrollSys = new HorizontalScrollView(this);
        scrollSys.setHorizontalScrollBarEnabled(false);
        LinearLayout rowSys = new LinearLayout(this);
        rowSys.setOrientation(LinearLayout.HORIZONTAL);
        addKeyChip(rowSys, dp, "New Tab", HidMouseDescriptor.MOD_LEFT_CTRL, HidKeyMap.KEY_T);
        addKeyChip(rowSys, dp, "Close Tab", HidMouseDescriptor.MOD_LEFT_CTRL, HidKeyMap.KEY_W);
        addKeyChip(rowSys, dp, "Reload", HidMouseDescriptor.MOD_LEFT_CTRL, HidKeyMap.KEY_R);
        addKeyChip(rowSys, dp, "Back", HidMouseDescriptor.MOD_LEFT_ALT, HidKeyMap.KEY_LEFT);
        addKeyChip(rowSys, dp, "Forward", HidMouseDescriptor.MOD_LEFT_ALT, HidKeyMap.KEY_RIGHT);
        addKeyChip(rowSys, dp, "Alt+Tab", HidMouseDescriptor.MOD_LEFT_ALT, HidKeyMap.KEY_TAB);
        addKeyChip(rowSys, dp, "Super", HidMouseDescriptor.MOD_LEFT_GUI, 0);
        addKeyChip(rowSys, dp, "PrtSc", 0, HidKeyMap.KEY_PRTSC);
        scrollSys.addView(rowSys);
        shortcutPanel.addView(scrollSys);

        Button keysToggleBtn = makePillButton("⌨", 0xFF171D2D, v -> {
            boolean show = shortcutPanel.getVisibility() != View.VISIBLE;
            shortcutPanel.setVisibility(show ? View.VISIBLE : View.GONE);
            GradientDrawable bg = (GradientDrawable) v.getBackground();
            bg.setColor(show ? 0xFF1E3A8A : 0xFF171D2D);
            bg.setStroke((int) (1 * dp), show ? 0xFF3B82F6 : 0xFF273145);
            v.setBackground(bg);
        });
        liveBar.addView(keysToggleBtn, pillLp(dp));

        root.addView(liveBar, lbLp);
        root.addView(shortcutPanel, scLp);

        // Middle workspace: optional Mini Screen Preview + Touchpad
        midRowLayout = new LinearLayout(this);
        LinearLayout midRow = midRowLayout;
        midRow.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams midLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f);
        midLp.bottomMargin = (int) (10 * dp);

        screenPane = new FrameLayout(this);
        screenPane.setVisibility(View.GONE);
        GradientDrawable paneBg = new GradientDrawable();
        paneBg.setColor(0xFF0C1018);
        paneBg.setCornerRadius(20 * dp);
        paneBg.setStroke((int) (1.2f * dp), 0xFF273145);
        screenPane.setBackground(paneBg);
        screenPane.setClipToOutline(true);
        int spPad = (int) (4 * dp);
        screenPane.setPadding(spPad, spPad, spPad, spPad);

        screenSurface = new SurfaceView(this);
        screenSurface.getHolder().addCallback(new SurfaceHolder.Callback() {
            @Override
            public void surfaceCreated(SurfaceHolder holder) {
                surfaceReady = true;
                if (screenPreviewEnabled && streamUrl != null && !streamUrl.isEmpty()) {
                    startH264Stream();
                }
            }

            @Override
            public void surfaceChanged(SurfaceHolder holder, int format, int width, int height) {}

            @Override
            public void surfaceDestroyed(SurfaceHolder holder) {
                surfaceReady = false;
                h264Client.stop();
            }
        });
        screenPane.addView(screenSurface, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));

        screenStatus = new TextView(this);
        screenStatus.setText("Connecting...");
        screenStatus.setTextColor(0xFF94A3B8);
        screenStatus.setTextSize(12f);
        screenStatus.setGravity(Gravity.CENTER);
        screenPane.addView(screenStatus, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));

        screenExpandBtn = makePillButton("⛶", 0xAA0F172A, v -> toggleScreenFullscreen());
        FrameLayout.LayoutParams expLp = new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT, (int) (34 * dp), Gravity.TOP | Gravity.END);
        expLp.topMargin = (int) (8 * dp);
        expLp.rightMargin = (int) (8 * dp);
        screenPane.addView(screenExpandBtn, expLp);

        screenPane.setOnClickListener(v -> toggleScreenFullscreen());
        screenPane.setOnLongClickListener(v -> {
            showStreamUrlDialog();
            return true;
        });

        LinearLayout.LayoutParams screenLp = new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.MATCH_PARENT, 0.85f);
        screenLp.rightMargin = (int) (10 * dp);
        midRow.addView(screenPane, screenLp);

        // Touchpad container (allows floating 🖱 toggle button in bottom-left corner inside the frame)
        touchpadContainer = new FrameLayout(this);
        touchpadView = new TouchpadView(this, this);
        touchpadView.setSettings(sensitivity, scrollSensitivity, naturalScroll);
        touchpadView.setShowMouseGraphic(showMouseGraphic);
        touchpadView.setOnTouchListener((v, ev) -> {
            if (ev.getActionMasked() == MotionEvent.ACTION_DOWN && liveInput.hasFocus()) {
                liveInput.clearFocus();
                InputMethodManager imm = (InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE);
                if (imm != null) {
                    imm.hideSoftInputFromWindow(liveInput.getWindowToken(), 0);
                }
            }
            return false;
        });
        touchpadContainer.addView(touchpadView, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));

        mouseGraphicBtn = makePillButton("🖱", showMouseGraphic ? 0xCC1E3A8A : 0xAA171D2D, v -> {
            hapticTick();
            showMouseGraphic = !showMouseGraphic;
            prefs.edit().putBoolean("show_mouse_graphic", showMouseGraphic).apply();
            touchpadView.setShowMouseGraphic(showMouseGraphic);
            GradientDrawable bg = (GradientDrawable) mouseGraphicBtn.getBackground();
            bg.setColor(showMouseGraphic ? 0xCC1E3A8A : 0xAA171D2D);
            bg.setStroke((int) (1 * dp), showMouseGraphic ? 0xFF3B82F6 : 0xFF273145);
            mouseGraphicBtn.setBackground(bg);
        });
        FrameLayout.LayoutParams mgLp = new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT, (int) (32 * dp), Gravity.BOTTOM | Gravity.START);
        mgLp.leftMargin = (int) (10 * dp);
        mgLp.bottomMargin = (int) (10 * dp);
        touchpadContainer.addView(mouseGraphicBtn, mgLp);

        LinearLayout.LayoutParams tpLp = new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.MATCH_PARENT, 1.15f);
        midRow.addView(touchpadContainer, tpLp);
        root.addView(midRow, midLp);

        // Unified glass click bar (LEFT | RIGHT) like a real hardware trackpad
        bottomBtnRow = new LinearLayout(this);
        LinearLayout btnRow = bottomBtnRow;
        btnRow.setOrientation(LinearLayout.HORIZONTAL);
        GradientDrawable barBg = new GradientDrawable();
        barBg.setColor(0xFF111623);
        barBg.setCornerRadius(16 * dp);
        barBg.setStroke((int) (1.2f * dp), 0xFF232C42);
        btnRow.setBackground(barBg);
        btnRow.setClipToOutline(true);
        LinearLayout.LayoutParams rowLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, (int) (50 * dp));

        btnRow.addView(makeUnifiedClickButton("LEFT", HidMouseDescriptor.BTN_LEFT),
                new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f));
        View divider = new View(this);
        divider.setBackgroundColor(0xFF232C42);
        LinearLayout.LayoutParams divLp = new LinearLayout.LayoutParams((int) (1.2f * dp), LinearLayout.LayoutParams.MATCH_PARENT);
        divLp.topMargin = (int) (10 * dp);
        divLp.bottomMargin = (int) (10 * dp);
        btnRow.addView(divider, divLp);
        btnRow.addView(makeUnifiedClickButton("RIGHT", HidMouseDescriptor.BTN_RIGHT),
                new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f));
        root.addView(btnRow, rowLp);

        setContentView(root);
        applyOrientationLayout(isPortrait());
    }

    private boolean isPortrait() {
        return getResources().getConfiguration().orientation == Configuration.ORIENTATION_PORTRAIT;
    }

    @Override
    public void onConfigurationChanged(Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        applyOrientationLayout(newConfig.orientation == Configuration.ORIENTATION_PORTRAIT);
    }

    private void applyOrientationLayout(boolean portrait) {
        if (rootLayout == null || midRowLayout == null || bottomBtnRow == null) return;
        float dp = getResources().getDisplayMetrics().density;

        // Reorder LEFT|RIGHT click bar: TOP in Portrait (above touchpad), BOTTOM in Landscape
        rootLayout.removeView(bottomBtnRow);
        LinearLayout.LayoutParams btnLp = (LinearLayout.LayoutParams) bottomBtnRow.getLayoutParams();
        LinearLayout.LayoutParams midLp = (LinearLayout.LayoutParams) midRowLayout.getLayoutParams();

        if (portrait) {
            int midIdx = rootLayout.indexOfChild(midRowLayout);
            btnLp.bottomMargin = (int) (10 * dp);
            btnLp.topMargin = 0;
            midLp.bottomMargin = 0;
            rootLayout.addView(bottomBtnRow, Math.max(0, midIdx), btnLp);

            // Stack Mini Screen vertically above Touchpad in Portrait
            midRowLayout.setOrientation(LinearLayout.VERTICAL);
            LinearLayout.LayoutParams spLp = (LinearLayout.LayoutParams) screenPane.getLayoutParams();
            LinearLayout.LayoutParams tpLp = (LinearLayout.LayoutParams) touchpadContainer.getLayoutParams();
            spLp.width = LinearLayout.LayoutParams.MATCH_PARENT;
            spLp.height = 0;
            spLp.rightMargin = 0;
            spLp.bottomMargin = screenFullscreen ? 0 : (int) (10 * dp);
            tpLp.width = LinearLayout.LayoutParams.MATCH_PARENT;
            tpLp.height = 0;
            screenPane.setLayoutParams(spLp);
            touchpadContainer.setLayoutParams(tpLp);
        } else {
            btnLp.bottomMargin = 0;
            btnLp.topMargin = 0;
            midLp.bottomMargin = screenFullscreen ? 0 : (int) (10 * dp);
            rootLayout.addView(bottomBtnRow, btnLp);

            // Side-by-side Mini Screen + Touchpad in Landscape
            midRowLayout.setOrientation(LinearLayout.HORIZONTAL);
            LinearLayout.LayoutParams spLp = (LinearLayout.LayoutParams) screenPane.getLayoutParams();
            LinearLayout.LayoutParams tpLp = (LinearLayout.LayoutParams) touchpadContainer.getLayoutParams();
            spLp.width = 0;
            spLp.height = LinearLayout.LayoutParams.MATCH_PARENT;
            spLp.bottomMargin = 0;
            spLp.rightMargin = screenFullscreen ? 0 : (int) (10 * dp);
            tpLp.width = 0;
            tpLp.height = LinearLayout.LayoutParams.MATCH_PARENT;
            screenPane.setLayoutParams(spLp);
            touchpadContainer.setLayoutParams(tpLp);
        }
        midRowLayout.setLayoutParams(midLp);
    }

    private LinearLayout.LayoutParams pillLp(float dp) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, (int) (34 * dp));
        lp.leftMargin = (int) (6 * dp);
        return lp;
    }

    private Button makePillButton(String label, int color, View.OnClickListener onClick) {
        float dp = getResources().getDisplayMetrics().density;
        Button b = new Button(this);
        b.setText(label);
        b.setAllCaps(false);
        b.setTextColor(0xFFF1F5F9);
        b.setTextSize(12f);
        b.setMinWidth(0);
        b.setMinimumWidth(0);
        b.setStateListAnimator(null);
        b.setPadding((int) (12 * dp), 0, (int) (12 * dp), 0);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(color);
        bg.setCornerRadius(10 * dp);
        if (color != 0xFF2563EB) {
            bg.setStroke((int) (1 * dp), 0xFF273145);
        }
        b.setBackground(bg);
        b.setOnClickListener(onClick);
        return b;
    }

    private LinearLayout.LayoutParams btnLp(float dp, float weight, boolean rightGap) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.MATCH_PARENT, weight);
        if (rightGap) lp.rightMargin = (int) (8 * dp);
        return lp;
    }

    private Button makeUnifiedClickButton(String label, byte mask) {
        Button b = new Button(this);
        b.setText(label);
        b.setTextColor(0xFF94A3B8);
        b.setTextSize(12f);
        b.setLetterSpacing(0.14f);
        b.setStateListAnimator(null);
        b.setBackgroundColor(Color.TRANSPARENT);

        b.setOnTouchListener((v, ev) -> {
            int action = ev.getActionMasked();
            if (action == MotionEvent.ACTION_DOWN) {
                b.setBackgroundColor(0x333B82F6);
                b.setTextColor(0xFFF1F5F9);
                hapticTick();
                synchronized (reportLock) {
                    physicalMask |= mask;
                }
                sendReport(0, 0, 0, 0);
                return true;
            } else if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
                b.setBackgroundColor(Color.TRANSPARENT);
                b.setTextColor(0xFF94A3B8);
                synchronized (reportLock) {
                    physicalMask &= ~mask;
                }
                sendReport(0, 0, 0, 0);
                return true;
            }
            return false;
        });
        return b;
    }

    private Button makeMouseButton(String label, byte mask) {
        float dp = getResources().getDisplayMetrics().density;
        Button b = new Button(this);
        b.setText(label);
        b.setTextColor(0xFF94A3B8);
        b.setTextSize(12f);
        b.setLetterSpacing(0.08f);
        b.setStateListAnimator(null);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(0xFF121622);
        bg.setCornerRadius(16 * dp);
        bg.setStroke((int) (1.2f * dp), 0xFF232B3B);
        b.setBackground(bg);

        b.setOnTouchListener((v, ev) -> {
            int action = ev.getActionMasked();
            if (action == MotionEvent.ACTION_DOWN) {
                bg.setColor(0xFF22304D);
                bg.setStroke((int) (1.2f * dp), 0xFF3B82F6);
                b.setTextColor(0xFFE2E8F0);
                v.setBackground(bg);
                hapticTick();
                synchronized (reportLock) {
                    physicalMask |= mask;
                }
                sendReport(0, 0, 0, 0);
                return true;
            } else if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
                bg.setColor(0xFF121622);
                bg.setStroke((int) (1.2f * dp), 0xFF232B3B);
                b.setTextColor(0xFF94A3B8);
                v.setBackground(bg);
                synchronized (reportLock) {
                    physicalMask &= ~mask;
                }
                sendReport(0, 0, 0, 0);
                return true;
            }
            return false;
        });
        return b;
    }

    private boolean hasConnectPerm() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            return checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED;
        }
        return true;
    }

    private void ensureBluetoothReady() {
        if (btAdapter == null) {
            updateStatus("No Bluetooth hardware", 0xFFEF4444, false);
            return;
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            List<String> missing = new ArrayList<>();
            if (checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED) {
                missing.add(Manifest.permission.BLUETOOTH_CONNECT);
            }
            if (checkSelfPermission(Manifest.permission.BLUETOOTH_ADVERTISE) != PackageManager.PERMISSION_GRANTED) {
                missing.add(Manifest.permission.BLUETOOTH_ADVERTISE);
            }
            if (!missing.isEmpty()) {
                requestPermissions(missing.toArray(new String[0]), REQ_BT_PERMS);
                return;
            }
        }

        if (!btAdapter.isEnabled()) {
            updateStatus("Bluetooth is off", 0xFFF59E0B, false);
            startActivityForResult(new Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE), REQ_ENABLE_BT);
            return;
        }

        if (hidDevice == null) {
            btAdapter.getProfileProxy(this, profileListener, BluetoothProfile.HID_DEVICE);
        }
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        if (requestCode == REQ_BT_PERMS) {
            ensureBluetoothReady();
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        if (requestCode == REQ_ENABLE_BT && resultCode == RESULT_OK) {
            ensureBluetoothReady();
        }
    }

    private final BluetoothProfile.ServiceListener profileListener = new BluetoothProfile.ServiceListener() {
        @Override
        public void onServiceConnected(int profile, BluetoothProfile proxy) {
            if (profile != BluetoothProfile.HID_DEVICE) return;
            hidDevice = (BluetoothHidDevice) proxy;
            registerHidApp();
        }

        @Override
        public void onServiceDisconnected(int profile) {
            if (profile != BluetoothProfile.HID_DEVICE) return;
            hidDevice = null;
            hostDevice = null;
            appRegistered = false;
            updateStatus("HID disconnected", 0xFF6B7280, false);
        }
    };

    private void resetButtons() {
        synchronized (reportLock) {
            physicalMask = 0;
            dragMask = 0;
            tapMask = 0;
        }
        mainHandler.post(() -> {
            if (touchpadView != null) touchpadView.resetGesture();
        });
    }

    private byte currentButtonMask() {
        synchronized (reportLock) {
            return (byte) (physicalMask | dragMask | tapMask);
        }
    }

    private void registerHidApp() {
        if (hidDevice == null || !hasConnectPerm()) return;
        if (btAdapter == null || !btAdapter.isEnabled()) return;
        BluetoothHidDeviceAppSdpSettings sdp = new BluetoothHidDeviceAppSdpSettings(
                "BT Touchpad",
                "Wireless Bluetooth Touchpad & Keyboard",
                "Android",
                BluetoothHidDevice.SUBCLASS1_COMBO,
                HidMouseDescriptor.DESCRIPTOR
        );
        try {
            boolean ok = hidDevice.registerApp(sdp, null, null, executor, hidCallback);
            Log.d(TAG, "registerApp() returned " + ok + " (attempt " + (registerAttempts + 1) + ")");
            if (ok) {
                registerAttempts = 0;
            } else if (!registerRetryScheduled && registerAttempts < 4) {
                registerAttempts++;
                registerRetryScheduled = true;
                mainHandler.postDelayed(() -> {
                    registerRetryScheduled = false;
                    if (!appRegistered && hidDevice != null) {
                        registerHidApp();
                    }
                }, 1200);
            }
        } catch (SecurityException ex) {
            Log.w(TAG, "registerApp SecurityException", ex);
            updateStatus("Permission denied", 0xFFEF4444, false);
        }
    }

    private void tryAutoReconnect() {
        if (!allowAutoReconnect || isConnected || hidDevice == null || !appRegistered || !hasConnectPerm()) {
            return;
        }
        String lastAddr = prefs.getString(PREF_LAST_ADDR, null);
        if (lastAddr == null || btAdapter == null) return;
        try {
            Set<BluetoothDevice> bonded = btAdapter.getBondedDevices();
            if (bonded == null) return;
            for (BluetoothDevice d : bonded) {
                if (lastAddr.equals(d.getAddress())) {
                    Log.d(TAG, "Auto-reconnecting to " + safeDeviceName(d));
                    updateStatus("Reconnecting: " + safeDeviceName(d), 0xFFF59E0B, false);
                    hidDevice.connect(d);
                    return;
                }
            }
        } catch (SecurityException e) {
            Log.w(TAG, "tryAutoReconnect failed", e);
        }
    }

    private final BluetoothHidDevice.Callback hidCallback = new BluetoothHidDevice.Callback() {
        @Override
        public void onAppStatusChanged(BluetoothDevice pluggedDevice, boolean registered) {
            appRegistered = registered;
            Log.d(TAG, "onAppStatusChanged registered=" + registered + " plugged=" + safeDeviceName(pluggedDevice));
            if (registered) {
                registerAttempts = 0;
                if (pluggedDevice != null && allowAutoReconnect && !isConnected) {
                    hostDevice = pluggedDevice;
                    updateStatus("Ready (tap Connect)", 0xFFF59E0B, false);
                    mainHandler.postDelayed(() -> tryAutoReconnect(), 300);
                } else if (!isConnected) {
                    updateStatus("Ready — Pair or Connect", 0xFFF59E0B, false);
                    mainHandler.postDelayed(() -> tryAutoReconnect(), 300);
                }
            } else {
                isConnected = false;
                resetButtons();
                updateStatus("HID unregistered", 0xFF6B7280, false);
            }
        }

        @Override
        public void onConnectionStateChanged(BluetoothDevice device, int state) {
            String name = safeDeviceName(device);
            Log.d(TAG, "onConnectionStateChanged " + name + " state=" + state);
            if (state == BluetoothProfile.STATE_CONNECTED) {
                hostDevice = device;
                isConnected = true;
                allowAutoReconnect = true;
                prefs.edit().putString(PREF_LAST_ADDR, device.getAddress()).apply();
                updateStatus("Connected: " + name, 0xFF22C55E, true);
            } else if (state == BluetoothProfile.STATE_CONNECTING) {
                isConnected = false;
                updateStatus("Connecting: " + name, 0xFFF59E0B, false);
            } else if (state == BluetoothProfile.STATE_DISCONNECTED) {
                resetButtons();
                isConnected = false;
                if (hostDevice != null && hostDevice.equals(device)) {
                    hostDevice = null;
                }
                updateStatus("Disconnected", 0xFF6B7280, false);
            }
        }

        @Override
        public void onGetReport(BluetoothDevice device, byte type, byte id, int bufferSize) {
            BluetoothHidDevice hd = hidDevice;
            if (hd != null && hasConnectPerm()) {
                try {
                    byte[] payload;
                    if (id == HidMouseDescriptor.REPORT_ID_KEYBOARD) {
                        payload = new byte[] { 0, 0, 0, 0, 0, 0, 0, 0 };
                    } else if (id == HidMouseDescriptor.REPORT_ID_CONSUMER) {
                        payload = new byte[] { 0 };
                    } else {
                        payload = new byte[] { currentButtonMask(), 0, 0, 0, 0 };
                    }
                    hd.replyReport(device, type, id, payload);
                } catch (SecurityException ignored) {}
            }
        }
    };

    private String safeDeviceName(BluetoothDevice device) {
        if (device == null) return "Device";
        try {
            String n = device.getName();
            return (n != null && !n.isEmpty()) ? n : device.getAddress();
        } catch (SecurityException e) {
            return device.getAddress();
        }
    }

    private void updateStatus(String text, int color, boolean connected) {
        mainHandler.post(() -> {
            statusText.setText(text);
            GradientDrawable bg = (GradientDrawable) statusDot.getBackground();
            bg.setColor(color);
            touchpadView.setConnected(connected);
        });
    }

    private void showDevicePicker() {
        List<BluetoothDevice> devices = new ArrayList<>();
        if (hasConnectPerm() && btAdapter != null && btAdapter.isEnabled()) {
            try {
                Set<BluetoothDevice> bonded = btAdapter.getBondedDevices();
                if (bonded != null) devices.addAll(bonded);
            } catch (SecurityException ignored) {}
        }

        String[] names = new String[devices.size() + 2];
        names[0] = "➕ Pair New Bluetooth Device (120s)";
        names[1] = "⚡ Connect via USB / Offline LAN";
        for (int i = 0; i < devices.size(); i++) {
            names[i + 2] = "Bluetooth: " + safeDeviceName(devices.get(i));
        }

        new AlertDialog.Builder(this)
                .setTitle("Connect to Computer")
                .setItems(names, (d, which) -> {
                    if (which == 0) {
                        makeDiscoverable();
                        return;
                    }
                    if (which == 1) {
                        connectUsbOrLanInput();
                        return;
                    }
                    if (hidDevice == null || !appRegistered) {
                        Toast.makeText(this, "Bluetooth HID is starting, please wait...", Toast.LENGTH_SHORT).show();
                        ensureBluetoothReady();
                        return;
                    }
                    BluetoothDevice target = devices.get(which - 2);
                    try {
                        netInput.disconnect();
                        allowAutoReconnect = true;
                        if (hostDevice != null && !hostDevice.equals(target)) {
                            hidDevice.disconnect(hostDevice);
                        }
                        hidDevice.connect(target);
                        updateStatus("Connecting: " + safeDeviceName(target), 0xFFF59E0B, false);
                    } catch (SecurityException e) {
                        Toast.makeText(this, "Connection permission denied", Toast.LENGTH_SHORT).show();
                    }
                })
                .setPositiveButton("Pair BT", (d, w) -> makeDiscoverable())
                .setNeutralButton("Disconnect", (d, w) -> {
                    allowAutoReconnect = false;
                    resetButtons();
                    netInput.disconnect();
                    if (hostDevice != null && hidDevice != null) {
                        try {
                            hidDevice.disconnect(hostDevice);
                        } catch (SecurityException ignored) {}
                    }
                    updateStatus("Disconnected", 0xFF6B7280, false);
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void connectUsbOrLanInput() {
        Toast.makeText(this, "Trying USB cable & Offline LAN...", Toast.LENGTH_SHORT).show();
        new Thread(() -> {
            // 1. Try USB (`adb reverse` -> 127.0.0.1:8768) first
            boolean usbReachable = false;
            try (java.net.Socket probe = new java.net.Socket()) {
                probe.connect(new java.net.InetSocketAddress("127.0.0.1", 8768), 350);
                usbReachable = true;
            } catch (Exception ignored) {}

            if (usbReachable) {
                mainHandler.post(() -> connectNetInputHost("127.0.0.1", 8768, "USB Cable"));
                return;
            }

            // 2. Try Offline LAN auto-discovery (UDP 8766)
            List<MjpegStreamClient.DiscoveredHost> hosts = MjpegStreamClient.discoverHosts(900);
            mainHandler.post(() -> {
                if (!hosts.isEmpty()) {
                    MjpegStreamClient.DiscoveredHost h = hosts.get(0);
                    connectNetInputHost(h.ip, 8768, "LAN: " + h.name);
                } else {
                    showManualLanInputDialog();
                }
            });
        }, "UsbLanProbe").start();
    }

    private void showManualLanInputDialog() {
        EditText ipBox = new EditText(this);
        ipBox.setHint("192.168.x.x or 127.0.0.1 (USB)");
        ipBox.setSingleLine(true);
        new AlertDialog.Builder(this)
                .setTitle("USB / Offline LAN Input")
                .setMessage("Run `python3 ~/bt-touchpad/pc-screen-server.py` on PC, then enter its IP:")
                .setView(ipBox)
                .setPositiveButton("Connect", (d, w) -> {
                    String ip = ipBox.getText().toString().trim();
                    if (!ip.isEmpty()) {
                        connectNetInputHost(ip, 8768, "LAN: " + ip);
                    }
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void connectNetInputHost(String host, int port, String label) {
        updateStatus("Connecting " + label + "...", 0xFFF59E0B, false);
        netInput.connect(host, port, label, new NetInputClient.Listener() {
            @Override
            public void onConnected(String lbl) {
                updateStatus(lbl, 0xFF06B6D4, true);
            }

            @Override
            public void onDisconnected(String reason) {
                if (!isConnected) {
                    updateStatus("Disconnected", 0xFF6B7280, false);
                }
            }
        });
    }

    private void makeDiscoverable() {
        if (btAdapter == null) return;
        try {
            Intent i = new Intent(BluetoothAdapter.ACTION_REQUEST_DISCOVERABLE);
            i.putExtra(BluetoothAdapter.EXTRA_DISCOVERABLE_DURATION, 120);
            startActivity(i);
        } catch (SecurityException e) {
            Toast.makeText(this, "Missing Bluetooth Advertise permission", Toast.LENGTH_SHORT).show();
        }
    }

    private void showKeyboardDialog() {
        float dp = getResources().getDisplayMetrics().density;
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setBackgroundColor(0xFF0E121B);
        int p = (int) (14 * dp);
        box.setPadding(p, (int) (10 * dp), p, (int) (10 * dp));

        TextView liveHint = new TextView(this);
        liveHint.setText("● LIVE — typing & backspace sync to PC in real time");
        liveHint.setTextColor(0xFF34D399);
        liveHint.setTextSize(11.5f);
        liveHint.setPadding(0, 0, 0, (int) (8 * dp));
        box.addView(liveHint);

        // Live text input + URL + Clear row
        LinearLayout inputRow = new LinearLayout(this);
        inputRow.setOrientation(LinearLayout.HORIZONTAL);
        inputRow.setGravity(Gravity.CENTER_VERTICAL);

        final String[] lastText = new String[] { "" };
        final boolean[] suppressWatcher = new boolean[] { false };

        EditText input = new EditText(this);
        input.setHint("Type here (live to PC)...");
        input.setHintTextColor(0xFF64748B);
        input.setTextColor(0xFFF1F5F9);
        input.setTextSize(15f);
        input.setSingleLine(true);
        input.setInputType(android.text.InputType.TYPE_CLASS_TEXT
                | android.text.InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        input.setImeOptions(EditorInfo.IME_ACTION_SEND | EditorInfo.IME_FLAG_NO_EXTRACT_UI);
        GradientDrawable inBg = new GradientDrawable();
        inBg.setColor(0xFF161C2C);
        inBg.setCornerRadius(10 * dp);
        inBg.setStroke((int) (1 * dp), 0xFF2B354B);
        input.setBackground(inBg);
        input.setPadding((int) (12 * dp), (int) (9 * dp), (int) (12 * dp), (int) (9 * dp));

        input.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {}

            @Override
            public void afterTextChanged(Editable s) {
                if (suppressWatcher[0]) return;
                String prev = lastText[0];
                String curr = s.toString();
                if (curr.equals(prev)) return;
                lastText[0] = curr;

                // Diff: find longest common prefix, send backspaces then new chars
                int minLen = Math.min(prev.length(), curr.length());
                int prefix = 0;
                while (prefix < minLen && prev.charAt(prefix) == curr.charAt(prefix)) {
                    prefix++;
                }
                int backspaces = prev.length() - prefix;
                String added = curr.substring(prefix);
                syncTextDiff(backspaces, added);
            }
        });

        input.setOnKeyListener((v, keyCode, event) -> {
            if (event.getAction() == KeyEvent.ACTION_DOWN && keyCode == KeyEvent.KEYCODE_DEL) {
                if (input.getText().length() == 0) {
                    hapticTick();
                    executor.execute(() -> sendKeyPress(0, HidKeyMap.KEY_BACKSPACE));
                    return true;
                }
            }
            return false;
        });

        input.setOnEditorActionListener((tv, actionId, event) -> {
            if (actionId == EditorInfo.IME_ACTION_SEND || actionId == EditorInfo.IME_ACTION_DONE) {
                hapticTick();
                executor.execute(() -> sendKeyPress(0, HidKeyMap.KEY_ENTER));
                suppressWatcher[0] = true;
                input.setText("");
                lastText[0] = "";
                suppressWatcher[0] = false;
                return true;
            }
            return false;
        });

        LinearLayout.LayoutParams inLp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        inputRow.addView(input, inLp);

        Button urlBtn = makePillButton("URL", 0xFF059669, v -> {
            hapticTick();
            String txt = input.getText().toString().trim();
            if (txt.isEmpty()) {
                executor.execute(() -> sendKeyPress(HidMouseDescriptor.MOD_LEFT_CTRL, 0x0F));
            } else {
                sendUrl(txt);
                suppressWatcher[0] = true;
                input.setText("");
                lastText[0] = "";
                suppressWatcher[0] = false;
            }
        });
        inputRow.addView(urlBtn, pillLp(dp));

        Button langBtn = makePillButton("EN/TH", 0xFF171D2D, v -> {
            hapticTick();
            executor.execute(() -> sendKeyPress(HidMouseDescriptor.MOD_LEFT_GUI, HidKeyMap.KEY_SPACE));
        });
        inputRow.addView(langBtn, pillLp(dp));

        Button clearBtn = makePillButton("Clear", 0xFF171D2D, v -> {
            suppressWatcher[0] = true;
            input.setText("");
            lastText[0] = "";
            suppressWatcher[0] = false;
        });
        inputRow.addView(clearBtn, pillLp(dp));
        box.addView(inputRow);

        // Special keys row 1
        HorizontalScrollView scroll1 = new HorizontalScrollView(this);
        scroll1.setHorizontalScrollBarEnabled(false);
        LinearLayout row1 = new LinearLayout(this);
        row1.setOrientation(LinearLayout.HORIZONTAL);
        row1.setPadding(0, (int) (10 * dp), 0, (int) (6 * dp));
        addKeyChip(row1, dp, "Esc", 0, HidKeyMap.KEY_ESC);
        addKeyChip(row1, dp, "Tab", 0, HidKeyMap.KEY_TAB);
        addKeyChip(row1, dp, "Space", 0, HidKeyMap.KEY_SPACE);
        addKeyChip(row1, dp, "Bksp", 0, HidKeyMap.KEY_BACKSPACE);
        addKeyChip(row1, dp, "Enter", 0, HidKeyMap.KEY_ENTER);
        addKeyChip(row1, dp, "←", 0, HidKeyMap.KEY_LEFT);
        addKeyChip(row1, dp, "↑", 0, HidKeyMap.KEY_UP);
        addKeyChip(row1, dp, "↓", 0, HidKeyMap.KEY_DOWN);
        addKeyChip(row1, dp, "→", 0, HidKeyMap.KEY_RIGHT);
        scroll1.addView(row1);
        box.addView(scroll1);

        // Shortcuts row 2
        HorizontalScrollView scroll2 = new HorizontalScrollView(this);
        scroll2.setHorizontalScrollBarEnabled(false);
        LinearLayout row2 = new LinearLayout(this);
        row2.setOrientation(LinearLayout.HORIZONTAL);
        addKeyChip(row2, dp, "Ctrl+C", HidMouseDescriptor.MOD_LEFT_CTRL, HidKeyMap.KEY_C);
        addKeyChip(row2, dp, "Ctrl+V", HidMouseDescriptor.MOD_LEFT_CTRL, HidKeyMap.KEY_V);
        addKeyChip(row2, dp, "Ctrl+A", HidMouseDescriptor.MOD_LEFT_CTRL, HidKeyMap.KEY_A);
        addKeyChip(row2, dp, "Ctrl+Z", HidMouseDescriptor.MOD_LEFT_CTRL, HidKeyMap.KEY_Z);
        addKeyChip(row2, dp, "Alt+Tab", HidMouseDescriptor.MOD_LEFT_ALT, HidKeyMap.KEY_TAB);
        addKeyChip(row2, dp, "Ctrl+L", HidMouseDescriptor.MOD_LEFT_CTRL, 0x0F);
        addKeyChip(row2, dp, "Ctrl+T", HidMouseDescriptor.MOD_LEFT_CTRL, 0x17);
        addKeyChip(row2, dp, "Ctrl+W", HidMouseDescriptor.MOD_LEFT_CTRL, 0x1A);
        addKeyChip(row2, dp, "Super", HidMouseDescriptor.MOD_LEFT_GUI, 0);
        scroll2.addView(row2);
        box.addView(scroll2);

        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle("Live Keyboard")
                .setView(box)
                .setNegativeButton("Close", null)
                .create();
        if (dialog.getWindow() != null) {
            dialog.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE);
        }
        dialog.show();
        input.requestFocus();
        input.post(() -> {
            InputMethodManager imm = (InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE);
            if (imm != null) {
                imm.showSoftInput(input, InputMethodManager.SHOW_IMPLICIT);
            }
        });
    }

    private boolean hasAnyInputTransport() {
        return isConnected || netInput.isConnected();
    }

    private void pasteClipboardToPc() {
        if (!hasAnyInputTransport()) {
            Toast.makeText(this, "Not connected (tap status pill to connect)", Toast.LENGTH_SHORT).show();
            return;
        }
        ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
        if (cm == null || !cm.hasPrimaryClip()) {
            Toast.makeText(this, "Clipboard is empty", Toast.LENGTH_SHORT).show();
            return;
        }
        ClipData clip = cm.getPrimaryClip();
        if (clip == null || clip.getItemCount() == 0) {
            Toast.makeText(this, "Clipboard is empty", Toast.LENGTH_SHORT).show();
            return;
        }
        CharSequence cs = clip.getItemAt(0).coerceToText(this);
        String text = cs != null ? cs.toString() : "";
        if (text.isEmpty()) {
            Toast.makeText(this, "Clipboard has no text", Toast.LENGTH_SHORT).show();
            return;
        }
        Toast.makeText(this, "Pasting " + text.length() + " chars to PC...", Toast.LENGTH_SHORT).show();
        syncTextDiff(0, text);
    }

    private void updateLangBadgeUi() {
        mainHandler.post(() -> {
            if (langBadgeBtn == null) return;
            float dp = getResources().getDisplayMetrics().density;
            langBadgeBtn.setText(isThaiLayout ? "TH" : "EN");
            GradientDrawable bg = (GradientDrawable) langBadgeBtn.getBackground();
            bg.setColor(isThaiLayout ? 0xFF065F46 : 0xFF1E3A8A);
            bg.setStroke((int) (1 * dp), isThaiLayout ? 0xFF34D399 : 0xFF60A5FA);
            langBadgeBtn.setBackground(bg);
        });
    }

    private void sendPcLangSwitchHotkey() {
        if (!isConnected && netInput.isConnected()) {
            if (langSwitchMode == 0) {
                netInput.sendKey(HidMouseDescriptor.MOD_LEFT_GUI, HidKeyMap.KEY_SPACE);
            } else if (langSwitchMode == 1) {
                netInput.sendKey(HidMouseDescriptor.MOD_LEFT_ALT | HidMouseDescriptor.MOD_LEFT_SHIFT, 0);
            } else if (langSwitchMode == 2) {
                netInput.sendKey(0, 0x35);
            }
            return;
        }
        BluetoothHidDevice hd = hidDevice;
        BluetoothDevice dev = hostDevice;
        if (hd == null || dev == null || !isConnected || !hasConnectPerm()) return;

        byte[] up = new byte[] { 0, 0, 0, 0, 0, 0, 0, 0 };
        try {
            if (langSwitchMode == 0) {
                // Proper 4-step Super+Space timing for GNOME Mutter & Windows 10/11
                byte[] gui = new byte[] { HidMouseDescriptor.MOD_LEFT_GUI, 0, 0, 0, 0, 0, 0, 0 };
                byte[] guiSpace = new byte[] { HidMouseDescriptor.MOD_LEFT_GUI, 0, HidKeyMap.KEY_SPACE, 0, 0, 0, 0, 0 };
                hd.sendReport(dev, HidMouseDescriptor.REPORT_ID_KEYBOARD, gui);
                Thread.sleep(35);
                hd.sendReport(dev, HidMouseDescriptor.REPORT_ID_KEYBOARD, guiSpace);
                Thread.sleep(40);
                hd.sendReport(dev, HidMouseDescriptor.REPORT_ID_KEYBOARD, gui);
                Thread.sleep(30);
                hd.sendReport(dev, HidMouseDescriptor.REPORT_ID_KEYBOARD, up);
                Thread.sleep(90);
            } else if (langSwitchMode == 1) {
                // Proper 4-step Alt+Shift timing for Windows
                byte[] alt = new byte[] { HidMouseDescriptor.MOD_LEFT_ALT, 0, 0, 0, 0, 0, 0, 0 };
                byte[] altShift = new byte[] { (byte) (HidMouseDescriptor.MOD_LEFT_ALT | HidMouseDescriptor.MOD_LEFT_SHIFT), 0, 0, 0, 0, 0, 0, 0 };
                hd.sendReport(dev, HidMouseDescriptor.REPORT_ID_KEYBOARD, alt);
                Thread.sleep(30);
                hd.sendReport(dev, HidMouseDescriptor.REPORT_ID_KEYBOARD, altShift);
                Thread.sleep(40);
                hd.sendReport(dev, HidMouseDescriptor.REPORT_ID_KEYBOARD, alt);
                Thread.sleep(25);
                hd.sendReport(dev, HidMouseDescriptor.REPORT_ID_KEYBOARD, up);
                Thread.sleep(90);
            } else if (langSwitchMode == 2) {
                // Grave / Tilde (`) (Thai Windows standard)
                sendKeyPress(0, 0x35);
                Thread.sleep(60);
            }
            Log.d(TAG, "sendPcLangSwitchHotkey mode=" + langSwitchMode + " -> " + (isThaiLayout ? "TH" : "EN"));
        } catch (SecurityException | IllegalStateException e) {
            Log.w(TAG, "sendPcLangSwitchHotkey failed", e);
        } catch (InterruptedException ignored) {}
    }

    private void ensurePcLanguageForChar(char ch) {
        boolean wantThai;
        if (HidKeyMap.isThaiChar(ch)) {
            wantThai = true;
        } else if (HidKeyMap.isLatinLetter(ch)) {
            wantThai = false;
        } else {
            return;
        }
        if (wantThai != isThaiLayout) {
            isThaiLayout = wantThai;
            updateLangBadgeUi();
            if (langSwitchMode != 3) {
                sendPcLangSwitchHotkey();
            }
        }
    }

    private void syncTextDiff(int backspaces, String added) {
        if (!hasAnyInputTransport()) return;
        executor.execute(() -> {
            for (int i = 0; i < backspaces; i++) {
                sendKeyPress(0, HidKeyMap.KEY_BACKSPACE);
            }
            for (int i = 0; i < added.length(); i++) {
                char ch = added.charAt(i);
                ensurePcLanguageForChar(ch);
                byte[] mapping = HidKeyMap.fromChar(ch, isThaiLayout);
                if (mapping == null) continue;
                sendKeyPress(mapping[0], mapping[1]);
            }
        });
    }

    private void addKeyChip(LinearLayout parent, float dp, String label, int mod, int keycode) {
        Button b = makePillButton(label, 0xFF262B3A, v -> {
            hapticTick();
            executor.execute(() -> sendKeyPress(mod, keycode));
        });
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, (int) (38 * dp));
        lp.rightMargin = (int) (6 * dp);
        parent.addView(b, lp);
    }

    private void sendUrl(String text) {
        if (!hasAnyInputTransport()) {
            Toast.makeText(this, "Not connected", Toast.LENGTH_SHORT).show();
            return;
        }
        executor.execute(() -> {
            // Ctrl+L focuses browser address bar and highlights existing URL
            sendKeyPress(HidMouseDescriptor.MOD_LEFT_CTRL, 0x0F); // L
            try {
                Thread.sleep(140);
            } catch (InterruptedException ignored) {
                return;
            }
            for (int i = 0; i < text.length(); i++) {
                byte[] mapping = HidKeyMap.fromChar(text.charAt(i));
                if (mapping == null) continue;
                sendKeyPress(mapping[0], mapping[1]);
                try {
                    Thread.sleep(10);
                } catch (InterruptedException ignored) {
                    return;
                }
            }
            try {
                Thread.sleep(40);
            } catch (InterruptedException ignored) {
                return;
            }
            sendKeyPress(0, HidKeyMap.KEY_ENTER);
        });
    }

    private void typeText(String text) {
        if (!hasAnyInputTransport()) {
            Toast.makeText(this, "Not connected", Toast.LENGTH_SHORT).show();
            return;
        }
        executor.execute(() -> {
            for (int i = 0; i < text.length(); i++) {
                byte[] mapping = HidKeyMap.fromChar(text.charAt(i));
                if (mapping == null) continue;
                sendKeyPress(mapping[0], mapping[1]);
                try {
                    Thread.sleep(10);
                } catch (InterruptedException ignored) {
                    return;
                }
            }
        });
    }

    private void showMediaDialog() {
        float dp = getResources().getDisplayMetrics().density;
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        int p = (int) (14 * dp);
        box.setPadding(p, p, p, p);

        LinearLayout row1 = new LinearLayout(this);
        row1.setOrientation(LinearLayout.HORIZONTAL);
        row1.setGravity(Gravity.CENTER_HORIZONTAL);
        row1.setPadding(0, 0, 0, (int) (10 * dp));
        addMediaChip(row1, dp, "⏮ Prev", HidMouseDescriptor.MEDIA_PREV);
        addMediaChip(row1, dp, "⏯ Play/Pause", HidMouseDescriptor.MEDIA_PLAY_PAUSE);
        addMediaChip(row1, dp, "⏭ Next", HidMouseDescriptor.MEDIA_NEXT);
        box.addView(row1);

        LinearLayout row2 = new LinearLayout(this);
        row2.setOrientation(LinearLayout.HORIZONTAL);
        row2.setGravity(Gravity.CENTER_HORIZONTAL);
        row2.setPadding(0, 0, 0, (int) (10 * dp));
        addMediaChip(row2, dp, "🔉 Vol -", HidMouseDescriptor.MEDIA_VOL_DOWN);
        addMediaChip(row2, dp, "🔇 Mute", HidMouseDescriptor.MEDIA_MUTE);
        addMediaChip(row2, dp, "🔊 Vol +", HidMouseDescriptor.MEDIA_VOL_UP);
        box.addView(row2);

        LinearLayout row3 = new LinearLayout(this);
        row3.setOrientation(LinearLayout.HORIZONTAL);
        row3.setGravity(Gravity.CENTER_HORIZONTAL);
        addMediaChip(row3, dp, "🔅 Bright -", HidMouseDescriptor.MEDIA_BRIGHT_DOWN);
        addMediaChip(row3, dp, "🔆 Bright +", HidMouseDescriptor.MEDIA_BRIGHT_UP);
        box.addView(row3);

        new AlertDialog.Builder(this)
                .setTitle("Media & Brightness Remote")
                .setView(box)
                .setNegativeButton("Close", null)
                .show();
    }

    private void addMediaChip(LinearLayout parent, float dp, String label, byte mask) {
        Button b = makePillButton(label, 0xFF262B3A, v -> {
            hapticTick();
            executor.execute(() -> sendConsumerKey(mask));
        });
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, (int) (42 * dp));
        lp.rightMargin = (int) (8 * dp);
        parent.addView(b, lp);
    }

    private void sendConsumerKey(byte mask) {
        if (!isConnected && netInput.isConnected()) {
            netInput.sendMedia(mask);
            return;
        }
        BluetoothHidDevice hd = hidDevice;
        BluetoothDevice dev = hostDevice;
        if (hd == null || dev == null || !isConnected || !hasConnectPerm()) return;
        try {
            boolean ok1 = hd.sendReport(dev, HidMouseDescriptor.REPORT_ID_CONSUMER, new byte[] { mask });
            Thread.sleep(20);
            boolean ok2 = hd.sendReport(dev, HidMouseDescriptor.REPORT_ID_CONSUMER, new byte[] { 0 });
            Log.d(TAG, "sendConsumerKey mask=" + (mask & 0xFF) + " ok=" + ok1 + "/" + ok2);
        } catch (SecurityException | IllegalStateException e) {
            Log.w(TAG, "sendConsumerKey failed", e);
        } catch (InterruptedException ignored) {}
    }

    private void sendKeyPress(int mod, int keycode) {
        if (!isConnected && netInput.isConnected()) {
            netInput.sendKey(mod, keycode);
            return;
        }
        BluetoothHidDevice hd = hidDevice;
        BluetoothDevice dev = hostDevice;
        if (hd == null || dev == null || !isConnected || !hasConnectPerm()) return;
        byte[] up = new byte[] { 0, 0, 0, 0, 0, 0, 0, 0 };
        try {
            if (mod != 0 && keycode != 0) {
                // Hardware-style sequence: press modifier first, then key, then release both
                byte[] modOnly = new byte[] { (byte) mod, 0, 0, 0, 0, 0, 0, 0 };
                byte[] combo = new byte[] { (byte) mod, 0, (byte) keycode, 0, 0, 0, 0, 0 };
                hd.sendReport(dev, HidMouseDescriptor.REPORT_ID_KEYBOARD, modOnly);
                Thread.sleep(8);
                boolean ok1 = hd.sendReport(dev, HidMouseDescriptor.REPORT_ID_KEYBOARD, combo);
                Thread.sleep(18);
                boolean ok2 = hd.sendReport(dev, HidMouseDescriptor.REPORT_ID_KEYBOARD, up);
                Thread.sleep(12);
                Log.d(TAG, "sendKeyPress mod=" + mod + " key=" + keycode + " ok=" + ok1 + "/" + ok2);
            } else {
                byte[] down = new byte[] { (byte) mod, 0, (byte) keycode, 0, 0, 0, 0, 0 };
                boolean ok1 = hd.sendReport(dev, HidMouseDescriptor.REPORT_ID_KEYBOARD, down);
                Thread.sleep(16);
                boolean ok2 = hd.sendReport(dev, HidMouseDescriptor.REPORT_ID_KEYBOARD, up);
                Thread.sleep(10);
                Log.d(TAG, "sendKeyPress mod=" + mod + " key=" + keycode + " ok=" + ok1 + "/" + ok2);
            }
        } catch (SecurityException | IllegalStateException e) {
            Log.w(TAG, "sendKeyPress failed", e);
        } catch (InterruptedException ignored) {}
    }

    private void showSettingsDialog() {
        float dp = getResources().getDisplayMetrics().density;
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        int p = (int) (20 * dp);
        box.setPadding(p, p, p, p);

        TextView sLabel = new TextView(this);
        sLabel.setText(String.format("Pointer Speed: %.1fx", sensitivity));
        box.addView(sLabel);

        SeekBar sBar = new SeekBar(this);
        sBar.setMax(28); // 0.2x to 3.0x
        int curProg = Math.round((sensitivity - 0.2f) * 10f);
        if (curProg < 0) curProg = 0;
        if (curProg > 28) curProg = 28;
        sBar.setProgress(curProg);
        sBar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar sb, int prog, boolean fromUser) {
                sLabel.setText(String.format("Pointer Speed: %.1fx", 0.2f + prog / 10f));
            }
            @Override public void onStartTrackingTouch(SeekBar sb) {}
            @Override public void onStopTrackingTouch(SeekBar sb) {}
        });
        box.addView(sBar);

        TextView scLabel = new TextView(this);
        scLabel.setText(String.format("Scroll Speed: %.2f", scrollSensitivity));
        scLabel.setPadding(0, (int) (14 * dp), 0, 0);
        box.addView(scLabel);

        SeekBar scBar = new SeekBar(this);
        scBar.setMax(19); // 0.01 to 0.20
        scBar.setProgress(Math.round((scrollSensitivity - 0.01f) * 100f));
        scBar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar sb, int prog, boolean fromUser) {
                scLabel.setText(String.format("Scroll Speed: %.2f", 0.01f + prog / 100f));
            }
            @Override public void onStartTrackingTouch(SeekBar sb) {}
            @Override public void onStopTrackingTouch(SeekBar sb) {}
        });
        box.addView(scBar);

        CheckBox natBox = new CheckBox(this);
        natBox.setText("Natural Scroll");
        natBox.setChecked(naturalScroll);
        natBox.setPadding(0, (int) (12 * dp), 0, 0);
        box.addView(natBox);

        TextView airLabel = new TextView(this);
        airLabel.setText(String.format("Air Mouse Speed: %.0f", airSpeed));
        airLabel.setPadding(0, (int) (14 * dp), 0, 0);
        box.addView(airLabel);

        SeekBar airBar = new SeekBar(this);
        airBar.setMax(45); // 5 to 50
        airBar.setProgress(Math.round(airSpeed - 5f));
        airBar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar sb, int prog, boolean fromUser) {
                airLabel.setText(String.format("Air Mouse Speed: %d", 5 + prog));
            }
            @Override public void onStartTrackingTouch(SeekBar sb) {}
            @Override public void onStopTrackingTouch(SeekBar sb) {}
        });
        box.addView(airBar);

        CheckBox invXBox = new CheckBox(this);
        invXBox.setText("Invert Air Mouse X");
        invXBox.setChecked(invertAirX);
        invXBox.setPadding(0, (int) (8 * dp), 0, 0);
        box.addView(invXBox);

        CheckBox invYBox = new CheckBox(this);
        invYBox.setText("Invert Air Mouse Y");
        invYBox.setChecked(invertAirY);
        box.addView(invYBox);

        final String[] langModes = new String[] {
                "Auto-Sync: Super + Space (Fedora / Win)",
                "Auto-Sync: Alt + Shift (Windows)",
                "Auto-Sync: Grave ` (Thai Windows)",
                "Manual Only (No auto-switch)"
        };
        final int[] chosenLang = new int[] { langSwitchMode };
        Button langModeBtn = makePillButton(langModes[langSwitchMode], 0xFF171D2D, v -> {
            chosenLang[0] = (chosenLang[0] + 1) % langModes.length;
            ((Button) v).setText(langModes[chosenLang[0]]);
        });
        LinearLayout.LayoutParams lmLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, (int) (38 * dp));
        lmLp.topMargin = (int) (12 * dp);
        box.addView(langModeBtn, lmLp);

        new AlertDialog.Builder(this)
                .setTitle("Touchpad Settings")
                .setView(box)
                .setPositiveButton("Save", (d, w) -> {
                    sensitivity = 0.2f + sBar.getProgress() / 10f;
                    scrollSensitivity = 0.01f + scBar.getProgress() / 100f;
                    airSpeed = 5f + airBar.getProgress();
                    invertAirX = invXBox.isChecked();
                    invertAirY = invYBox.isChecked();
                    naturalScroll = natBox.isChecked();
                    langSwitchMode = chosenLang[0];
                    prefs.edit()
                            .putFloat("sens", sensitivity)
                            .putFloat("scroll_sens", scrollSensitivity)
                            .putFloat("air_speed", airSpeed)
                            .putBoolean("invert_air_x", invertAirX)
                            .putBoolean("invert_air_y", invertAirY)
                            .putBoolean("natural_scroll", naturalScroll)
                            .putInt("lang_switch_mode", langSwitchMode)
                            .apply();
                    touchpadView.setSettings(sensitivity, scrollSensitivity, naturalScroll);
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void sendReport(int dx, int dy, int wheel, int pan) {
        if (!isConnected && netInput.isConnected()) {
            netInput.sendMouse(currentButtonMask() & 0xFF, dx, dy, wheel, pan);
            return;
        }
        BluetoothHidDevice hd = hidDevice;
        BluetoothDevice dev = hostDevice;
        if (hd == null || dev == null || !isConnected || !hasConnectPerm()) return;
        byte[] report = new byte[] {
                currentButtonMask(),
                (byte) dx,
                (byte) dy,
                (byte) wheel,
                (byte) pan
        };
        try {
            hd.sendReport(dev, HidMouseDescriptor.REPORT_ID_MOUSE, report);
        } catch (SecurityException | IllegalStateException e) {
            Log.w(TAG, "sendReport failed", e);
        }
    }

    private void hapticTick() {
        if (vibrator != null && vibrator.hasVibrator()) {
            vibrator.vibrate(VibrationEffect.createOneShot(14, VibrationEffect.DEFAULT_AMPLITUDE));
        }
    }

    @Override
    public void onMove(int dx, int dy) {
        sendReport(dx, dy, 0, 0);
    }

    @Override
    public void onScroll(int dx, int dy) {
        sendReport(0, 0, dy, dx);
    }

    @Override
    public void onTap(int fingerCount) {
        int mask = HidMouseDescriptor.BTN_LEFT;
        if (fingerCount == 2) mask = HidMouseDescriptor.BTN_RIGHT;
        else if (fingerCount >= 3) mask = HidMouseDescriptor.BTN_MIDDLE;
        hapticTick();
        final int seq;
        synchronized (reportLock) {
            tapMask = mask;
            seq = ++tapSeq;
        }
        sendReport(0, 0, 0, 0);
        mainHandler.postDelayed(() -> {
            boolean changed = false;
            synchronized (reportLock) {
                if (tapSeq == seq && tapMask != 0) {
                    tapMask = 0;
                    changed = true;
                }
            }
            if (changed) {
                sendReport(0, 0, 0, 0);
            }
        }, 22);
    }

    @Override
    public void onDragStart() {
        hapticTick();
        synchronized (reportLock) {
            dragMask = HidMouseDescriptor.BTN_LEFT;
        }
        sendReport(0, 0, 0, 0);
    }

    @Override
    public void onDragEnd() {
        synchronized (reportLock) {
            dragMask = 0;
        }
        sendReport(0, 0, 0, 0);
    }

    private void toggleScreenPreview() {
        if (screenPreviewEnabled) {
            setScreenPreview(false);
            return;
        }
        // Auto-discover USB (`adb reverse`) or LAN PC first (no IP typing needed!)
        Toast.makeText(this, "Checking USB & LAN for PC screen...", Toast.LENGTH_SHORT).show();
        new Thread(() -> {
            boolean usbScreen = false;
            try (java.net.Socket probe = new java.net.Socket()) {
                probe.connect(new java.net.InetSocketAddress("127.0.0.1", 8767), 300);
                usbScreen = true;
            } catch (Exception ignored) {}
            if (usbScreen) {
                mainHandler.post(() -> {
                    streamUrl = "127.0.0.1:8767";
                    prefs.edit().putString(PREF_STREAM_URL, streamUrl).apply();
                    Toast.makeText(this, "Found USB Screen!", Toast.LENGTH_SHORT).show();
                    setScreenPreview(true);
                });
                return;
            }
            List<MjpegStreamClient.DiscoveredHost> hosts = MjpegStreamClient.discoverHosts(900);
            mainHandler.post(() -> {
                if (hosts.size() == 1) {
                    MjpegStreamClient.DiscoveredHost h = hosts.get(0);
                    streamUrl = h.url();
                    prefs.edit().putString(PREF_STREAM_URL, streamUrl).apply();
                    Toast.makeText(this, "Found: " + h.name, Toast.LENGTH_SHORT).show();
                    setScreenPreview(true);
                } else if (hosts.size() > 1) {
                    String[] labels = new String[hosts.size() + 1];
                    for (int i = 0; i < hosts.size(); i++) {
                        labels[i] = hosts.get(i).name + " (" + hosts.get(i).ip + ")";
                    }
                    labels[hosts.size()] = "Enter IP manually...";
                    new AlertDialog.Builder(this)
                            .setTitle("Select PC Screen")
                            .setItems(labels, (d, which) -> {
                                if (which < hosts.size()) {
                                    streamUrl = hosts.get(which).url();
                                    prefs.edit().putString(PREF_STREAM_URL, streamUrl).apply();
                                    setScreenPreview(true);
                                } else {
                                    showStreamUrlDialog();
                                }
                            })
                            .setNegativeButton("Cancel", null)
                            .show();
                } else if (streamUrl != null && !streamUrl.trim().isEmpty()) {
                    setScreenPreview(true);
                } else {
                    showStreamUrlDialog();
                }
            });
        }, "LanDiscoverThread").start();
    }

    private void showStreamUrlDialog() {
        float dp = getResources().getDisplayMetrics().density;
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        int p = (int) (16 * dp);
        box.setPadding(p, p, p, p);

        TextView help = new TextView(this);
        help.setText("Run `python3 ~/bt-touchpad/pc-screen-server.py` on PC, then enter LAN or Tailscale IP (e.g. 192.168.100.139 or 100.x.y.z):");
        help.setPadding(0, 0, 0, (int) (10 * dp));
        box.addView(help);

        EditText urlInput = new EditText(this);
        urlInput.setHint("192.168.100.139:8767 or 100.x.y.z");
        urlInput.setSingleLine(true);
        if (streamUrl != null && !streamUrl.isEmpty()) {
            urlInput.setText(streamUrl);
        }
        box.addView(urlInput);

        new AlertDialog.Builder(this)
                .setTitle("LAN Mini Screen Preview")
                .setView(box)
                .setPositiveButton("Connect", (d, w) -> {
                    String u = urlInput.getText().toString().trim();
                    if (!u.isEmpty()) {
                        streamUrl = u;
                        prefs.edit().putString(PREF_STREAM_URL, streamUrl).apply();
                        setScreenPreview(true);
                    }
                })
                .setNeutralButton("Turn Off", (d, w) -> setScreenPreview(false))
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void setScreenPreview(boolean enable) {
        screenPreviewEnabled = enable;
        float dp = getResources().getDisplayMetrics().density;
        GradientDrawable bg = (GradientDrawable) screenBtn.getBackground();
        bg.setColor(enable ? 0xFF1E3A8A : 0xFF171D2D);
        bg.setStroke((int) (1 * dp), enable ? 0xFF3B82F6 : 0xFF273145);
        screenBtn.setBackground(bg);

        if (!enable) {
            h264Client.stop();
            screenFullscreen = false;
            applyFullscreenState();
            screenPane.setVisibility(View.GONE);
            touchpadContainer.setVisibility(View.VISIBLE);
            return;
        }

        screenPane.setVisibility(View.VISIBLE);
        applyFullscreenState();
        screenStatus.setVisibility(View.VISIBLE);
        screenStatus.setText("Connecting H.264...\n" + streamUrl);
        if (surfaceReady) {
            startH264Stream();
        }
    }

    private void toggleScreenFullscreen() {
        if (!screenPreviewEnabled) return;
        hapticTick();
        screenFullscreen = !screenFullscreen;
        applyFullscreenState();
    }

    @SuppressWarnings("deprecation")
    private void applyFullscreenState() {
        float dp = getResources().getDisplayMetrics().density;
        LinearLayout.LayoutParams spLp = (LinearLayout.LayoutParams) screenPane.getLayoutParams();
        LinearLayout.LayoutParams tpLp = (LinearLayout.LayoutParams) touchpadContainer.getLayoutParams();
        LinearLayout.LayoutParams midLp = (LinearLayout.LayoutParams) ((View) screenPane.getParent()).getLayoutParams();
        if (spLp == null || tpLp == null || midLp == null) return;

        if (screenFullscreen) {
            topBar.setVisibility(View.GONE);
            liveBarLayout.setVisibility(View.GONE);
            shortcutPanelLayout.setVisibility(View.GONE);
            bottomBtnRow.setVisibility(View.GONE);
            touchpadContainer.setVisibility(View.GONE);
            rootLayout.setPadding(0, 0, 0, 0);
            midLp.bottomMargin = 0;
            spLp.weight = 1f;
            spLp.rightMargin = 0;
            screenPane.setPadding(0, 0, 0, 0);
            screenExpandBtn.setText("⤡");
            getWindow().getDecorView().setSystemUiVisibility(
                    View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                    | View.SYSTEM_UI_FLAG_FULLSCREEN
                    | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                    | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                    | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                    | View.SYSTEM_UI_FLAG_LAYOUT_STABLE);
        } else {
            int pad = (int) (12 * dp);
            int spPad = (int) (4 * dp);
            topBar.setVisibility(View.VISIBLE);
            liveBarLayout.setVisibility(View.VISIBLE);
            bottomBtnRow.setVisibility(View.VISIBLE);
            touchpadContainer.setVisibility(View.VISIBLE);
            rootLayout.setPadding(pad, (int) (8 * dp), pad, pad);
            midLp.bottomMargin = (int) (10 * dp);
            spLp.weight = 0.85f;
            spLp.rightMargin = (int) (10 * dp);
            tpLp.weight = 1.15f;
            screenPane.setPadding(spPad, spPad, spPad, spPad);
            screenExpandBtn.setText("⛶");
            getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_VISIBLE);
        }
        ((View) screenPane.getParent()).setLayoutParams(midLp);
        screenPane.setLayoutParams(spLp);
        touchpadContainer.setLayoutParams(tpLp);
        applyOrientationLayout(isPortrait());
    }

    private void startH264Stream() {
        h264Client.start(streamUrl, screenSurface.getHolder().getSurface(), new H264StreamClient.StatusListener() {
            @Override
            public void onConnected(int width, int height) {
                mainHandler.post(() -> {
                    if (!screenPreviewEnabled) return;
                    screenStatus.setVisibility(View.GONE);
                });
            }

            @Override
            public void onError(String message) {
                mainHandler.post(() -> {
                    if (!screenPreviewEnabled) return;
                    screenStatus.setVisibility(View.VISIBLE);
                    screenStatus.setText("Waiting for H.264 stream...\n" + message + "\n(Long-press 📺 to change IP)");
                });
            }
        });
    }

    private void toggleAirMouse() {
        if (gyroSensor == null) {
            Toast.makeText(this, "No gyroscope sensor on this device", Toast.LENGTH_SHORT).show();
            return;
        }
        airMouseEnabled = !airMouseEnabled;
        airRemX = 0f;
        airRemY = 0f;
        float dp = getResources().getDisplayMetrics().density;
        GradientDrawable bg = (GradientDrawable) airBtn.getBackground();
        bg.setColor(airMouseEnabled ? 0xFF059669 : 0xFF171D2D);
        bg.setStroke((int) (1 * dp), airMouseEnabled ? 0xFF34D399 : 0xFF273145);
        airBtn.setBackground(bg);
        touchpadView.setAirMouseActive(airMouseEnabled);
        hapticTick();
        if (airMouseEnabled) {
            sensorManager.registerListener(this, gyroSensor, SensorManager.SENSOR_DELAY_GAME);
        } else {
            sensorManager.unregisterListener(this);
        }
    }

    @Override
    public void onSensorChanged(SensorEvent event) {
        if (!airMouseEnabled || event.sensor.getType() != Sensor.TYPE_GYROSCOPE) return;
        float gx = event.values[0];
        float gy = event.values[1];
        float gz = event.values[2];

        // Remap pitch axis according to current screen rotation (supports landscape & portrait)
        int rot = getDisplay() != null ? getDisplay().getRotation() : android.view.Surface.ROTATION_0;
        float yaw = -gz;
        float pitch;
        if (rot == android.view.Surface.ROTATION_90) {
            pitch = -gy;
        } else if (rot == android.view.Surface.ROTATION_270) {
            pitch = gy;
        } else if (rot == android.view.Surface.ROTATION_180) {
            pitch = gx;
        } else {
            pitch = -gx;
        }

        final float deadzone = 0.03f;
        if (Math.abs(yaw) < deadzone) yaw = 0f;
        if (Math.abs(pitch) < deadzone) pitch = 0f;
        if (yaw == 0f && pitch == 0f) return;

        if (invertAirX) yaw = -yaw;
        if (invertAirY) pitch = -pitch;

        airRemX += yaw * airSpeed;
        airRemY += pitch * airSpeed;
        int ix = (int) airRemX;
        int iy = (int) airRemY;
        airRemX -= ix;
        airRemY -= iy;
        if (ix != 0 || iy != 0) {
            if (ix > 127) ix = 127; else if (ix < -127) ix = -127;
            if (iy > 127) iy = 127; else if (iy < -127) iy = -127;
            sendReport(ix, iy, 0, 0);
        }
    }

    @Override
    public void onAccuracyChanged(Sensor sensor, int accuracy) {}

    @Override
    protected void onResume() {
        super.onResume();
        if (airMouseEnabled && sensorManager != null && gyroSensor != null) {
            sensorManager.registerListener(this, gyroSensor, SensorManager.SENSOR_DELAY_GAME);
        }
        if (screenPreviewEnabled && streamUrl != null && !streamUrl.isEmpty()) {
            setScreenPreview(true);
        }
        if (btAdapter != null && btAdapter.isEnabled() && hidDevice != null && !appRegistered) {
            registerHidApp();
        }
    }

    @Override
    protected void onPause() {
        super.onPause();
        if (sensorManager != null) {
            sensorManager.unregisterListener(this);
        }
        h264Client.stop();
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        h264Client.stop();
        netInput.disconnect();
        mainHandler.removeCallbacksAndMessages(null);
        if (btReceiverRegistered) {
            try {
                unregisterReceiver(btStateReceiver);
            } catch (IllegalArgumentException ignored) {}
            btReceiverRegistered = false;
        }
        if (sensorManager != null) {
            sensorManager.unregisterListener(this);
        }
        if (hidDevice != null) {
            try {
                if (hasConnectPerm()) {
                    hidDevice.unregisterApp();
                }
            } catch (SecurityException ignored) {}
            if (btAdapter != null) {
                btAdapter.closeProfileProxy(BluetoothProfile.HID_DEVICE, hidDevice);
            }
            hidDevice = null;
        }
    }
}
