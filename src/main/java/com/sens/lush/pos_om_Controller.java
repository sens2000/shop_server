package com.sens.lush;

import static com.sens.lush.util.PosConf.*;

import com.sens.lush.util.OmExcel;
import com.sens.lush.util.PosJson;
import java.io.IOException;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.PreparedStatement;
import java.sql.Statement;
import java.sql.Timestamp;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.jdbc.core.RowCallbackHandler;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;
import org.springframework.stereotype.Controller;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.multipart.MultipartFile;

/**
 * 본사 통계 [주문관리] : 사방넷처럼 쇼핑몰 주문서 엑셀을 모아 처리 (sql/add_om.sql).
 * <pre>
 *   1. 제품 등록      om_item       : POS 제품 (st_item) 가져오기 · 웹 등록 · 엑셀 올리기
 *   2. 맵핑           om_map        : 쇼핑몰 상품 (코드 또는 상품명) + 옵션 → 우리 제품 (여러 줄 = 세트)
 *   3. 엑셀 칸 설정   om_mall_col   : 쇼핑몰마다 주문서의 어느 칸이 주문번호 · 상품명 · 수량 … 인지
 *   4. 주문서 올리기  om_order      : 같은 주문 (주문번호 + 상세번호) 은 건너뜀.  맵핑되면 om_order_item 으로 제품별로 나눔
 *   5. 출고 확정      status W → C  (out_dt)
 *   6. 송장 올리기    inv_no · courier  (주문번호로 찾음, 고르면 출고 확정까지)
 *   7. 마감 · 정산    om_close      : 쇼핑몰 · 출고 기간마다 매출 · 수수료 · 지급 금액
 *   8. 반품          status C → R  (마감한 주문이면 재고 반영 자료 R 을 만들고, 다음 마감에서 지급 금액을 뺌)
 *   9. 재고 반영      om_stock_move : 마감한 출고 (O) · 마감 뒤 반품 (R) 을 POS 가 받아 재고에 반영 (/api/om/moves · /api/om/ack)
 *                     본사 현재고 = 매장이 올린 재고 (st_stock) - 아직 POS 에 반영 안 된 쇼핑몰 출고 + 아직 반영 안 된 반품
 *   상태 : M 맵핑 필요, W 출고 대기, C 출고 확정, R 반품, X 취소
 *   매장 (shop_no) 마다 따로.  본사 관리 화면 (/admin/shop) 에서 [쇼핑몰 주문관리] 를 켠 매장만 (pos_shop.om_yn = Y)
 * </pre>
 */
@Controller
public class pos_om_Controller extends pos_stat_Base {

    @Autowired @Qualifier("txSensdb") TransactionTemplate tx;

    /** 주문서 항목 : {fld, 이름, 꼭 정해야 하면 Y} */
    static final String[][] FLDS = {
            {"order_no", "주문번호", "Y"}, {"line_no", "주문상세번호 (상품주문번호)", ""}, {"order_dt", "주문일시", ""},
            {"mall_item_cd", "쇼핑몰 상품코드", ""}, {"item_nm", "상품명", ""}, {"opt_nm", "옵션", ""},
            {"qty", "수량", ""}, {"price", "판매 단가", ""}, {"amt", "판매 금액 (합계)", ""}, {"ship_fee", "배송비", ""},
            {"settle_amt", "정산 금액", ""}, {"buyer_nm", "주문자", ""}, {"buyer_tel", "주문자 연락처", ""},
            {"rcv_nm", "수취인", ""}, {"rcv_tel", "수취인 전화", ""}, {"rcv_hp", "수취인 휴대폰", ""},
            {"zip", "우편번호", ""}, {"addr", "주소", ""}, {"memo", "배송 메모", ""}};
    static final Set<String> FLD_SET = new HashSet<>();
    static { for (String[] f : FLDS) FLD_SET.add(f[0]); }

    /** 제품코드 길이 : 매장 POS (tb_item.item_cd VARCHAR(20)) 에 맞춤.  넘으면 재고 반영이 안 됨 */
    static final int ITEM_LEN = 20;

    static final String ST_NM = "CASE o.status WHEN 'M' THEN '맵핑 필요' WHEN 'W' THEN '출고 대기' WHEN 'C' THEN '출고 확정' WHEN 'R' THEN '반품' " +
            "WHEN 'X' THEN '취소' ELSE o.status END";

    // ================================================================== 화면
    @GetMapping({"/stat/om", "/stat/om/"})
    public String pageOrders(HttpServletRequest req, Model m) { return page(req, m, "om", "주문 처리", "pos/stat/om"); }

    @GetMapping("/stat/om/items")
    public String pageItems(HttpServletRequest req, Model m) { return page(req, m, "om_items", "제품 · 맵핑", "pos/stat/om_items"); }

    @GetMapping("/stat/om/malls")
    public String pageMalls(HttpServletRequest req, Model m) { return page(req, m, "om_malls", "쇼핑몰 · 엑셀 설정", "pos/stat/om_malls"); }

    @GetMapping("/stat/om/close")
    public String pageClose(HttpServletRequest req, Model m) { return page(req, m, "om_close", "마감 · 정산", "pos/stat/om_close"); }

    @GetMapping("/stat/om/stock")
    public String pageStock(HttpServletRequest req, Model m) { return page(req, m, "om_stock", "쇼핑몰 재고 반영", "pos/stat/om_stock"); }

    String page(HttpServletRequest req, Model m, String menu, String title, String view) {
        Who w = who(req);
        String g = gate(w);
        if (g != null) return g;
        if (omShops(jdbc, w.shops).isEmpty()) return "redirect:/stat/";
        model(m, w, req, menu, title);
        return view;
    }

    /** 쇼핑몰 주문관리를 켠 매장 (pos_shop.om_yn = Y).  칸이 아직 없으면 (add_om.sql 전) 빈 목록 */
    static List<String> omShops(org.springframework.jdbc.core.JdbcTemplate jdbc, List<String> shops) {
        if (shops == null || shops.isEmpty()) return new ArrayList<>();
        try {
            List<Object> a = new ArrayList<>();
            return jdbc.queryForList("SELECT shop_no FROM pos_shop WHERE om_yn = 'Y' AND " + inList("shop_no", shops, a) + " ORDER BY shop_no", String.class, a.toArray());
        } catch (Exception e) {
            return new ArrayList<>();
        }
    }

    // ================================================================== 공통
    /** 고른 매장 (매장 아이디는 내 매장).  여러 매장인데 안 골랐으면 Denied */
    String shopOf(Who w, String shop) {
        String s = shop == null ? "" : shop.trim();
        List<String> om = omShops(jdbc, w.shops);
        if (s.isEmpty() && om.size() == 1) return om.get(0);
        if (s.isEmpty()) throw new Denied("매장을 먼저 골라 주세요");
        if (!w.shops.contains(s)) throw new Denied("볼 수 없는 매장입니다");
        if (!om.contains(s)) throw new Denied("쇼핑몰 주문관리를 쓰지 않는 매장입니다. 본사 관리 화면의 매장 설정에서 켜 주세요");
        return s;
    }

    void fail(HttpServletResponse res, Exception e) throws IOException {
        if (e instanceof Denied) { json(res, 403, PosJson.map("ok", 0, "err", e.getMessage())); return; }
        if (e instanceof OmExcel.Bad || e instanceof IllegalArgumentException) { json(res, 200, PosJson.map("ok", 0, "err", e.getMessage())); return; }
        String msg = e instanceof org.springframework.dao.DataAccessException
                ? String.valueOf(((org.springframework.dao.DataAccessException) e).getMostSpecificCause().getMessage()) : String.valueOf(e.getMessage());
        if (msg.contains("doesn't exist") && msg.contains("om_"))
            msg = "주문관리 표가 없습니다. 서버에서 sql/add_om.sql 을 실행해 주세요 (" + msg + ")";
        json(res, 200, PosJson.map("ok", 0, "err", msg));
    }

    static String p(HttpServletRequest req, String k) { String v = req.getParameter(k); return v == null ? "" : v.trim(); }

    static BigDecimal pnum(HttpServletRequest req, String k, BigDecimal d) {
        BigDecimal v = OmExcel.num(p(req, k));
        return v == null ? d : v;
    }

    static BigDecimal won(BigDecimal v) { return v == null ? BigDecimal.ZERO : v.setScale(0, RoundingMode.HALF_UP); }

    static String yn(String v, String d) { return "Y".equals(v) || "N".equals(v) ? v : d; }

    /** 빈칸 여러 개 → 하나, 앞뒤 빈칸 빼기 (맵핑 키 비교용) */
    static String norm(String s) { return s == null ? "" : s.replaceAll("\\s+", " ").trim(); }

    static List<Long> ids(String csv) {
        List<Long> r = new ArrayList<>();
        for (String s : csv.split(",")) { try { if (!s.trim().isEmpty()) r.add(Long.parseLong(s.trim())); } catch (NumberFormatException ignored) { } }
        return r;
    }

    static String qs(int n) { StringBuilder b = new StringBuilder(); for (int i = 0; i < n; i++) b.append(i == 0 ? "?" : ",?"); return b.toString(); }

    /** 주문일시 글자 → 시각 (못 읽으면 null) */
    static final Pattern DT = Pattern.compile("(\\d{4})[-./년 ]?\\s*(\\d{1,2})[-./월 ]?\\s*(\\d{1,2})일?(?:[ T]*(\\d{1,2})[:시]?(\\d{2})?[:분]?(\\d{2})?)?");
    static Timestamp parseDt(String s) {
        if (s == null || s.trim().isEmpty()) return null;
        String t = s.trim();
        boolean pm = t.contains("오후") || t.toUpperCase().contains("PM");
        t = t.replace("오전", " ").replace("오후", " ").replaceAll("(?i)\\b[AP]M\\b", " ").replaceAll("\\s+", " ").trim();
        if (t.matches("\\d{14}")) t = t.substring(0, 4) + "-" + t.substring(4, 6) + "-" + t.substring(6, 8) + " " + t.substring(8, 10) + ":" + t.substring(10, 12) + ":" + t.substring(12);
        else if (t.matches("\\d{12}")) t = t.substring(0, 4) + "-" + t.substring(4, 6) + "-" + t.substring(6, 8) + " " + t.substring(8, 10) + ":" + t.substring(10, 12);
        else if (t.matches("\\d{8}")) t = t.substring(0, 4) + "-" + t.substring(4, 6) + "-" + t.substring(6, 8);
        Matcher m = DT.matcher(t);
        if (!m.find()) return null;
        try {
            int h = m.group(4) == null ? 0 : Integer.parseInt(m.group(4)), mi = m.group(5) == null ? 0 : Integer.parseInt(m.group(5)),
                    se = m.group(6) == null ? 0 : Integer.parseInt(m.group(6));
            if (pm && h < 12) h += 12;
            return Timestamp.valueOf(LocalDateTime.of(Integer.parseInt(m.group(1)), Integer.parseInt(m.group(2)), Integer.parseInt(m.group(3)), h, mi, se));
        } catch (Exception e) {
            return null;
        }
    }

    static String at(List<String> row, int i) { return i < 0 || row == null || i >= row.size() ? "" : nz(row.get(i)).trim(); }

    /** 칸 정하기 : 제목 글이 제목 줄에 있으면 그 칸, 없으면 칸 글자 */
    static int resolve(List<String> head, String col, String hdr) {
        if (hdr != null && !hdr.trim().isEmpty() && head != null) {
            String h = norm(hdr);
            for (int i = 0; i < head.size(); i++) if (norm(head.get(i)).equals(h)) return i;
        }
        return OmExcel.colIndex(col);
    }

    byte[] bytes(MultipartFile f) throws IOException {
        if (f == null || f.isEmpty()) throw new IllegalArgumentException("파일을 골라 주세요");
        if (f.getSize() > 30L * 1024 * 1024) throw new IllegalArgumentException("파일이 너무 큽니다 (30MB 까지)");
        return f.getBytes();
    }

    // ================================================================== 쇼핑몰 · 엑셀 칸 설정
    static final class Mall {
        String cd, nm, settleSrc, settleShip, shipPay, shipOnce, pw;
        BigDecimal fee, shipRate;
        int headRow, sheet;
        final Map<String, String[]> cols = new LinkedHashMap<>();   // fld → {col, hdr}
    }

    Map<String, Mall> malls(String shop) {
        Map<String, Mall> r = new LinkedHashMap<>();
        jdbc.query("SELECT mall_cd, mall_nm, fee_rate, ship_rate, ship_pay, settle_src, settle_ship, ship_once, head_row, sheet_no, xls_pw " +
                "FROM om_mall WHERE shop_no = ? ORDER BY use_yn DESC, mall_nm", (RowCallbackHandler) rs -> {
                    Mall m = new Mall();
                    m.cd = rs.getString(1); m.nm = rs.getString(2); m.fee = rs.getBigDecimal(3); m.shipRate = rs.getBigDecimal(4);
                    m.shipPay = rs.getString(5); m.settleSrc = rs.getString(6); m.settleShip = rs.getString(7); m.shipOnce = rs.getString(8);
                    m.headRow = rs.getInt(9); m.sheet = rs.getInt(10); m.pw = rs.getString(11);
                    r.put(m.cd, m);
                }, shop);
        jdbc.query("SELECT mall_cd, fld, col, hdr FROM om_mall_col WHERE shop_no = ?", (RowCallbackHandler) rs -> {
            Mall m = r.get(rs.getString(1));
            if (m != null) m.cols.put(rs.getString(2), new String[]{nz(rs.getString(3)), nz(rs.getString(4))});
        }, shop);
        return r;
    }

    @GetMapping("/stat/om/malls.json")
    public void mallsJson(HttpServletRequest req, HttpServletResponse res) throws IOException {
        Who w = api(req, res, false);
        if (w == null) return;
        try {
            String shop = shopOf(w, p(req, "shop"));
            List<Map<String, Object>> list = jdbc.queryForList("SELECT mall_cd, mall_nm, fee_rate, ship_rate, ship_pay, settle_src, settle_ship, ship_once, " +
                    "head_row, sheet_no, IF(IFNULL(xls_pw, '') = '', 0, 1) AS has_pw, use_yn, memo FROM om_mall WHERE shop_no = ? ORDER BY use_yn DESC, mall_nm", shop);
            Map<String, Map<String, Object>> cols = new HashMap<>();
            jdbc.query("SELECT mall_cd, fld, col, hdr FROM om_mall_col WHERE shop_no = ?", (RowCallbackHandler) rs ->
                    cols.computeIfAbsent(rs.getString(1), k -> new LinkedHashMap<>()).put(rs.getString(2), PosJson.map("col", nz(rs.getString(3)), "hdr", nz(rs.getString(4)))), shop);
            for (Map<String, Object> m : list) m.put("cols", cols.getOrDefault(String.valueOf(m.get("mall_cd")), new LinkedHashMap<>()));
            List<Map<String, Object>> flds = new ArrayList<>();
            for (String[] f : FLDS) flds.add(PosJson.map("fld", f[0], "nm", f[1], "req", f[2]));
            json(res, 200, PosJson.map("ok", 1, "malls", list, "flds", flds));
        } catch (Exception e) { fail(res, e); }
    }

    @PostMapping("/stat/om/mall_save")
    public void mallSave(HttpServletRequest req, HttpServletResponse res) throws IOException {
        Who w = api(req, res, true);
        if (w == null) return;
        try {
            String shop = shopOf(w, p(req, "shop"));
            String cd = p(req, "mall_cd").toUpperCase(), nm = p(req, "mall_nm");
            if (nm.isEmpty()) throw new IllegalArgumentException("쇼핑몰 이름을 넣어 주세요");
            boolean isNew = "Y".equals(p(req, "new"));
            if (cd.isEmpty() && isNew) {
                for (int i = 1; i < 1000 && cd.isEmpty(); i++) {
                    String c = String.format("M%03d", i);
                    Integer n = jdbc.queryForObject("SELECT COUNT(*) FROM om_mall WHERE shop_no = ? AND mall_cd = ?", Integer.class, shop, c);
                    if (n == null || n == 0) cd = c;
                }
            }
            if (!cd.matches("[A-Z0-9_]{1,20}")) throw new IllegalArgumentException("쇼핑몰 코드는 영문 · 숫자 20자까지 넣어 주세요");
            Integer has = jdbc.queryForObject("SELECT COUNT(*) FROM om_mall WHERE shop_no = ? AND mall_cd = ?", Integer.class, shop, cd);
            if (isNew && has != null && has > 0) throw new IllegalArgumentException("이미 있는 쇼핑몰 코드입니다 : " + cd);
            // 엑셀 칸 : {"order_no":{"col":"A","hdr":"주문번호"}, …}
            Map<String, Object> cols = p(req, "cols").isEmpty() ? new HashMap<>() : PosJson.obj(p(req, "cols"));
            boolean hasOrder = false, hasItem = false;
            for (Map.Entry<String, Object> e : cols.entrySet()) {
                if (!(e.getValue() instanceof Map)) continue;
                @SuppressWarnings("unchecked") Map<String, Object> c = (Map<String, Object>) e.getValue();
                boolean set = !s(c, "col").isEmpty() || !s(c, "hdr").isEmpty();
                if (set && "order_no".equals(e.getKey())) hasOrder = true;
                if (set && ("item_nm".equals(e.getKey()) || "mall_item_cd".equals(e.getKey()))) hasItem = true;
            }
            if (!cols.isEmpty() && (!hasOrder || !hasItem)) throw new IllegalArgumentException("엑셀 칸에서 주문번호와, 상품명 또는 쇼핑몰 상품코드는 꼭 정해 주세요");
            String pw = p(req, "xls_pw");
            boolean keepPw = "Y".equals(p(req, "keep_pw"));
            String fcd = cd;
            tx.execute(st -> {
                jdbc.update("INSERT INTO om_mall (shop_no, mall_cd, mall_nm, fee_rate, ship_rate, ship_pay, settle_src, settle_ship, ship_once, head_row, sheet_no, " +
                                "xls_pw, use_yn, memo, reg_dt) VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?,NOW()) ON DUPLICATE KEY UPDATE mall_nm = VALUES(mall_nm), " +
                                "fee_rate = VALUES(fee_rate), ship_rate = VALUES(ship_rate), ship_pay = VALUES(ship_pay), settle_src = VALUES(settle_src), " +
                                "settle_ship = VALUES(settle_ship), ship_once = VALUES(ship_once), head_row = VALUES(head_row), sheet_no = VALUES(sheet_no), " +
                                "xls_pw = " + (keepPw ? "xls_pw" : "VALUES(xls_pw)") + ", use_yn = VALUES(use_yn), memo = VALUES(memo), upd_dt = NOW()",
                        shop, fcd, cut(nm, 50), pnum(req, "fee_rate", BigDecimal.ZERO), pnum(req, "ship_rate", BigDecimal.ZERO),
                        yn(p(req, "ship_pay"), "Y"), "E".equals(p(req, "settle_src")) ? "E" : "R", yn(p(req, "settle_ship"), "N"), yn(p(req, "ship_once"), "Y"),
                        Math.max(1, num(p(req, "head_row"), 1)), Math.max(1, num(p(req, "sheet_no"), 1)), pw.isEmpty() ? null : cut(pw, 50),
                        yn(p(req, "use_yn"), "Y"), cut(p(req, "memo"), 200));
                if (!cols.isEmpty()) {
                    jdbc.update("DELETE FROM om_mall_col WHERE shop_no = ? AND mall_cd = ?", shop, fcd);
                    for (Map.Entry<String, Object> e : cols.entrySet()) {
                        if (!FLD_SET.contains(e.getKey()) || !(e.getValue() instanceof Map)) continue;
                        @SuppressWarnings("unchecked") Map<String, Object> c = (Map<String, Object>) e.getValue();
                        String col = s(c, "col").toUpperCase(), hdr = s(c, "hdr");
                        if (col.isEmpty() && hdr.isEmpty()) continue;
                        jdbc.update("INSERT INTO om_mall_col (shop_no, mall_cd, fld, col, hdr) VALUES (?,?,?,?,?)", shop, fcd, e.getKey(),
                                OmExcel.colIndex(col) < 0 ? null : col, hdr.isEmpty() ? null : cut(hdr, 100));
                    }
                }
                return null;
            });
            logAct(w.id, "om_mall", shop + " " + cd + " " + nm, req);
            json(res, 200, PosJson.map("ok", 1, "mall_cd", cd));
        } catch (Exception e) { fail(res, e); }
    }

    @PostMapping("/stat/om/mall_del")
    public void mallDel(HttpServletRequest req, HttpServletResponse res) throws IOException {
        Who w = api(req, res, true);
        if (w == null) return;
        try {
            String shop = shopOf(w, p(req, "shop")), cd = p(req, "mall_cd");
            Integer n = jdbc.queryForObject("SELECT COUNT(*) FROM om_order WHERE shop_no = ? AND mall_cd = ?", Integer.class, shop, cd);
            if (n != null && n > 0) throw new IllegalArgumentException("주문이 " + n + "건 있는 쇼핑몰은 지울 수 없습니다. [사용 안 함] 으로 바꿔 주세요");
            tx.execute(st -> {
                jdbc.update("DELETE FROM om_mall_col WHERE shop_no = ? AND mall_cd = ?", shop, cd);
                jdbc.update("DELETE FROM om_mall WHERE shop_no = ? AND mall_cd = ?", shop, cd);
                return null;
            });
            logAct(w.id, "om_mall_del", shop + " " + cd, req);
            json(res, 200, PosJson.map("ok", 1));
        } catch (Exception e) { fail(res, e); }
    }

    /** 칸 설정용 : 올린 주문서 앞쪽 줄 (제목 줄 + 5줄) 과 칸 글자 */
    @PostMapping("/stat/om/sample")
    public void sample(@RequestParam(value = "file", required = false) MultipartFile file, HttpServletRequest req, HttpServletResponse res) throws IOException {
        Who w = api(req, res, true);
        if (w == null) return;
        try {
            String shop = shopOf(w, p(req, "shop"));
            String pw = p(req, "xls_pw");
            if (pw.isEmpty() && !p(req, "mall_cd").isEmpty()) {
                List<String> l = jdbc.queryForList("SELECT xls_pw FROM om_mall WHERE shop_no = ? AND mall_cd = ?", String.class, shop, p(req, "mall_cd"));
                if (!l.isEmpty() && l.get(0) != null) pw = l.get(0);
            }
            List<List<String>> rows = OmExcel.read(bytes(file), pw, Math.max(1, num(p(req, "sheet_no"), 1)));
            int head = Math.max(1, num(p(req, "head_row"), 1));
            List<List<String>> show = new ArrayList<>();
            for (int i = 0; i < rows.size() && i < head + 5; i++) show.add(rows.get(i));
            int nc = 0;
            for (List<String> r : show) nc = Math.max(nc, r.size());
            List<String> letters = new ArrayList<>();
            for (int i = 0; i < nc; i++) letters.add(OmExcel.colName(i));
            json(res, 200, PosJson.map("ok", 1, "rows", show, "letters", letters, "total", rows.size()));
        } catch (Exception e) { fail(res, e); }
    }

    // ================================================================== 제품
    @GetMapping("/stat/om/items.json")
    public void itemsJson(HttpServletRequest req, HttpServletResponse res) throws IOException {
        Who w = api(req, res, false);
        if (w == null) return;
        try {
            String shop = shopOf(w, p(req, "shop")), q = p(req, "q");
            int lim = "Y".equals(p(req, "pick")) ? 50 : 3000;
            List<Object> a = new ArrayList<>(Collections.singletonList(shop));
            String wq = "";
            if (!q.isEmpty()) {
                wq = " AND (i.item_cd LIKE ? OR i.item_nm LIKE ? OR IFNULL(i.brand_nm, '') LIKE ? OR IFNULL(i.opt_nm, '') LIKE ? OR IFNULL(i.barcode, '') LIKE ?)";
                for (int k = 0; k < 5; k++) a.add("%" + q + "%");
            }
            if ("Y".equals(p(req, "pick"))) wq += " AND i.use_yn = 'Y'";
            if (!p(req, "brand").isEmpty()) { wq += " AND IFNULL(i.brand_nm, '') = ?"; a.add(p(req, "brand")); }
            List<Map<String, Object>> rows = jdbc.queryForList("SELECT i.item_cd, IFNULL(i.brand_nm, '') AS brand_nm, i.item_nm, IFNULL(i.opt_nm, '') AS opt_nm, IFNULL(i.barcode, '') AS barcode, i.price, i.cost, " +
                    "i.src, i.use_yn, (SELECT COUNT(*) FROM om_map m WHERE m.shop_no = i.shop_no AND m.item_cd = i.item_cd) AS map_cnt " +
                    "FROM om_item i WHERE i.shop_no = ?" + wq + " ORDER BY i.item_nm, i.item_cd LIMIT " + lim, a.toArray());
            Integer tot = jdbc.queryForObject("SELECT COUNT(*) FROM om_item WHERE shop_no = ?", Integer.class, shop);
            List<String> brands = jdbc.queryForList("SELECT DISTINCT brand_nm FROM om_item WHERE shop_no = ? AND IFNULL(brand_nm, '') <> '' ORDER BY brand_nm", String.class, shop);
            json(res, 200, PosJson.map("ok", 1, "rows", rows, "total", tot, "limit", lim, "brands", brands));
        } catch (Exception e) { fail(res, e); }
    }

    @PostMapping("/stat/om/item_save")
    public void itemSave(HttpServletRequest req, HttpServletResponse res) throws IOException {
        Who w = api(req, res, true);
        if (w == null) return;
        try {
            String shop = shopOf(w, p(req, "shop")), cd = p(req, "item_cd"), nm = p(req, "item_nm");
            if (cd.isEmpty() || cd.length() > ITEM_LEN) throw new IllegalArgumentException("제품코드는 " + ITEM_LEN + "자까지 넣을 수 있습니다 (매장 POS 제품코드 길이)");
            if (nm.isEmpty()) throw new IllegalArgumentException("제품명을 넣어 주세요");
            boolean isNew = "Y".equals(p(req, "new"));
            Integer has = jdbc.queryForObject("SELECT COUNT(*) FROM om_item WHERE shop_no = ? AND item_cd = ?", Integer.class, shop, cd);
            if (isNew && has != null && has > 0) throw new IllegalArgumentException("이미 있는 제품코드입니다 : " + cd);
            saveItem(shop, cd, nm, p(req, "brand_nm"), p(req, "opt_nm"), p(req, "barcode"), pnum(req, "price", BigDecimal.ZERO), pnum(req, "cost", BigDecimal.ZERO),
                    yn(p(req, "use_yn"), "Y"), "W");
            json(res, 200, PosJson.map("ok", 1));
        } catch (Exception e) { fail(res, e); }
    }

    void saveItem(String shop, String cd, String nm, String brand, String opt, String bar, BigDecimal price, BigDecimal cost, String use, String src) {
        jdbc.update("INSERT INTO om_item (shop_no, item_cd, item_nm, brand_nm, opt_nm, barcode, price, cost, src, use_yn, reg_dt) VALUES (?,?,?,?,?,?,?,?,?,?,NOW()) " +
                        "ON DUPLICATE KEY UPDATE item_nm = VALUES(item_nm), brand_nm = VALUES(brand_nm), opt_nm = VALUES(opt_nm), barcode = VALUES(barcode), " +
                        "price = VALUES(price), cost = VALUES(cost), use_yn = VALUES(use_yn), upd_dt = NOW()",
                shop, cut(cd, 30), cut(nm, 100), brand == null || brand.trim().isEmpty() ? null : cut(brand.trim(), 50),
                opt == null || opt.isEmpty() ? null : cut(opt, 100), bar == null || bar.isEmpty() ? null : cut(bar, 40), won(price), won(cost), src, use);
    }

    @PostMapping("/stat/om/item_del")
    public void itemDel(HttpServletRequest req, HttpServletResponse res) throws IOException {
        Who w = api(req, res, true);
        if (w == null) return;
        try {
            String shop = shopOf(w, p(req, "shop")), cd = p(req, "item_cd");
            Integer n = jdbc.queryForObject("SELECT COUNT(*) FROM om_map WHERE shop_no = ? AND item_cd = ?", Integer.class, shop, cd);
            if (n != null && n > 0) throw new IllegalArgumentException("맵핑 " + n + "건에 쓰인 제품입니다. 맵핑을 먼저 지우거나 [사용 안 함] 으로 바꿔 주세요");
            jdbc.update("DELETE FROM om_item WHERE shop_no = ? AND item_cd = ?", shop, cd);
            json(res, 200, PosJson.map("ok", 1));
        } catch (Exception e) { fail(res, e); }
    }

    /** POS 제품 (st_item, 시술 · 회원권 빼고) 가져오기.  웹에서 등록한 제품은 덮어쓰지 않음 */
    @PostMapping("/stat/om/item_import_pos")
    public void itemImportPos(HttpServletRequest req, HttpServletResponse res) throws IOException {
        Who w = api(req, res, true);
        if (w == null) return;
        try {
            String shop = shopOf(w, p(req, "shop"));
            boolean onlyNew = "Y".equals(p(req, "only_new"));
            Integer before = jdbc.queryForObject("SELECT COUNT(*) FROM om_item WHERE shop_no = ?", Integer.class, shop);
            int n = jdbc.update("INSERT INTO om_item (shop_no, item_cd, item_nm, price, cost, src, use_yn, reg_dt) " +
                    "SELECT s.shop_no, s.item_cd, LEFT(IFNULL(s.item_nm, s.item_cd), 100), IFNULL(s.price, 0), IFNULL(s.cost, 0), 'P', " +
                    "IF(IFNULL(s.sale_yn, 'Y') = 'N', 'N', 'Y'), NOW() FROM st_item s WHERE s.shop_no = ? AND IFNULL(s.item_kind, '') NOT IN ('S', 'O', 'M') " +
                    (onlyNew ? "ON DUPLICATE KEY UPDATE item_cd = om_item.item_cd"
                            : "ON DUPLICATE KEY UPDATE item_nm = IF(om_item.src = 'P', VALUES(item_nm), om_item.item_nm), " +
                              "price = IF(om_item.src = 'P', VALUES(price), om_item.price), cost = IF(om_item.src = 'P', VALUES(cost), om_item.cost), " +
                              "upd_dt = IF(om_item.src = 'P', NOW(), om_item.upd_dt)"), shop);
            Integer after = jdbc.queryForObject("SELECT COUNT(*) FROM om_item WHERE shop_no = ?", Integer.class, shop);
            int added = (after == null ? 0 : after) - (before == null ? 0 : before);
            posBrands(shop, onlyNew);
            logAct(w.id, "om_item_pos", shop + " +" + added, req);
            json(res, 200, PosJson.map("ok", 1, "added", added, "touched", n));
        } catch (Exception e) { fail(res, e); }
    }

    /**
     * POS 에서 가져온 제품 (src P) 의 브랜드 이름 : st_item.brand_cd → 매장 POS 가 올린 tb_brand (sync_row) 의 brand_nm, 없으면 브랜드 코드.
     *   onlyNew 면 브랜드가 빈 제품만
     */
    void posBrands(String shop, boolean onlyNew) {
        Map<String, String> bn = new HashMap<>();
        try {
            jdbc.query("SELECT JSON_UNQUOTE(JSON_EXTRACT(data, '$.brand_cd')), JSON_UNQUOTE(JSON_EXTRACT(data, '$.brand_nm')) FROM sync_row " +
                    "WHERE tbl = 'tb_brand' AND del_yn = 'N' AND shop_no = ?", (RowCallbackHandler) rs -> {
                        String c = rs.getString(1), n = rs.getString(2);
                        if (c != null && n != null && !n.isEmpty() && !"null".equals(n)) bn.put(c, n);
                    }, shop);
        } catch (Exception ignored) { }
        List<Object[]> b = new ArrayList<>();
        jdbc.query("SELECT o.item_cd, s.brand_cd FROM om_item o JOIN st_item s ON s.shop_no = o.shop_no AND s.item_cd = o.item_cd " +
                "WHERE o.shop_no = ? AND o.src = 'P' AND IFNULL(s.brand_cd, '') <> ''" + (onlyNew ? " AND IFNULL(o.brand_nm, '') = ''" : ""), (RowCallbackHandler) rs ->
                b.add(new Object[]{cut(bn.getOrDefault(rs.getString(2), rs.getString(2)), 50), shop, rs.getString(1)}), shop);
        if (!b.isEmpty()) jdbc.batchUpdate("UPDATE om_item SET brand_nm = ? WHERE shop_no = ? AND item_cd = ?", b);
    }

    /** 제품 엑셀 : A 제품코드, B 제품명, C 옵션, D 바코드, E 판매가, F 원가, G 브랜드 (첫 줄은 제목) */
    @PostMapping("/stat/om/item_upload")
    public void itemUpload(@RequestParam(value = "file", required = false) MultipartFile file, HttpServletRequest req, HttpServletResponse res) throws IOException {
        Who w = api(req, res, true);
        if (w == null) return;
        try {
            String shop = shopOf(w, p(req, "shop"));
            List<List<String>> rows = OmExcel.read(bytes(file), null, 1);
            int[] cnt = {0, 0};
            List<String> errs = new ArrayList<>();
            tx.execute(st -> {
                for (int r = 1; r < rows.size(); r++) {
                    List<String> l = rows.get(r);
                    String cd = at(l, 0), nm = at(l, 1);
                    if (cd.isEmpty() && nm.isEmpty()) continue;
                    if (cd.isEmpty() || nm.isEmpty()) { cnt[1]++; if (errs.size() < 20) errs.add((r + 1) + "줄 : 제품코드 · 제품명 확인"); continue; }
                    if (cd.length() > ITEM_LEN) { cnt[1]++; if (errs.size() < 20) errs.add((r + 1) + "줄 : 제품코드가 " + ITEM_LEN + "자보다 김 (" + cd + ")"); continue; }
                    BigDecimal pr = OmExcel.num(at(l, 4)), co = OmExcel.num(at(l, 5));
                    saveItem(shop, cd, nm, at(l, 6), at(l, 2), at(l, 3), pr, co, "Y", "W");
                    cnt[0]++;
                }
                return null;
            });
            logAct(w.id, "om_item_xls", shop + " " + cnt[0], req);
            json(res, 200, PosJson.map("ok", 1, "saved", cnt[0], "bad", cnt[1], "errs", errs));
        } catch (Exception e) { fail(res, e); }
    }

    // ================================================================== 맵핑
    @GetMapping("/stat/om/maps.json")
    public void mapsJson(HttpServletRequest req, HttpServletResponse res) throws IOException {
        Who w = api(req, res, false);
        if (w == null) return;
        try {
            String shop = shopOf(w, p(req, "shop")), q = p(req, "q"), mall = p(req, "mall");
            List<Object> a = new ArrayList<>(Collections.singletonList(shop));
            String wq = "";
            if (!mall.isEmpty()) { wq += " AND m.mall_cd = ?"; a.add("*".equals(mall) ? "" : mall); }
            if (!q.isEmpty()) {
                wq += " AND (m.map_key LIKE ? OR m.map_opt LIKE ? OR m.item_cd LIKE ? OR IFNULL(i.item_nm, '') LIKE ?)";
                for (int k = 0; k < 4; k++) a.add("%" + q + "%");
            }
            List<Map<String, Object>> rows = jdbc.queryForList("SELECT m.mall_cd, IFNULL(ml.mall_nm, '') AS mall_nm, m.map_key, m.map_opt, m.item_cd, " +
                    "IFNULL(i.item_nm, '(없는 제품)') AS item_nm, IFNULL(i.brand_nm, '') AS brand_nm, IFNULL(i.opt_nm, '') AS opt_nm, m.qty FROM om_map m " +
                    "LEFT JOIN om_item i ON i.shop_no = m.shop_no AND i.item_cd = m.item_cd " +
                    "LEFT JOIN om_mall ml ON ml.shop_no = m.shop_no AND ml.mall_cd = m.mall_cd " +
                    "WHERE m.shop_no = ?" + wq + " ORDER BY m.map_key, m.map_opt, m.mall_cd, m.item_cd LIMIT 5000", a.toArray());
            json(res, 200, PosJson.map("ok", 1, "rows", rows));
        } catch (Exception e) { fail(res, e); }
    }

    /** 맵핑이 안 된 주문의 쇼핑몰 상품 (같은 키 · 옵션끼리 묶음) */
    @GetMapping("/stat/om/unmapped.json")
    public void unmappedJson(HttpServletRequest req, HttpServletResponse res) throws IOException {
        Who w = api(req, res, false);
        if (w == null) return;
        try {
            String shop = shopOf(w, p(req, "shop"));
            List<Map<String, Object>> rows = jdbc.queryForList("SELECT o.mall_cd, IFNULL(ml.mall_nm, o.mall_cd) AS mall_nm, o.map_key, o.map_opt, " +
                    "MAX(IFNULL(o.mall_item_cd, '')) AS mall_item_cd, MAX(IFNULL(o.item_nm, '')) AS item_nm, MAX(IFNULL(o.opt_nm, '')) AS opt_nm, " +
                    "COUNT(*) AS cnt, SUM(o.qty) AS qty FROM om_order o LEFT JOIN om_mall ml ON ml.shop_no = o.shop_no AND ml.mall_cd = o.mall_cd " +
                    "WHERE o.shop_no = ? AND o.status = 'M' GROUP BY o.mall_cd, ml.mall_nm, o.map_key, o.map_opt ORDER BY cnt DESC LIMIT 1000", shop);
            json(res, 200, PosJson.map("ok", 1, "rows", rows));
        } catch (Exception e) { fail(res, e); }
    }

    /** 맵핑 저장 : mall_cd ('' = 공통), map_key, map_opt, items = [{"cd":"A001","qty":1}, …]  (old_* 가 있으면 고치기) */
    @PostMapping("/stat/om/map_save")
    public void mapSave(HttpServletRequest req, HttpServletResponse res) throws IOException {
        Who w = api(req, res, true);
        if (w == null) return;
        try {
            String shop = shopOf(w, p(req, "shop"));
            String mall = p(req, "mall_cd"), key = cut(norm(p(req, "map_key")), 150), opt = cut(norm(p(req, "map_opt")), 150);
            if (key.isEmpty()) throw new IllegalArgumentException("쇼핑몰 상품코드 또는 상품명을 넣어 주세요");
            Object parsed = PosJson.parse(p(req, "items").isEmpty() ? "[]" : p(req, "items"));
            List<Object[]> items = new ArrayList<>();
            if (parsed instanceof List) for (Object o : (List<?>) parsed) {
                if (!(o instanceof Map)) continue;
                @SuppressWarnings("unchecked") Map<String, Object> m = (Map<String, Object>) o;
                String cd = s(m, "cd");
                BigDecimal q = d(m, "qty");
                if (cd.isEmpty()) continue;
                if (q == null || q.signum() <= 0) q = BigDecimal.ONE;
                items.add(new Object[]{cd, q});
            }
            if (items.isEmpty()) throw new IllegalArgumentException("우리 제품을 하나 이상 골라 주세요");
            for (Object[] it : items) {
                Integer n = jdbc.queryForObject("SELECT COUNT(*) FROM om_item WHERE shop_no = ? AND item_cd = ?", Integer.class, shop, it[0]);
                if (n == null || n == 0) throw new IllegalArgumentException("등록되지 않은 제품코드입니다 : " + it[0]);
            }
            String oMall = p(req, "old_mall_cd"), oKey = norm(p(req, "old_map_key")), oOpt = norm(p(req, "old_map_opt"));
            int[] left = {0};
            tx.execute(st -> {
                if (!oKey.isEmpty()) jdbc.update("DELETE FROM om_map WHERE shop_no = ? AND mall_cd = ? AND map_key = ? AND map_opt = ?", shop, oMall, oKey, oOpt);
                jdbc.update("DELETE FROM om_map WHERE shop_no = ? AND mall_cd = ? AND map_key = ? AND map_opt = ?", shop, mall, key, opt);
                for (Object[] it : items)
                    jdbc.update("INSERT INTO om_map (shop_no, mall_cd, map_key, map_opt, item_cd, qty, reg_dt) VALUES (?,?,?,?,?,?,NOW()) " +
                            "ON DUPLICATE KEY UPDATE qty = qty + VALUES(qty)", shop, mall, key, opt, it[0], it[1]);
                return null;
            });
            int done = remap(shop, " AND o.map_key = ?", key);
            left[0] = countM(shop);
            logAct(w.id, "om_map", shop + " " + mall + " " + key + " / " + opt, req);
            json(res, 200, PosJson.map("ok", 1, "mapped", done, "left", left[0]));
        } catch (Exception e) { fail(res, e); }
    }

    @PostMapping("/stat/om/map_del")
    public void mapDel(HttpServletRequest req, HttpServletResponse res) throws IOException {
        Who w = api(req, res, true);
        if (w == null) return;
        try {
            String shop = shopOf(w, p(req, "shop"));
            int n = jdbc.update("DELETE FROM om_map WHERE shop_no = ? AND mall_cd = ? AND map_key = ? AND map_opt = ?",
                    shop, p(req, "mall_cd"), norm(p(req, "map_key")), norm(p(req, "map_opt")));
            json(res, 200, PosJson.map("ok", 1, "count", n));
        } catch (Exception e) { fail(res, e); }
    }

    /** 맵핑 엑셀 : A 쇼핑몰코드 (빈칸 = 공통), B 쇼핑몰 상품코드 또는 상품명, C 옵션, D 우리 제품코드, E 수량 (첫 줄은 제목) */
    @PostMapping("/stat/om/map_upload")
    public void mapUpload(@RequestParam(value = "file", required = false) MultipartFile file, HttpServletRequest req, HttpServletResponse res) throws IOException {
        Who w = api(req, res, true);
        if (w == null) return;
        try {
            String shop = shopOf(w, p(req, "shop"));
            List<List<String>> rows = OmExcel.read(bytes(file), null, 1);
            Set<String> items = new HashSet<>(jdbc.queryForList("SELECT item_cd FROM om_item WHERE shop_no = ?", String.class, shop));
            Set<String> mallSet = new HashSet<>(jdbc.queryForList("SELECT mall_cd FROM om_mall WHERE shop_no = ?", String.class, shop));
            Map<String, List<Object[]>> groups = new LinkedHashMap<>();
            List<String> errs = new ArrayList<>();
            int bad = 0;
            for (int r = 1; r < rows.size(); r++) {
                List<String> l = rows.get(r);
                String mall = at(l, 0).toUpperCase(), key = cut(norm(at(l, 1)), 150), opt = cut(norm(at(l, 2)), 150), cd = at(l, 3);
                if (key.isEmpty() && cd.isEmpty()) continue;
                String why = key.isEmpty() ? "쇼핑몰 상품 없음" : cd.isEmpty() ? "제품코드 없음" : !items.contains(cd) ? "등록 안 된 제품코드 " + cd
                        : !mall.isEmpty() && !mallSet.contains(mall) ? "없는 쇼핑몰코드 " + mall : null;
                if (why != null) { bad++; if (errs.size() < 30) errs.add((r + 1) + "줄 : " + why); continue; }
                BigDecimal q = OmExcel.num(at(l, 4));
                if (q == null || q.signum() <= 0) q = BigDecimal.ONE;
                groups.computeIfAbsent(mall + "\u0001" + key + "\u0001" + opt, k -> new ArrayList<>()).add(new Object[]{cd, q});
            }
            tx.execute(st -> {
                for (Map.Entry<String, List<Object[]>> g : groups.entrySet()) {
                    String[] k = g.getKey().split("\u0001", -1);
                    jdbc.update("DELETE FROM om_map WHERE shop_no = ? AND mall_cd = ? AND map_key = ? AND map_opt = ?", shop, k[0], k[1], k[2]);
                    for (Object[] it : g.getValue())
                        jdbc.update("INSERT INTO om_map (shop_no, mall_cd, map_key, map_opt, item_cd, qty, reg_dt) VALUES (?,?,?,?,?,?,NOW()) " +
                                "ON DUPLICATE KEY UPDATE qty = qty + VALUES(qty)", shop, k[0], k[1], k[2], it[0], it[1]);
                }
                return null;
            });
            int done = remap(shop, "");
            logAct(w.id, "om_map_xls", shop + " " + groups.size(), req);
            json(res, 200, PosJson.map("ok", 1, "saved", groups.size(), "bad", bad, "errs", errs, "mapped", done, "left", countM(shop)));
        } catch (Exception e) { fail(res, e); }
    }

    int countM(String shop) {
        Integer n = jdbc.queryForObject("SELECT COUNT(*) FROM om_order WHERE shop_no = ? AND status = 'M'", Integer.class, shop);
        return n == null ? 0 : n;
    }

    /**
     * 맵핑 필요 (M) 주문을 맵핑해서 제품별로 나눔 → 출고 대기 (W).  맵핑된 주문 수.
     *   찾는 순서 : 그 쇼핑몰 + 키 + 옵션 → 공통 + 키 + 옵션 → 그 쇼핑몰 + 키 (옵션 상관없이) → 공통 + 키 → 쇼핑몰 상품코드가 우리 제품코드 · 바코드와 같으면 1개
     */
    int remap(String shop, String extra, Object... args) {
        Map<String, List<Object[]>> maps = new HashMap<>();
        jdbc.query("SELECT mall_cd, map_key, map_opt, item_cd, qty FROM om_map WHERE shop_no = ?", (RowCallbackHandler) rs ->
                maps.computeIfAbsent(rs.getString(1) + "\u0001" + rs.getString(2) + "\u0001" + rs.getString(3), k -> new ArrayList<>())
                        .add(new Object[]{rs.getString(4), rs.getBigDecimal(5)}), shop);
        Map<String, String> direct = new HashMap<>();
        jdbc.query("SELECT item_cd, IFNULL(barcode, '') FROM om_item WHERE shop_no = ? AND use_yn = 'Y'", (RowCallbackHandler) rs -> {
            direct.put(rs.getString(1), rs.getString(1));
            if (!rs.getString(2).isEmpty()) direct.putIfAbsent(rs.getString(2), rs.getString(1));
        }, shop);
        List<Object> a = new ArrayList<>(Collections.singletonList(shop));
        a.addAll(Arrays.asList(args));
        List<Object[]> todo = new ArrayList<>();
        jdbc.query("SELECT o.ord_id, o.mall_cd, o.map_key, o.map_opt, IFNULL(o.mall_item_cd, ''), o.qty FROM om_order o WHERE o.shop_no = ? AND o.status = 'M'" + extra,
                (RowCallbackHandler) rs -> todo.add(new Object[]{rs.getLong(1), rs.getString(2), rs.getString(3), rs.getString(4), rs.getString(5), rs.getBigDecimal(6)}),
                a.toArray());
        int[] done = {0};
        tx.execute(st -> {
            for (Object[] o : todo) {
                String mall = (String) o[1], key = (String) o[2], opt = (String) o[3], mic = (String) o[4];
                List<Object[]> hit = maps.get(mall + "\u0001" + key + "\u0001" + opt);
                if (hit == null) hit = maps.get("\u0001" + key + "\u0001" + opt);
                if (hit == null) hit = maps.get(mall + "\u0001" + key + "\u0001");
                if (hit == null) hit = maps.get("\u0001" + key + "\u0001");
                if (hit == null && !mic.isEmpty() && direct.containsKey(mic)) hit = Collections.singletonList(new Object[]{direct.get(mic), BigDecimal.ONE});
                if (hit == null) continue;
                long id = (Long) o[0];
                BigDecimal oq = (BigDecimal) o[5];
                jdbc.update("DELETE FROM om_order_item WHERE ord_id = ?", id);
                int seq = 0;
                for (Object[] it : hit)
                    jdbc.update("INSERT INTO om_order_item (ord_id, seq, shop_no, item_cd, qty) VALUES (?,?,?,?,?)", id, ++seq, shop, it[0], ((BigDecimal) it[1]).multiply(oq));
                jdbc.update("UPDATE om_order SET status = 'W', upd_dt = NOW() WHERE ord_id = ? AND status = 'M'", id);
                done[0]++;
            }
            return null;
        });
        return done[0];
    }

    // ================================================================== 주문서 올리기
    @PostMapping("/stat/om/upload")
    public void upload(@RequestParam(value = "file", required = false) MultipartFile file, HttpServletRequest req, HttpServletResponse res) throws IOException {
        Who w = api(req, res, true);
        if (w == null) return;
        try {
            String shop = shopOf(w, p(req, "shop"));
            Mall m = malls(shop).get(p(req, "mall_cd"));
            if (m == null) throw new IllegalArgumentException("쇼핑몰을 골라 주세요");
            if (!m.cols.containsKey("order_no") || !(m.cols.containsKey("item_nm") || m.cols.containsKey("mall_item_cd")))
                throw new IllegalArgumentException(m.nm + " 의 주문서 엑셀 칸 설정이 없습니다. [쇼핑몰 · 엑셀 설정] 에서 칸을 먼저 정해 주세요");
            List<List<String>> rows = OmExcel.read(bytes(file), m.pw, m.sheet);
            List<String> head = m.headRow - 1 < rows.size() ? rows.get(m.headRow - 1) : Collections.emptyList();
            Map<String, Integer> ix = new HashMap<>();
            List<String> miss = new ArrayList<>();
            for (Map.Entry<String, String[]> c : m.cols.entrySet()) {
                int i = resolve(head, c.getValue()[0], c.getValue()[1]);
                ix.put(c.getKey(), i);
                if (i < 0) miss.add(c.getValue()[1].isEmpty() ? c.getValue()[0] : c.getValue()[1]);
            }
            if (ix.getOrDefault("order_no", -1) < 0)
                throw new IllegalArgumentException("주문서에서 주문번호 칸을 찾지 못했습니다 (제목 줄 " + m.headRow + "번째, 찾은 제목 : " + String.join(", ", head) + ")");
            String fileNm = cut(file.getOriginalFilename(), 200);
            KeyHolder kh = new GeneratedKeyHolder();
            jdbc.update(con -> {
                PreparedStatement ps = con.prepareStatement("INSERT INTO om_upload (shop_no, mall_cd, file_nm, user_id, reg_dt) VALUES (?,?,?,?,NOW())", Statement.RETURN_GENERATED_KEYS);
                ps.setString(1, shop); ps.setString(2, m.cd); ps.setString(3, fileNm); ps.setString(4, cut(w.id, 20));
                return ps;
            }, kh);
            long upId = kh.getKey().longValue();
            int[] cnt = {0, 0, 0};   // 줄, 새 주문, 이미 있음
            List<String> errs = new ArrayList<>();
            Map<String, Integer> lineCnt = new HashMap<>();
            Set<String> shipSeen = new HashSet<>();
            tx.execute(st -> {
                for (int r = m.headRow; r < rows.size(); r++) {
                    List<String> l = rows.get(r);
                    String ono = cut(at(l, ix.getOrDefault("order_no", -1)), 60);
                    if (ono.isEmpty()) continue;
                    cnt[0]++;
                    int ln = lineCnt.merge(ono, 1, Integer::sum);
                    String lno = at(l, ix.getOrDefault("line_no", -1));
                    if (lno.isEmpty()) lno = String.valueOf(ln);
                    String mic = at(l, ix.getOrDefault("mall_item_cd", -1)), inm = at(l, ix.getOrDefault("item_nm", -1)), onm = at(l, ix.getOrDefault("opt_nm", -1));
                    BigDecimal qty = OmExcel.num(at(l, ix.getOrDefault("qty", -1)));
                    if (qty == null || qty.signum() <= 0) qty = BigDecimal.ONE;
                    BigDecimal price = OmExcel.num(at(l, ix.getOrDefault("price", -1))), amt = OmExcel.num(at(l, ix.getOrDefault("amt", -1)));
                    if (amt == null && price != null) amt = price.multiply(qty);
                    if (price == null && amt != null) price = amt.divide(qty, 0, RoundingMode.HALF_UP);
                    BigDecimal ship = OmExcel.num(at(l, ix.getOrDefault("ship_fee", -1)));
                    if (ship != null && "Y".equals(m.shipOnce) && !shipSeen.add(ono)) ship = BigDecimal.ZERO;
                    if (ship == null) ship = BigDecimal.ZERO;
                    BigDecimal settle = OmExcel.num(at(l, ix.getOrDefault("settle_amt", -1)));
                    String key = cut(norm(mic.isEmpty() ? inm : mic), 150), opt = cut(norm(onm), 150);
                    if (key.isEmpty()) { if (errs.size() < 30) errs.add((r + 1) + "줄 : 상품명 · 상품코드가 비어 있음 (주문번호 " + ono + ")"); }
                    int n = jdbc.update("INSERT IGNORE INTO om_order (shop_no, mall_cd, order_no, line_no, order_dt, map_key, map_opt, mall_item_cd, item_nm, opt_nm, " +
                                    "qty, price, amt, ship_fee, settle_amt, buyer_nm, buyer_tel, rcv_nm, rcv_tel, rcv_hp, zip, addr, memo, status, up_id, reg_dt) " +
                                    "VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,'M',?,NOW())",
                            shop, m.cd, ono, cut(lno, 60), parseDt(at(l, ix.getOrDefault("order_dt", -1))), key, opt, mic.isEmpty() ? null : cut(mic, 60),
                            cut(inm, 200), cut(onm, 200), qty, won(price), won(amt), won(ship), settle == null ? null : won(settle),
                            cut(at(l, ix.getOrDefault("buyer_nm", -1)), 50), cut(at(l, ix.getOrDefault("buyer_tel", -1)), 30),
                            cut(at(l, ix.getOrDefault("rcv_nm", -1)), 50), cut(at(l, ix.getOrDefault("rcv_tel", -1)), 30), cut(at(l, ix.getOrDefault("rcv_hp", -1)), 30),
                            cut(at(l, ix.getOrDefault("zip", -1)), 10), cut(at(l, ix.getOrDefault("addr", -1)), 300), cut(at(l, ix.getOrDefault("memo", -1)), 300), upId);
                    if (n > 0) cnt[1]++; else cnt[2]++;
                }
                return null;
            });
            int mapped = remap(shop, " AND o.up_id = ?", upId);
            int unmap = cnt[1] - mapped;
            jdbc.update("UPDATE om_upload SET row_cnt = ?, new_cnt = ?, dup_cnt = ?, unmap_cnt = ? WHERE up_id = ?", cnt[0], cnt[1], cnt[2], unmap, upId);
            logAct(w.id, "om_upload", shop + " " + m.cd + " " + fileNm + " 새 " + cnt[1], req);
            json(res, 200, PosJson.map("ok", 1, "rows", cnt[0], "new", cnt[1], "dup", cnt[2], "mapped", mapped, "unmap", unmap, "errs", errs,
                    "miss", miss, "up_id", upId));
        } catch (Exception e) { fail(res, e); }
    }

    // ================================================================== 주문 목록 · 출고
    @GetMapping("/stat/om/orders.json")
    public void ordersJson(HttpServletRequest req, HttpServletResponse res) throws IOException {
        Who w = api(req, res, false);
        if (w == null) return;
        try {
            String shop = shopOf(w, p(req, "shop"));
            String stt = p(req, "status"), mall = p(req, "mall"), q = p(req, "q"), basis = p(req, "basis");
            List<Object> a = new ArrayList<>(Collections.singletonList(shop));
            StringBuilder wq = new StringBuilder();
            // 맵핑 필요 · 출고 대기 · 주문서 하나 (up_id) 는 기간과 관계없이 모두, 나머지는 기간 (기준 : 올린 날 / 주문일 / 출고일)
            boolean open = "M".equals(stt) || "W".equals(stt) || !p(req, "up_id").isEmpty();
            if (!open) {
                F f = filter(w, p(req, "from"), p(req, "to"), shop);
                String col = "out".equals(basis) ? "o.out_dt" : "order".equals(basis) ? "DATE(o.order_dt)" : "ret".equals(basis) ? "o.ret_dt" : "DATE(o.reg_dt)";
                wq.append(" AND ").append(col).append(" BETWEEN ? AND ?");
                a.add(f.d1); a.add(f.d2);
            }
            if (!stt.isEmpty() && !"ALL".equals(stt)) { wq.append(" AND o.status = ?"); a.add(stt); }
            if (!mall.isEmpty()) { wq.append(" AND o.mall_cd = ?"); a.add(mall); }
            if ("Y".equals(p(req, "noinv"))) wq.append(" AND IFNULL(o.inv_no, '') = ''");
            if (!q.isEmpty()) {
                wq.append(" AND (o.order_no LIKE ? OR o.item_nm LIKE ? OR o.rcv_nm LIKE ? OR o.buyer_nm LIKE ? OR o.inv_no LIKE ? OR o.rcv_hp LIKE ?)");
                for (int k = 0; k < 6; k++) a.add("%" + q + "%");
            }
            String up = p(req, "up_id");
            if (!up.isEmpty()) { wq.append(" AND o.up_id = ?"); a.add(Long.parseLong(up)); }
            List<Map<String, Object>> rows = jdbc.queryForList("SELECT o.ord_id, o.status, " + ST_NM + " AS st_nm, IFNULL(ml.mall_nm, o.mall_cd) AS mall_nm, o.mall_cd, " +
                    "o.order_no, o.line_no, DATE_FORMAT(o.order_dt, '%Y-%m-%d %H:%i') AS order_dt, IFNULL(o.item_nm, '') AS item_nm, IFNULL(o.opt_nm, '') AS opt_nm, " +
                    "o.qty, o.amt, o.ship_fee, o.settle_amt, IFNULL(o.rcv_nm, '') AS rcv_nm, IFNULL(o.rcv_hp, IFNULL(o.rcv_tel, '')) AS rcv_hp, IFNULL(o.addr, '') AS addr, " +
                    "IFNULL(o.memo, '') AS memo, IFNULL(o.courier, '') AS courier, IFNULL(o.inv_no, '') AS inv_no, DATE_FORMAT(o.out_dt, '%Y-%m-%d') AS out_dt, " +
                    "DATE_FORMAT(o.ret_dt, '%Y-%m-%d') AS ret_dt, IFNULL(o.zip, '') AS zip, IFNULL(o.buyer_nm, '') AS buyer_nm, o.map_key, o.map_opt, o.close_id, DATE_FORMAT(o.reg_dt, '%m-%d %H:%i') AS reg_dt, " +
                    "(SELECT GROUP_CONCAT(CONCAT(oi.item_cd, ' ', IFNULL(i.item_nm, ''), ' × ', CAST(oi.qty AS CHAR)) ORDER BY oi.seq SEPARATOR ' / ') " +
                    "   FROM om_order_item oi LEFT JOIN om_item i ON i.shop_no = oi.shop_no AND i.item_cd = oi.item_cd WHERE oi.ord_id = o.ord_id) AS items " +
                    "FROM om_order o LEFT JOIN om_mall ml ON ml.shop_no = o.shop_no AND ml.mall_cd = o.mall_cd WHERE o.shop_no = ?" + wq +
                    " ORDER BY o.status = 'C', o.order_dt IS NULL, o.order_dt, o.order_no, o.line_no LIMIT 5000", a.toArray());
            // 상태별 건수 (탭에 표시)
            Map<String, Object> cnt = new LinkedHashMap<>();
            jdbc.query("SELECT status, COUNT(*) FROM om_order WHERE shop_no = ? AND status IN ('M', 'W') GROUP BY status", (RowCallbackHandler) rs ->
                    cnt.put(rs.getString(1), rs.getInt(2)), shop);
            List<Map<String, Object>> ups = jdbc.queryForList("SELECT u.up_id, IFNULL(ml.mall_nm, u.mall_cd) AS mall_nm, u.file_nm, u.row_cnt, u.new_cnt, u.dup_cnt, u.unmap_cnt, " +
                    "DATE_FORMAT(u.reg_dt, '%m-%d %H:%i') AS reg_dt FROM om_upload u LEFT JOIN om_mall ml ON ml.shop_no = u.shop_no AND ml.mall_cd = u.mall_cd " +
                    "WHERE u.shop_no = ? ORDER BY u.up_id DESC LIMIT 10", shop);
            json(res, 200, PosJson.map("ok", 1, "rows", rows, "cnt", cnt, "ups", ups, "limit", rows.size() >= 5000 ? 1 : 0));
        } catch (Exception e) { fail(res, e); }
    }

    /** act : out 출고 확정, unout 출고 취소, ret 반품, unret 반품 취소, cancel 주문 취소, restore 취소 되돌림, remap 다시 맵핑, del 지우기 */
    @PostMapping("/stat/om/order_act")
    public void orderAct(HttpServletRequest req, HttpServletResponse res) throws IOException {
        Who w = api(req, res, true);
        if (w == null) return;
        try {
            String shop = shopOf(w, p(req, "shop")), act = p(req, "act");
            List<Long> ids = ids(p(req, "ids"));
            if (ids.isEmpty()) throw new IllegalArgumentException("주문을 골라 주세요");
            if (ids.size() > 5000) throw new IllegalArgumentException("한 번에 5000건까지 처리할 수 있습니다");
            List<Object> a = new ArrayList<>();
            a.add(shop);
            a.addAll(ids);
            String in = " WHERE shop_no = ? AND ord_id IN (" + qs(ids.size()) + ")";
            int[] n = {0};
            String outDt = p(req, "out_dt").matches("\\d{4}-\\d{2}-\\d{2}") ? p(req, "out_dt") : LocalDate.now(KST).toString();
            tx.execute(st -> {
                switch (act) {
                    case "out": {
                        List<Object> b = new ArrayList<>(Arrays.asList(java.sql.Date.valueOf(outDt), cut(w.id, 20)));
                        b.addAll(a);
                        n[0] = jdbc.update("UPDATE om_order SET status = 'C', out_dt = ?, out_user = ?, upd_dt = NOW()" + in + " AND status = 'W'", b.toArray());
                        break;
                    }
                    case "unout":
                        n[0] = jdbc.update("UPDATE om_order SET status = 'W', out_dt = NULL, out_user = NULL, upd_dt = NOW()" + in + " AND status = 'C' AND close_id IS NULL", a.toArray());
                        break;
                    case "ret": {
                        // 출고 확정 → 반품.  마감한 주문이면 재고 반영 자료 (R, 수량 +) 를 만듦 (마감 전 주문은 아직 POS 재고에서 안 뺐으므로 없음)
                        List<Object> b = new ArrayList<>(Arrays.asList(java.sql.Date.valueOf(outDt), cut(w.id, 20)));
                        b.addAll(a);
                        List<Long> closed = jdbc.queryForList("SELECT ord_id FROM om_order" + in + " AND status = 'C' AND close_id IS NOT NULL", Long.class, a.toArray());
                        n[0] = jdbc.update("UPDATE om_order SET status = 'R', ret_dt = ?, ret_user = ?, upd_dt = NOW()" + in + " AND status = 'C'", b.toArray());
                        for (Long id : closed)
                            jdbc.update("INSERT INTO om_stock_move (shop_no, kind, ord_id, close_id, item_cd, qty, reg_dt) " +
                                    "SELECT o.shop_no, 'R', o.ord_id, o.close_id, oi.item_cd, oi.qty, NOW() FROM om_order o JOIN om_order_item oi ON oi.ord_id = o.ord_id " +
                                    "WHERE o.ord_id = ?", id);
                        break;
                    }
                    case "unret": {
                        // 반품 취소 : 반품을 뺀 마감이 없고, POS 가 반품 자료를 아직 안 받았을 때만
                        List<Object> b = new ArrayList<>(a);
                        Integer got = jdbc.queryForObject("SELECT COUNT(*) FROM om_stock_move WHERE kind = 'R' AND pos_yn = 'Y' AND ord_id IN (" + qs(ids.size()) + ")",
                                Integer.class, ids.toArray());
                        if (got != null && got > 0) throw new IllegalArgumentException("POS 재고에 이미 반영된 반품이 있어 취소할 수 없습니다");
                        Integer cl = jdbc.queryForObject("SELECT COUNT(*) FROM om_order" + in + " AND status = 'R' AND ret_close_id IS NOT NULL", Integer.class, a.toArray());
                        if (cl != null && cl > 0) throw new IllegalArgumentException("마감에서 이미 뺀 반품이 " + cl + "건 있어 취소할 수 없습니다. 그 마감을 먼저 취소해 주세요");
                        jdbc.update("DELETE FROM om_stock_move WHERE kind = 'R' AND pos_yn = 'N' AND ord_id IN (SELECT ord_id FROM om_order" + in +
                                " AND status = 'R' AND ret_close_id IS NULL)", b.toArray());
                        n[0] = jdbc.update("UPDATE om_order SET status = 'C', ret_dt = NULL, ret_user = NULL, upd_dt = NOW()" + in + " AND status = 'R' AND ret_close_id IS NULL", a.toArray());
                        break;
                    }
                    case "cancel":
                        n[0] = jdbc.update("UPDATE om_order SET status = 'X', upd_dt = NOW()" + in + " AND status IN ('M', 'W')", a.toArray());
                        break;
                    case "restore":
                    case "remap":
                        n[0] = jdbc.update("UPDATE om_order SET status = 'M', upd_dt = NOW()" + in + " AND status IN (" + ("restore".equals(act) ? "'X'" : "'M', 'W'") + ")", a.toArray());
                        break;
                    case "del":
                        jdbc.update("DELETE FROM om_order_item WHERE ord_id IN (SELECT ord_id FROM om_order" + in + " AND status IN ('M', 'W', 'X'))", a.toArray());
                        n[0] = jdbc.update("DELETE FROM om_order" + in + " AND status IN ('M', 'W', 'X')", a.toArray());
                        break;
                    default:
                        throw new IllegalArgumentException("없는 작업 : " + act);
                }
                return null;
            });
            int mapped = 0;
            if ("restore".equals(act) || "remap".equals(act)) {
                List<Object> b = new ArrayList<>(ids);
                mapped = remap(shop, " AND o.ord_id IN (" + qs(ids.size()) + ")", b.toArray());
            }
            logAct(w.id, "om_" + act, shop + " " + n[0] + "건", req);
            json(res, 200, PosJson.map("ok", 1, "count", n[0], "mapped", mapped, "skip", ids.size() - n[0]));
        } catch (Exception e) { fail(res, e); }
    }

    /** 주문 한 건의 제품 바꾸기 (그 주문만, 맵핑은 그대로) : items = [{"cd","qty"}]  qty 는 주문 1개당 */
    @PostMapping("/stat/om/order_items")
    public void orderItems(HttpServletRequest req, HttpServletResponse res) throws IOException {
        Who w = api(req, res, true);
        if (w == null) return;
        try {
            String shop = shopOf(w, p(req, "shop"));
            long id = Long.parseLong(p(req, "ord_id"));
            List<Map<String, Object>> o = jdbc.queryForList("SELECT status, qty FROM om_order WHERE shop_no = ? AND ord_id = ?", shop, id);
            if (o.isEmpty()) throw new IllegalArgumentException("주문이 없습니다");
            if (!"M".equals(o.get(0).get("status")) && !"W".equals(o.get(0).get("status"))) throw new IllegalArgumentException("맵핑 필요 · 출고 대기 주문만 바꿀 수 있습니다");
            BigDecimal oq = (BigDecimal) o.get(0).get("qty");
            Object parsed = PosJson.parse(p(req, "items").isEmpty() ? "[]" : p(req, "items"));
            List<Object[]> items = new ArrayList<>();
            if (parsed instanceof List) for (Object x : (List<?>) parsed) {
                if (!(x instanceof Map)) continue;
                @SuppressWarnings("unchecked") Map<String, Object> m = (Map<String, Object>) x;
                if (s(m, "cd").isEmpty()) continue;
                BigDecimal q = d(m, "qty");
                items.add(new Object[]{s(m, "cd"), q == null || q.signum() <= 0 ? BigDecimal.ONE : q});
            }
            if (items.isEmpty()) throw new IllegalArgumentException("제품을 골라 주세요");
            tx.execute(st -> {
                jdbc.update("DELETE FROM om_order_item WHERE ord_id = ?", id);
                int seq = 0;
                for (Object[] it : items)
                    jdbc.update("INSERT INTO om_order_item (ord_id, seq, shop_no, item_cd, qty) VALUES (?,?,?,?,?)", id, ++seq, shop, it[0], ((BigDecimal) it[1]).multiply(oq));
                jdbc.update("UPDATE om_order SET status = 'W', upd_dt = NOW() WHERE ord_id = ?", id);
                return null;
            });
            json(res, 200, PosJson.map("ok", 1));
        } catch (Exception e) { fail(res, e); }
    }

    /** 출고 대기 주문을 우리 제품별로 합친 피킹 목록 (POS 재고 같이) */
    @GetMapping("/stat/om/picking.json")
    public void picking(HttpServletRequest req, HttpServletResponse res) throws IOException {
        Who w = api(req, res, false);
        if (w == null) return;
        try {
            String shop = shopOf(w, p(req, "shop")), mall = p(req, "mall");
            List<Object> a = new ArrayList<>(Collections.singletonList(shop));
            String wq = "";
            if (!mall.isEmpty()) { wq = " AND o.mall_cd = ?"; a.add(mall); }
            String base = "SELECT oi.item_cd, MAX(IFNULL(i.brand_nm, '')) AS brand_nm, MAX(IFNULL(i.item_nm, '')) AS item_nm, MAX(IFNULL(i.opt_nm, '')) AS opt_nm, MAX(IFNULL(i.barcode, '')) AS barcode, " +
                    "SUM(oi.qty) AS qty, COUNT(DISTINCT o.ord_id) AS ords%s FROM om_order o JOIN om_order_item oi ON oi.ord_id = o.ord_id " +
                    "LEFT JOIN om_item i ON i.shop_no = oi.shop_no AND i.item_cd = oi.item_cd%s WHERE o.shop_no = ? AND o.status = 'W'" + wq +
                    " GROUP BY oi.item_cd ORDER BY brand_nm, item_nm, oi.item_cd";
            List<Map<String, Object>> rows = jdbc.queryForList(String.format(base, "", ""), a.toArray());
            boolean stock = true;
            try {
                Map<String, BigDecimal> hq = hqStock(shop);
                for (Map<String, Object> r : rows) r.put("stock", hq.get(String.valueOf(r.get("item_cd"))));
            } catch (org.springframework.dao.DataAccessException e) {
                stock = false;
            }
            json(res, 200, PosJson.map("ok", 1, "rows", rows, "stock", stock ? 1 : 0));
        } catch (Exception e) { fail(res, e); }
    }

    // ================================================================== 송장
    static final String[] INV_KEYS = {"head_row", "c_order", "c_line", "c_inv", "c_courier", "courier", "auto_out"};

    @GetMapping("/stat/om/inv_conf.json")
    public void invConf(HttpServletRequest req, HttpServletResponse res) throws IOException {
        Who w = api(req, res, false);
        if (w == null) return;
        try {
            String shop = shopOf(w, p(req, "shop"));
            Map<String, Object> c = new LinkedHashMap<>();
            for (String k : INV_KEYS) c.put(k, "");
            c.put("head_row", "1");
            jdbc.query("SELECT k, v FROM om_conf WHERE shop_no = ? AND k LIKE 'inv.%'", (RowCallbackHandler) rs -> c.put(rs.getString(1).substring(4), nz(rs.getString(2))), shop);
            json(res, 200, PosJson.map("ok", 1, "conf", c));
        } catch (Exception e) { fail(res, e); }
    }

    /** 송장 엑셀 : 주문번호 (+ 상세번호) 로 주문을 찾아 택배사 · 송장번호 넣기.  auto_out = Y 면 출고 대기 → 출고 확정 */
    @PostMapping("/stat/om/inv_upload")
    public void invUpload(@RequestParam(value = "file", required = false) MultipartFile file, HttpServletRequest req, HttpServletResponse res) throws IOException {
        Who w = api(req, res, true);
        if (w == null) return;
        try {
            String shop = shopOf(w, p(req, "shop"));
            Map<String, String> c = new HashMap<>();
            for (String k : INV_KEYS) c.put(k, p(req, k));
            if (c.get("c_order").isEmpty() || c.get("c_inv").isEmpty()) throw new IllegalArgumentException("주문번호 칸과 송장번호 칸을 정해 주세요");
            int head = Math.max(0, num(c.get("head_row"), 1));
            List<List<String>> rows = OmExcel.read(bytes(file), p(req, "xls_pw"), 1);
            List<String> hd = head >= 1 && head - 1 < rows.size() ? rows.get(head - 1) : Collections.emptyList();
            int io = OmExcel.colIndex(c.get("c_order")) >= 0 ? OmExcel.colIndex(c.get("c_order")) : resolve(hd, "", c.get("c_order"));
            int il = c.get("c_line").isEmpty() ? -1 : OmExcel.colIndex(c.get("c_line")) >= 0 ? OmExcel.colIndex(c.get("c_line")) : resolve(hd, "", c.get("c_line"));
            int iv = OmExcel.colIndex(c.get("c_inv")) >= 0 ? OmExcel.colIndex(c.get("c_inv")) : resolve(hd, "", c.get("c_inv"));
            int icr = c.get("c_courier").isEmpty() ? -1 : OmExcel.colIndex(c.get("c_courier")) >= 0 ? OmExcel.colIndex(c.get("c_courier")) : resolve(hd, "", c.get("c_courier"));
            if (io < 0 || iv < 0) throw new IllegalArgumentException("송장 엑셀에서 주문번호 · 송장번호 칸을 찾지 못했습니다 (찾은 제목 : " + String.join(", ", hd) + ")");
            boolean auto = "Y".equals(c.get("auto_out"));
            String today = LocalDate.now(KST).toString();
            int[] cnt = {0, 0, 0, 0};   // 줄, 넣은 주문, 못 찾은 줄, 출고 확정
            List<String> nf = new ArrayList<>();
            tx.execute(st -> {
                for (int r = head; r < rows.size(); r++) {
                    List<String> l = rows.get(r);
                    String ono = at(l, io), inv = at(l, iv).replaceAll("[\\s-]", "");
                    if (ono.isEmpty() || inv.isEmpty()) continue;
                    cnt[0]++;
                    String cr = icr >= 0 ? at(l, icr) : "";
                    if (cr.isEmpty()) cr = c.get("courier");
                    List<Object> a = new ArrayList<>(Arrays.asList(cut(inv, 40), cut(cr, 30), auto ? "Y" : "N", java.sql.Date.valueOf(today), auto ? "Y" : "N", cut(w.id, 20), auto ? "Y" : "N", shop, ono));
                    String lw = "";
                    if (il >= 0 && !at(l, il).isEmpty()) { lw = " AND line_no = ?"; a.add(at(l, il)); }
                    // MySQL 은 SET 을 왼쪽부터 처리 : out_dt · out_user 를 status 보다 먼저
                    int n = jdbc.update("UPDATE om_order SET inv_no = ?, courier = COALESCE(NULLIF(?, ''), courier), inv_dt = NOW(), " +
                            "out_dt = CASE WHEN status = 'W' AND ? = 'Y' THEN ? ELSE out_dt END, out_user = CASE WHEN status = 'W' AND ? = 'Y' THEN ? ELSE out_user END, " +
                            "status = CASE WHEN status = 'W' AND ? = 'Y' THEN 'C' ELSE status END, upd_dt = NOW() " +
                            "WHERE shop_no = ? AND order_no = ?" + lw + " AND status IN ('W', 'C')", a.toArray());
                    if (n == 0) { cnt[2]++; if (nf.size() < 50) nf.add(ono); } else cnt[1] += n;
                }
                return null;
            });
            if (auto) {
                Integer n = jdbc.queryForObject("SELECT COUNT(*) FROM om_order WHERE shop_no = ? AND status = 'C' AND out_dt = ? AND inv_dt > NOW() - INTERVAL 5 MINUTE",
                        Integer.class, shop, java.sql.Date.valueOf(today));
                cnt[3] = n == null ? 0 : n;
            }
            for (String k : INV_KEYS) jdbc.update("INSERT INTO om_conf (shop_no, k, v) VALUES (?,?,?) ON DUPLICATE KEY UPDATE v = VALUES(v)", shop, "inv." + k, cut(c.get(k), 200));
            logAct(w.id, "om_inv", shop + " " + cnt[1] + "건", req);
            json(res, 200, PosJson.map("ok", 1, "rows", cnt[0], "updated", cnt[1], "notfound", cnt[2], "nf", nf, "out", cnt[3]));
        } catch (Exception e) { fail(res, e); }
    }

    /** 쇼핑몰에 올릴 송장 목록 (송장 넣은 날 기준) */
    @GetMapping("/stat/om/inv_export.json")
    public void invExport(HttpServletRequest req, HttpServletResponse res) throws IOException {
        Who w = api(req, res, false);
        if (w == null) return;
        try {
            String shop = shopOf(w, p(req, "shop")), mall = p(req, "mall");
            F f = filter(w, p(req, "from"), p(req, "to"), shop);
            List<Object> a = new ArrayList<>(Arrays.asList(shop, f.d1, f.d2));
            String wq = "";
            if (!mall.isEmpty()) { wq = " AND o.mall_cd = ?"; a.add(mall); }
            List<Map<String, Object>> rows = jdbc.queryForList("SELECT IFNULL(ml.mall_nm, o.mall_cd) AS mall_nm, o.order_no, o.line_no, o.courier, o.inv_no, o.rcv_nm, " +
                    "o.item_nm, o.opt_nm, o.qty, DATE_FORMAT(o.inv_dt, '%Y-%m-%d %H:%i') AS inv_dt FROM om_order o " +
                    "LEFT JOIN om_mall ml ON ml.shop_no = o.shop_no AND ml.mall_cd = o.mall_cd " +
                    "WHERE o.shop_no = ? AND IFNULL(o.inv_no, '') <> '' AND DATE(o.inv_dt) BETWEEN ? AND ?" + wq + " ORDER BY o.mall_cd, o.order_no, o.line_no", a.toArray());
            json(res, 200, PosJson.map("ok", 1, "rows", rows));
        } catch (Exception e) { fail(res, e); }
    }

    // ================================================================== 마감 · 정산
    /** 주문 한 줄의 {매출, 지급} : 쇼핑몰 설정대로 */
    static BigDecimal[] settle(Mall m, BigDecimal amt, BigDecimal ship, BigDecimal settleAmt) {
        amt = amt == null ? BigDecimal.ZERO : amt;
        ship = ship == null ? BigDecimal.ZERO : ship;
        boolean excel = m != null && "E".equals(m.settleSrc) && settleAmt != null;
        BigDecimal fee = m == null ? BigDecimal.ZERO : m.fee, sr = m == null ? BigDecimal.ZERO : m.shipRate;
        boolean shipPaid = m == null || !"N".equals(m.shipPay);
        BigDecimal hundred = BigDecimal.valueOf(100);
        BigDecimal base = excel ? settleAmt : won(amt.multiply(hundred.subtract(fee)).divide(hundred, 2, RoundingMode.HALF_UP));
        BigDecimal shipPay = !shipPaid || (excel && "Y".equals(m.settleShip)) ? BigDecimal.ZERO
                : won(ship.multiply(hundred.subtract(sr)).divide(hundred, 2, RoundingMode.HALF_UP));
        BigDecimal sale = amt.add(shipPaid ? ship : BigDecimal.ZERO);
        return new BigDecimal[]{sale, base.add(shipPay)};
    }

    static BigDecimal nzb(BigDecimal v) { return v == null ? BigDecimal.ZERO : v; }

    static final class Agg {
        int cnt, openCnt, retCnt, openRet;
        BigDecimal qty = BigDecimal.ZERO, amt = BigDecimal.ZERO, ship = BigDecimal.ZERO, sale = BigDecimal.ZERO, pay = BigDecimal.ZERO,
                openPay = BigDecimal.ZERO, openSale = BigDecimal.ZERO;
    }

    @GetMapping("/stat/om/close.json")
    public void closeJson(HttpServletRequest req, HttpServletResponse res) throws IOException {
        Who w = api(req, res, false);
        if (w == null) return;
        try {
            String shop = shopOf(w, p(req, "shop")), mall = p(req, "mall");
            F f = filter(w, p(req, "from"), p(req, "to"), shop);
            Map<String, Mall> ms = malls(shop);
            List<Object> a = new ArrayList<>(Arrays.asList(shop, f.d1, f.d2));
            String wq = "";
            if (!mall.isEmpty()) { wq = " AND o.mall_cd = ?"; a.add(mall); }
            Map<String, Agg> by = new LinkedHashMap<>();
            for (String cd : ms.keySet()) if (mall.isEmpty() || mall.equals(cd)) by.put(cd, new Agg());
            Map<String, Agg> byMon = new TreeMap<>();
            jdbc.query("SELECT o.mall_cd, o.qty, o.amt, o.ship_fee, o.settle_amt, o.close_id, o.pay_amt, DATE_FORMAT(o.out_dt, '%Y-%m') FROM om_order o " +
                    "WHERE o.shop_no = ? AND o.status = 'C' AND o.out_dt BETWEEN ? AND ?" + wq, (RowCallbackHandler) rs -> {
                        Mall m = ms.get(rs.getString(1));
                        BigDecimal[] v = settle(m, rs.getBigDecimal(3), rs.getBigDecimal(4), rs.getBigDecimal(5));
                        boolean closed = rs.getObject(6) != null;
                        BigDecimal pay = closed && rs.getBigDecimal(7) != null ? rs.getBigDecimal(7) : v[1];
                        for (Agg g : new Agg[]{by.computeIfAbsent(rs.getString(1), k -> new Agg()), byMon.computeIfAbsent(rs.getString(8), k -> new Agg())}) {
                            g.cnt++;
                            g.qty = g.qty.add(rs.getBigDecimal(2));
                            g.amt = g.amt.add(rs.getBigDecimal(3));
                            g.ship = g.ship.add(rs.getBigDecimal(4));
                            g.sale = g.sale.add(v[0]);
                            g.pay = g.pay.add(pay);
                            if (!closed) { g.openCnt++; g.openPay = g.openPay.add(pay); g.openSale = g.openSale.add(v[0]); }
                        }
                    }, a.toArray());
            // 마감한 주문의 반품 : 마감 때 저장한 지급 · 수수료를 빼기 (반품일 기준)
            jdbc.query("SELECT o.mall_cd, o.qty, o.amt, o.ship_fee, o.pay_amt, o.fee_amt, o.ret_close_id, DATE_FORMAT(o.ret_dt, '%Y-%m') FROM om_order o " +
                    "WHERE o.shop_no = ? AND o.status = 'R' AND o.close_id IS NOT NULL AND o.ret_dt BETWEEN ? AND ?" + wq, (RowCallbackHandler) rs -> {
                        BigDecimal pay = nzb(rs.getBigDecimal(5)), sale = pay.add(nzb(rs.getBigDecimal(6)));
                        boolean open = rs.getObject(7) == null;
                        for (Agg g : new Agg[]{by.computeIfAbsent(rs.getString(1), k -> new Agg()), byMon.computeIfAbsent(rs.getString(8), k -> new Agg())}) {
                            g.retCnt++;
                            g.qty = g.qty.subtract(rs.getBigDecimal(2));
                            g.amt = g.amt.subtract(rs.getBigDecimal(3));
                            g.ship = g.ship.subtract(rs.getBigDecimal(4));
                            g.sale = g.sale.subtract(sale);
                            g.pay = g.pay.subtract(pay);
                            if (open) { g.openRet++; g.openPay = g.openPay.subtract(pay); g.openSale = g.openSale.subtract(sale); }
                        }
                    }, a.toArray());
            List<List<Object>> rows = new ArrayList<>();
            for (Map.Entry<String, Agg> e : by.entrySet()) {
                Agg g = e.getValue();
                Mall m = ms.get(e.getKey());
                if (g.cnt == 0 && g.retCnt == 0 && m == null) continue;
                rows.add(Arrays.asList(e.getKey(), m == null ? e.getKey() : m.nm, g.cnt, g.qty, g.amt, g.ship, g.sale, g.sale.subtract(g.pay), g.pay,
                        g.openCnt, g.openSale, g.openPay, m == null ? null : m.fee, g.retCnt, g.openRet));
            }
            List<List<Object>> mon = new ArrayList<>();
            for (Map.Entry<String, Agg> e : byMon.entrySet()) {
                Agg g = e.getValue();
                mon.add(Arrays.asList(e.getKey(), g.cnt, g.amt, g.ship, g.sale, g.sale.subtract(g.pay), g.pay, g.retCnt));
            }
            List<Object> ca = new ArrayList<>(Arrays.asList(shop, f.d2, f.d1));
            String cw = "";
            if (!mall.isEmpty()) { cw = " AND c.mall_cd = ?"; ca.add(mall); }
            List<Map<String, Object>> closes = jdbc.queryForList("SELECT c.close_id, IFNULL(ml.mall_nm, c.mall_cd) AS mall_nm, c.mall_cd, " +
                    "DATE_FORMAT(c.d1, '%Y-%m-%d') AS d1, DATE_FORMAT(c.d2, '%Y-%m-%d') AS d2, c.ord_cnt, c.ret_cnt, c.ret_amt, c.amt, c.ship_fee, c.sale_amt, c.fee_amt, c.pay_amt, " +
                    "c.recv_amt, DATE_FORMAT(c.recv_dt, '%Y-%m-%d') AS recv_dt, IFNULL(c.memo, '') AS memo, DATE_FORMAT(c.reg_dt, '%Y-%m-%d %H:%i') AS reg_dt " +
                    "FROM om_close c LEFT JOIN om_mall ml ON ml.shop_no = c.shop_no AND ml.mall_cd = c.mall_cd " +
                    "WHERE c.shop_no = ? AND c.d1 <= ? AND c.d2 >= ?" + cw + " ORDER BY c.d1 DESC, c.close_id DESC", ca.toArray());
            json(res, 200, PosJson.map("ok", 1, "rows", rows, "mon", mon, "closes", closes, "from", f.from, "to", f.to));
        } catch (Exception e) { fail(res, e); }
    }

    /** 마감 : 쇼핑몰 하나, 출고일 기간 안의 아직 마감 안 된 출고 확정 주문 */
    @PostMapping("/stat/om/close_do")
    public void closeDo(HttpServletRequest req, HttpServletResponse res) throws IOException {
        Who w = api(req, res, true);
        if (w == null) return;
        try {
            String shop = shopOf(w, p(req, "shop")), mall = p(req, "mall_cd");
            F f = filter(w, p(req, "from"), p(req, "to"), shop);
            Mall m = malls(shop).get(mall);
            if (m == null) throw new IllegalArgumentException("쇼핑몰을 골라 주세요");
            List<Object[]> ords = new ArrayList<>();
            jdbc.query("SELECT ord_id, qty, amt, ship_fee, settle_amt FROM om_order WHERE shop_no = ? AND mall_cd = ? AND status = 'C' AND close_id IS NULL " +
                    "AND out_dt BETWEEN ? AND ?", (RowCallbackHandler) rs -> ords.add(new Object[]{rs.getLong(1), rs.getBigDecimal(2), rs.getBigDecimal(3),
                    rs.getBigDecimal(4), rs.getBigDecimal(5)}), shop, mall, f.d1, f.d2);
            List<Object[]> rets = new ArrayList<>();
            jdbc.query("SELECT ord_id, qty, amt, ship_fee, pay_amt, fee_amt FROM om_order WHERE shop_no = ? AND mall_cd = ? AND status = 'R' AND close_id IS NOT NULL " +
                    "AND ret_close_id IS NULL AND ret_dt BETWEEN ? AND ?", (RowCallbackHandler) rs -> rets.add(new Object[]{rs.getLong(1), rs.getBigDecimal(2),
                    rs.getBigDecimal(3), rs.getBigDecimal(4), nzb(rs.getBigDecimal(5)), nzb(rs.getBigDecimal(6))}), shop, mall, f.d1, f.d2);
            if (ords.isEmpty() && rets.isEmpty()) throw new IllegalArgumentException(m.nm + " : 기간 안에 마감할 출고 확정 · 반품 주문이 없습니다");
            Agg g = new Agg();
            List<Object[]> upd = new ArrayList<>();
            for (Object[] o : ords) {
                BigDecimal[] v = settle(m, (BigDecimal) o[2], (BigDecimal) o[3], (BigDecimal) o[4]);
                g.cnt++;
                g.qty = g.qty.add((BigDecimal) o[1]);
                g.amt = g.amt.add((BigDecimal) o[2]);
                g.ship = g.ship.add((BigDecimal) o[3]);
                g.sale = g.sale.add(v[0]);
                g.pay = g.pay.add(v[1]);
                upd.add(new Object[]{v[1], v[0].subtract(v[1]), o[0]});
            }
            BigDecimal retPay = BigDecimal.ZERO;
            for (Object[] r : rets) {
                BigDecimal pay = (BigDecimal) r[4], sale = pay.add((BigDecimal) r[5]);
                g.retCnt++;
                g.qty = g.qty.subtract((BigDecimal) r[1]);
                g.amt = g.amt.subtract((BigDecimal) r[2]);
                g.ship = g.ship.subtract((BigDecimal) r[3]);
                g.sale = g.sale.subtract(sale);
                g.pay = g.pay.subtract(pay);
                retPay = retPay.add(pay);
            }
            BigDecimal fRetPay = retPay;
            long[] id = {0};
            tx.execute(st -> {
                KeyHolder kh = new GeneratedKeyHolder();
                jdbc.update(con -> {
                    PreparedStatement ps = con.prepareStatement("INSERT INTO om_close (shop_no, mall_cd, d1, d2, ord_cnt, qty, amt, ship_fee, sale_amt, fee_amt, pay_amt, " +
                            "ret_cnt, ret_amt, fee_rate, ship_rate, memo, user_id, reg_dt) VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,NOW())", Statement.RETURN_GENERATED_KEYS);
                    int i = 0;
                    ps.setString(++i, shop); ps.setString(++i, mall); ps.setDate(++i, f.d1); ps.setDate(++i, f.d2); ps.setInt(++i, g.cnt);
                    ps.setBigDecimal(++i, g.qty); ps.setBigDecimal(++i, g.amt); ps.setBigDecimal(++i, g.ship); ps.setBigDecimal(++i, g.sale);
                    ps.setBigDecimal(++i, g.sale.subtract(g.pay)); ps.setBigDecimal(++i, g.pay); ps.setInt(++i, g.retCnt); ps.setBigDecimal(++i, fRetPay);
                    ps.setBigDecimal(++i, m.fee); ps.setBigDecimal(++i, m.shipRate);
                    ps.setString(++i, cut(p(req, "memo"), 200)); ps.setString(++i, cut(w.id, 20));
                    return ps;
                }, kh);
                id[0] = kh.getKey().longValue();
                List<Object[]> b = new ArrayList<>();
                for (Object[] u : upd) b.add(new Object[]{id[0], u[0], u[1], u[2]});
                if (!b.isEmpty()) jdbc.batchUpdate("UPDATE om_order SET close_id = ?, pay_amt = ?, fee_amt = ?, upd_dt = NOW() WHERE ord_id = ? AND close_id IS NULL", b);
                List<Object[]> rb = new ArrayList<>();
                for (Object[] r : rets) rb.add(new Object[]{id[0], r[0]});
                if (!rb.isEmpty()) jdbc.batchUpdate("UPDATE om_order SET ret_close_id = ?, upd_dt = NOW() WHERE ord_id = ? AND ret_close_id IS NULL", rb);
                // 재고 반영 자료 : 이번에 마감한 출고 (수량 -)
                jdbc.update("INSERT INTO om_stock_move (shop_no, kind, ord_id, close_id, item_cd, qty, reg_dt) " +
                        "SELECT o.shop_no, 'O', o.ord_id, o.close_id, oi.item_cd, -oi.qty, NOW() FROM om_order o JOIN om_order_item oi ON oi.ord_id = o.ord_id " +
                        "WHERE o.close_id = ? AND o.status = 'C'", id[0]);
                return null;
            });
            logAct(w.id, "om_close", shop + " " + mall + " " + f.from + "~" + f.to + " " + g.cnt + "건 " + g.pay, req);
            json(res, 200, PosJson.map("ok", 1, "close_id", id[0], "cnt", g.cnt, "ret", g.retCnt, "sale", g.sale, "pay", g.pay));
        } catch (Exception e) { fail(res, e); }
    }

    @PostMapping("/stat/om/close_undo")
    public void closeUndo(HttpServletRequest req, HttpServletResponse res) throws IOException {
        Who w = api(req, res, true);
        if (w == null) return;
        try {
            String shop = shopOf(w, p(req, "shop"));
            long id = Long.parseLong(p(req, "close_id"));
            List<Map<String, Object>> c = jdbc.queryForList("SELECT recv_amt FROM om_close WHERE shop_no = ? AND close_id = ?", shop, id);
            if (c.isEmpty()) throw new IllegalArgumentException("마감이 없습니다");
            if (c.get(0).get("recv_amt") != null) throw new IllegalArgumentException("입금을 확인한 마감은 취소할 수 없습니다. 입금 확인을 먼저 지워 주세요");
            Integer got = jdbc.queryForObject("SELECT COUNT(*) FROM om_stock_move WHERE shop_no = ? AND close_id = ? AND pos_yn = 'Y'", Integer.class, shop, id);
            if (got != null && got > 0) throw new IllegalArgumentException("이 마감의 출고가 이미 POS 재고에 반영되어 취소할 수 없습니다");
            Integer ret = jdbc.queryForObject("SELECT COUNT(*) FROM om_order WHERE shop_no = ? AND close_id = ? AND status = 'R'", Integer.class, shop, id);
            if (ret != null && ret > 0) throw new IllegalArgumentException("이 마감의 주문 중 반품된 것이 " + ret + "건 있어 취소할 수 없습니다. 반품을 먼저 취소해 주세요");
            tx.execute(st -> {
                jdbc.update("DELETE FROM om_stock_move WHERE shop_no = ? AND close_id = ? AND kind = 'O' AND pos_yn = 'N'", shop, id);
                jdbc.update("UPDATE om_order SET ret_close_id = NULL, upd_dt = NOW() WHERE shop_no = ? AND ret_close_id = ?", shop, id);
                jdbc.update("UPDATE om_order SET close_id = NULL, pay_amt = NULL, fee_amt = NULL, upd_dt = NOW() WHERE shop_no = ? AND close_id = ?", shop, id);
                jdbc.update("DELETE FROM om_close WHERE shop_no = ? AND close_id = ?", shop, id);
                return null;
            });
            logAct(w.id, "om_close_undo", shop + " " + id, req);
            json(res, 200, PosJson.map("ok", 1));
        } catch (Exception e) { fail(res, e); }
    }

    /** 입금 확인 : recv_amt 를 비우면 확인 지움 */
    @PostMapping("/stat/om/close_recv")
    public void closeRecv(HttpServletRequest req, HttpServletResponse res) throws IOException {
        Who w = api(req, res, true);
        if (w == null) return;
        try {
            String shop = shopOf(w, p(req, "shop"));
            long id = Long.parseLong(p(req, "close_id"));
            BigDecimal amt = OmExcel.num(p(req, "recv_amt"));
            String dt = p(req, "recv_dt");
            java.sql.Date d = amt == null ? null : java.sql.Date.valueOf(dt.matches("\\d{4}-\\d{2}-\\d{2}") ? dt : LocalDate.now(KST).toString());
            int n = jdbc.update("UPDATE om_close SET recv_amt = ?, recv_dt = ?, memo = ? WHERE shop_no = ? AND close_id = ?", amt, d, cut(p(req, "memo"), 200), shop, id);
            if (n == 0) throw new IllegalArgumentException("마감이 없습니다");
            logAct(w.id, "om_recv", shop + " " + id + " " + amt, req);
            json(res, 200, PosJson.map("ok", 1));
        } catch (Exception e) { fail(res, e); }
    }

    @GetMapping("/stat/om/close_detail.json")
    public void closeDetail(HttpServletRequest req, HttpServletResponse res) throws IOException {
        Who w = api(req, res, false);
        if (w == null) return;
        try {
            String shop = shopOf(w, p(req, "shop"));
            long id = Long.parseLong(p(req, "close_id"));
            List<Map<String, Object>> rows = jdbc.queryForList("SELECT '출고' AS kind, o.order_no, o.line_no, DATE_FORMAT(o.out_dt, '%Y-%m-%d') AS out_dt, o.item_nm, o.opt_nm, " +
                    "o.qty, o.amt, o.ship_fee, o.settle_amt, o.fee_amt, o.pay_amt, o.rcv_nm, o.inv_no FROM om_order o WHERE o.shop_no = ? AND o.close_id = ? " +
                    "UNION ALL SELECT '반품', o.order_no, o.line_no, DATE_FORMAT(o.ret_dt, '%Y-%m-%d'), o.item_nm, o.opt_nm, -o.qty, -o.amt, -o.ship_fee, NULL, -o.fee_amt, -o.pay_amt, " +
                    "o.rcv_nm, o.inv_no FROM om_order o WHERE o.shop_no = ? AND o.ret_close_id = ? ORDER BY 4, 2, 3", shop, id, shop, id);
            json(res, 200, PosJson.map("ok", 1, "rows", rows));
        } catch (Exception e) { fail(res, e); }
    }

    // ================================================================== 재고 반영
    /**
     * 본사 현재고 (제품별) = 매장이 올린 재고 (st_stock) - 아직 POS 에 반영 안 된 쇼핑몰 출고 + 아직 반영 안 된 반품
     *   쇼핑몰 출고 = 출고 확정 (C) 주문, 마감한 뒤 반품 (R) 된 주문의 제품 수량.  반영된 출고 = POS 가 받은 O 자료
     */
    Map<String, BigDecimal[]> pending(String shop) {
        Map<String, BigDecimal[]> r = new HashMap<>();   // 제품 → {출고 합계, 반영된 출고, 반영 안 된 반품}
        jdbc.query("SELECT oi.item_cd, SUM(oi.qty) FROM om_order o JOIN om_order_item oi ON oi.ord_id = o.ord_id " +
                "WHERE o.shop_no = ? AND (o.status = 'C' OR (o.status = 'R' AND o.close_id IS NOT NULL)) GROUP BY oi.item_cd", (RowCallbackHandler) rs ->
                r.computeIfAbsent(rs.getString(1), k -> new BigDecimal[]{BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO})[0] = rs.getBigDecimal(2), shop);
        jdbc.query("SELECT item_cd, SUM(CASE WHEN kind = 'O' AND pos_yn = 'Y' THEN -qty ELSE 0 END), SUM(CASE WHEN kind = 'R' AND pos_yn = 'N' THEN qty ELSE 0 END) " +
                "FROM om_stock_move WHERE shop_no = ? GROUP BY item_cd", (RowCallbackHandler) rs -> {
                    BigDecimal[] v = r.computeIfAbsent(rs.getString(1), k -> new BigDecimal[]{BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO});
                    v[1] = rs.getBigDecimal(2);
                    v[2] = rs.getBigDecimal(3);
                }, shop);
        return r;
    }

    /** 제품 → 본사 현재고 (POS 재고가 없는 제품은 0 에서 시작) */
    Map<String, BigDecimal> hqStock(String shop) {
        Map<String, BigDecimal> pos = new HashMap<>();
        jdbc.query("SELECT item_cd, qty FROM st_stock WHERE shop_no = ?", (RowCallbackHandler) rs -> pos.put(rs.getString(1), nzb(rs.getBigDecimal(2))), shop);
        Map<String, BigDecimal> r = new HashMap<>(pos);
        for (Map.Entry<String, BigDecimal[]> e : pending(shop).entrySet()) {
            BigDecimal[] v = e.getValue();
            r.put(e.getKey(), nzb(pos.get(e.getKey())).subtract(v[0].subtract(v[1])).add(v[2]));
        }
        return r;
    }

    @GetMapping("/stat/om/stock.json")
    public void stockJson(HttpServletRequest req, HttpServletResponse res) throws IOException {
        Who w = api(req, res, false);
        if (w == null) return;
        try {
            String shop = shopOf(w, p(req, "shop")), q = p(req, "q");
            boolean all = "Y".equals(p(req, "all"));
            Map<String, BigDecimal> pos = new HashMap<>();
            boolean hasPos = true;
            try {
                jdbc.query("SELECT item_cd, qty FROM st_stock WHERE shop_no = ?", (RowCallbackHandler) rs -> pos.put(rs.getString(1), nzb(rs.getBigDecimal(2))), shop);
            } catch (org.springframework.dao.DataAccessException e) { hasPos = false; }
            Map<String, BigDecimal[]> pend = pending(shop);
            Map<String, BigDecimal> wait = new HashMap<>();
            jdbc.query("SELECT oi.item_cd, SUM(oi.qty) FROM om_order o JOIN om_order_item oi ON oi.ord_id = o.ord_id WHERE o.shop_no = ? AND o.status = 'W' GROUP BY oi.item_cd",
                    (RowCallbackHandler) rs -> wait.put(rs.getString(1), rs.getBigDecimal(2)), shop);
            List<Map<String, Object>> rows = new ArrayList<>();
            jdbc.query("SELECT item_cd, item_nm, IFNULL(opt_nm, ''), IFNULL(barcode, ''), IFNULL(brand_nm, '') FROM om_item WHERE shop_no = ? ORDER BY brand_nm, item_nm, item_cd", (RowCallbackHandler) rs -> {
                String cd = rs.getString(1);
                BigDecimal[] v = pend.getOrDefault(cd, new BigDecimal[]{BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO});
                BigDecimal out = v[0].subtract(v[1]), ret = v[2], wt = nzb(wait.get(cd)), ps = pos.get(cd);
                if (!all && out.signum() == 0 && ret.signum() == 0 && wt.signum() == 0) return;
                if (!q.isEmpty() && !(cd.contains(q) || nz(rs.getString(2)).contains(q) || rs.getString(4).contains(q) || rs.getString(5).contains(q))) return;
                BigDecimal hq = nzb(ps).subtract(out).add(ret);
                rows.add(PosJson.map("item_cd", cd, "brand_nm", rs.getString(5), "item_nm", rs.getString(2), "opt_nm", rs.getString(3), "barcode", rs.getString(4), "pos_qty", ps,
                        "out_qty", out, "ret_qty", ret, "hq_qty", hq, "wait_qty", wt, "avail", hq.subtract(wt)));
            }, shop);
            List<Map<String, Object>> moves = jdbc.queryForList("SELECT m.move_id, CASE m.kind WHEN 'O' THEN '출고' ELSE '반품' END AS kind_nm, m.kind, " +
                    "IFNULL(ml.mall_nm, o.mall_cd) AS mall_nm, o.order_no, m.item_cd, IFNULL(i.item_nm, '') AS item_nm, m.qty, DATE_FORMAT(m.reg_dt, '%Y-%m-%d %H:%i') AS reg_dt, " +
                    "m.pos_yn, DATE_FORMAT(m.pos_dt, '%Y-%m-%d %H:%i') AS pos_dt, IFNULL(m.pos_by, '') AS pos_by FROM om_stock_move m " +
                    "JOIN om_order o ON o.ord_id = m.ord_id LEFT JOIN om_mall ml ON ml.shop_no = o.shop_no AND ml.mall_cd = o.mall_cd " +
                    "LEFT JOIN om_item i ON i.shop_no = m.shop_no AND i.item_cd = m.item_cd WHERE m.shop_no = ? AND (m.pos_yn = 'N' OR m.pos_dt > NOW() - INTERVAL 7 DAY) " +
                    "ORDER BY m.pos_yn, m.move_id DESC LIMIT 3000", shop);
            json(res, 200, PosJson.map("ok", 1, "rows", rows, "moves", moves, "has_pos", hasPos ? 1 : 0));
        } catch (Exception e) { fail(res, e); }
    }

    /** 웹에서 [POS 반영 완료] 표시 (POS 프로그램이 받지 않고 손으로 반영했을 때) */
    @PostMapping("/stat/om/move_done")
    public void moveDone(HttpServletRequest req, HttpServletResponse res) throws IOException {
        Who w = api(req, res, true);
        if (w == null) return;
        try {
            String shop = shopOf(w, p(req, "shop"));
            List<Long> ids = ids(p(req, "ids"));
            if (ids.isEmpty()) throw new IllegalArgumentException("자료를 골라 주세요");
            List<Object> a = new ArrayList<>(Arrays.asList(cut("웹 " + w.id, 20), shop));
            a.addAll(ids);
            int n = jdbc.update("UPDATE om_stock_move SET pos_yn = 'Y', pos_dt = NOW(), pos_by = ? WHERE shop_no = ? AND pos_yn = 'N' AND move_id IN (" + qs(ids.size()) + ")", a.toArray());
            logAct(w.id, "om_move_done", shop + " " + n + "건", req);
            json(res, 200, PosJson.map("ok", 1, "count", n));
        } catch (Exception e) { fail(res, e); }
    }

    // ------------------------------------------------------------ POS 가 받는 재고 반영 자료 (매장번호 · 인증키)
    static final char RS = 0x1e, US = 0x1f;

    /** 인증 : 맞으면 매장번호, 아니면 응답을 쓰고 null */
    String posAuth(Map<String, Object> in, HttpServletResponse res) throws IOException {
        String no = s(in, "shop_no"), who = "api:" + no;
        int wait = AuthGuard.blockedMinutes(who);
        if (wait > 0) { json(res, 200, PosJson.map("ok", 0, "err", "인증키를 여러 번 틀려 " + wait + "분 동안 막혔습니다")); return null; }
        List<String> k = jdbc.queryForList("SELECT api_key FROM pos_shop WHERE shop_no = ? AND om_yn = 'Y'", String.class, no);
        if (k.isEmpty() || !same(k.get(0), s(in, "key"))) {
            AuthGuard.fail(who);
            json(res, 200, PosJson.map("ok", 0, "err", "매장번호 또는 인증키가 맞지 않거나 쇼핑몰 주문관리를 쓰지 않는 매장입니다"));
            return null;
        }
        AuthGuard.ok(who);
        return no;
    }

    /**
     * {"shop_no","key","after":0} → 아직 반영 안 된 자료 (move_id 가 after 보다 큰 것, 최대 2000)
     *   rows : move_id US 구분 (O 출고 / R 반품) US 제품코드 US 수량 (출고 -, 반품 +) US 주문번호 US 쇼핑몰  (줄 RS)
     */
    @PostMapping("/api/om/moves")
    public void apiMoves(HttpServletRequest req, HttpServletResponse res) throws IOException {
        try {
            Map<String, Object> in = PosJson.obj(body(req, 100000));
            String shop = posAuth(in, res);
            if (shop == null) return;
            StringBuilder b = new StringBuilder();
            int[] n = {0};
            jdbc.query("SELECT m.move_id, m.kind, m.item_cd, m.qty, o.order_no, IFNULL(ml.mall_nm, o.mall_cd) FROM om_stock_move m JOIN om_order o ON o.ord_id = m.ord_id " +
                    "LEFT JOIN om_mall ml ON ml.shop_no = o.shop_no AND ml.mall_cd = o.mall_cd WHERE m.shop_no = ? AND m.pos_yn = 'N' AND m.move_id > ? " +
                    "ORDER BY m.move_id LIMIT 2000", (RowCallbackHandler) rs -> {
                        if (b.length() > 0) b.append(RS);
                        for (int i = 1; i <= 6; i++) { if (i > 1) b.append(US); b.append(clean(rs.getString(i))); }
                        n[0]++;
                    }, shop, d(in, "after").longValue());
            json(res, 200, PosJson.map("ok", 1, "rows", b.toString(), "count", n[0], "more", n[0] >= 2000 ? 1 : 0));
        } catch (Exception e) {
            json(res, 200, PosJson.map("ok", 0, "err", "서버 오류 : " + e.getMessage()));
        }
    }

    /** {"shop_no","key","ids":"1,2,3","pos_no":"01"} → POS 재고에 반영했다고 표시 */
    @PostMapping("/api/om/ack")
    public void apiAck(HttpServletRequest req, HttpServletResponse res) throws IOException {
        try {
            Map<String, Object> in = PosJson.obj(body(req, 200000));
            String shop = posAuth(in, res);
            if (shop == null) return;
            List<Long> ids = ids(s(in, "ids"));
            int n = 0;
            if (!ids.isEmpty()) {
                List<Object> a = new ArrayList<>(Arrays.asList(cut("POS " + s(in, "pos_no"), 20), shop));
                a.addAll(ids);
                n = jdbc.update("UPDATE om_stock_move SET pos_yn = 'Y', pos_dt = NOW(), pos_by = ? WHERE shop_no = ? AND pos_yn = 'N' AND move_id IN (" + qs(ids.size()) + ")", a.toArray());
            }
            json(res, 200, PosJson.map("ok", 1, "count", n));
        } catch (Exception e) {
            json(res, 200, PosJson.map("ok", 0, "err", "서버 오류 : " + e.getMessage()));
        }
    }
}
