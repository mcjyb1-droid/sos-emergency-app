package kr.sos.emergency;

import android.Manifest;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ServiceInfo;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.location.Location;
import android.location.LocationListener;
import android.location.LocationManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.telecom.TelecomManager;
import android.telephony.SmsManager;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * 흔들기 감시 + 비상 발동(전화, 문자+GPS, 사이렌, 녹음)을 담당하는 포그라운드 서비스.
 */
public class SosService extends Service implements SensorEventListener {
    static final String ACTION_START = "kr.sos.emergency.START";
    static final String ACTION_STOP_MONITOR = "kr.sos.emergency.STOP_MONITOR";
    static final String ACTION_TRIGGER = "kr.sos.emergency.TRIGGER";
    static final String ACTION_STOP_ALARM = "kr.sos.emergency.STOP_ALARM";

    private static final String CH_MONITOR = "monitor";
    private static final String CH_ALARM = "alarm";
    private static final int NOTI_ID = 112;

    /** 화면(Activity)에 상태를 알려주기 위한 간단한 리스너 */
    interface Listener { void onStatus(String text); }

    static volatile Listener listener;
    static volatile boolean monitoring;
    static volatile boolean alarmActive;
    static volatile String lastStatus = "";

    private final Handler main = new Handler(Looper.getMainLooper());
    private SensorManager sensors;
    private PowerManager.WakeLock wakeLock;
    private SirenPlayer siren;
    private Recorder recorder;
    private LocationManager lm;
    private LocationListener locListener;
    private boolean followUpSent;

    // 흔들기 판정
    private final long[] peaks = new long[8];
    private int peakCount;
    private long lastPeak;
    private static final int PEAKS_NEEDED = 4;       // 2초 안에 강한 흔들림 4회
    private static final long WINDOW_MS = 2000;
    private float threshold = 2.7f;

    static void send(Context c, String action) {
        Intent i = new Intent(c, SosService.class).setAction(action);
        if (Build.VERSION.SDK_INT >= 26) c.startForegroundService(i); else c.startService(i);
    }

    @Override public IBinder onBind(Intent intent) { return null; }

    @Override
    public void onCreate() {
        super.onCreate();
        sensors = (SensorManager) getSystemService(SENSOR_SERVICE);
        siren = new SirenPlayer(this);
        recorder = new Recorder(this);
        lm = (LocationManager) getSystemService(LOCATION_SERVICE);
        createChannels();
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        String action = intent != null ? intent.getAction() : ACTION_START;
        if (action == null) action = ACTION_START;
        goForeground();

        if (ACTION_STOP_MONITOR.equals(action)) {
            stopAlarm();
            stopMonitoring();
            Prefs.get(this).edit().putBoolean(Prefs.K_MONITORING, false).apply();
            stopForeground(true);
            stopSelf();
            return START_NOT_STICKY;
        } else if (ACTION_TRIGGER.equals(action)) {
            startMonitoring();
            trigger();
        } else if (ACTION_STOP_ALARM.equals(action)) {
            stopAlarm();
        } else {
            startMonitoring();
        }
        return START_STICKY;
    }

    @Override
    public void onDestroy() {
        stopAlarm();
        stopMonitoring();
        super.onDestroy();
    }

    // ---------------------------------------------------------------- 감시

    private void startMonitoring() {
        threshold = Prefs.threshold(this);
        if (monitoring) return;
        Sensor acc = sensors != null ? sensors.getDefaultSensor(Sensor.TYPE_ACCELEROMETER) : null;
        if (acc == null) {
            status("가속도 센서가 없어 흔들기 감지를 할 수 없습니다.");
            return;
        }
        sensors.registerListener(this, acc, SensorManager.SENSOR_DELAY_GAME);
        PowerManager pm = (PowerManager) getSystemService(POWER_SERVICE);
        if (wakeLock == null && pm != null) {
            // 화면이 꺼져도 센서가 계속 동작하도록 CPU 유지
            wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "sos:monitor");
            wakeLock.setReferenceCounted(false);
            wakeLock.acquire();
        }
        monitoring = true;
        Prefs.get(this).edit().putBoolean(Prefs.K_MONITORING, true).apply();
        status("흔들기 감시 중입니다. 위급할 때 휴대전화를 세게 여러 번 흔드세요.");
        updateNotification();
    }

    private void stopMonitoring() {
        if (sensors != null) sensors.unregisterListener(this);
        if (wakeLock != null && wakeLock.isHeld()) wakeLock.release();
        wakeLock = null;
        monitoring = false;
        status("감시가 꺼져 있습니다.");
    }

    @Override
    public void onSensorChanged(SensorEvent e) {
        float gx = e.values[0] / SensorManager.GRAVITY_EARTH;
        float gy = e.values[1] / SensorManager.GRAVITY_EARTH;
        float gz = e.values[2] / SensorManager.GRAVITY_EARTH;
        double g = Math.sqrt(gx * gx + gy * gy + gz * gz);
        if (g < threshold) return;
        long now = System.currentTimeMillis();
        if (now - lastPeak < 120) return; // 같은 흔들림의 연속 샘플 무시
        lastPeak = now;
        // 창 밖의 오래된 피크 제거
        int kept = 0;
        for (int i = 0; i < peakCount; i++) {
            if (now - peaks[i] <= WINDOW_MS) peaks[kept++] = peaks[i];
        }
        peakCount = kept;
        if (peakCount < peaks.length) peaks[peakCount++] = now;
        if (peakCount >= PEAKS_NEEDED && !alarmActive) {
            peakCount = 0;
            trigger();
        }
    }

    @Override public void onAccuracyChanged(Sensor sensor, int accuracy) {}

    // ---------------------------------------------------------------- 비상 발동

    private void trigger() {
        if (alarmActive) return;
        alarmActive = true;
        followUpSent = false;
        boolean test = Prefs.get(this).getBoolean(Prefs.K_TEST_MODE, false);
        vibrate();

        // 1) 사이렌 최대 음량
        siren.start();

        // 2) 녹음 시작
        boolean recOk = has(Manifest.permission.RECORD_AUDIO) && recorder.start();

        // 3) 문자 + GPS
        sendSmsWithLocation(test);

        // 4) 전화 걸기
        String callInfo = placeCall(test);

        status("비상 발동! " + callInfo + (recOk ? " · 녹음 중" : " · 녹음 실패(권한 확인)")
                + "\n[중지·녹음 저장] 버튼을 누르면 사이렌이 멈추고 녹음이 저장됩니다.");
        updateNotification();
    }

    private void stopAlarm() {
        boolean wasActive = alarmActive;
        siren.stop();
        String saved = recorder.stopAndSave();
        if (lm != null && locListener != null) {
            try { lm.removeUpdates(locListener); } catch (Exception ignored) {}
        }
        locListener = null;
        alarmActive = false;
        if (wasActive || saved != null) {
            status(saved != null ? "녹음이 저장되었습니다: " + saved
                    : "사이렌을 멈췄습니다." + (monitoring ? " 감시는 계속됩니다." : ""));
        }
        updateNotification();
    }

    private String placeCall(boolean test) {
        String number = Prefs.callNumber(this);
        if (test) return "[테스트] " + number + " 로 전화 걸기 생략";
        if (!has(Manifest.permission.CALL_PHONE)) return "전화 권한이 없어 전화를 못 걸었습니다";
        try {
            TelecomManager tm = (TelecomManager) getSystemService(TELECOM_SERVICE);
            Bundle extras = new Bundle();
            // 상대방(보호자/경찰)이 주변 상황과 사이렌을 들을 수 있도록 스피커폰으로
            extras.putBoolean(TelecomManager.EXTRA_START_CALL_WITH_SPEAKERPHONE, true);
            tm.placeCall(Uri.fromParts("tel", number, null), extras);
            return number + " 로 전화 연결 중";
        } catch (Exception e) {
            try {
                Intent i = new Intent(Intent.ACTION_CALL, Uri.parse("tel:" + number));
                i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                startActivity(i);
                return number + " 로 전화 연결 중";
            } catch (Exception e2) {
                return "전화 연결 실패";
            }
        }
    }

    private void sendSmsWithLocation(final boolean test) {
        final List<String> numbers = Prefs.smsNumbers(this);
        if (numbers.isEmpty()) return;
        Location last = bestLastKnown();
        String body = Prefs.message(this) + "\n" + describe(last, false);
        sendSms(numbers, body, test);

        // 정확한 현재 위치를 받으면 한 번 더 보냄 (최대 60초 대기)
        if (lm == null || !has(Manifest.permission.ACCESS_FINE_LOCATION)) return;
        locListener = new LocationListener() {
            @Override public void onLocationChanged(Location loc) {
                if (followUpSent || loc == null) return;
                if (loc.hasAccuracy() && loc.getAccuracy() > 100 && !LocationManager.GPS_PROVIDER.equals(loc.getProvider()))
                    return; // 네트워크 위치가 너무 부정확하면 GPS 를 조금 더 기다림
                followUpSent = true;
                sendSms(numbers, Prefs.message(SosService.this) + "\n" + describe(loc, true), test);
                try { lm.removeUpdates(this); } catch (Exception ignored) {}
            }
            @Override public void onStatusChanged(String p, int s, Bundle b) {}
            @Override public void onProviderEnabled(String p) {}
            @Override public void onProviderDisabled(String p) {}
        };
        try {
            if (lm.isProviderEnabled(LocationManager.GPS_PROVIDER))
                lm.requestLocationUpdates(LocationManager.GPS_PROVIDER, 1000, 0, locListener, Looper.getMainLooper());
            if (lm.isProviderEnabled(LocationManager.NETWORK_PROVIDER))
                lm.requestLocationUpdates(LocationManager.NETWORK_PROVIDER, 1000, 0, locListener, Looper.getMainLooper());
        } catch (SecurityException ignored) {}
        main.postDelayed(new Runnable() {
            @Override public void run() {
                if (lm != null && locListener != null) {
                    try { lm.removeUpdates(locListener); } catch (Exception ignored) {}
                }
            }
        }, 60000);
    }

    private Location bestLastKnown() {
        if (lm == null) return null;
        if (!has(Manifest.permission.ACCESS_FINE_LOCATION) && !has(Manifest.permission.ACCESS_COARSE_LOCATION))
            return null;
        Location best = null;
        try {
            for (String p : lm.getProviders(true)) {
                Location l = lm.getLastKnownLocation(p);
                if (l == null) continue;
                if (best == null || l.getTime() > best.getTime()) best = l;
            }
        } catch (SecurityException ignored) {}
        return best;
    }

    private String describe(Location l, boolean fresh) {
        if (l == null) return "위치: 확인 중(위치 권한·GPS 확인 필요)";
        String time = new SimpleDateFormat("HH:mm", Locale.KOREA).format(new Date(l.getTime()));
        String acc = l.hasAccuracy() ? " 오차 약 " + Math.round(l.getAccuracy()) + "m" : "";
        return (fresh ? "현재 위치(갱신) " : "위치 ") + "(" + time + acc + ")\n"
                + "https://maps.google.com/?q=" + String.format(Locale.US, "%.6f,%.6f",
                l.getLatitude(), l.getLongitude());
    }

    private void sendSms(List<String> numbers, String body, boolean test) {
        if (test) {
            status("[테스트] 문자 생략: " + numbers + "\n" + body);
            return;
        }
        if (!has(Manifest.permission.SEND_SMS)) {
            status("문자 권한이 없어 문자를 보내지 못했습니다.");
            return;
        }
        SmsManager sms;
        if (Build.VERSION.SDK_INT >= 31) sms = getSystemService(SmsManager.class);
        else sms = SmsManager.getDefault();
        if (sms == null) sms = SmsManager.getDefault();
        for (String n : numbers) {
            try {
                ArrayList<String> parts = sms.divideMessage(body);
                sms.sendMultipartTextMessage(n, null, parts, null, null);
            } catch (Exception ignored) {}
        }
    }

    // ---------------------------------------------------------------- 알림·기타

    private boolean has(String perm) {
        return checkSelfPermission(perm) == PackageManager.PERMISSION_GRANTED;
    }

    private void vibrate() {
        try {
            Vibrator v = (Vibrator) getSystemService(VIBRATOR_SERVICE);
            if (v != null) v.vibrate(VibrationEffect.createWaveform(new long[]{0, 400, 150, 400}, -1));
        } catch (Exception ignored) {}
    }

    private void status(String s) {
        lastStatus = s;
        final Listener l = listener;
        if (l != null) {
            final String text = s;
            main.post(new Runnable() { @Override public void run() { l.onStatus(text); } });
        }
    }

    private void createChannels() {
        NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        NotificationChannel c1 = new NotificationChannel(CH_MONITOR, "흔들기 감시", NotificationManager.IMPORTANCE_LOW);
        NotificationChannel c2 = new NotificationChannel(CH_ALARM, "비상 발동", NotificationManager.IMPORTANCE_HIGH);
        c2.setSound(null, null);
        nm.createNotificationChannel(c1);
        nm.createNotificationChannel(c2);
    }

    private Notification buildNotification() {
        PendingIntent open = PendingIntent.getActivity(this, 0,
                new Intent(this, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        Notification.Builder b = new Notification.Builder(this, alarmActive ? CH_ALARM : CH_MONITOR)
                .setSmallIcon(R.drawable.ic_stat)
                .setContentIntent(open)
                .setOngoing(true);
        if (alarmActive) {
            PendingIntent stop = PendingIntent.getService(this, 1,
                    new Intent(this, SosService.class).setAction(ACTION_STOP_ALARM),
                    PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
            b.setContentTitle("비상 발동 중")
                    .setContentText("사이렌·녹음 중입니다. 중지하면 녹음이 저장됩니다.")
                    .setCategory(Notification.CATEGORY_ALARM)
                    .addAction(new Notification.Action.Builder(null, "중지·녹음 저장", stop).build());
        } else {
            PendingIntent off = PendingIntent.getService(this, 2,
                    new Intent(this, SosService.class).setAction(ACTION_STOP_MONITOR),
                    PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
            b.setContentTitle("긴급구조요청 감시 중")
                    .setContentText("휴대전화를 세게 여러 번 흔들면 비상 연락이 발동됩니다.")
                    .addAction(new Notification.Action.Builder(null, "감시 끄기", off).build());
        }
        return b.build();
    }

    private void goForeground() {
        Notification n = buildNotification();
        if (Build.VERSION.SDK_INT >= 29) {
            int type = 0;
            if (has(Manifest.permission.ACCESS_FINE_LOCATION) || has(Manifest.permission.ACCESS_COARSE_LOCATION))
                type |= ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION;
            if (has(Manifest.permission.RECORD_AUDIO))
                type |= ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE;
            try {
                startForeground(NOTI_ID, n, type);
                return;
            } catch (Exception ignored) {}
        }
        startForeground(NOTI_ID, n);
    }

    private void updateNotification() {
        NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        nm.notify(NOTI_ID, buildNotification());
    }
}
