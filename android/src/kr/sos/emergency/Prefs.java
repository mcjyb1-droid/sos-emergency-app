package kr.sos.emergency;

import android.content.Context;
import android.content.SharedPreferences;

import java.util.ArrayList;
import java.util.List;

/** 설정 값 저장소 */
public final class Prefs {
    static final String NAME = "sos_prefs";
    static final String K_PHONE1 = "phone1";
    static final String K_PHONE2 = "phone2";
    static final String K_PHONE3 = "phone3";
    static final String K_CALL_TARGET = "call_target";     // 0 = 보호자1, 1 = 112
    static final String K_SMS_112 = "sms_112";             // 112 에도 문자 전송
    static final String K_SENSITIVITY = "sensitivity";     // 0 = 둔감, 1 = 보통, 2 = 민감
    static final String K_TEST_MODE = "test_mode";         // 전화/문자 실제 발송 안 함
    static final String K_MONITORING = "monitoring";
    static final String K_MESSAGE = "message";

    static final String DEFAULT_MESSAGE = "위급함, 구해주세요!";

    private Prefs() {}

    static SharedPreferences get(Context c) {
        return c.getSharedPreferences(NAME, Context.MODE_PRIVATE);
    }

    static String clean(String n) {
        if (n == null) return "";
        return n.replaceAll("[^0-9+]", "");
    }

    /** 등록된 보호자 번호 목록 (빈 값 제외) */
    static List<String> contacts(Context c) {
        SharedPreferences p = get(c);
        List<String> out = new ArrayList<String>();
        String[] keys = {K_PHONE1, K_PHONE2, K_PHONE3};
        for (String k : keys) {
            String v = clean(p.getString(k, ""));
            if (v.length() >= 3 && !out.contains(v)) out.add(v);
        }
        return out;
    }

    /** 전화를 걸 번호 */
    static String callNumber(Context c) {
        if (get(c).getInt(K_CALL_TARGET, 0) == 1) return "112";
        List<String> list = contacts(c);
        return list.isEmpty() ? "112" : list.get(0);
    }

    /** 문자를 받을 번호 목록 */
    static List<String> smsNumbers(Context c) {
        List<String> list = contacts(c);
        if (get(c).getBoolean(K_SMS_112, false) && !list.contains("112")) list.add("112");
        return list;
    }

    static String message(Context c) {
        String m = get(c).getString(K_MESSAGE, DEFAULT_MESSAGE);
        return (m == null || m.trim().isEmpty()) ? DEFAULT_MESSAGE : m.trim();
    }

    /** 흔들림 판정 기준 (중력가속도 배수) */
    static float threshold(Context c) {
        switch (get(c).getInt(K_SENSITIVITY, 1)) {
            case 0: return 3.3f;
            case 2: return 2.2f;
            default: return 2.7f;
        }
    }
}
