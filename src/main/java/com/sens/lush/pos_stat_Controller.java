package com.sens.lush;

import static com.sens.lush.util.PosConf.*;

import com.sens.lush.util.PosJson;
import java.io.IOException;
import java.math.BigDecimal;
import java.sql.Date;
import java.time.LocalDate;
import java.util.*;
import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;
import javax.servlet.http.HttpSession;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;

/**
 * 본사 통계 (/stat) : 매장 · 그룹 · 본사 아이디 로그인, 화면 주소, 요약 · 매출 · 매입·매출 대비 자료.
 *   화면은 WEB-INF/pos/stat/*.jsp (PC 는 왼쪽 메뉴, 휴대폰 폭이면 아래 탭).  자료는 *.json 으로 받아 화면에서 그림.
 *   카드 · 매입 · 재고 · 회원은 pos_stat_report_Controller, 알림톡 · 문자는 pos_stat_msg_Controller, 계정은 pos_stat_acct_Controller.
 */
@Controller
public class pos_stat_Controller extends pos_stat_Base {

    /** 정상 영수증 (취소 · 반품 영수증과 취소된 원 영수증 빼고) */
    static final String RCPT = "h.status <> 'R' AND IFNULL(h.cxl_yn, 'N') = 'N'";
    static final String CARD_PAY = "('CD','UP','WC','AL','EZ')";
    /** 매출 구분 보이는 순서 */
    static final List<String> KINDS = Arrays.asList("화장품 · 제품", "의류", "네일 시술", "미용 시술", "피부관리 시술", "회원권 (피부관리)", "회원권 (네일)", "회원권 (미용)");

    // ================================================================== 로그인
    @GetMapping("/stat/login")
    public String loginForm(@RequestParam(value = "kind", defaultValue = "S") String kind, Model m) {
        m.addAttribute("kind", "G".equals(kind) ? "G" : "S");
        return "pos/stat/login";
    }

    @PostMapping("/stat/login")
    public String login(@RequestParam(value = "kind", defaultValue = "S") String kind,
                        @RequestParam(value = "id", defaultValue = "") String id,
                        @RequestParam(value = "pw", defaultValue = "") String pw,
                        @RequestParam(value = "keep", defaultValue = "") String keep,
                        HttpServletRequest req, Model m) {
        id = clean(id);
        m.addAttribute("kind", "G".equals(kind) ? "G" : "S");
        m.addAttribute("id", id);
        String guard = "stat:" + id.toLowerCase() + "@" + req.getRemoteAddr();
        if (AuthGuard.blockedMinutes(guard) > 0) {
            m.addAttribute("err", "여러 번 틀려 잠시 막혔습니다. " + AuthGuard.blockedMinutes(guard) + "분 뒤 다시 해 주세요.");
            return "pos/stat/login";
        }
        List<Map<String, Object>> u = id.isEmpty() ? Collections.<Map<String, Object>>emptyList()
                : jdbc.queryForList("SELECT user_id, kind, pw_hash, fail_cnt, lock_until, lock_until > NOW() AS locked FROM st_user WHERE user_id = ? AND use_yn = 'Y'", id);
        if (!u.isEmpty() && lng(u.get(0).get("locked")) == 1) {
            m.addAttribute("err", "비밀번호를 5번 틀려 10분 동안 잠겼습니다. 잠시 뒤 다시 해 주세요.");
            return "pos/stat/login";
        }
        boolean ok = !u.isEmpty() && checkPw(pw, str(u.get(0).get("pw_hash")));
        if (ok) {
            String k = str(u.get(0).get("kind"));
            // 탭 (매장 / 그룹) 과 아이디 종류가 다르면 안내.  본사 아이디는 어느 탭이든 됨
            if (!"H".equals(k) && !k.equals("G".equals(kind) ? "G" : "S")) {
                m.addAttribute("err", "G".equals(k) ? "그룹 아이디입니다. 위에서 [그룹 아이디] 를 눌러 주세요." : "매장 아이디입니다. 위에서 [매장 아이디] 를 눌러 주세요.");
                return "pos/stat/login";
            }
            AuthGuard.ok(guard);
            jdbc.update("UPDATE st_user SET fail_cnt = 0, lock_until = NULL, last_login_dt = NOW(), last_ip = ? WHERE user_id = ?", cut(req.getRemoteAddr(), 45), id);
            HttpSession old = req.getSession(false);
            if (old != null) old.invalidate();
            HttpSession s = req.getSession(true);
            s.setAttribute("statUser", str(u.get(0).get("user_id")));
            s.setAttribute("statCsrf", newKey());
            s.setMaxInactiveInterval("Y".equals(keep) ? 30 * 24 * 3600 : 8 * 3600);
            logAct(id, "LOGIN", null, req);
            return "redirect:/stat/";
        }
        AuthGuard.fail(guard);
        if (!u.isEmpty()) {
            int fails = (int) lng(u.get(0).get("fail_cnt")) + 1;
            if (fails >= 5) {
                jdbc.update("UPDATE st_user SET fail_cnt = 0, lock_until = DATE_ADD(NOW(), INTERVAL 10 MINUTE) WHERE user_id = ?", id);
                logAct(id, "LOCK", null, req);
            } else {
                jdbc.update("UPDATE st_user SET fail_cnt = ? WHERE user_id = ?", fails, id);
                logAct(id, "FAIL", null, req);
            }
        }
        try { Thread.sleep(700); } catch (InterruptedException ignored) { Thread.currentThread().interrupt(); }
        m.addAttribute("err", "아이디 또는 비밀번호가 맞지 않습니다.");
        return "pos/stat/login";
    }

    @GetMapping("/stat/logout")
    public String logout(HttpServletRequest req) {
        HttpSession s = req.getSession(false);
        if (s != null) s.invalidate();
        return "redirect:/stat/login";
    }

    @GetMapping("/stat/pw")
    public String pwForm(HttpServletRequest req, Model m) {
        Who w = who(req);
        if (w == null) return "redirect:/stat/login";
        model(m, w, req, "pw", "비밀번호 바꾸기");
        m.addAttribute("must", w.mustChg);
        return "pos/stat/pw";
    }

    @PostMapping("/stat/pw")
    public String pwSave(@RequestParam(value = "csrf", defaultValue = "") String csrf,
                         @RequestParam(value = "old", defaultValue = "") String old,
                         @RequestParam(value = "pw1", defaultValue = "") String pw1,
                         @RequestParam(value = "pw2", defaultValue = "") String pw2, HttpServletRequest req, Model m) {
        Who w = who(req);
        if (w == null) return "redirect:/stat/login";
        model(m, w, req, "pw", "비밀번호 바꾸기");
        m.addAttribute("must", w.mustChg);
        if (!same(csrf, String.valueOf(req.getSession().getAttribute("statCsrf")))) { m.addAttribute("err", "화면을 새로 열고 다시 해 주세요"); return "pos/stat/pw"; }
        String hash = jdbc.queryForObject("SELECT pw_hash FROM st_user WHERE user_id = ?", String.class, w.id);
        if (!checkPw(old, hash)) { m.addAttribute("err", "지금 비밀번호가 맞지 않습니다"); return "pos/stat/pw"; }
        if (!pw1.equals(pw2)) { m.addAttribute("err", "새 비밀번호 두 칸이 다릅니다"); return "pos/stat/pw"; }
        if (pw1.equals(old)) { m.addAttribute("err", "지금과 다른 비밀번호로 해 주세요"); return "pos/stat/pw"; }
        String rule = pwRule(pw1, w.id);
        if (rule != null) { m.addAttribute("err", rule); return "pos/stat/pw"; }
        jdbc.update("UPDATE st_user SET pw_hash = ?, must_chg_yn = 'N', pw_chg_dt = NOW() WHERE user_id = ?", hashPw(pw1), w.id);
        logAct(w.id, "PW", null, req);
        return "redirect:/stat/?pw=1";
    }

    // ================================================================== 화면 주소
    @GetMapping({"/stat", "/stat/"})
    public String dash(HttpServletRequest req, Model m) { return page(req, m, "dash", "요약", "dash"); }

    @GetMapping("/stat/sales")
    public String sales(HttpServletRequest req, Model m) {
        // 매장 아이디라도 그룹에 묶여 있으면 같은 그룹 매장 매출을 볼 수 있게 (매장 고르기에 그룹 매장)
        Who w = salesWho(who(req));
        String g = gate(w);
        if (g != null) return g;
        model(m, w, req, "sales", "매출현황");
        if (!w.hq() && !w.group() && w.shops.size() > 1) m.addAttribute("grpSales", true);
        return "pos/stat/sales";
    }

    @GetMapping("/stat/card")
    public String card(HttpServletRequest req, Model m) { return page(req, m, "card", "카드 승인 보고서", "card"); }

    @GetMapping("/stat/pass")
    public String pass(HttpServletRequest req, Model m) { return page(req, m, "pass", "회원권 보고서", "pass"); }

    @GetMapping("/stat/purchase")
    public String purchase(HttpServletRequest req, Model m) { return page(req, m, "purchase", "매입현황", "purchase"); }

    @GetMapping("/stat/stock")
    public String stock(HttpServletRequest req, Model m) { return page(req, m, "stock", "재고현황", "stock"); }

    @GetMapping("/stat/members")
    public String members(HttpServletRequest req, Model m) { return page(req, m, "members", "회원현황", "members"); }

    @GetMapping("/stat/compare")
    public String compare(HttpServletRequest req, Model m) { return page(req, m, "compare", "매입 · 매출 대비", "compare"); }

    @GetMapping("/stat/msg")
    public String msg(HttpServletRequest req, Model m) { return page(req, m, "members", "회원에게 알림톡 · 문자 보내기", "msg"); }

    @GetMapping("/stat/msg/hist")
    public String msgHist(HttpServletRequest req, Model m) { return page(req, m, "members", "알림톡 · 문자 보낸 내역", "msg_hist"); }

    @GetMapping("/stat/msg/count")
    public String msgCount(HttpServletRequest req, Model m) { return page(req, m, "members", "알림톡 · 문자 건수 관리", "msg_count"); }

    @GetMapping("/stat/accounts")
    public String accounts(HttpServletRequest req, Model m) {
        Who w = who(req);
        String g = gate(w);
        if (g != null) return g;
        if (!w.hq()) return "redirect:/stat/";
        model(m, w, req, "accounts", "계정 관리");
        return "pos/stat/accounts";
    }

    String page(HttpServletRequest req, Model m, String menu, String title, String view) {
        Who w = who(req);
        String g = gate(w);
        if (g != null) return g;
        model(m, w, req, menu, title);
        return "pos/stat/" + view;
    }

    // ================================================================== 요약
    @GetMapping("/stat/dash.json")
    public void dashJson(@RequestParam(value = "from", defaultValue = "") String from, @RequestParam(value = "to", defaultValue = "") String to,
                         @RequestParam(value = "shop", defaultValue = "") String shop, HttpServletRequest req, HttpServletResponse res) throws IOException {
        Who w = api(req, res, false);
        if (w == null) return;
        F f;
        try { f = filter(w, from, to, shop); } catch (Denied e) { json(res, 403, PosJson.map("ok", 0, "err", e.getMessage())); return; }
        Map<String, Object> out = new LinkedHashMap<>();
        LocalDate p2 = f.d1.toLocalDate().minusDays(1), p1 = p2.minusDays(f.days() - 1);
        out.put("net", sum("SELECT SUM(h.sale_amt) FROM sale_h h WHERE h.sale_date BETWEEN ? AND ? AND ", f.shops, f.d1, f.d2));
        // 소매 · 도매 (add_ws.sql 후) : 도매 = sale_kind W
        boolean hw = hasWs();
        out.put("hasWs", hw ? 1 : 0);
        if (hw) {
            out.put("netW", sum("SELECT SUM(h.sale_amt) FROM sale_h h WHERE " + WS_ONLY + " AND h.sale_date BETWEEN ? AND ? AND ", f.shops, f.d1, f.d2));
            Date tdy = Date.valueOf(LocalDate.now(KST));
            out.put("todayW", sum("SELECT SUM(h.sale_amt) FROM sale_h h WHERE " + WS_ONLY + " AND h.sale_date BETWEEN ? AND ? AND ", f.shops, tdy, tdy));
        }
        out.put("prev", sum("SELECT SUM(h.sale_amt) FROM sale_h h WHERE h.sale_date BETWEEN ? AND ? AND ", f.shops, Date.valueOf(p1), Date.valueOf(p2)));
        out.put("rcpt", sum("SELECT COUNT(*) FROM sale_h h WHERE " + RCPT + " AND h.sale_date BETWEEN ? AND ? AND ", f.shops, f.d1, f.d2));
        Date today = Date.valueOf(LocalDate.now(KST));
        out.put("today", sum("SELECT SUM(h.sale_amt) FROM sale_h h WHERE h.sale_date BETWEEN ? AND ? AND ", f.shops, today, today));
        out.put("todayRcpt", sum("SELECT COUNT(*) FROM sale_h h WHERE " + RCPT + " AND h.sale_date BETWEEN ? AND ? AND ", f.shops, today, today));
        out.put("buy", safeSum("SELECT SUM(h.in_amt) FROM st_in_h h WHERE h.status = 'N' AND h.in_dt BETWEEN ? AND ? AND ", f.shops, f.d1, f.d2));
        out.put("buyCnt", safeSum("SELECT COUNT(*) FROM st_in_h h WHERE h.status = 'N' AND h.in_dt BETWEEN ? AND ? AND ", f.shops, f.d1, f.d2));
        out.put("mem", safeSum("SELECT COUNT(*) FROM st_member h WHERE ", f.shops));
        out.put("dormant", safeSum("SELECT COUNT(*) FROM st_member h WHERE h.dormant_yn = 'Y' AND ", f.shops));
        out.put("memNew", safeSum("SELECT COUNT(*) FROM st_member h WHERE h.join_dt BETWEEN ? AND ? AND ", f.shops, f.d1, f.d2));
        // 일별
        List<Object> args = new ArrayList<>(Arrays.asList(f.d1, f.d2));
        String w1 = inList("h.shop_no", f.shops, args);
        // 일별 : [날짜, 순매출, (도매)]
        out.put("daily", jdbc.query("SELECT h.sale_date, SUM(h.sale_amt)" + (hw ? ", SUM(CASE WHEN " + WS_ONLY + " THEN h.sale_amt ELSE 0 END)" : ", 0") +
                " FROM sale_h h WHERE h.sale_date BETWEEN ? AND ? AND " + w1 +
                " GROUP BY h.sale_date ORDER BY h.sale_date", (rs, i) -> Arrays.<Object>asList(String.valueOf(rs.getDate(1)), rs.getBigDecimal(2), rs.getBigDecimal(3)), args.toArray()));
        // 매장별
        out.put("shops", jdbc.query("SELECT h.shop_no, MAX(s.shop_nm), SUM(h.sale_amt) FROM sale_h h LEFT JOIN pos_shop s ON s.shop_no = h.shop_no " +
                "WHERE h.sale_date BETWEEN ? AND ? AND " + w1 + " GROUP BY h.shop_no ORDER BY SUM(h.sale_amt) DESC",
                (rs, i) -> Arrays.<Object>asList(rs.getString(1), rs.getString(2), rs.getBigDecimal(3)), args.toArray()));
        // 알림 : 전송이 끊긴 매장, 마감 대사가 다른 날, 품절
        List<Map<String, Object>> alerts = new ArrayList<>();
        List<Object> a2 = new ArrayList<>();
        String w2 = inList("shop_no", f.shops, a2);
        for (Map<String, Object> r : jdbc.queryForList("SELECT shop_nm, DATE_FORMAT(last_send_dt, '%m-%d %H:%i') AS t, DATEDIFF(NOW(), last_send_dt) AS dd " +
                "FROM pos_shop WHERE " + w2 + " AND (last_send_dt IS NULL OR last_send_dt < DATE_SUB(NOW(), INTERVAL 1 DAY)) ORDER BY last_send_dt", a2.toArray()))
            alerts.add(PosJson.map("lv", "red", "t", str(r.get("shop_nm")) + " 마지막 전송 " + (r.get("t") == null ? "없음" : r.get("t") + " (" + r.get("dd") + "일 전)")));
        List<Object> a3 = new ArrayList<Object>(Arrays.asList(f.d1, f.d2));
        String w3 = inList("c.shop_no", f.shops, a3);
        for (Map<String, Object> r : jdbc.queryForList("SELECT s.shop_nm, c.sale_date, c.pos_amt - c.srv_amt AS diff FROM close_log c JOIN pos_shop s ON s.shop_no = c.shop_no " +
                "WHERE c.match_yn = 'N' AND c.sale_date BETWEEN ? AND ? AND " + w3 + " ORDER BY c.sale_date DESC LIMIT 5", a3.toArray()))
            alerts.add(PosJson.map("lv", "red", "t", str(r.get("shop_nm")) + " " + r.get("sale_date") + " 마감 금액이 서버와 " + String.format("%,d", lng(r.get("diff"))) + "원 다름"));
        try {
            List<Object> a4 = new ArrayList<>();
            String w4 = inList("k.shop_no", f.shops, a4);
            Map<String, Object> st = jdbc.queryForMap("SELECT SUM(CASE WHEN k.qty <= 0 THEN 1 ELSE 0 END) AS o, SUM(CASE WHEN k.qty BETWEEN 1 AND 2 THEN 1 ELSE 0 END) AS l " +
                    "FROM st_stock k JOIN st_item i ON i.shop_no = k.shop_no AND i.item_cd = k.item_cd WHERE i.sale_yn = 'Y' AND IFNULL(i.item_kind, 'P') NOT IN ('S','O') AND " + w4, a4.toArray());
            if (lng(st.get("o")) + lng(st.get("l")) > 0)
                alerts.add(PosJson.map("lv", "amber", "t", "품절 " + lng(st.get("o")) + " · 재고 부족 (1~2개) " + lng(st.get("l")) + " 품목", "href", "stock?filter=out"));
        } catch (Exception ignored) { }
        out.put("alerts", alerts);
        // 매출 구분 (줄 금액 기준)
        try {
            List<Object> a5 = new ArrayList<Object>(Arrays.asList(f.d1, f.d2));
            String w5 = inList("d.shop_no", f.shops, a5);
            out.put("kinds", jdbc.query("SELECT " + KIND + " AS kd, SUM(d.amt) FROM sale_d d JOIN sale_h h ON h.shop_no = d.shop_no AND h.sale_no = d.sale_no" +
                    KIND_JOIN + " WHERE h.sale_date BETWEEN ? AND ? AND " + w5 + " GROUP BY kd ORDER BY SUM(d.amt) DESC",
                    (rs, i) -> Arrays.<Object>asList(rs.getString(1), rs.getBigDecimal(2)), a5.toArray()));
        } catch (Exception e) {
            out.put("kinds", Collections.emptyList());
        }
        out.put("from", f.from);
        out.put("to", f.to);
        out.put("ok", 1);
        json(res, 200, out);
    }

    // ================================================================== 매출
    @GetMapping("/stat/sales.json")
    public void salesJson(@RequestParam(value = "view", defaultValue = "daily") String view,
                          @RequestParam(value = "from", defaultValue = "") String from, @RequestParam(value = "to", defaultValue = "") String to,
                          @RequestParam(value = "shop", defaultValue = "") String shop, HttpServletRequest req, HttpServletResponse res) throws IOException {
        Who w = salesWho(api(req, res, false));   // 그룹에 묶인 매장은 같은 그룹 매출도
        if (w == null) return;
        F f;
        try { f = filter(w, from, to, shop); } catch (Denied e) { json(res, 403, PosJson.map("ok", 0, "err", e.getMessage())); return; }
        List<Object> args = new ArrayList<Object>(Arrays.asList(f.d1, f.d2));
        String sw = " AND " + inList("h.shop_no", f.shops, args);
        // 소매 · 도매 구분 (add_ws.sql 후) : sk = R 소매만 / W 도매만 / 빈 값 전체
        boolean hw = hasWs();
        String sk = nz(req.getParameter("sk"));
        if (hw && "R".equals(sk)) sw += " AND " + RT_ONLY;
        else if (hw && "W".equals(sk)) sw += " AND " + WS_ONLY;
        String rw = hw ? ", SUM(CASE WHEN " + RT_ONLY + " THEN h.sale_amt ELSE 0 END), SUM(CASE WHEN " + WS_ONLY + " THEN h.sale_amt ELSE 0 END)" : "";
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("hasWs", hw ? 1 : 0);
        Map<String, Object> k = jdbc.queryForMap("SELECT SUM(h.sale_amt) AS net, SUM(h.tot_amt) AS gross, SUM(h.disc_amt) AS disc, SUM(h.use_point) AS pt, " +
                "SUM(CASE WHEN " + RCPT + " THEN 1 ELSE 0 END) AS rcpt, SUM(CASE WHEN h.status = 'R' THEN 1 ELSE 0 END) AS ret, " +
                "SUM(CASE WHEN h.status = 'R' THEN h.sale_amt ELSE 0 END) AS ret_amt" + (hasCost() ? ", SUM(h.inamt) AS cost" : "") +
                (hw ? ", SUM(CASE WHEN " + RT_ONLY + " THEN h.sale_amt ELSE 0 END) AS net_r, SUM(CASE WHEN " + WS_ONLY + " THEN h.sale_amt ELSE 0 END) AS net_w" : "") +
                " FROM sale_h h WHERE h.sale_date BETWEEN ? AND ?" + sw, args.toArray());
        out.put("kpi", k);
        out.put("hasCost", hasCost() ? 1 : 0);
        // 회원 실적 : 조회 기간 (from ~ to) 동안 회원별 순매출 · 방문 (영수증) · 객단가.  문자 보내기에 회원번호를 넘김
        if ("perf".equals(view)) {
            boolean full = w.hq() || w.memDl;   // [회원 명단 · 메시지] 권한이 없으면 이름 · 휴대폰 가림
            // 검색 옵션 : 기간실적금액 amt1 ~ amt2 (빈 값이면 제한 없음)
            String a1 = nz(req.getParameter("amt1")).replaceAll("[^0-9-]", ""), a2 = nz(req.getParameter("amt2")).replaceAll("[^0-9-]", "");
            StringBuilder hv = new StringBuilder(" HAVING (SUM(h.sale_amt) <> 0 OR SUM(CASE WHEN " + RCPT + " THEN 1 ELSE 0 END) > 0)");
            List<Object> pa = new ArrayList<>(args);
            try {
                if (!a1.isEmpty()) { hv.append(" AND SUM(h.sale_amt) >= ?"); pa.add(new BigDecimal(a1)); }
                if (!a2.isEmpty()) { hv.append(" AND SUM(h.sale_amt) <= ?"); pa.add(new BigDecimal(a2)); }
            } catch (NumberFormatException e) {
                json(res, 200, PosJson.map("ok", 0, "err", "기간실적금액을 숫자로 넣어 주세요"));
                return;
            }
            List<Map<String, Object>> rs;
            try {
                rs = jdbc.queryForList("SELECT h.shop_no, h.mem_no, MAX(IFNULL(g.grade_nm, m.grade_cd)) AS gnm, MAX(IFNULL(m.mem_nm, '')) AS nm, " +
                        "MAX(CASE WHEN m.birth_dt IS NOT NULL THEN DATE_FORMAT(m.birth_dt, '%Y-%m-%d') WHEN LENGTH(m.birth_md) = 4 THEN CONCAT(LEFT(m.birth_md, 2), '-', RIGHT(m.birth_md, 2)) ELSE '' END) AS birth, " +
                        "MAX(IFNULL(m.hp, '')) AS hp, SUM(h.sale_amt) AS amt, SUM(CASE WHEN " + RCPT + " THEN 1 ELSE 0 END) AS visit, " +
                        "MAX(CASE WHEN m.hp REGEXP '^01[0-9]{8,9}$' THEN 1 ELSE 0 END) AS hpok, MAX(IFNULL(m.mkt_yn, 'N')) AS mkt " +
                        "FROM sale_h h LEFT JOIN st_member m ON m.shop_no = h.shop_no AND m.mem_no = h.mem_no " +
                        "LEFT JOIN st_grade g ON g.shop_no = m.shop_no AND g.grade_cd = m.grade_cd " +
                        "WHERE h.mem_no IS NOT NULL AND h.mem_no <> '' AND h.mem_no <> '999999999999' AND h.sale_date BETWEEN ? AND ?" + sw +   // 999999999999 = 비회원 (임시 회원번호) 제외
                        " GROUP BY h.shop_no, h.mem_no" + hv + " ORDER BY SUM(h.sale_amt) DESC LIMIT 3000", pa.toArray());
            } catch (org.springframework.dao.DataAccessException e) {
                json(res, 200, PosJson.map("ok", 0, "err", "회원 표가 없습니다. sql/add_stat.sql 을 실행하고 [통계 자료 다시 만들기] 를 눌러 주세요."));
                return;
            }
            List<Object> rows = new ArrayList<>();
            for (Map<String, Object> r : rs) {
                String nm = String.valueOf(r.get("nm")), hp = String.valueOf(r.get("hp"));
                BigDecimal amt = (BigDecimal) r.get("amt");
                long vis = ((Number) r.get("visit")).longValue();
                rows.add(PosJson.map("shop", r.get("shop_no"), "no", r.get("mem_no"), "grade", r.get("gnm"), "nm", full ? nm : maskNm(nm),
                        "birth", r.get("birth"), "hp", full ? hp : maskHp(hp), "amt", amt, "visit", vis,
                        "avg", vis == 0 || amt == null ? BigDecimal.ZERO : amt.divide(BigDecimal.valueOf(vis), 0, java.math.RoundingMode.HALF_UP),
                        "hpok", r.get("hpok"), "mkt", r.get("mkt")));
            }
            logAct(w.id, "STAT", "회원 실적 " + f.d1 + "~" + f.d2 + " " + rows.size() + "명", req);
            out.put("perf", rows);
            out.put("from", String.valueOf(f.d1));
            out.put("to", String.valueOf(f.d2));
            out.put("full", full ? 1 : 0);
            out.put("send", full ? 1 : 0);
            out.put("ok", 1);
            json(res, 200, out);
            return;
        }
        // 월별 × 판매사원 · 브랜드 · 여행사 : 줄 = 이름, 칸 = 월
        if ("monuser".equals(view) || "monbrand".equals(view) || "monagency".equals(view)) {
            String q;
            String what;
            if ("monuser".equals(view)) {
                what = "판매사원";
                q = "SELECT DATE_FORMAT(h.sale_date, '%Y-%m') AS m, CONCAT(IFNULL(MAX(s.shop_nm), h.shop_no), ' · ', IFNULL(h.user_id, '-')) AS k, SUM(h.sale_amt) " +
                    "FROM sale_h h LEFT JOIN pos_shop s ON s.shop_no = h.shop_no WHERE h.sale_date BETWEEN ? AND ?" + sw + " GROUP BY m, h.shop_no, h.user_id";
            } else if ("monbrand".equals(view)) {
                what = "브랜드";
                q = "SELECT DATE_FORMAT(h.sale_date, '%Y-%m') AS m, COALESCE(d.brand_nm, d.brand_cd, '(없음)') AS k, SUM(d.amt) FROM sale_d d " +
                    "JOIN sale_h h ON h.shop_no = d.shop_no AND h.sale_no = d.sale_no WHERE h.sale_date BETWEEN ? AND ?" + sw + " GROUP BY m, k";
            } else {
                what = "여행사";
                q = "SELECT DATE_FORMAT(h.sale_date, '%Y-%m') AS m, COALESCE(h.agency_nm, h.agency_cd, '(여행사 없음)') AS k, SUM(h.sale_amt) FROM sale_h h " +
                    "WHERE h.team_no IS NOT NULL AND h.team_no <> '' AND h.sale_date BETWEEN ? AND ?" + sw + " GROUP BY m, k";
            }
            final Map<String, Map<String, BigDecimal>> piv = new HashMap<>();
            final Map<String, BigDecimal> tot = new HashMap<>();
            jdbc.query(q, (org.springframework.jdbc.core.RowCallbackHandler) rs -> {
                BigDecimal v = nz0(rs.getBigDecimal(3));
                piv.computeIfAbsent(rs.getString(2), k2 -> new HashMap<>()).merge(rs.getString(1), v, BigDecimal::add);
                tot.merge(rs.getString(2), v, BigDecimal::add);
            }, args.toArray());
            List<String> months = new ArrayList<>();
            for (LocalDate x = f.d1.toLocalDate().withDayOfMonth(1); !x.isAfter(f.d2.toLocalDate()); x = x.plusMonths(1)) months.add(x.toString().substring(0, 7));
            List<String> keys = new ArrayList<>(tot.keySet());
            keys.sort((x, y) -> tot.get(y).compareTo(tot.get(x)));
            BigDecimal all = BigDecimal.ZERO;
            for (BigDecimal v : tot.values()) all = all.add(v);
            List<Map<String, Object>> cols = new ArrayList<>();
            cols.add(PosJson.map("t", what, "n", 0));
            for (String m2 : months) cols.add(PosJson.map("t", m2, "n", 1));
            cols.add(PosJson.map("t", "합계", "n", 1));
            cols.add(PosJson.map("t", "비율", "n", 0));
            List<List<Object>> rows = new ArrayList<>();
            for (String k2 : keys) {
                List<Object> r = new ArrayList<>();
                r.add(k2);
                for (String m2 : months) r.add(piv.get(k2).getOrDefault(m2, BigDecimal.ZERO));
                r.add(tot.get(k2));
                r.add(all.signum() == 0 ? "" : tot.get(k2).multiply(new BigDecimal(100)).divide(all, 1, java.math.RoundingMode.HALF_UP) + "%");
                rows.add(r);
            }
            // 그래프 : 상위 8 + 기타 (월별로 쌓음)
            List<Map<String, Object>> series = new ArrayList<>();
            List<BigDecimal> etc = new ArrayList<>();
            for (int i = 0; i < months.size(); i++) etc.add(BigDecimal.ZERO);
            for (int i = 0; i < keys.size(); i++) {
                List<BigDecimal> v = new ArrayList<>();
                for (String m2 : months) v.add(piv.get(keys.get(i)).getOrDefault(m2, BigDecimal.ZERO));
                if (i < 8) series.add(PosJson.map("name", keys.get(i), "v", v));
                else for (int j = 0; j < v.size(); j++) etc.set(j, etc.get(j).add(v.get(j)));
            }
            if (keys.size() > 8) series.add(PosJson.map("name", "기타 " + (keys.size() - 8) + "개", "v", etc));
            out.put("table", PosJson.map("cols", cols, "rows", rows));
            out.put("months", months);
            out.put("series", series);
            out.put("chart", "piv");
            out.put("ok", 1);
            json(res, 200, out);
            return;
        }
        // 일별 · 월별 × 매출 구분 (줄 금액) : 가로로 펼친 표
        if ("daykind".equals(view) || "monkind".equals(view)) {
            boolean day = "daykind".equals(view);
            String g = day ? "h.sale_date" : "DATE_FORMAT(h.sale_date, '%Y-%m')";
            final Map<String, Map<String, BigDecimal>> piv = new TreeMap<>(Comparator.reverseOrder());
            final Map<String, BigDecimal> tot = new HashMap<>();
            try {
                jdbc.query("SELECT " + g + " AS g, " + KIND + " AS kd, SUM(d.amt) FROM sale_d d JOIN sale_h h ON h.shop_no = d.shop_no AND h.sale_no = d.sale_no" +
                        KIND_JOIN + " WHERE h.sale_date BETWEEN ? AND ?" + sw + " GROUP BY g, kd",
                        (org.springframework.jdbc.core.RowCallbackHandler) rs -> {
                            BigDecimal v = nz0(rs.getBigDecimal(3));
                            piv.computeIfAbsent(rs.getString(1), k2 -> new HashMap<>()).put(rs.getString(2), v);
                            tot.merge(rs.getString(2), v, BigDecimal::add);
                        }, args.toArray());
            } catch (org.springframework.dao.DataAccessException e) {
                json(res, 200, PosJson.map("ok", 0, "err", "매출 구분 표가 없습니다. sql/add_stat2.sql 을 실행하고 [통계 자료 다시 만들기] 를 눌러 주세요."));
                return;
            }
            List<String> kinds = new ArrayList<>();
            for (String k2 : KINDS) if (tot.containsKey(k2) && tot.get(k2).signum() != 0) kinds.add(k2);
            for (String k2 : tot.keySet()) if (!kinds.contains(k2) && tot.get(k2).signum() != 0) kinds.add(k2);
            List<Map<String, Object>> cols = new ArrayList<>();
            cols.add(PosJson.map("t", day ? "날짜" : "월", "n", 0));
            for (String k2 : kinds) cols.add(PosJson.map("t", k2, "n", 1));
            cols.add(PosJson.map("t", "합계", "n", 1));
            List<List<Object>> rows = new ArrayList<>();
            for (Map.Entry<String, Map<String, BigDecimal>> e : piv.entrySet()) {
                List<Object> r = new ArrayList<>();
                r.add(e.getKey());
                BigDecimal sum = BigDecimal.ZERO;
                for (String k2 : kinds) { BigDecimal v = e.getValue().getOrDefault(k2, BigDecimal.ZERO); r.add(v); sum = sum.add(v); }
                r.add(sum);
                rows.add(r);
            }
            out.put("table", PosJson.map("cols", cols, "rows", rows));
            out.put("kinds", kinds);
            out.put("chart", "stack");
            out.put("ok", 1);
            json(res, 200, out);
            return;
        }
        String sql, chart = "bar";
        String[] hd;
        int[] num;   // 0 글자, 1 숫자(합계), 2 숫자(합계 안 냄), 3 % (합계 안 냄)
        String nets = "SUM(h.sale_amt)", rc = "SUM(CASE WHEN " + RCPT + " THEN 1 ELSE 0 END)";
        // 판매원가 · 매출이익 · 이익률 (add_salecost.sql 후).  POS 패치 36 전 매출은 원가 0
        boolean hc = hasCost();
        String cost = hc ? ", SUM(h.inamt), " + nets + " - SUM(h.inamt), ROUND((" + nets + " - SUM(h.inamt)) * 100 / NULLIF(" + nets + ", 0), 2)" : "";
        switch (view) {
            case "monthly":
                sql = "SELECT DATE_FORMAT(h.sale_date, '%Y-%m'), " + rc + ", SUM(h.tot_amt), SUM(h.disc_amt), " + nets + ", ROUND(" + nets + " / NULLIF(" + rc + ", 0)) " +
                        "FROM sale_h h WHERE h.sale_date BETWEEN ? AND ?" + sw + " GROUP BY 1 ORDER BY 1";
                hd = new String[]{"월", "영수증", "정상가", "할인", "순매출", "객단가"}; num = new int[]{0, 1, 1, 1, 1, 2}; chart = "bar";
                if (hc) { sql = sql.replace(" FROM sale_h h WHERE", cost + " FROM sale_h h WHERE"); hd = plus(hd); num = plus(num); }
                if (hw) { sql = sql.replace(" FROM sale_h h WHERE", rw + " FROM sale_h h WHERE"); hd = plusWs(hd); num = plusWs(num); }
                break;
            case "shop":
                sql = "SELECT CONCAT(h.shop_no, ' ', IFNULL(MAX(s.shop_nm), '')), " + rc + ", SUM(h.tot_amt), SUM(h.disc_amt), " + nets + ", ROUND(" + nets + " / NULLIF(" + rc + ", 0)), " +
                        "SUM(CASE WHEN h.status = 'R' THEN 1 ELSE 0 END) FROM sale_h h LEFT JOIN pos_shop s ON s.shop_no = h.shop_no WHERE h.sale_date BETWEEN ? AND ?" + sw +
                        " GROUP BY h.shop_no ORDER BY " + nets + " DESC";
                hd = new String[]{"매장", "영수증", "정상가", "할인", "순매출", "객단가", "취소·반품"}; num = new int[]{0, 1, 1, 1, 1, 2, 1}; chart = "hbar";
                if (hc) { sql = sql.replace(" FROM sale_h h LEFT JOIN pos_shop", cost + " FROM sale_h h LEFT JOIN pos_shop"); hd = plus(hd); num = plus(num); }
                if (hw) { sql = sql.replace(" FROM sale_h h LEFT JOIN pos_shop", rw + " FROM sale_h h LEFT JOIN pos_shop"); hd = plusWs(hd); num = plusWs(num); }
                break;
            case "hour":
                sql = "SELECT CONCAT(LPAD(HOUR(h.sale_dt), 2, '0'), '시'), " + rc + ", " + nets + ", ROUND(" + nets + " / NULLIF(" + rc + ", 0)) " +
                        "FROM sale_h h WHERE h.sale_date BETWEEN ? AND ?" + sw + " GROUP BY 1 ORDER BY 1";
                hd = new String[]{"시간", "영수증", "순매출", "객단가"}; num = new int[]{0, 1, 1, 2};
                break;
            case "weekday":
                sql = "SELECT ELT(DAYOFWEEK(h.sale_date), '1 일', '2 월', '3 화', '4 수', '5 목', '6 금', '7 토'), COUNT(DISTINCT h.sale_date), " + rc + ", " + nets +
                        ", ROUND(" + nets + " / NULLIF(COUNT(DISTINCT h.sale_date), 0)) FROM sale_h h WHERE h.sale_date BETWEEN ? AND ?" + sw + " GROUP BY 1 ORDER BY 1";
                hd = new String[]{"요일", "날 수", "영수증", "순매출", "하루 평균"}; num = new int[]{0, 2, 1, 1, 2};
                break;
            case "item":
                sql = "SELECT d.item_cd, MAX(d.item_nm), MAX(IFNULL(d.brand_nm, d.brand_cd)), SUM(d.qty), SUM(d.amt), SUM(d.disc_amt) FROM sale_d d " +
                        "JOIN sale_h h ON h.shop_no = d.shop_no AND h.sale_no = d.sale_no WHERE h.sale_date BETWEEN ? AND ?" + sw +
                        " GROUP BY d.item_cd, CASE WHEN d.item_cd = '0' THEN d.item_nm ELSE '' END ORDER BY SUM(d.amt) DESC LIMIT 500";   // 임의 판매 (코드 0) 는 품명마다
                hd = new String[]{"바코드", "상품명", "브랜드", "수량", "금액", "할인"}; num = new int[]{0, 0, 0, 1, 1, 1}; chart = "hbar";
                if (hc) {
                    sql = sql.replace(", SUM(d.disc_amt) FROM sale_d d", ", SUM(d.disc_amt), SUM(d.inprice * d.qty), SUM(d.amt) - SUM(d.inprice * d.qty), " +
                            "ROUND((SUM(d.amt) - SUM(d.inprice * d.qty)) * 100 / NULLIF(SUM(d.amt), 0), 2) FROM sale_d d");
                    hd = plus(hd); num = plus(num);
                }
                break;
            case "brand":
                sql = "SELECT COALESCE(d.brand_nm, d.brand_cd, '(없음)'), COUNT(DISTINCT d.item_cd), SUM(d.qty), SUM(d.amt) FROM sale_d d " +
                        "JOIN sale_h h ON h.shop_no = d.shop_no AND h.sale_no = d.sale_no WHERE h.sale_date BETWEEN ? AND ?" + sw +
                        " GROUP BY 1 ORDER BY SUM(d.amt) DESC";
                hd = new String[]{"브랜드", "상품 수", "수량", "금액"}; num = new int[]{0, 2, 1, 1}; chart = "hbar";
                break;
            case "pay":
                sql = "SELECT p.pay_type, COUNT(DISTINCT p.shop_no, p.sale_no), SUM(p.amt) FROM sale_pay p JOIN sale_h h ON h.shop_no = p.shop_no AND h.sale_no = p.sale_no " +
                        "WHERE h.sale_date BETWEEN ? AND ?" + sw + " GROUP BY p.pay_type ORDER BY SUM(p.amt) DESC";
                hd = new String[]{"결제수단", "영수증", "금액"}; num = new int[]{0, 1, 1}; chart = "hbar";
                break;
            case "user":
                sql = "SELECT CONCAT(IFNULL(MAX(s.shop_nm), h.shop_no), ' · ', IFNULL(h.user_id, '-')), " + rc + ", " + nets + ", ROUND(" + nets + " / NULLIF(" + rc + ", 0)) " +
                        "FROM sale_h h LEFT JOIN pos_shop s ON s.shop_no = h.shop_no WHERE h.sale_date BETWEEN ? AND ?" + sw + " GROUP BY h.shop_no, h.user_id ORDER BY " + nets + " DESC";
                hd = new String[]{"판매사원", "영수증", "순매출", "객단가"}; num = new int[]{0, 1, 1, 2}; chart = "hbar";
                break;
            case "cust":
                sql = "SELECT CASE h.cust_type WHEN 'F' THEN '외국인' WHEN 'T' THEN '단체' ELSE '국내' END, " + rc + ", " + nets + ", ROUND(" + nets + " / NULLIF(" + rc + ", 0)), " +
                        "COUNT(DISTINCT CASE WHEN h.mem_no <> '' THEN h.mem_no END) FROM sale_h h WHERE h.sale_date BETWEEN ? AND ?" + sw + " GROUP BY 1 ORDER BY " + nets + " DESC";
                hd = new String[]{"손님 구분", "영수증", "순매출", "객단가", "회원 수"}; num = new int[]{0, 1, 1, 2, 2}; chart = "hbar";
                break;
            case "kind":
                sql = "SELECT " + KIND + " AS kd, COUNT(DISTINCT d.shop_no, d.sale_no), SUM(d.qty), SUM(d.amt) FROM sale_d d " +
                        "JOIN sale_h h ON h.shop_no = d.shop_no AND h.sale_no = d.sale_no" + KIND_JOIN + " WHERE h.sale_date BETWEEN ? AND ?" + sw +
                        " GROUP BY kd ORDER BY SUM(d.amt) DESC";
                hd = new String[]{"매출 구분", "영수증", "수량", "금액"}; num = new int[]{0, 2, 1, 1}; chart = "hbar";
                break;
            case "guide":
                sql = "SELECT COALESCE(h.agency_nm, h.agency_cd, '(없음)'), COALESCE(h.guide_nm, h.guide_cd, ''), COUNT(DISTINCT h.shop_no, h.team_no), " + rc + ", " + nets + " " +
                        "FROM sale_h h WHERE h.team_no IS NOT NULL AND h.team_no <> '' AND h.sale_date BETWEEN ? AND ?" + sw + " GROUP BY 1, 2 ORDER BY " + nets + " DESC";
                hd = new String[]{"여행사", "가이드", "팀", "영수증", "순매출"}; num = new int[]{0, 0, 1, 1, 1}; chart = "hbar";
                break;
            default:
                view = "daily";
                sql = "SELECT h.sale_date, " + rc + ", SUM(CASE WHEN h.status = 'R' THEN 1 ELSE 0 END), SUM(h.tot_amt), SUM(h.disc_amt), " + nets + ", ROUND(" + nets + " / NULLIF(" + rc + ", 0)) " +
                        "FROM sale_h h WHERE h.sale_date BETWEEN ? AND ?" + sw + " GROUP BY h.sale_date ORDER BY h.sale_date DESC";
                hd = new String[]{"날짜", "영수증", "취소·반품", "정상가", "할인", "순매출", "객단가"}; num = new int[]{0, 1, 1, 1, 1, 1, 2}; chart = "line";
                if (hc) { sql = sql.replace(" FROM sale_h h WHERE", cost + " FROM sale_h h WHERE"); hd = plus(hd); num = plus(num); }
                if (hw) { sql = sql.replace(" FROM sale_h h WHERE", rw + " FROM sale_h h WHERE"); hd = plusWs(hd); num = plusWs(num); }
        }
        final String v = view;
        try {
            out.put("table", table(sql, args, hd, num, v.equals("pay") ? 0 : -1));
        } catch (org.springframework.dao.DataAccessException e) {
            json(res, 200, PosJson.map("ok", 0, "err", "매출 구분 표가 없습니다. sql/add_stat2.sql 을 실행하고 [통계 자료 다시 만들기] 를 눌러 주세요."));
            return;
        }
        out.put("chart", chart);
        // 그래프 값 : 첫 칸 이름, 금액 칸
        int amtCol = "kind".equals(v) ? 3 : "item".equals(v) ? 4 : "brand".equals(v) ? 3 : "pay".equals(v) ? 2 : "hour".equals(v) || "user".equals(v) || "cust".equals(v) ? 2
                : "weekday".equals(v) ? 3 : "guide".equals(v) ? 4 : "monthly".equals(v) || "shop".equals(v) ? 4 : 5;
        out.put("amtCol", amtCol);
        out.put("ok", 1);
        json(res, 200, out);
    }

    // ================================================================== 매입 · 매출 대비
    @GetMapping("/stat/compare.json")
    public void compareJson(@RequestParam(value = "from", defaultValue = "") String from, @RequestParam(value = "to", defaultValue = "") String to,
                            @RequestParam(value = "shop", defaultValue = "") String shop, HttpServletRequest req, HttpServletResponse res) throws IOException {
        Who w = api(req, res, false);
        if (w == null) return;
        F f;
        try { f = filter(w, from, to, shop); } catch (Denied e) { json(res, 403, PosJson.map("ok", 0, "err", e.getMessage())); return; }
        Map<String, Object> out = new LinkedHashMap<>();
        // 12개월 (끝 날짜가 든 달까지)
        LocalDate end = f.d2.toLocalDate().withDayOfMonth(1).plusMonths(1).minusDays(1), beg = end.withDayOfMonth(1).minusMonths(11);
        Map<String, BigDecimal[]> mon = new LinkedHashMap<>();
        for (LocalDate x = beg; !x.isAfter(end); x = x.plusMonths(1)) mon.put(x.toString().substring(0, 7), new BigDecimal[]{BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO});
        List<Object> a = new ArrayList<Object>(Arrays.asList(Date.valueOf(beg), Date.valueOf(end)));
        String sw = inList("h.shop_no", f.shops, a);
        jdbc.query("SELECT DATE_FORMAT(h.sale_date, '%Y-%m'), SUM(h.sale_amt) FROM sale_h h WHERE h.sale_date BETWEEN ? AND ? AND " + sw + " GROUP BY 1",
                (org.springframework.jdbc.core.RowCallbackHandler) rs -> { BigDecimal[] b = mon.get(rs.getString(1)); if (b != null) b[0] = rs.getBigDecimal(2); }, a.toArray());
        boolean stat = true;
        try {
            jdbc.query("SELECT DATE_FORMAT(h.in_dt, '%Y-%m'), SUM(h.in_amt) FROM st_in_h h WHERE h.status = 'N' AND h.in_dt BETWEEN ? AND ? AND " + sw + " GROUP BY 1",
                    (org.springframework.jdbc.core.RowCallbackHandler) rs -> { BigDecimal[] b = mon.get(rs.getString(1)); if (b != null) b[1] = rs.getBigDecimal(2); }, a.toArray());
            jdbc.query("SELECT DATE_FORMAT(h.sale_date, '%Y-%m'), SUM(d.qty * IFNULL(i.cost, 0)) FROM sale_d d JOIN sale_h h ON h.shop_no = d.shop_no AND h.sale_no = d.sale_no " +
                    "LEFT JOIN st_item i ON i.shop_no = d.shop_no AND i.item_cd = d.item_cd WHERE h.sale_date BETWEEN ? AND ? AND " + sw + " GROUP BY 1",
                    (org.springframework.jdbc.core.RowCallbackHandler) rs -> { BigDecimal[] b = mon.get(rs.getString(1)); if (b != null) b[2] = rs.getBigDecimal(2); }, a.toArray());
        } catch (Exception e) {
            stat = false;
        }
        List<List<Object>> ml = new ArrayList<>();
        for (Map.Entry<String, BigDecimal[]> e : mon.entrySet()) ml.add(Arrays.<Object>asList(e.getKey(), nz0(e.getValue()[0]), nz0(e.getValue()[1]), nz0(e.getValue()[2])));
        out.put("months", ml);
        // 매장별 (기간)
        List<Object> b = new ArrayList<Object>(Arrays.asList(f.d1, f.d2));
        String sb = inList("s.shop_no", f.shops, b);
        List<Object> b2 = new ArrayList<Object>();
        b2.addAll(Arrays.asList(f.d1, f.d2, f.d1, f.d2, f.d1, f.d2));
        b2.addAll(b.subList(2, b.size()));
        String q = "SELECT CONCAT(s.shop_no, ' ', s.shop_nm), " +
                "(SELECT SUM(h.sale_amt) FROM sale_h h WHERE h.shop_no = s.shop_no AND h.sale_date BETWEEN ? AND ?), " +
                (stat ? "(SELECT SUM(x.in_amt) FROM st_in_h x WHERE x.shop_no = s.shop_no AND x.status = 'N' AND x.in_dt BETWEEN ? AND ?), " +
                        "(SELECT SUM(d.qty * IFNULL(i.cost, 0)) FROM sale_d d JOIN sale_h h ON h.shop_no = d.shop_no AND h.sale_no = d.sale_no " +
                        "LEFT JOIN st_item i ON i.shop_no = d.shop_no AND i.item_cd = d.item_cd WHERE d.shop_no = s.shop_no AND h.sale_date BETWEEN ? AND ?) "
                      : "? IS NULL, ? IS NULL, ? IS NULL, ? IS NULL ") +
                "FROM pos_shop s WHERE " + sb + " ORDER BY s.shop_no";
        final boolean ok2 = stat;
        out.put("shops", jdbc.query(q, (rs, i) -> Arrays.<Object>asList(rs.getString(1), nz0(rs.getBigDecimal(2)),
                ok2 ? stat2(rs, 3) : BigDecimal.ZERO, ok2 ? stat2(rs, 4) : BigDecimal.ZERO), b2.toArray()));
        out.put("stat", stat);
        out.put("ok", 1);
        json(res, 200, out);
    }

    static Object stat2(java.sql.ResultSet rs, int c) throws java.sql.SQLException {
        Object o = rs.getObject(c);
        return o instanceof BigDecimal ? o : o instanceof Number ? new BigDecimal(String.valueOf(o)) : BigDecimal.ZERO;
    }

    // ================================================================== 공통
    static BigDecimal nz0(BigDecimal v) { return v == null ? BigDecimal.ZERO : v; }

    /** 앞 SQL 에 매장 조건을 붙여 한 값 */
    BigDecimal sum(String sqlHead, List<String> shops, Object... args) {
        List<Object> a = new ArrayList<Object>(Arrays.asList(args));
        BigDecimal v = jdbc.queryForObject(sqlHead + inList("h.shop_no", shops, a), BigDecimal.class, a.toArray());
        return v == null ? BigDecimal.ZERO : v;
    }

    /** 판매원가 칸 (sale_h.inamt, add_salecost.sql) 이 있나.  있으면 그 뒤로는 다시 안 봄 */
    private static volatile boolean costOk = false;
    private static volatile long costChk = 0;
    boolean hasCost() {
        if (costOk) return true;
        if (System.currentTimeMillis() - costChk < 60000) return false;   // 없으면 1분마다 다시 확인
        costChk = System.currentTimeMillis();
        try {
            Integer n = jdbc.queryForObject("SELECT COUNT(*) FROM information_schema.COLUMNS WHERE TABLE_SCHEMA = DATABASE() " +
                    "AND TABLE_NAME = 'sale_h' AND COLUMN_NAME = 'inamt'", Integer.class);
            costOk = n != null && n > 0;
        } catch (Exception e) {
            costOk = false;
        }
        return costOk;
    }
    /** 소매 · 도매 (sale_h.sale_kind W = 도매 출고, add_ws.sql) */
    static final String WS_ONLY = "h.sale_kind = 'W'";
    static final String RT_ONLY = "IFNULL(h.sale_kind, '') <> 'W'";
    private static volatile boolean wsOk = false;
    private static volatile long wsChk = 0;
    boolean hasWs() {
        if (wsOk) return true;
        if (System.currentTimeMillis() - wsChk < 60000) return false;
        wsChk = System.currentTimeMillis();
        try {
            Integer n = jdbc.queryForObject("SELECT COUNT(*) FROM information_schema.COLUMNS WHERE TABLE_SCHEMA = DATABASE() " +
                    "AND TABLE_NAME = 'sale_h' AND COLUMN_NAME = 'sale_kind'", Integer.class);
            wsOk = n != null && n > 0;
        } catch (Exception e) {
            wsOk = false;
        }
        return wsOk;
    }
    static String[] plusWs(String[] hd) {
        String[] r = Arrays.copyOf(hd, hd.length + 2);
        r[hd.length] = "소매"; r[hd.length + 1] = "도매";
        return r;
    }
    static int[] plusWs(int[] num) {
        int[] r = Arrays.copyOf(num, num.length + 2);
        r[num.length] = 1; r[num.length + 1] = 1;
        return r;
    }

    static String[] plus(String[] hd) {
        String[] r = Arrays.copyOf(hd, hd.length + 3);
        r[hd.length] = "판매원가"; r[hd.length + 1] = "매출이익"; r[hd.length + 2] = "이익률";
        return r;
    }
    static int[] plus(int[] num) {
        int[] r = Arrays.copyOf(num, num.length + 3);
        r[num.length] = 1; r[num.length + 1] = 1; r[num.length + 2] = 3;
        return r;
    }

    /** st_ 표가 아직 없으면 0 */
    BigDecimal safeSum(String sqlHead, List<String> shops, Object... args) {
        try { return sum(sqlHead, shops, args); } catch (Exception e) { return BigDecimal.ZERO; }
    }

    /** {"cols":[{"t","n"}], "rows":[[...]]}   n : 0 글자, 1 숫자(합계), 2 숫자(합계 안 냄) */
    Map<String, Object> table(String sql, List<Object> args, String[] hd, int[] num, int payCol) {
        final int nc = hd.length;
        List<List<Object>> rows = jdbc.query(sql, (rs, i) -> {
            List<Object> r = new ArrayList<>(nc);
            for (int c = 0; c < nc; c++) {
                if (num[c] == 0) {
                    String v = rs.getString(c + 1);
                    r.add(c == payCol ? pos_report_Controller.payNm(v) : v == null ? "" : v);
                } else {
                    r.add(rs.getBigDecimal(c + 1));
                }
            }
            return r;
        }, args.toArray());
        List<Map<String, Object>> cols = new ArrayList<>();
        for (int c = 0; c < nc; c++) cols.add(PosJson.map("t", hd[c], "n", num[c]));
        return PosJson.map("cols", cols, "rows", rows);
    }
}
