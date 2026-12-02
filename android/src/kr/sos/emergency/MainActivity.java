package kr.sos.emergency;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.media.MediaPlayer;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.provider.Settings;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.CompoundButton;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.List;

public class MainActivity extends Activity implements SosService.Listener {
    // 색상 팔레트
    private static final int RED = 0xFFE53935;
    private static final int RED_DARK = 0xFFB71C1C;
    private static final int RED_SOFT = 0xFFFFEBEE;
    private static final int GREEN = 0xFF2E7D32;
    private static final int GREEN_SOFT = 0xFFE8F5E9;
    private static final int BG = 0xFFF4F5F9;
    private static final int CARD = 0xFFFFFFFF;
    private static final int INK = 0xFF1C1C1E;
    private static final int SUB = 0xFF6B6B72;
    private static final int LINE = 0xFFE6E7EC;
    private static final int FIELD = 0xFFF2F3F7;
    private static final int BLUE = 0xFF1E63D6;

    private static final String CREDIT = "Code & Design by mcjyb@cne.go.kr, 20261202";

    private TextView statusPill, statusText, monitorTitle, monitorSub;
    private Switch monitorSwitch, sms112Switch, testSwitch;
    private View stopCard;
    private EditText phone1, phone2, phone3, message;
    private Segmented callTarget, sensitivity;
    private LinearLayout recList;
    private MediaPlayer player;
    private boolean loading;
    private final Handler main = new Handler(Looper.getMainLooper());

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        Window w = getWindow();
        w.setStatusBarColor(RED_DARK);
        w.setNavigationBarColor(BG);
        buildUi();
        loadPrefs();
        requestNeededPermissions();
    }

    @Override
    protected void onResume() {
        super.onResume();
        SosService.listener = this;
        refresh();
        if (Prefs.get(this).getBoolean(Prefs.K_MONITORING, false) && !SosService.monitoring) {
            // 앱이 재시작된 경우 감시 복구 (화면이 보일 때 시작해야 위치·마이크 사용 가능)
            SosService.send(this, SosService.ACTION_START);
        }
    }

    @Override
    protected void onPause() {
        super.onPause();
        savePrefs();
        SosService.listener = null;
        stopPlayback();
    }

    @Override
    public void onStatus(String text) {
        refresh();
    }

    // ================================================================== 공통 도우미

    private int dp(float v) {
        return (int) (v * getResources().getDisplayMetrics().density + 0.5f);
    }

    private GradientDrawable round(int color, float radiusDp) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(dp(radiusDp));
        return d;
    }

    private void pressable(View v, int color, float radiusDp, int rippleColor) {
        v.setBackground(new RippleDrawable(ColorStateList.valueOf(rippleColor),
                round(color, radiusDp), round(0xFFFFFFFF, radiusDp)));
        v.setClickable(true);
    }

    private TextView text(String s, float sp, int color, boolean bold) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(sp);
        t.setTextColor(color);
        if (bold) t.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        t.setLineSpacing(0, 1.15f);
        return t;
    }

    private LinearLayout.LayoutParams lp(int w, int h) {
        return new LinearLayout.LayoutParams(w, h);
    }

    private LinearLayout card(LinearLayout parent, String title, String sub) {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setPadding(dp(18), dp(16), dp(18), dp(16));
        c.setBackground(round(CARD, 20));
        c.setElevation(dp(1.5f));
        LinearLayout.LayoutParams p = lp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        p.setMargins(dp(16), dp(14), dp(16), 0);
        parent.addView(c, p);
        if (title != null) {
            c.addView(text(title, 17, INK, true));
            if (sub != null) {
                TextView s = text(sub, 13, SUB, false);
                s.setPadding(0, dp(3), 0, dp(6));
                c.addView(s);
            }
        }
        return c;
    }

    private void divider(LinearLayout parent) {
        View v = new View(this);
        v.setBackgroundColor(LINE);
        LinearLayout.LayoutParams p = lp(ViewGroup.LayoutParams.MATCH_PARENT, dp(1));
        p.setMargins(0, dp(10), 0, dp(10));
        parent.addView(v, p);
    }

    private EditText field(LinearLayout parent, String badge, String hint, boolean phone) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setBackground(round(FIELD, 14));
        row.setPadding(dp(12), 0, dp(8), 0);
        LinearLayout.LayoutParams rp = lp(ViewGroup.LayoutParams.MATCH_PARENT, dp(54));
        rp.topMargin = dp(8);
        parent.addView(row, rp);

        if (badge != null) {
            TextView b = text(badge, 13, Color.WHITE, true);
            b.setGravity(Gravity.CENTER);
            b.setBackground(round(RED, 13));
            row.addView(b, lp(dp(26), dp(26)));
        }
        EditText e = new EditText(this);
        e.setHint(hint);
        e.setHintTextColor(0xFFA0A0A8);
        e.setTextColor(INK);
        e.setTextSize(16);
        e.setBackground(null);
        e.setSingleLine(true);
        e.setPadding(dp(10), 0, 0, 0);
        if (phone) e.setInputType(InputType.TYPE_CLASS_PHONE);
        e.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b2, int c) {}
            @Override public void onTextChanged(CharSequence s, int a, int b2, int c) {}
            @Override public void afterTextChanged(Editable s) { autosave(); }
        });
        row.addView(e, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1));
        return e;
    }

    private Switch switchRow(LinearLayout parent, String title, String sub) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, dp(6), 0, dp(6));
        parent.addView(row, lp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        LinearLayout texts = new LinearLayout(this);
        texts.setOrientation(LinearLayout.VERTICAL);
        texts.addView(text(title, 15.5f, INK, true));
        if (sub != null) texts.addView(text(sub, 12.5f, SUB, false));
        row.addView(texts, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        Switch s = new Switch(this);
        tintSwitch(s, RED);
        row.addView(s);
        return s;
    }

    private void tintSwitch(Switch s, int on) {
        int[][] states = {{android.R.attr.state_checked}, {}};
        s.setThumbTintList(new ColorStateList(states, new int[]{on, 0xFFFAFAFA}));
        s.setTrackTintList(new ColorStateList(states, new int[]{(on & 0x00FFFFFF) | 0x66000000, 0xFFBDBDC4}));
    }

    /** 요즘 앱에서 흔한 '세그먼트' 선택 버튼 */
    private class Segmented extends LinearLayout {
        private final List<TextView> items = new ArrayList<TextView>();
        private int selected;

        Segmented(String[] labels) {
            super(MainActivity.this);
            setOrientation(HORIZONTAL);
            setBackground(round(FIELD, 14));
            setPadding(dp(4), dp(4), dp(4), dp(4));
            for (int i = 0; i < labels.length; i++) {
                final int idx = i;
                TextView t = text(labels[i], 14.5f, SUB, true);
                t.setGravity(Gravity.CENTER);
                t.setOnClickListener(new OnClickListener() {
                    @Override public void onClick(View v) {
                        v.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
                        select(idx);
                        autosave();
                    }
                });
                addView(t, new LayoutParams(0, dp(40), 1));
                items.add(t);
            }
            select(0);
        }

        void select(int idx) {
            selected = idx;
            for (int i = 0; i < items.size(); i++) {
                TextView t = items.get(i);
                if (i == idx) {
                    GradientDrawable d = round(CARD, 11);
                    t.setBackground(d);
                    t.setElevation(dp(1));
                    t.setTextColor(INK);
                } else {
                    t.setBackground(null);
                    t.setElevation(0);
                    t.setTextColor(SUB);
                }
            }
        }

        int selected() { return selected; }
    }

    // ================================================================== 화면 구성

    private void buildUi() {
        FrameLayout frame = new FrameLayout(this);
        frame.setBackgroundColor(BG);
        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        frame.addView(scroll);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(0, 0, 0, dp(28));
        scroll.addView(root);

        buildHeader(root);
        buildStopCard(root);
        buildMonitorCard(root);
        buildContactsCard(root);
        buildCallCard(root);
        buildDetectCard(root);
        buildRecordCard(root);
        buildHelpCard(root);

        TextView credit = text(CREDIT, 12, 0xFF9A9AA2, false);
        credit.setGravity(Gravity.CENTER);
        credit.setPadding(dp(16), dp(26), dp(16), dp(6));
        root.addView(credit, lp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        setContentView(frame);
    }

    private void buildHeader(LinearLayout root) {
        LinearLayout h = new LinearLayout(this);
        h.setOrientation(LinearLayout.VERTICAL);
        h.setGravity(Gravity.CENTER_HORIZONTAL);
        h.setPadding(dp(20), dp(22), dp(20), dp(26));
        GradientDrawable g = new GradientDrawable(GradientDrawable.Orientation.TL_BR, new int[]{0xFFEF5350, RED_DARK});
        g.setCornerRadii(new float[]{0, 0, 0, 0, dp(32), dp(32), dp(32), dp(32)});
        h.setBackground(g);
        root.addView(h, lp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);
        h.addView(top, lp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        LinearLayout titles = new LinearLayout(this);
        titles.setOrientation(LinearLayout.VERTICAL);
        titles.addView(text("긴급구조요청", 24, Color.WHITE, true));
        titles.addView(text("흔들면 바로 도움을 요청합니다", 13.5f, 0xE6FFFFFF, false));
        top.addView(titles, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        statusPill = text("", 12.5f, Color.WHITE, true);
        statusPill.setPadding(dp(12), dp(6), dp(12), dp(6));
        top.addView(statusPill);

        // 원형 SOS 버튼 (실수 방지를 위해 1초 길게 누르기)
        final FrameLayout ring = new FrameLayout(this);
        GradientDrawable ringBg = new GradientDrawable();
        ringBg.setShape(GradientDrawable.OVAL);
        ringBg.setColor(0x33FFFFFF);
        ring.setBackground(ringBg);
        ring.setPadding(dp(14), dp(14), dp(14), dp(14));
        LinearLayout.LayoutParams rp = lp(dp(196), dp(196));
        rp.topMargin = dp(22);
        h.addView(ring, rp);

        final TextView sos = text("SOS", 42, RED, true);
        sos.setGravity(Gravity.CENTER);
        sos.setLetterSpacing(0.06f);
        GradientDrawable circle = new GradientDrawable();
        circle.setShape(GradientDrawable.OVAL);
        circle.setColor(Color.WHITE);
        GradientDrawable mask = new GradientDrawable();
        mask.setShape(GradientDrawable.OVAL);
        mask.setColor(Color.WHITE);
        sos.setBackground(new RippleDrawable(ColorStateList.valueOf(0x33E53935), circle, mask));
        sos.setElevation(dp(8));
        ring.addView(sos, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        sos.setOnLongClickListener(new View.OnLongClickListener() {
            @Override public boolean onLongClick(View v) {
                v.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
                savePrefs();
                SosService.send(MainActivity.this, SosService.ACTION_TRIGGER);
                return true;
            }
        });
        sos.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                Toast.makeText(MainActivity.this, "SOS 버튼을 길게 누르면 비상 발동됩니다", Toast.LENGTH_SHORT).show();
            }
        });
        sos.setOnTouchListener(new View.OnTouchListener() {
            @Override public boolean onTouch(View v, MotionEvent e) {
                if (e.getAction() == MotionEvent.ACTION_DOWN) ring.animate().scaleX(0.95f).scaleY(0.95f).setDuration(120).start();
                else if (e.getAction() == MotionEvent.ACTION_UP || e.getAction() == MotionEvent.ACTION_CANCEL)
                    ring.animate().scaleX(1f).scaleY(1f).setDuration(160).start();
                return false;
            }
        });

        TextView hint = text("길게 눌러 즉시 발동  ·  또는 휴대전화를 세게 흔드세요", 12.5f, 0xE6FFFFFF, false);
        hint.setGravity(Gravity.CENTER);
        hint.setPadding(0, dp(14), 0, 0);
        h.addView(hint);

        statusText = text("", 13.5f, Color.WHITE, false);
        statusText.setGravity(Gravity.CENTER);
        statusText.setBackground(round(0x26000000, 14));
        statusText.setPadding(dp(14), dp(10), dp(14), dp(10));
        LinearLayout.LayoutParams sp = lp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        sp.topMargin = dp(16);
        h.addView(statusText, sp);
    }

    private void buildStopCard(LinearLayout root) {
        TextView stop = text("■  중지 · 녹음 저장", 19, Color.WHITE, true);
        stop.setGravity(Gravity.CENTER);
        pressable(stop, INK, 20, 0x55FFFFFF);
        stop.setElevation(dp(4));
        LinearLayout.LayoutParams p = lp(ViewGroup.LayoutParams.MATCH_PARENT, dp(68));
        p.setMargins(dp(16), dp(16), dp(16), 0);
        root.addView(stop, p);
        stop.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                v.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
                SosService.send(MainActivity.this, SosService.ACTION_STOP_ALARM);
            }
        });
        stopCard = stop;
    }

    private void buildMonitorCard(LinearLayout root) {
        LinearLayout c = card(root, null, null);
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        c.addView(row);
        LinearLayout texts = new LinearLayout(this);
        texts.setOrientation(LinearLayout.VERTICAL);
        monitorTitle = text("흔들기 감시", 17, INK, true);
        monitorSub = text("", 13, SUB, false);
        texts.addView(monitorTitle);
        texts.addView(monitorSub);
        row.addView(texts, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        monitorSwitch = new Switch(this);
        tintSwitch(monitorSwitch, GREEN);
        monitorSwitch.setScaleX(1.15f);
        monitorSwitch.setScaleY(1.15f);
        row.addView(monitorSwitch);
        monitorSwitch.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
            @Override public void onCheckedChanged(CompoundButton b, boolean on) {
                if (loading) return;
                setMonitoring(on);
            }
        });
    }

    private void buildContactsCard(LinearLayout root) {
        LinearLayout c = card(root, "비상 연락처", "모두에게 위치 문자가 가고, 1번에게 전화가 갑니다");
        phone1 = field(c, "1", "010-0000-0000", true);
        phone2 = field(c, "2", "두 번째 번호 (선택)", true);
        phone3 = field(c, "3", "세 번째 번호 (선택)", true);
    }

    private void buildCallCard(LinearLayout root) {
        LinearLayout c = card(root, "전화 · 문자", null);
        TextView l = text("비상 전화 받을 곳", 13, SUB, false);
        l.setPadding(0, dp(8), 0, dp(6));
        c.addView(l);
        callTarget = new Segmented(new String[]{"보호자 1번", "112"});
        c.addView(callTarget, lp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        TextView note = text("112는 안드로이드 정책상 통화 버튼을 한 번 눌러야 연결됩니다", 12, SUB, false);
        note.setPadding(dp(2), dp(6), 0, 0);
        c.addView(note);
        divider(c);
        sms112Switch = switchRow(c, "112에도 문자 신고", "위치 문자를 112에도 함께 보냅니다");
        sms112Switch.setOnCheckedChangeListener(autosaveListener());
        divider(c);
        TextView ml = text("보낼 문자 내용", 13, SUB, false);
        c.addView(ml);
        message = field(c, null, Prefs.DEFAULT_MESSAGE, false);
    }

    private void buildDetectCard(LinearLayout root) {
        LinearLayout c = card(root, "감지 설정", "2초 안에 4번 이상 세게 흔들면 발동합니다");
        TextView l = text("민감도", 13, SUB, false);
        l.setPadding(0, dp(6), 0, dp(6));
        c.addView(l);
        sensitivity = new Segmented(new String[]{"둔감", "보통", "민감"});
        c.addView(sensitivity, lp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        divider(c);
        testSwitch = switchRow(c, "테스트 모드", "전화·문자는 보내지 않고 사이렌·녹음만 시험");
        testSwitch.setOnCheckedChangeListener(autosaveListener());
        divider(c);
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, dp(6), 0, dp(6));
        LinearLayout texts = new LinearLayout(this);
        texts.setOrientation(LinearLayout.VERTICAL);
        texts.addView(text("배터리 최적화 해제", 15.5f, INK, true));
        texts.addView(text("화면이 꺼져도 감시가 멈추지 않게 합니다", 12.5f, SUB, false));
        row.addView(texts, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        row.addView(text("›", 26, SUB, false));
        pressable(row, CARD, 12, 0x22000000);
        row.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { askIgnoreBattery(); }
        });
        c.addView(row, lp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
    }

    private void buildRecordCard(LinearLayout root) {
        LinearLayout c = card(root, "녹음 기록", "내 파일 › 음악 › 긴급녹음 폴더에도 저장됩니다");
        recList = new LinearLayout(this);
        recList.setOrientation(LinearLayout.VERTICAL);
        c.addView(recList);
    }

    private void buildHelpCard(LinearLayout root) {
        LinearLayout c = card(root, "사용 안내", null);
        String[] lines = {
                "① 연락처를 입력하세요. 자동으로 저장됩니다.",
                "② 흔들기 감시를 켜면 화면이 꺼져도 동작합니다.",
                "③ 위급할 때 세게 흔들면 전화 · 위치 문자 · 사이렌 · 녹음이 동시에 시작됩니다.",
                "④ 중지 · 녹음 저장을 누르면 사이렌이 멈추고 녹음이 저장됩니다.",
                "처음에는 테스트 모드로 시험하세요. 112 허위 신고는 처벌 대상입니다."
        };
        for (int i = 0; i < lines.length; i++) {
            TextView t = text(lines[i], 13.5f, i == lines.length - 1 ? RED_DARK : SUB, false);
            t.setPadding(0, dp(6), 0, 0);
            c.addView(t);
        }
    }

    // ================================================================== 상태 표시

    private void refresh() {
        boolean on = SosService.monitoring;
        boolean alarm = SosService.alarmActive;
        loading = true;
        monitorSwitch.setChecked(on);
        loading = false;
        monitorSub.setText(on ? "켜짐 · 화면이 꺼져도 감지합니다" : "꺼짐 · 켜야 흔들기로 발동됩니다");

        if (alarm) {
            statusPill.setText("● 비상 발동 중");
            statusPill.setBackground(round(INK, 20));
        } else if (on) {
            statusPill.setText("● 감시 중");
            statusPill.setBackground(round(0xFF1B8A3A, 20));
        } else {
            statusPill.setText("○ 꺼짐");
            statusPill.setBackground(round(0x40000000, 20));
        }
        String s = SosService.lastStatus;
        if (s == null || s.isEmpty())
            s = on ? "흔들기 감시 중입니다." : "아래에서 흔들기 감시를 켜 주세요.";
        statusText.setText(s);
        stopCard.setVisibility(alarm ? View.VISIBLE : View.GONE);
        refreshRecordings();
    }

    private void refreshRecordings() {
        recList.removeAllViews();
        List<String[]> recs = Recorder.list(this);
        if (recs.isEmpty()) {
            TextView t = text("아직 녹음이 없습니다", 14, 0xFFA0A0A8, false);
            t.setPadding(0, dp(10), 0, dp(4));
            recList.addView(t);
            return;
        }
        int max = Math.min(recs.size(), 20);
        for (int i = 0; i < max; i++) {
            final String[] r = recs.get(i);
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(dp(4), dp(10), dp(4), dp(10));
            TextView play = text("▶", 14, Color.WHITE, true);
            play.setGravity(Gravity.CENTER);
            play.setBackground(round(BLUE, 17));
            row.addView(play, lp(dp(34), dp(34)));
            String name = r[0].replace("긴급녹음_", "").replace(".m4a", "");
            String pretty = name.length() >= 15
                    ? name.substring(0, 4) + "." + name.substring(4, 6) + "." + name.substring(6, 8) + "  "
                    + name.substring(9, 11) + ":" + name.substring(11, 13) + ":" + name.substring(13, 15)
                    : r[0];
            TextView t = text(pretty, 15, INK, false);
            t.setPadding(dp(12), 0, 0, 0);
            row.addView(t, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
            pressable(row, CARD, 12, 0x22000000);
            row.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) { togglePlayback(Uri.parse(r[1])); }
            });
            recList.addView(row, lp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        }
    }

    private void togglePlayback(Uri uri) {
        if (player != null) {
            stopPlayback();
            return;
        }
        try {
            player = new MediaPlayer();
            player.setDataSource(this, uri);
            player.prepare();
            player.setOnCompletionListener(new MediaPlayer.OnCompletionListener() {
                @Override public void onCompletion(MediaPlayer mp) { stopPlayback(); }
            });
            player.start();
            Toast.makeText(this, "재생 중 · 다시 누르면 멈춥니다", Toast.LENGTH_SHORT).show();
        } catch (Exception e) {
            stopPlayback();
            Toast.makeText(this, "재생할 수 없습니다", Toast.LENGTH_SHORT).show();
        }
    }

    private void stopPlayback() {
        if (player != null) {
            try { player.stop(); } catch (Exception ignored) {}
            player.release();
            player = null;
        }
    }

    // ================================================================== 설정

    private CompoundButton.OnCheckedChangeListener autosaveListener() {
        return new CompoundButton.OnCheckedChangeListener() {
            @Override public void onCheckedChanged(CompoundButton b, boolean on) { autosave(); }
        };
    }

    private final Runnable saveTask = new Runnable() {
        @Override public void run() { savePrefs(); }
    };

    private void autosave() {
        if (loading) return;
        main.removeCallbacks(saveTask);
        main.postDelayed(saveTask, 400);
    }

    private void loadPrefs() {
        loading = true;
        SharedPreferences p = Prefs.get(this);
        phone1.setText(p.getString(Prefs.K_PHONE1, ""));
        phone2.setText(p.getString(Prefs.K_PHONE2, ""));
        phone3.setText(p.getString(Prefs.K_PHONE3, ""));
        message.setText(p.getString(Prefs.K_MESSAGE, Prefs.DEFAULT_MESSAGE));
        callTarget.select(p.getInt(Prefs.K_CALL_TARGET, 0) == 1 ? 1 : 0);
        sensitivity.select(Math.max(0, Math.min(2, p.getInt(Prefs.K_SENSITIVITY, 1))));
        sms112Switch.setChecked(p.getBoolean(Prefs.K_SMS_112, false));
        testSwitch.setChecked(p.getBoolean(Prefs.K_TEST_MODE, false));
        loading = false;
    }

    private void savePrefs() {
        if (phone1 == null) return;
        int oldSens = Prefs.get(this).getInt(Prefs.K_SENSITIVITY, 1);
        Prefs.get(this).edit()
                .putString(Prefs.K_PHONE1, phone1.getText().toString().trim())
                .putString(Prefs.K_PHONE2, phone2.getText().toString().trim())
                .putString(Prefs.K_PHONE3, phone3.getText().toString().trim())
                .putString(Prefs.K_MESSAGE, message.getText().toString().trim())
                .putInt(Prefs.K_CALL_TARGET, callTarget.selected())
                .putInt(Prefs.K_SENSITIVITY, sensitivity.selected())
                .putBoolean(Prefs.K_SMS_112, sms112Switch.isChecked())
                .putBoolean(Prefs.K_TEST_MODE, testSwitch.isChecked())
                .apply();
        if (SosService.monitoring && oldSens != sensitivity.selected())
            SosService.send(this, SosService.ACTION_START); // 민감도 반영
    }

    private void setMonitoring(boolean on) {
        savePrefs();
        if (!on) {
            SosService.send(this, SosService.ACTION_STOP_MONITOR);
            return;
        }
        if (Prefs.contacts(this).isEmpty() && Prefs.get(this).getInt(Prefs.K_CALL_TARGET, 0) == 0) {
            loading = true;
            monitorSwitch.setChecked(false);
            loading = false;
            new AlertDialog.Builder(this)
                    .setTitle("연락처가 없습니다")
                    .setMessage("비상 연락처를 입력하거나, 전화 받을 곳을 112로 선택해 주세요.")
                    .setPositiveButton("확인", null).show();
            return;
        }
        requestNeededPermissions();
        SosService.send(this, SosService.ACTION_START);
    }

    private void requestNeededPermissions() {
        List<String> need = new ArrayList<String>();
        String[] perms = {
                Manifest.permission.CALL_PHONE,
                Manifest.permission.SEND_SMS,
                Manifest.permission.ACCESS_FINE_LOCATION,
                Manifest.permission.ACCESS_COARSE_LOCATION,
                Manifest.permission.RECORD_AUDIO,
        };
        for (String p : perms) if (checkSelfPermission(p) != PackageManager.PERMISSION_GRANTED) need.add(p);
        if (Build.VERSION.SDK_INT >= 33
                && checkSelfPermission("android.permission.POST_NOTIFICATIONS") != PackageManager.PERMISSION_GRANTED)
            need.add("android.permission.POST_NOTIFICATIONS");
        if (!need.isEmpty()) requestPermissions(need.toArray(new String[0]), 1);
    }

    @Override
    public void onRequestPermissionsResult(int code, String[] perms, int[] results) {
        boolean denied = false;
        for (int r : results) if (r != PackageManager.PERMISSION_GRANTED) denied = true;
        if (denied) {
            new AlertDialog.Builder(this)
                    .setTitle("권한이 필요합니다")
                    .setMessage("전화 · 문자 · 위치 · 마이크 권한이 모두 있어야 비상 기능이 제대로 동작합니다. "
                            + "설정 › 애플리케이션 › 긴급구조요청 › 권한에서 허용해 주세요.")
                    .setPositiveButton("설정 열기", new DialogInterface.OnClickListener() {
                        @Override public void onClick(DialogInterface d, int w) {
                            startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                    Uri.fromParts("package", getPackageName(), null)));
                        }
                    })
                    .setNegativeButton("나중에", null).show();
        }
        if (SosService.monitoring) SosService.send(this, SosService.ACTION_START);
    }

    private void askIgnoreBattery() {
        PowerManager pm = (PowerManager) getSystemService(POWER_SERVICE);
        if (pm != null && pm.isIgnoringBatteryOptimizations(getPackageName())) {
            Toast.makeText(this, "이미 해제되어 있습니다", Toast.LENGTH_SHORT).show();
            return;
        }
        try {
            startActivity(new Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                    Uri.parse("package:" + getPackageName())));
        } catch (Exception e) {
            startActivity(new Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS));
        }
    }
}
