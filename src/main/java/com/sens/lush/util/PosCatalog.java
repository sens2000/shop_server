package com.sens.lush.util;

import static com.sens.lush.util.PosConf.*;

import java.util.List;
import java.util.Map;
import org.apache.commons.logging.Log;
import org.apache.commons.logging.LogFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * 공용 상품 (m_catalog) : 화장품 매장이 보낸 바코드 상품 (tb_item) 을 모아 둠.
 *   처음 등록한 매장의 이름 · 브랜드 · 가격이 기본값,  나중 매장은 '쓰는 매장' (m_catalog_shop) 에만 더함.
 *   바코드 = 숫자 8~14자리,  시술 · 옵션 · 회원권 (item_kind S O M) 과 의류 · 네일 · 미용 매장 상품은 넣지 않음.
 *   add_catalog.sql 을 실행하지 않았으면 조용히 건너뜀 (한 번만 알림).
 */
public final class PosCatalog {
    private static final Log log = LogFactory.getLog(PosCatalog.class);
    private static volatile boolean warned = false;

    private PosCatalog() { }

    public static boolean barcode(String cd) { return cd != null && cd.matches("[0-9]{8,14}"); }

    /** 매장 업종 (업종 설정이 없으면 화장품) */
    static String biz(JdbcTemplate jdbc, String shop) {
        try {
            List<String> v = jdbc.queryForList("SELECT cfg_val FROM st_shop_conf WHERE shop_no = ? AND cfg_key = 'BIZ_TYPE'", String.class, shop);
            if (!v.isEmpty() && v.get(0) != null && !v.get(0).isEmpty()) return v.get(0);
        } catch (DataAccessException ignored) { }
        return "COS";
    }

    /** POS tb_item 한 행 */
    public static void add(JdbcTemplate jdbc, String shop, Map<String, Object> r) {
        String cd = s(r, "item_cd");
        String kind = s(r, "item_kind");
        if (!barcode(cd) || (!kind.isEmpty() && !"P".equals(kind)) || "N".equals(s(r, "sale_yn"))) return;
        try {
            if (!"COS".equals(biz(jdbc, shop))) return;
            String nm = cut(s(r, "item_nm"), 60);
            if (nm.isEmpty()) return;
            String brand = null;
            String bcd = s(r, "brand_cd");
            if (!bcd.isEmpty()) {
                List<String> b = jdbc.queryForList("SELECT data FROM sync_row WHERE shop_no = ? AND tbl = 'tb_brand' AND row_key = ? AND del_yn = 'N'", String.class, shop, bcd);
                if (!b.isEmpty()) {
                    Map<String, Object> bm = PosJson.obj(b.get(0));
                    if (bm != null) brand = cut(n(bm, "brand_nm"), 30);
                }
            }
            jdbc.update("INSERT INTO m_catalog (item_cd, item_nm, item_cn, brand_nm, maker_nm, price, list_price, reg_shop, reg_dt) VALUES (?,?,?,?,?,?,?,?,NOW()) " +
                    "ON DUPLICATE KEY UPDATE item_cn = IFNULL(item_cn, VALUES(item_cn)), brand_nm = IFNULL(brand_nm, VALUES(brand_nm)), " +
                    "maker_nm = IFNULL(maker_nm, VALUES(maker_nm)), item_nm = IF(reg_shop = VALUES(reg_shop), VALUES(item_nm), item_nm), " +
                    "price = IF(reg_shop = VALUES(reg_shop), VALUES(price), price), list_price = IF(reg_shop = VALUES(reg_shop), VALUES(list_price), list_price), upd_dt = NOW()",
                    cd, nm, cut(n(r, "item_cn"), 60), brand, cut(n(r, "maker_nm"), 60), d(r, "price"), d(r, "list_price").signum() == 0 ? d(r, "price") : d(r, "list_price"), shop);
            jdbc.update("INSERT IGNORE INTO m_catalog_shop (item_cd, shop_no, reg_dt) VALUES (?,?,NOW())", cd, shop);
        } catch (DataAccessException e) {
            if (!warned) {
                warned = true;
                log.warn("공용 상품 건너뜀 (sql/add_catalog.sql 실행 필요) : " + e.getMostSpecificCause().getMessage());
            }
        } catch (RuntimeException e) {
            log.warn("공용 상품 반영 실패 " + cd + " : " + e.getMessage());
        }
    }

    /** 매장이 상품을 지움 : 쓰는 매장에서만 뺌 (공용 상품은 남김) */
    public static void del(JdbcTemplate jdbc, String shop, String cd) {
        if (!barcode(cd)) return;
        try { jdbc.update("DELETE FROM m_catalog_shop WHERE item_cd = ? AND shop_no = ?", cd, shop); } catch (DataAccessException ignored) { }
    }
}
