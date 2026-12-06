package com.sens.lush;

import static com.sens.lush.util.PosConf.*;

import com.sens.lush.util.PosJson;
import com.sens.lush.util.PosStat;
import java.io.IOException;
import java.time.LocalDate;
import java.util.*;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;
import org.apache.commons.logging.Log;
import org.apache.commons.logging.LogFactory;
import org.springframework.beans.factory.DisposableBean;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;

/**
 * 매장 자료 지우기 (기간) : 한 매장의 기간 안 자료를 본사 DB 에서 지움.  POS 매장 DB 는 그대로.
 * <pre>
 *   sale  매출     : sale_h (sale_date) + sale_d + sale_pay + close_log
 *   card  카드 승인 : st_card (appr_date) + sync_row tb_card_appr (appr_dt)
 *   point 포인트 이력 : sync_row tb_point_hist (hist_dt)
 *   in    입고     : st_in_h (in_dt) + st_in_d + sync_row tb_in_h · tb_in_d
 *   pay   거래처 지급 : st_vendor_pay (pay_dt) + sync_row tb_vendor_pay (pay_dt)
 *   입고 · 지급을 지우면 그 매장 거래처 미지급을 다시 계산.  기록은 db_purge_log (종류 SHOPDEL)
 *   POS 가 그 기간 자료를 다시 보내면 (재전송 · 일마감 비교) 다시 들어옴
 * </pre>
 */
@Controller
public class pos_purge_Controller implements DisposableBean {

    static final Log log = LogFactory.getLog(pos_purge_Controller.class);
    static final String[] KINDS = {"sale", "card", "point", "in", "pay"};
    static final int B = 1000;

    @Autowired @Qualifier("jdbcSensdb") private JdbcTemplate jdbc;

    private final ExecutorService ex = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "sens-shop-del");
        t.setDaemon(true);
        return t;
    });
    private final AtomicBoolean busy = new AtomicBoolean(false);
    private volatile String state = "", last = "";

    @Override
    public void destroy() { ex.shutdownNow(); }

    @GetMapping("/admin/purge")
    public String page() { return "pos/purge"; }

    /** 매장 목록 + 지금 작업 상태.  shop · d1 · d2 가 있으면 종류별 지울 건수 */
    @GetMapping("/admin/purge.json")
    public void info(@RequestParam(value = "shop", defaultValue = "") String shop,
                     @RequestParam(value = "d1", defaultValue = "") String d1,
                     @RequestParam(value = "d2", defaultValue = "") String d2, HttpServletResponse res) throws IOException {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("shops", jdbc.queryForList("SELECT shop_no, IFNULL(shop_nm, '') AS shop_nm FROM pos_shop ORDER BY shop_no"));
        out.put("busy", busy.get());
        out.put("state", state);
        out.put("last", last);
        if (!shop.isEmpty()) {
            String e = check(shop, d1, d2);
            if (e != null) out.put("err", e);
            else {
                Map<String, Object> c = new LinkedHashMap<>();
                c.put("sale", cnt("SELECT COUNT(*) FROM sale_h WHERE shop_no = ? AND sale_date BETWEEN ? AND ?", shop, d1, d2));
                c.put("sale_amt", one("SELECT IFNULL(SUM(sale_amt), 0) FROM sale_h WHERE shop_no = ? AND sale_date BETWEEN ? AND ?", shop, d1, d2));
                c.put("card", cnt("SELECT COUNT(*) FROM st_card WHERE shop_no = ? AND appr_date BETWEEN ? AND ?", shop, d1, d2)
                        + cnt(syncSql("COUNT(*)", "tb_card_appr", "appr_dt"), shop, k(d1), k(d2)));
                c.put("point", cnt(syncSql("COUNT(*)", "tb_point_hist", "hist_dt"), shop, k(d1), k(d2)));
                c.put("in", inNos(shop, d1, d2).size());
                c.put("pay", cnt("SELECT COUNT(*) FROM st_vendor_pay WHERE shop_no = ? AND pay_dt BETWEEN ? AND ?", shop, d1, d2)
                        + cnt(syncSql("COUNT(*)", "tb_vendor_pay", "pay_dt"), shop, k(d1), k(d2)));
                out.put("cnt", c);
            }
        }
        json(res, 200, out);
    }

    /** 지우기 : confirm 에 매장번호를 다시 넣어야 함.  뒤에서 돌리고 바로 돌아옴 (상태는 purge.json) */
    @PostMapping("/admin/purge/run")
    public void run(@RequestParam("shop") String shop, @RequestParam("d1") String d1, @RequestParam("d2") String d2,
                    @RequestParam(value = "kinds", defaultValue = "") String kinds, @RequestParam(value = "confirm", defaultValue = "") String confirm,
                    HttpServletRequest req, HttpServletResponse res) throws IOException {
        String e = check(shop, d1, d2);
        if (e != null) { json(res, 200, PosJson.map("ok", 0, "err", e)); return; }
        if (!shop.equals(confirm.trim())) { json(res, 200, PosJson.map("ok", 0, "err", "확인용 매장번호가 다릅니다")); return; }
        Set<String> ks = new LinkedHashSet<>();
        for (String x : kinds.split(",")) if (Arrays.asList(KINDS).contains(x.trim())) ks.add(x.trim());
        if (ks.isEmpty()) { json(res, 200, PosJson.map("ok", 0, "err", "지울 자료를 고르세요")); return; }
        if (!busy.compareAndSet(false, true)) { json(res, 200, PosJson.map("ok", 0, "err", "다른 지우기가 돌고 있습니다 : " + state)); return; }
        String who = String.valueOf(req.getSession().getAttribute("posAdmin"));
        ex.execute(() -> {
            long t0 = System.currentTimeMillis();
            StringBuilder sb = new StringBuilder();
            long tot = 0;
            try {
                for (String kd : ks) {
                    long n = del(kd, shop, d1, d2);
                    tot += n;
                    sb.append(name(kd)).append(' ').append(n).append("  ");
                }
                if (ks.contains("in") || ks.contains("pay")) PosStat.mijigbAll(jdbc, shop);
                last = now() + " 끝 : " + shop + " " + d1 + " ~ " + d2 + " · " + sb.toString().trim();
                plog(tot, t0, who + " · " + shop + " " + d1 + "~" + d2 + " · " + sb.toString().trim());
            } catch (RuntimeException x) {
                log.warn("매장 자료 지우기 오류 : " + x.getMessage(), x);
                last = now() + " 오류 : " + x.getMessage() + " (그때까지 " + sb.toString().trim() + ")";
                plog(-1, t0, who + " · " + shop + " " + d1 + "~" + d2 + " · 오류 " + x.getMessage() + " · " + sb.toString().trim());
            } finally {
                state = "";
                busy.set(false);
            }
        });
        json(res, 200, PosJson.map("ok", 1));
    }

    // ------------------------------------------------------------------ 지우기
    long del(String kd, String shop, String d1, String d2) {
        state = name(kd) + " 지우는 중";
        long n = 0;
        switch (kd) {
            case "sale": {
                while (true) {
                    List<String> nos = jdbc.queryForList("SELECT sale_no FROM sale_h WHERE shop_no = ? AND sale_date BETWEEN ? AND ? LIMIT " + B,
                            String.class, shop, d1, d2);
                    if (nos.isEmpty()) break;
                    String in = qs(nos.size());
                    Object[] a = args(shop, nos);
                    jdbc.update("DELETE FROM sale_d WHERE shop_no = ? AND sale_no IN (" + in + ")", a);
                    jdbc.update("DELETE FROM sale_pay WHERE shop_no = ? AND sale_no IN (" + in + ")", a);
                    n += jdbc.update("DELETE FROM sale_h WHERE shop_no = ? AND sale_no IN (" + in + ")", a);
                    state = "매출 지우는 중 (" + n + "건)";
                    nap();
                }
                jdbc.update("DELETE FROM close_log WHERE shop_no = ? AND sale_date BETWEEN ? AND ?", shop, d1, d2);
                break;
            }
            case "card":
                n += loop("DELETE FROM st_card WHERE shop_no = ? AND appr_date BETWEEN ? AND ? LIMIT 5000", shop, d1, d2);
                n += loop(syncDel("tb_card_appr", "appr_dt"), shop, k(d1), k(d2));
                break;
            case "point":
                n += loop(syncDel("tb_point_hist", "hist_dt"), shop, k(d1), k(d2));
                break;
            case "in": {
                List<String> nos = inNos(shop, d1, d2);
                for (int i = 0; i < nos.size(); i += B) {
                    List<String> p = nos.subList(i, Math.min(nos.size(), i + B));
                    String in = qs(p.size());
                    Object[] a = args(shop, p);
                    jdbc.update("DELETE FROM st_in_d WHERE shop_no = ? AND in_no IN (" + in + ")", a);
                    jdbc.update("DELETE FROM st_in_h WHERE shop_no = ? AND in_no IN (" + in + ")", a);
                    jdbc.update("DELETE FROM sync_row WHERE shop_no = ? AND tbl = 'tb_in_d' AND SUBSTRING_INDEX(row_key, '|', 1) IN (" + in + ")", a);
                    jdbc.update("DELETE FROM sync_row WHERE shop_no = ? AND tbl = 'tb_in_h' AND row_key IN (" + in + ")", a);
                    n += p.size();
                    state = "입고 지우는 중 (" + n + "건)";
                    nap();
                }
                break;
            }
            case "pay":
                n += loop("DELETE FROM st_vendor_pay WHERE shop_no = ? AND pay_dt BETWEEN ? AND ? LIMIT 5000", shop, d1, d2);
                n += loop(syncDel("tb_vendor_pay", "pay_dt"), shop, k(d1), k(d2));
                break;
            default:
        }
        return n;
    }

    /** 기간 안 입고번호 : 통계 표 (st_in_h) + 매장 자료 (sync_row tb_in_h) */
    List<String> inNos(String shop, String d1, String d2) {
        Set<String> s = new LinkedHashSet<>(jdbc.queryForList("SELECT in_no FROM st_in_h WHERE shop_no = ? AND in_dt BETWEEN ? AND ?", String.class, shop, d1, d2));
        s.addAll(jdbc.queryForList(syncSql("row_key", "tb_in_h", "in_dt"), String.class, shop, k(d1), k(d2)));
        return new ArrayList<>(s);
    }

    /** sync_row 의 JSON 날짜 칸 (2026-11-25 … 또는 20261125) 을 yyyymmdd 로 비교 */
    static String dk(String col) {
        return "LEFT(REPLACE(JSON_UNQUOTE(JSON_EXTRACT(data, '$." + col + "')), '-', ''), 8)";
    }
    static String syncSql(String what, String tbl, String col) {
        return "SELECT " + what + " FROM sync_row WHERE shop_no = ? AND tbl = '" + tbl + "' AND " + dk(col) + " BETWEEN ? AND ?";
    }
    static String syncDel(String tbl, String col) {
        return "DELETE FROM sync_row WHERE shop_no = ? AND tbl = '" + tbl + "' AND " + dk(col) + " BETWEEN ? AND ? LIMIT 5000";
    }

    long loop(String sql, Object... a) {
        long n = 0;
        int k;
        do {
            k = jdbc.update(sql, a);
            n += k;
            if (k > 0) nap();
        } while (k >= 5000);
        return n;
    }

    // ------------------------------------------------------------------ 도움
    String check(String shop, String d1, String d2) {
        if (shop == null || shop.trim().isEmpty()) return "매장을 고르세요";
        Integer c = jdbc.queryForObject("SELECT COUNT(*) FROM pos_shop WHERE shop_no = ?", Integer.class, shop);
        if (c == null || c == 0) return "없는 매장 : " + shop;
        LocalDate a, b;
        try { a = LocalDate.parse(d1); b = LocalDate.parse(d2); } catch (RuntimeException e) { return "기간을 2026-01-01 처럼 넣으세요"; }
        if (a.isAfter(b)) return "시작일이 끝일보다 늦습니다";
        return null;
    }

    long cnt(String sql, Object... a) {
        try {
            Long v = jdbc.queryForObject(sql, Long.class, a);
            return v == null ? 0 : v;
        } catch (RuntimeException e) {
            return 0;   // 표가 아직 없으면 (add_*.sql 전) 0
        }
    }
    Object one(String sql, Object... a) {
        try { return jdbc.queryForObject(sql, Object.class, a); } catch (RuntimeException e) { return 0; }
    }

    static String k(String d) { return d.replace("-", ""); }
    static String qs(int n) { return String.join(",", Collections.nCopies(n, "?")); }
    static Object[] args(String shop, List<String> l) {
        Object[] a = new Object[l.size() + 1];
        a[0] = shop;
        for (int i = 0; i < l.size(); i++) a[i + 1] = l.get(i);
        return a;
    }
    static String name(String kd) {
        switch (kd) {
            case "sale": return "매출";
            case "card": return "카드승인";
            case "point": return "포인트이력";
            case "in": return "입고";
            case "pay": return "거래처지급";
            default: return kd;
        }
    }
    static void nap() {
        try { Thread.sleep(100); } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
    }
    static String now() { return com.sens.lush.util.PosConf.now(); }

    void plog(long cnt, long t0, String memo) {
        try {
            if (memo.length() > 190) memo = memo.substring(0, 190);
            jdbc.update("INSERT INTO db_purge_log (kind, cnt, ms, memo) VALUES ('SHOPDEL', ?, ?, ?)", cnt, System.currentTimeMillis() - t0, memo);
        } catch (RuntimeException e) {
            log.warn("db_purge_log 기록 실패 : " + e.getMessage());
        }
    }
}
