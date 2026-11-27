package com.sens.lush.util;

import java.io.*;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Map;
import java.util.Properties;
import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;

/**
 * 설정 + 공통 도우미.
 * 설정 (UTF-8) : WAR 안 sens-pos.properties (src/main/resources) 를 읽고, WAR 밖 파일이 있으면 그 값으로 덮어씀
 *   /etc/sens-pos/server.properties → C:/sens-pos/server.properties → 환경변수 SENS_POS_CONF 의 경로 (뒤의 것이 이김)
 *   운영 서버는 WAR 밖 파일에 DB 비밀번호 · 관리자 비밀번호를 두면 WAR 를 바꿔도 유지됩니다.
 */
public final class PosConf {
    public static final ZoneId KST = ZoneId.of("Asia/Seoul");
    private static Properties p;

    private PosConf() { }

    private static synchronized Properties props() {
        if (p != null) return p;
        Properties x = new Properties();
        // 1) WAR 안 기본값  2) WAR 밖 파일이 있으면 그 값으로 덮어씀 (root-context.xml 의 DB 설정도 같은 순서)
        try (InputStream in = PosConf.class.getResourceAsStream("/sens-pos.properties")) {
            if (in != null) x.load(new InputStreamReader(in, StandardCharsets.UTF_8));
        } catch (IOException e) {
            throw new IllegalStateException("sens-pos.properties 를 읽을 수 없습니다", e);
        }
        String[] files = {"/etc/sens-pos/server.properties", "C:/sens-pos/server.properties", System.getenv("SENS_POS_CONF")};
        for (String f : files) {
            if (f == null || f.isEmpty() || !new File(f).isFile()) continue;
            try (Reader r = new InputStreamReader(new FileInputStream(f), StandardCharsets.UTF_8)) {
                x.load(r);
            } catch (IOException e) {
                throw new IllegalStateException("설정 파일을 읽을 수 없습니다 : " + f, e);
            }
        }
        p = x;
        return p;
    }

    public static String get(String k, String d) { String v = props().getProperty(k); return v == null ? d : v.trim(); }

    public static String now() { return LocalDateTime.now(KST).format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")); }

    public static String md5(String s) { return hash("MD5", s); }

    public static String sha256(String s) { return hash("SHA-256", s); }

    private static String hash(String alg, String s) {
        try {
            byte[] h = MessageDigest.getInstance(alg).digest(s.getBytes(StandardCharsets.UTF_8));
            StringBuilder b = new StringBuilder();
            for (byte x : h) b.append(String.format("%02x", x));
            return b.toString();
        } catch (Exception e) { throw new IllegalStateException(e); }
    }

    /** 매장 인증키 : 숫자 6자리 (000000 ~ 999999) */
    public static String newPin6() {
        return String.format("%06d", new SecureRandom().nextInt(1000000));
    }

    /** 인증키 틀림 막기 : 같은 매장번호로 10분 안에 10번 틀리면 10분 동안 막음 (숫자 6자리 맞히기 방지) */
    public static final class AuthGuard {
        static final int MAX_FAIL = 10;
        static final long WINDOW_MS = 10 * 60 * 1000L;
        static final java.util.concurrent.ConcurrentHashMap<String, long[]> FAILS = new java.util.concurrent.ConcurrentHashMap<>();

        /** 막혀 있으면 남은 분, 아니면 0 */
        public static int blockedMinutes(String who) {
            long[] f = FAILS.get(who);
            if (f == null) return 0;
            long now = System.currentTimeMillis();
            synchronized (f) {
                if (now - f[1] > WINDOW_MS) { FAILS.remove(who); return 0; }
                if (f[0] < MAX_FAIL) return 0;
                return (int) Math.max(1, (WINDOW_MS - (now - f[1])) / 60000 + 1);
            }
        }

        public static void fail(String who) {
            long now = System.currentTimeMillis();
            long[] f = FAILS.computeIfAbsent(who, k -> new long[] { 0, now });
            synchronized (f) {
                if (now - f[1] > WINDOW_MS) { f[0] = 0; f[1] = now; }
                f[0]++;
                if (f[0] >= MAX_FAIL) f[1] = now;    // 막힌 때부터 10분
            }
            if (FAILS.size() > 10000) FAILS.clear();  // 비정상적으로 많으면 비움
        }

        public static void ok(String who) { FAILS.remove(who); }
    }

    /** 문자열 비교 (시간 차이로 키를 알아내지 못하게) */
    public static boolean same(String a, String b) {
        if (a == null || b == null) return false;
        return MessageDigest.isEqual(a.trim().getBytes(StandardCharsets.UTF_8), b.trim().getBytes(StandardCharsets.UTF_8));
    }

    public static String newKey() {
        byte[] b = new byte[16];
        new SecureRandom().nextBytes(b);
        StringBuilder s = new StringBuilder();
        for (byte x : b) s.append(String.format("%02x", x));
        return s.toString();
    }

    // ------------------------------------------------------------ 요청 · 응답
    /** 요청 본문 (UTF-8), 최대 max 바이트 */
    public static String body(HttpServletRequest req, int max) throws IOException {
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        try (InputStream in = req.getInputStream()) {
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) {
                b.write(buf, 0, n);
                if (b.size() > max) throw new IOException("요청이 너무 큽니다");
            }
        }
        return new String(b.toByteArray(), StandardCharsets.UTF_8);
    }

    /** JSON 응답 (UTF-8).  Spring 메시지 변환기를 거치지 않고 바로 씀 (한글 깨짐 방지) */
    public static void json(HttpServletResponse res, int code, Object body) throws IOException {
        byte[] b = (body instanceof String ? (String) body : PosJson.str(body)).getBytes(StandardCharsets.UTF_8);
        res.setStatus(code);
        res.setContentType("application/json; charset=utf-8");
        res.setHeader("Cache-Control", "no-store");
        res.setContentLength(b.length);
        res.getOutputStream().write(b);
    }

    // ------------------------------------------------------------ 값 꺼내기 (JSON 맵)
    public static String nz(String s) { return s == null ? "" : s; }

    public static String s(Map<String, Object> m, String k) {
        Object v = m.get(k);
        if (v == null) return "";
        return (v instanceof BigDecimal ? ((BigDecimal) v).toPlainString() : String.valueOf(v)).trim();
    }

    /** 빈 값은 NULL */
    public static String n(Map<String, Object> m, String k) { String v = s(m, k); return v.isEmpty() ? null : v; }

    public static BigDecimal d(Map<String, Object> m, String k) {
        BigDecimal v = dn(m, k);
        return v == null ? BigDecimal.ZERO : v;
    }

    public static BigDecimal dn(Map<String, Object> m, String k) {
        String t = s(m, k);
        if (t.isEmpty()) return null;
        try { return new BigDecimal(t); } catch (NumberFormatException e) { return null; }
    }

    public static int num(String s, int d) { try { return Integer.parseInt(s.trim()); } catch (Exception e) { return d; } }

    public static String cut(String s, int n) { return s == null ? null : s.length() > n ? s.substring(0, n) : s; }

    /** 구분 문자 · 줄바꿈 제거한 한 칸 값 */
    public static String clean(String v) {
        if (v == null) return "";
        StringBuilder b = new StringBuilder();
        for (char ch : v.toCharArray()) if (ch >= 0x20) b.append(ch);
        return b.toString().trim();
    }
}
