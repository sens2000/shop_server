package com.sens.lush.util;

import static com.sens.lush.util.PosConf.*;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import org.apache.commons.logging.Log;
import org.apache.commons.logging.LogFactory;

/**
 * AI (Claude API) 호출 (2026-12-13) : 매출 브리핑 · 문자 문구 초안
 *   설정 (sens-pos.properties 또는 C:/sens-pos/server.properties · /etc/sens-pos/server.properties)
 *     ai.claude.key    Anthropic API 키 (없으면 AI 기능을 쓰지 않음)
 *     ai.claude.model  모델 (기본 claude-haiku-5-5 : 빠르고 쌈)
 *     ai.claude.url    기본 https://api.anthropic.com/v1/messages
 *     ai.day_limit     아이디 하나가 하루에 부를 수 있는 횟수 (기본 100)
 *   숫자는 서버가 계산해서 넘기고, AI 는 문장만 씀 (숫자를 지어내지 않게)
 */
public final class PosAi {
    private static final Log log = LogFactory.getLog(PosAi.class);
    private PosAi() { }

    public static final class AiErr extends RuntimeException {
        public AiErr(String m) { super(m); }
    }

    public static boolean on() { return !get("ai.claude.key", "").isEmpty(); }

    // ------------------------------------------------------------ AI 사용 매장 (본사 환경설정 : pos_shop.ai_yn = Y)  2026-12-13
    private static volatile boolean aiColOk = false;
    /** pos_shop.ai_yn 칸 (없으면 만듦, 기본 N = 안 씀) */
    public static void aiCol(org.springframework.jdbc.core.JdbcTemplate jdbc) {
        if (aiColOk) return;
        try {
            Integer n = jdbc.queryForObject("SELECT COUNT(*) FROM information_schema.COLUMNS WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'pos_shop' AND COLUMN_NAME = 'ai_yn'", Integer.class);
            if (n == null || n == 0) jdbc.execute("ALTER TABLE pos_shop ADD COLUMN ai_yn CHAR(1) NOT NULL DEFAULT 'N' COMMENT 'AI 기능 (브리핑 · 이상 감지 · 문구) 사용'");
            aiColOk = true;
        } catch (RuntimeException e) {
            log.warn("pos_shop.ai_yn 칸을 만들지 못함 : " + e);
        }
    }

    /** 주어진 매장 중 AI 를 쓰는 매장만 (순서 그대로) */
    public static List<String> aiShops(org.springframework.jdbc.core.JdbcTemplate jdbc, List<String> shops) {
        List<String> out = new ArrayList<>();
        if (shops == null || shops.isEmpty()) return out;
        aiCol(jdbc);
        Set<String> on = new HashSet<>();
        try {
            on.addAll(jdbc.queryForList("SELECT shop_no FROM pos_shop WHERE ai_yn = 'Y'", String.class));
        } catch (RuntimeException e) {
            return out;
        }
        for (String s : shops) if (on.contains(s)) out.add(s);
        return out;
    }

    // ------------------------------------------------------------ 하루 횟수 (아이디별, 서버 메모리)
    private static final Map<String, int[]> USE = new ConcurrentHashMap<>();
    private static volatile String useDay = "";
    private static void count(String who) {
        String d = LocalDate.now(KST).toString();
        if (!d.equals(useDay)) { USE.clear(); useDay = d; }
        int lim;
        try { lim = Integer.parseInt(get("ai.day_limit", "100")); } catch (NumberFormatException e) { lim = 100; }
        int[] c = USE.computeIfAbsent(who == null ? "-" : who, k -> new int[1]);
        synchronized (c) {
            if (c[0] >= lim) throw new AiErr("오늘 AI 사용 횟수 (" + lim + "번) 를 다 썼습니다. 내일 다시 해 주세요.");
            c[0]++;
        }
    }

    // ------------------------------------------------------------ 같은 질문은 잠시 저장 (같은 자료로 다시 부르면 돈이 들지 않게)
    private static final Map<String, Object[]> CACHE = new ConcurrentHashMap<>();
    private static final long CACHE_MS = 30L * 60 * 1000;

    /** key 로 저장된 답 (30분 안) 이 있으면 그것, 없으면 AI 를 부름.  key 에 무엇을 넣을지는 부르는 쪽이 정함 */
    public static String askCached(String who, String key, String system, String user, int maxTokens) {
        String k = key;
        Object[] c = CACHE.get(k);
        if (c != null && System.currentTimeMillis() - (Long) c[0] < CACHE_MS) return (String) c[1];
        String a = ask(who, system, user, maxTokens);
        if (CACHE.size() > 2000) CACHE.clear();
        CACHE.put(k, new Object[]{System.currentTimeMillis(), a});
        return a;
    }

    /** AI 에 묻고 글을 받음.  설정이 없거나 실패하면 AiErr (화면에 보여 줄 말) */
    public static String ask(String who, String system, String user, int maxTokens) {
        String key = get("ai.claude.key", "");
        if (key.isEmpty()) throw new AiErr("본사 서버에 AI 설정 (ai.claude.key) 이 없습니다.");
        count(who);
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("model", get("ai.claude.model", "claude-haiku-5-5"));
        // 모델에 따라 글을 쓰기 전에 생각 (thinking) 에 토큰을 먼저 쓰는 경우가 있어 넉넉히 (ai.max_tokens, 기본 2000 이상)
        int mt;
        try { mt = Integer.parseInt(get("ai.max_tokens", "2000")); } catch (NumberFormatException e) { mt = 2000; }
        body.put("max_tokens", Math.max(maxTokens, mt));
        body.put("system", system);
        body.put("messages", Collections.singletonList(PosJson.map("role", "user", "content", user)));
        HttpURLConnection c = null;
        try {
            c = (HttpURLConnection) new URL(get("ai.claude.url", "https://api.anthropic.com/v1/messages")).openConnection();
            c.setRequestMethod("POST");
            c.setConnectTimeout(5000);
            c.setReadTimeout(40000);
            c.setDoOutput(true);
            c.setRequestProperty("content-type", "application/json");
            c.setRequestProperty("x-api-key", key);
            c.setRequestProperty("anthropic-version", "2023-06-01");
            try (OutputStream o = c.getOutputStream()) { o.write(PosJson.str(body).getBytes(StandardCharsets.UTF_8)); }
            int st = c.getResponseCode();
            String txt = read(st >= 400 ? c.getErrorStream() : c.getInputStream());
            if (st >= 400) {
                log.warn("AI 호출 실패 " + st + " : " + (txt.length() > 500 ? txt.substring(0, 500) : txt));
                throw new AiErr(st == 401 ? "AI 키 (ai.claude.key) 가 맞지 않습니다." : st == 429 || st == 529 ? "AI 가 바쁩니다. 잠시 뒤 다시 해 주세요." : "AI 를 부르지 못했습니다 (" + st + ").");
            }
            Map<String, Object> j = PosJson.obj(txt);
            Object ct = j == null ? null : j.get("content");
            StringBuilder b = new StringBuilder();
            if (ct instanceof List) for (Object x : (List<?>) ct)
                if (x instanceof Map && "text".equals(((Map<?, ?>) x).get("type"))) b.append(((Map<?, ?>) x).get("text"));
            if (b.length() == 0) {
                // 원인 확인용 : 받은 내용 종류 · 멈춘 이유 (stop_reason) 를 톰캣 로그에
                StringBuilder ty = new StringBuilder();
                if (ct instanceof List) for (Object x : (List<?>) ct) if (x instanceof Map) ty.append(((Map<?, ?>) x).get("type")).append(' ');
                String sr = j == null ? "" : String.valueOf(j.get("stop_reason"));
                log.warn("AI 답에 글 없음 : stop_reason=" + sr + ", content=[" + ty.toString().trim() + "], model=" + (j == null ? "" : j.get("model")) +
                        ", 받은 글 앞부분=" + (txt.length() > 600 ? txt.substring(0, 600) : txt));
                if ("max_tokens".equals(sr)) throw new AiErr("AI 답이 길이 제한에 걸렸습니다. 관리자에게 알려 주세요 (ai.max_tokens 늘리기).");
                if ("refusal".equals(sr)) throw new AiErr("AI 가 이 요청에 답하지 않았습니다. 내용을 바꿔 다시 해 주세요.");
                throw new AiErr("AI 답이 비어 있습니다 (" + sr + "). 다시 해 주세요.");
            }
            return b.toString().trim();
        } catch (AiErr e) {
            throw e;
        } catch (Exception e) {
            log.warn("AI 호출 오류 : " + e);
            throw new AiErr("AI 서버에 연결하지 못했습니다. 잠시 뒤 다시 해 주세요.");
        } finally {
            if (c != null) c.disconnect();
        }
    }

    private static String read(InputStream in) throws java.io.IOException {
        if (in == null) return "";
        try (InputStream i = in) {
            ByteArrayOutputStream o = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = i.read(buf)) > 0) o.write(buf, 0, n);
            return new String(o.toByteArray(), StandardCharsets.UTF_8);
        }
    }

    /** 답 안의 JSON 배열만 꺼냄 (앞뒤 설명 · ```json 따위 무시).  못 읽으면 null */
    public static List<?> jsonArray(String a) {
        if (a == null) return null;
        int s = a.indexOf('['), e = a.lastIndexOf(']');
        if (s < 0 || e <= s) return null;
        try {
            Object o = PosJson.parse(a.substring(s, e + 1));
            return o instanceof List ? (List<?>) o : null;
        } catch (Exception ex) {
            return null;
        }
    }
}
