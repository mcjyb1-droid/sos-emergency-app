package kr.sos.emergency;

import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.media.MediaRecorder;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.os.ParcelFileDescriptor;
import android.provider.MediaStore;

import java.io.File;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * 주변 소리 녹음. Android 10 이상은 공용 '음악/긴급녹음' 폴더(MediaStore)에,
 * 그 이하는 앱 전용 폴더에 .m4a 로 저장합니다.
 */
public class Recorder {
    static final String FOLDER = "긴급녹음";

    private final Context ctx;
    private MediaRecorder rec;
    private ParcelFileDescriptor pfd;
    private Uri pendingUri;
    private File file;
    private String displayName;

    public Recorder(Context ctx) {
        this.ctx = ctx.getApplicationContext();
    }

    public boolean isRecording() {
        return rec != null;
    }

    public synchronized boolean start() {
        if (rec != null) return true;
        displayName = "긴급녹음_" + new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.KOREA)
                .format(new Date()) + ".m4a";
        try {
            MediaRecorder r = new MediaRecorder();
            r.setAudioSource(MediaRecorder.AudioSource.MIC);
            r.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4);
            r.setAudioEncoder(MediaRecorder.AudioEncoder.AAC);
            r.setAudioEncodingBitRate(96000);
            r.setAudioSamplingRate(44100);
            if (Build.VERSION.SDK_INT >= 29) {
                ContentValues v = new ContentValues();
                v.put(MediaStore.Audio.Media.DISPLAY_NAME, displayName);
                v.put(MediaStore.Audio.Media.MIME_TYPE, "audio/mp4");
                v.put(MediaStore.Audio.Media.RELATIVE_PATH, Environment.DIRECTORY_MUSIC + "/" + FOLDER);
                v.put(MediaStore.Audio.Media.IS_PENDING, 1);
                pendingUri = ctx.getContentResolver().insert(
                        MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY), v);
                if (pendingUri == null) throw new IllegalStateException("MediaStore insert failed");
                pfd = ctx.getContentResolver().openFileDescriptor(pendingUri, "w");
                r.setOutputFile(pfd.getFileDescriptor());
            } else {
                File dir = legacyDir(ctx);
                file = new File(dir, displayName);
                r.setOutputFile(file.getAbsolutePath());
            }
            r.prepare();
            r.start();
            rec = r;
            return true;
        } catch (Exception e) {
            cleanupFailed();
            return false;
        }
    }

    /** 녹음을 끝내고 저장. 저장된 위치 설명을 돌려줌 (실패 시 null). */
    public synchronized String stopAndSave() {
        if (rec == null) return null;
        boolean ok = true;
        try {
            rec.stop();
        } catch (Exception e) {
            ok = false; // 너무 짧은 녹음 등
        }
        rec.release();
        rec = null;
        try { if (pfd != null) pfd.close(); } catch (Exception ignored) {}
        pfd = null;
        if (pendingUri != null) {
            ContentResolver cr = ctx.getContentResolver();
            if (ok) {
                ContentValues v = new ContentValues();
                v.put(MediaStore.Audio.Media.IS_PENDING, 0);
                cr.update(pendingUri, v, null, null);
            } else {
                cr.delete(pendingUri, null, null);
            }
            pendingUri = null;
            return ok ? "음악/" + FOLDER + "/" + displayName : null;
        }
        if (file != null) {
            String path = file.getAbsolutePath();
            if (!ok) file.delete();
            file = null;
            return ok ? path : null;
        }
        return null;
    }

    private void cleanupFailed() {
        if (rec != null) { try { rec.release(); } catch (Exception ignored) {} }
        rec = null;
        try { if (pfd != null) pfd.close(); } catch (Exception ignored) {}
        pfd = null;
        if (pendingUri != null) {
            try { ctx.getContentResolver().delete(pendingUri, null, null); } catch (Exception ignored) {}
            pendingUri = null;
        }
    }

    static File legacyDir(Context c) {
        File dir = new File(c.getExternalFilesDir(Environment.DIRECTORY_MUSIC), FOLDER);
        dir.mkdirs();
        return dir;
    }

    /** 저장된 녹음 목록 (최신순): [이름, Uri 문자열] */
    static List<String[]> list(Context c) {
        List<String[]> out = new ArrayList<String[]>();
        if (Build.VERSION.SDK_INT >= 29) {
            Uri base = MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY);
            String[] proj = {MediaStore.Audio.Media._ID, MediaStore.Audio.Media.DISPLAY_NAME};
            Cursor cur = null;
            try {
                cur = c.getContentResolver().query(base, proj,
                        MediaStore.Audio.Media.RELATIVE_PATH + " LIKE ?",
                        new String[]{Environment.DIRECTORY_MUSIC + "/" + FOLDER + "%"},
                        MediaStore.Audio.Media.DATE_ADDED + " DESC");
                while (cur != null && cur.moveToNext()) {
                    long id = cur.getLong(0);
                    out.add(new String[]{cur.getString(1),
                            Uri.withAppendedPath(base, String.valueOf(id)).toString()});
                }
            } catch (Exception ignored) {
            } finally {
                if (cur != null) cur.close();
            }
        } else {
            File[] files = legacyDir(c).listFiles();
            if (files != null) {
                java.util.Arrays.sort(files, new java.util.Comparator<File>() {
                    @Override public int compare(File a, File b) {
                        return Long.compare(b.lastModified(), a.lastModified());
                    }
                });
                for (File f : files) out.add(new String[]{f.getName(), Uri.fromFile(f).toString()});
            }
        }
        return out;
    }
}
