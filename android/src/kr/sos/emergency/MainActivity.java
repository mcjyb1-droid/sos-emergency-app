package kr.sos.emergency;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.media.MediaPlayer;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.PowerManager;
import android.provider.Settings;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.List;

public class MainActivity extends Activity implements SosService.Listener {
    private static final int RED = Color.parseColor("#D32F2F");
    private static final int DARK = Color.parseColor("#212121");

    private TextView statusView;
    private Button monitorBtn;
    private EditText phone1, phone2, phone3, message;
    private RadioGroup callTarget, sensitivity;
    private CheckBox sms112, testMode;
    private LinearLayout recList;
    private MediaPlayer player;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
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
        SosService.listener = null;
        stopPlayback();
    }

    @Override
    public void onStatus(String text) {
        refresh();
    }

    // ------------------------------------------------------------------ UI

    private int dp(int v) {
        return (int) (v * getResources().getDisplayMetrics().density + 0.5f);
    }

    private TextView label(LinearLayout parent, String text, int sizeSp, boolean bold) {
        TextView t = new TextView(this);
        t.setText(text);
        t.setTextSize(sizeSp);
        t.setTextColor(DARK);
        if (bold) t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setPadding(0, dp(14), 0, dp(4));
        parent.addView(t);
        return t;
    }

    private EditText phoneField(LinearLayout parent, String hint) {
        EditText e = new EditText(this);
        e.setHint(hint);
        e.setInputType(InputType.TYPE_CLASS_PHONE);
        e.setSingleLine(true);
        parent.addView(e);
        return e;
    }

    private Button button(LinearLayout parent, String text, int bg, int heightDp) {
        Button btn = new Button(this);
        btn.setText(text);
        btn.setTextColor(Color.WHITE);
        btn.setTextSize(18);
        btn.setTypeface(Typeface.DEFAULT_BOLD);
        btn.setAllCaps(false);
        GradientDrawable d = new GradientDrawable();
        d.setColor(bg);
        d.setCornerRadius(dp(14));
        btn.setBackground(d);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(heightDp));
        lp.topMargin = dp(10);
        parent.addView(btn, lp);
        return btn;
    }

    private void buildUi() {
        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(Color.parseColor("#FAFAFA"));
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(18), dp(18), dp(18), dp(40));
        scroll.addView(root);

        TextView title = label(root, "🚨 긴급구조요청", 26, true);
        title.setTextColor(RED);

        statusView = new TextView(this);
        statusView.setTextSize(15);
        statusView.setTextColor(DARK);
        statusView.setPadding(dp(12), dp(12), dp(12), dp(12));
        GradientDrawable sb = new GradientDrawable();
        sb.setColor(Color.parseColor("#FFEBEE"));
        sb.setCornerRadius(dp(10));
        statusView.setBackground(sb);
        root.addView(statusView);

        monitorBtn = button(root, "", Color.parseColor("#2E7D32"), 60);
        monitorBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { toggleMonitoring(); }
        });

        Button stopBtn = button(root, "■ 중지 · 녹음 저장", DARK, 72);
        stopBtn.setTextSize(22);
        stopBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                SosService.send(MainActivity.this, SosService.ACTION_STOP_ALARM);
            }
        });

        Button sosBtn = button(root, "지금 바로 비상 발동", RED, 60);
        sosBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                savePrefs();
                SosService.send(MainActivity.this, SosService.ACTION_TRIGGER);
            }
        });

        label(root, "보호자 휴대전화 번호 (문자 수신, 1번은 전화 수신)", 16, true);
        phone1 = phoneField(root, "1번 번호 예) 010-1234-5678");
        phone2 = phoneField(root, "2번 번호 (선택)");
        phone3 = phoneField(root, "3번 번호 (선택)");

        label(root, "비상 전화 받을 곳", 16, true);
        callTarget = new RadioGroup(this);
        RadioButton r0 = new RadioButton(this); r0.setId(1000); r0.setText("보호자 1번 번호 (자동 연결)");
        RadioButton r1 = new RadioButton(this); r1.setId(1001); r1.setText("112 (안드로이드 정책상 통화 버튼 한 번 눌러야 함)");
        callTarget.addView(r0); callTarget.addView(r1);
        root.addView(callTarget);

        sms112 = new CheckBox(this);
        sms112.setText("112에도 문자 신고 보내기");
        root.addView(sms112);

        label(root, "보낼 문자 내용", 16, true);
        message = new EditText(this);
        message.setHint(Prefs.DEFAULT_MESSAGE);
        root.addView(message);

        label(root, "흔들기 민감도", 16, true);
        sensitivity = new RadioGroup(this);
        sensitivity.setOrientation(LinearLayout.HORIZONTAL);
        String[] names = {"둔감", "보통", "민감"};
        for (int i = 0; i < 3; i++) {
            RadioButton r = new RadioButton(this);
            r.setId(2000 + i);
            r.setText(names[i]);
            sensitivity.addView(r);
        }
        root.addView(sensitivity);

        testMode = new CheckBox(this);
        testMode.setText("테스트 모드 (전화·문자는 실제로 보내지 않음)");
        root.addView(testMode);

        Button save = button(root, "설정 저장", Color.parseColor("#1565C0"), 52);
        save.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                savePrefs();
                Toast.makeText(MainActivity.this, "저장했습니다", Toast.LENGTH_SHORT).show();
            }
        });

        Button battery = button(root, "배터리 최적화 해제 (꺼짐 방지)", Color.parseColor("#616161"), 52);
        battery.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { askIgnoreBattery(); }
        });

        label(root, "저장된 녹음 (눌러서 재생/정지)", 16, true);
        recList = new LinearLayout(this);
        recList.setOrientation(LinearLayout.VERTICAL);
        root.addView(recList);

        TextView help = label(root,
                "사용법\n"
                        + "1) 번호를 입력하고 '설정 저장'\n"
                        + "2) '흔들기 감시 시작'을 누르면 화면을 꺼도 알림창에 감시 중으로 표시됩니다.\n"
                        + "3) 위급할 때 휴대전화를 2초 안에 4번 이상 세게 흔들면\n"
                        + "   · 지정 번호로 전화(스피커폰) · 문자+GPS 위치 · 최대 음량 사이렌 · 녹음이 동시에 시작됩니다.\n"
                        + "4) '중지 · 녹음 저장'(또는 알림창 버튼)을 누르면 사이렌이 멈추고 녹음이 '음악/긴급녹음' 폴더에 저장됩니다.\n"
                        + "※ 처음엔 테스트 모드로 시험해 보세요. 112 허위·장난 신고는 처벌 대상입니다.",
                14, false);
        help.setTextColor(Color.parseColor("#555555"));

        setContentView(scroll);
    }

    private void refresh() {
        boolean on = SosService.monitoring;
        monitorBtn.setText(on ? "흔들기 감시 끄기" : "흔들기 감시 시작");
        GradientDrawable d = new GradientDrawable();
        d.setColor(on ? Color.parseColor("#757575") : Color.parseColor("#2E7D32"));
        d.setCornerRadius(dp(14));
        monitorBtn.setBackground(d);
        String s = SosService.lastStatus;
        if (s == null || s.isEmpty()) s = on ? "흔들기 감시 중입니다." : "감시가 꺼져 있습니다. 아래 '흔들기 감시 시작'을 누르세요.";
        statusView.setText((SosService.alarmActive ? "🚨 " : "") + s);
        refreshRecordings();
    }

    private void refreshRecordings() {
        recList.removeAllViews();
        List<String[]> recs = Recorder.list(this);
        if (recs.isEmpty()) {
            TextView t = new TextView(this);
            t.setText("아직 녹음이 없습니다.");
            recList.addView(t);
            return;
        }
        int max = Math.min(recs.size(), 20);
        for (int i = 0; i < max; i++) {
            final String[] r = recs.get(i);
            TextView t = new TextView(this);
            t.setText("▶ " + r[0]);
            t.setTextSize(15);
            t.setTextColor(Color.parseColor("#1565C0"));
            t.setPadding(0, dp(8), 0, dp(8));
            t.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) { togglePlayback(Uri.parse(r[1])); }
            });
            recList.addView(t);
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

    // ------------------------------------------------------------ 설정

    private void loadPrefs() {
        SharedPreferences p = Prefs.get(this);
        phone1.setText(p.getString(Prefs.K_PHONE1, ""));
        phone2.setText(p.getString(Prefs.K_PHONE2, ""));
        phone3.setText(p.getString(Prefs.K_PHONE3, ""));
        message.setText(p.getString(Prefs.K_MESSAGE, Prefs.DEFAULT_MESSAGE));
        callTarget.check(p.getInt(Prefs.K_CALL_TARGET, 0) == 1 ? 1001 : 1000);
        sensitivity.check(2000 + p.getInt(Prefs.K_SENSITIVITY, 1));
        sms112.setChecked(p.getBoolean(Prefs.K_SMS_112, false));
        testMode.setChecked(p.getBoolean(Prefs.K_TEST_MODE, false));
    }

    private void savePrefs() {
        int sens = sensitivity.getCheckedRadioButtonId() - 2000;
        if (sens < 0 || sens > 2) sens = 1;
        Prefs.get(this).edit()
                .putString(Prefs.K_PHONE1, phone1.getText().toString().trim())
                .putString(Prefs.K_PHONE2, phone2.getText().toString().trim())
                .putString(Prefs.K_PHONE3, phone3.getText().toString().trim())
                .putString(Prefs.K_MESSAGE, message.getText().toString().trim())
                .putInt(Prefs.K_CALL_TARGET, callTarget.getCheckedRadioButtonId() == 1001 ? 1 : 0)
                .putInt(Prefs.K_SENSITIVITY, sens)
                .putBoolean(Prefs.K_SMS_112, sms112.isChecked())
                .putBoolean(Prefs.K_TEST_MODE, testMode.isChecked())
                .apply();
        if (SosService.monitoring) SosService.send(this, SosService.ACTION_START); // 민감도 반영
    }

    private void toggleMonitoring() {
        savePrefs();
        if (SosService.monitoring) {
            SosService.send(this, SosService.ACTION_STOP_MONITOR);
            return;
        }
        if (Prefs.contacts(this).isEmpty() && Prefs.get(this).getInt(Prefs.K_CALL_TARGET, 0) == 0) {
            new AlertDialog.Builder(this)
                    .setMessage("보호자 번호가 없습니다. 번호를 입력하거나 전화 받을 곳을 112로 선택하세요.")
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
                    .setMessage("전화·문자·위치·마이크 권한이 모두 있어야 비상 기능이 제대로 동작합니다. "
                            + "설정 > 애플리케이션 > 긴급구조요청 > 권한에서 허용해 주세요.")
                    .setPositiveButton("설정 열기", new android.content.DialogInterface.OnClickListener() {
                        @Override public void onClick(android.content.DialogInterface d, int w) {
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
