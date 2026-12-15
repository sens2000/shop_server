package com.sens.lush.util;

import static com.sens.lush.util.PosConf.*;

import java.sql.Date;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.*;
import org.apache.commons.logging.Log;
import org.apache.commons.logging.LogFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowCallbackHandler;

/**
 * 재구매 시기 알림 (2026-12-13) : 다 떨어질 때가 된 상품이 있는 회원 목록 (st_rebuy) 을 매장마다 하루 한 번 계산
 *   계산 (POS 판매 화면 [재구매 알림] 과 같은 기준, 최근 1년, 반품 · 취소 · 시술 · 옵션 · 회원권 빼고)
 *     2번 넘게 산 상품 : 평소 주기 (첫 ~ 마지막 구매 / (횟수 - 1), 14일 넘는 것) 의 80% ~ 200% 가 지남
 *     1번만 산 상품   : 45 ~ 120일 지남
 *   회원마다 가장 급한 상품 하나 (item_nm) 와 그 밖 개수 (more).  30일 안에 같은 상품으로 재구매 알림을 받은 회원은 뺌
 *   본사 환경설정 : pos_shop.rebuy_yn (Y 사용),  rebuy_mode (A 자동 발송 / C 목록 확인 후 발송),  rebuy_calc (계산한 날),  rebuy_sent (자동 발송한 날)
 *   보내기는 통계 [알림톡 · 문자] 의 조건 '재구매 시기' (확인 후) 또는 매일 자동 (pos_stat_rebuy_Controller)
 */
public final class PosRebuy {
    private static final Log log = LogFactory.getLog(PosRebuy.class);
    private PosRebuy() { }

    /** 자동 발송 기본 문구 (매장 문구 관리에 '재구매 안내' 문자 문구가 있으면 그것) */
    public static final String DEFAULT_BODY = "#{이름}님, #{상품} 다 쓰실 때예요. 들러 주세요";
    public static final String TPL_NAME = "재구매 안내";

    private static volatile boolean ok = false;

    /** st_rebuy 표 · pos_shop 칸 (없으면 만듦).  실패하면 false */
    public static boolean table(JdbcTemplate jdbc) {
        if (ok) return true;
        try {
            jdbc.execute("CREATE TABLE IF NOT EXISTS st_rebuy (shop_no VARCHAR(10) NOT NULL, mem_no VARCHAR(20) NOT NULL, calc_dt DATE NOT NULL, " +
                    "item_cd VARCHAR(30) NOT NULL, item_nm VARCHAR(100) NULL, ago INT NULL, cyc INT NULL, more INT NOT NULL DEFAULT 0, sent_dt DATE NULL, " +
                    "PRIMARY KEY (shop_no, calc_dt, mem_no), KEY ix_st_rebuy_item (shop_no, mem_no, item_cd, sent_dt)) COMMENT '재구매 시기 알림 대상 (하루 한 번 계산)'");
            jdbc.execute("CREATE TABLE IF NOT EXISTS st_item_short (shop_no VARCHAR(10) NOT NULL, item_cd VARCHAR(30) NOT NULL, short_nm VARCHAR(40) NOT NULL, " +
                    "upd_dt DATETIME NULL, PRIMARY KEY (shop_no, item_cd)) COMMENT '문자에 쓸 짧은 상품 이름 (재구매 알림 #{상품})'");
            String[][] cols = {{"rebuy_yn", "CHAR(1) NOT NULL DEFAULT 'N' COMMENT '재구매 시기 알림 사용'"}, {"rebuy_mode", "CHAR(1) NOT NULL DEFAULT 'C' COMMENT 'A 자동 발송 / C 목록 확인 후 발송'"},
                    {"rebuy_calc", "DATE NULL COMMENT '재구매 대상 계산한 날'"}, {"rebuy_sent", "DATE NULL COMMENT '재구매 자동 발송한 날'"}};
            for (String[] c : cols) {
                Integer n = jdbc.queryForObject("SELECT COUNT(*) FROM information_schema.COLUMNS WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'pos_shop' AND COLUMN_NAME = ?", Integer.class, c[0]);
                if (n == null || n == 0) jdbc.execute("ALTER TABLE pos_shop ADD COLUMN " + c[0] + " " + c[1]);
            }
            ok = true;
        } catch (RuntimeException e) {
            log.warn("재구매 알림 표를 만들지 못함 : " + e);
        }
        return ok;
    }

    public static boolean on(JdbcTemplate jdbc, String shop) {
        if (!table(jdbc)) return false;
        List<String> v = jdbc.queryForList("SELECT rebuy_yn FROM pos_shop WHERE shop_no = ?", String.class, shop);
        return !v.isEmpty() && "Y".equals(v.get(0));
    }

    public static String mode(JdbcTemplate jdbc, String shop) {
        List<String> v = jdbc.queryForList("SELECT rebuy_mode FROM pos_shop WHERE shop_no = ?", String.class, shop);
        return !v.isEmpty() && "A".equals(v.get(0)) ? "A" : "C";
    }

    /** 오늘 계산이 안 되어 있으면 계산 (사용 매장만).  오늘 대상 수 */
    public static int ensureToday(JdbcTemplate jdbc, String shop) {
        if (!on(jdbc, shop)) return 0;
        Date today = Date.valueOf(LocalDate.now(KST));
        List<Date> c = jdbc.queryForList("SELECT rebuy_calc FROM pos_shop WHERE shop_no = ?", Date.class, shop);
        if (!c.isEmpty() && c.get(0) != null && !c.get(0).before(today)) {
            Integer n = jdbc.queryForObject("SELECT COUNT(*) FROM st_rebuy WHERE shop_no = ? AND calc_dt = ?", Integer.class, shop, today);
            return n == null ? 0 : n;
        }
        return compute(jdbc, shop);
    }

    /** 매장 하나 계산 (오늘 것을 새로).  대상 회원 수 */
    public static synchronized int compute(JdbcTemplate jdbc, String shop) {
        if (!table(jdbc)) return 0;
        LocalDate today = LocalDate.now(KST);
        Date d0 = Date.valueOf(today), y1 = Date.valueOf(today.minusDays(365)), d30 = Date.valueOf(today.minusDays(30));
        // 30일 안에 재구매 알림을 받은 (회원, 상품)
        Set<String> recent = new HashSet<>();
        jdbc.query("SELECT mem_no, item_cd FROM st_rebuy WHERE shop_no = ? AND sent_dt >= ?", (RowCallbackHandler) rs -> recent.add(rs.getString(1) + "|" + rs.getString(2)), shop, d30);
        // 회원 · 상품별 : 횟수 (구매한 날 수), 첫 · 마지막 구매일
        Map<String, Object[]> best = new HashMap<>();   // mem → [item_cd, item_nm, ago, cyc, 점수, 개수]
        Map<String, String> shorts = new HashMap<>();
        jdbc.query("SELECT item_cd, short_nm FROM st_item_short WHERE shop_no = ?", (RowCallbackHandler) rs -> shorts.put(rs.getString(1), rs.getString(2)), shop);
        jdbc.query("SELECT h.mem_no, d.item_cd, MAX(IFNULL(NULLIF(i.item_nm, ''), d.item_nm)) AS nm, COUNT(DISTINCT h.sale_date) AS cnt, MIN(h.sale_date) AS f, MAX(h.sale_date) AS l " +
                "FROM sale_d d JOIN sale_h h ON h.shop_no = d.shop_no AND h.sale_no = d.sale_no LEFT JOIN st_item i ON i.shop_no = d.shop_no AND i.item_cd = d.item_cd " +
                "WHERE h.shop_no = ? AND h.sale_date >= ? AND h.status <> 'R' AND IFNULL(h.cxl_yn, 'N') = 'N' AND IFNULL(h.mem_no, '') <> '' " +
                "AND d.qty > 0 AND d.item_cd <> '0' AND IFNULL(i.item_kind, 'P') NOT IN ('S', 'O', 'M') GROUP BY h.mem_no, d.item_cd",
                (RowCallbackHandler) rs -> {
                    String mem = rs.getString(1), cd = rs.getString(2), inm = shorts.containsKey(cd) ? shorts.get(cd) : rs.getString(3);
                    if (recent.contains(mem + "|" + cd)) return;
                    long cnt = rs.getLong(4);
                    LocalDate f = rs.getDate(5).toLocalDate(), l = rs.getDate(6).toLocalDate();
                    long ago = ChronoUnit.DAYS.between(l, today), cyc;
                    double score;
                    if (ago < 7) return;
                    if (cnt >= 2) {
                        cyc = ChronoUnit.DAYS.between(f, l) / (cnt - 1);
                        if (cyc < 14 || ago < cyc * 0.8 || ago > cyc * 2) return;
                        score = ago / (double) cyc;
                    } else {
                        if (ago < 45 || ago > 120) return;
                        cyc = 0;
                        score = 0.9;
                    }
                    Object[] b = best.get(mem);
                    if (b == null) best.put(mem, new Object[]{cd, inm, ago, cyc, score, 1});
                    else {
                        int more = (Integer) b[5] + 1;
                        if (score > (Double) b[4]) best.put(mem, new Object[]{cd, inm, ago, cyc, score, more});
                        else b[5] = more;
                    }
                }, shop, y1);
        jdbc.update("DELETE FROM st_rebuy WHERE shop_no = ? AND calc_dt = ? AND sent_dt IS NULL", shop, d0);
        jdbc.update("DELETE FROM st_rebuy WHERE shop_no = ? AND calc_dt < ? AND sent_dt IS NULL", shop, Date.valueOf(today.minusDays(7)));   // 안 보낸 지난 계산은 1주만
        jdbc.update("DELETE FROM st_rebuy WHERE shop_no = ? AND calc_dt < ?", shop, Date.valueOf(today.minusDays(400)));
        List<Object[]> rows = new ArrayList<>();
        for (Map.Entry<String, Object[]> e : best.entrySet()) {
            Object[] b = e.getValue();
            rows.add(new Object[]{shop, e.getKey(), d0, b[0], cut(String.valueOf(b[1]), 100), ((Long) b[2]).intValue(), ((Long) b[3]).intValue(), (Integer) b[5] - 1});
        }
        if (!rows.isEmpty())
            jdbc.batchUpdate("INSERT IGNORE INTO st_rebuy (shop_no, mem_no, calc_dt, item_cd, item_nm, ago, cyc, more) VALUES (?,?,?,?,?,?,?,?)", rows);
        jdbc.update("UPDATE pos_shop SET rebuy_calc = ? WHERE shop_no = ?", d0, shop);
        return rows.size();
    }

    /** 보낸 회원 표시 (오늘 계산분) */
    public static void markSent(JdbcTemplate jdbc, String shop, Collection<String> mems) {
        if (mems.isEmpty() || !table(jdbc)) return;
        Date d0 = Date.valueOf(LocalDate.now(KST));
        List<Object[]> a = new ArrayList<>();
        for (String m : mems) if (m != null) a.add(new Object[]{d0, shop, d0, m});
        jdbc.batchUpdate("UPDATE st_rebuy SET sent_dt = ? WHERE shop_no = ? AND calc_dt = ? AND mem_no = ?", a);
    }

    /**
     * 문자에 넣을 상품 이름 : 괄호 안 · 용량 (150ml, 50g, 2개 ...) 을 빼고, 14자가 넘으면 띄어쓰기에서 자름.
     *   매장이 짧은 이름 (st_item_short) 을 정해 두면 그 이름이 item_nm 으로 들어와 있음
     */
    public static String itemLabel(Object nm) {
        String s = nm == null ? "" : String.valueOf(nm).trim();
        if (s.isEmpty() || "null".equals(s)) return "구매하신 상품";
        String o = s;
        s = s.replaceAll("\\([^)]*\\)|\\[[^\\]]*\\]|\\{[^}]*\\}|<[^>]*>", " ")      // 괄호 안
             .replaceAll("[(\\[{<].*$", " ")                                             // 닫히지 않은 괄호 뒤
             .replaceAll("(?i)\\b\\d+(\\.\\d+)?\\s*(ml|l|g|kg|mg|oz|매|개|ea|p|pcs|입|세트|set)(?![\\p{L}\\p{N}])", " ")   // 용량 · 개수
             .replaceAll("[\\s_/·,+-]+$", "").replaceAll("\\s{2,}", " ").trim();
        if (s.length() < 2) s = o;
        if (s.length() > 14) {
            int sp = s.lastIndexOf(' ', 14);
            s = sp >= 4 ? s.substring(0, sp) : s.substring(0, 14);
        }
        return s.trim();
    }

    /** 짧은 이름 저장 (빈 값이면 지움) + 오늘 대상에 바로 반영 */
    public static void saveShort(JdbcTemplate jdbc, String shop, String cd, String nm) {
        if (!table(jdbc)) return;
        Date d0 = Date.valueOf(LocalDate.now(KST));
        if (nm == null || nm.trim().isEmpty()) {
            jdbc.update("DELETE FROM st_item_short WHERE shop_no = ? AND item_cd = ?", shop, cd);
            jdbc.update("UPDATE st_rebuy r SET r.item_nm = IFNULL((SELECT NULLIF(i.item_nm, '') FROM st_item i WHERE i.shop_no = r.shop_no AND i.item_cd = r.item_cd), r.item_nm) " +
                    "WHERE r.shop_no = ? AND r.item_cd = ? AND r.calc_dt = ?", shop, cd, d0);
        } else {
            String v = cut(nm.trim().replaceAll("\\s+", " "), 40);
            jdbc.update("INSERT INTO st_item_short (shop_no, item_cd, short_nm, upd_dt) VALUES (?,?,?,NOW()) ON DUPLICATE KEY UPDATE short_nm = VALUES(short_nm), upd_dt = NOW()", shop, cd, v);
            jdbc.update("UPDATE st_rebuy SET item_nm = ? WHERE shop_no = ? AND item_cd = ? AND calc_dt = ?", v, shop, cd, d0);
        }
    }
}
