package com.sens.lush;

import static com.sens.lush.util.PosConf.*;

import com.sens.lush.util.PosJson;
import java.io.IOException;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.Date;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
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
 * 네일 · 미용실 본사 보고서 : 매장별 · 디자이너별 (인센티브 · 지명) · 메뉴별 · 리터치 (재방문) 주기
 *   자료 : sale_h · sale_d (item_kind S 시술 / O 옵션, staff_cd 디자이너),  m_item,  m_nail_menu,  m_nail_staff,  m_nail_photo
 *   (sql/add_nail.sql · add_nail2.sql).  취소 영수증 (status R) 은 음수라 매출 합계에서 빠지고, 방문 · 손님 수는 취소 안 된 영수증만
 */
@Controller
public class pos_nail_Controller {

    @Autowired @Qualifier("jdbcSensdb") private JdbcTemplate jdbc;

    static final String VALID = " AND h.status <> 'R' AND IFNULL(h.cxl_yn, 'N') = 'N'";
    /** 이 영수증에 시술 · 옵션 줄이 있음 */
    static final String HAS_NAIL = " AND EXISTS (SELECT 1 FROM sale_d x WHERE x.shop_no = h.shop_no AND x.sale_no = h.sale_no AND x.item_kind IN ('S', 'O'))";

    @GetMapping("/admin/nail")
    public String page(@RequestParam(value = "view", defaultValue = "shop") String view,
                       @RequestParam(value = "from", defaultValue = "") String from,
                       @RequestParam(value = "to", defaultValue = "") String to,
                       @RequestParam(value = "shop", defaultValue = "") String shop, Model model) {
        LocalDate today = LocalDate.now(KST);
        if (!from.matches("\\d{4}-\\d{2}-\\d{2}")) from = today.withDayOfMonth(1).toString();
        if (!to.matches("\\d{4}-\\d{2}-\\d{2}")) to = today.toString();
        if (!Arrays.asList("shop", "staff", "menu", "retouch").contains(view)) view = "shop";
        model.addAttribute("view", view);
        model.addAttribute("from", from);
        model.addAttribute("to", to);
        model.addAttribute("shop", shop);
        boolean ready;
        try {
            jdbc.queryForObject("SELECT COUNT(*) FROM m_nail_menu", Integer.class);
            jdbc.queryForObject("SELECT COUNT(*) FROM sale_d WHERE item_kind = 'S' AND nom_yn = 'Y' AND 1 = 0", Integer.class);
            ready = true;
        } catch (Exception e) {
            ready = false;
        }
        model.addAttribute("ready", ready);
        // 네일 매장 (시술 메뉴가 있는 매장)
        List<Map<String, Object>> shops = ready
                ? jdbc.queryForList("SELECT s.shop_no, s.shop_nm FROM pos_shop s WHERE EXISTS (SELECT 1 FROM m_nail_menu m WHERE m.shop_no = s.shop_no) ORDER BY s.shop_no")
                : new ArrayList<>();
        model.addAttribute("shops", shops);
        return "pos/nail";
    }

    List<Object> a(String from, String to, String shop) {
        List<Object> l = new ArrayList<>(Arrays.asList(Date.valueOf(from), Date.valueOf(to)));
        if (!shop.isEmpty()) l.add(shop);
        return l;
    }

    static Map<String, Object> row(Map<String, Map<String, Object>> m, String k) {
        return m.computeIfAbsent(k, x -> new LinkedHashMap<>());
    }

    static long lv(Map<String, Object> r, String k) { Object o = r.get(k); return o == null ? 0 : ((Number) o).longValue(); }

    static BigDecimal bv(Map<String, Object> r, String k) { Object o = r.get(k); return o == null ? BigDecimal.ZERO : (BigDecimal) o; }

    /** 매장별 : 시술 영수증 · 시술 · 옵션 · 같이 산 제품 매출 · 객단가 · 손님 (새 · 다시) · 사진 */
    @GetMapping("/admin/nail/shop.json")
    public void shopJson(@RequestParam("from") String from, @RequestParam("to") String to,
                         @RequestParam(value = "shop", defaultValue = "") String shop, HttpServletResponse res) throws IOException {
        String sw = shop.isEmpty() ? "" : " AND h.shop_no = ?";
        Map<String, Map<String, Object>> m = new LinkedHashMap<>();
        jdbc.query("SELECT s.shop_no, s.shop_nm FROM pos_shop s WHERE EXISTS (SELECT 1 FROM m_nail_menu n WHERE n.shop_no = s.shop_no)" +
                (shop.isEmpty() ? "" : " AND s.shop_no = ?") + " ORDER BY s.shop_no", (RowCallbackHandler) rs -> {
                    Map<String, Object> r = row(m, rs.getString(1));
                    r.put("shop_no", rs.getString(1));
                    r.put("shop_nm", nz(rs.getString(2)));
                }, shop.isEmpty() ? new Object[0] : new Object[]{shop});
        // 매출 (취소 포함 순매출) : 시술 · 옵션 · 같은 영수증의 제품
        jdbc.query("SELECT h.shop_no, SUM(CASE WHEN d.item_kind = 'S' THEN d.amt ELSE 0 END), SUM(CASE WHEN d.item_kind = 'O' THEN d.amt ELSE 0 END), " +
                "SUM(CASE WHEN d.item_kind IS NULL OR d.item_kind NOT IN ('S', 'O') THEN d.amt ELSE 0 END) " +
                "FROM sale_h h JOIN sale_d d ON d.shop_no = h.shop_no AND d.sale_no = h.sale_no " +
                "WHERE h.sale_date BETWEEN ? AND ?" + sw + HAS_NAIL +
                " GROUP BY h.shop_no", (RowCallbackHandler) rs -> {
                    Map<String, Object> r = row(m, rs.getString(1));
                    r.put("svc_amt", rs.getBigDecimal(2));
                    r.put("opt_amt", rs.getBigDecimal(3));
                    r.put("prod_amt", rs.getBigDecimal(4));
                }, a(from, to, shop).toArray());
        // 방문 (영수증) · 손님
        jdbc.query("SELECT h.shop_no, COUNT(*), COUNT(DISTINCT NULLIF(h.mem_no, '')) FROM sale_h h WHERE h.sale_date BETWEEN ? AND ?" + sw + VALID + HAS_NAIL +
                " GROUP BY h.shop_no", (RowCallbackHandler) rs -> {
                    Map<String, Object> r = row(m, rs.getString(1));
                    r.put("visits", rs.getLong(2));
                    r.put("mems", rs.getLong(3));
                }, a(from, to, shop).toArray());
        // 새 손님 : 기간 안 회원 중 그 전에 네일 방문이 없던 사람
        jdbc.query("SELECT h.shop_no, COUNT(DISTINCT NULLIF(h.mem_no, '')) FROM sale_h h WHERE h.sale_date BETWEEN ? AND ?" + sw + VALID + HAS_NAIL +
                " AND IFNULL(h.mem_no, '') <> '' AND NOT EXISTS (SELECT 1 FROM sale_h p WHERE p.shop_no = h.shop_no AND p.mem_no = h.mem_no " +
                "AND p.sale_date < ? AND p.status <> 'R' AND IFNULL(p.cxl_yn, 'N') = 'N' " +
                "AND EXISTS (SELECT 1 FROM sale_d y WHERE y.shop_no = p.shop_no AND y.sale_no = p.sale_no AND y.item_kind IN ('S', 'O'))) GROUP BY h.shop_no",
                (RowCallbackHandler) rs -> row(m, rs.getString(1)).put("new_mems", rs.getLong(2)),
                withLast(a(from, to, shop), Date.valueOf(from)).toArray());
        // 휴대폰 사진
        try {
            jdbc.query("SELECT shop_no, COUNT(*) FROM m_nail_photo WHERE del_yn = 'N' AND reg_dt >= ? AND reg_dt < ? + INTERVAL 1 DAY" +
                    (shop.isEmpty() ? "" : " AND shop_no = ?") + " GROUP BY shop_no",
                    (RowCallbackHandler) rs -> row(m, rs.getString(1)).put("photos", rs.getLong(2)), a(from, to, shop).toArray());
        } catch (org.springframework.dao.DataAccessException e) {
            // add_nail2.sql 전
        }
        List<Map<String, Object>> rows = new ArrayList<>();
        for (Map<String, Object> r : m.values()) {
            if (!r.containsKey("shop_nm")) continue;
            BigDecimal nail = bv(r, "svc_amt").add(bv(r, "opt_amt"));
            long v = lv(r, "visits"), mem = lv(r, "mems"), nw = lv(r, "new_mems");
            r.put("svc_amt", bv(r, "svc_amt"));
            r.put("opt_amt", bv(r, "opt_amt"));
            r.put("prod_amt", bv(r, "prod_amt"));
            r.put("nail_amt", nail);
            r.put("visits", v);
            r.put("mems", mem);
            r.put("new_mems", nw);
            r.put("re_mems", Math.max(mem - nw, 0));
            r.put("per", v > 0 ? nail.divide(BigDecimal.valueOf(v), 0, RoundingMode.HALF_UP) : BigDecimal.ZERO);
            r.put("photos", lv(r, "photos"));
            rows.add(r);
        }
        rows.sort((x, y) -> ((BigDecimal) y.get("nail_amt")).compareTo((BigDecimal) x.get("nail_amt")));
        json(res, 200, PosJson.map("rows", rows));
    }

    static List<Object> withLast(List<Object> l, Object last) { l.add(last); return l; }

    /** 디자이너별 : 시술 건수 · 시술 매출 · 시술 인센티브 (고정 금액 우선, 없으면 %) · 제품 매출 · 제품 인센티브 */
    @GetMapping("/admin/nail/staff.json")
    public void staffJson(@RequestParam("from") String from, @RequestParam("to") String to,
                          @RequestParam(value = "shop", defaultValue = "") String shop, HttpServletResponse res) throws IOException {
        String sw = shop.isEmpty() ? "" : " AND h.shop_no = ?";
        Map<String, Map<String, Object>> m = new LinkedHashMap<>();
        jdbc.query("SELECT h.shop_no, IFNULL(p.shop_nm, ''), d.staff_cd, IFNULL(s.staff_nm, d.staff_cd), " +
                "SUM(CASE WHEN d.item_kind IN ('S', 'O') THEN d.amt ELSE 0 END), " +
                "SUM(CASE WHEN d.item_kind IN ('S', 'O') THEN CASE WHEN IFNULL(n.inc_amt, 0) > 0 THEN d.qty * n.inc_amt " +
                "     ELSE ROUND(d.amt * (IFNULL(s.svc_rate, 0) + CASE WHEN d.nom_yn = 'Y' THEN COALESCE(s.nom_rate, " +
                "       (SELECT CAST(JSON_UNQUOTE(JSON_EXTRACT(c.data, '$.cfg_val')) AS DECIMAL(5,2)) FROM sync_row c " +
                "         WHERE c.shop_no = d.shop_no AND c.tbl = 'tb_config' AND c.row_key = 'NOM_ADD'), 5) ELSE 0 END) / 100) END ELSE 0 END), " +
                "SUM(CASE WHEN d.item_kind IN ('S', 'O') THEN 0 ELSE d.amt END), " +
                "SUM(CASE WHEN d.item_kind IN ('S', 'O') THEN 0 ELSE ROUND(d.amt * IFNULL(s.prod_rate, 0) / 100) END), " +
                "COUNT(DISTINCT CASE WHEN d.item_kind = 'S' AND h.status <> 'R' AND IFNULL(h.cxl_yn, 'N') = 'N' THEN h.sale_no END), " +
                "IFNULL(MAX(s.svc_rate), 0), IFNULL(MAX(s.prod_rate), 0), " +
                "COUNT(DISTINCT CASE WHEN d.nom_yn = 'Y' AND h.status <> 'R' AND IFNULL(h.cxl_yn, 'N') = 'N' THEN h.sale_no END), IFNULL(MAX(s.base_pay), 0) " +
                "FROM sale_h h JOIN sale_d d ON d.shop_no = h.shop_no AND d.sale_no = h.sale_no " +
                "LEFT JOIN pos_shop p ON p.shop_no = h.shop_no " +
                "LEFT JOIN m_nail_staff s ON s.shop_no = d.shop_no AND s.staff_cd = d.staff_cd " +
                "LEFT JOIN m_nail_menu n ON n.shop_no = d.shop_no AND n.item_cd = d.item_cd " +
                "WHERE h.sale_date BETWEEN ? AND ?" + sw + " AND d.staff_cd IS NOT NULL AND d.staff_cd <> '' " +
                "GROUP BY h.shop_no, p.shop_nm, d.staff_cd, s.staff_nm", (RowCallbackHandler) rs -> {
                    Map<String, Object> r = row(m, rs.getString(1) + "|" + rs.getString(3));
                    r.put("shop_no", rs.getString(1));
                    r.put("shop_nm", rs.getString(2));
                    r.put("staff_cd", rs.getString(3));
                    r.put("staff_nm", rs.getString(4));
                    r.put("svc_amt", rs.getBigDecimal(5));
                    r.put("svc_inc", rs.getBigDecimal(6));
                    r.put("prod_amt", rs.getBigDecimal(7));
                    r.put("prod_inc", rs.getBigDecimal(8));
                    r.put("cnt", rs.getLong(9));
                    r.put("svc_rate", rs.getBigDecimal(10));
                    r.put("prod_rate", rs.getBigDecimal(11));
                    r.put("tot", rs.getBigDecimal(6).add(rs.getBigDecimal(8)));
                    r.put("nom_cnt", rs.getLong(12));
                    r.put("base_pay", rs.getBigDecimal(13));
                    r.put("pay", rs.getBigDecimal(13).max(rs.getBigDecimal(6).add(rs.getBigDecimal(8))));
                }, a(from, to, shop).toArray());
        List<Map<String, Object>> rows = new ArrayList<>(m.values());
        rows.sort((x, y) -> ((BigDecimal) y.get("svc_amt")).compareTo((BigDecimal) x.get("svc_amt")));
        json(res, 200, PosJson.map("rows", rows));
    }

    /** 메뉴별 : 시술 · 옵션 이름 (매장마다 코드가 달라 이름으로 묶음) */
    @GetMapping("/admin/nail/menu.json")
    public void menuJson(@RequestParam("from") String from, @RequestParam("to") String to,
                         @RequestParam(value = "shop", defaultValue = "") String shop, HttpServletResponse res) throws IOException {
        String sw = shop.isEmpty() ? "" : " AND h.shop_no = ?";
        List<Map<String, Object>> rows = new ArrayList<>();
        jdbc.query("SELECT CASE WHEN d.item_kind = 'S' THEN '시술' ELSE '옵션' END, IFNULL(MAX(n.cat), ''), IFNULL(i.item_nm, d.item_cd), " +
                "SUM(d.qty), SUM(d.amt), COUNT(DISTINCT h.shop_no), ROUND(AVG(CASE WHEN d.qty > 0 THEN d.amt / d.qty END)) " +
                "FROM sale_h h JOIN sale_d d ON d.shop_no = h.shop_no AND d.sale_no = h.sale_no " +
                "LEFT JOIN m_item i ON i.shop_no = d.shop_no AND i.item_cd = d.item_cd " +
                "LEFT JOIN m_nail_menu n ON n.shop_no = d.shop_no AND n.item_cd = d.item_cd " +
                "WHERE h.sale_date BETWEEN ? AND ?" + sw + " AND d.item_kind IN ('S', 'O') " +
                "GROUP BY d.item_kind, IFNULL(i.item_nm, d.item_cd) ORDER BY SUM(d.amt) DESC", (RowCallbackHandler) rs -> {
                    Map<String, Object> r = new LinkedHashMap<>();
                    r.put("kind", rs.getString(1));
                    r.put("cat", rs.getString(2));
                    r.put("item_nm", rs.getString(3));
                    r.put("qty", rs.getLong(4));
                    r.put("amt", rs.getBigDecimal(5));
                    r.put("shops", rs.getInt(6));
                    r.put("avg_price", rs.getBigDecimal(7));
                    rows.add(r);
                }, a(from, to, shop).toArray());
        json(res, 200, PosJson.map("rows", rows));
    }

    /**
     * 리터치 주기 : 같은 손님의 네일 방문 사이 날수 (끝 날짜 기준 1년 안 방문)
     *   매장별 평균 · 중간값 · 구간별 건수,  지금 리터치 때 (마지막 방문 뒤 21 ~ 45일) 손님 수
     */
    @GetMapping("/admin/nail/retouch.json")
    public void retouchJson(@RequestParam("to") String to, @RequestParam(value = "shop", defaultValue = "") String shop,
                            HttpServletResponse res) throws IOException {
        LocalDate end = LocalDate.parse(to), start = end.minusDays(365);
        String sw = shop.isEmpty() ? "" : " AND h.shop_no = ?";
        List<Object> a = new ArrayList<>(Arrays.asList(Date.valueOf(start), Date.valueOf(end)));
        if (!shop.isEmpty()) a.add(shop);
        Map<String, String> names = new HashMap<>();
        jdbc.query("SELECT shop_no, shop_nm FROM pos_shop", (RowCallbackHandler) rs -> names.put(rs.getString(1), nz(rs.getString(2))));
        // 매장 → 손님 → 방문 날짜들
        Map<String, Map<String, List<LocalDate>>> v = new TreeMap<>();
        jdbc.query("SELECT DISTINCT h.shop_no, h.mem_no, h.sale_date FROM sale_h h WHERE h.sale_date BETWEEN ? AND ?" + sw + VALID + HAS_NAIL +
                " AND IFNULL(h.mem_no, '') <> '' ORDER BY h.shop_no, h.mem_no, h.sale_date", (RowCallbackHandler) rs -> {
                    v.computeIfAbsent(rs.getString(1), k -> new HashMap<>()).computeIfAbsent(rs.getString(2), k -> new ArrayList<>())
                     .add(rs.getDate(3).toLocalDate());
                }, a.toArray());
        String[] bk = {"~14일", "15~21일", "22~28일", "29~35일", "36~45일", "46~60일", "61~90일", "91일~"};
        int[] lim = {14, 21, 28, 35, 45, 60, 90, Integer.MAX_VALUE};
        List<Map<String, Object>> rows = new ArrayList<>();
        for (Map.Entry<String, Map<String, List<LocalDate>>> e : v.entrySet()) {
            List<Long> gaps = new ArrayList<>();
            int due = 0, mems = 0, repeat = 0;
            for (List<LocalDate> ds : e.getValue().values()) {
                mems++;
                if (ds.size() > 1) repeat++;
                for (int i = 1; i < ds.size(); i++) gaps.add(ChronoUnit.DAYS.between(ds.get(i - 1), ds.get(i)));
                long since = ChronoUnit.DAYS.between(ds.get(ds.size() - 1), end);
                if (since >= 21 && since <= 45) due++;
            }
            Collections.sort(gaps);
            Map<String, Object> r = new LinkedHashMap<>();
            r.put("shop_no", e.getKey());
            r.put("shop_nm", names.getOrDefault(e.getKey(), ""));
            r.put("mems", mems);
            r.put("repeat", repeat);
            r.put("repeat_rate", mems > 0 ? Math.round(repeat * 1000.0 / mems) / 10.0 : 0);
            r.put("gaps", gaps.size());
            r.put("avg_gap", gaps.isEmpty() ? 0 : Math.round(gaps.stream().mapToLong(Long::longValue).average().orElse(0)));
            r.put("med_gap", gaps.isEmpty() ? 0 : gaps.get(gaps.size() / 2));
            r.put("due", due);
            int[] cnt = new int[bk.length];
            for (long g : gaps) for (int i = 0; i < lim.length; i++) if (g <= lim[i]) { cnt[i]++; break; }
            for (int i = 0; i < bk.length; i++) r.put("b" + i, cnt[i]);
            rows.add(r);
        }
        json(res, 200, PosJson.map("rows", rows, "buckets", Arrays.asList(bk), "from", start.toString(), "to", end.toString()));
    }
}
