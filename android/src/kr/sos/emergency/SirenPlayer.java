package kr.sos.emergency;

import android.content.Context;
import android.media.AudioAttributes;
import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioTrack;

/**
 * 경찰차 사이렌(웨일 + 옐프)을 실시간 합성해 알람 스트림으로 최대 음량 재생.
 * 음원 파일 없이 직접 생성하므로 저작권 문제가 없습니다.
 */
public class SirenPlayer {
    private static final int RATE = 44100;
    private final Context ctx;
    private volatile boolean running;
    private Thread thread;
    private AudioTrack track;

    public SirenPlayer(Context ctx) {
        this.ctx = ctx.getApplicationContext();
    }

    public boolean isRunning() {
        return running;
    }

    public synchronized void start() {
        if (running) return;
        running = true;
        maxVolume();
        thread = new Thread(new Runnable() {
            @Override public void run() { loop(); }
        }, "siren");
        thread.start();
    }

    public synchronized void stop() {
        running = false;
        if (thread != null) {
            try { thread.join(500); } catch (InterruptedException ignored) {}
            thread = null;
        }
    }

    void maxVolume() {
        AudioManager am = (AudioManager) ctx.getSystemService(Context.AUDIO_SERVICE);
        if (am == null) return;
        int[] streams = {AudioManager.STREAM_ALARM, AudioManager.STREAM_MUSIC};
        for (int s : streams) {
            try {
                am.setStreamVolume(s, am.getStreamMaxVolume(s), 0);
            } catch (Exception ignored) {
                // 방해금지 모드 등에서 거부될 수 있음
            }
        }
    }

    private void loop() {
        int minBuf = AudioTrack.getMinBufferSize(RATE, AudioFormat.CHANNEL_OUT_MONO,
                AudioFormat.ENCODING_PCM_16BIT);
        int bufSamples = Math.max(minBuf / 2, RATE / 10);
        try {
            track = new AudioTrack.Builder()
                    .setAudioAttributes(new AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_ALARM)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                            .build())
                    .setAudioFormat(new AudioFormat.Builder()
                            .setSampleRate(RATE)
                            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                            .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                            .build())
                    .setBufferSizeInBytes(bufSamples * 2 * 2)
                    .setTransferMode(AudioTrack.MODE_STREAM)
                    .build();
            track.setVolume(AudioTrack.getMaxVolume());
            track.play();
        } catch (Exception e) {
            running = false;
            return;
        }

        short[] buf = new short[bufSamples];
        double phase = 0;
        long n = 0;
        long lastVolumeCheck = System.currentTimeMillis();
        while (running) {
            for (int i = 0; i < buf.length; i++, n++) {
                double t = (double) n / RATE;
                // 8초 주기: 앞 5초는 웨일(느린 상승·하강), 뒤 3초는 옐프(빠른 반복)
                double cyc = t % 8.0;
                double f;
                if (cyc < 5.0) {
                    double p = cyc / 5.0;
                    f = 650 + 850 * Math.sin(Math.PI * p);
                } else {
                    double p = ((cyc - 5.0) % 0.25) / 0.25;
                    f = 750 + 750 * (p < 0.5 ? p * 2 : (1 - p) * 2);
                }
                phase += 2 * Math.PI * f / RATE;
                if (phase > 2 * Math.PI) phase -= 2 * Math.PI;
                // 사인파를 강하게 클리핑해 귀에 잘 들리는 거친 음색으로
                double s = Math.sin(phase) * 2.2 + 0.25 * Math.sin(3 * phase);
                if (s > 1) s = 1;
                if (s < -1) s = -1;
                buf[i] = (short) (s * 32000);
            }
            track.write(buf, 0, buf.length);
            long now = System.currentTimeMillis();
            if (now - lastVolumeCheck > 2000) { // 누군가 볼륨을 줄여도 다시 최대로
                maxVolume();
                lastVolumeCheck = now;
            }
        }
        try {
            track.stop();
        } catch (Exception ignored) {}
        track.release();
        track = null;
    }
}
