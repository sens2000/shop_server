package com.sens.lush.util;

import static com.sens.lush.util.PosConf.*;

import java.math.BigDecimal;
import java.sql.Date;
import java.sql.Timestamp;
import java.util.*;
import org.apache.commons.logging.Log;
import org.apache.commons.logging.LogFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * 본사 통계용 표 (st_*) 채우기.  매장이 올린 POS 행 (sync_row 와 같은 JSON 맵) 을 칸으로 풀어 둠.
 *   pos_api_Controller.rows() 가 행을 받을 때마다 mirror · mirrorDel 을 부르고,
 *   /admin/stat 의 [통계 자료 다시 만들기] 는 sync_row 전체로 rebuild() 를 돌림.
 *   add_stat.sql 을 아직 실행하지 않았으면 (표 없음) 건너뛰고 한 번만 알림.
 */
public final class PosStat {
    private static final Log log = LogFactory.getLog(PosStat.class);

    /** 나중에 추가한 칸 (add_vendor_pack.sql 등) : 아직 없으면 건너뛰고 한 번만 알림 */
    private static volatile boolean optWarned = false;
    private static void opt(Runnable job) {
        try {
            job.run();
        } catch (org.springframework.dao.DataAccessException e) {
            if (!optWarned) {
                optWarned = true;
                log.warn("통계 추가 칸 반영 건너뜀 (sql/add_vendor_pack.sql · add_mijigb.sql 실행 필요) : " + e.getMostSpecificCause().getMessage());
            }
        }
    }
    private static volatile boolean warned = false;
    /** 도매 (add_ws.sql) : 아직 없으면 건너뛰고 한 번만 알림 */
    private static volatile boolean wsWarned = false;
    /** 회원 관리자 칸 (st_member.mgr_nm) : 없으면 한 번 만듦 (sql/add_member_mgr.sql 과 같음) */
    private static volatile boolean mgrOk = false;
    public static void mgrCol(JdbcTemplate jdbc) {
        if (mgrOk) return;
        try {
            Integer c = jdbc.queryForObject("SELECT COUNT(*) FROM information_schema.COLUMNS WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'st_member' AND COLUMN_NAME = 'mgr_nm'", Integer.class);
            if (c == null || c == 0) jdbc.execute("ALTER TABLE st_member ADD COLUMN mgr_nm VARCHAR(50) NULL COMMENT '회원 관리자 (POS 에서 글로 입력)'");
            mgrOk = true;
        } catch (DataAccessException e) {
            log.warn("st_member.mgr_nm 칸을 만들지 못함 (sql/add_member_mgr.sql 실행 필요) : " + e.getMostSpecificCause().getMessage());
        }
    }
    /** 회원 생일 양력 / 음력 칸 : 없으면 한 번 만듦
     *    lunar_yn = Y 음력 / N 양력 (POS 패치 45),  sol_md = 음력 생일의 올해 양력 MMDD,  sol_yr = sol_md 를 계산한 해 */
    private static volatile boolean lunarOk = false;
    public static void lunarCol(JdbcTemplate jdbc) {
        if (lunarOk) return;
        try {
            String[][] cols = {{"lunar_yn", "CHAR(1) NOT NULL DEFAULT 'N' COMMENT '생일 Y 음력 / N 양력 (POS 패치 45)'"},
                    {"sol_md", "CHAR(4) NULL COMMENT '음력 생일의 올해 양력 MMDD'"}, {"sol_yr", "SMALLINT NULL COMMENT 'sol_md 를 계산한 해'"}};
            for (String[] c : cols) {
                Integer n = jdbc.queryForObject("SELECT COUNT(*) FROM information_schema.COLUMNS WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'st_member' AND COLUMN_NAME = ?", Integer.class, c[0]);
                if (n == null || n == 0) jdbc.execute("ALTER TABLE st_member ADD COLUMN " + c[0] + " " + c[1]);
            }
            lunarOk = true;
        } catch (DataAccessException e) {
            log.warn("st_member 생일 양력 / 음력 칸을 만들지 못함 : " + e.getMostSpecificCause().getMessage());
        }
    }

    /** 생일 MMDD (m = st_member) : 음력 회원은 올해 양력 생일 (sol_md).  쓰기 전에 lunarRefresh 를 부름 */
    public static final String BMD = "(CASE WHEN m.lunar_yn = 'Y' AND m.sol_md IS NOT NULL THEN m.sol_md ELSE m.birth_md END)";

    /** 음력 생일 회원의 sol_md 를 올해로 (해가 바뀐 뒤 처음 부를 때 한 번).  칸이 없으면 만듦 */
    private static volatile int lunarYear = 0;
    public static void lunarRefresh(JdbcTemplate jdbc) {
        lunarCol(jdbc);
        int y = java.time.LocalDate.now(java.time.ZoneId.of("Asia/Seoul")).getYear();
        if (!lunarOk || lunarYear == y) return;
        try {
            List<Object[]> up = new ArrayList<>();
            jdbc.query("SELECT shop_no, mem_no, birth_md FROM st_member WHERE lunar_yn = 'Y' AND (sol_yr IS NULL OR sol_yr <> ?)",
                    (org.springframework.jdbc.core.RowCallbackHandler) rs -> up.add(new Object[]{LunarKr.solarMd(rs.getString(3), y), y, rs.getString(1), rs.getString(2)}), y);
            if (!up.isEmpty()) jdbc.batchUpdate("UPDATE st_member SET sol_md = ?, sol_yr = ? WHERE shop_no = ? AND mem_no = ?", up);
            lunarYear = y;
        } catch (DataAccessException e) {
            log.warn("음력 생일 다시 계산 실패 : " + e.getMostSpecificCause().getMessage());
        }
    }
    private static void ws(Runnable job) {
        try {
            job.run();
        } catch (org.springframework.dao.DataAccessException e) {
            if (!wsWarned) {
                wsWarned = true;
                log.warn("통계 도매 반영 건너뜀 (sql/add_ws.sql 실행 필요) : " + e.getMostSpecificCause().getMessage());
            }
        }
    }

    public static final List<String> TABLES = Arrays.asList(
            "tb_config", "tb_member", "tb_grade", "tb_item", "tb_stock", "tb_vendor", "tb_in_h", "tb_in_d", "tb_vendor_pay", "tb_card_appr",
            "tb_skin_staff", "tb_pass_kind", "tb_mem_pass", "tb_pass_use", "tb_misu_pay");
    /** tb_config 중 통계에 쓰는 것만 */
    static final List<String> CONF_KEYS = Arrays.asList("BIZ_TYPE", "NAIL_USE");

    private PosStat() { }

    /** 한 행 반영 (표가 없으면 조용히 건너뜀) */
    public static void mirror(JdbcTemplate jdbc, String shop, String tbl, Map<String, Object> r) {
        if (!TABLES.contains(tbl)) return;
        try {
            put(jdbc, shop, tbl, r);
        } catch (DataAccessException e) {
            warn(e);
        } catch (RuntimeException e) {
            log.warn("통계 자료 반영 실패 (" + tbl + ") : " + e.getMessage());
        }
    }

    public static void mirrorDel(JdbcTemplate jdbc, String shop, String tbl, String key) {
        if (!TABLES.contains(tbl)) return;
        try {
            String[] k = key.split("\\|");
            switch (tbl) {
                case "tb_member": jdbc.update("DELETE FROM st_member WHERE shop_no = ? AND mem_no = ?", shop, key); break;
                case "tb_grade": jdbc.update("DELETE FROM st_grade WHERE shop_no = ? AND grade_cd = ?", shop, key); break;
                case "tb_item":
                    PosCatalog.del(jdbc, shop, key);
                    jdbc.update("DELETE FROM st_item WHERE shop_no = ? AND item_cd = ?", shop, key);
                    break;
                case "tb_stock": jdbc.update("DELETE FROM st_stock WHERE shop_no = ? AND item_cd = ?", shop, key); break;
                case "tb_vendor": jdbc.update("DELETE FROM st_vendor WHERE shop_no = ? AND vendor_cd = ?", shop, key); break;
                case "tb_in_h": {
                    String v = vendorOf(jdbc, "SELECT vendor_cd FROM st_in_h WHERE shop_no = ? AND in_no = ?", shop, key);
                    jdbc.update("DELETE FROM st_in_h WHERE shop_no = ? AND in_no = ?", shop, key);
                    jdbc.update("DELETE FROM st_in_d WHERE shop_no = ? AND in_no = ?", shop, key);
                    mijigb(jdbc, shop, v);
                    break;
                }
                case "tb_in_d":
                    if (k.length >= 2) jdbc.update("DELETE FROM st_in_d WHERE shop_no = ? AND in_no = ? AND seq = ?", shop, k[0], num(k[1], -1));
                    break;
                case "tb_vendor_pay": {
                    String v = vendorOf(jdbc, "SELECT vendor_cd FROM st_vendor_pay WHERE shop_no = ? AND pay_id = ?", shop, num(key, -1));
                    jdbc.update("DELETE FROM st_vendor_pay WHERE shop_no = ? AND pay_id = ?", shop, num(key, -1));
                    mijigb(jdbc, shop, v);
                    break;
                }
                case "tb_card_appr": jdbc.update("DELETE FROM st_card WHERE shop_no = ? AND appr_id = ?", shop, key); break;
                case "tb_misu_pay": ws(() -> jdbc.update("DELETE FROM st_misu_pay WHERE shop_no = ? AND pay_id = ?", shop, num(key, -1))); break;
                case "tb_config": jdbc.update("DELETE FROM st_shop_conf WHERE shop_no = ? AND cfg_key = ?", shop, key); break;
                case "tb_skin_staff": jdbc.update("DELETE FROM st_staff WHERE shop_no = ? AND staff_cd = ?", shop, key); break;
                case "tb_pass_kind": jdbc.update("DELETE FROM st_pass_kind WHERE shop_no = ? AND pass_cd = ?", shop, key); break;
                case "tb_mem_pass": jdbc.update("DELETE FROM st_pass WHERE shop_no = ? AND pass_id = ?", shop, num(key, -1)); break;
                case "tb_pass_use": jdbc.update("DELETE FROM st_pass_use WHERE shop_no = ? AND use_id = ?", shop, num(key, -1)); break;
                default:
            }
        } catch (DataAccessException e) {
            warn(e);
        }
    }

    private static void put(JdbcTemplate jdbc, String shop, String tbl, Map<String, Object> r) {
        switch (tbl) {
            case "tb_member": {
                String hp = nz(s(r, "hp")).replaceAll("[^0-9]", "");
                Date birth = date(r, "birth_dt");
                String md = cut(n(r, "birth_md"), 4);
                if (md == null && birth != null) md = birth.toString().substring(5).replace("-", "");
                jdbc.update("INSERT INTO st_member (shop_no, mem_no, mem_nm, hp, birth_dt, birth_md, grade_cd, foreign_yn, mkt_yn, dormant_yn, join_dt, point_bal, last_buy_dt, upd_dt) " +
                        "VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,NOW()) ON DUPLICATE KEY UPDATE mem_nm = VALUES(mem_nm), hp = VALUES(hp), birth_dt = VALUES(birth_dt), " +
                        "birth_md = VALUES(birth_md), grade_cd = VALUES(grade_cd), foreign_yn = VALUES(foreign_yn), mkt_yn = VALUES(mkt_yn), dormant_yn = VALUES(dormant_yn), " +
                        "join_dt = VALUES(join_dt), point_bal = VALUES(point_bal), last_buy_dt = VALUES(last_buy_dt), upd_dt = NOW()",
                        shop, s(r, "mem_no"), def(cut(s(r, "mem_nm"), 40), "-"), hp.isEmpty() ? null : cut(hp, 20), birth, md,
                        cut(n(r, "grade_cd"), 5), yn(r, "foreign_yn", "N"), yn(r, "mkt_yn", "N"), yn(r, "dormant_yn", "N"),
                        date(r, "join_dt"), d(r, "point_bal"), date(r, "last_buy_dt"));
                // 도매 거래처 (POS 패치 41 : mem_kind W · 사업자 · 여신 · 미수).  add_ws.sql 전이면 건너뜀
                if (n(r, "mem_kind") != null || n(r, "misu_amt") != null)
                    ws(() -> jdbc.update("UPDATE st_member SET mem_kind = ?, biz_no = ?, ceo_nm = ?, tel = ?, credit_lmt = ?, misu_open = ?, misu_amt = ? " +
                            "WHERE shop_no = ? AND mem_no = ?", cut(n(r, "mem_kind"), 1), cut(n(r, "biz_no"), 20), cut(n(r, "ceo_nm"), 30), cut(n(r, "tel"), 20),
                            d(r, "credit_lmt"), d(r, "misu_open"), d(r, "misu_amt"), shop, s(r, "mem_no")));
                // 회원 관리자 (POS 패치 43 · 44 : tb_member.mgr_nm, 글로 입력).  단체 매장은 안 씀
                if (r.containsKey("mgr_nm")) {
                    mgrCol(jdbc);
                    try {
                        jdbc.update("UPDATE st_member SET mgr_nm = ? WHERE shop_no = ? AND mem_no = ?", cut(n(r, "mgr_nm"), 50), shop, s(r, "mem_no"));
                    } catch (DataAccessException e) {
                        warn(e);
                    }
                }
                // 생일 양력 / 음력 (POS 패치 45 : tb_member.lunar_yn, Y = 음력).  음력이면 올해 양력 생일 (sol_md) 도 계산
                if (r.containsKey("lunar_yn")) {
                    lunarCol(jdbc);
                    try {
                        String lu = yn(r, "lunar_yn", "N");
                        int y = java.time.LocalDate.now(java.time.ZoneId.of("Asia/Seoul")).getYear();
                        jdbc.update("UPDATE st_member SET lunar_yn = ?, sol_md = ?, sol_yr = ? WHERE shop_no = ? AND mem_no = ?",
                                lu, "Y".equals(lu) ? LunarKr.solarMd(md, y) : null, y, shop, s(r, "mem_no"));
                    } catch (DataAccessException e) {
                        warn(e);
                    }
                }
                break;
            }
            case "tb_grade":
                jdbc.update("INSERT INTO st_grade (shop_no, grade_cd, grade_nm, sort_no) VALUES (?,?,?,?) " +
                        "ON DUPLICATE KEY UPDATE grade_nm = VALUES(grade_nm), sort_no = VALUES(sort_no)",
                        shop, s(r, "grade_cd"), def(cut(s(r, "grade_nm"), 20), s(r, "grade_cd")), d(r, "sort_no").intValue());
                break;
            case "tb_item":
                PosCatalog.add(jdbc, shop, r);
                jdbc.update("INSERT INTO st_item (shop_no, item_cd, item_nm, brand_cd, group_nm, price, cost, sale_yn, item_kind) VALUES (?,?,?,?,?,?,?,?,?) " +
                        "ON DUPLICATE KEY UPDATE item_nm = VALUES(item_nm), brand_cd = VALUES(brand_cd), group_nm = VALUES(group_nm), price = VALUES(price), " +
                        "cost = VALUES(cost), sale_yn = VALUES(sale_yn), item_kind = VALUES(item_kind)",
                        shop, s(r, "item_cd"), def(cut(s(r, "item_nm"), 60), s(r, "item_cd")), cut(n(r, "brand_cd"), 20), cut(n(r, "group_nm"), 30),
                        d(r, "price"), d(r, "cost"), yn(r, "sale_yn", "Y"), cut(n(r, "item_kind"), 1));
                // 정가 (POS tb_item.list_price, add_item_list_price.sql 전이면 건너뜀)
                if (n(r, "list_price") != null)
                    opt(() -> jdbc.update("UPDATE st_item SET list_price = ? WHERE shop_no = ? AND item_cd = ?", d(r, "list_price"), shop, s(r, "item_cd")));
                break;
            case "tb_stock":
                jdbc.update("INSERT INTO st_stock (shop_no, item_cd, qty, upd_dt) VALUES (?,?,?,NOW()) ON DUPLICATE KEY UPDATE qty = VALUES(qty), upd_dt = NOW()",
                        shop, s(r, "item_cd"), d(r, "qty").intValue());
                break;
            case "tb_vendor":
                jdbc.update("INSERT INTO st_vendor (shop_no, vendor_cd, vendor_nm, open_bal) VALUES (?,?,?,?) " +
                        "ON DUPLICATE KEY UPDATE vendor_nm = VALUES(vendor_nm), open_bal = VALUES(open_bal)",
                        shop, s(r, "vendor_cd"), def(cut(s(r, "vendor_nm"), 50), s(r, "vendor_cd")), d(r, "open_bal"));
                // 전화 · 담당자 2명 (add_vendor_pack.sql 전이면 건너뜀)
                opt(() -> jdbc.update("UPDATE st_vendor SET tel = ?, mgr_nm = ?, mgr_hp = ?, mgr_tel = ?, mgr2_nm = ?, mgr2_tel = ? WHERE shop_no = ? AND vendor_cd = ?",
                        cut(n(r, "tel"), 20), cut(n(r, "mgr_nm"), 30), cut(n(r, "mgr_hp"), 20), cut(n(r, "mgr_tel"), 20), cut(n(r, "mgr2_nm"), 30),
                        cut(n(r, "mgr2_tel"), 20), shop, s(r, "vendor_cd")));
                // 미지급 : 이월이 바뀌었을 수 있으니 본사 자료로 다시 계산 (POS 가 보낸 mijigb 는 쓰지 않음)
                mijigb(jdbc, shop, s(r, "vendor_cd"));
                break;
            case "tb_in_h": {
                Date dt = date(r, "in_dt");
                if (dt == null) return;
                String oldV = vendorOf(jdbc, "SELECT vendor_cd FROM st_in_h WHERE shop_no = ? AND in_no = ?", shop, s(r, "in_no"));
                jdbc.update("INSERT INTO st_in_h (shop_no, in_no, in_dt, vendor_cd, supply_amt, vat_amt, in_amt, status) VALUES (?,?,?,?,?,?,?,?) " +
                        "ON DUPLICATE KEY UPDATE in_dt = VALUES(in_dt), vendor_cd = VALUES(vendor_cd), supply_amt = VALUES(supply_amt), vat_amt = VALUES(vat_amt), " +
                        "in_amt = VALUES(in_amt), status = VALUES(status)",
                        shop, s(r, "in_no"), dt, n(r, "vendor_cd"), d(r, "supply_amt"), d(r, "vat_amt"), d(r, "in_amt"), def(cut(n(r, "status"), 1), "N"));
                // 매입 지급액 (현금) · 할인 : POS tb_in_h.cashamt · saleamt (기존 ip01_mst 와 같은 이름) → st_in_h.cash_amt · dc_amt
                //   add_in_cash.sql 전이면 건너뜀, POS 가 안 보내면 그대로
                if (n(r, "cashamt") != null || n(r, "saleamt") != null)
                    opt(() -> jdbc.update("UPDATE st_in_h SET cash_amt = ?, dc_amt = ? WHERE shop_no = ? AND in_no = ?",
                            d(r, "cashamt"), d(r, "saleamt"), shop, s(r, "in_no")));
                mijigb(jdbc, shop, n(r, "vendor_cd"));
                if (oldV != null && !oldV.equals(n(r, "vendor_cd"))) mijigb(jdbc, shop, oldV);   // 거래처를 바꾼 입고
                break;
            }
            case "tb_in_d":
                jdbc.update("INSERT INTO st_in_d (shop_no, in_no, seq, item_cd, qty, cost, amt) VALUES (?,?,?,?,?,?,?) " +
                        "ON DUPLICATE KEY UPDATE item_cd = VALUES(item_cd), qty = VALUES(qty), cost = VALUES(cost), amt = VALUES(amt)",
                        shop, s(r, "in_no"), d(r, "seq").intValue(), s(r, "item_cd"), d(r, "qty").intValue(), d(r, "cost"), d(r, "amt"));
                if (n(r, "svc_qty") != null)
                    opt(() -> jdbc.update("UPDATE st_in_d SET svc_qty = ? WHERE shop_no = ? AND in_no = ? AND seq = ?",
                            d(r, "svc_qty").intValue(), shop, s(r, "in_no"), d(r, "seq").intValue()));
                break;
            case "tb_vendor_pay": {
                Date dt = date(r, "pay_dt");
                if (dt == null) return;
                String oldV = vendorOf(jdbc, "SELECT vendor_cd FROM st_vendor_pay WHERE shop_no = ? AND pay_id = ?", shop, d(r, "pay_id").intValue());
                jdbc.update("INSERT INTO st_vendor_pay (shop_no, pay_id, vendor_cd, pay_dt, amt) VALUES (?,?,?,?,?) " +
                        "ON DUPLICATE KEY UPDATE vendor_cd = VALUES(vendor_cd), pay_dt = VALUES(pay_dt), amt = VALUES(amt)",
                        shop, d(r, "pay_id").intValue(), s(r, "vendor_cd"), dt, d(r, "amt"));
                // 지급 때 할인 (POS tb_vendor_pay.saleamt → dc_amt, add_in_cash.sql 전이면 건너뜀)
                if (n(r, "saleamt") != null)
                    opt(() -> jdbc.update("UPDATE st_vendor_pay SET dc_amt = ? WHERE shop_no = ? AND pay_id = ?", d(r, "saleamt"), shop, d(r, "pay_id").intValue()));
                mijigb(jdbc, shop, s(r, "vendor_cd"));
                if (oldV != null && !oldV.equals(s(r, "vendor_cd"))) mijigb(jdbc, shop, oldV);
                break;
            }
            case "tb_misu_pay": {
                // 도매 수금 (POS tb_misu_pay : 현금 KR · 이체 TR · 카드 CD · 할인 DC)
                Date dt = date(r, "pay_dt");
                if (dt == null) return;
                ws(() -> jdbc.update("INSERT INTO st_misu_pay (shop_no, pay_id, mem_no, pay_dt, amt, saleamt, pay_type, memo, reg_dt) VALUES (?,?,?,?,?,?,?,?,?) " +
                        "ON DUPLICATE KEY UPDATE mem_no = VALUES(mem_no), pay_dt = VALUES(pay_dt), amt = VALUES(amt), saleamt = VALUES(saleamt), " +
                        "pay_type = VALUES(pay_type), memo = VALUES(memo), reg_dt = VALUES(reg_dt)",
                        shop, d(r, "pay_id").intValue(), s(r, "mem_no"), dt, d(r, "amt"), d(r, "saleamt"), def(cut(n(r, "pay_type"), 2), "KR"),
                        cut(n(r, "memo"), 200), ts(r, "reg_dt")));
                break;
            }
            case "tb_card_appr": {
                Timestamp t = ts(r, "appr_dt");
                if (t == null) t = ts(r, "reg_dt");
                Date day = t == null ? null : new Date(t.getTime());
                if (day != null) day = Date.valueOf(day.toLocalDate());
                jdbc.update("INSERT INTO st_card (shop_no, appr_id, sale_no, pay_type, tr_type, amt, inst_mon, card_no, card_nm, acq_nm, appr_no, appr_dt, appr_date, " +
                        "org_appr_id, input_type, status, pos_no) VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?) ON DUPLICATE KEY UPDATE sale_no = VALUES(sale_no), " +
                        "pay_type = VALUES(pay_type), tr_type = VALUES(tr_type), amt = VALUES(amt), inst_mon = VALUES(inst_mon), card_no = VALUES(card_no), " +
                        "card_nm = VALUES(card_nm), acq_nm = VALUES(acq_nm), appr_no = VALUES(appr_no), appr_dt = VALUES(appr_dt), appr_date = VALUES(appr_date), " +
                        "org_appr_id = VALUES(org_appr_id), input_type = VALUES(input_type), status = VALUES(status), pos_no = VALUES(pos_no)",
                        shop, s(r, "appr_id"), cut(n(r, "sale_no"), 30), def(cut(n(r, "pay_type"), 2), "CD"), def(cut(n(r, "tr_type"), 1), "A"),
                        d(r, "amt").abs(), d(r, "inst_mon").intValue(), mask(n(r, "card_no")), cut(n(r, "card_nm"), 30), cut(n(r, "acq_nm"), 30),
                        cut(n(r, "appr_no"), 20), t, day, cut(n(r, "org_appr_id"), 20), cut(n(r, "input_type"), 1), cut(n(r, "status"), 1), cut(n(r, "pos_no"), 10));
                break;
            }
            case "tb_config": {
                String k = s(r, "cfg_key");
                if (!CONF_KEYS.contains(k)) return;
                jdbc.update("INSERT INTO st_shop_conf (shop_no, cfg_key, cfg_val) VALUES (?,?,?) ON DUPLICATE KEY UPDATE cfg_val = VALUES(cfg_val)",
                        shop, k, cut(n(r, "cfg_val"), 200));
                break;
            }
            case "tb_skin_staff":
                jdbc.update("INSERT INTO st_staff (shop_no, staff_cd, staff_nm) VALUES (?,?,?) ON DUPLICATE KEY UPDATE staff_nm = VALUES(staff_nm)",
                        shop, s(r, "staff_cd"), def(cut(s(r, "staff_nm"), 20), s(r, "staff_cd")));
                break;
            case "tb_pass_kind":
                jdbc.update("INSERT INTO st_pass_kind (shop_no, pass_cd, pass_nm, cat, total_cnt, price, months, use_yn) VALUES (?,?,?,?,?,?,?,?) " +
                        "ON DUPLICATE KEY UPDATE pass_nm = VALUES(pass_nm), cat = VALUES(cat), total_cnt = VALUES(total_cnt), price = VALUES(price), " +
                        "months = VALUES(months), use_yn = VALUES(use_yn)",
                        shop, s(r, "pass_cd"), def(cut(s(r, "pass_nm"), 40), s(r, "pass_cd")), def(cut(n(r, "cat"), 1), "K"),
                        d(r, "total_cnt").intValue(), d(r, "price"), d(r, "months").intValue(), yn(r, "use_yn", "Y"));
                break;
            case "tb_mem_pass": {
                Object pr = r.get("price");
                jdbc.update("INSERT INTO st_pass (shop_no, pass_id, mem_no, pass_nm, pass_cd, cat, total_cnt, used_cnt, buy_dt, exp_dt, price, sale_no, status, " +
                        "refund_amt, refund_dt, refund_pay) VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?) ON DUPLICATE KEY UPDATE mem_no = VALUES(mem_no), " +
                        "pass_nm = VALUES(pass_nm), pass_cd = VALUES(pass_cd), cat = VALUES(cat), total_cnt = VALUES(total_cnt), used_cnt = VALUES(used_cnt), " +
                        "buy_dt = VALUES(buy_dt), exp_dt = VALUES(exp_dt), price = VALUES(price), sale_no = VALUES(sale_no), status = VALUES(status), " +
                        "refund_amt = VALUES(refund_amt), refund_dt = VALUES(refund_dt), refund_pay = VALUES(refund_pay)",
                        shop, d(r, "pass_id").intValue(), cut(n(r, "mem_no"), 12), def(cut(s(r, "pass_nm"), 40), "회원권"), cut(n(r, "pass_cd"), 20),
                        cut(n(r, "cat"), 1), d(r, "total_cnt").intValue(), d(r, "used_cnt").intValue(), date(r, "buy_dt"), date(r, "exp_dt"),
                        pr == null || s(r, "price").isEmpty() ? null : d(r, "price"), cut(n(r, "sale_no"), 30), def(cut(n(r, "status"), 1), "A"),
                        s(r, "refund_amt").isEmpty() ? null : d(r, "refund_amt"), ts(r, "refund_dt"), cut(n(r, "refund_pay"), 2));
                break;
            }
            case "tb_pass_use": {
                Timestamp t = ts(r, "use_dt");
                if (t == null) return;
                jdbc.update("INSERT INTO st_pass_use (shop_no, use_id, pass_id, mem_no, use_dt, use_date, book_no, staff_cd, menu_cd, unit_amt, cxl_yn) " +
                        "VALUES (?,?,?,?,?,?,?,?,?,?,?) ON DUPLICATE KEY UPDATE pass_id = VALUES(pass_id), mem_no = VALUES(mem_no), use_dt = VALUES(use_dt), " +
                        "use_date = VALUES(use_date), book_no = VALUES(book_no), staff_cd = VALUES(staff_cd), menu_cd = VALUES(menu_cd), " +
                        "unit_amt = VALUES(unit_amt), cxl_yn = VALUES(cxl_yn)",
                        shop, d(r, "use_id").intValue(), d(r, "pass_id").intValue(), cut(n(r, "mem_no"), 12), t, Date.valueOf(t.toLocalDateTime().toLocalDate()),
                        s(r, "book_no").isEmpty() ? null : (Object) d(r, "book_no").intValue(), cut(n(r, "staff_cd"), 5), cut(n(r, "menu_cd"), 20),
                        d(r, "unit_amt"), yn(r, "cxl_yn", "N"));
                break;
            }
            default:
        }
    }

    // ------------------------------------------------------------ 다시 만들기 (뒤에서, 1000줄씩)
    /** 진행 상황 (화면이 3초마다 읽음) */
    public static final class Job {
        public volatile boolean running, stop;
        public volatile String tbl = "", shop = "", err = "", who = "";
        public volatile long rows, started, ended;
        public final Map<String, Integer> cnt = new java.util.concurrent.ConcurrentHashMap<>();
    }
    public static final Job JOB = new Job();
    static final int PAGE = 1000;

    /** 뒤에서 시작 (이미 돌고 있으면 false).  요청 스레드를 붙잡지 않음 */
    public static synchronized boolean startRebuild(JdbcTemplate jdbc, String who) {
        if (JOB.running) return false;
        JOB.running = true; JOB.stop = false; JOB.err = ""; JOB.tbl = ""; JOB.shop = ""; JOB.rows = 0; JOB.who = who == null ? "" : who;
        JOB.cnt.clear(); JOB.started = System.currentTimeMillis(); JOB.ended = 0;
        Thread t = new Thread(() -> {
            try {
                rebuild(jdbc);
            } catch (Throwable e) {
                JOB.err = String.valueOf(e.getMessage());
                log.error("통계 다시 만들기 실패", e);
            } finally {
                JOB.ended = System.currentTimeMillis();
                JOB.running = false;
            }
        }, "sens-stat-rebuild");
        t.setDaemon(true);
        t.setPriority(Thread.MIN_PRIORITY);
        t.start();
        return true;
    }

    /** sync_row 를 매장 · 표마다 기본키 순으로 1000줄씩 읽어 반영.
     *  (예전 : 한 번에 다 읽어 MySQL 드라이버가 전체를 메모리에 올림 → 자료가 많으면 메모리 부족으로 톰캣이 죽음) */
    public static Map<String, Integer> rebuild(JdbcTemplate jdbc) {
        final Map<String, Integer> cnt = JOB.cnt;
        List<String> shops = jdbc.queryForList("SELECT DISTINCT shop_no FROM sync_row ORDER BY shop_no", String.class);
        BULK.set(Boolean.TRUE);
        try {
            for (final String tbl : TABLES) {
                JOB.tbl = tbl;
                int c = 0;
                for (String shop : shops) {
                    JOB.shop = shop;
                    String last = "";
                    while (true) {
                        if (JOB.stop) { JOB.err = "멈춤 (" + tbl + " " + shop + " 까지)"; return cnt; }
                        List<Map<String, Object>> page = jdbc.queryForList("SELECT row_key, data FROM sync_row WHERE shop_no = ? AND tbl = ? AND row_key > ? " +
                                "AND del_yn = 'N' ORDER BY row_key LIMIT " + PAGE, shop, tbl, last);
                        if (page.isEmpty()) break;
                        for (Map<String, Object> rw : page) {
                            Map<String, Object> r;
                            try {
                                r = PosJson.obj(String.valueOf(rw.get("data")));
                            } catch (RuntimeException e) {
                                r = null;
                            }
                            if (r != null) {
                                try {
                                    put(jdbc, shop, tbl, r);
                                } catch (DataAccessException e) {
                                    warn(e);
                                } catch (RuntimeException e) {
                                    log.warn("통계 자료 반영 실패 (" + tbl + " " + rw.get("row_key") + ") : " + e.getMessage());
                                }
                                c++;
                                JOB.rows++;
                            }
                        }
                        last = String.valueOf(page.get(page.size() - 1).get("row_key"));
                        cnt.put(tbl, c);
                        if (page.size() < PAGE) break;
                        try { Thread.sleep(20); } catch (InterruptedException e) { Thread.currentThread().interrupt(); return cnt; }   // 판매 전송에 틈
                    }
                }
                cnt.put(tbl, c);
            }
        } finally {
            BULK.remove();
        }
        JOB.tbl = "거래처 미지급";
        JOB.shop = "";
        mijigbAll(jdbc, null);
        JOB.tbl = "";
        return cnt;
    }

    // ------------------------------------------------------------ 거래처 미지급 (st_vendor.mijigb, add_mijigb.sql)
    /** 미지급 = 이월 (open_bal) + 매입 (삭제 아닌 입고) - 지급 (입고 때 지급액 cash_amt + 지급 등록 amt) - 할인 (입고 dc_amt + 지급 dc_amt).  본사 st_ 자료로 계산
     *  st_in_h.cash_amt · dc_amt 는 add_in_cash.sql 로 만듦 (POS tb_in_h.cashamt · saleamt) */
    static final String MIJIGB = "st_vendor.open_bal "
            + "+ IFNULL((SELECT SUM(h.in_amt - h.cash_amt - h.dc_amt) FROM st_in_h h WHERE h.shop_no = st_vendor.shop_no AND h.vendor_cd = st_vendor.vendor_cd AND h.status = 'N'), 0) "
            + "- IFNULL((SELECT SUM(p.amt + p.dc_amt) FROM st_vendor_pay p WHERE p.shop_no = st_vendor.shop_no AND p.vendor_cd = st_vendor.vendor_cd), 0)";
    /** 통계 다시 만들기 중 : 줄마다 계산하지 않음 (끝에 mijigbAll) */
    private static final ThreadLocal<Boolean> BULK = new ThreadLocal<>();

    /** 거래처 한 곳 다시 계산 */
    static void mijigb(JdbcTemplate jdbc, String shop, String vendor) {
        if (vendor == null || vendor.isEmpty() || BULK.get() != null) return;
        opt(() -> jdbc.update("UPDATE st_vendor SET mijigb = " + MIJIGB + " WHERE shop_no = ? AND vendor_cd = ?", shop, vendor));
    }

    /** 매장 전체 (shop = null 이면 모든 매장) 다시 계산 */
    public static int mijigbAll(JdbcTemplate jdbc, String shop) {
        final int[] n = {0};
        opt(() -> n[0] = shop == null
                ? jdbc.update("UPDATE st_vendor SET mijigb = " + MIJIGB)
                : jdbc.update("UPDATE st_vendor SET mijigb = " + MIJIGB + " WHERE shop_no = ?", shop));
        return n[0];
    }

    private static String vendorOf(JdbcTemplate jdbc, String sql, Object... a) {
        if (BULK.get() != null) return null;   // 다시 만들기 : 끝에 한 번에 계산
        List<String> l = jdbc.queryForList(sql, String.class, a);
        return l.isEmpty() ? null : l.get(0);
    }

    // ------------------------------------------------------------ 도우미
    private static void warn(DataAccessException e) {
        if (!warned) {
            warned = true;
            log.warn("통계 자료 반영 건너뜀 (sql/add_stat.sql 실행 필요) : " + e.getMostSpecificCause().getMessage());
        }
    }

    static String def(String v, String d) { return v == null || v.isEmpty() ? d : v; }

    static String yn(Map<String, Object> r, String k, String d) {
        String v = s(r, k).toUpperCase();
        return "Y".equals(v) || "N".equals(v) ? v : d;
    }

    /** 카드번호 : 앞 6 · 뒤 4 만 남기고 가림 (POS 가 이미 가렸어도 한 번 더) */
    static String mask(String no) {
        if (no == null) return null;
        String dg = no.replaceAll("[^0-9*]", "");
        if (dg.length() < 10) return cut(no, 20);
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < dg.length(); i++) b.append(i < 6 || i >= dg.length() - 4 ? dg.charAt(i) : '*');
        String m = b.toString();
        return m.length() == 16 ? m.substring(0, 4) + "-" + m.substring(4, 8) + "-" + m.substring(8, 12) + "-" + m.substring(12) : cut(m, 20);
    }

    /** 날짜 : "2026-11-30", "2026-11-30 12:00:00", "20261130" */
    public static Date date(Map<String, Object> r, String k) {
        String v = s(r, k);
        if (v.length() >= 10 && v.charAt(4) == '-') v = v.substring(0, 10);
        else if (v.matches("\\d{8}.*")) v = v.substring(0, 4) + "-" + v.substring(4, 6) + "-" + v.substring(6, 8);
        else return null;
        try { return Date.valueOf(v); } catch (IllegalArgumentException e) { return null; }
    }

    static Timestamp ts(Map<String, Object> r, String k) {
        String v = s(r, k).replace('T', ' ');
        if (v.length() < 10) return null;
        if (v.length() == 10) v += " 00:00:00";
        if (v.length() == 16) v += ":00";
        try { return Timestamp.valueOf(v.length() > 19 ? v.substring(0, 19) : v); } catch (IllegalArgumentException e) { return null; }
    }

    static BigDecimal zero(BigDecimal v) { return v == null ? BigDecimal.ZERO : v; }
}
