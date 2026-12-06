package com.sens.lush;

import static com.sens.lush.util.PosConf.*;

import com.sens.lush.util.PosJson;
import java.io.IOException;
import java.sql.Date;
import java.time.LocalDate;
import java.util.*;
import javax.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;

/** 매출 보고서 : 일자 · 제품 · 브랜드 · 여행사/가이드 · 결제수단.  화면은 Tabulator (엑셀 받기는 화면에서) */
@Controller
public class pos_report_Controller {

    /** 본사 DB (MySQL sens_pos) */
    @Autowired @Qualifier("jdbcSensdb") private JdbcTemplate jdbc;

    static final String[][] TYPES = {{"daily", "일자별"}, {"item", "제품별"}, {"brand", "브랜드별"}, {"guide", "여행사 · 가이드별"}, {"pay", "결제수단별"}};

    @GetMapping("/admin/report")
    public String report(@RequestParam(value = "type", defaultValue = "daily") String type,
                         @RequestParam(value = "from", defaultValue = "") String from,
                         @RequestParam(value = "to", defaultValue = "") String to,
                         @RequestParam(value = "shop", defaultValue = "") String shop, Model model) {
        LocalDate today = LocalDate.now(KST);
        if (!from.matches("\\d{4}-\\d{2}-\\d{2}")) from = today.withDayOfMonth(1).toString();
        if (!to.matches("\\d{4}-\\d{2}-\\d{2}")) to = today.toString();
        List<Map<String, String>> types = new ArrayList<>();
        for (String[] t : TYPES) { Map<String, String> m = new HashMap<>(); m.put("cd", t[0]); m.put("nm", t[1]); types.add(m); }
        model.addAttribute("types", types);
        model.addAttribute("type", type);
        model.addAttribute("from", from);
        model.addAttribute("to", to);
        model.addAttribute("shop", shop);
        model.addAttribute("shops", jdbc.queryForList("SELECT shop_no, shop_nm FROM pos_shop ORDER BY shop_no"));
        return "pos/report";
    }

    /** {"cols":[{"title","field","num"}], "rows":[{c0, c1, ...}]}   num 0 글자, 1 숫자(합계), 2 숫자(합계 안 냄) */
    @GetMapping("/admin/report.json")
    public void reportJson(@RequestParam(value = "type", defaultValue = "daily") String type,
                           @RequestParam("from") String from, @RequestParam("to") String to,
                           @RequestParam(value = "shop", defaultValue = "") String shop, HttpServletResponse res) throws IOException {
        String sw = shop.isEmpty() ? "" : " AND h.shop_no = ?";
        String sql;
        String[] hd;
        int[] fmt;
        switch (type) {
            case "item":
                sql = "SELECT d.item_cd, MAX(d.item_nm), MAX(d.brand_nm), SUM(d.qty), SUM(d.amt), SUM(d.comm_amt) FROM sale_d d " +
                      "JOIN sale_h h ON h.shop_no = d.shop_no AND h.sale_no = d.sale_no WHERE h.sale_date BETWEEN ? AND ?" + sw +
                      " GROUP BY d.item_cd, CASE WHEN d.item_cd = '0' THEN d.item_nm ELSE '' END ORDER BY SUM(d.amt) DESC LIMIT 2000";
                hd = new String[]{"바코드", "제품명", "브랜드", "수량", "금액", "수수료"};
                fmt = new int[]{0, 0, 0, 1, 1, 1};
                break;
            case "brand":
                sql = "SELECT COALESCE(d.brand_nm, d.brand_cd, '(없음)'), COUNT(DISTINCT d.item_cd), SUM(d.qty), SUM(d.amt), SUM(d.comm_amt) FROM sale_d d " +
                      "JOIN sale_h h ON h.shop_no = d.shop_no AND h.sale_no = d.sale_no WHERE h.sale_date BETWEEN ? AND ?" + sw +
                      " GROUP BY COALESCE(d.brand_nm, d.brand_cd, '(없음)') ORDER BY SUM(d.amt) DESC";
                hd = new String[]{"브랜드", "제품 수", "수량", "금액", "수수료"};
                fmt = new int[]{0, 2, 1, 1, 1};
                break;
            case "guide":
                sql = "SELECT COALESCE(h.agency_nm, h.agency_cd, '(없음)'), COALESCE(h.guide_nm, h.guide_cd, ''), COUNT(DISTINCT h.shop_no, h.team_no), " +
                      "COUNT(DISTINCT h.shop_no, h.sale_no), SUM(d.amt), SUM(d.comm_amt) FROM sale_h h " +
                      "JOIN sale_d d ON d.shop_no = h.shop_no AND d.sale_no = h.sale_no WHERE h.team_no IS NOT NULL AND h.sale_date BETWEEN ? AND ?" + sw +
                      " GROUP BY 1, 2 ORDER BY SUM(d.amt) DESC";
                hd = new String[]{"여행사", "가이드", "팀 수", "영수증", "금액", "수수료"};
                fmt = new int[]{0, 0, 1, 1, 1, 1};
                break;
            case "pay":
                sql = "SELECT p.pay_type, COUNT(DISTINCT p.shop_no, p.sale_no), SUM(p.amt) FROM sale_pay p " +
                      "JOIN sale_h h ON h.shop_no = p.shop_no AND h.sale_no = p.sale_no WHERE h.sale_date BETWEEN ? AND ?" + sw +
                      " GROUP BY p.pay_type ORDER BY SUM(p.amt) DESC";
                hd = new String[]{"결제수단", "영수증", "금액"};
                fmt = new int[]{0, 1, 1};
                break;
            default:
                type = "daily";
                sql = "SELECT h.sale_date, h.shop_no, MAX(s.shop_nm), SUM(CASE WHEN h.status = 'R' THEN 0 ELSE 1 END), " +
                      "SUM(CASE WHEN h.status = 'R' THEN 1 ELSE 0 END), SUM(h.tot_amt), SUM(h.disc_amt), SUM(h.sale_amt) FROM sale_h h " +
                      "LEFT JOIN pos_shop s ON s.shop_no = h.shop_no WHERE h.sale_date BETWEEN ? AND ?" + sw +
                      " GROUP BY h.sale_date, h.shop_no ORDER BY h.sale_date DESC, h.shop_no";
                hd = new String[]{"날짜", "매장", "매장명", "판매", "취소·반품", "정상가", "할인", "매출"};
                fmt = new int[]{0, 0, 0, 1, 1, 1, 1, 1};
        }
        List<Object> args = new ArrayList<>(Arrays.asList(Date.valueOf(from), Date.valueOf(to)));
        if (!shop.isEmpty()) args.add(shop);
        final String tp = type;
        final int nc = hd.length;
        final int[] f = fmt;
        List<Map<String, Object>> rows = jdbc.query(sql, (rs, i) -> {
            Map<String, Object> m = new LinkedHashMap<>();
            for (int c = 0; c < nc; c++) {
                if (f[c] == 0) {
                    String v = nz(rs.getString(c + 1));
                    m.put("c" + c, c == 0 && "pay".equals(tp) ? payNm(v) : v);
                } else {
                    m.put("c" + c, rs.getBigDecimal(c + 1));
                }
            }
            return m;
        }, args.toArray());
        List<Map<String, Object>> cols = new ArrayList<>();
        for (int c = 0; c < nc; c++) cols.add(PosJson.map("title", hd[c], "field", "c" + c, "num", fmt[c]));
        json(res, 200, PosJson.map("cols", cols, "rows", rows));
    }

    static String payNm(String t) {
        switch (nz(t)) {
            case "WC": return "위챗페이";
            case "AL": return "알리페이";
            case "UP": return "은련";
            case "CD": return "카드";
            case "KR": return "현금(원화)";
            case "CN": return "현금(위안)";
            case "PT": return "포인트";
            case "TF": return "택스리펀드";
            default: return t;
        }
    }
}
