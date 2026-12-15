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
    public String loginForm(@RequestParam(value = "kind", defaultValue = "S") String kind,
                            @RequestParam(value = "next", defaultValue = "") String next, Model m) {
        m.addAttribute("kind", "G".equals(kind) ? "G" : "S");
        m.addAttribute("next", "m".equals(next) || "pc".equals(next) ? next : "");
        return "pos/stat/login";
    }

    @PostMapping("/stat/login")
    public String login(@RequestParam(value = "kind", defaultValue = "S") String kind,
                        @RequestParam(value = "id", defaultValue = "") String id,
                        @RequestParam(value = "pw", defaultValue = "") String pw,
                        @RequestParam(value = "keep", defaultValue = "") String keep,
                        @RequestParam(value = "next", defaultValue = "") String next,
                        HttpServletRequest req, Model m) {
        id = clean(id);
        m.addAttribute("kind", "G".equals(kind) ? "G" : "S");
        m.addAttribute("next", "m".equals(next) || "pc".equals(next) ? next : "");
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
            // 스마트폰 매출관리 : next=m 이거나 휴대폰 브라우저면 /stat/m  (next=pc 면 PC 화면)
            String ua = nz(req.getHeader("User-Agent"));
            if ("m".equals(next) || (!"pc".equals(next) && ua.matches(".*(Mobi|Android|iPhone).*"))) return "redirect:/stat/m";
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
    /** 스마트폰 매출관리 (2026-12-13) : 요약 · 영수건 · 매출표 · 매입 · 재고 · 회원.  자료는 PC 통계 JSON 그대로 */
    @GetMapping("/stat/m")
    public String mobile(HttpServletRequest req, Model m) {
        Who w = who(req);
        if (w == null) return "redirect:/stat/login?next=m";
        if (w.mustChg) return "redirect:/stat/pw";
        model(m, w, req, "m", "매출관리");
        return "pos/stat/m";
    }

    @GetMapping({"/stat", "/stat/"})
    public String dash(HttpServletRequest req, Model m) { return page(req, m, "dash", "요약", "dash"); }

    @GetMapping("/stat/sales")
    public String sales(HttpServletRequest req, Model m) {
        // 매장 아이디는 내 매장 매출만 (그룹 매장 매출은 그룹 아이디로)
        Who w = who(req);
        String g = gate(w);
        if (g != null) return g;
        model(m, w, req, "sales", "매출현황");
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
        // 매장별 : 매장 아이디가 그룹에 묶여 있으면 이 칸만 같은 그룹 매장 매출도 (2026-12-13, 나머지 숫자는 내 매장만)
        List<Object> argsS = args;
        String wS = w1;
        if (!w.hq() && !w.group()) {
            Who g = salesWho(w);
            if (g != w && g.shops.size() > 1) {
                argsS = new ArrayList<>(Arrays.asList(f.d1, f.d2));
                wS = inList("h.shop_no", g.shops, argsS);
                out.put("shopsGrp", 1);
                out.put("myShop", w.shop);
            }
        }
        out.put("shops", jdbc.query("SELECT h.shop_no, MAX(s.shop_nm), SUM(h.sale_amt) FROM sale_h h LEFT JOIN pos_shop s ON s.shop_no = h.shop_no " +
                "WHERE h.sale_date BETWEEN ? AND ? AND " + wS + " GROUP BY h.shop_no ORDER BY SUM(h.sale_amt) DESC",
                (rs, i) -> Arrays.<Object>asList(rs.getString(1), rs.getString(2), rs.getBigDecimal(3)), argsS.toArray()));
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
        Who w = api(req, res, false);   // 매장 아이디는 내 매장만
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
        // 순매출 = 매출 (정상가) - 할인 - 포인트사용, 현금 = cashamt, 카드 = cardamt (일별 표와 같은 식)
        Map<String, Object> k = jdbc.queryForMap("SELECT SUM(h.tot_amt) - SUM(h.disc_amt) - SUM(IFNULL(h.use_point, 0)) AS net, SUM(h.tot_amt) AS gross, SUM(h.disc_amt) AS disc, SUM(IFNULL(h.use_point, 0)) AS pt, " +
                "SUM(IFNULL(h.cashamt, 0)) AS cash, SUM(IFNULL(h.cardamt, 0)) AS card, " +
                "SUM(CASE WHEN " + RCPT + " THEN 1 ELSE 0 END) AS rcpt, SUM(CASE WHEN h.status = 'R' THEN 1 ELSE 0 END) AS ret, " +
                "SUM(CASE WHEN h.status = 'R' THEN h.sale_amt ELSE 0 END) AS ret_amt" + (hasCost() ? ", SUM(h.inamt) AS cost" : "") +
                (hw ? ", SUM(CASE WHEN " + RT_ONLY + " THEN h.sale_amt ELSE 0 END) AS net_r, SUM(CASE WHEN " + WS_ONLY + " THEN h.sale_amt ELSE 0 END) AS net_w" : "") +
                " FROM sale_h h WHERE h.sale_date BETWEEN ? AND ?" + sw, args.toArray());
        out.put("kpi", k);
        out.put("hasCost", hasCost() ? 1 : 0);
        // 회원 실적 : 조회 기간 (from ~ to) 동안 회원별 순매출 · 방문 (영수증) · 객단가.  문자 보내기에 회원번호를 넘김
        if ("perf".equals(view)) {
            com.sens.lush.util.PosStat.lunarCol(jdbc);   // 생일 양력 / 음력 칸 (없으면 만듦)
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
                        "MAX(CASE WHEN m.lunar_yn = 'Y' AND LENGTH(m.birth_md) = 4 THEN CONCAT(IFNULL(DATE_FORMAT(m.birth_dt, '%Y-'), ''), LEFT(m.birth_md, 2), '-', RIGHT(m.birth_md, 2), ' (음)') " +   // 음력 : 연도 + 음력 월일 (음)
                        "WHEN m.birth_dt IS NOT NULL THEN DATE_FORMAT(m.birth_dt, '%Y-%m-%d') WHEN LENGTH(m.birth_md) = 4 THEN CONCAT(LEFT(m.birth_md, 2), '-', RIGHT(m.birth_md, 2)) ELSE '' END) AS birth, " +
                        "MAX(IFNULL(m.hp, '')) AS hp, SUM(h.sale_amt) AS amt, SUM(CASE WHEN " + RCPT + " THEN 1 ELSE 0 END) AS visit, " +
                        "MAX(CASE WHEN m.hp REGEXP '^01[0-9]{8,9}$' THEN 1 ELSE 0 END) AS hpok, MAX(IFNULL(m.mkt_yn, 'N')) AS mkt " +
                        "FROM sale_h h LEFT JOIN st_member m ON m.shop_no = h.shop_no AND m.mem_no = h.mem_no " +
                        "LEFT JOIN st_grade g ON g.shop_no = m.shop_no AND g.grade_cd = m.grade_cd " +
                        "WHERE h.mem_no IS NOT NULL AND h.mem_no <> '' AND h.mem_no <> '999999999999' AND h.sale_date BETWEEN ? AND ?" + sw +   // 999999999999 = 비회원 (임시 회원번호) 제외
                        " GROUP BY h.shop_no, h.mem_no" + hv + " ORDER BY SUM(h.sale_amt) DESC", pa.toArray());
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
        // 회원월별 : 기준월 (bm, yyyy-MM) 포함 6개월, 회원별 월 실적 (현금 + 카드).  위쪽 기간 (from ~ to) 과 상관없음
        //   검색 : 관리사 mgr (판매사원 staff_id, 없으면 user_id), 합계실적 amt (원 이상), 총방문 visit (회 이상, 영수증 수 - 취소 · 반품 제외).  평균 = 합계 / 6
        if ("memmon".equals(view)) {
            boolean full = w.hq() || w.memDl;   // [회원 명단 · 메시지] 권한이 없으면 이름 · 휴대폰 가림
            String bm = nz(req.getParameter("bm"));
            LocalDate base;
            try { base = LocalDate.parse(bm + "-01"); } catch (Exception e) { base = LocalDate.now(KST).withDayOfMonth(1); }
            LocalDate m0 = base.minusMonths(5), mEnd = base.plusMonths(1).minusDays(1);
            String[] ym = new String[6];
            for (int i = 0; i < 6; i++) ym[i] = m0.plusMonths(i).toString().substring(0, 7);
            BigDecimal minAmt = null;
            long minVis = 0;
            try {
                String a = nz(req.getParameter("amt")).replaceAll("[^0-9-]", ""), v2 = nz(req.getParameter("visit")).replaceAll("[^0-9]", "");
                if (!a.isEmpty()) minAmt = new BigDecimal(a);
                if (!v2.isEmpty()) minVis = Long.parseLong(v2);
            } catch (NumberFormatException e) {
                json(res, 200, PosJson.map("ok", 0, "err", "합계실적 · 총방문을 숫자로 넣어 주세요"));
                return;
            }
            String cc = "(IFNULL(h.cashamt, 0) + IFNULL(h.cardamt, 0))";
            // 관리사 : 판매 때 고른 판매사원 (staff_id), 없으면 판매한 POS 사용자 (user_id).  빈 값 = 전체
            String mgr = nz(req.getParameter("mgr")).trim();
            String who = hasStaff() ? "COALESCE(NULLIF(h.staff_id, ''), h.user_id)" : "h.user_id";
            StringBuilder q = new StringBuilder("SELECT h.shop_no, h.mem_no, MAX(COALESCE(g.grade_nm, m.grade_cd, '등급 없음')) AS gnm, MAX(IFNULL(g.sort_no, -1)) AS srt, " +
                    "MAX(IFNULL(m.mem_nm, '')) AS nm, MAX(IFNULL(m.hp, '')) AS hp");
            for (int i = 0; i < 6; i++) q.append(", SUM(CASE WHEN DATE_FORMAT(h.sale_date, '%Y-%m') = '").append(ym[i]).append("' THEN ").append(cc).append(" ELSE 0 END) AS m").append(i);
            q.append(", SUM(").append(cc).append(") AS tot, SUM(CASE WHEN ").append(RCPT).append(" THEN 1 ELSE 0 END) AS vis ")
                    .append("FROM sale_h h JOIN st_member m ON m.shop_no = h.shop_no AND m.mem_no = h.mem_no ")
                    .append("LEFT JOIN st_grade g ON g.shop_no = m.shop_no AND g.grade_cd = m.grade_cd ")
                    .append("WHERE h.sale_date BETWEEN ? AND ?");
            List<Object> ma = new ArrayList<Object>(Arrays.asList(Date.valueOf(m0), Date.valueOf(mEnd)));
            q.append(" AND ").append(inList("h.shop_no", f.shops, ma));
            q.append(" AND IFNULL(h.mem_no, '') <> '' AND RIGHT(h.mem_no, 6) <> '999999'");
            if (!mgr.isEmpty()) { q.append(" AND ").append(who).append(" = ?"); ma.add(mgr); }
            q.append(" GROUP BY h.shop_no, h.mem_no HAVING 1 = 1");
            if (minAmt != null) { q.append(" AND SUM(").append(cc).append(") >= ?"); ma.add(minAmt); }
            if (minVis > 0) { q.append(" AND SUM(CASE WHEN ").append(RCPT).append(" THEN 1 ELSE 0 END) >= ?"); ma.add(minVis); }
            q.append(" ORDER BY srt DESC, gnm, tot DESC LIMIT 5000");
            boolean multi = f.shops.size() > 1;
            List<Map<String, Object>> cols = new ArrayList<>();
            if (multi) cols.add(PosJson.map("t", "매장", "n", 0));
            cols.add(PosJson.map("t", "등급", "n", 0));
            cols.add(PosJson.map("t", "성명", "n", 0));
            cols.add(PosJson.map("t", "전화번호", "n", 0));
            for (int i = 0; i < 6; i++) cols.add(PosJson.map("t", ym[i].replace('-', '/'), "n", 1));
            cols.add(PosJson.map("t", "합계", "n", 1));
            cols.add(PosJson.map("t", "평균", "n", 2));
            List<List<Object>> rows = new ArrayList<>();
            for (Map<String, Object> r : jdbc.queryForList(q.toString(), ma.toArray())) {
                List<Object> x = new ArrayList<>();
                if (multi) x.add(r.get("shop_no"));
                String nm = str(r.get("nm")), hp = str(r.get("hp"));
                x.add(r.get("gnm"));
                x.add(full ? nm : maskNm(nm));
                x.add(full ? hp : maskHp(hp));
                for (int i = 0; i < 6; i++) x.add(r.get("m" + i));
                BigDecimal tot = (BigDecimal) r.get("tot");
                x.add(tot);
                x.add(tot == null ? null : tot.divide(BigDecimal.valueOf(6), 0, java.math.RoundingMode.HALF_UP));
                rows.add(x);
            }
            out.put("table", PosJson.map("cols", cols, "rows", rows));
            // 관리사 목록 : 6개월 안 판매에 나온 사람 (이름은 POS 직원 tb_user 를 본사에 올린 자료에서)
            List<Object> la = new ArrayList<Object>(Arrays.asList(Date.valueOf(m0), Date.valueOf(mEnd)));
            String lsw = inList("h.shop_no", f.shops, la);
            List<String> ids = jdbc.queryForList("SELECT DISTINCT " + who + " FROM sale_h h WHERE h.sale_date BETWEEN ? AND ? AND " + lsw +
                    " AND IFNULL(" + who + ", '') <> '' ORDER BY 1", String.class, la.toArray());
            Map<String, String> nmMap = new HashMap<>();
            try {
                List<Object> na = new ArrayList<>();
                jdbc.query("SELECT JSON_UNQUOTE(JSON_EXTRACT(data, '$.user_id')), JSON_UNQUOTE(JSON_EXTRACT(data, '$.user_nm')) FROM sync_row WHERE tbl = 'tb_user' AND del_yn = 'N' AND " +
                        inList("shop_no", f.shops, na), (org.springframework.jdbc.core.RowCallbackHandler) rs -> {
                            String nm2 = rs.getString(2);
                            if (nm2 != null && !nm2.isEmpty() && !"null".equals(nm2)) nmMap.putIfAbsent(rs.getString(1), nm2);
                        }, na.toArray());
            } catch (Exception ignored) { }
            List<Map<String, Object>> mgrs = new ArrayList<>();
            for (String id : ids) mgrs.add(PosJson.map("id", id, "nm", nmMap.containsKey(id) ? nmMap.get(id) + " (" + id + ")" : id));
            out.put("mgrs", mgrs);
            out.put("mgr", mgr);
            out.put("bm", base.toString().substring(0, 7));
            out.put("from6", ym[0]);
            out.put("full", full ? 1 : 0);
            out.put("chart", "none");
            out.put("ok", 1);
            json(res, 200, out);
            return;
        }
        // 월별 · 판매사원 : 기준월 (bm, yyyy-MM) 과 그 앞 2개월.  판매사원 = 판매 때 고른 판매사원 (staff_id), 없으면 POS 사용자 (user_id)
        //   매출 = 금액 - 할인 - 포인트사용, 방문수 = 영수증 (반품 · 취소 제외, 회원 하루 1번), 객단가 = 매출 / 방문수, 전월대비 = (이번 달 - 전월) / 전월 매출 %
        if ("monuser".equals(view)) {
            String bm = nz(req.getParameter("bm"));
            LocalDate base;
            try { base = LocalDate.parse(bm + "-01"); } catch (Exception e) { base = LocalDate.now(KST).withDayOfMonth(1); }
            LocalDate m0 = base.minusMonths(2), mEnd = base.plusMonths(1).minusDays(1);
            String[] ym = new String[3];
            for (int i = 0; i < 3; i++) ym[i] = m0.plusMonths(i).toString().substring(0, 7);
            String who = hasStaff() ? "COALESCE(NULLIF(h.staff_id, ''), h.user_id)" : "h.user_id";
            String nonMem = "(IFNULL(h.mem_no, '') = '' OR RIGHT(h.mem_no, 6) = '999999')";
            String a1 = "(h.tot_amt - h.disc_amt - IFNULL(h.use_point, 0))";
            String vk = "CASE WHEN " + nonMem + " THEN CONCAT('#', h.sale_no) ELSE CONCAT(h.mem_no, '|', h.sale_date) END";
            StringBuilder q = new StringBuilder("SELECT h.shop_no, IFNULL(" + who + ", '-') AS uid");
            for (int i = 0; i < 3; i++) {
                String c = "DATE_FORMAT(h.sale_date, '%Y-%m') = '" + ym[i] + "'";
                q.append(", SUM(CASE WHEN ").append(c).append(" THEN ").append(a1).append(" ELSE 0 END) AS a").append(i)
                 .append(", COUNT(DISTINCT CASE WHEN ").append(c).append(" AND ").append(RCPT).append(" THEN ").append(vk).append(" END) AS v").append(i);
            }
            List<Object> ma = new ArrayList<Object>(Arrays.asList(Date.valueOf(m0), Date.valueOf(mEnd)));
            q.append(" FROM sale_h h WHERE h.sale_date BETWEEN ? AND ? AND ").append(inList("h.shop_no", f.shops, ma))
             .append(" GROUP BY h.shop_no, uid ORDER BY a2 DESC, a1 DESC");
            Map<String, String> unm = userNames(f.shops);
            Map<String, String> snm = new HashMap<>();
            boolean multi = f.shops.size() > 1;
            if (multi) jdbc.query("SELECT shop_no, shop_nm FROM pos_shop", (org.springframework.jdbc.core.RowCallbackHandler) rs -> snm.put(rs.getString(1), rs.getString(2)));
            List<Map<String, Object>> cols = new ArrayList<>();
            cols.add(PosJson.map("t", "판매사원", "n", 0));
            for (int i = 0; i < 3; i++) {
                String lb = ym[i].replace('-', '/');
                cols.add(PosJson.map("t", lb + " 매출", "n", 1));
                cols.add(PosJson.map("t", "방문수", "n", 1));
                cols.add(PosJson.map("t", "객단가", "n", 2));
                if (i > 0) cols.add(PosJson.map("t", "전월대비", "n", 3));
            }
            List<List<Object>> rows = new ArrayList<>();
            for (Map<String, Object> r : jdbc.queryForList(q.toString(), ma.toArray())) {
                List<Object> x = new ArrayList<>();
                String uid = str(r.get("uid")), sh = str(r.get("shop_no"));
                String lb = unm.containsKey(uid) ? unm.get(uid) + " (" + uid + ")" : uid;
                x.add(multi ? (snm.containsKey(sh) ? snm.get(sh) : sh) + " · " + lb : lb);
                BigDecimal prev = null;
                for (int i = 0; i < 3; i++) {
                    BigDecimal a = r.get("a" + i) == null ? BigDecimal.ZERO : new BigDecimal(String.valueOf(r.get("a" + i)));
                    long v = r.get("v" + i) == null ? 0 : ((Number) r.get("v" + i)).longValue();
                    x.add(a);
                    x.add(v);
                    x.add(v == 0 ? null : a.divide(BigDecimal.valueOf(v), 0, java.math.RoundingMode.HALF_UP));
                    if (i > 0) x.add(prev == null || prev.signum() == 0 ? null
                            : a.subtract(prev).multiply(BigDecimal.valueOf(100)).divide(prev.abs(), 2, java.math.RoundingMode.HALF_UP));
                    prev = a;
                }
                rows.add(x);
            }
            out.put("table", PosJson.map("cols", cols, "rows", rows));
            out.put("bm", ym[2]);
            out.put("from3", ym[0]);
            out.put("chart", "none");
            out.put("ok", 1);
            json(res, 200, out);
            return;
        }
        // 월별 · 브랜드 : 기준월 (bm, yyyy-MM) 과 그 앞 2개월.  매출 = 판매 줄 금액 (sale_d.amt), 이익 = 매출 - 판매원가 (입고가 × 수량)
        //   이익율 (기준월만) = 이익 / 매출, 전월대비 = (이번 달 - 전월) / 전월 매출 %
        if ("monbrand".equals(view)) {
            String bm = nz(req.getParameter("bm"));
            LocalDate base;
            try { base = LocalDate.parse(bm + "-01"); } catch (Exception e) { base = LocalDate.now(KST).withDayOfMonth(1); }
            LocalDate m0 = base.minusMonths(2), mEnd = base.plusMonths(1).minusDays(1);
            String[] ym = new String[3];
            for (int i = 0; i < 3; i++) ym[i] = m0.plusMonths(i).toString().substring(0, 7);
            boolean hcb = hasCost();
            StringBuilder q = new StringBuilder("SELECT COALESCE(d.brand_nm, d.brand_cd, '(없음)') AS bnm");
            for (int i = 0; i < 3; i++) {
                String c = "DATE_FORMAT(h.sale_date, '%Y-%m') = '" + ym[i] + "'";
                q.append(", SUM(CASE WHEN ").append(c).append(" THEN d.amt ELSE 0 END) AS a").append(i);
                q.append(", SUM(CASE WHEN ").append(c).append(" THEN ").append(hcb ? "IFNULL(d.inprice, 0) * d.qty" : "0").append(" ELSE 0 END) AS c").append(i);
            }
            List<Object> ma = new ArrayList<Object>(Arrays.asList(Date.valueOf(m0), Date.valueOf(mEnd)));
            q.append(" FROM sale_d d JOIN sale_h h ON h.shop_no = d.shop_no AND h.sale_no = d.sale_no WHERE h.sale_date BETWEEN ? AND ? AND ")
             .append(inList("h.shop_no", f.shops, ma)).append(" GROUP BY 1 ORDER BY a2 DESC, a1 DESC");
            List<Map<String, Object>> cols = new ArrayList<>();
            cols.add(PosJson.map("t", "브랜드", "n", 0));
            for (int i = 0; i < 3; i++) {
                cols.add(PosJson.map("t", ym[i].replace('-', '/') + " 매출", "n", 1));
                if (hcb) cols.add(PosJson.map("t", "이익", "n", 1));
                if (hcb && i == 2) cols.add(PosJson.map("t", "이익율", "n", 3));
                if (i > 0) cols.add(PosJson.map("t", "전월대비", "n", 3));
            }
            List<List<Object>> rows = new ArrayList<>();
            for (Map<String, Object> r : jdbc.queryForList(q.toString(), ma.toArray())) {
                List<Object> x = new ArrayList<>();
                x.add(r.get("bnm"));
                BigDecimal prev = null;
                for (int i = 0; i < 3; i++) {
                    BigDecimal a = r.get("a" + i) == null ? BigDecimal.ZERO : new BigDecimal(String.valueOf(r.get("a" + i)));
                    BigDecimal c = r.get("c" + i) == null ? BigDecimal.ZERO : new BigDecimal(String.valueOf(r.get("c" + i)));
                    BigDecimal pf = a.subtract(c);
                    x.add(a);
                    if (hcb) x.add(pf);
                    if (hcb && i == 2) x.add(a.signum() == 0 ? null : pf.multiply(BigDecimal.valueOf(100)).divide(a, 2, java.math.RoundingMode.HALF_UP));
                    if (i > 0) x.add(prev == null || prev.signum() == 0 ? null
                            : a.subtract(prev).multiply(BigDecimal.valueOf(100)).divide(prev.abs(), 2, java.math.RoundingMode.HALF_UP));
                    prev = a;
                }
                rows.add(x);
            }
            out.put("table", PosJson.map("cols", cols, "rows", rows));
            out.put("bm", ym[2]);
            out.put("from3", ym[0]);
            out.put("chart", "none");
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
        List<Object> targs = args;   // 표 조회 물음표 값 (등급별은 총회원 하위 조회 매장 조건이 더 붙음)
        String cost = hc ? ", SUM(h.inamt), " + nets + " - SUM(h.inamt), ROUND((" + nets + " - SUM(h.inamt)) * 100 / NULLIF(" + nets + ", 0), 2)" : "";
        switch (view) {
            case "grade": {
                // 등급별 : 회원의 지금 등급 (st_member.grade_cd → st_grade.grade_nm).  비회원 판매 (mem_no '' · NULL · 끝 999999) = '비회원'
                //   회원수 · 방문수만 : 취소 영수증 (status R) 과 취소된 원 영수증 (cxl_yn Y) 은 세지 않음 (금액 칸은 +/- 로 상쇄)
                //   매출액 = 금액 (tot_amt) - 포인트사용 - 할인, 사은+할인 = 포인트사용 + 할인, 이익 = 현금 + 카드 - 판매원가, 이익율 = 이익 / 매출액
                //   총회원 = 그 등급 회원 수 (st_member), 회원수 = 기간 안에 산 회원 (여러 번 와도 1명), 방문수 = 회원은 하루 1번 (비회원은 영수증 수), 객단가 = 매출액 / 방문수, 비중 = 매출액 / 전체 매출액
                String nonMem = "(IFNULL(h.mem_no, '') = '' OR RIGHT(h.mem_no, 6) = '999999')";
                String inner = "SELECT CASE WHEN " + nonMem + " THEN '비회원' ELSE COALESCE(g.grade_nm, m.grade_cd, '등급 없음') END AS gnm, " +
                        "MAX(CASE WHEN " + nonMem + " THEN -999999 ELSE IFNULL(g.sort_no, -1) END) AS srt, " +
                        "SUM(h.tot_amt) - SUM(IFNULL(h.use_point, 0)) - SUM(h.disc_amt) AS amt, SUM(IFNULL(h.cashamt, 0)) AS cash, SUM(IFNULL(h.cardamt, 0)) AS card, " +
                        "SUM(IFNULL(h.use_point, 0)) + SUM(h.disc_amt) AS dc, " + (hc ? "SUM(h.inamt)" : "0") + " AS cost, " +
                        // 회원수 : 취소 영수증 · 취소된 원 영수증은 빼고 셈 (취소만 있던 회원은 안 셈)
                        "COUNT(DISTINCT CASE WHEN NOT (" + RCPT + ") THEN NULL WHEN " + nonMem + " THEN NULL ELSE CONCAT(h.shop_no, '|', h.mem_no) END) AS mems, " +
                        // 방문수 : 회원은 하루에 여러 번 와도 1번 (매장 · 회원 · 영업일자), 비회원은 영수증마다 1번.
                        //   POS 취소 = 취소 영수증 (status 'R') + 원 영수증 cxl_yn 'Y' → 둘 다 방문에서 뺌
                        "COUNT(DISTINCT CASE WHEN NOT (" + RCPT + ") THEN NULL WHEN " + nonMem + " THEN CONCAT('#', h.shop_no, '|', h.sale_no) ELSE CONCAT(h.shop_no, '|', h.mem_no, '|', h.sale_date) END) AS visits " +
                        "FROM sale_h h LEFT JOIN st_member m ON m.shop_no = h.shop_no AND m.mem_no = h.mem_no " +
                        "LEFT JOIN st_grade g ON g.shop_no = m.shop_no AND g.grade_cd = m.grade_cd " +
                        "WHERE h.sale_date BETWEEN ? AND ?" + sw + " GROUP BY 1";
                List<Object> ma = new ArrayList<>();
                String msw = inList("m.shop_no", f.shops, ma);
                String tot = "SELECT COALESCE(g.grade_nm, m.grade_cd, '등급 없음') AS gnm, COUNT(*) AS cnt FROM st_member m " +
                        "LEFT JOIN st_grade g ON g.shop_no = m.shop_no AND g.grade_cd = m.grade_cd WHERE " + msw + " AND RIGHT(m.mem_no, 6) <> '999999' GROUP BY 1";
                sql = "SELECT x.gnm, x.amt, x.cash, x.card, x.dc" +
                        (hc ? ", x.cash + x.card - x.cost, ROUND((x.cash + x.card - x.cost) * 100 / NULLIF(x.amt, 0), 2)" : "") +
                        ", CASE WHEN x.gnm = '비회원' THEN NULL ELSE IFNULL(t.cnt, 0) END, x.mems, x.visits, ROUND(x.amt / NULLIF(x.visits, 0)), " +
                        "ROUND(x.amt * 100 / NULLIF(SUM(x.amt) OVER (), 0), 2) " +
                        "FROM (" + inner + ") x LEFT JOIN (" + tot + ") t ON t.gnm = x.gnm ORDER BY x.srt DESC, x.amt DESC";
                List<Object> ga = new ArrayList<>(args);
                ga.addAll(ma);
                targs = ga;
                if (hc) {
                    hd = new String[]{"등급", "매출액", "현금", "카드", "사은+할인", "이익", "이익율", "총회원", "회원수", "방문수", "객단가", "비중"};
                    num = new int[]{0, 1, 1, 1, 1, 1, 3, 1, 1, 1, 2, 3};
                } else {
                    hd = new String[]{"등급", "매출액", "현금", "카드", "사은+할인", "총회원", "회원수", "방문수", "객단가", "비중"};
                    num = new int[]{0, 1, 1, 1, 1, 1, 1, 1, 2, 3};
                }
                chart = "hbar";
                break;
            }
            case "mgrgrade": {
                // 관리사 + 등급 : 회원 담당 관리자 (st_member.mgr_nm, POS 회원 등록의 관리자) 별로, 회원의 지금 등급마다
                //   관리자가 비었으면 '(관리자 없음)', 비회원 판매는 '(비회원)'
                //   계산은 [등급] 과 같음.  매출액 = 금액 - 포인트사용 - 할인, 회원수 = 기간 안에 산 회원, 방문수 = 회원 하루 1번 (비회원은 영수증 수)
                //   비중 = 매출액 / 전체 매출액.  여러 매장이면 관리사 칸 앞에 매장 이름 (표를 만든 뒤)
                com.sens.lush.util.PosStat.mgrCol(jdbc);   // 회원 관리자 칸 (없으면 만듦)
                String nonMem = "(IFNULL(h.mem_no, '') = '' OR RIGHT(h.mem_no, 6) = '999999')";
                String mgrNm = "CASE WHEN " + nonMem + " THEN '(비회원)' ELSE COALESCE(NULLIF(TRIM(m.mgr_nm), ''), '(관리자 없음)') END";
                String inner = "SELECT CONCAT(h.shop_no, '|', " + mgrNm + ") AS uid, " +
                        "CASE WHEN " + nonMem + " THEN '비회원' ELSE COALESCE(g.grade_nm, m.grade_cd, '등급 없음') END AS gnm, " +
                        "MAX(CASE WHEN " + nonMem + " THEN -999999 ELSE IFNULL(g.sort_no, -1) END) AS srt, " +
                        "SUM(h.tot_amt) - SUM(IFNULL(h.use_point, 0)) - SUM(h.disc_amt) AS amt, SUM(IFNULL(h.cashamt, 0)) AS cash, SUM(IFNULL(h.cardamt, 0)) AS card, " +
                        "SUM(IFNULL(h.use_point, 0)) + SUM(h.disc_amt) AS dc, " + (hc ? "SUM(h.inamt)" : "0") + " AS cost, " +
                        "COUNT(DISTINCT CASE WHEN NOT (" + RCPT + ") THEN NULL WHEN " + nonMem + " THEN NULL ELSE CONCAT(h.shop_no, '|', h.mem_no) END) AS mems, " +
                        "COUNT(DISTINCT CASE WHEN NOT (" + RCPT + ") THEN NULL WHEN " + nonMem + " THEN CONCAT('#', h.shop_no, '|', h.sale_no) ELSE CONCAT(h.shop_no, '|', h.mem_no, '|', h.sale_date) END) AS visits " +
                        "FROM sale_h h LEFT JOIN st_member m ON m.shop_no = h.shop_no AND m.mem_no = h.mem_no " +
                        "LEFT JOIN st_grade g ON g.shop_no = m.shop_no AND g.grade_cd = m.grade_cd " +
                        "WHERE h.sale_date BETWEEN ? AND ?" + sw + " GROUP BY 1, 2";
                sql = "SELECT x.uid, x.gnm, x.amt, x.cash, x.card, x.dc" +
                        (hc ? ", x.cash + x.card - x.cost, ROUND((x.cash + x.card - x.cost) * 100 / NULLIF(x.amt, 0), 2)" : "") +
                        ", x.mems, x.visits, ROUND(x.amt / NULLIF(x.visits, 0)), ROUND(x.amt * 100 / NULLIF(SUM(x.amt) OVER (), 0), 2) " +
                        "FROM (" + inner + ") x ORDER BY SUM(x.amt) OVER (PARTITION BY x.uid) DESC, x.uid, x.srt DESC, x.amt DESC";
                if (hc) {
                    hd = new String[]{"관리사", "등급", "매출액", "현금", "카드", "사은+할인", "이익", "이익율", "회원수", "방문수", "객단가", "비중"};
                    num = new int[]{0, 0, 1, 1, 1, 1, 1, 3, 1, 1, 2, 3};
                } else {
                    hd = new String[]{"관리사", "등급", "매출액", "현금", "카드", "사은+할인", "회원수", "방문수", "객단가", "비중"};
                    num = new int[]{0, 0, 1, 1, 1, 1, 1, 1, 2, 3};
                }
                chart = "none";
                break;
            }
            case "joinmon": {
                // 회원등록월 판매 : 기간 안 회원 판매를 회원 등록년월 (st_member.join_dt) 로 묶음.  비회원 판매는 뺌
                //   판매금액 = 금액 - 할인 - 포인트사용, 이익 = 현금 + 카드 - 판매원가, 이익율 = 이익 / 판매금액
                //   등록수 = 등록한 날의 방문수 (매출일자 = 등록일자 인 영수증 수), 방문수 = 영수증 수 (하루에 여러 번 와도 다 셈, 반품 영수증 status R 은 -1), 이익율 오른쪽 비중 = 이익 / 전체 이익
                //   검색 : seller (판매자 = user_id, 빈 값 전체), grade (지금 등급 이름, 빈 값 전체)
                String seller = nz(req.getParameter("seller")).trim(), grade = nz(req.getParameter("grade")).trim();
                String gname = "COALESCE(g.grade_nm, m.grade_cd, '등급 없음')";
                List<Object> ja = new ArrayList<>(args);
                StringBuilder jw = new StringBuilder();
                if (!seller.isEmpty()) { jw.append(" AND h.user_id = ?"); ja.add(seller); }
                if (!grade.isEmpty()) { jw.append(" AND ").append(gname).append(" = ?"); ja.add(grade); }
                String jin = "SELECT IFNULL(DATE_FORMAT(m.join_dt, '%Y-%m'), '(등록일 없음)') AS ym, " +
                        "SUM(h.tot_amt) - SUM(h.disc_amt) - SUM(IFNULL(h.use_point, 0)) AS amt, SUM(IFNULL(h.cashamt, 0)) + SUM(IFNULL(h.cardamt, 0)) AS cc, " +
                        (hc ? "SUM(h.inamt)" : "0") + " AS cost, " +
                        // 등록수 = 등록한 날 산 영수증 수 (매출일자 = 등록일자)
                        "SUM(CASE WHEN h.sale_date = DATE(m.join_dt) THEN 1 ELSE 0 END) AS newm, " +
                        // 방문수 = 영수증 수, 반품 (취소) 영수증 (status R) 은 -1, 매출 (tot_amt) · 현금 · 카드가 모두 0 인 영수증은 0
                        "SUM(CASE WHEN IFNULL(h.tot_amt, 0) = 0 AND IFNULL(h.cashamt, 0) = 0 AND IFNULL(h.cardamt, 0) = 0 THEN 0 " +
                        "WHEN h.status = 'R' THEN -1 ELSE 1 END) AS visits " +
                        "FROM sale_h h JOIN st_member m ON m.shop_no = h.shop_no AND m.mem_no = h.mem_no " +
                        "LEFT JOIN st_grade g ON g.shop_no = m.shop_no AND g.grade_cd = m.grade_cd " +
                        "WHERE h.sale_date BETWEEN ? AND ?" + sw + " AND IFNULL(h.mem_no, '') <> '' AND RIGHT(h.mem_no, 6) <> '999999'" + jw + " GROUP BY 1";
                sql = "SELECT x.ym, x.amt, ROUND(x.amt * 100 / NULLIF(SUM(x.amt) OVER (), 0), 2)" +
                        (hc ? ", x.cc - x.cost, ROUND((x.cc - x.cost) * 100 / NULLIF(x.amt, 0), 2), ROUND((x.cc - x.cost) * 100 / NULLIF(SUM(x.cc - x.cost) OVER (), 0), 2)" : "") +
                        ", x.newm, x.visits, ROUND(x.visits * 100 / NULLIF(SUM(x.visits) OVER (), 0), 2), ROUND(x.amt / NULLIF(x.visits, 0)) " +
                        "FROM (" + jin + ") x ORDER BY x.ym DESC";
                targs = ja;
                if (hc) {
                    hd = new String[]{"등록년월", "판매금액", "비중", "이익", "이익율", "비중", "등록수", "방문수", "비중", "객단가"};
                    num = new int[]{0, 1, 3, 1, 3, 3, 1, 1, 3, 2};
                } else {
                    hd = new String[]{"등록년월", "판매금액", "비중", "등록수", "방문수", "비중", "객단가"};
                    num = new int[]{0, 1, 3, 1, 1, 3, 2};
                }
                chart = "bar";
                // 검색 칸 목록 : 판매자 (기간 안 판매한 user_id), 등급 (이 매장들의 등급 이름)
                List<Object> la = new ArrayList<>(args);
                out.put("sellers", jdbc.queryForList("SELECT DISTINCT h.user_id FROM sale_h h WHERE h.sale_date BETWEEN ? AND ?" + sw +
                        " AND IFNULL(h.user_id, '') <> '' ORDER BY 1", String.class, la.toArray()));
                List<Object> ga2 = new ArrayList<>();
                out.put("grades", jdbc.queryForList("SELECT g.grade_nm FROM st_grade g WHERE " + inList("g.shop_no", f.shops, ga2) +
                        " AND IFNULL(g.grade_nm, '') <> '' GROUP BY g.grade_nm ORDER BY MAX(g.sort_no) DESC", String.class, ga2.toArray()));
                out.put("seller", seller);
                out.put("grade", grade);
                break;
            }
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
            case "item": {
                // 상품 : 브랜드 맨 앞.  검색 seller = 판매자 (판매사원 staff_id, 없으면 POS 사용자 user_id), 빈 값 전체
                String iwho = hasStaff() ? "COALESCE(NULLIF(h.staff_id, ''), h.user_id)" : "h.user_id";
                String iseller = nz(req.getParameter("seller")).trim();
                List<Object> ia = new ArrayList<>(args);
                String iw = "";
                if (!iseller.isEmpty()) { iw = " AND " + iwho + " = ?"; ia.add(iseller); }
                sql = "SELECT MAX(IFNULL(d.brand_nm, d.brand_cd)), d.item_cd, MAX(d.item_nm), SUM(d.qty), SUM(d.amt), SUM(d.disc_amt) FROM sale_d d " +
                        "JOIN sale_h h ON h.shop_no = d.shop_no AND h.sale_no = d.sale_no WHERE h.sale_date BETWEEN ? AND ?" + sw + iw +
                        " GROUP BY d.item_cd ORDER BY SUM(d.amt) DESC LIMIT 500";
                hd = new String[]{"브랜드", "바코드", "상품명", "수량", "금액", "할인"}; num = new int[]{0, 0, 0, 1, 1, 1}; chart = "hbar";
                targs = ia;
                out.put("sellers", whoList(f.shops, args.get(0), args.get(1), iwho));
                out.put("seller", iseller);
                if (hc) {
                    sql = sql.replace(", SUM(d.disc_amt) FROM sale_d d", ", SUM(d.disc_amt), SUM(d.inprice * d.qty), SUM(d.amt) - SUM(d.inprice * d.qty), " +
                            "ROUND((SUM(d.amt) - SUM(d.inprice * d.qty)) * 100 / NULLIF(SUM(d.amt), 0), 2) FROM sale_d d");
                    hd = plus(hd); num = plus(num);
                }
                break;
            }
            case "brand": {
                // 브랜드 : 상품수 · 수량 · 금액 (판매 줄 금액) · 판매원가 (입고가 × 수량) · 이익 (금액 - 판매원가) · 이익율 (이익 / 금액) · 비중 (금액 / 전체)
                //   검색 seller = 판매자 (판매사원 staff_id, 없으면 POS 사용자 user_id), 빈 값 전체
                String bwho = hasStaff() ? "COALESCE(NULLIF(h.staff_id, ''), h.user_id)" : "h.user_id";
                String bseller = nz(req.getParameter("seller")).trim();
                List<Object> ba = new ArrayList<>(args);
                String bw = "";
                if (!bseller.isEmpty()) { bw = " AND " + bwho + " = ?"; ba.add(bseller); }
                String bcost = "SUM(IFNULL(d.inprice, 0) * d.qty)";
                sql = "SELECT COALESCE(d.brand_nm, d.brand_cd, '(없음)'), COUNT(DISTINCT d.item_cd), SUM(d.qty), SUM(d.amt)" +
                        (hc ? ", " + bcost + ", SUM(d.amt) - " + bcost + ", ROUND((SUM(d.amt) - " + bcost + ") * 100 / NULLIF(SUM(d.amt), 0), 2)" : "") +
                        ", ROUND(SUM(d.amt) * 100 / NULLIF(SUM(SUM(d.amt)) OVER (), 0), 2) FROM sale_d d " +
                        "JOIN sale_h h ON h.shop_no = d.shop_no AND h.sale_no = d.sale_no WHERE h.sale_date BETWEEN ? AND ?" + sw + bw +
                        " GROUP BY 1 ORDER BY SUM(d.amt) DESC";
                if (hc) { hd = new String[]{"브랜드", "상품수", "수량", "금액", "판매원가", "이익", "이익율", "비중"}; num = new int[]{0, 2, 1, 1, 1, 1, 3, 3}; }
                else { hd = new String[]{"브랜드", "상품수", "수량", "금액", "비중"}; num = new int[]{0, 2, 1, 1, 3}; }
                chart = "hbar";
                targs = ba;
                out.put("sellers", whoList(f.shops, args.get(0), args.get(1), bwho));
                out.put("seller", bseller);
                break;
            }
            case "rcpt": {
                // 영수건 : 기간 안 영수증 1장씩 (최근 순, 10000건까지).  매출 = 정상가 (tot_amt), 순매출 = 매출 - 할인 - 포인트사용
                //   구분 = 정상 / 반품 (status R) / 취소 (cxl_yn Y).  회원 이름은 [회원 명단 · 메시지] 권한이 있을 때만
                boolean rfull = w.hq() || w.memDl;
                String rwho = hasStaff() ? "COALESCE(NULLIF(h.staff_id, ''), h.user_id)" : "h.user_id";
                String rmem = "CASE WHEN IFNULL(h.mem_no, '') = '' OR RIGHT(h.mem_no, 6) = '999999' THEN '비회원' ELSE " +
                        (rfull ? "CONCAT(IFNULL(NULLIF(m.mem_nm, ''), h.mem_no), ' (', h.mem_no, ')')" : "h.mem_no") + " END";
                String rnet = "(h.tot_amt - h.disc_amt - IFNULL(h.use_point, 0))";
                sql = "SELECT DATE_FORMAT(h.sale_date, '%Y-%m-%d'), DATE_FORMAT(h.sale_dt, '%H:%i'), " +
                        (f.shops.size() > 1 ? "CONCAT(h.shop_no, ' · ', h.sale_no)" : "h.sale_no") + ", " + rmem + ", IFNULL(" + rwho + ", ''), " +
                        "h.tot_amt, h.disc_amt, IFNULL(h.use_point, 0), " + rnet + ", IFNULL(h.cashamt, 0), IFNULL(h.cardamt, 0), " +
                        "CASE WHEN IFNULL(h.cxl_yn, 'N') = 'Y' THEN '취소' WHEN h.status = 'R' THEN '반품' ELSE '정상' END " +
                        "FROM sale_h h LEFT JOIN st_member m ON m.shop_no = h.shop_no AND m.mem_no = h.mem_no " +
                        "WHERE h.sale_date BETWEEN ? AND ?" + sw + " ORDER BY h.sale_date DESC, h.sale_dt DESC, h.sale_no DESC LIMIT 10000";
                hd = new String[]{"일자", "시간", "영수증번호", "회원", "판매자", "매출", "할인", "포인트사용", "순매출", "현금", "카드", "구분"};
                out.put("rshop", f.shops.size() == 1 ? f.shops.get(0) : "");   // 영수증번호 칸 = 매장이 하나면 영수증번호, 여럿이면 "매장 · 영수증번호"
                num = new int[]{0, 0, 0, 0, 0, 1, 1, 1, 1, 1, 1, 0};
                chart = "none";
                break;
            }
            case "pay":
                sql = "SELECT p.pay_type, COUNT(DISTINCT p.shop_no, p.sale_no), SUM(p.amt) FROM sale_pay p JOIN sale_h h ON h.shop_no = p.shop_no AND h.sale_no = p.sale_no " +
                        "WHERE h.sale_date BETWEEN ? AND ?" + sw + " GROUP BY p.pay_type ORDER BY SUM(p.amt) DESC";
                hd = new String[]{"결제수단", "영수증", "금액"}; num = new int[]{0, 1, 1}; chart = "hbar";
                break;
            case "user": {
                // 판매사원 : 판매자 = 판매 때 고른 판매사원 (staff_id), 없으면 판매한 POS 사용자 (user_id).  이름은 POS 직원 (tb_user) 올린 자료에서
                //   매출 = 금액 - 할인 - 포인트사용, 할인 = 할인 + 포인트 (보너스) 사용, 이익 = 현금 + 카드 - 판매원가, 이익율 = 이익 / 매출
                //   방문수 = 영수증 (반품 · 취소 제외), 회원은 하루에 여러 번 와도 1번.  객단가 = 매출 / 방문수, 비중 = 매출 / 전체
                //   개수 = 판매 수량 (상품코드 '0' · '00' 제외).  신규 = 회원 등록일 = 영업일 인 판매 건수 (취소 제외)
                //   신규매출 = 등록일이 조회 기간 안인 회원의 매출.  재방문 = 등록일 다음날 ~ 등록일 + rdays (기본 31) 일 사이에 온 회원 수, 재방문매출 = 그 매출
                //   객수량 = 개수 / 방문수, 개당판매 = 매출 / 개수
                int rd = 31;
                try { rd = Integer.parseInt(nz(req.getParameter("rdays")).replaceAll("[^0-9]", "")); } catch (NumberFormatException e) { rd = 31; }
                if (rd < 1 || rd > 3650) rd = 31;
                String who = hasStaff() ? "COALESCE(NULLIF(h.staff_id, ''), h.user_id)" : "h.user_id";
                String nonMem = "(IFNULL(h.mem_no, '') = '' OR RIGHT(h.mem_no, 6) = '999999')";
                String a1 = "(h.tot_amt - h.disc_amt - IFNULL(h.use_point, 0))";
                String rev = "(NOT " + nonMem + " AND h.sale_date > DATE(m.join_dt) AND h.sale_date <= DATE(m.join_dt) + INTERVAL " + rd + " DAY)";
                String qsub = "(SELECT d.shop_no, d.sale_no, SUM(d.qty) AS qty FROM sale_d d JOIN sale_h h ON h.shop_no = d.shop_no AND h.sale_no = d.sale_no " +
                        "WHERE h.sale_date BETWEEN ? AND ?" + sw + " AND IFNULL(d.item_cd, '') NOT IN ('0', '00') GROUP BY d.shop_no, d.sale_no) q";
                String uin = "SELECT h.shop_no, IFNULL(" + who + ", '-') AS uid, SUM(" + a1 + ") AS amt, SUM(IFNULL(h.cashamt, 0)) AS cash, SUM(IFNULL(h.cardamt, 0)) AS card, " +
                        "SUM(h.disc_amt) + SUM(IFNULL(h.use_point, 0)) AS dc, " + (hc ? "SUM(h.inamt)" : "0") + " AS cost, " +
                        "COUNT(DISTINCT CASE WHEN " + RCPT + " THEN CASE WHEN " + nonMem + " THEN CONCAT('#', h.sale_no) ELSE CONCAT(h.mem_no, '|', h.sale_date) END END) AS vis, " +
                        "SUM(IFNULL(q.qty, 0)) AS qty, " +
                        "SUM(CASE WHEN " + RCPT + " AND NOT " + nonMem + " AND h.sale_date = DATE(m.join_dt) THEN 1 ELSE 0 END) AS newc, " +
                        "SUM(CASE WHEN NOT " + nonMem + " AND DATE(m.join_dt) BETWEEN '" + f.from + "' AND '" + f.to + "' THEN " + a1 + " ELSE 0 END) AS newamt, " +
                        "COUNT(DISTINCT CASE WHEN " + RCPT + " AND " + rev + " THEN h.mem_no END) AS rev, " +
                        "SUM(CASE WHEN " + rev + " THEN " + a1 + " ELSE 0 END) AS revamt " +
                        "FROM sale_h h LEFT JOIN st_member m ON m.shop_no = h.shop_no AND m.mem_no = h.mem_no " +
                        "LEFT JOIN " + qsub + " ON q.shop_no = h.shop_no AND q.sale_no = h.sale_no " +
                        "WHERE h.sale_date BETWEEN ? AND ?" + sw + " GROUP BY h.shop_no, uid";
                List<Object> ua = new ArrayList<>(args);   // 물음표 순서 : q (상품 수량) 하위 조회 → 바깥 조회 → 직원 이름
                ua.addAll(args);
                String nsw = inList("shop_no", f.shops, ua);
                String unames = "(SELECT shop_no, JSON_UNQUOTE(JSON_EXTRACT(data, '$.user_id')) AS uid, MAX(JSON_UNQUOTE(JSON_EXTRACT(data, '$.user_nm'))) AS nm " +
                        "FROM sync_row WHERE tbl = 'tb_user' AND del_yn = 'N' AND " + nsw + " GROUP BY 1, 2) u";
                boolean multiU = f.shops.size() > 1;
                String unm = "NULLIF(NULLIF(MAX(u.nm), 'null'), '')";
                sql = "SELECT CONCAT(" + (multiU ? "IFNULL(MAX(s.shop_nm), x.shop_no), ' · ', " : "") + "IFNULL(" + unm + ", x.uid), IF(" + unm + " IS NULL, '', CONCAT(' (', x.uid, ')'))), " +
                        "MAX(x.amt), MAX(x.cash), MAX(x.card), MAX(x.dc)" +
                        (hc ? ", MAX(x.cash + x.card - x.cost), ROUND(MAX(x.cash + x.card - x.cost) * 100 / NULLIF(MAX(x.amt), 0), 2)" : "") +
                        ", MAX(x.vis), ROUND(MAX(x.amt) / NULLIF(MAX(x.vis), 0)), ROUND(MAX(x.amt) * 100 / NULLIF(SUM(MAX(x.amt)) OVER (), 0), 2), MAX(x.qty), MAX(x.newc), MAX(x.newamt), " +
                        "MAX(x.rev), MAX(x.revamt), ROUND(MAX(x.qty) / NULLIF(MAX(x.vis), 0), 2), ROUND(MAX(x.amt) / NULLIF(MAX(x.qty), 0)) " +
                        "FROM (" + uin + ") x LEFT JOIN " + unames + " ON u.shop_no = x.shop_no AND u.uid = x.uid " +
                        "LEFT JOIN pos_shop s ON s.shop_no = x.shop_no GROUP BY x.shop_no, x.uid ORDER BY MAX(x.amt) DESC";
                targs = ua;
                List<String> uh = new ArrayList<>(Arrays.asList("판매자", "매출", "현금", "카드", "할인"));
                List<Integer> un = new ArrayList<>(Arrays.asList(0, 1, 1, 1, 1));
                if (hc) { uh.addAll(Arrays.asList("이익", "이익율")); un.addAll(Arrays.asList(1, 3)); }
                uh.addAll(Arrays.asList("방문수", "객단가", "비중", "개수", "신규", "신규매출", "재방문", "재방문매출", "객수량", "개당판매"));
                un.addAll(Arrays.asList(1, 2, 3, 1, 1, 1, 1, 1, 2, 2));
                hd = uh.toArray(new String[0]);
                num = un.stream().mapToInt(Integer::intValue).toArray();
                chart = "hbar";
                out.put("rdays", rd);
                break;
            }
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
                // 매출 = 정상가 (tot_amt), 순매출 = 매출 - 할인 - 포인트사용, 현금 = cashamt, 카드 = cardamt
                // 매출이익 = 현금 + 카드 - 판매원가, 이익률 = 매출이익 / 순매출
                String dnet = "(SUM(h.tot_amt) - SUM(h.disc_amt) - SUM(IFNULL(h.use_point, 0)))";
                String cc = "(SUM(IFNULL(h.cashamt, 0)) + SUM(IFNULL(h.cardamt, 0)))";
                sql = "SELECT h.sale_date, " + rc + ", SUM(CASE WHEN h.status = 'R' THEN 1 ELSE 0 END), SUM(h.tot_amt), SUM(h.disc_amt), SUM(IFNULL(h.use_point, 0)), " +
                        dnet + ", ROUND(" + dnet + " / NULLIF(" + rc + ", 0)), SUM(IFNULL(h.cashamt, 0)), SUM(IFNULL(h.cardamt, 0))" +
                        (hc ? ", SUM(h.inamt), " + cc + " - SUM(h.inamt), ROUND((" + cc + " - SUM(h.inamt)) * 100 / NULLIF(" + dnet + ", 0), 2)" : "") +
                        " FROM sale_h h WHERE h.sale_date BETWEEN ? AND ?" + sw + " GROUP BY h.sale_date ORDER BY h.sale_date DESC";
                hd = new String[]{"날짜", "영수증", "취소·반품", "매출", "할인", "포인트사용", "순매출", "객단가", "현금", "카드"};
                num = new int[]{0, 1, 1, 1, 1, 1, 1, 2, 1, 1};
                chart = "line";
                if (hc) { hd = plus(hd); num = plus(num); }
                if (hw) { sql = sql.replace(" FROM sale_h h WHERE", rw + " FROM sale_h h WHERE"); hd = plusWs(hd); num = plusWs(num); }
        }
        final String v = view;
        try {
            out.put("table", table(sql, targs, hd, num, v.equals("pay") ? 0 : -1));
        } catch (org.springframework.dao.DataAccessException e) {
            json(res, 200, PosJson.map("ok", 0, "err", "매출 구분 표가 없습니다. sql/add_stat2.sql 을 실행하고 [통계 자료 다시 만들기] 를 눌러 주세요."));
            return;
        }
        out.put("chart", chart);
        // 관리사 + 등급 : 관리사 칸 "매장|관리자" → 관리자,  여러 매장이면 앞에 매장 이름
        if ("mgrgrade".equals(v)) {
            Map<String, String> snm = new HashMap<>();
            boolean multi = f.shops.size() > 1;
            if (multi) jdbc.query("SELECT shop_no, shop_nm FROM pos_shop", (org.springframework.jdbc.core.RowCallbackHandler) rs -> snm.put(rs.getString(1), rs.getString(2)));
            @SuppressWarnings("unchecked")
            List<List<Object>> trs = (List<List<Object>>) ((Map<String, Object>) out.get("table")).get("rows");
            for (List<Object> r : trs) {
                String uk = str(r.get(0));
                int p = uk.indexOf('|');
                String sh = p < 0 ? "" : uk.substring(0, p), lb = p < 0 ? uk : uk.substring(p + 1);
                r.set(0, multi ? (snm.containsKey(sh) ? snm.get(sh) : sh) + " · " + lb : lb);
            }
        }
        // 그래프 값 : 첫 칸 이름, 금액 칸
        int amtCol = "grade".equals(v) || "joinmon".equals(v) ? 1 : "kind".equals(v) ? 3 : "item".equals(v) ? 4 : "brand".equals(v) ? 3 : "pay".equals(v) ? 2 : "user".equals(v) ? 1 : "hour".equals(v) || "cust".equals(v) ? 2
                : "weekday".equals(v) ? 3 : "guide".equals(v) ? 4 : "monthly".equals(v) || "shop".equals(v) ? 4 : "daily".equals(v) ? 6 : 5;
        out.put("amtCol", amtCol);
        out.put("ok", 1);
        json(res, 200, out);
    }

    // ================================================================== 매출현황 [영수건] : 영수증 1장 상세 (상품 줄 · 결제)
    @GetMapping("/stat/rcpt_detail.json")
    public void rcptDetailJson(@RequestParam(value = "shop", defaultValue = "") String shop, @RequestParam(value = "no", defaultValue = "") String no,
                               HttpServletRequest req, HttpServletResponse res) throws IOException {
        Who w = api(req, res, false);
        if (w == null) return;
        if (!w.shops.contains(shop)) { json(res, 403, PosJson.map("ok", 0, "err", "볼 수 없는 매장입니다")); return; }
        boolean full = w.hq() || w.memDl;
        String who = hasStaff() ? "COALESCE(NULLIF(h.staff_id, ''), h.user_id)" : "h.user_id";
        List<Map<String, Object>> hs = jdbc.queryForList("SELECT h.sale_no, DATE_FORMAT(h.sale_date, '%Y-%m-%d') AS dt, DATE_FORMAT(h.sale_dt, '%H:%i:%s') AS tm, " +
                "IFNULL(h.mem_no, '') AS mem_no, IFNULL(m.mem_nm, '') AS mem_nm, IFNULL(" + who + ", '') AS uid, " +
                "h.tot_amt, h.disc_amt, IFNULL(h.use_point, 0) AS use_point, (h.tot_amt - h.disc_amt - IFNULL(h.use_point, 0)) AS net, " +
                "IFNULL(h.cashamt, 0) AS cash, IFNULL(h.cardamt, 0) AS card, " +
                "CASE WHEN IFNULL(h.cxl_yn, 'N') = 'Y' THEN '취소' WHEN h.status = 'R' THEN '반품' ELSE '정상' END AS st " +
                "FROM sale_h h LEFT JOIN st_member m ON m.shop_no = h.shop_no AND m.mem_no = h.mem_no WHERE h.shop_no = ? AND h.sale_no = ?", shop, no);
        if (hs.isEmpty()) { json(res, 200, PosJson.map("ok", 0, "err", "영수증이 없습니다")); return; }
        Map<String, Object> h = hs.get(0);
        String mno = str(h.get("mem_no")), mnm = str(h.get("mem_nm"));
        boolean nonMem = mno.isEmpty() || mno.endsWith("999999");
        h.put("mem", nonMem ? "비회원" : (full && !mnm.isEmpty() ? mnm + " (" + mno + ")" : full ? mno : (mnm.isEmpty() ? mno : maskNm(mnm) + " (" + mno + ")")));
        h.remove("mem_nm");
        Map<String, String> unm = userNames(Collections.singletonList(shop));
        String uid = str(h.get("uid"));
        h.put("user", unm.containsKey(uid) ? unm.get(uid) + " (" + uid + ")" : uid);
        List<List<Object>> items = new ArrayList<>();
        jdbc.query("SELECT IFNULL(NULLIF(d.item_nm, ''), d.item_cd), IFNULL(d.brand_nm, ''), d.qty, d.price, IFNULL(d.disc_amt, 0), d.amt FROM sale_d d " +
                "WHERE d.shop_no = ? AND d.sale_no = ? ORDER BY d.seq", (org.springframework.jdbc.core.RowCallbackHandler) rs ->
                items.add(Arrays.<Object>asList(rs.getString(1), rs.getString(2), rs.getBigDecimal(3), rs.getBigDecimal(4), rs.getBigDecimal(5), rs.getBigDecimal(6))), shop, no);
        List<List<Object>> pays = new ArrayList<>();
        jdbc.query("SELECT p.pay_type, SUM(p.amt) FROM sale_pay p WHERE p.shop_no = ? AND p.sale_no = ? GROUP BY p.pay_type ORDER BY SUM(p.amt) DESC",
                (org.springframework.jdbc.core.RowCallbackHandler) rs -> pays.add(Arrays.<Object>asList(pos_report_Controller.payNm(rs.getString(1)), rs.getBigDecimal(2))), shop, no);
        json(res, 200, PosJson.map("ok", 1, "h", h, "items", items, "pays", pays));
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

    // ================================================================== 매입 · 매출 대비 : 일별 · 월별
    //   매출 = 판매금액 (tot_amt) - 할인 - 포인트사용, 할인 = 할인 + 포인트사용, 이익 = 현금 + 카드 - 판매원가, 이익율 = 이익 / 매출
    //   방문수 = 영수증 (반품 · 취소 제외), 회원은 하루에 여러 번 와도 1번
    //   신규 = 회원 등록일 = 영업일 인 판매 건수 (취소 제외), 신규매출 = 등록일이 조회 기간 안인 회원의 매출
    //   재방문 = 등록일 다음날 ~ 등록일 + rdays (기본 31) 일 사이에 온 회원 수 (일 · 월 안에서 1명 1번), 재방문매출 = 그 매출
    //   검색 seller = 판매자 (판매사원 staff_id, 없으면 POS 사용자 user_id) : 매출에만.  매입은 늘 전체
    //   매입 = 입고 전표 (status N) 합계, 매입 현금 · 할인 = st_in_h.cash_amt · dc_amt (sql/add_in_cash.sql 전이면 0)
    //   unit = day (일별) / month (월별, 조회 기간을 달로 묶음)
    @GetMapping("/stat/compare_daily.json")
    public void compareDailyJson(@RequestParam(value = "from", defaultValue = "") String from, @RequestParam(value = "to", defaultValue = "") String to,
                                 @RequestParam(value = "shop", defaultValue = "") String shop, @RequestParam(value = "seller", defaultValue = "") String seller,
                                 @RequestParam(value = "rdays", defaultValue = "31") String rdays, @RequestParam(value = "unit", defaultValue = "day") String unit,
                                 HttpServletRequest req, HttpServletResponse res) throws IOException {
        Who w = api(req, res, false);   // 매장 아이디는 내 매장만
        if (w == null) return;
        F f;
        try { f = filter(w, from, to, shop); } catch (Denied e) { json(res, 403, PosJson.map("ok", 0, "err", e.getMessage())); return; }
        boolean mon = "month".equals(unit);
        // 일별도 기간 제한 없음 (filter 의 400일까지)
        String sk = mon ? "DATE_FORMAT(h.sale_date, '%Y-%m')" : "DATE_FORMAT(h.sale_date, '%Y-%m-%d')";
        String ik = mon ? "DATE_FORMAT(h.in_dt, '%Y-%m')" : "DATE_FORMAT(h.in_dt, '%Y-%m-%d')";
        int rd;
        try { rd = Integer.parseInt(rdays.replaceAll("[^0-9]", "")); } catch (NumberFormatException e) { rd = 31; }
        if (rd < 1 || rd > 3650) rd = 31;
        boolean hc = hasCost();
        String who = hasStaff() ? "COALESCE(NULLIF(h.staff_id, ''), h.user_id)" : "h.user_id";
        String nonMem = "(IFNULL(h.mem_no, '') = '' OR RIGHT(h.mem_no, 6) = '999999')";
        String a1 = "(h.tot_amt - h.disc_amt - IFNULL(h.use_point, 0))";
        String rev = "(NOT " + nonMem + " AND h.sale_date > DATE(m.join_dt) AND h.sale_date <= DATE(m.join_dt) + INTERVAL " + rd + " DAY)";
        String sel = seller.trim();

        // 날짜별 칸 : 0 매출, 1 현금, 2 카드, 3 할인, 4 판매원가, 5 방문수, 6 신규, 7 신규매출, 8 재방문, 9 재방문매출, 10 매입, 11 매입현금, 12 매입할인, 13 영수건, 14 판매금액
        Map<String, BigDecimal[]> day = new TreeMap<>();   // 날짜 · 월 오름차순
        java.util.function.Function<String, BigDecimal[]> row = k -> day.computeIfAbsent(k, x -> {
            BigDecimal[] b = new BigDecimal[15];
            Arrays.fill(b, BigDecimal.ZERO);
            return b;
        });

        // 매출 (판매자 검색 적용)
        List<Object> sa = new ArrayList<Object>(Arrays.asList(f.d1, f.d2));
        StringBuilder sw = new StringBuilder(inList("h.shop_no", f.shops, sa));
        if (!sel.isEmpty()) { sw.append(" AND ").append(who).append(" = ?"); sa.add(sel); }
        String sq = "SELECT " + sk + ", SUM(" + a1 + "), SUM(IFNULL(h.cashamt, 0)), SUM(IFNULL(h.cardamt, 0)), SUM(h.disc_amt) + SUM(IFNULL(h.use_point, 0)), " +
                (hc ? "SUM(IFNULL(h.inamt, 0))" : "0") + ", " +
                "COUNT(DISTINCT CASE WHEN " + RCPT + " THEN CASE WHEN " + nonMem + " THEN CONCAT('#', h.shop_no, '|', h.sale_no) ELSE CONCAT(h.shop_no, '|', h.mem_no, '|', h.sale_date) END END), " +
                "SUM(CASE WHEN " + RCPT + " AND NOT " + nonMem + " AND h.sale_date = DATE(m.join_dt) THEN 1 ELSE 0 END), " +
                "SUM(CASE WHEN NOT " + nonMem + " AND DATE(m.join_dt) BETWEEN '" + f.from + "' AND '" + f.to + "' THEN " + a1 + " ELSE 0 END), " +
                "COUNT(DISTINCT CASE WHEN " + RCPT + " AND " + rev + " THEN CONCAT(h.shop_no, '|', h.mem_no) END), " +
                "SUM(CASE WHEN " + rev + " THEN " + a1 + " ELSE 0 END), " +
                "SUM(CASE WHEN " + RCPT + " THEN 1 ELSE 0 END), SUM(h.tot_amt) " +   // 영수건 (매출현황과 같음 : 반품 · 취소 제외), 판매금액 (정상가)
                "FROM sale_h h LEFT JOIN st_member m ON m.shop_no = h.shop_no AND m.mem_no = h.mem_no " +
                "WHERE h.sale_date BETWEEN ? AND ? AND " + sw + " GROUP BY 1";
        jdbc.query(sq, (org.springframework.jdbc.core.RowCallbackHandler) rs -> {
            BigDecimal[] b = row.apply(rs.getString(1));
            for (int c = 0; c < 10; c++) b[c] = nz0(rs.getBigDecimal(c + 2));
            b[13] = nz0(rs.getBigDecimal(12));
            b[14] = nz0(rs.getBigDecimal(13));
        }, sa.toArray());

        // 매입 (늘 전체).  st_ 표가 없으면 0
        boolean stat = true;
        boolean inCash = hasInCash();
        try {
            List<Object> pa = new ArrayList<Object>(Arrays.asList(f.d1, f.d2));
            String pw = inList("h.shop_no", f.shops, pa);
            jdbc.query("SELECT " + ik + ", SUM(h.in_amt), " + (inCash ? "SUM(IFNULL(h.cash_amt, 0)), SUM(IFNULL(h.dc_amt, 0))" : "0, 0") +
                    " FROM st_in_h h WHERE h.status = 'N' AND h.in_dt BETWEEN ? AND ? AND " + pw + " GROUP BY 1",
                    (org.springframework.jdbc.core.RowCallbackHandler) rs -> {
                        BigDecimal[] b = row.apply(rs.getString(1));
                        b[10] = nz0(rs.getBigDecimal(2));
                        b[11] = nz0(rs.getBigDecimal(3));
                        b[12] = nz0(rs.getBigDecimal(4));
                    }, pa.toArray());
        } catch (org.springframework.dao.DataAccessException e) {
            stat = false;
        }

        // 표
        List<String> hd = new ArrayList<>(Arrays.asList(mon ? "월" : "일자", "영수건", "판매금액", "매출", "현금", "카드", "할인", "현금+카드"));
        List<Integer> nm = new ArrayList<>(Arrays.asList(0, 1, 1, 1, 1, 1, 1, 1));
        if (hc) { hd.addAll(Arrays.asList("이익", "이익율")); nm.addAll(Arrays.asList(1, 3)); }
        hd.addAll(Arrays.asList("방문수", "객단가", "신규", "신규매출", "재방문", "재방문매출", "매입금액", "매입현금", "매입할인"));
        nm.addAll(Arrays.asList(1, 2, 1, 1, 1, 1, 1, 1, 1));
        List<Map<String, Object>> cols = new ArrayList<>();
        for (int c = 0; c < hd.size(); c++) cols.add(PosJson.map("t", hd.get(c), "n", nm.get(c)));
        List<List<Object>> rows = new ArrayList<>();
        for (Map.Entry<String, BigDecimal[]> e : day.entrySet()) {
            BigDecimal[] b = e.getValue();
            List<Object> r = new ArrayList<>(Arrays.<Object>asList(e.getKey(), b[13], b[14], b[0], b[1], b[2], b[3], b[1].add(b[2])));
            if (hc) {
                BigDecimal pf = b[1].add(b[2]).subtract(b[4]);
                r.add(pf);
                r.add(b[0].signum() == 0 ? null : pf.multiply(new BigDecimal(100)).divide(b[0], 2, java.math.RoundingMode.HALF_UP));
            }
            // 객단가 = 매출 / 방문수
            r.addAll(Arrays.<Object>asList(b[5], b[5].signum() == 0 ? null : b[0].divide(b[5], 0, java.math.RoundingMode.HALF_UP), b[6], b[7], b[8], b[9], b[10], b[11], b[12]));
            rows.add(r);
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("table", PosJson.map("cols", cols, "rows", rows));
        out.put("sellers", whoList(f.shops, f.d1, f.d2, who));
        out.put("seller", sel);
        out.put("rdays", rd);
        out.put("unit", mon ? "month" : "day");
        out.put("hasCost", hc ? 1 : 0);
        out.put("inCash", inCash ? 1 : 0);
        out.put("stat", stat);
        out.put("ok", 1);
        json(res, 200, out);
    }

    // ================================================================== 매입 · 매출 대비 : 브랜드별
    //   판매 (기간, 판매자 검색 적용) : 판매금액 = SUM(sale_d.price × qty), 정가금액 = SUM(st_item.price × qty), 매입금액 = SUM(sale_d.inprice × qty)
    //     할인 = 정가금액 - 판매금액, 비율 = 판매금액 / 총판매금액, 고객수 = 기간 안 브랜드별 회원 수 (비회원 · 취소 영수증 제외)
    //     이익 = 판매금액 - 매입금액, 이익율 = 이익 / 판매금액, 비중 = 이익 / 총이익
    //   매입 (기간, 늘 전체) : 매입금액 = SUM(st_in_d.amt), 매입율 = 매입금액 / SUM(st_item.price × st_in_d.qty), 비중 = 매입금액 / 총매입금액, 수량 = SUM(st_in_d.qty)
    //   판매가재고 (지금) = SUM(st_stock.qty × st_item.price) (재고 0 이하 제외)
    //   브랜드 = 판매 줄 brand_cd (없으면 상품 brand_cd), 이름은 판매 줄 brand_nm → 매장이 올린 tb_brand.  브랜드 이름 오름차순
    @GetMapping("/stat/compare_brand.json")
    public void compareBrandJson(@RequestParam(value = "from", defaultValue = "") String from, @RequestParam(value = "to", defaultValue = "") String to,
                                 @RequestParam(value = "shop", defaultValue = "") String shop, @RequestParam(value = "seller", defaultValue = "") String seller,
                                 HttpServletRequest req, HttpServletResponse res) throws IOException {
        Who w = api(req, res, false);
        if (w == null) return;
        F f;
        try { f = filter(w, from, to, shop); } catch (Denied e) { json(res, 403, PosJson.map("ok", 0, "err", e.getMessage())); return; }
        boolean hc = hasCost();
        String who = hasStaff() ? "COALESCE(NULLIF(h.staff_id, ''), h.user_id)" : "h.user_id";
        String nonMem = "(IFNULL(h.mem_no, '') = '' OR RIGHT(h.mem_no, 6) = '999999')";
        String sel = seller.trim();
        // 브랜드별 값 : 0 판매금액, 1 정가금액, 2 판매수량, 3 고객수, 4 판매 매입금액, 5 입고 매입금액, 6 입고 정가금액, 7 입고수량, 8 판매가재고
        Map<String, BigDecimal[]> br = new LinkedHashMap<>();
        Map<String, String> bnm = new HashMap<>();
        java.util.function.Function<String, BigDecimal[]> row = k -> br.computeIfAbsent(k == null ? "" : k, x -> {
            BigDecimal[] b = new BigDecimal[9];
            Arrays.fill(b, BigDecimal.ZERO);
            return b;
        });

        // 판매
        List<Object> sa = new ArrayList<Object>(Arrays.asList(f.d1, f.d2));
        StringBuilder sw = new StringBuilder(inList("h.shop_no", f.shops, sa));
        if (!sel.isEmpty()) { sw.append(" AND ").append(who).append(" = ?"); sa.add(sel); }
        jdbc.query("SELECT COALESCE(NULLIF(d.brand_cd, ''), i.brand_cd, '') AS bc, MAX(NULLIF(d.brand_nm, '')), SUM(d.price * d.qty), SUM(IFNULL(i.price, 0) * d.qty), SUM(d.qty), " +
                "COUNT(DISTINCT CASE WHEN " + RCPT + " AND NOT " + nonMem + " THEN CONCAT(h.shop_no, '|', h.mem_no) END), " +
                (hc ? "SUM(IFNULL(d.inprice, 0) * d.qty)" : "0") + " " +
                "FROM sale_d d JOIN sale_h h ON h.shop_no = d.shop_no AND h.sale_no = d.sale_no " +
                "LEFT JOIN st_item i ON i.shop_no = d.shop_no AND i.item_cd = d.item_cd " +
                "WHERE h.sale_date BETWEEN ? AND ? AND " + sw + " GROUP BY 1",
                (org.springframework.jdbc.core.RowCallbackHandler) rs -> {
                    BigDecimal[] b = row.apply(rs.getString(1));
                    if (rs.getString(2) != null) bnm.put(rs.getString(1), rs.getString(2));
                    b[0] = nz0(rs.getBigDecimal(3)); b[1] = nz0(rs.getBigDecimal(4)); b[2] = nz0(rs.getBigDecimal(5));
                    b[3] = nz0(rs.getBigDecimal(6)); b[4] = nz0(rs.getBigDecimal(7));
                }, sa.toArray());

        // 매입 · 재고 (st_ 표가 없으면 0)
        boolean stat = true;
        try {
            List<Object> pa = new ArrayList<Object>(Arrays.asList(f.d1, f.d2));
            String pw = inList("h.shop_no", f.shops, pa);
            jdbc.query("SELECT IFNULL(i.brand_cd, ''), SUM(d.amt), SUM(IFNULL(i.price, 0) * d.qty), SUM(d.qty) FROM st_in_d d " +
                    "JOIN st_in_h h ON h.shop_no = d.shop_no AND h.in_no = d.in_no LEFT JOIN st_item i ON i.shop_no = d.shop_no AND i.item_cd = d.item_cd " +
                    "WHERE h.status = 'N' AND h.in_dt BETWEEN ? AND ? AND " + pw + " GROUP BY 1",
                    (org.springframework.jdbc.core.RowCallbackHandler) rs -> {
                        BigDecimal[] b = row.apply(rs.getString(1));
                        b[5] = nz0(rs.getBigDecimal(2)); b[6] = nz0(rs.getBigDecimal(3)); b[7] = nz0(rs.getBigDecimal(4));
                    }, pa.toArray());
            List<Object> ka = new ArrayList<>();
            String kw = inList("k.shop_no", f.shops, ka);
            jdbc.query("SELECT IFNULL(i.brand_cd, ''), SUM(k.qty * IFNULL(i.price, 0)) FROM st_stock k JOIN st_item i ON i.shop_no = k.shop_no AND i.item_cd = k.item_cd " +
                    "WHERE k.qty > 0 AND " + kw + " GROUP BY 1",
                    (org.springframework.jdbc.core.RowCallbackHandler) rs -> {
                        String k = rs.getString(1);
                        BigDecimal v = nz0(rs.getBigDecimal(2));
                        if (v.signum() == 0 && !br.containsKey(k == null ? "" : k)) return;   // 재고만 0 인 브랜드는 안 보임
                        row.apply(k)[8] = v;
                    }, ka.toArray());
        } catch (org.springframework.dao.DataAccessException e) {
            stat = false;
        }
        // 브랜드 이름 : 매장이 올린 tb_brand
        try {
            List<Object> na = new ArrayList<>();
            jdbc.query("SELECT JSON_UNQUOTE(JSON_EXTRACT(data, '$.brand_cd')), JSON_UNQUOTE(JSON_EXTRACT(data, '$.brand_nm')) FROM sync_row WHERE " +
                    inList("shop_no", f.shops, na) + " AND tbl = 'tb_brand' AND del_yn = 'N'", (org.springframework.jdbc.core.RowCallbackHandler) rs -> {
                        String v = rs.getString(2);
                        if (v != null && !v.isEmpty() && !"null".equals(v)) bnm.putIfAbsent(rs.getString(1), v);
                    }, na.toArray());
        } catch (Exception ignored) { }

        // 합계 (비율 · 비중)
        BigDecimal tSale = BigDecimal.ZERO, tProfit = BigDecimal.ZERO, tIn = BigDecimal.ZERO, tInList = BigDecimal.ZERO;
        for (BigDecimal[] b : br.values()) {
            tSale = tSale.add(b[0]);
            tProfit = tProfit.add(b[0].subtract(b[4]));
            tIn = tIn.add(b[5]);
            tInList = tInList.add(b[6]);
        }
        List<String> hd = new ArrayList<>(Arrays.asList("브랜드", "판매금액", "할인", "비율", "수량", "고객수"));
        List<Integer> nm = new ArrayList<>(Arrays.asList(0, 1, 1, 3, 1, 2));
        if (hc) { hd.addAll(Arrays.asList("이익", "이익율", "비중")); nm.addAll(Arrays.asList(1, 3, 3)); }
        hd.addAll(Arrays.asList("매입금액", "매입율", "비중", "수량", "판매가재고"));
        nm.addAll(Arrays.asList(1, 3, 3, 1, 1));
        List<Map<String, Object>> cols = new ArrayList<>();
        for (int c = 0; c < hd.size(); c++) cols.add(PosJson.map("t", hd.get(c), "n", nm.get(c)));
        List<List<Object>> rows = new ArrayList<>();
        // 브랜드 이름 오름차순 ((브랜드 없음) 은 맨 끝)
        List<Map.Entry<String, BigDecimal[]>> es = new ArrayList<>(br.entrySet());
        java.text.Collator ko = java.text.Collator.getInstance(java.util.Locale.KOREAN);
        java.util.function.Function<String, String> bname = bc -> bc.isEmpty() ? "(브랜드 없음)" : bnm.getOrDefault(bc, bc);
        es.sort((x, y) -> x.getKey().isEmpty() != y.getKey().isEmpty() ? (x.getKey().isEmpty() ? 1 : -1) : ko.compare(bname.apply(x.getKey()), bname.apply(y.getKey())));
        for (Map.Entry<String, BigDecimal[]> e : es) {
            String bc = e.getKey();
            BigDecimal[] b = e.getValue();
            BigDecimal pf = b[0].subtract(b[4]);
            List<Object> r = new ArrayList<>(Arrays.<Object>asList(bname.apply(bc), b[0], b[1].subtract(b[0]), pctOf(b[0], tSale), b[2], b[3]));
            if (hc) { r.add(pf); r.add(pctOf(pf, b[0])); r.add(pctOf(pf, tProfit)); }
            r.addAll(Arrays.<Object>asList(b[5], pctOf(b[5], b[6]), pctOf(b[5], tIn), b[7], b[8]));
            rows.add(r);
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("table", PosJson.map("cols", cols, "rows", rows));
        out.put("tot", PosJson.map("sale", tSale, "profit", tProfit, "in", tIn, "inList", tInList));
        out.put("sellers", whoList(f.shops, f.d1, f.d2, who));
        out.put("seller", sel);
        out.put("unit", "brand");
        out.put("hasCost", hc ? 1 : 0);
        out.put("stat", stat);
        out.put("ok", 1);
        json(res, 200, out);
    }

    /** a / b × 100 (소수 2자리), b 가 0 이면 null */
    static BigDecimal pctOf(BigDecimal a, BigDecimal b) {
        return b == null || b.signum() == 0 ? null : a.multiply(new BigDecimal(100)).divide(b, 2, java.math.RoundingMode.HALF_UP);
    }

    /** 매입 현금 · 할인 칸 (st_in_h.cash_amt · dc_amt, add_in_cash.sql) 이 있나.  있으면 그 뒤로는 다시 안 봄 */
    private static volatile boolean inCashOk = false;
    private static volatile long inCashChk = 0;
    boolean hasInCash() {
        if (inCashOk) return true;
        if (System.currentTimeMillis() - inCashChk < 60000) return false;
        inCashChk = System.currentTimeMillis();
        try {
            Integer n = jdbc.queryForObject("SELECT COUNT(*) FROM information_schema.COLUMNS WHERE TABLE_SCHEMA = DATABASE() " +
                    "AND TABLE_NAME = 'st_in_h' AND COLUMN_NAME IN ('cash_amt', 'dc_amt')", Integer.class);
            inCashOk = n != null && n >= 2;
        } catch (Exception e) {
            inCashOk = false;
        }
        return inCashOk;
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
    /** POS 직원 이름 : 매장에서 본사에 올린 tb_user 자료 (sync_row) → user_id : user_nm */
    Map<String, String> userNames(List<String> shops) {
        Map<String, String> nm = new HashMap<>();
        try {
            List<Object> na = new ArrayList<>();
            jdbc.query("SELECT JSON_UNQUOTE(JSON_EXTRACT(data, '$.user_id')), JSON_UNQUOTE(JSON_EXTRACT(data, '$.user_nm')) FROM sync_row WHERE tbl = 'tb_user' AND del_yn = 'N' AND " +
                    inList("shop_no", shops, na), (org.springframework.jdbc.core.RowCallbackHandler) rs -> {
                        String n = rs.getString(2);
                        if (n != null && !n.isEmpty() && !"null".equals(n)) nm.putIfAbsent(rs.getString(1), n);
                    }, na.toArray());
        } catch (Exception ignored) { }
        return nm;
    }

    /** 판매자 목록 : 기간 안 판매에 나온 판매자 (who = 판매자 식) 와 이름 (POS 직원 tb_user 를 본사에 올린 자료) → [{id, nm}] */
    List<Map<String, Object>> whoList(List<String> shops, Object d1, Object d2, String who) {
        List<Object> la = new ArrayList<Object>(Arrays.asList(d1, d2));
        String lsw = inList("h.shop_no", shops, la);
        List<String> ids = jdbc.queryForList("SELECT DISTINCT " + who + " FROM sale_h h WHERE h.sale_date BETWEEN ? AND ? AND " + lsw +
                " AND IFNULL(" + who + ", '') <> '' ORDER BY 1", String.class, la.toArray());
        Map<String, String> nm = userNames(shops);
        List<Map<String, Object>> r = new ArrayList<>();
        for (String id : ids) r.add(PosJson.map("id", id, "nm", nm.containsKey(id) ? nm.get(id) + " (" + id + ")" : id));
        return r;
    }

    /** 판매사원 칸 (sale_h.staff_id, add_apparel.sql) 이 있나.  있으면 그 뒤로는 다시 안 봄 */
    private static volatile boolean staffOk = false;
    private static volatile long staffChk = 0;
    boolean hasStaff() {
        if (staffOk) return true;
        if (System.currentTimeMillis() - staffChk < 60000) return false;
        staffChk = System.currentTimeMillis();
        try {
            Integer n = jdbc.queryForObject("SELECT COUNT(*) FROM information_schema.COLUMNS WHERE TABLE_SCHEMA = DATABASE() " +
                    "AND TABLE_NAME = 'sale_h' AND COLUMN_NAME = 'staff_id'", Integer.class);
            staffOk = n != null && n > 0;
        } catch (Exception e) {
            staffOk = false;
        }
        return staffOk;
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
