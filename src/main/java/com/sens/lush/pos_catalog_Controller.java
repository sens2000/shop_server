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
}
