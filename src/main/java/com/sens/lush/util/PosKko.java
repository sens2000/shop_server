package com.sens.lush.util;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;

import static com.sens.lush.util.PosConf.*;

/**
 * POS 알림톡 (회원가입 · 피부관리 예약) : POS → 본사 서버 → NHN Cloud 알림톡 API 로 바로 보냄.
 *
 *   설정 (sens-pos.properties 또는 C:/sens-pos/server.properties)
 *     nhn.kko.appkey   NHN Cloud 알림톡 앱키
 *     nhn.kko.secret   X-Secret-Key
 *     nhn.kko.url      기본 https://api-alimtalk.cloud.toast.com  (예전 중계 프로그램과 같은 주소도 됨)
 *     nhn.kko.test     Y 면 NHN 에 보내지 않고 성공으로만 기록 (시험)
 *     nhn.kko.resend   Y 면 카톡 실패 시 문자 대체 발송 (템플릿 내용 그대로)
 *     nhn.kko.resend_no 대체 문자 발신번호 (기본 센스정보통신 대표번호 0232815091)
 *   매장 발신 프로필 키 : msg_conf.sender_key (본사 통계 > 메시지 건수 · 설정),  없으면 ipserver shop_list.kkokey
 *   건수 : 기존 프로그램과 같이 ipserver send_mst 에 한 줄,  shop_tb.cnt 에서 보낸 만큼 뺌 (msg.sendmst=Y 일 때)
 *   같은 ref (예 JOIN:회원번호, BOOK:예약번호:일시) 로 이미 보낸 것은 다시 보내지 않음 (force=1 이면 다시)
 *
 *   발신 프로필 키가 없으면 : 회사 공용 키 (nhn.kko.default_key) → 그것도 없으면 문자 (SMS 단문) 로 보냄
 *     문자 내용 = 매장이 등록한 문구 : 본사 통계 > 회원 메시지 에서 문자 문구를 이름 "가입안내" · "예약안내" 로 저장, #{변수} 를 채움
 *     90바이트 (한글 45자) 까지.  발신번호 = 매장 발신번호 (msg_conf.sender_tel)
 *     보내기는 기존 문자와 같이 ipserver sms_data 대기열 (중계 프로그램이 보냄, 실패하면 건수를 되돌림)
 */
public final class PosKko {
    private static final Logger log = LoggerFactory.getLogger(PosKko.class);
    private static volatile boolean tableOk = false;
    static final DateTimeFormatter MMDD = DateTimeFormatter.ofPattern("MMdd");

    private PosKko() {}

    /** 발송 기록 표 (처음 한 번 만듦) */
    public static void table(JdbcTemplate jdbc) {
        if (tableOk) return;
        jdbc.execute("CREATE TABLE IF NOT EXISTS pos_kko (" +
                " kko_id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY," +
                " shop_no VARCHAR(6) NOT NULL," +
                " tpl VARCHAR(30) NOT NULL," +
                " ref VARCHAR(80) NULL," +
                " hp VARCHAR(20) NOT NULL," +
                " mem_no VARCHAR(20) NULL," +
                " mem_nm VARCHAR(40) NULL," +
                " params TEXT NULL," +
                " result CHAR(1) NOT NULL DEFAULT 'W' COMMENT 'W 보내는 중 / S 성공 / F 실패 / T 시험'," +
                " err VARCHAR(200) NULL," +
                " req_id VARCHAR(60) NULL," +
                " sendkey VARCHAR(30) NULL," +
                " user_id VARCHAR(20) NULL," +
                " reg_dt DATETIME NOT NULL," +
                " KEY ix_pos_kko_ref (shop_no, tpl, ref)," +
                " KEY ix_pos_kko_dt (shop_no, reg_dt)" +
                ") ENGINE=InnoDB DEFAULT CHARSET=utf8mb4");
        tableOk = true;
    }

    /** 이미 보낸 ref 들 (S · T).  refs 는 \u001f 로 나눔 → 보낸 것만 \u001f 로 이어서 */
    public static String sent(JdbcTemplate jdbc, String shop, String tpl, String refs) {
        table(jdbc);
        StringBuilder out = new StringBuilder();
        List<String> all = new ArrayList<>();
        for (String r : refs.split("\u001f")) if (!r.trim().isEmpty()) all.add(r.trim());
        for (int i = 0; i < all.size(); i += 200) {
            List<String> part = all.subList(i, Math.min(all.size(), i + 200));
            StringBuilder q = new StringBuilder("SELECT DISTINCT ref FROM pos_kko WHERE shop_no = ? AND tpl = ? AND result IN ('S', 'T') AND ref IN (");
            List<Object> a = new ArrayList<>();
            a.add(shop); a.add(tpl);
            for (int k = 0; k < part.size(); k++) { q.append(k == 0 ? "?" : ",?"); a.add(part.get(k)); }
            q.append(")");
            for (String r : jdbc.queryForList(q.toString(), String.class, a.toArray())) {
                if (out.length() > 0) out.append('\u001f');
                out.append(r);
            }
        }
        return out.toString();
    }

    /**
     * 보내기.  list : [{"hp","mem_no","mem_nm","ref","params":{변수:값}}]  (최대 500명)
     *   돌려줌 : ok · sent (성공) · fail · skip (이미 보냄) · err (첫 오류)
     */
    public static Map<String, Object> send(JdbcTemplate jdbc, JdbcTemplate ips, String shop, String tpl, String smsCode, List<Object> list, boolean force, String user) {
        return send(jdbc, ips, shop, tpl, smsCode, list, force, user, false);
    }

    /**
     * company = true : 회사 (센스정보통신) 카카오 채널로 보냄 (nhn.kko.default_key).  매장 남은 건수에서 빼지 않음, 문자 대신 보내기 없음.
     *   매장 사장님께 보내는 아침 매출 브리핑 (2026-12-13) 처럼 회사가 보내는 안내에 씀.  변수 값은 900자까지
     */
    @SuppressWarnings("unchecked")
    public static Map<String, Object> send(JdbcTemplate jdbc, JdbcTemplate ips, String shop, String tpl, String smsCode, List<Object> list, boolean force, String user, boolean company) {
        if (!tpl.matches("[A-Za-z0-9_\\-]{1,30}")) return PosJson.map("ok", 0, "err", "템플릿 코드를 확인하세요 : " + tpl);
        if (list == null || list.isEmpty()) return PosJson.map("ok", 0, "err", "받는 사람이 없습니다");
        if (list.size() > 500) return PosJson.map("ok", 0, "err", "한 번에 500명까지 보낼 수 있습니다");
        table(jdbc);
        boolean test = "Y".equalsIgnoreCase(get("nhn.kko.test", "N"));
        String appkey = get("nhn.kko.appkey", ""), secret = get("nhn.kko.secret", "");
        String senderKey = company ? get("nhn.kko.default_key", "").trim() : senderKey(jdbc, ips, shop);
        if (company && senderKey.isEmpty()) return PosJson.map("ok", 0, "err", "본사 서버에 회사 카카오 채널 키 (nhn.kko.default_key) 가 없습니다");
        // 카카오 키가 없으면 문자 (SMS) : 매장이 등록한 문구
        boolean sms = senderKey.isEmpty();
        String smsBody = null, callNo = "";
        if (sms) {
            if (ips == null) return PosJson.map("ok", 0, "err", "이 매장은 카카오 발신 프로필 키가 없고, 문자 서버 (ipserver) 연결도 없습니다");
            smsBody = smsBody(jdbc, shop, smsCode);
            if (smsBody == null)
                return PosJson.map("ok", 0, "err", "카카오 채널이 없어 문자로 보내야 하는데, 매장 문자 문구가 없습니다 (본사 통계 > 회원 메시지 : 문자 문구를 이름 '" + ("BOOK".equalsIgnoreCase(smsCode) ? "예약안내" : "가입안내") + "' 로 저장)");
            callNo = senderTel(jdbc, shop);
            if (callNo.isEmpty()) return PosJson.map("ok", 0, "err", "카카오 채널이 없어 문자로 보내야 하는데, 매장 발신번호가 없습니다 (본사에 등록 요청)");
        } else if (!test && (appkey.isEmpty() || secret.isEmpty())) {
            return PosJson.map("ok", 0, "err", "본사 서버에 NHN 알림톡 앱키 · 비밀키 (nhn.kko.appkey, nhn.kko.secret) 가 없습니다");
        }

        // 받는 사람 정리 · 이미 보낸 것 빼기
        List<Map<String, Object>> go = new ArrayList<>();
        int skip = 0, bad = 0;
        for (Object o : list) {
            if (!(o instanceof Map)) continue;
            Map<String, Object> r = (Map<String, Object>) o;
            String hp = s(r, "hp").replaceAll("[^0-9]", "");
            if (!hp.matches("01[0-9]{8,9}")) { bad++; continue; }
            String ref = cut(clean(s(r, "ref")), 80);
            if (!force && !ref.isEmpty()) {
                Integer n = jdbc.queryForObject("SELECT COUNT(*) FROM pos_kko WHERE shop_no = ? AND tpl = ? AND ref = ? AND result IN ('S', 'T')",
                        Integer.class, shop, tpl, ref);
                if (n != null && n > 0) { skip++; continue; }
            }
            Map<String, Object> p = new LinkedHashMap<>();
            Object po = r.get("params");
            if (po instanceof Map) for (Map.Entry<String, Object> e : ((Map<String, Object>) po).entrySet()) {
                String k = cut(clean(e.getKey()), 30);
                if (k.isEmpty()) continue;
                p.put(k, e.getValue() == null ? "" : cut(String.valueOf(e.getValue()).replace("\r", ""), company ? 900 : 300));
            }
            Map<String, Object> one = new LinkedHashMap<>();
            one.put("hp", hp); one.put("ref", ref); one.put("params", p);
            one.put("mem_no", cut(clean(s(r, "mem_no")), 20)); one.put("mem_nm", cut(clean(s(r, "mem_nm")), 40));
            go.add(one);
        }
        if (go.isEmpty()) return PosJson.map("ok", 1, "sent", 0, "fail", bad, "skip", skip, "err", bad > 0 ? "휴대폰 번호가 없거나 틀림 " + bad + "명" : "");

        // 남은 건수 (ipserver shop_tb.cnt)
        String kind = get("msg.sendmst.kind", "01"), ks = kind + shop;
        boolean mst = ips != null && "Y".equalsIgnoreCase(get("msg.sendmst", "Y")) && !test && !company;
        if (mst) {
            try {
                List<Number> c = ips.queryForList("SELECT cnt FROM shop_tb WHERE kindshop = ?", Number.class, ks);
                long bal = c.isEmpty() || c.get(0) == null ? 0 : c.get(0).longValue();
                if (bal < go.size()) return PosJson.map("ok", 0, "err", "문자 · 알림톡 남은 건수가 모자랍니다 (남은 " + Math.max(0, bal) + "건, 보낼 " + go.size() + "건). 충전해 주세요.");
            } catch (RuntimeException e) {
                log.warn("shop_tb 잔량 확인 실패 (" + ks + ") : " + e.getMessage());
                mst = false;   // 확인 못 해도 보내기는 함 (기록만 못 함)
            }
        }

        // 기록 (W) → id
        Timestamp now = Timestamp.valueOf(LocalDateTime.now(KST));
        long[] ids = new long[go.size()];
        for (int i = 0; i < go.size(); i++) {
            Map<String, Object> g = go.get(i);
            KeyHolder kh = new GeneratedKeyHolder();
            final Map<String, Object> fg = g;
            jdbc.update(con -> {
                java.sql.PreparedStatement ps = con.prepareStatement("INSERT INTO pos_kko (shop_no, tpl, ref, hp, mem_no, mem_nm, params, result, user_id, reg_dt) " +
                        "VALUES (?,?,?,?,?,?,?,'W',?,?)", java.sql.Statement.RETURN_GENERATED_KEYS);
                ps.setString(1, shop); ps.setString(2, tpl);
                ps.setString(3, str(fg.get("ref")).isEmpty() ? null : str(fg.get("ref")));
                ps.setString(4, str(fg.get("hp"))); ps.setString(5, str(fg.get("mem_no"))); ps.setString(6, str(fg.get("mem_nm")));
                ps.setString(7, PosJson.str(fg.get("params"))); ps.setString(8, cut(user, 20)); ps.setTimestamp(9, now);
                return ps;
            }, kh);
            ids[i] = kh.getKey().longValue();
        }
        String sendKey = kind + shop + LocalDateTime.now(KST).format(MMDD) + "9" + String.format("%07d", ids[0] % 10000000L);

        // NHN 으로 (한 번에)
        String[] res = new String[go.size()];      // null = 성공
        String reqId = null, firstErr = "";
        if (test) {
            Arrays.fill(res, null);
            reqId = sms ? "TEST-SMS" : "TEST";
        } else if (sms) {
            reqId = "SMS";
            String[] q = smsQueue(ips, shop, tpl, smsBody, callNo, go, ids, sendKey);
            for (int i = 0; i < go.size(); i++) res[i] = q[i];
        } else {
            List<Object> rl = new ArrayList<>();
            boolean resend = "Y".equalsIgnoreCase(get("nhn.kko.resend", "Y"));
            String resendNo = get("nhn.kko.resend_no", "0232815091").replaceAll("[^0-9]", "");
            for (int i = 0; i < go.size(); i++) {
                Map<String, Object> rc = new LinkedHashMap<>();
                rc.put("recipientNo", go.get(i).get("hp"));
                rc.put("templateParameter", go.get(i).get("params"));
                rc.put("recipientGroupingKey", String.valueOf(ids[i]));
                if (resend && !resendNo.isEmpty()) rc.put("resendParameter", PosJson.map("isResend", true, "resendSendNo", resendNo));
                rl.add(rc);
            }
            String body = PosJson.str(PosJson.map("senderKey", senderKey, "templateCode", tpl, "recipientList", rl));
            String url = get("nhn.kko.url", "https://api-alimtalk.cloud.toast.com");
            while (url.endsWith("/")) url = url.substring(0, url.length() - 1);
            url += "/alimtalk/v2.3/appkeys/" + appkey + "/messages";
            String ans;
            try {
                ans = post(url, secret, body);
            } catch (Exception e) {
                ans = null;
                firstErr = "NHN 연결 실패 : " + e.getMessage();
            }
            if (ans != null) {
                try {
                    Map<String, Object> m = PosJson.obj(ans);
                    Map<String, Object> h = m.get("header") instanceof Map ? (Map<String, Object>) m.get("header") : new HashMap<>();
                    if (!Boolean.TRUE.equals(h.get("isSuccessful"))) {
                        firstErr = "NHN 거절 : " + str(h.get("resultCode")) + " " + str(h.get("resultMessage"));
                    } else {
                        Map<String, Object> msg = m.get("message") instanceof Map ? (Map<String, Object>) m.get("message") : new HashMap<>();
                        reqId = str(msg.get("requestId"));
                        Object sr = msg.get("sendResults");
                        Arrays.fill(res, "결과 없음");
                        if (sr instanceof List) for (Object x : (List<Object>) sr) {
                            if (!(x instanceof Map)) continue;
                            Map<String, Object> xr = (Map<String, Object>) x;
                            int seq = num(str(xr.get("recipientSeq")), 0);
                            if (seq < 1 || seq > res.length) continue;
                            res[seq - 1] = "0".equals(str(xr.get("resultCode"))) ? null : cut(str(xr.get("resultCode")) + " " + str(xr.get("resultMessage")), 190);
                        }
                    }
                } catch (RuntimeException e) {
                    firstErr = "NHN 응답 형식 오류 : " + cut(ans, 150);
                }
            }
            if (!firstErr.isEmpty()) { Arrays.fill(res, cut(firstErr, 190)); log.warn("알림톡 " + shop + " " + tpl + " : " + firstErr); }
        }
        int ok = 0, fail = bad;
        for (int i = 0; i < go.size(); i++) {
            String r = res[i];
            if (r == null) ok++; else { fail++; if (firstErr.isEmpty()) firstErr = r; }
            jdbc.update("UPDATE pos_kko SET result = ?, err = ?, req_id = ?, sendkey = ? WHERE kko_id = ?",
                    r == null ? (test ? "T" : "S") : "F", r, reqId, sendKey, ids[i]);
        }
        // 기존 프로그램과 같은 건수 기록 : send_mst 한 줄 + shop_tb.cnt 에서 보낸 만큼 빼기
        if (mst && ok > 0 && !sms) {     // 문자는 smsQueue 가 이미 기록
            try {
                LocalDateTime t = LocalDateTime.now(KST);
                String d = t.format(DateTimeFormatter.BASIC_ISO_DATE);
                String remk = cut("알림톡 " + tpl, 15);
                ips.update("INSERT INTO send_mst (kind, kindshop, sendkey, syymm, sdate, stime, remk, totcnt, success, fail, sendkindshop, intot, incnt, inservice, finish) " +
                                "VALUES (?,?,?,?,?,?,?,?,?,?,?,0,0,0,'WB')",
                        kind, ks, sendKey, d.substring(0, 6), d, t.format(DateTimeFormatter.ofPattern("HHmm")), remk, ok + (fail - bad), ok, fail - bad, shop);
                ips.update("UPDATE shop_tb SET cnt = cnt - ? WHERE kindshop = ?", ok, ks);
            } catch (RuntimeException e) {
                log.warn("알림톡 건수 기록 실패 (" + sendKey + ") : " + e.getMessage());
            }
        }
        return PosJson.map("ok", 1, "sent", ok, "fail", fail, "skip", skip, "err", firstErr, "test", test ? 1 : 0, "sms", sms ? 1 : 0);
    }

    /** 매장 발신 프로필 키 : ipserver shop_list.kkokey → msg_conf → 회사 공용 키 (nhn.kko.default_key) */
    public static String senderKey(JdbcTemplate jdbc, JdbcTemplate ips, String shop) {
        if (ips != null) {
            try {
                List<String> k = ips.queryForList("SELECT kkokey FROM shop_list WHERE kindshop = ?", String.class, get("msg.sendmst.kind", "01") + shop);
                if (!k.isEmpty() && k.get(0) != null && !k.get(0).trim().isEmpty()) return k.get(0).trim();
            } catch (RuntimeException e) {
                log.warn("shop_list.kkokey 읽기 실패 : " + e.getMessage());
            }
        }
        try {
            List<String> k = jdbc.queryForList("SELECT sender_key FROM msg_conf WHERE shop_no IN (?, '*') AND IFNULL(sender_key, '') <> '' ORDER BY shop_no = '*'", String.class, shop);
            if (!k.isEmpty() && k.get(0) != null && !k.get(0).trim().isEmpty()) return k.get(0).trim();
        } catch (RuntimeException e) {
            log.warn("msg_conf 발신 프로필 키 읽기 실패 : " + e.getMessage());
        }
        return get("nhn.kko.default_key", "").trim();
    }

    /** 매장 문자 문구 : msg_tpl (종류 S 문자, 코드 JOIN / BOOK, 매장 → '*').  없으면 null */
    static String smsBody(JdbcTemplate jdbc, String shop, String code) {
        if (code == null || code.trim().isEmpty()) return null;
        // 매장이 [회원 메시지] 화면에서 저장한 문자 문구 : 이름 "가입안내" (JOIN) · "예약안내" (BOOK), 띄어쓰기 무시
        String nm = "JOIN".equalsIgnoreCase(code.trim()) ? "가입안내" : "BOOK".equalsIgnoreCase(code.trim()) ? "예약안내" : code.trim();
        List<String> t = jdbc.queryForList("SELECT body FROM msg_tpl WHERE kind = 'S' AND use_yn = 'Y' " +
                "AND (tpl_code = ? OR REPLACE(tpl_nm, ' ', '') = ?) AND shop_no IN (?, '*') ORDER BY shop_no = '*', tpl_id DESC LIMIT 1",
                String.class, code.trim(), nm, shop);
        if (t.isEmpty() || t.get(0) == null || t.get(0).trim().isEmpty()) return null;
        return t.get(0);
    }

    /** 매장 발신번호 : msg_conf.sender_tel (숫자만) */
    static String senderTel(JdbcTemplate jdbc, String shop) {
        try {
            List<String> k = jdbc.queryForList("SELECT sender_tel FROM msg_conf WHERE shop_no = ? AND IFNULL(sender_tel, '') <> ''", String.class, shop);
            if (!k.isEmpty() && k.get(0) != null) return k.get(0).replaceAll("[^0-9]", "");
        } catch (RuntimeException e) {
            log.warn("msg_conf 발신번호 읽기 실패 : " + e.getMessage());
        }
        return "";
    }

    /** #{변수} 채우기 */
    static String fill(String body, Map<String, Object> p) {
        String b = body;
        if (p != null) for (Map.Entry<String, Object> e : p.entrySet()) b = b.replace("#{" + e.getKey() + "}", str(e.getValue()));
        return b.replace("\r\n", "\n").trim();
    }

    static final java.nio.charset.Charset EUCKR = java.nio.charset.Charset.forName("EUC-KR");

    /**
     * 문자 (SMS 단문) : 기존 프로그램과 같은 ipserver 대기열.
     *   send_mst 한 줄 → sms_data (msgtype SMS) 줄마다 → shop_tb.cnt 에서 넣은 만큼 뺌.  중계 프로그램이 실패하면 되돌림
     *   돌려줌 : 사람마다 null (넣음) / 실패 이유
     */
    @SuppressWarnings("unchecked")
    static String[] smsQueue(JdbcTemplate ips, String shop, String tpl, String body, String callNo, List<Map<String, Object>> go, long[] ids, String sendKey) {
        String[] r = new String[go.size()];
        String[] text = new String[go.size()];
        int n = 0;
        for (int i = 0; i < go.size(); i++) {
            text[i] = fill(body, (Map<String, Object>) go.get(i).get("params"));
            int b = text[i].getBytes(EUCKR).length;
            if (b > 90) r[i] = "문자 문구가 90바이트를 넘음 (" + b + "바이트) - 매장 문구를 줄이세요";
            else n++;
        }
        if (n == 0) return r;
        String kind = get("msg.sendmst.kind", "01"), ks = kind + shop;
        LocalDateTime t = LocalDateTime.now(KST);
        String d = t.format(DateTimeFormatter.BASIC_ISO_DATE), hm = t.format(DateTimeFormatter.ofPattern("HHmm"));
        try {
            ips.update("INSERT INTO send_mst (kind, kindshop, sendkey, syymm, sdate, stime, remk, totcnt, success, fail, sendkindshop, intot, incnt, inservice, finish) " +
                            "VALUES (?,?,?,?,?,?,?,?,?,0,?,0,0,0,'WB')",
                    kind, ks, sendKey, d.substring(0, 6), d, hm, cut("문자 " + tpl, 15), n, n, shop);
        } catch (RuntimeException e) {
            log.warn("문자 send_mst 기록 실패 (" + sendKey + ") : " + e.getMessage());
            Arrays.fill(r, "문자 서버 (send_mst) 기록 실패");
            return r;
        }
        int put = 0, seq = 0;
        for (int i = 0; i < go.size(); i++) {
            if (r[i] != null) continue;
            Map<String, Object> g = go.get(i);
            try {
                ips.update("INSERT INTO sms_data (kindshop, memno, memname, sendkey, seq, handno, callno, stat, sdate, stime, msg, subname, msgtype) " +
                                "VALUES (?,?,?,?,?,?,?,'',?,?,?,'','SMS')",
                        ks, str(g.get("mem_no")), cut(str(g.get("mem_nm")), 20), sendKey, ++seq, str(g.get("hp")), callNo, d, hm, text[i]);
                put++;
            } catch (RuntimeException e) {
                r[i] = "문자 대기열 넣기 실패";
                log.warn("sms_data 넣기 실패 (" + sendKey + ") : " + e.getMessage());
            }
        }
        try {
            if (put != n) ips.update("UPDATE send_mst SET totcnt = ?, success = ? WHERE sendkey = ?", put, put, sendKey);
            if (put > 0) ips.update("UPDATE shop_tb SET cnt = cnt - ? WHERE kindshop = ?", put, ks);
        } catch (RuntimeException e) {
            log.warn("문자 건수 기록 실패 (" + sendKey + ") : " + e.getMessage());
        }
        return r;
    }

    static String post(String url, String secret, String body) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setRequestMethod("POST");
        c.setConnectTimeout(10000);
        c.setReadTimeout(30000);
        c.setDoOutput(true);
        c.setRequestProperty("Content-Type", "application/json;charset=UTF-8");
        c.setRequestProperty("X-Secret-Key", secret);
        try (OutputStream o = c.getOutputStream()) { o.write(body.getBytes(StandardCharsets.UTF_8)); }
        int code = c.getResponseCode();
        InputStream in = code >= 400 ? c.getErrorStream() : c.getInputStream();
        if (in == null) throw new IllegalStateException("HTTP " + code);
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int n;
        while ((n = in.read(buf)) > 0) b.write(buf, 0, n);
        in.close();
        String s = new String(b.toByteArray(), StandardCharsets.UTF_8);
        if (code >= 400 && !s.trim().startsWith("{")) throw new IllegalStateException("HTTP " + code + " " + cut(s, 120));
        return s;
    }

    static String str(Object o) { return o == null ? "" : String.valueOf(o); }
}
