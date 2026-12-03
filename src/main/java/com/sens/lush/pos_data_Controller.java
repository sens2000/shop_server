package com.sens.lush;

import static com.sens.lush.util.PosConf.*;

import com.sens.lush.util.PosJson;
import java.io.IOException;
import java.util.*;
import javax.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowCallbackHandler;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;

/** 매장 자료 (받은 현황) : 매장별 · 표별 받은 건수와 마지막으로 받은 때 */
@Controller
public class pos_data_Controller {

    static final String[][] TBL = {{"tb_item", "제품"}, {"tb_fav_grp", "즐겨찾기"}, {"tb_set_h", "세트"}, {"tb_set_d", "세트 구성"},
            {"tb_vendor", "매입처"}, {"tb_agency", "여행사"}, {"tb_guide", "가이드"}, {"tb_land", "랜드사"},
            {"tb_member", "회원"}, {"tb_point_hist", "포인트 이력"}, {"tb_in_h", "입고"}, {"tb_in_d", "입고 상세"}, {"tb_vendor_pay", "미지급 지급"},
            {"tb_card_appr", "카드승인"}, {"tb_cash_rcpt", "현금영수증"}};

    /** 본사 DB (MySQL sens_pos) */
    @Autowired @Qualifier("jdbcSensdb") private JdbcTemplate jdbc;

    @GetMapping("/admin/data")
    public String data() { return "pos/data"; }

    /** {"cols":[{"field","title"}], "rows":[{"shop_no","shop_nm","sale":"건수|때", "tb_x":"건수|때"...}]} */
    @GetMapping("/admin/data.json")
    public void dataJson(HttpServletResponse res) throws IOException {
        Map<String, Map<String, Object>> m = new TreeMap<>();
        jdbc.query("SELECT shop_no, shop_nm FROM pos_shop", (RowCallbackHandler) rs -> {
            m.computeIfAbsent(rs.getString(1), k -> new LinkedHashMap<>()).put("shop_nm", rs.getString(2));
        });
        jdbc.query("SELECT shop_no, COUNT(*), MAX(recv_dt) FROM sale_h GROUP BY shop_no", (RowCallbackHandler) rs -> {
            m.computeIfAbsent(rs.getString(1), k -> new LinkedHashMap<>()).put("sale", rs.getLong(2) + "|" + nz(rs.getString(3)));
        });
        jdbc.query("SELECT shop_no, tbl, SUM(CASE WHEN del_yn = 'N' THEN 1 ELSE 0 END), MAX(upd_dt) FROM sync_row GROUP BY shop_no, tbl", (RowCallbackHandler) rs -> {
            m.computeIfAbsent(rs.getString(1), k -> new LinkedHashMap<>()).put(rs.getString(2), rs.getLong(3) + "|" + nz(rs.getString(4)));
        });
        List<Map<String, Object>> rows = new ArrayList<>();
        for (Map.Entry<String, Map<String, Object>> e : m.entrySet()) {
            Map<String, Object> r = new LinkedHashMap<>();
            r.put("shop_no", e.getKey());
            r.putAll(e.getValue());
            rows.add(r);
        }
        List<Map<String, Object>> cols = new ArrayList<>();
        cols.add(PosJson.map("field", "sale", "title", "매출"));
        for (String[] t : TBL) cols.add(PosJson.map("field", t[0], "title", t[1]));
        json(res, 200, PosJson.map("cols", cols, "rows", rows));
    }
}
