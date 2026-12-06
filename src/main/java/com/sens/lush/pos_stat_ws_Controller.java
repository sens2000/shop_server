package com.sens.lush;

import static com.sens.lush.util.PosConf.*;

import com.sens.lush.util.PosJson;
import java.io.IOException;
import java.math.BigDecimal;
import java.util.*;
import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;

/**
 * 본사 통계 [도매현황] (POS DB 패치 41 · 42, 본사 sql/add_ws.sql).
 * <pre>
 *   소매 = sale_h.sale_kind 가 W 가 아닌 매출,  도매 = sale_kind W (도매 출고 · 반품 · 취소)
 *   도매 금액 : tot_amt 출고 금액 (줄 합계), disc_amt 할인, sale_amt 판매 금액 (= 출고 - 할인), ar_amt 외상
 *              받은 돈 = sale_amt - ar_amt
 *   수금 (제품 없이 받은 돈 · 할인) = st_misu_pay (POS tb_misu_pay)
 *   지금 미수 = st_member.misu_amt (POS 가 계산해 보낸 값 = 이월 + 외상 - 수금)
 * </pre>
 */
@Controller
public class pos_stat_ws_Controller extends pos_stat_Base {

    static final String WS = "h.sale_kind = 'W'";
    static final String RT = "IFNULL(h.sale_kind, '') <> 'W'";
    static final String PT = "CASE p.pay_type WHEN 'KR' THEN '현금' WHEN 'TR' THEN '이체' WHEN 'CD' THEN '카드' WHEN 'DC' THEN '할인' ELSE p.pay_type END";

    @GetMapping("/stat/ws")
    public String page(HttpServletRequest req, Model m) {
        Who w = who(req);
        String g = gate(w);
        if (g != null) return g;
        model(m, w, req, "ws", "도매현황");
        return "pos/stat/ws";
    }

    void fail(HttpServletResponse res, Exception e) throws IOException {
        if (e instanceof Denied) json(res, 403, PosJson.map("ok", 0, "err", e.getMessage()));
        else json(res, 200, PosJson.map("ok", 0, "err", "도매 칸 · 표가 없습니다.  sql/add_ws.sql 을 실행하고 관리 화면 /admin/stat 에서 [통계 자료 다시 만들기] 를 눌러 주세요.  ("
                + (e instanceof org.springframework.dao.DataAccessException ? ((org.springframework.dao.DataAccessException) e).getMostSpecificCause().getMessage() : e.getMessage()) + ")"));
    }

    static List<Object> args(Object... a) { return new ArrayList<Object>(Arrays.asList(a)); }

    @GetMapping("/stat/ws.json")
    public void wsJson(@RequestParam(value = "from", defaultValue = "") String from, @RequestParam(value = "to", defaultValue = "") String to,
                       @RequestParam(value = "shop", defaultValue = "") String shop, @RequestParam(value = "view", defaultValue = "slips") String view,
                       HttpServletRequest req, HttpServletResponse res) throws IOException {
        Who w = api(req, res, false);
        if (w == null) return;
        try {
            F f = filter(w, from, to, shop);
            Map<String, Object> out = new LinkedHashMap<>();

            // ---- 요약 : 소매 · 도매 매출 (sale_amt), 도매 출고 · 할인 · 받은 돈 · 외상
            List<Object> a = args(f.d1, f.d2);
            String sw = inList("h.shop_no", f.shops, a);
            Map<String, Object> k = jdbc.queryForMap("SELECT " +
                    "SUM(CASE WHEN " + RT + " THEN h.sale_amt ELSE 0 END) AS retail, " +
                    "SUM(CASE WHEN " + WS + " THEN h.sale_amt ELSE 0 END) AS ws, " +
                    "SUM(CASE WHEN " + WS + " THEN h.tot_amt ELSE 0 END) AS ws_tot, " +
                    "SUM(CASE WHEN " + WS + " THEN h.disc_amt ELSE 0 END) AS ws_dc, " +
                    "SUM(CASE WHEN " + WS + " THEN h.sale_amt - h.ar_amt ELSE 0 END) AS ws_paid, " +
                    "SUM(CASE WHEN " + WS + " THEN h.ar_amt ELSE 0 END) AS ws_ar, " +
                    "SUM(CASE WHEN " + WS + " THEN 1 ELSE 0 END) AS ws_cnt " +
                    "FROM sale_h h WHERE h.sale_date BETWEEN ? AND ? AND " + sw, a.toArray());
            List<Object> ap = args(f.d1, f.d2);
            Map<String, Object> col = jdbc.queryForMap("SELECT SUM(p.amt) AS amt, SUM(p.saleamt) AS dc, COUNT(*) AS cnt FROM st_misu_pay p " +
                    "WHERE p.pay_dt BETWEEN ? AND ? AND " + inList("p.shop_no", f.shops, ap), ap.toArray());
            List<Object> am = new ArrayList<>();
            Map<String, Object> mi = jdbc.queryForMap("SELECT SUM(m.misu_amt) AS misu, SUM(CASE WHEN m.misu_amt <> 0 THEN 1 ELSE 0 END) AS cnt, COUNT(*) AS cust " +
                    "FROM st_member m WHERE m.mem_kind = 'W' AND " + inList("m.shop_no", f.shops, am), am.toArray());
            out.put("kpi", PosJson.map("retail", z0((BigDecimal) k.get("retail")), "ws", z0((BigDecimal) k.get("ws")), "ws_tot", z0((BigDecimal) k.get("ws_tot")),
                    "ws_dc", z0((BigDecimal) k.get("ws_dc")), "ws_paid", z0((BigDecimal) k.get("ws_paid")), "ws_ar", z0((BigDecimal) k.get("ws_ar")),
                    "ws_cnt", k.get("ws_cnt"), "col", z0((BigDecimal) col.get("amt")), "col_dc", z0((BigDecimal) col.get("dc")), "col_cnt", col.get("cnt"),
                    "misu", z0((BigDecimal) mi.get("misu")), "misu_cnt", mi.get("cnt"), "cust", mi.get("cust")));

            // ---- 일별 소매 · 도매
            out.put("daily", jdbc.query("SELECT h.sale_date, SUM(CASE WHEN " + RT + " THEN h.sale_amt ELSE 0 END), SUM(CASE WHEN " + WS + " THEN h.sale_amt ELSE 0 END) " +
                            "FROM sale_h h WHERE h.sale_date BETWEEN ? AND ? AND " + sw + " GROUP BY h.sale_date ORDER BY h.sale_date",
                    (rs, i) -> Arrays.<Object>asList(String.valueOf(rs.getDate(1)), rs.getBigDecimal(2), rs.getBigDecimal(3)), a.toArray()));

            // ---- 거래처별 : 기간 출고 · 할인 · 받은 돈 · 외상 · 수금 + 지금 미수
            boolean multi = f.shops.size() > 1;
            List<Object> ac = args(f.d1, f.d2);
            String s1 = inList("h.shop_no", f.shops, ac);
            ac.add(f.d1);
            ac.add(f.d2);
            String s2 = inList("p.shop_no", f.shops, ac);
            String s3 = inList("m.shop_no", f.shops, ac);
            String cq = "SELECT IFNULL(sh.shop_nm, m.shop_no), m.mem_nm, IFNULL(x.c, 0), IFNULL(x.t, 0), IFNULL(x.dc, 0), IFNULL(x.pd, 0), IFNULL(x.ar, 0), " +
                    "IFNULL(y.pa, 0) + IFNULL(y.ps, 0), m.misu_amt, IFNULL(m.credit_lmt, 0), m.mem_no " +
                    "FROM st_member m LEFT JOIN pos_shop sh ON sh.shop_no = m.shop_no " +
                    "LEFT JOIN (SELECT h.shop_no, h.mem_no, COUNT(*) AS c, SUM(h.tot_amt) AS t, SUM(h.disc_amt) AS dc, SUM(h.sale_amt - h.ar_amt) AS pd, SUM(h.ar_amt) AS ar " +
                    "  FROM sale_h h WHERE " + WS + " AND h.sale_date BETWEEN ? AND ? AND " + s1 + " GROUP BY h.shop_no, h.mem_no) x ON x.shop_no = m.shop_no AND x.mem_no = m.mem_no " +
                    "LEFT JOIN (SELECT p.shop_no, p.mem_no, SUM(p.amt) AS pa, SUM(p.saleamt) AS ps " +
                    "  FROM st_misu_pay p WHERE p.pay_dt BETWEEN ? AND ? AND " + s2 + " GROUP BY p.shop_no, p.mem_no) y ON y.shop_no = m.shop_no AND y.mem_no = m.mem_no " +
                    "WHERE m.mem_kind = 'W' AND " + s3 + " AND (x.c IS NOT NULL OR y.pa IS NOT NULL OR m.misu_amt <> 0) " +
                    "ORDER BY m.misu_amt DESC, IFNULL(x.t, 0) DESC";
            out.put("custs", jdbc.query(cq, (rs, i) -> {
                List<Object> r = new ArrayList<>();
                if (multi) r.add(rs.getString(1));
                r.add(rs.getString(2));
                r.add(rs.getLong(3));
                for (int c = 4; c <= 10; c++) r.add(z0(rs.getBigDecimal(c)));
                return r;
            }, ac.toArray()));
            out.put("multi", multi ? 1 : 0);

            // ---- 더 보기
            if ("slips".equals(view)) {
                // 출고 · 반품 · 수금 (최근 300)
                List<Object> as = args(f.d1, f.d2);
                String w1 = inList("h.shop_no", f.shops, as);
                as.add(f.d1);
                as.add(f.d2);
                String w2 = inList("p.shop_no", f.shops, as);
                String q = "SELECT * FROM (" +
                        "SELECT h.sale_dt AS dt, IFNULL(sh.shop_nm, h.shop_no) AS shop_nm, " +
                        "  CASE WHEN h.cxl_yn = 'Y' THEN '출고(취소됨)' WHEN h.org_sale_no IS NOT NULL AND h.sale_amt < 0 THEN '취소' WHEN h.sale_amt < 0 THEN '반품' ELSE '출고' END AS kind, " +
                        "  IFNULL(m.mem_nm, h.mem_no) AS cust, h.tot_amt AS t, h.disc_amt AS dc, h.sale_amt - h.ar_amt AS pd, h.ar_amt AS ar, h.bef_misu AS bef, h.sale_no AS no " +
                        "  FROM sale_h h LEFT JOIN pos_shop sh ON sh.shop_no = h.shop_no LEFT JOIN st_member m ON m.shop_no = h.shop_no AND m.mem_no = h.mem_no " +
                        "  WHERE " + WS + " AND h.sale_date BETWEEN ? AND ? AND " + w1 +
                        " UNION ALL " +
                        "SELECT IFNULL(p.reg_dt, p.pay_dt), IFNULL(sh.shop_nm, p.shop_no), CONCAT('수금 ', " + PT + "), IFNULL(m.mem_nm, p.mem_no), 0, p.saleamt, p.amt, " +
                        "  -(p.amt + p.saleamt), NULL, CONCAT('PAY-', p.pay_id) " +
                        "  FROM st_misu_pay p LEFT JOIN pos_shop sh ON sh.shop_no = p.shop_no LEFT JOIN st_member m ON m.shop_no = p.shop_no AND m.mem_no = p.mem_no " +
                        "  WHERE p.pay_dt BETWEEN ? AND ? AND " + w2 +
                        ") z ORDER BY z.dt DESC LIMIT 300";
                List<List<Object>> rows = jdbc.query(q, (rs, i) -> {
                    java.sql.Timestamp t = rs.getTimestamp(1);
                    List<Object> r = new ArrayList<>();
                    r.add(t == null ? "" : t.toString().substring(0, 16));
                    if (multi) r.add(rs.getString(2));
                    r.add(rs.getString(3));
                    r.add(rs.getString(4));
                    r.add(z0(rs.getBigDecimal(5)));
                    r.add(z0(rs.getBigDecimal(6)));
                    r.add(z0(rs.getBigDecimal(7)));
                    r.add(z0(rs.getBigDecimal(8)));
                    r.add(rs.getBigDecimal(9) == null ? "" : rs.getBigDecimal(9).toPlainString());
                    r.add(rs.getString(10));
                    return r;
                }, as.toArray());
                List<Map<String, Object>> cols = new ArrayList<>();
                cols.add(col("일시", 0));
                if (multi) cols.add(col("매장", 0));
                cols.add(col("구분", 0));
                cols.add(col("거래처", 0));
                cols.add(col("출고 금액", 1));
                cols.add(col("할인", 1));
                cols.add(col("받은 돈", 1));
                cols.add(col("외상 (미수 +/-)", 1));
                cols.add(col("저장 전 미수", 2));
                cols.add(col("번호", 0));
                out.put("table", PosJson.map("cols", cols, "rows", rows));
            } else if ("item".equals(view)) {
                List<Object> ai = args(f.d1, f.d2);
                String w1 = inList("h.shop_no", f.shops, ai);
                out.put("table", tbl("SELECT d.item_cd, IFNULL(MAX(d.item_nm), ''), COUNT(DISTINCT d.sale_no), SUM(d.qty), SUM(d.amt), ROUND(SUM(d.amt) / NULLIF(SUM(d.qty), 0)) " +
                        "FROM sale_d d JOIN sale_h h ON h.shop_no = d.shop_no AND h.sale_no = d.sale_no " +
                        "WHERE " + WS + " AND h.sale_date BETWEEN ? AND ? AND " + w1 + " GROUP BY d.item_cd ORDER BY SUM(d.amt) DESC LIMIT 300", ai,
                        new String[]{"바코드", "품명", "출고 횟수", "수량", "금액", "평균 단가"}, new int[]{0, 0, 1, 1, 1, 2}));
            } else if ("daily".equals(view) || "month".equals(view)) {
                String g = "daily".equals(view) ? "DATE_FORMAT(h.sale_date, '%Y-%m-%d')" : "DATE_FORMAT(h.sale_date, '%Y-%m')";
                List<Object> ad = args(f.d1, f.d2);
                String w1 = inList("h.shop_no", f.shops, ad);
                out.put("table", tbl("SELECT " + g + ", SUM(CASE WHEN " + RT + " THEN h.sale_amt ELSE 0 END), SUM(CASE WHEN " + WS + " THEN h.sale_amt ELSE 0 END), " +
                        "SUM(h.sale_amt), SUM(CASE WHEN " + WS + " THEN h.disc_amt ELSE 0 END), SUM(CASE WHEN " + WS + " THEN h.ar_amt ELSE 0 END) " +
                        "FROM sale_h h WHERE h.sale_date BETWEEN ? AND ? AND " + w1 + " GROUP BY 1 ORDER BY 1 DESC", ad,
                        new String[]{"daily".equals(view) ? "날짜" : "월", "소매 매출", "도매 매출", "합계", "도매 할인", "도매 외상"}, new int[]{0, 1, 1, 1, 1, 1}));
            } else if ("shop".equals(view)) {
                List<Object> ash = args(f.d1, f.d2);
                String w1 = inList("h.shop_no", f.shops, ash);
                out.put("table", tbl("SELECT CONCAT(h.shop_no, ' ', IFNULL(MAX(s.shop_nm), '')), SUM(CASE WHEN " + RT + " THEN h.sale_amt ELSE 0 END), " +
                        "SUM(CASE WHEN " + WS + " THEN h.sale_amt ELSE 0 END), SUM(h.sale_amt), " +
                        "(SELECT IFNULL(SUM(m.misu_amt), 0) FROM st_member m WHERE m.shop_no = h.shop_no AND m.mem_kind = 'W') " +
                        "FROM sale_h h LEFT JOIN pos_shop s ON s.shop_no = h.shop_no WHERE h.sale_date BETWEEN ? AND ? AND " + w1 +
                        " GROUP BY h.shop_no ORDER BY SUM(h.sale_amt) DESC", ash,
                        new String[]{"매장", "소매 매출", "도매 매출", "합계", "지금 미수"}, new int[]{0, 1, 1, 1, 1}));
            }
            out.put("ok", 1);
            json(res, 200, out);
        } catch (Denied e) {
            fail(res, e);
        } catch (org.springframework.dao.DataAccessException e) {
            fail(res, e);
        }
    }

    static BigDecimal z0(BigDecimal v) { return v == null ? BigDecimal.ZERO : v; }

    static Map<String, Object> col(String t, int n) { return PosJson.map("t", t, "n", n); }

    Map<String, Object> tbl(String sql, List<Object> args, String[] hd, int[] num) {
        final int nc = hd.length;
        List<List<Object>> rows = jdbc.query(sql, (rs, i) -> {
            List<Object> r = new ArrayList<>(nc);
            for (int c = 0; c < nc; c++) r.add(num[c] == 0 ? (rs.getString(c + 1) == null ? "" : rs.getString(c + 1)) : rs.getBigDecimal(c + 1));
            return r;
        }, args.toArray());
        List<Map<String, Object>> cols = new ArrayList<>();
        for (int c = 0; c < nc; c++) cols.add(PosJson.map("t", hd[c], "n", num[c]));
        return PosJson.map("cols", cols, "rows", rows);
    }
}
