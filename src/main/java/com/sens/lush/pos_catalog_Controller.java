package com.sens.lush;

import static com.sens.lush.util.PosConf.*;

import com.sens.lush.util.PosCatalog;
import com.sens.lush.util.PosJson;
import java.io.IOException;
import java.util.List;
import java.util.Map;
import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;
import org.apache.commons.logging.Log;
import org.apache.commons.logging.LogFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.PostMapping;

/**
 * 공용 상품 찾기 (POS) : POST /api/catalog {"shop_no","key","code"}
 *   → {"ok":1,"found":1,"nm","cn","brand","maker","price","list_price","shops"}  /  {"ok":1,"found":0}
 *   화장품 매장만 찾을 수 있음 (의류 · 네일 · 미용 매장은 found 0).
 */
@Controller
public class pos_catalog_Controller {
    private static final Log log = LogFactory.getLog(pos_catalog_Controller.class);

    @Autowired @Qualifier("jdbcSensdb") private JdbcTemplate jdbc;

    @PostMapping("/api/catalog")
    public void find(HttpServletRequest req, HttpServletResponse res) throws IOException {
        try {
            Map<String, Object> in = PosJson.obj(body(req, 16 * 1024));
            String who = "api:" + s(in, "shop_no");
            if (AuthGuard.blockedMinutes(who) > 0) { json(res, 200, PosJson.map("ok", 0, "err", "잠시 뒤 다시 해 주세요")); return; }
            pos_api_Controller.Shop shop = pos_api_Controller.Shop.load(jdbc, s(in, "shop_no"));
            if (shop == null || !same(shop.key, s(in, "key"))) {
                AuthGuard.fail(who);
                json(res, 200, PosJson.map("ok", 0, "err", "매장번호 또는 인증키가 맞지 않습니다"));
                return;
            }
            AuthGuard.ok(who);
            String code = s(in, "code").trim();
            if (!PosCatalog.barcode(code)) { json(res, 200, PosJson.map("ok", 1, "found", 0)); return; }
            List<Map<String, Object>> r = jdbc.queryForList("SELECT c.item_nm, IFNULL(c.item_cn, '') AS item_cn, IFNULL(c.brand_nm, '') AS brand_nm, " +
                    "IFNULL(c.maker_nm, '') AS maker_nm, c.price, c.list_price, (SELECT COUNT(*) FROM m_catalog_shop s WHERE s.item_cd = c.item_cd) AS shops " +
                    "FROM m_catalog c WHERE c.item_cd = ? AND c.use_yn = 'Y'", code);
            if (r.isEmpty()) { json(res, 200, PosJson.map("ok", 1, "found", 0)); return; }
            Map<String, Object> m = r.get(0);
            json(res, 200, PosJson.map("ok", 1, "found", 1, "code", code, "nm", m.get("item_nm"), "cn", m.get("item_cn"), "brand", m.get("brand_nm"),
                    "maker", m.get("maker_nm"), "price", m.get("price"), "list_price", m.get("list_price"), "shops", m.get("shops")));
        } catch (org.springframework.dao.DataAccessException e) {
            json(res, 200, PosJson.map("ok", 1, "found", 0));   // 표가 아직 없음
        } catch (Exception e) {
            log.error("catalog", e);
            json(res, 200, PosJson.map("ok", 0, "err", "서버 오류 : " + e.getMessage()));
        }
    }

    static final char RS = 0x1e, US = 0x1f;   // PB 가 쉽게 풀도록 행 · 칸 구분

    /** LIKE 검색어 : \ % _ 를 글자 그대로 */
    static String esc(String v) { return v.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_"); }

    /**
     * 공용 상품 검색 (POS 판매 · 제품 찾기) : POST /api/catalog_search {"shop_no","key","q"}
     *   q 가 숫자 4자리 이상이면 바코드 앞부분,  "브랜드 / 제품명" 이면 브랜드 · 제품명 둘 다 맞는 것,
 *   아니면 이름 · 중문 · 브랜드 · 제조사에 든 것 (두 글자 이상)
     *   → {"ok":1,"cnt":n,"rows":"바코드 US 이름 US 중문 US 브랜드 US 제조사 US 판매가 US 정가 US 쓰는 매장 수 RS …"}  (최대 100)
     */
    @PostMapping("/api/catalog_search")
    public void search(HttpServletRequest req, HttpServletResponse res) throws IOException {
        try {
            Map<String, Object> in = PosJson.obj(body(req, 16 * 1024));
            String who = "api:" + s(in, "shop_no");
            if (AuthGuard.blockedMinutes(who) > 0) { json(res, 200, PosJson.map("ok", 0, "err", "잠시 뒤 다시 해 주세요")); return; }
            pos_api_Controller.Shop shop = pos_api_Controller.Shop.load(jdbc, s(in, "shop_no"));
            if (shop == null || !same(shop.key, s(in, "key"))) {
                AuthGuard.fail(who);
                json(res, 200, PosJson.map("ok", 0, "err", "매장번호 또는 인증키가 맞지 않습니다"));
                return;
            }
            AuthGuard.ok(who);
            String q = s(in, "q").trim();
            if (q.length() > 40) q = q.substring(0, 40);
            if (q.length() < 2) { json(res, 200, PosJson.map("ok", 0, "err", "두 글자 이상 넣어 주세요")); return; }
            String like = q.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
            String sql = "SELECT c.item_cd, c.item_nm, IFNULL(c.item_cn, ''), IFNULL(c.brand_nm, ''), IFNULL(c.maker_nm, ''), c.price, c.list_price, " +
                    "(SELECT COUNT(*) FROM m_catalog_shop s WHERE s.item_cd = c.item_cd) AS shops FROM m_catalog c WHERE c.use_yn = 'Y' AND ";
            Object[] args;
            if (q.matches("[0-9]{4,14}")) {
                sql += "c.item_cd LIKE ? ORDER BY c.item_cd LIMIT 100";
                args = new Object[]{like + "%"};
            } else if (q.indexOf('/') >= 0) {
                // "브랜드 / 제품명" : / 앞은 브랜드 칸, 뒤는 제품명 (또는 중문).  한쪽이 비면 다른 쪽만
                int k = q.indexOf('/');
                String b = esc(q.substring(0, k).trim()), nm = esc(q.substring(k + 1).trim());
                List<Object> a = new java.util.ArrayList<>();
                StringBuilder w = new StringBuilder("1 = 1");
                // / 앞 = 브랜드 칸에서만 (제품명에 브랜드 이름이 들어 있어도 브랜드가 다르면 안 나옴)
                if (!b.isEmpty()) { w.append(" AND c.brand_nm LIKE ?"); a.add("%" + b + "%"); }
                if (!nm.isEmpty()) { w.append(" AND (c.item_nm LIKE ? OR IFNULL(c.item_cn, '') LIKE ?)"); a.add("%" + nm + "%"); a.add("%" + nm + "%"); }
                if (a.isEmpty()) { json(res, 200, PosJson.map("ok", 0, "err", "브랜드 / 제품명 을 넣어 주세요")); return; }
                sql += w + " ORDER BY shops DESC, c.item_nm LIMIT 100";
                args = a.toArray();
            } else {
                sql += "(c.item_nm LIKE ? OR c.item_cn LIKE ? OR c.brand_nm LIKE ? OR c.maker_nm LIKE ?) ORDER BY shops DESC, c.item_nm LIMIT 100";
                String l = "%" + like + "%";
                args = new Object[]{l, l, l, l};
            }
            StringBuilder sb = new StringBuilder();
            final int[] n = {0};
            jdbc.query(sql, (org.springframework.jdbc.core.RowCallbackHandler) rs -> {
                if (n[0]++ > 0) sb.append(RS);
                for (int c = 1; c <= 8; c++) {
                    if (c > 1) sb.append(US);
                    String v = rs.getString(c);
                    sb.append(v == null ? "" : v.replace(String.valueOf(RS), " ").replace(String.valueOf(US), " "));
                }
            }, args);
            json(res, 200, PosJson.map("ok", 1, "cnt", n[0], "rows", sb.toString()));
        } catch (org.springframework.dao.DataAccessException e) {
            json(res, 200, PosJson.map("ok", 1, "cnt", 0, "rows", ""));   // 표가 아직 없음
        } catch (Exception e) {
            log.error("catalog_search", e);
            json(res, 200, PosJson.map("ok", 0, "err", "서버 오류 : " + e.getMessage()));
        }
    }
}
