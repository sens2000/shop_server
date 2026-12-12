package com.sens.lush.util;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;

import static com.sens.lush.util.PosConf.*;

/**
 * 매출 알림톡 설정 (사장님 휴대폰 · 보낼 시각).  POS 매장 설정 화면과 본사 통계 화면 어느 쪽에서도 바꿈.
 *   본사 : pos_rpt_kko 한 줄 (매장마다).  POS : tb_config RPT_KKO_YN · RPT_KKO_TIME · RPT_KKO_HP · RPT_KKO_TPL · RPT_KKO_UPD
 *   upd (yyyyMMddHHmmss) 가 늦은 쪽이 이김 → POS 의 pos_sync 가 10분마다 /api/rpt_cfg 로 맞춤
 *   보내기는 POS (pos_sync) 가 매장 DB 매출로 만들어 /api/kko 로 보냄 (템플릿 shop25, ref SALES:영업일:시각:휴대폰)
 */
public final class PosRpt {
    private static volatile boolean tableOk = false;
    static final DateTimeFormatter UPD = DateTimeFormatter.ofPattern("yyyyMMddHHmmss");
    public static final int MAX_HP = 10, MAX_TIME = 6;

    private PosRpt() {}

    public static void table(JdbcTemplate jdbc) {
        if (tableOk) return;
        jdbc.execute("CREATE TABLE IF NOT EXISTS pos_rpt_kko (" +
                " shop_no VARCHAR(6) NOT NULL PRIMARY KEY," +
                " use_yn CHAR(1) NOT NULL DEFAULT 'N'," +
                " times VARCHAR(100) NOT NULL DEFAULT '' COMMENT '보낼 시각 HH:mm;HH:mm'," +
                " hps VARCHAR(200) NOT NULL DEFAULT '' COMMENT '받는 휴대폰 (숫자만, ; 로 이음)'," +
                " tpl VARCHAR(30) NOT NULL DEFAULT 'shop25'," +
                " upd VARCHAR(14) NOT NULL DEFAULT '' COMMENT '바꾼 시각 yyyyMMddHHmmss (POS 와 맞출 때 늦은 쪽이 이김)'," +
                " upd_by VARCHAR(40) NULL," +
                " upd_dt DATETIME NULL" +
                ") ENGINE=InnoDB DEFAULT CHARSET=utf8mb4");
        tableOk = true;
    }

    public static String nowUpd() { return LocalDateTime.now(KST).format(UPD); }

    /** 보낼 시각 글 → "HH:mm;HH:mm" (차례대로, 겹친 것 빼고).  틀린 것이 있으면 IllegalArgumentException */
    public static String times(String v) {
        List<String> out = new ArrayList<>();
        for (String t : nz(v).split("[;,\\s]+")) {
            String d = t.replaceAll("[^0-9]", "");
            if (d.isEmpty()) continue;
            if (d.length() <= 2) d = (d.length() == 1 ? "0" : "") + d + "00";
            else if (d.length() == 3) d = "0" + d;
            if (d.length() != 4) throw new IllegalArgumentException("시각을 확인하세요 : " + t);
            int h = Integer.parseInt(d.substring(0, 2)), m = Integer.parseInt(d.substring(2));
            if (h > 23 || m > 59) throw new IllegalArgumentException("시각을 확인하세요 : " + t);
            String hm = d.substring(0, 2) + ":" + d.substring(2);
            if (!out.contains(hm)) out.add(hm);
        }
        if (out.size() > MAX_TIME) throw new IllegalArgumentException("보낼 시각은 " + MAX_TIME + "개까지입니다");
        Collections.sort(out);
        return String.join(";", out);
    }

    /** 휴대폰 글 → "01012345678;010…" (숫자만, 겹친 것 빼고).  틀린 것이 있으면 IllegalArgumentException */
    public static String hps(String v) {
        List<String> out = new ArrayList<>();
        for (String t : nz(v).split("[;,\\r\\n]+")) {
            String d = t.replaceAll("[^0-9]", "");
            if (d.isEmpty()) continue;
            if (!d.matches("01[0-9]{8,9}")) throw new IllegalArgumentException("휴대폰 번호를 확인하세요 : " + t.trim());
            if (!out.contains(d)) out.add(d);
        }
        if (out.size() > MAX_HP) throw new IllegalArgumentException("받는 사람은 " + MAX_HP + "명까지입니다");
        return String.join(";", out);
    }

    public static String tpl(String v) {
        String t = nz(v).trim();
        if (t.isEmpty()) return "shop25";
        if (!t.matches("[A-Za-z0-9_\\-]{1,30}")) throw new IllegalArgumentException("템플릿 코드를 확인하세요 : " + t);
        return t;
    }

    /** 한 매장 설정 (없으면 빈 설정) */
    public static Map<String, Object> get(JdbcTemplate jdbc, String shop) {
        table(jdbc);
        List<Map<String, Object>> l = jdbc.queryForList("SELECT use_yn, times, hps, tpl, upd, upd_by, DATE_FORMAT(upd_dt, '%Y-%m-%d %H:%i') AS upd_dt FROM pos_rpt_kko WHERE shop_no = ?", shop);
        if (l.isEmpty()) return PosJson.map("use_yn", "N", "times", "", "hps", "", "tpl", "shop25", "upd", "", "upd_by", "", "upd_dt", "");
        return l.get(0);
    }

    /** 본사 통계 화면에서 저장 (upd = 지금) */
    public static void save(JdbcTemplate jdbc, String shop, boolean use, String times, String hps, String tpl, String by) {
        table(jdbc);
        String t = times(times), h = hps(hps), p = tpl(tpl);
        if (use && h.isEmpty()) throw new IllegalArgumentException("받는 휴대폰을 넣어 주세요");
        if (use && t.isEmpty()) throw new IllegalArgumentException("보낼 시각을 넣어 주세요");
        put(jdbc, shop, use ? "Y" : "N", t, h, p, nowUpd(), by);
    }

    static void put(JdbcTemplate jdbc, String shop, String use, String times, String hps, String tpl, String upd, String by) {
        jdbc.update("INSERT INTO pos_rpt_kko (shop_no, use_yn, times, hps, tpl, upd, upd_by, upd_dt) VALUES (?,?,?,?,?,?,?,NOW()) " +
                        "ON DUPLICATE KEY UPDATE use_yn = VALUES(use_yn), times = VALUES(times), hps = VALUES(hps), tpl = VALUES(tpl), " +
                        "upd = VALUES(upd), upd_by = VALUES(upd_by), upd_dt = NOW()",
                shop, use, times, hps, tpl, upd, cut(by, 40));
    }

    /**
     * POS 와 맞추기 (/api/rpt_cfg).  in : use_yn · times · hps · tpl · upd · user
     *   POS 것이 늦으면 저장 (saved 1),  본사 것이 늦으면 돌려줌 (take 1 + 값),  같으면 둘 다 0
     */
    public static Map<String, Object> sync(JdbcTemplate jdbc, String shop, Map<String, Object> in) {
        table(jdbc);
        Map<String, Object> cur = get(jdbc, shop);
        String su = str(cur.get("upd")), pu = s(in, "upd").replaceAll("[^0-9]", "");
        if (!pu.isEmpty() && pu.compareTo(su) > 0) {
            String t, h, p;
            try {
                t = times(s(in, "times")); h = hps(s(in, "hps")); p = tpl(s(in, "tpl"));
            } catch (IllegalArgumentException e) {
                return PosJson.map("ok", 0, "err", e.getMessage());
            }
            put(jdbc, shop, "Y".equals(s(in, "use_yn")) ? "Y" : "N", t, h, p, cut(pu, 14), "POS " + cut(s(in, "user"), 30));
            return PosJson.map("ok", 1, "saved", 1, "take", 0);
        }
        if (!su.isEmpty() && su.compareTo(pu) > 0)
            return PosJson.map("ok", 1, "saved", 0, "take", 1, "use_yn", cur.get("use_yn"), "times", cur.get("times"),
                    "hps", cur.get("hps"), "tpl", cur.get("tpl"), "upd", su);
        return PosJson.map("ok", 1, "saved", 0, "take", 0);
    }

    /** 최근 보낸 매출 알림톡 (pos_kko 의 ref SALES:…) */
    public static List<Map<String, Object>> recent(JdbcTemplate jdbc, String shop, int n) {
        PosKko.table(jdbc);
        return jdbc.queryForList("SELECT DATE_FORMAT(reg_dt, '%Y-%m-%d %H:%i') AS at, hp, result, IFNULL(err, '') AS err, " +
                "SUBSTRING_INDEX(SUBSTRING_INDEX(ref, ':', 3), ':', -2) AS slot FROM pos_kko " +
                "WHERE shop_no = ? AND ref LIKE 'SALES:%' ORDER BY kko_id DESC LIMIT ?", shop, n);
    }

    static String str(Object o) { return o == null ? "" : String.valueOf(o); }
}
