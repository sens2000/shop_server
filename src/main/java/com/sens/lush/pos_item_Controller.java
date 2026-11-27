package com.sens.lush;

import static com.sens.lush.util.PosConf.*;

import java.io.IOException;
import java.math.BigDecimal;
import java.util.*;
import javax.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

/** 신제품 (본사 제품 hq_item) : 매장 전송 프로그램이 30분마다 받아 감.  엑셀에서 복사해 붙여넣기로 넣기 · 고치기 */
@Controller
public class pos_item_Controller {

    static final String[] COLS = {"item_cd", "item_nm", "item_cn", "brand_cd", "brand_nm", "group_nm", "price", "list_price", "refund_yn", "sale_yn", "maker_nm"};

    /** 본사 DB (MySQL sens_pos) */
    @Autowired @Qualifier("jdbcSensdb") private JdbcTemplate jdbc;

    @GetMapping("/admin/items")
    public String items() { return "pos/items"; }

    @GetMapping("/admin/items.json")
    public void itemsJson(@RequestParam(value = "q", defaultValue = "") String q, HttpServletResponse res) throws IOException {
        String sql = "SELECT " + String.join(",", COLS) + ", upd_dt FROM hq_item ";
        q = q.trim();
        json(res, 200, q.isEmpty()
                ? jdbc.queryForList(sql + "ORDER BY upd_dt DESC LIMIT 1000")
                : jdbc.queryForList(sql + "WHERE item_cd LIKE ? OR item_nm LIKE ? OR item_cn LIKE ? ORDER BY upd_dt DESC LIMIT 1000",
                        "%" + q + "%", "%" + q + "%", "%" + q + "%"));
    }

    @PostMapping("/admin/items")
    public String itemsSave(@RequestParam(value = "paste", defaultValue = "") String paste, RedirectAttributes ra) {
        List<Object[]> args = new ArrayList<>();
        List<String> bad = new ArrayList<>();
        int line = 0;
        for (String ln : paste.split("\r?\n")) {
            line++;
            if (ln.trim().isEmpty()) continue;
            String[] f = ln.split("\t", -1);
            if (f.length < 2 || f[0].trim().isEmpty() || f[1].trim().isEmpty()) { bad.add(line + " 줄 : 바코드 · 제품명 필요"); continue; }
            Object[] a = new Object[11];
            for (int i = 0; i < 11; i++) {
                String v = i < f.length ? f[i].trim() : "";
                if (i == 6 || i == 7) {
                    String t = v.replace(",", "");
                    try { a[i] = new BigDecimal(t.isEmpty() ? "0" : t); } catch (NumberFormatException e) { a[i] = BigDecimal.ZERO; bad.add(line + " 줄 : 가격 숫자 아님 → 0"); }
                } else if (i == 8 || i == 9) {
                    a[i] = "N".equalsIgnoreCase(v) ? "N" : "Y";
                } else {
                    a[i] = v.isEmpty() && i > 1 ? null : v;
                }
            }
            args.add(a);
        }
        if (!args.isEmpty())
            jdbc.batchUpdate("INSERT INTO hq_item (" + String.join(",", COLS) + ") VALUES (?,?,?,?,?,?,?,?,?,?,?) ON DUPLICATE KEY UPDATE " +
                    "item_nm=VALUES(item_nm), item_cn=VALUES(item_cn), brand_cd=VALUES(brand_cd), brand_nm=VALUES(brand_nm), group_nm=VALUES(group_nm), " +
                    "price=VALUES(price), list_price=VALUES(list_price), refund_yn=VALUES(refund_yn), sale_yn=VALUES(sale_yn), maker_nm=VALUES(maker_nm)", args);
        ra.addFlashAttribute("msg", args.size() + " 개 저장" + (bad.isEmpty() ? "" : "  (확인 : " + String.join(", ", bad) + ")"));
        return "redirect:/admin/items";
    }
}
