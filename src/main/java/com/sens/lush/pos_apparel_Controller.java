package com.sens.lush;

import static com.sens.lush.util.PosConf.*;

import com.sens.lush.util.PosJson;
import java.io.IOException;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.Date;
import java.time.LocalDate;
import java.util.*;
import javax.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowCallbackHandler;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;

/**
 * 의류 매장 본사 보고서 : 품번별 · 컬러 × 사이즈 (판매 · 재고 · 판매율) · 판매사원별 매출 · 리베이트
 *   자료 : sale_h · sale_d (매출),  m_item (SKU 품번 · 컬러 · 사이즈),  m_style,  m_stock,  m_rebate_rule  (sql/add_apparel.sql)
 */
@Controller
public class pos_apparel_Controller {

    @Autowired @Qualifier("jdbcSensdb") private JdbcTemplate jdbc;

    @GetMapping("/admin/apparel")
    public String page(@RequestParam(value = "view", defaultValue = "style") String view,
                       @RequestParam(value = "from", defaultValue = "") String from,
                       @RequestParam(value = "to", defaultValue = "") String to,
                       @RequestParam(value = "shop", defaultValue = "") String shop,
                       @RequestParam(value = "style", defaultValue = "") String style, Model model) {
        LocalDate today = LocalDate.now(KST);
        if (!from.matches("\\d{4}-\\d{2}-\\d{2}")) from = today.withDayOfMonth(1).toString();
        if (!to.matches("\\d{4}-\\d{2}-\\d{2}")) to = today.toString();
        if (!Arrays.asList("style", "matrix", "staff").contains(view)) view = "style";
        model.addAttribute("view", view);
        model.addAttribute("from", from);
        model.addAttribute("to", to);
        model.addAttribute("shop", shop);
        model.addAttribute("style", style);
        model.addAttribute("shops", jdbc.queryForList("SELECT shop_no, shop_nm FROM pos_shop ORDER BY shop_no"));
        boolean ready;
        try {
            jdbc.queryForObject("SELECT COUNT(*) FROM m_style", Integer.class);
            ready = true;
        } catch (Exception e) {
            ready = false;
        }
        model.addAttribute("ready", ready);
        return "pos/apparel";
    }

    /** 품번별 : 판매 수량 · 매출 · 재고 · 판매율 (매장 전체 또는 한 매장) */
    @GetMapping("/admin/apparel/style.json")
    public void styleJson(@RequestParam("from") String from, @RequestParam("to") String to,
                          @RequestParam(value = "shop", defaultValue = "") String shop, HttpServletResponse res) throws IOException {
        String sw = shop.isEmpty() ? "" : " AND h.shop_no = ?";
        String kw = shop.isEmpty() ? "" : " AND k.shop_no = ?";
        String tw = shop.isEmpty() ? "" : " WHERE s.shop_no = ?";
        Map<String, Map<String, Object>> m = new LinkedHashMap<>();
        // 품번 정보 (매장마다 같은 품번이면 하나로)
        jdbc.query("SELECT s.style_cd, MAX(s.style_nm), MAX(s.season), MAX(s.cat_nm), MAX(s.brand_cd), MAX(s.price), COUNT(DISTINCT s.shop_no) " +
                "FROM m_style s" + tw + " GROUP BY s.style_cd", (RowCallbackHandler) rs -> {
                    Map<String, Object> r = row(m, rs.getString(1));
                    r.put("style_nm", nz(rs.getString(2)));
                    r.put("season", nz(rs.getString(3)));
                    r.put("cat_nm", nz(rs.getString(4)));
                    r.put("brand_cd", nz(rs.getString(5)));
                    r.put("price", rs.getBigDecimal(6));
                    r.put("shops", rs.getInt(7));
                }, args(shop));
        // 기간 판매
        List<Object> a = new ArrayList<>(Arrays.asList(Date.valueOf(from), Date.valueOf(to)));
        if (!shop.isEmpty()) a.add(shop);
        jdbc.query("SELECT i.style_cd, SUM(d.qty), SUM(d.amt), COUNT(DISTINCT d.shop_no, d.sale_no) FROM sale_d d " +
                "JOIN sale_h h ON h.shop_no = d.shop_no AND h.sale_no = d.sale_no " +
                "JOIN m_item i ON i.shop_no = d.shop_no AND i.item_cd = d.item_cd " +
                "WHERE h.sale_date BETWEEN ? AND ?" + sw + " AND i.style_cd IS NOT NULL GROUP BY i.style_cd", (RowCallbackHandler) rs -> {
                    Map<String, Object> r = row(m, rs.getString(1));
                    r.put("qty", rs.getLong(2));
                    r.put("amt", rs.getBigDecimal(3));
                    r.put("cnt", rs.getLong(4));
                }, a.toArray());
        // 지금 재고
        jdbc.query("SELECT i.style_cd, SUM(GREATEST(k.qty, 0)) FROM m_stock k JOIN m_item i ON i.shop_no = k.shop_no AND i.item_cd = k.item_cd " +
                "WHERE i.style_cd IS NOT NULL" + kw + " GROUP BY i.style_cd", (RowCallbackHandler) rs -> {
                    row(m, rs.getString(1)).put("stock", rs.getLong(2));
                }, args(shop));
        List<Map<String, Object>> rows = new ArrayList<>();
        for (Map<String, Object> r : m.values()) {
            long q = ((Number) r.getOrDefault("qty", 0L)).longValue();
            long st = ((Number) r.getOrDefault("stock", 0L)).longValue();
            r.putIfAbsent("qty", 0L);
            r.putIfAbsent("amt", BigDecimal.ZERO);
            r.putIfAbsent("stock", 0L);
            r.put("rate", q > 0 && q + st > 0 ? Math.round(q * 1000.0 / (q + st)) / 10.0 : 0);
            rows.add(r);
        }
        rows.sort((x, y) -> ((BigDecimal) y.get("amt")).compareTo((BigDecimal) x.get("amt")));
        json(res, 200, PosJson.map("rows", rows));
    }

    /** 품번 하나 : 컬러 × 사이즈 판매 · 재고 · 판매율 + 매장별 */
    @GetMapping("/admin/apparel/matrix.json")
    public void matrixJson(@RequestParam("style") String style, @RequestParam("from") String from, @RequestParam("to") String to,
                           @RequestParam(value = "shop", defaultValue = "") String shop, HttpServletResponse res) throws IOException {
        String iw = shop.isEmpty() ? "" : " AND i.shop_no = ?";
        List<Object> a1 = new ArrayList<>(Collections.singletonList(style));
        if (!shop.isEmpty()) a1.add(shop);
        // 사이즈 순서 : 사이즈 그룹 → 그 밖의 사이즈
        List<String> sizes = new ArrayList<>();
        List<String> grp = jdbc.queryForList("SELECT g.sizes FROM m_style s JOIN m_size_grp g ON g.shop_no = s.shop_no AND g.grp_cd = s.size_grp " +
                "WHERE s.style_cd = ? LIMIT 1", String.class, style);
        if (!grp.isEmpty()) for (String z : grp.get(0).split(",")) if (!z.trim().isEmpty()) sizes.add(z.trim());
        Map<String, String> colorNm = new LinkedHashMap<>();
        Map<String, long[]> cell = new HashMap<>();   // color|size → {판매, 재고}
        List<Object> a2 = new ArrayList<>(Arrays.asList(Date.valueOf(from), Date.valueOf(to), style));
        if (!shop.isEmpty()) a2.add(shop);
        jdbc.query("SELECT IFNULL(i.color_cd, ''), IFNULL(i.size_cd, ''), SUM(d.qty) FROM sale_d d " +
                "JOIN sale_h h ON h.shop_no = d.shop_no AND h.sale_no = d.sale_no " +
                "JOIN m_item i ON i.shop_no = d.shop_no AND i.item_cd = d.item_cd " +
                "WHERE h.sale_date BETWEEN ? AND ? AND i.style_cd = ?" + iw + " GROUP BY 1, 2", (RowCallbackHandler) rs -> {
                    cell.computeIfAbsent(rs.getString(1) + "|" + rs.getString(2), k -> new long[2])[0] += rs.getLong(3);
                    colorNm.putIfAbsent(rs.getString(1), rs.getString(1));
                    if (!sizes.contains(rs.getString(2))) sizes.add(rs.getString(2));
                }, a2.toArray());
        jdbc.query("SELECT IFNULL(i.color_cd, ''), IFNULL(i.size_cd, ''), SUM(GREATEST(IFNULL(k.qty, 0), 0)) FROM m_item i " +
                "LEFT JOIN m_stock k ON k.shop_no = i.shop_no AND k.item_cd = i.item_cd WHERE i.style_cd = ?" + iw + " GROUP BY 1, 2",
                (RowCallbackHandler) rs -> {
                    cell.computeIfAbsent(rs.getString(1) + "|" + rs.getString(2), k -> new long[2])[1] += rs.getLong(3);
                    colorNm.putIfAbsent(rs.getString(1), rs.getString(1));
                    if (!sizes.contains(rs.getString(2))) sizes.add(rs.getString(2));
                }, a1.toArray());
        // 컬러 이름 · 순서
        Map<String, Integer> sort = new HashMap<>();
        jdbc.query("SELECT color_cd, MAX(color_nm), MIN(sort_no) FROM m_color GROUP BY color_cd", (RowCallbackHandler) rs -> {
            if (colorNm.containsKey(rs.getString(1))) {
                colorNm.put(rs.getString(1), rs.getString(2));
                sort.put(rs.getString(1), rs.getInt(3));
            }
        });
        List<String> colors = new ArrayList<>(colorNm.keySet());
        colors.sort(Comparator.comparingInt((String c) -> sort.getOrDefault(c, 9999)).thenComparing(c -> c));
        List<Map<String, Object>> rows = new ArrayList<>();
        for (String c : colors) {
            Map<String, Object> r = new LinkedHashMap<>();
            r.put("color", colorNm.get(c));
            long ts = 0, tk = 0;
            for (int z = 0; z < sizes.size(); z++) {
                long[] v = cell.get(c + "|" + sizes.get(z));
                if (v == null) continue;
                r.put("s" + z, v[0]);
                r.put("k" + z, v[1]);
                r.put("r" + z, v[0] > 0 && v[0] + v[1] > 0 ? Math.round(v[0] * 100.0 / (v[0] + v[1])) : 0);
                ts += v[0];
                tk += v[1];
            }
            r.put("s_tot", ts);
            r.put("k_tot", tk);
            r.put("r_tot", ts > 0 && ts + tk > 0 ? Math.round(ts * 100.0 / (ts + tk)) : 0);
            rows.add(r);
        }
        // 매장별
        List<Object> a3 = new ArrayList<>(Arrays.asList(Date.valueOf(from), Date.valueOf(to), style, style));
        List<Map<String, Object>> byShop = jdbc.query(
                "SELECT p.shop_no, p.shop_nm, " +
                "(SELECT IFNULL(SUM(d.qty), 0) FROM sale_d d JOIN sale_h h ON h.shop_no = d.shop_no AND h.sale_no = d.sale_no " +
                " JOIN m_item i ON i.shop_no = d.shop_no AND i.item_cd = d.item_cd WHERE d.shop_no = p.shop_no AND h.sale_date BETWEEN ? AND ? AND i.style_cd = ?) AS sold, " +
                "(SELECT IFNULL(SUM(GREATEST(k.qty, 0)), 0) FROM m_stock k JOIN m_item i ON i.shop_no = k.shop_no AND i.item_cd = k.item_cd " +
                " WHERE k.shop_no = p.shop_no AND i.style_cd = ?) AS stock FROM pos_shop p ORDER BY p.shop_no",
                (rs, n) -> {
                    Map<String, Object> r = new LinkedHashMap<>();
                    r.put("shop_no", rs.getString(1));
                    r.put("shop_nm", rs.getString(2));
                    r.put("sold", rs.getLong(3));
                    r.put("stock", rs.getLong(4));
                    return r;
                }, a3.toArray());
        byShop.removeIf(r -> ((Number) r.get("sold")).longValue() == 0 && ((Number) r.get("stock")).longValue() == 0);
        List<Map<String, Object>> info = jdbc.queryForList("SELECT style_cd, MAX(style_nm) AS style_nm, MAX(season) AS season, MAX(price) AS price " +
                "FROM m_style WHERE style_cd = ? GROUP BY style_cd", style);
        json(res, 200, PosJson.map("sizes", sizes, "rows", rows, "shops", byShop, "info", info.isEmpty() ? null : info.get(0)));
    }

    /** 판매사원별 : 영수증 · 수량 · 매출 · 리베이트 (매장의 리베이트 규칙 m_rebate_rule 로 계산, POS 와 같은 규칙) */
    @GetMapping("/admin/apparel/staff.json")
    public void staffJson(@RequestParam("from") String from, @RequestParam("to") String to,
                          @RequestParam(value = "shop", defaultValue = "") String shop, HttpServletResponse res) throws IOException {
        // 규칙 (매장별)
        Map<String, List<Map<String, Object>>> rules = new HashMap<>();
        for (Map<String, Object> r : jdbc.queryForList("SELECT shop_no, target_type, UPPER(IFNULL(target_cd, '')) AS target_cd, IFNULL(staff_id, '') AS staff_id, " +
                "rate, fix_amt, from_dt, to_dt FROM m_rebate_rule WHERE use_yn = 'Y' ORDER BY shop_no, rule_id"))
            rules.computeIfAbsent((String) r.get("shop_no"), k -> new ArrayList<>()).add(r);
        String sw = shop.isEmpty() ? "" : " AND h.shop_no = ?";
        List<Object> a = new ArrayList<>(Arrays.asList(Date.valueOf(from), Date.valueOf(to)));
        if (!shop.isEmpty()) a.add(shop);
        Map<String, Map<String, Object>> sum = new LinkedHashMap<>();
        Map<String, Set<String>> rcpt = new HashMap<>();
        jdbc.query("SELECT h.shop_no, IFNULL(p.shop_nm, h.shop_no), IFNULL(h.staff_id, ''), h.sale_no, h.sale_date, d.qty, d.amt, " +
                "UPPER(IFNULL(i.style_cd, '')), UPPER(IFNULL(i.brand_cd, IFNULL(d.brand_cd, ''))), UPPER(IFNULL(s.cat_nm, '')) " +
                "FROM sale_h h JOIN sale_d d ON d.shop_no = h.shop_no AND d.sale_no = h.sale_no " +
                "LEFT JOIN pos_shop p ON p.shop_no = h.shop_no " +
                "LEFT JOIN m_item i ON i.shop_no = d.shop_no AND i.item_cd = d.item_cd " +
                "LEFT JOIN m_style s ON s.shop_no = i.shop_no AND s.style_cd = i.style_cd " +
                "WHERE h.sale_date BETWEEN ? AND ?" + sw, (RowCallbackHandler) rs -> {
                    String sh = rs.getString(1), staff = rs.getString(3);
                    String key = sh + "|" + staff;
                    Map<String, Object> r = sum.computeIfAbsent(key, k -> {
                        Map<String, Object> x = new LinkedHashMap<>();
                        x.put("shop_no", sh);
                        try { x.put("shop_nm", rs.getString(2)); } catch (Exception e) { x.put("shop_nm", sh); }
                        x.put("staff_id", staff.isEmpty() ? "(판매사원 없음)" : staff);
                        x.put("cnt", 0L); x.put("qty", 0L); x.put("amt", BigDecimal.ZERO); x.put("rebate", BigDecimal.ZERO);
                        return x;
                    });
                    rcpt.computeIfAbsent(key, k -> new HashSet<>()).add(rs.getString(4));
                    long q = rs.getLong(6);
                    BigDecimal amt = rs.getBigDecimal(7) == null ? BigDecimal.ZERO : rs.getBigDecimal(7);
                    r.put("qty", (Long) r.get("qty") + q);
                    r.put("amt", ((BigDecimal) r.get("amt")).add(amt));
                    if (!staff.isEmpty()) {
                        Map<String, Object> best = bestRule(rules.get(sh), staff, rs.getDate(5), rs.getString(8), rs.getString(9), rs.getString(10));
                        if (best != null) {
                            BigDecimal reb = amt.multiply((BigDecimal) best.get("rate")).divide(BigDecimal.valueOf(100), 4, RoundingMode.HALF_UP)
                                    .add(((BigDecimal) best.get("fix_amt")).multiply(BigDecimal.valueOf(q))).setScale(0, RoundingMode.HALF_UP);
                            r.put("rebate", ((BigDecimal) r.get("rebate")).add(reb));
                        }
                    }
                }, a.toArray());
        List<Map<String, Object>> rows = new ArrayList<>(sum.values());
        for (Map<String, Object> r : rows) r.put("cnt", (long) rcpt.get(r.get("shop_no") + "|" + ("(판매사원 없음)".equals(r.get("staff_id")) ? "" : r.get("staff_id"))).size());
        rows.sort((x, y) -> ((BigDecimal) y.get("amt")).compareTo((BigDecimal) x.get("amt")));
        json(res, 200, PosJson.map("rows", rows, "rule_shops", rules.size()));
    }

    /** 품번 40 > 브랜드 30 > 복종 20 > 전체 10, 사원 지정 +5  (POS w_rebate 와 같음) */
    static Map<String, Object> bestRule(List<Map<String, Object>> rs, String staff, java.sql.Date day, String style, String brand, String cat) {
        if (rs == null) return null;
        Map<String, Object> best = null;
        int bs = 0;
        for (Map<String, Object> r : rs) {
            String st = (String) r.get("staff_id");
            if (!st.isEmpty() && !st.equals(staff)) continue;
            java.sql.Date f = (java.sql.Date) r.get("from_dt"), t = (java.sql.Date) r.get("to_dt");
            if (f != null && day.before(f)) continue;
            if (t != null && day.after(t)) continue;
            String tc = (String) r.get("target_cd");
            int score;
            switch ((String) r.get("target_type")) {
                case "S": if (!tc.equals(style)) continue; score = 40; break;
                case "B": if (!tc.equals(brand)) continue; score = 30; break;
                case "C": if (!tc.equals(cat)) continue; score = 20; break;
                default: score = 10;
            }
            if (!st.isEmpty()) score += 5;
            if (score > bs) { bs = score; best = r; }
        }
        return best;
    }

    static Map<String, Object> row(Map<String, Map<String, Object>> m, String style) {
        return m.computeIfAbsent(nz(style), k -> {
            Map<String, Object> r = new LinkedHashMap<>();
            r.put("style_cd", k);
            r.put("style_nm", "");
            r.put("season", "");
            r.put("cat_nm", "");
            return r;
        });
    }

    static Object[] args(String shop) {
        return shop.isEmpty() ? new Object[0] : new Object[]{shop};
    }
}
