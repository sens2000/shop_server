package com.sens.lush;

import static com.sens.lush.util.PosConf.*;

import com.sens.lush.util.PosJson;
import java.io.IOException;
import java.math.BigDecimal;
import java.sql.Date;
import java.time.LocalDate;
import java.util.*;
import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;
import org.springframework.jdbc.core.RowCallbackHandler;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;

/**
 * 본사 통계 [원가 재적용] : 매입 기간의 상품별 입고 평균가 (수량 가중) 를 매출 기간 판매 줄 입고가 (sale_d.inprice) 로 바꾸고
 *   영수증 판매원가 (sale_h.inamt = SUM(inprice × qty)) 를 다시 계산.  매장 아이디는 내 매장만, 그룹 · 본사는 고른 매장 (전체면 볼 수 있는 매장 모두)
 * <pre>
 *   입고 평균가 = ROUND(SUM(st_in_d.qty × cost) / SUM(qty), 0)   (status 'N' 입고, 수량 · 입고가 0 보다 큰 줄)
 *   매입율      = 원가금액 / 정가금액,  정가 = st_item.list_price (없거나 0 이면 st_item.price)
 *   브랜드      = 판매 줄 brand_cd (없으면 상품 brand_cd)
 *   방식 (브랜드마다) : A 입고 평균가 (매입 기간에 입고가 없는 상품의 판매 줄은 그대로)
 *                       R 매입율 : 줄 원가 = ROUND(정가 × 매입율 / 100), 정가가 없으면 판매가 × 매입율 (입고를 안 하는 매장)
 *   POS 매장 DB 는 바꾸지 않음
 *   적용한 영수증은 sale_h.cost_fix = 'Y' : 매장이 다시 보내도 본사 원가를 그대로 둠 (sql/add_costfix.sql)
 * </pre>
 */
@Controller
public class pos_stat_cost_Controller extends pos_stat_Base {

    @GetMapping("/stat/cost")
    public String page(HttpServletRequest req, Model m) {
        Who w = who(req);
        String g = gate(w);
        if (g != null) return g;
        model(m, w, req, "cost", "원가 재적용");
        return "pos/stat/cost";
    }

    /** 브랜드별 적용 전 · 후 : rows = [0 브랜드코드, 1 브랜드, 2 판매수량, 3 정가금액, 4 지금 원가, 5 지금 매입율, 6 입고평균 적용 후 원가, 7 그 매입율, 8 차이,
     *   9 바뀌는 줄, 10 입고 없는 상품, 11 입고수량, 12 입고 매입율, 13 정가 없는 줄의 판매금액 (매입율 방식은 판매가 기준), 14 판매 줄 수,
     *   15 지난번 방식 (A/R), 16 지난번 매입율, 17 지난번 적용일] */
    @GetMapping("/stat/cost.json")
    public void preview(@RequestParam(value = "shop", defaultValue = "") String shop,
                        @RequestParam(value = "in1", defaultValue = "") String in1, @RequestParam(value = "in2", defaultValue = "") String in2,
                        @RequestParam(value = "s1", defaultValue = "") String s1, @RequestParam(value = "s2", defaultValue = "") String s2,
                        HttpServletRequest req, HttpServletResponse res) throws IOException {
        Who w = api(req, res, false);
        if (w == null) return;
        try {
            List<String> shops = shops(w, shop);
            Date[] ip = period(in1, in2, "매입"), sp = period(s1, s2, "매출");
            if (!hasInprice()) throw new Denied("판매원가 칸 (sale_d.inprice · sale_h.inamt) 이 없습니다.  sql/add_salecost.sql 을 먼저 실행하세요");
            String lp = hasLp() ? "IFNULL(NULLIF(i.list_price, 0), IFNULL(i.price, 0))" : "IFNULL(i.price, 0)";
            String bc = "COALESCE(NULLIF(d.brand_cd, ''), i.brand_cd, '')";

            Map<String, Object[]> br = new LinkedHashMap<>();
            Map<String, String> bnm = new HashMap<>();
            List<Object> a = new ArrayList<>();
            String avg = avgSql(shops, ip, a);
            a.add(sp[0]);
            a.add(sp[1]);
            String sw = inList("h.shop_no", shops, a);
            jdbc.query("SELECT " + bc + " AS bc, MAX(NULLIF(d.brand_nm, '')), SUM(d.qty), SUM(" + lp + " * d.qty), SUM(IFNULL(d.inprice, 0) * d.qty), " +
                    "SUM(IFNULL(x.avg_cost, IFNULL(d.inprice, 0)) * d.qty), " +
                    "SUM(CASE WHEN x.avg_cost IS NOT NULL AND x.avg_cost <> IFNULL(d.inprice, 0) THEN 1 ELSE 0 END), " +
                    "COUNT(DISTINCT CASE WHEN x.avg_cost IS NULL THEN d.item_cd END), " +
                    "SUM(CASE WHEN " + lp + " > 0 THEN 0 ELSE IFNULL(d.price, 0) * d.qty END), COUNT(*) " +
                    "FROM sale_d d JOIN sale_h h ON h.shop_no = d.shop_no AND h.sale_no = d.sale_no " +
                    "LEFT JOIN st_item i ON i.shop_no = d.shop_no AND i.item_cd = d.item_cd " +
                    "LEFT JOIN (" + avg + ") x ON x.shop_no = d.shop_no AND x.item_cd = d.item_cd " +
                    "WHERE h.sale_date BETWEEN ? AND ? AND " + sw + " AND d.item_cd NOT IN ('0', '00') GROUP BY 1",
                    (RowCallbackHandler) rs -> {
                        Object[] r = row(br, rs.getString(1));
                        if (rs.getString(2) != null) bnm.put(nz(rs.getString(1)), rs.getString(2));
                        r[2] = nz0(rs.getBigDecimal(3)); r[3] = nz0(rs.getBigDecimal(4)); r[4] = nz0(rs.getBigDecimal(5));
                        r[6] = nz0(rs.getBigDecimal(6)); r[9] = rs.getLong(7); r[10] = rs.getLong(8);
                        r[13] = nz0(rs.getBigDecimal(9)); r[14] = rs.getLong(10);
                    }, a.toArray());
            // 매입 기간 입고 (브랜드 = 상품 brand_cd)
            List<Object> pa = new ArrayList<Object>(Arrays.asList(ip[0], ip[1]));
            String pw = inList("ih.shop_no", shops, pa);
            jdbc.query("SELECT IFNULL(i.brand_cd, ''), SUM(id.qty), SUM(id.qty * id.cost), SUM(" + lp + " * id.qty) FROM st_in_d id " +
                    "JOIN st_in_h ih ON ih.shop_no = id.shop_no AND ih.in_no = id.in_no " +
                    "LEFT JOIN st_item i ON i.shop_no = id.shop_no AND i.item_cd = id.item_cd " +
                    "WHERE ih.status = 'N' AND ih.in_dt BETWEEN ? AND ? AND " + pw + " AND id.qty > 0 AND id.cost > 0 GROUP BY 1",
                    (RowCallbackHandler) rs -> {
                        Object[] r = row(br, rs.getString(1));
                        r[11] = nz0(rs.getBigDecimal(2));
                        r[12] = rate(nz0(rs.getBigDecimal(3)), nz0(rs.getBigDecimal(4)));
                    }, pa.toArray());
            // 브랜드 이름 : 매장이 올린 tb_brand
            try {
                List<Object> na = new ArrayList<>();
                jdbc.query("SELECT JSON_UNQUOTE(JSON_EXTRACT(data, '$.brand_cd')), JSON_UNQUOTE(JSON_EXTRACT(data, '$.brand_nm')) FROM sync_row WHERE " +
                        inList("shop_no", shops, na) + " AND tbl = 'tb_brand' AND del_yn = 'N'", (RowCallbackHandler) rs -> {
                            String v = rs.getString(2);
                            if (v != null && !v.isEmpty() && !"null".equals(v)) bnm.putIfAbsent(nz(rs.getString(1)), v);
                        }, na.toArray());
            } catch (Exception ignored) { }
            // 지난번 적용한 방식 · 매입율 (st_cost_rate, 고른 매장 중 가장 최근)
            Map<String, Object[]> saved = new HashMap<>();
            try {
                List<Object> ra = new ArrayList<>();
                jdbc.query("SELECT brand_cd, mode, rate, DATE_FORMAT(upd_dt, '%Y-%m-%d') FROM st_cost_rate WHERE " + inList("shop_no", shops, ra) +
                        " ORDER BY upd_dt", (RowCallbackHandler) rs -> saved.put(nz(rs.getString(1)),
                        new Object[]{rs.getString(2), rs.getBigDecimal(3), rs.getString(4)}), ra.toArray());
            } catch (Exception ignored) { }   // add_cost_rate.sql 전
            List<Object[]> rows = new ArrayList<>();
            for (Map.Entry<String, Object[]> e : br.entrySet()) {
                Object[] r = e.getValue();
                r[0] = e.getKey();
                r[1] = e.getKey().isEmpty() ? "(브랜드 없음)" : bnm.getOrDefault(e.getKey(), e.getKey());
                BigDecimal lst = (BigDecimal) r[3], cur = (BigDecimal) r[4], nw = (BigDecimal) r[6];
                r[5] = rate(cur, lst);
                r[7] = rate(nw, lst);
                r[8] = nw.subtract(cur);
                Object[] sv = saved.get(e.getKey());
                if (sv != null) { r[15] = sv[0]; r[16] = sv[1]; r[17] = sv[2]; }
                rows.add(r);
            }
            rows.sort((x, y) -> String.valueOf(x[1]).compareTo(String.valueOf(y[1])));
            // PosJson 은 배열 (Object[]) 을 못 쓰므로 List 로
            List<List<Object>> out = new ArrayList<>();
            for (Object[] r : rows) out.add(Arrays.asList(r));
            json(res, 200, PosJson.map("ok", 1, "rows", out));
        } catch (Denied e) {
            json(res, 200, PosJson.map("ok", 0, "err", e.getMessage()));
        }
    }

    /** 적용 : brands = "b:코드" 를 탭으로 이음 ("b:" = 브랜드 없음) */
    @PostMapping("/stat/cost/apply")
    public void apply(@RequestParam(value = "shop", defaultValue = "") String shop,
                      @RequestParam("in1") String in1, @RequestParam("in2") String in2, @RequestParam("s1") String s1, @RequestParam("s2") String s2,
                      @RequestParam(value = "brands", defaultValue = "") String brands,
                      HttpServletRequest req, HttpServletResponse res) throws IOException {
        Who w = api(req, res, true);
        if (w == null) return;
        try {
            List<String> shops = shops(w, shop);
            Date[] ip = period(in1, in2, "매입"), sp = period(s1, s2, "매출");
            if (!hasInprice()) throw new Denied("판매원가 칸이 없습니다 (sql/add_salecost.sql)");
            // brands : "b:A::코드" (입고 평균가) 또는 "b:R:45.5:코드" (정가 × 매입율 %) 를 탭으로 이음.  코드 "" = 브랜드 없음
            List<String> avgB = new ArrayList<>();
            Map<BigDecimal, List<String>> rateB = new TreeMap<>();
            List<Object[]> save = new ArrayList<>();   // 브랜드, 방식, 매입율 → st_cost_rate (다음에 불러옴)
            for (String tk : brands.split("\t", -1)) {
                if (!tk.startsWith("b:")) continue;
                String[] p = tk.substring(2).split(":", 3);
                if (p.length < 3) continue;
                if ("A".equals(p[0])) {
                    avgB.add(p[2]);
                    BigDecimal ar = null;
                    try { ar = new BigDecimal(p[1].trim()).setScale(2, java.math.RoundingMode.HALF_UP); } catch (RuntimeException ignored) { }
                    save.add(new Object[]{p[2], "A", ar});
                }
                else if ("R".equals(p[0])) {
                    BigDecimal rt;
                    try { rt = new BigDecimal(p[1].trim()).setScale(2, java.math.RoundingMode.HALF_UP); } catch (RuntimeException e) { throw new Denied("매입율이 숫자가 아닙니다 : " + p[1]); }
                    if (rt.signum() <= 0 || rt.compareTo(BigDecimal.valueOf(200)) > 0) throw new Denied("매입율은 0 보다 크고 200 이하로 넣으세요 : " + rt);
                    rateB.computeIfAbsent(rt, k -> new ArrayList<>()).add(p[2]);
                    save.add(new Object[]{p[2], "R", rt});
                }
            }
            if (avgB.isEmpty() && rateB.isEmpty()) throw new Denied("적용할 브랜드를 고르세요");
            String bc = "COALESCE(NULLIF(d.brand_cd, ''), i.brand_cd, '')";
            String lp = hasLp() ? "IFNULL(NULLIF(i.list_price, 0), IFNULL(i.price, 0))" : "IFNULL(i.price, 0)";
            if (!col("sale_h", "cost_fix")) throw new Denied("원가 지킴 칸 (sale_h.cost_fix) 이 없습니다.  sql/add_costfix.sql 을 먼저 실행하세요");
            int lines = 0;

            // A) 입고 평균가 브랜드
            if (!avgB.isEmpty()) {
                // 이 영수증들은 매장이 다시 보내도 본사 원가를 그대로 둠 (pos_api 의 saveSale 이 cost_fix = 'Y' 를 봄)
                List<Object> m = new ArrayList<>();
                String avgM = avgSql(shops, ip, m);
                m.add(sp[0]);
                m.add(sp[1]);
                String swM = inList("h.shop_no", shops, m);
                String bwM = inList(bc, avgB, m);
                jdbc.update("UPDATE sale_h h JOIN sale_d d ON d.shop_no = h.shop_no AND d.sale_no = h.sale_no " +
                        "LEFT JOIN st_item i ON i.shop_no = d.shop_no AND i.item_cd = d.item_cd " +
                        "JOIN (" + avgM + ") x ON x.shop_no = d.shop_no AND x.item_cd = d.item_cd " +
                        "SET h.cost_fix = 'Y' WHERE h.sale_date BETWEEN ? AND ? AND " + swM + " AND " + bwM, m.toArray());
                List<Object> a = new ArrayList<>();
                String avg = avgSql(shops, ip, a);
                a.add(sp[0]);
                a.add(sp[1]);
                String sw = inList("h.shop_no", shops, a);
                String bw = inList(bc, avgB, a);
                lines += jdbc.update("UPDATE sale_d d JOIN sale_h h ON h.shop_no = d.shop_no AND h.sale_no = d.sale_no " +
                        "LEFT JOIN st_item i ON i.shop_no = d.shop_no AND i.item_cd = d.item_cd " +
                        "JOIN (" + avg + ") x ON x.shop_no = d.shop_no AND x.item_cd = d.item_cd " +
                        "SET d.inprice = x.avg_cost " +
                        "WHERE h.sale_date BETWEEN ? AND ? AND " + sw + " AND " + bw + " AND IFNULL(d.inprice, 0) <> x.avg_cost", a.toArray());
            }
            // R) 매입율 브랜드 : 줄 원가 = ROUND(정가 × 매입율 / 100) (정가가 없으면 판매가), 매입율이 같은 브랜드끼리 한 번에
            for (Map.Entry<BigDecimal, List<String>> e : rateB.entrySet()) {
                List<Object> m = new ArrayList<Object>(Arrays.asList(sp[0], sp[1]));
                String swM = inList("h.shop_no", shops, m);
                String bwM = inList(bc, e.getValue(), m);
                jdbc.update("UPDATE sale_h h JOIN sale_d d ON d.shop_no = h.shop_no AND d.sale_no = h.sale_no " +
                        "LEFT JOIN st_item i ON i.shop_no = d.shop_no AND i.item_cd = d.item_cd " +
                        "SET h.cost_fix = 'Y' WHERE h.sale_date BETWEEN ? AND ? AND " + swM + " AND " + bwM + " AND d.item_cd NOT IN ('0', '00')", m.toArray());
                List<Object> a = new ArrayList<>();
                a.add(e.getKey());
                a.add(sp[0]);
                a.add(sp[1]);
                String sw = inList("h.shop_no", shops, a);
                String bw = inList(bc, e.getValue(), a);
                lines += jdbc.update("UPDATE sale_d d JOIN sale_h h ON h.shop_no = d.shop_no AND h.sale_no = d.sale_no " +
                        "LEFT JOIN st_item i ON i.shop_no = d.shop_no AND i.item_cd = d.item_cd " +
                        "SET d.inprice = ROUND(CASE WHEN " + lp + " > 0 THEN " + lp + " ELSE IFNULL(d.price, 0) END * ? / 100, 0) " +
                        "WHERE h.sale_date BETWEEN ? AND ? AND " + sw + " AND " + bw + " AND d.item_cd NOT IN ('0', '00')", a.toArray());
            }

            // 2) 영수증 판매원가 (매출 기간 영수증 모두 다시 계산)
            List<Object> b = new ArrayList<Object>(Arrays.asList(sp[0], sp[1]));
            String sw2 = inList("x.shop_no", shops, b);
            int rcpt = jdbc.update("UPDATE sale_h h JOIN (SELECT d.shop_no, d.sale_no, SUM(IFNULL(d.inprice, 0) * d.qty) AS amt FROM sale_d d " +
                    "JOIN sale_h x ON x.shop_no = d.shop_no AND x.sale_no = d.sale_no WHERE x.sale_date BETWEEN ? AND ? AND " + sw2 +
                    " GROUP BY d.shop_no, d.sale_no) s ON s.shop_no = h.shop_no AND s.sale_no = h.sale_no SET h.inamt = s.amt WHERE IFNULL(h.inamt, 0) <> s.amt", b.toArray());
            // 브랜드별 방식 · 매입율 저장 (매장마다) : 다음 조회 때 기본값
            try {
                List<Object[]> sa = new ArrayList<>();
                for (String sh : shops) for (Object[] s : save) sa.add(new Object[]{sh, s[0], s[1], s[2], w.id});
                jdbc.batchUpdate("INSERT INTO st_cost_rate (shop_no, brand_cd, mode, rate, user_id, upd_dt) VALUES (?,?,?,?,?,NOW()) " +
                        "ON DUPLICATE KEY UPDATE mode = VALUES(mode), rate = VALUES(rate), user_id = VALUES(user_id), upd_dt = NOW()", sa);
            } catch (Exception ex) {
                org.apache.commons.logging.LogFactory.getLog(getClass()).warn("매입율 저장 건너뜀 (sql/add_cost_rate.sql 실행 필요) : " + ex.getMessage());
            }
            StringBuilder rm = new StringBuilder();
            for (Map.Entry<BigDecimal, List<String>> e : rateB.entrySet()) rm.append(' ').append(e.getKey().toPlainString()).append("%×").append(e.getValue().size());
            logAct(w.id, "COST", "원가 재적용 매장 " + String.join(",", shops) + " 매입 " + ip[0] + "~" + ip[1] + " 매출 " + sp[0] + "~" + sp[1] +
                    " 입고평균 브랜드 " + avgB.size() + "개 · 매입율" + (rm.length() == 0 ? " 없음" : rm.toString()) + " · 줄 " + lines + " · 영수증 " + rcpt, req);
            json(res, 200, PosJson.map("ok", 1, "lines", lines, "rcpt", rcpt));
        } catch (Denied e) {
            json(res, 200, PosJson.map("ok", 0, "err", e.getMessage()));
        }
    }

    // ------------------------------------------------------------------ 도움
    /** 상품별 입고 평균가 (매장 · 상품) */
    String avgSql(List<String> shops, Date[] ip, List<Object> a) {
        a.add(ip[0]);
        a.add(ip[1]);
        return "SELECT id.shop_no, id.item_cd, ROUND(SUM(id.qty * id.cost) / SUM(id.qty), 0) AS avg_cost FROM st_in_d id " +
                "JOIN st_in_h ih ON ih.shop_no = id.shop_no AND ih.in_no = id.in_no " +
                "WHERE ih.status = 'N' AND ih.in_dt BETWEEN ? AND ? AND " + inList("ih.shop_no", shops, a) + " AND id.qty > 0 AND id.cost > 0 " +
                "GROUP BY id.shop_no, id.item_cd";
    }

    List<String> shops(Who w, String shop) {
        String s = shop == null ? "" : shop.trim();
        if (s.isEmpty()) return w.shops;
        if (!w.shops.contains(s)) throw new Denied("볼 수 없는 매장입니다");
        return Collections.singletonList(s);
    }

    static Date[] period(String d1, String d2, String nm) {
        LocalDate a, b;
        try { a = LocalDate.parse(d1); b = LocalDate.parse(d2); } catch (RuntimeException e) { throw new Denied(nm + " 기간을 넣으세요"); }
        if (a.isAfter(b)) throw new Denied(nm + " 기간 : 시작일이 끝일보다 늦습니다");
        if (b.toEpochDay() - a.toEpochDay() > 400) throw new Denied(nm + " 기간은 400일까지입니다");
        return new Date[]{Date.valueOf(a), Date.valueOf(b)};
    }

    static Object[] row(Map<String, Object[]> br, String k) {
        return br.computeIfAbsent(k == null ? "" : k, x -> {
            Object[] r = new Object[18];
            r[2] = r[3] = r[4] = r[6] = r[8] = r[11] = r[13] = BigDecimal.ZERO;
            r[9] = 0L;
            r[10] = 0L;
            r[14] = 0L;
            return r;
        });
    }

    static BigDecimal rate(BigDecimal a, BigDecimal b) {
        if (b == null || b.signum() == 0) return null;
        return a.multiply(BigDecimal.valueOf(100)).divide(b, 2, java.math.RoundingMode.HALF_UP);
    }

    static BigDecimal nz0(BigDecimal v) { return v == null ? BigDecimal.ZERO : v; }

    private volatile Boolean lpOk, ipOk;

    boolean hasLp() {
        if (lpOk == null) lpOk = col("st_item", "list_price");
        return lpOk;
    }

    boolean hasInprice() {
        if (ipOk == null || !ipOk) ipOk = col("sale_d", "inprice") && col("sale_h", "inamt");
        return ipOk;
    }

    boolean col(String t, String c) {
        try {
            Integer n = jdbc.queryForObject("SELECT COUNT(*) FROM information_schema.COLUMNS WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = ? AND COLUMN_NAME = ?",
                    Integer.class, t, c);
            return n != null && n > 0;
        } catch (Exception e) {
            return false;
        }
    }
}
