package com.sens.lush;

import static com.sens.lush.util.PosConf.*;

import java.io.IOException;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.*;
import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowCallbackHandler;
import org.springframework.stereotype.Controller;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;

/**
 * 모바일 장바구니 (휴대폰 → 본사 서버).  화면 : /m/  (webapp/resources/m/index.html)   API : /m/api/*  (POST, 폼 값, 응답 JSON)
 *   매장 구분 : t = 기기 키 (POS 6자리 연결 코드로 받은 것, m_device)   또는 예전 방식 s = 매장번호, k = 모바일 키 (QR)
 *   상품 · 즐겨찾기 · 세트 : 매장 전송 프로그램이 올린 m_item · m_fav · m_set
 *   장바구니 : mcart_h · mcart_d  → 매장 POS [모바일] 이 /api/mcart_list 로 받아 감
 */
@Controller
public class pos_mobile_Controller {
    private static final Logger log = LoggerFactory.getLogger(pos_mobile_Controller.class);
    static final DateTimeFormatter YMD = DateTimeFormatter.ofPattern("yyyyMMdd");

    /** 본사 DB (MySQL sens_pos) */
    @Autowired @Qualifier("jdbcSensdb") private JdbcTemplate jdbc;
    @Autowired @Qualifier("txSensdb") private TransactionTemplate tx;

    static String today() { return LocalDate.now(KST).format(YMD); }

    /** 사용자에게 그대로 보여 줄 오류 */
    static class UserErr extends RuntimeException {
        private static final long serialVersionUID = 1L;
        UserErr(String s) { super(s); }
    }

    /** /m 또는 /m/ → 화면 */
    @GetMapping({"/m", "/m/"})
    public String page() { return "forward:/resources/m/index.html"; }

    /** /m/stock → 휴대폰 재고조사 화면 */
    @GetMapping({"/m/stock", "/m/stock/"})
    public String stockPage() { return "forward:/resources/m/stock.html"; }

    /**
     * 휴대폰 연결 : POS 가 만든 6자리 연결 코드 + 휴대폰 이름 → 기기 키 (t)
     *   같은 IP 에서 10분 안에 10번 틀리면 10분 동안 막음
     */
    @PostMapping("/m/pair")
    public void pair(@RequestParam(value = "code", defaultValue = "") String code,
                     @RequestParam(value = "nm", defaultValue = "") String nm,
                     HttpServletRequest req, HttpServletResponse res) throws IOException {
        String who = "pair:" + req.getRemoteAddr();
        try {
            int wait = AuthGuard.blockedMinutes(who);
            if (wait > 0) { json(res, 200, "{\"err\":" + js("여러 번 틀려 " + wait + "분 동안 막혔습니다. 잠시 후 다시 하세요.") + "}"); return; }
            String c = code.replaceAll("[^0-9]", "");
            if (c.length() != 6) { AuthGuard.fail(who); json(res, 200, "{\"err\":\"연결 코드는 숫자 6자리입니다\"}"); return; }
            String token = newKey() + newKey();
            String o = tx.execute(st -> {
                List<Map<String, Object>> r = jdbc.queryForList("SELECT d.dev_id, d.shop_no, IFNULL(s.shop_nm, '') AS shop_nm, IFNULL(s.status, 'S') AS st " +
                        "FROM m_device d LEFT JOIN pos_shop s ON s.shop_no = d.shop_no " +
                        "WHERE d.pair_code = ? AND d.status = 'P' AND d.code_exp > NOW() FOR UPDATE", c);
                if (r.isEmpty()) return null;
                Map<String, Object> m = r.get(0);
                if ("S".equals(m.get("st"))) return "{\"err\":\"사용이 정지된 매장입니다\"}";
                long id = ((Number) m.get("dev_id")).longValue();
                String name = cut(nm.trim(), 30);
                jdbc.update("UPDATE m_device SET status = 'A', pair_code = NULL, code_exp = NULL, token_hash = ?, " +
                        "dev_nm = CASE WHEN ? = '' THEN dev_nm ELSE ? END, pair_dt = NOW(), last_dt = NOW(), last_ip = ? WHERE dev_id = ?",
                        sha256(token), name, name, cut(req.getRemoteAddr(), 45), id);
                return "{\"ok\":1,\"t\":" + js(token) + ",\"shop\":" + js((String) m.get("shop_no")) +
                        ",\"store\":" + js(nz((String) m.get("shop_nm"))) + "}";
            });
            if (o == null) {
                AuthGuard.fail(who);
                json(res, 200, "{\"err\":\"연결 코드가 맞지 않거나 5분이 지났습니다. POS 에서 새 코드를 받으세요.\"}");
                return;
            }
            AuthGuard.ok(who);
            json(res, 200, o);
        } catch (Exception e) {
            log.error("휴대폰 연결 오류", e);
            json(res, 500, "{\"err\":" + js("서버 오류 : " + e.getMessage()) + "}");
        }
    }

    @PostMapping("/m/api/{fn}")
    public void api(@PathVariable("fn") String fn,
                    @RequestParam(value = "s", defaultValue = "") String shop,
                    @RequestParam(value = "k", defaultValue = "") String key,
                    @RequestParam(value = "t", defaultValue = "") String tok,
                    @RequestParam Map<String, String> p,
                    HttpServletRequest req, HttpServletResponse res) throws IOException {
        try {
            String no0, store, devNm = "";
            if (!tok.trim().isEmpty()) {
                // 기기 키 (POS 연결 코드로 연결한 휴대폰)
                List<Map<String, Object>> d = jdbc.queryForList("SELECT d.dev_id, d.shop_no, IFNULL(d.dev_nm, '') AS dev_nm, " +
                        "IFNULL(s.shop_nm, '') AS shop_nm, IFNULL(s.status, 'S') AS status, " +
                        "CASE WHEN d.last_dt IS NULL OR d.last_dt < NOW() - INTERVAL 5 MINUTE THEN 1 ELSE 0 END AS touch " +
                        "FROM m_device d LEFT JOIN pos_shop s ON s.shop_no = d.shop_no WHERE d.token_hash = ? AND d.status = 'A'", sha256(tok.trim()));
                if (d.isEmpty()) { json(res, 401, "{\"err\":\"휴대폰 연결이 끊겼습니다. POS 에서 연결 코드를 받아 다시 연결하세요\"}"); return; }
                Map<String, Object> m = d.get(0);
                if ("S".equals(m.get("status"))) { json(res, 200, "{\"err\":\"사용이 정지된 매장입니다\"}"); return; }
                no0 = (String) m.get("shop_no"); store = nz((String) m.get("shop_nm")); devNm = nz((String) m.get("dev_nm"));
                if (((Number) m.get("touch")).intValue() == 1)
                    jdbc.update("UPDATE m_device SET last_dt = NOW(), last_ip = ? WHERE dev_id = ?", cut(req.getRemoteAddr(), 45), m.get("dev_id"));
            } else {
                // 예전 방식 : 매장 QR (s · k)
                List<Map<String, Object>> sh = jdbc.queryForList("SELECT shop_nm, status, m_key FROM pos_shop WHERE shop_no = ?", shop.trim());
                String mk = sh.isEmpty() ? "" : nz((String) sh.get(0).get("m_key"));
                if (mk.isEmpty() || !same(mk, key)) { json(res, 401, "{\"err\":\"휴대폰을 매장에 연결해 주세요\"}"); return; }
                if ("S".equals(sh.get(0).get("status"))) { json(res, 200, "{\"err\":\"사용이 정지된 매장입니다\"}"); return; }
                no0 = shop.trim(); store = nz((String) sh.get(0).get("shop_nm"));
            }
                        final String no = no0;
            String o;
            try {
                switch (fn) {
                    case "hello":  o = "{\"ok\":1,\"shop\":" + js(no) + ",\"store\":" + js(store) + ",\"dev_nm\":" + js(devNm) + ",\"items\":" + count(no) + ",\"nail\":" + nail(no) + "}"; break;
                    case "fav":    o = fav(no); break;
                    case "items":  o = items(no, nz(p.get("q")).trim(), nz(p.get("fav")).trim()); break;
                    case "carts":  o = carts(no); break;
                    case "cart":   o = cart(no, num(nz(p.get("seq")), 0)); break;
                    case "save":   o = tx.execute(st -> save(no, p)); break;
                    case "cancel": o = tx.execute(st -> cancel(no, num(nz(p.get("seq")), 0))); break;
                    case "stk_list": o = stkList(no); break;
                    case "stk_item": o = stkItem(no, nz(p.get("chk")), nz(p.get("q")).trim()); break;
                    case "stk_scan": o = tx.execute(st -> stkScan(no, p)); break;
                    case "stk_undo": o = tx.execute(st -> stkUndo(no, nz(p.get("chk")), num(nz(p.get("id")), 0), nz(p.get("dev")))); break;
                    case "stk_mine": o = stkMine(no, nz(p.get("chk")), nz(p.get("dev"))); break;
                    default: json(res, 404, "{\"err\":\"없는 기능\"}"); return;
                }
            } catch (UserErr e) {
                o = "{\"err\":" + js(e.getMessage()) + "}";
            }
            json(res, 200, o);
        } catch (Exception e) {
            log.error("모바일 오류 " + fn, e);
            json(res, 500, "{\"err\":" + js("서버 오류 : " + e.getMessage()) + "}");
        }
    }

    /** 네일 매장 (시술 메뉴가 있음) 이면 1 : 휴대폰 [사진] 버튼.  add_nail.sql 전이면 0 */
    int nail(String shop) {
        try {
            Long n = jdbc.queryForObject("SELECT COUNT(*) FROM m_nail_menu WHERE shop_no = ?", Long.class, shop);
            return n != null && n > 0 ? 1 : 0;
        } catch (org.springframework.dao.DataAccessException e) {
            return 0;
        }
    }

    long count(String shop) {
        Long n = jdbc.queryForObject("SELECT COUNT(*) FROM m_item WHERE shop_no = ?", Long.class, shop);
        return n == null ? 0 : n;
    }

    // ------------------------------------------------------------ 상품
    String fav(String shop) {
        StringBuilder sb = new StringBuilder("[");
        jdbc.query("SELECT fav_cd, fav_nm FROM m_fav WHERE shop_no = ? AND use_yn = 'Y' ORDER BY sort_no, fav_cd", (RowCallbackHandler) rs -> {
            if (sb.length() > 1) sb.append(',');
            sb.append("{\"cd\":").append(js(rs.getString(1))).append(",\"nm\":").append(js(rs.getString(2))).append('}');
        }, shop);
        return sb.append(']').toString();
    }

    /** m_set_d 표가 있는지 (add_set_d.sql 실행 여부, 한 번만 확인) */
    private volatile Boolean setDOk;
    boolean setDOk() {
        if (setDOk == null) {
            try {
                jdbc.queryForObject("SELECT COUNT(*) FROM m_set_d WHERE 1 = 0", Integer.class);
                setDOk = Boolean.TRUE;
            } catch (Exception e) {
                setDOk = Boolean.FALSE;
            }
        }
        return setDOk;
    }

    String items(String shop, String q, String fav) {
        StringBuilder sb = new StringBuilder("[");
        if (!fav.isEmpty()) {
            addItems(sb, "SELECT item_cd, item_nm, IFNULL(item_cn, ''), price, IFNULL(list_price, 0) FROM m_item " +
                    "WHERE shop_no = ? AND sale_yn = 'Y' AND fav_cd = ? ORDER BY fav_sort, item_nm LIMIT 300", shop, fav);
            return sb.append(']').toString();
        }
        if (q.isEmpty()) return "[]";
        String like = "%" + q.replace("\\", "").replace("%", "").replace("_", "\\_") + "%";
        // 세트 : 구성 (m_set_d → 상품명 × 수량) 을 cn 칸에 보여 줌 (add_set_d.sql 전이면 구성 없이)
        String comp = setDOk() ? "(SELECT GROUP_CONCAT(CONCAT(IFNULL(i.item_nm, d.item_cd), ' x', d.qty) ORDER BY d.seq SEPARATOR ', ') " +
                "FROM m_set_d d LEFT JOIN m_item i ON i.shop_no = d.shop_no AND i.item_cd = d.item_cd " +
                "WHERE d.shop_no = m_set.shop_no AND d.set_cd = m_set.set_cd)" : "''";
        jdbc.query("SELECT set_cd, set_nm, set_price, IFNULL(" + comp + ", '') FROM m_set WHERE shop_no = ? AND use_yn = 'Y' " +
                "AND (fr_dt IS NULL OR fr_dt <= CURDATE()) AND (to_dt IS NULL OR to_dt >= CURDATE()) " +
                "AND (set_cd = ? OR set_nm LIKE ?) ORDER BY set_nm LIMIT 20", (RowCallbackHandler) rs -> {
                    if (sb.length() > 1) sb.append(',');
                    sb.append("{\"k\":\"S\",\"cd\":").append(js(rs.getString(1))).append(",\"nm\":").append(js("[세트] " + rs.getString(2)))
                      .append(",\"cn\":").append(js(rs.getString(4))).append(",\"price\":").append(rs.getLong(3)).append(",\"list\":").append(rs.getLong(3)).append('}');
                }, shop, q, like);
        addItems(sb, "SELECT item_cd, item_nm, IFNULL(item_cn, ''), price, IFNULL(list_price, 0) FROM m_item " +
                "WHERE shop_no = ? AND sale_yn = 'Y' AND (item_cd = ? OR item_cd LIKE ? OR item_nm LIKE ? OR item_cn LIKE ?) " +
                "ORDER BY CASE WHEN item_cd = ? THEN 0 ELSE 1 END, item_nm LIMIT 40", shop, q, q.replace("%", "") + "%", like, like, q);
        return sb.append(']').toString();
    }

    void addItems(StringBuilder sb, String sql, Object... args) {
        jdbc.query(sql, (RowCallbackHandler) rs -> {
            if (sb.length() > 1) sb.append(',');
            long price = rs.getLong(4), list = rs.getLong(5);
            sb.append("{\"k\":\"I\",\"cd\":").append(js(rs.getString(1))).append(",\"nm\":").append(js(rs.getString(2)))
              .append(",\"cn\":").append(js(rs.getString(3))).append(",\"price\":").append(price)
              .append(",\"list\":").append(list > 0 ? list : price).append('}');
        }, args);
    }

    // ------------------------------------------------------------ 장바구니
    String carts(String shop) {
        StringBuilder sb = new StringBuilder("[");
        jdbc.query("SELECT cart_seq, IFNULL(memo, ''), IFNULL(staff, ''), status, item_cnt, tot_amt, " +
                "DATE_FORMAT(COALESCE(upd_dt, reg_dt), '%H:%i'), IFNULL(pos_no, '') " +
                "FROM mcart_h WHERE shop_no = ? AND cart_dt = ? ORDER BY cart_seq DESC", (RowCallbackHandler) rs -> {
                    if (sb.length() > 1) sb.append(',');
                    sb.append("{\"seq\":").append(rs.getInt(1)).append(",\"memo\":").append(js(rs.getString(2)))
                      .append(",\"staff\":").append(js(rs.getString(3))).append(",\"st\":").append(js(rs.getString(4)))
                      .append(",\"cnt\":").append(rs.getLong(5)).append(",\"amt\":").append(rs.getLong(6))
                      .append(",\"tm\":").append(js(rs.getString(7))).append(",\"pos\":").append(js(rs.getString(8))).append('}');
                }, shop, today());
        return sb.append(']').toString();
    }

    String cart(String shop, int seq) {
        String dt = today();
        List<Map<String, Object>> h = jdbc.queryForList(
                "SELECT IFNULL(memo, '') AS memo, IFNULL(staff, '') AS staff, status FROM mcart_h WHERE shop_no = ? AND cart_dt = ? AND cart_seq = ?",
                shop, dt, seq);
        if (h.isEmpty()) throw new UserErr(seq + " 번 장바구니가 없습니다");
        StringBuilder sb = new StringBuilder();
        jdbc.query("SELECT d.kind, d.item_cd, d.qty, d.price, " +
                "CASE WHEN d.kind = 'S' THEN CONCAT('[세트] ', IFNULL(s.set_nm, d.item_cd)) ELSE IFNULL(i.item_nm, d.item_cd) END, " +
                "IFNULL(i.item_cn, ''), IFNULL(i.list_price, 0) " +
                "FROM mcart_d d LEFT JOIN m_item i ON i.shop_no = d.shop_no AND i.item_cd = d.item_cd AND d.kind = 'I' " +
                "LEFT JOIN m_set s ON s.shop_no = d.shop_no AND s.set_cd = d.item_cd AND d.kind = 'S' " +
                "WHERE d.shop_no = ? AND d.cart_dt = ? AND d.cart_seq = ? ORDER BY d.line_no", (RowCallbackHandler) rs -> {
                    if (sb.length() > 0) sb.append(',');
                    long price = rs.getLong(4), list = rs.getLong(7);
                    sb.append("{\"k\":").append(js(rs.getString(1))).append(",\"cd\":").append(js(rs.getString(2)))
                      .append(",\"qty\":").append(rs.getInt(3)).append(",\"price\":").append(price)
                      .append(",\"nm\":").append(js(rs.getString(5))).append(",\"cn\":").append(js(rs.getString(6)))
                      .append(",\"list\":").append(list > 0 ? list : price).append('}');
                }, shop, dt, seq);
        Map<String, Object> r = h.get(0);
        return "{\"seq\":" + seq + ",\"memo\":" + js((String) r.get("memo")) + ",\"staff\":" + js((String) r.get("staff")) +
                ",\"st\":" + js((String) r.get("status")) + ",\"lines\":[" + sb + "]}";
    }

    // lines = "I:바코드:수량;S:세트코드:수량;..."   seq = 0 이면 새 장바구니
    String save(String shop, Map<String, String> p) {
        String dt = today();
        int seq = num(nz(p.get("seq")), 0);
        String memo = cut(nz(p.get("memo")).trim(), 60), staff = cut(nz(p.get("staff")).trim(), 20);
        List<String[]> ls = new ArrayList<>();
        for (String t : nz(p.get("lines")).split(";")) {
            String[] f = t.split(":", 3);
            if (f.length != 3 || f[1].isEmpty()) continue;
            int q = num(f[2], 0);
            if (q > 0 && q < 1000) ls.add(f);
        }
        if (ls.isEmpty()) throw new UserErr("담긴 상품이 없습니다");
        if (ls.size() > 200) throw new UserErr("한 장바구니에 200 줄까지 담을 수 있습니다");
        if (seq > 0) {
            List<String> st = jdbc.queryForList("SELECT status FROM mcart_h WHERE shop_no = ? AND cart_dt = ? AND cart_seq = ? FOR UPDATE",
                    String.class, shop, dt, seq);
            if (st.isEmpty()) throw new UserErr(seq + " 번 장바구니가 없습니다");
            if (!"W".equals(st.get(0))) throw new UserErr(seq + " 번은 이미 POS 에서 불러갔거나 취소된 장바구니입니다. 새 장바구니로 저장하세요.");
            jdbc.update("DELETE FROM mcart_d WHERE shop_no = ? AND cart_dt = ? AND cart_seq = ?", shop, dt, seq);
        } else {
            // 번호 : 매장 · 날짜별 1 번부터 (같은 매장이 동시에 저장해도 겹치지 않게 매장 줄을 잠금)
            jdbc.queryForList("SELECT shop_no FROM pos_shop WHERE shop_no = ? FOR UPDATE", shop);
            Integer next = jdbc.queryForObject("SELECT IFNULL(MAX(cart_seq), 0) + 1 FROM mcart_h WHERE shop_no = ? AND cart_dt = ?", Integer.class, shop, dt);
            seq = next == null ? 1 : next;
            jdbc.update("INSERT INTO mcart_h (shop_no, cart_dt, cart_seq, memo, staff, status, item_cnt, tot_amt, reg_dt) VALUES (?, ?, ?, ?, ?, 'W', 0, 0, NOW())",
                    shop, dt, seq, memo, staff);
        }
        long cnt = 0, amt = 0;
        int line = 0;
        for (String[] f : ls) {
            String kind = "S".equals(f[0]) ? "S" : "I";
            int qty = num(f[2], 0);
            List<Long> pr = kind.equals("S")
                    ? jdbc.queryForList("SELECT set_price FROM m_set WHERE shop_no = ? AND set_cd = ? AND use_yn = 'Y'", Long.class, shop, f[1])
                    : jdbc.queryForList("SELECT price FROM m_item WHERE shop_no = ? AND item_cd = ? AND sale_yn = 'Y'", Long.class, shop, f[1]);
            if (pr.isEmpty()) throw new UserErr(f[1] + " : 없거나 판매중지된 " + (kind.equals("S") ? "세트" : "제품") + "입니다");
            long price = pr.get(0) == null ? 0 : pr.get(0);
            jdbc.update("INSERT INTO mcart_d (shop_no, cart_dt, cart_seq, line_no, kind, item_cd, qty, price) VALUES (?, ?, ?, ?, ?, ?, ?, ?)",
                    shop, dt, seq, ++line, kind, f[1], qty, price);
            cnt += qty;
            amt += qty * price;
        }
        jdbc.update("UPDATE mcart_h SET memo = ?, staff = ?, item_cnt = ?, tot_amt = ?, upd_dt = NOW() WHERE shop_no = ? AND cart_dt = ? AND cart_seq = ?",
                memo, staff, cnt, amt, shop, dt, seq);
        return "{\"ok\":1,\"seq\":" + seq + ",\"cnt\":" + cnt + ",\"amt\":" + amt + "}";
    }

    String cancel(String shop, int seq) {
        int n = jdbc.update("UPDATE mcart_h SET status = 'C', upd_dt = NOW() WHERE shop_no = ? AND cart_dt = ? AND cart_seq = ? AND status = 'W'",
                shop, today(), seq);
        if (n == 0) throw new UserErr("대기 중인 장바구니만 취소할 수 있습니다");
        return "{\"ok\":1}";
    }

    // ------------------------------------------------------------ 재고조사 (휴대폰)
    //   조사 목록 : POS 가 시작한 진행중 조사 (mstk_h W)
    //   찍기     : mstk_scan 에 한 줄 (POS 재고조사 화면이 받아 가서 실사 수량에 더함)
    String stkList(String shop) {
        StringBuilder sb = new StringBuilder("[");
        jdbc.query("SELECT h.chk_no, IFNULL(h.title, ''), DATE_FORMAT(h.reg_dt, '%m-%d %H:%i'), " +
                "(SELECT IFNULL(SUM(s.qty), 0) FROM mstk_scan s WHERE s.shop_no = h.shop_no AND s.chk_no = h.chk_no) " +
                "FROM mstk_h h WHERE h.shop_no = ? AND h.status = 'W' ORDER BY h.reg_dt DESC", (RowCallbackHandler) rs -> {
                    if (sb.length() > 1) sb.append(',');
                    sb.append("{\"chk\":").append(js(rs.getString(1))).append(",\"title\":").append(js(rs.getString(2)))
                      .append(",\"dt\":").append(js(rs.getString(3))).append(",\"tot\":").append(rs.getLong(4)).append('}');
                }, shop);
        return sb.append(']').toString();
    }

    void stkOpenChk(String shop, String chk) {
        List<String> st = jdbc.queryForList("SELECT status FROM mstk_h WHERE shop_no = ? AND chk_no = ?", String.class, shop, chk);
        if (st.isEmpty()) throw new UserErr("없는 재고조사입니다. 목록을 새로 고르세요.");
        if (!"W".equals(st.get(0))) throw new UserErr("이미 끝난 재고조사입니다 (POS 에서 확정 · 삭제됨).");
    }

    /** 바코드 · 상품명 찾기 + 이 조사에서 지금까지 센 수량 */
    String stkItem(String shop, String chk, String q) {
        if (q.isEmpty()) return "[]";
        String like = "%" + q.replace("\\", "").replace("%", "").replace("_", "\\_") + "%";
        StringBuilder sb = new StringBuilder("[");
        jdbc.query("SELECT i.item_cd, i.item_nm, IFNULL(i.item_cn, ''), " +
                "(SELECT IFNULL(SUM(s.qty), 0) FROM mstk_scan s WHERE s.shop_no = i.shop_no AND s.chk_no = ? AND s.item_cd = i.item_cd) " +
                "FROM m_item i WHERE i.shop_no = ? AND (i.item_cd = ? OR i.item_cd LIKE ? OR i.item_nm LIKE ? OR i.item_cn LIKE ?) " +
                "ORDER BY CASE WHEN i.item_cd = ? THEN 0 ELSE 1 END, i.item_nm LIMIT 40", (RowCallbackHandler) rs -> {
                    if (sb.length() > 1) sb.append(',');
                    sb.append("{\"cd\":").append(js(rs.getString(1))).append(",\"nm\":").append(js(rs.getString(2)))
                      .append(",\"cn\":").append(js(rs.getString(3))).append(",\"cnt\":").append(rs.getLong(4)).append('}');
                }, chk, shop, q, q.replace("%", "") + "%", like, like, q);
        return sb.append(']').toString();
    }

    /** chk · cd · qty (+/-) · staff · loc · dev */
    String stkScan(String shop, Map<String, String> p) {
        String chk = nz(p.get("chk")).trim(), cd = cut(nz(p.get("cd")).trim(), 20);
        int qty = num(nz(p.get("qty")), 0);
        if (qty == 0 || qty > 9999 || qty < -9999) throw new UserErr("수량은 1 ~ 9999 입니다");
        stkOpenChk(shop, chk);
        List<String> nm = jdbc.queryForList("SELECT item_nm FROM m_item WHERE shop_no = ? AND item_cd = ?", String.class, shop, cd);
        if (nm.isEmpty()) throw new UserErr(cd + " : 등록되지 않은 바코드입니다");
        Long now = jdbc.queryForObject("SELECT IFNULL(SUM(qty), 0) FROM mstk_scan WHERE shop_no = ? AND chk_no = ? AND item_cd = ?",
                Long.class, shop, chk, cd);
        long cur = now == null ? 0 : now;
        if (cur + qty < 0) throw new UserErr("이 상품은 지금까지 " + cur + "개 셌습니다. 0 개 아래로 뺄 수 없습니다");
        jdbc.update("INSERT INTO mstk_scan (shop_no, chk_no, item_cd, qty, staff, loc, dev, scan_dt) VALUES (?, ?, ?, ?, ?, ?, ?, NOW())",
                shop, chk, cd, qty, cut(nz(p.get("staff")).trim(), 20), cut(nz(p.get("loc")).trim(), 20), cut(nz(p.get("dev")), 40));
        Long id = jdbc.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
        return "{\"ok\":1,\"id\":" + id + ",\"cd\":" + js(cd) + ",\"nm\":" + js(nm.get(0)) + ",\"qty\":" + qty + ",\"cnt\":" + (cur + qty) + "}";
    }

    /** 내가 찍은 줄 되돌리기 : 반대 수량 줄을 추가 (POS 가 이미 받아 갔어도 다음에 빼짐) */
    String stkUndo(String shop, String chk, int id, String dev) {
        stkOpenChk(shop, chk);
        List<Map<String, Object>> r = jdbc.queryForList("SELECT item_cd, qty, undone, undo_of, IFNULL(dev, '') AS dev FROM mstk_scan " +
                "WHERE scan_id = ? AND shop_no = ? AND chk_no = ? FOR UPDATE", id, shop, chk);
        if (r.isEmpty()) throw new UserErr("없는 줄입니다");
        Map<String, Object> m = r.get(0);
        if (m.get("undo_of") != null) throw new UserErr("되돌리기 줄은 다시 되돌릴 수 없습니다");
        if ("Y".equals(m.get("undone"))) throw new UserErr("이미 되돌린 줄입니다");
        if (!dev.isEmpty() && !dev.equals(m.get("dev"))) throw new UserErr("다른 휴대폰이 찍은 줄입니다");
        int q = ((Number) m.get("qty")).intValue();
        jdbc.update("INSERT INTO mstk_scan (shop_no, chk_no, item_cd, qty, staff, loc, dev, undo_of, scan_dt) " +
                "SELECT shop_no, chk_no, item_cd, -qty, staff, loc, dev, scan_id, NOW() FROM mstk_scan WHERE scan_id = ?", id);
        jdbc.update("UPDATE mstk_scan SET undone = 'Y' WHERE scan_id = ?", id);
        return "{\"ok\":1,\"cd\":" + js((String) m.get("item_cd")) + ",\"qty\":" + (-q) + "}";
    }

    /** 이 휴대폰이 찍은 최근 100 줄 + 합계 */
    String stkMine(String shop, String chk, String dev) {
        StringBuilder sb = new StringBuilder("[");
        long[] tot = { 0 };
        jdbc.query("SELECT s.scan_id, s.item_cd, IFNULL(i.item_nm, s.item_cd), s.qty, s.undone, IFNULL(s.undo_of, 0), " +
                "IFNULL(s.loc, ''), DATE_FORMAT(s.scan_dt, '%H:%i') FROM mstk_scan s " +
                "LEFT JOIN m_item i ON i.shop_no = s.shop_no AND i.item_cd = s.item_cd " +
                "WHERE s.shop_no = ? AND s.chk_no = ? AND s.dev = ? ORDER BY s.scan_id DESC LIMIT 100", (RowCallbackHandler) rs -> {
                    if (sb.length() > 1) sb.append(',');
                    sb.append("{\"id\":").append(rs.getLong(1)).append(",\"cd\":").append(js(rs.getString(2)))
                      .append(",\"nm\":").append(js(rs.getString(3))).append(",\"qty\":").append(rs.getInt(4))
                      .append(",\"undone\":").append(js(rs.getString(5))).append(",\"undo\":").append(rs.getLong(6))
                      .append(",\"loc\":").append(js(rs.getString(7))).append(",\"tm\":").append(js(rs.getString(8))).append('}');
                }, shop, chk, dev);
        Long t = jdbc.queryForObject("SELECT IFNULL(SUM(qty), 0) FROM mstk_scan WHERE shop_no = ? AND chk_no = ? AND dev = ?", Long.class, shop, chk, dev);
        tot[0] = t == null ? 0 : t;
        return "{\"tot\":" + tot[0] + ",\"rows\":" + sb.append(']') + "}";
    }

    // ------------------------------------------------------------ 도우미
    static String js(String s) {
        if (s == null) return "\"\"";
        StringBuilder b = new StringBuilder("\"");
        for (char ch : s.toCharArray()) {
            switch (ch) {
                case '"': b.append("\\\""); break;
                case '\\': b.append("\\\\"); break;
                case '\n': b.append("\\n"); break;
                case '\r': break;
                case '\t': b.append(' '); break;
                default:
                    if (ch < 0x20) b.append(' ');
                    else if (ch == '<') b.append("\\u003c");
                    else b.append(ch);
            }
        }
        return b.append('"').toString();
    }
}
