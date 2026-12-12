package com.sens.lush;

import static com.sens.lush.util.PosConf.*;

import com.sens.lush.util.PosJson;
import java.io.IOException;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.Charset;
import java.sql.Timestamp;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;
import org.apache.commons.logging.Log;
import org.apache.commons.logging.LogFactory;
import org.springframework.beans.factory.DisposableBean;
import org.springframework.beans.factory.InitializingBean;
import org.springframework.jdbc.core.RowCallbackHandler;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;

/**
 * 회원에게 알림톡 · 브랜드 메시지 · 문자 보내기 (/stat/msg), 보낸 내역, 건수 · 한도 · 충전금.
 *   kind : A 알림톡 (정보성, 승인 템플릿만) / B 브랜드 메시지 (광고) / S 문자 (광고 또는 정보)
 *   광고 : 광고 동의 회원만 · 수신거부 번호 빼고 · 앞에 (광고) 매장명, 끝에 무료 수신거부 번호 · 밤 9시 ~ 아침 8시는 다음 날 8시로 미룸.
 *   실제 발송은 30초마다 도는 일꾼 (예약 시각이 된 것).  발송 업체는 설정 msg.provider — 정하기 전에는 TEST (실제로 안 보내고 성공으로 기록).
 */
@Controller
public class pos_stat_msg_Controller extends pos_stat_Base implements InitializingBean, DisposableBean {
    private static final Log log = LogFactory.getLog(pos_stat_msg_Controller.class);
    static final Charset EUCKR = Charset.forName("EUC-KR");
    static final String HP_OK = "m.hp REGEXP '^01[0-9]{8,9}$'";
    static final DateTimeFormatter DT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    /** 기존 문자 · 알림톡 (ipserver Sybase ns.senscom.kr:2639 = database.properties 의 jdbc.url → jdbcTemplate).
     *  jdbcIps 는 MSSQL 이라 쓰지 않음 */
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    @org.springframework.beans.factory.annotation.Qualifier("jdbcTemplate")
    private org.springframework.jdbc.core.JdbcTemplate ips;

    // ================================================================== 받을 회원
    /** 조건 → WHERE (m = st_member).  args 에 값을 더함 */
    String cond(String shop, Map<String, String> p, List<Object> args) {
        StringBuilder b = new StringBuilder(" WHERE m.shop_no = ? AND m.dormant_yn = 'N'");
        args.add(shop);
        int rec = num(nz(p.get("rec")), 0);
        String[] rc = {"", " AND DATEDIFF(CURDATE(), m.last_buy_dt) <= 30", " AND DATEDIFF(CURDATE(), m.last_buy_dt) BETWEEN 31 AND 60",
                " AND DATEDIFF(CURDATE(), m.last_buy_dt) BETWEEN 61 AND 90", " AND DATEDIFF(CURDATE(), m.last_buy_dt) BETWEEN 91 AND 180",
                " AND DATEDIFF(CURDATE(), m.last_buy_dt) > 180", " AND m.last_buy_dt IS NULL", " AND DATEDIFF(CURDATE(), m.last_buy_dt) > 90"};
        if (rec > 0 && rec < rc.length) b.append(rc[rec]);
        String grade = clean(p.get("grade"));
        if (!grade.isEmpty()) { b.append(" AND m.grade_cd = ?"); args.add(cut(grade, 5)); }
        int age = num(nz(p.get("age")), 0);
        if (age >= 2 && age <= 6) {
            b.append(age == 6 ? " AND TIMESTAMPDIFF(YEAR, m.birth_dt, CURDATE()) >= 60" : " AND TIMESTAMPDIFF(YEAR, m.birth_dt, CURDATE()) BETWEEN ? AND ?");
            if (age != 6) { args.add(age * 10); args.add(age * 10 + 9); }
        }
        String birth = nz(p.get("birth"));
        if ("M".equals(birth) || "N".equals(birth)) {
            LocalDate d = LocalDate.now(KST);
            if ("N".equals(birth)) d = d.plusMonths(1);
            com.sens.lush.util.PosStat.lunarRefresh(jdbc);   // 음력 회원은 올해 양력 생일 (sol_md) 로
            b.append(" AND LEFT(").append(com.sens.lush.util.PosStat.BMD).append(", 2) = ?");
            args.add(String.format("%02d", d.getMonthValue()));
        }
        int minpt = num(nz(p.get("minpt")), 0);
        if (minpt > 0) { b.append(" AND m.point_bal >= ?"); args.add(minpt); }
        int newd = num(nz(p.get("newd")), 0);
        if (newd > 0) { b.append(" AND m.join_dt >= ?"); args.add(java.sql.Date.valueOf(LocalDate.now(KST).minusDays(newd))); }
        if ("Y".equals(p.get("foreign"))) b.append(" AND m.foreign_yn = 'Y'");
        else if ("N".equals(p.get("foreign"))) b.append(" AND m.foreign_yn = 'N'");
        return b.toString();
    }

    static boolean isAd(String kind, String ad) { return "B".equals(kind) || ("S".equals(kind) && !"N".equals(ad)); }

    /** 고른 회원번호 (쉼표, 최대 1000명).  없으면 빈 목록 */
    static List<String> picks(HttpServletRequest req) {
        List<String> l = new ArrayList<>();
        String v = req.getParameter("pick");
        if (v == null) return l;
        for (String x : v.split(",")) {
            x = x.trim();
            if (!x.isEmpty() && x.length() <= 20 && !l.contains(x)) l.add(x);
            if (l.size() >= 1000) break;
        }
        return l;
    }

    static Map<String, String> params(HttpServletRequest req) {
        Map<String, String> p = new HashMap<>();
        for (String k : new String[]{"rec", "grade", "age", "birth", "minpt", "newd", "foreign"}) p.put(k, req.getParameter(k));
        return p;
    }

    @GetMapping("/stat/msg/target.json")
    public void target(@RequestParam(value = "shop", defaultValue = "") String shop, @RequestParam(value = "kind", defaultValue = "B") String kind,
                       @RequestParam(value = "ad", defaultValue = "Y") String ad, HttpServletRequest req, HttpServletResponse res) throws IOException {
        Who w = api(req, res, false);
        if (w == null) return;
        if (!w.shops.contains(shop)) { json(res, 200, PosJson.map("ok", 0, "err", "매장을 골라 주세요")); return; }
        try {
            boolean adv = isAd(kind, ad);
            List<Object> a = new ArrayList<>();
            String wh = cond(shop, params(req), a);
            Map<String, Object> c = jdbc.queryForMap("SELECT COUNT(*) AS m, SUM(CASE WHEN m.mkt_yn = 'Y' THEN 0 ELSE 1 END) AS noad, " +
                    "SUM(CASE WHEN " + HP_OK + " THEN 0 ELSE 1 END) AS nohp, " +
                    "SUM(CASE WHEN EXISTS (SELECT 1 FROM msg_optout o WHERE o.shop_no = m.shop_no AND o.hp = m.hp) THEN 1 ELSE 0 END) AS optout FROM st_member m" + wh, a.toArray());
            long match = lng(c.get("m")), noad = adv ? lng(c.get("noad")) : 0;
            Long fin = jdbc.queryForObject("SELECT COUNT(*) FROM st_member m" + wh + " AND " + HP_OK + (adv ? " AND m.mkt_yn = 'Y' AND NOT EXISTS (SELECT 1 FROM msg_optout o WHERE o.shop_no = m.shop_no AND o.hp = m.hp)" : ""),
                    Long.class, a.toArray());
            long f = fin == null ? 0 : fin;
            // 미리보기용 회원 한 명 (이름 가림)
            List<Map<String, Object>> s = jdbc.queryForList("SELECT m.mem_nm, m.point_bal, IFNULL(g.grade_nm, m.grade_cd) AS gnm FROM st_member m " +
                    "LEFT JOIN st_grade g ON g.shop_no = m.shop_no AND g.grade_cd = m.grade_cd" + wh + " AND " + HP_OK + " ORDER BY m.last_buy_dt DESC LIMIT 1", a.toArray());
            Map<String, Object> conf = conf(shop);
            json(res, 200, PosJson.map("ok", 1, "match", match, "noad", noad, "nohpopt", match - noad - f, "final", f,
                    "sample", s.isEmpty() ? null : PosJson.map("nm", maskNm(str(s.get(0).get("mem_nm"))), "pt", s.get(0).get("point_bal"), "grade", str(s.get(0).get("gnm"))),
                    "shopNm", w.shopNm.get(shop), "optoutTel", str(conf.get("optout_tel")), "senderTel", str(conf.get("sender_tel")),
                    "price", unitPrices(conf), "wallet", wallet(shop), "payMode", str(conf.get("pay_mode")), "remain", remain(shop, conf),
                    "ips", ips() ? 1 : 0, "ipsRemain", ips() ? ipsBalance(shop) : 0, "ipsInfo", ips() ? ipsInfo : "",
                    "grades", jdbc.queryForList("SELECT grade_cd AS cd, grade_nm AS nm FROM st_grade WHERE shop_no = ? ORDER BY sort_no DESC", shop),
                    "tpls", jdbc.queryForList("SELECT tpl_id AS id, kind, tpl_nm AS nm, body, btn_nm AS btn, btn_url AS url, shop_no AS shop FROM msg_tpl " +
                            "WHERE use_yn = 'Y' AND shop_no IN ('*', ?) ORDER BY kind, tpl_nm", shop)));
        } catch (org.springframework.dao.DataAccessException e) {
            json(res, 200, PosJson.map("ok", 0, "err", "표가 없습니다. sql/add_stat.sql 을 실행해 주세요."));
        }
    }

    // ================================================================== 보내기
    /** 보낼 회원 명단 (보내기와 같은 조건, 최근 구매 순 300명).  [회원 명단 · 메시지] 권한이 없으면 이름 · 휴대폰 가림 */
    @GetMapping("/stat/msg/target_list.json")
    public void targetList(@RequestParam(value = "shop", defaultValue = "") String shop, @RequestParam(value = "kind", defaultValue = "B") String kind,
                           @RequestParam(value = "ad", defaultValue = "Y") String ad, HttpServletRequest req, HttpServletResponse res) throws IOException {
        Who w = api(req, res, false);
        if (w == null) return;
        if (!w.shops.contains(shop)) { json(res, 200, PosJson.map("ok", 0, "err", "매장을 골라 주세요")); return; }
        boolean adv = isAd(kind, ad), full = w.hq() || w.memDl;
        List<Object> a = new ArrayList<>();
        String q = clean(req.getParameter("q")), wh;
        if (!q.isEmpty()) {   // 이름 · 휴대폰 · 회원번호로 찾기 (조건과 상관없이 매장 전체)
            wh = " WHERE m.shop_no = ? AND m.dormant_yn = 'N' AND (m.mem_nm LIKE ? OR m.hp LIKE ? OR m.mem_no LIKE ?)";
            String d = q.replaceAll("[^0-9]", "");
            a.add(shop); a.add("%" + q + "%"); a.add(d.length() >= 3 ? "%" + d + "%" : "-"); a.add(q + "%");
        } else {
            wh = cond(shop, params(req), a);
        }
        // 휴대폰 없음 · 광고 안 됨 회원도 보여 주되 고를 수 없게 (can = 0)
        List<Map<String, Object>> rows = jdbc.queryForList("SELECT m.mem_no, m.mem_nm, m.hp, IFNULL(g.grade_nm, m.grade_cd) AS gnm, m.point_bal, " +
                "DATE_FORMAT(m.last_buy_dt, '%Y-%m-%d') AS last_buy, m.mkt_yn, CASE WHEN " + HP_OK + " THEN 1 ELSE 0 END AS hpok, " +
                "CASE WHEN EXISTS (SELECT 1 FROM msg_optout o WHERE o.shop_no = m.shop_no AND o.hp = m.hp) THEN 1 ELSE 0 END AS optout FROM st_member m " +
                "LEFT JOIN st_grade g ON g.shop_no = m.shop_no AND g.grade_cd = m.grade_cd" + wh +
                " ORDER BY (" + HP_OK + ") DESC, m.last_buy_dt DESC LIMIT 300", a.toArray());
        List<Map<String, Object>> out = new ArrayList<>();
        for (Map<String, Object> r : rows) {
            String nm = str(r.get("mem_nm")), hp = str(r.get("hp"));
            String why = lng(r.get("hpok")) == 0 ? "휴대폰 없음" : adv && !"Y".equals(r.get("mkt_yn")) ? "광고 동의 안 함" : adv && lng(r.get("optout")) == 1 ? "수신거부" : "";
            out.add(PosJson.map("no", str(r.get("mem_no")), "nm", full ? nm : maskNm(nm), "hp", full ? hp : maskHp(hp), "grade", str(r.get("gnm")),
                    "pt", r.get("point_bal"), "last", str(r.get("last_buy")), "mkt", str(r.get("mkt_yn")), "can", why.isEmpty() ? 1 : 0, "why", why));
        }
        logAct(w.id, "MSG", "보낼 명단 보기 " + shop + " " + out.size() + "명", req);
        json(res, 200, PosJson.map("ok", 1, "rows", out, "full", full ? 1 : 0));
    }

    @PostMapping("/stat/msg/send")
    public void send(@RequestParam(value = "shop", defaultValue = "") String shop, @RequestParam(value = "kind", defaultValue = "") String kind,
                     @RequestParam(value = "ad", defaultValue = "Y") String ad, @RequestParam(value = "tpl", defaultValue = "0") int tpl,
                     @RequestParam(value = "title", defaultValue = "") String title, @RequestParam(value = "body", defaultValue = "") String body,
                     @RequestParam(value = "btn_nm", defaultValue = "") String btnNm, @RequestParam(value = "btn_url", defaultValue = "") String btnUrl,
                     @RequestParam(value = "fb", defaultValue = "Y") String fb, @RequestParam(value = "when", defaultValue = "") String when,
                     @RequestParam(value = "test_hp", defaultValue = "") String testHp, HttpServletRequest req, HttpServletResponse res) throws IOException {
        Who w = api(req, res, true);
        if (w == null) return;
        if (!w.shops.contains(shop)) { json(res, 200, PosJson.map("ok", 0, "err", "매장을 골라 주세요")); return; }
        if (!w.hq() && !w.memDl) { json(res, 200, PosJson.map("ok", 0, "err", "이 아이디는 메시지를 보낼 수 없습니다 (본사에 [회원 명단 · 메시지] 권한 요청)")); return; }
        if (!Arrays.asList("A", "B", "S").contains(kind)) { json(res, 200, PosJson.map("ok", 0, "err", "종류를 골라 주세요")); return; }
        boolean adv = isAd(kind, ad);
        boolean test = !testHp.isEmpty();
        Map<String, Object> conf = conf(shop);
        String shopNm = w.shopNm.get(shop);
        body = body.replace("\r\n", "\n").trim();
        btnNm = cut(clean(btnNm), 20);
        btnUrl = cut(clean(btnUrl), 200);
        if (!btnUrl.isEmpty() && !btnUrl.matches("^https?://.+")) { json(res, 200, PosJson.map("ok", 0, "err", "버튼 주소는 http:// 또는 https:// 로 시작해야 합니다")); return; }
        if ("A".equals(kind)) {
            List<Map<String, Object>> t = jdbc.queryForList("SELECT tpl_nm, body, btn_nm, btn_url FROM msg_tpl WHERE tpl_id = ? AND kind = 'A' AND use_yn = 'Y' AND shop_no IN ('*', ?)", tpl, shop);
            if (t.isEmpty()) { json(res, 200, PosJson.map("ok", 0, "err", "알림톡은 승인된 템플릿을 골라야 합니다")); return; }
            body = str(t.get(0).get("body"));                     // 알림톡은 템플릿 그대로
            if (title.isEmpty()) title = str(t.get(0).get("tpl_nm"));
            btnNm = str(t.get(0).get("btn_nm"));
            btnUrl = str(t.get(0).get("btn_url"));
        }
        if (body.isEmpty()) { json(res, 200, PosJson.map("ok", 0, "err", "내용을 써 주세요")); return; }
        if (body.length() > 900) { json(res, 200, PosJson.map("ok", 0, "err", "내용은 900자까지 됩니다")); return; }
        if (adv && str(conf.get("optout_tel")).isEmpty()) { json(res, 200, PosJson.map("ok", 0, "err", "광고를 보내려면 무료 수신거부 번호 (080) 가 있어야 합니다. 본사에 등록을 요청해 주세요.")); return; }
        if (title.isEmpty()) title = body.replace("\n", " ");
        title = cut((test ? "[시험] " : "") + title, 60);

        // 받는 사람
        List<Map<String, Object>> tg;
        if (test) {
            String hp = testHp.replaceAll("[^0-9]", "");
            if (!hp.matches("01[0-9]{8,9}")) { json(res, 200, PosJson.map("ok", 0, "err", "시험 받을 휴대폰 번호를 확인해 주세요")); return; }
            tg = new ArrayList<>();
            Map<String, Object> one = new HashMap<>();
            one.put("mem_no", null); one.put("mem_nm", "홍길동"); one.put("hp", hp); one.put("point_bal", new BigDecimal(12400)); one.put("gnm", "VIP");
            tg.add(one);
        } else {
            List<Object> a = new ArrayList<>();
            List<String> pk = picks(req);
            String wh;
            if (!pk.isEmpty()) {   // 명단에서 고른 회원만 (휴대폰 · 광고 규칙은 그대로 적용)
                StringBuilder in = new StringBuilder(" WHERE m.shop_no = ? AND m.mem_no IN (");
                a.add(shop);
                for (int i = 0; i < pk.size(); i++) { in.append(i == 0 ? "?" : ",?"); a.add(pk.get(i)); }
                wh = in.append(")").toString();
            } else {
                wh = cond(shop, params(req), a);
            }
            tg = jdbc.queryForList("SELECT m.mem_no, m.mem_nm, m.hp, m.point_bal, IFNULL(g.grade_nm, m.grade_cd) AS gnm FROM st_member m " +
                    "LEFT JOIN st_grade g ON g.shop_no = m.shop_no AND g.grade_cd = m.grade_cd" + wh + " AND " + HP_OK +
                    (adv ? " AND m.mkt_yn = 'Y' AND NOT EXISTS (SELECT 1 FROM msg_optout o WHERE o.shop_no = m.shop_no AND o.hp = m.hp)" : "") + " LIMIT 50000", a.toArray());
            if (tg.isEmpty()) { json(res, 200, PosJson.map("ok", 0, "err", "보낼 회원이 없습니다")); return; }
        }
        // 한도
        int n = tg.size();
        long rem = remain(shop, conf).get(kind);
        if (ips()) {
            // ipserver 방식 : 기존 프로그램과 같은 send_mst 잔여 건수 (충전 intot - 보낸 totcnt) 로 확인, 월 한도 · 충전금은 안 씀
            long bal = ipsBalance(shop);
            if (bal == Long.MIN_VALUE) { json(res, 200, PosJson.map("ok", 0, "err", "ipserver 에 연결하지 못해 남은 건수를 확인할 수 없습니다")); return; }
            if (n > bal) { json(res, 200, PosJson.map("ok", 0, "err", "남은 건수가 모자랍니다 (남은 " + Math.max(0, bal) + "건, 보낼 " + n + "건). 충전해 주세요.")); return; }
        } else if (!test && n > rem && !"Y".equals(conf.get("over_yn"))) {
            json(res, 200, PosJson.map("ok", 0, "err", "이번 달 한도를 넘습니다 (남은 " + Math.max(0, rem) + "건, 보낼 " + n + "건). 본사에 한도를 요청해 주세요.")); return;
        }
        // 비용 · 충전금
        BigDecimal[] pr = prices(conf);
        BigDecimal unit = "A".equals(kind) ? pr[0] : "B".equals(kind) ? pr[1] : pr[2];
        BigDecimal est = BigDecimal.ZERO;
        int maxB = 0;
        for (Map<String, Object> t : tg) {
            String b = fill(body, t, shopNm, adv, conf);
            maxB = Math.max(maxB, bytes(b));
            est = est.add("S".equals(kind) ? (bytes(b) > 90 ? pr[3] : pr[2]) : unit);
        }
        if (ips()) {
            if (!"S".equals(kind)) { json(res, 200, PosJson.map("ok", 0, "err", "알림톡 · 브랜드 메시지는 아직 연결 전입니다 (ipserver 형식 확인 중). 문자로 보내 주세요.")); return; }
            if (maxB > 90) { json(res, 200, PosJson.map("ok", 0, "err", "문자는 단문 (90바이트, 한글 45자) 까지만 보낼 수 있습니다. 가장 긴 문자 " + maxB + "바이트")); return; }
            if (str(conf.get("sender_tel")).replaceAll("[^0-9]", "").isEmpty()) { json(res, 200, PosJson.map("ok", 0, "err", "매장 발신번호가 없습니다. 본사에 등록을 요청해 주세요.")); return; }
        }
        if (!ips() && "W".equals(conf.get("pay_mode")) && est.compareTo(wallet(shop)) > 0) {
            json(res, 200, PosJson.map("ok", 0, "err", "충전금이 모자랍니다 (예상 " + est.setScale(0, RoundingMode.UP) + "원, 남은 " + wallet(shop) + "원)")); return;
        }
        // 보낼 시각 (광고는 밤 9시 ~ 아침 8시 피함)
        LocalDateTime now = LocalDateTime.now(KST), at = now;
        if (!when.isEmpty()) {
            try { at = LocalDateTime.parse(when.length() == 16 ? when + ":00" : when, DateTimeFormatter.ISO_LOCAL_DATE_TIME); }
            catch (Exception e) { json(res, 200, PosJson.map("ok", 0, "err", "예약 시각을 확인해 주세요")); return; }
            if (at.isBefore(now.minusMinutes(1))) { json(res, 200, PosJson.map("ok", 0, "err", "예약 시각이 지났습니다")); return; }
            if (at.isAfter(now.plusDays(30))) { json(res, 200, PosJson.map("ok", 0, "err", "예약은 30일 안으로 해 주세요")); return; }
        }
        String moved = "";
        if (adv && !test && quiet(at)) {
            at = at.getHour() >= 21 ? at.toLocalDate().plusDays(1).atTime(8, 0) : at.toLocalDate().atTime(8, 0);
            moved = "광고는 밤 9시 ~ 아침 8시에 보낼 수 없어 " + at.format(DateTimeFormatter.ofPattern("M월 d일 H시")) + " 로 예약했습니다.";
        }
        final String fBody = body, fTitle = title, fBtnNm = btnNm, fBtnUrl = btnUrl;
        final Timestamp fAt = Timestamp.valueOf(at);
        KeyHolder kh = new GeneratedKeyHolder();
        jdbc.update(con -> {
            java.sql.PreparedStatement ps = con.prepareStatement("INSERT INTO msg_job (shop_no, kind, ad_yn, tpl_id, title, body, btn_nm, btn_url, fb_yn, target_cnt, send_at, status, user_id, reg_dt) " +
                    "VALUES (?,?,?,?,?,?,?,?,?,?,?,'R',?,NOW())", java.sql.Statement.RETURN_GENERATED_KEYS);
            ps.setString(1, shop); ps.setString(2, kind); ps.setString(3, adv ? "Y" : "N");
            if (tpl > 0) ps.setInt(4, tpl); else ps.setNull(4, java.sql.Types.INTEGER);
            ps.setString(5, fTitle); ps.setString(6, fBody); ps.setString(7, fBtnNm.isEmpty() ? null : fBtnNm); ps.setString(8, fBtnUrl.isEmpty() ? null : fBtnUrl);
            ps.setString(9, "S".equals(kind) ? "N" : "N".equals(fb) ? "N" : "Y"); ps.setInt(10, n); ps.setTimestamp(11, fAt); ps.setString(12, w.id);
            return ps;
        }, kh);
        long job = kh.getKey().longValue();
        List<Object[]> rows = new ArrayList<>();
        int seq = 0;
        for (Map<String, Object> t : tg) {
            String b = fill(body, t, shopNm, adv, conf);
            rows.add(new Object[]{job, ++seq, t.get("mem_no"), cut(str(t.get("mem_nm")), 40), str(t.get("hp")), cut(b, 1200)});
        }
        jdbc.batchUpdate("INSERT INTO msg_target (job_id, seq, mem_no, mem_nm, hp, body, result) VALUES (?,?,?,?,?,?,'W')", rows);
        logAct(w.id, "MSG", "#" + job + " " + kind + " " + n + "명 " + fTitle, req);
        json(res, 200, PosJson.map("ok", 1, "job", job, "cnt", n, "at", at.format(DT), "moved", moved, "est", est.setScale(0, RoundingMode.UP)));
        wake();   // 바로 보내기는 바로, 예약은 (msg.worker.sec=0 일 때) 그 시각에 확인하도록 예약
    }

    /** 칸 채우기 + 광고 문구 */
    static String fill(String body, Map<String, Object> t, String shopNm, boolean ad, Map<String, Object> conf) {
        String pt = String.format("%,d", lng(t.get("point_bal")));
        String b = body.replace("#{이름}", str(t.get("mem_nm"))).replace("#{매장}", nz(shopNm)).replace("#{포인트}", pt).replace("#{등급}", str(t.get("gnm")));
        if (ad) b = "(광고) " + nz(shopNm) + "\n" + b + "\n\n무료수신거부 " + str(conf.get("optout_tel"));
        return b;
    }

    static int bytes(String s) { return s.getBytes(EUCKR).length; }

    static boolean quiet(LocalDateTime t) { return t.getHour() >= 21 || t.getHour() < 8; }

    // ================================================================== 설정 · 한도 · 충전금
    Map<String, Object> conf(String shop) {
        List<Map<String, Object>> c = jdbc.queryForList("SELECT * FROM msg_conf WHERE shop_no IN (?, '*') ORDER BY shop_no = '*'", shop);
        if (c.isEmpty()) {
            Map<String, Object> d = new HashMap<>();
            d.put("at_lim", 1000); d.put("bm_lim", 500); d.put("sm_lim", 300); d.put("at_price", 8); d.put("bm_price", 25); d.put("sms_price", 12); d.put("lms_price", 30);
            d.put("pay_mode", "W"); d.put("warn80_yn", "Y"); d.put("over_yn", "N");
            return d;
        }
        return c.get(0);
    }

    static BigDecimal[] prices(Map<String, Object> c) {
        return new BigDecimal[]{bd(c.get("at_price")), bd(c.get("bm_price")), bd(c.get("sms_price")), bd(c.get("lms_price"))};
    }

    static Map<String, Object> unitPrices(Map<String, Object> c) {
        BigDecimal[] p = prices(c);
        return PosJson.map("A", p[0], "B", p[1], "S", p[2], "L", p[3]);
    }

    BigDecimal wallet(String shop) {
        List<BigDecimal> v = jdbc.queryForList("SELECT bal FROM msg_wallet WHERE shop_no = ?", BigDecimal.class, shop);
        return v.isEmpty() || v.get(0) == null ? BigDecimal.ZERO : v.get(0);
    }

    /** 이번 달 보낸 (예약 포함, 취소 · 시험 빼고) 건수 */
    Map<String, Long> used(String shop, LocalDate month) {
        Map<String, Long> u = new HashMap<>();
        u.put("A", 0L); u.put("B", 0L); u.put("S", 0L);
        LocalDate b = month.withDayOfMonth(1);
        jdbc.query("SELECT kind, SUM(target_cnt) FROM msg_job WHERE shop_no = ? AND status <> 'X' AND auto_yn = 'N' AND title NOT LIKE '[시험]%' AND send_at >= ? AND send_at < ? GROUP BY kind",
                (RowCallbackHandler) rs -> u.put(rs.getString(1), rs.getLong(2)), shop, java.sql.Date.valueOf(b), java.sql.Date.valueOf(b.plusMonths(1)));
        return u;
    }

    Map<String, Long> remain(String shop, Map<String, Object> conf) {
        Map<String, Long> u = used(shop, LocalDate.now(KST));
        Map<String, Long> r = new HashMap<>();
        r.put("A", lng(conf.get("at_lim")) - u.get("A"));
        r.put("B", lng(conf.get("bm_lim")) - u.get("B"));
        r.put("S", lng(conf.get("sm_lim")) - u.get("S"));
        return r;
    }

    // ================================================================== 보낸 내역
    @GetMapping("/stat/msg/hist.json")
    public void hist(@RequestParam(value = "from", defaultValue = "") String from, @RequestParam(value = "to", defaultValue = "") String to,
                     @RequestParam(value = "shop", defaultValue = "") String shop, @RequestParam(value = "kind", defaultValue = "") String kind,
                     @RequestParam(value = "status", defaultValue = "") String status, @RequestParam(value = "hp4", defaultValue = "") String hp4,
                     HttpServletRequest req, HttpServletResponse res) throws IOException {
        Who w = api(req, res, false);
        if (w == null) return;
        try {
            F f = filter(w, from, to, shop);
            List<Object> a = new ArrayList<Object>(Arrays.asList(f.d1, java.sql.Date.valueOf(f.d2.toLocalDate().plusDays(1))));
            StringBuilder wh = new StringBuilder(" WHERE j.send_at >= ? AND j.send_at < ? AND " + inList("j.shop_no", f.shops, a));
            if (Arrays.asList("A", "B", "S").contains(kind)) { wh.append(" AND j.kind = ?"); a.add(kind); }
            if ("F".equals(status)) wh.append(" AND j.fail_cnt > 0");
            else if (Arrays.asList("R", "S", "D", "X").contains(status)) { wh.append(" AND j.status = ?"); a.add(status); }
            String h4 = hp4.replaceAll("[^0-9]", "");
            if (h4.length() == 4) { wh.append(" AND EXISTS (SELECT 1 FROM msg_target t WHERE t.job_id = j.job_id AND t.hp LIKE ?)"); a.add("%" + h4); }
            Map<String, Object> k = jdbc.queryForMap("SELECT COUNT(*) AS jobs, IFNULL(SUM(j.target_cnt), 0) AS cnt, IFNULL(SUM(j.ok_cnt), 0) AS ok, IFNULL(SUM(j.fb_cnt), 0) AS fb, " +
                    "IFNULL(SUM(j.fail_cnt), 0) AS fail, IFNULL(SUM(j.cost), 0) AS cost FROM msg_job j" + wh + " AND j.status <> 'X'", a.toArray());
            List<Map<String, Object>> jobs = jdbc.queryForList("SELECT j.job_id AS id, DATE_FORMAT(j.send_at, '%m-%d %H:%i') AS at, IFNULL(s.shop_nm, j.shop_no) AS shop, j.kind, j.ad_yn AS ad, " +
                    "j.title, CASE WHEN j.auto_yn = 'Y' THEN '자동' ELSE j.user_id END AS who, j.target_cnt AS cnt, j.ok_cnt AS ok, j.fb_cnt AS fb, j.fail_cnt AS fail, " +
                    "j.cost, j.status FROM msg_job j LEFT JOIN pos_shop s ON s.shop_no = j.shop_no" + wh + " ORDER BY j.send_at DESC LIMIT 300", a.toArray());
            json(res, 200, PosJson.map("ok", 1, "kpi", k, "jobs", jobs));
        } catch (Denied e) {
            json(res, 403, PosJson.map("ok", 0, "err", e.getMessage()));
        } catch (org.springframework.dao.DataAccessException e) {
            json(res, 200, PosJson.map("ok", 0, "err", "표가 없습니다. sql/add_stat.sql 을 실행해 주세요."));
        }
    }

    /** 한 번 보내기 : 내용 + 회원별 결과 (가림) */
    @GetMapping("/stat/msg/job.json")
    public void job(@RequestParam("id") long id, @RequestParam(value = "result", defaultValue = "") String result,
                    @RequestParam(value = "page", defaultValue = "0") int page, HttpServletRequest req, HttpServletResponse res) throws IOException {
        Who w = api(req, res, false);
        if (w == null) return;
        Map<String, Object> j = mine(w, id);
        if (j == null) { json(res, 200, PosJson.map("ok", 0, "err", "없는 보내기입니다")); return; }
        Map<String, Object> cnt = jdbc.queryForMap("SELECT SUM(result = 'K') AS k, SUM(result = 'M') AS m, SUM(result = 'F') AS f, SUM(result = 'W') AS w FROM msg_target WHERE job_id = ?", id);
        List<Object> a = new ArrayList<Object>(Collections.singletonList(id));
        String wh = "";
        if (Arrays.asList("K", "M", "F", "W").contains(result)) { wh = " AND result = ?"; a.add(result); }
        final boolean open = w.memDl;
        List<List<Object>> rows = jdbc.query("SELECT mem_nm, hp, result, DATE_FORMAT(sent_dt, '%m-%d %H:%i:%s'), sms_type, IFNULL(fail_msg, '') FROM msg_target WHERE job_id = ?" + wh +
                " ORDER BY seq LIMIT 100 OFFSET " + Math.max(0, page) * 100, (rs, i) -> Arrays.<Object>asList(open ? rs.getString(1) : maskNm(rs.getString(1)),
                maskHp(rs.getString(2)), rs.getString(3), rs.getString(4), rs.getString(5), rs.getString(6)), a.toArray());
        j.put("sample", jdbc.queryForList("SELECT body FROM msg_target WHERE job_id = ? ORDER BY seq LIMIT 1", String.class, id));
        json(res, 200, PosJson.map("ok", 1, "job", j, "cnt", cnt, "rows", rows, "page", page));
    }

    Map<String, Object> mine(Who w, long id) {
        List<Map<String, Object>> j = jdbc.queryForList("SELECT j.job_id AS id, j.shop_no, IFNULL(s.shop_nm, j.shop_no) AS shop, j.kind, j.ad_yn AS ad, j.title, j.body, j.btn_nm, j.btn_url, j.fb_yn, " +
                "j.target_cnt AS cnt, j.ok_cnt AS ok, j.fb_cnt AS fb, j.fail_cnt AS fail, j.cost, j.status, DATE_FORMAT(j.send_at, '%Y-%m-%d %H:%i') AS at, j.user_id, j.tpl_id " +
                "FROM msg_job j LEFT JOIN pos_shop s ON s.shop_no = j.shop_no WHERE j.job_id = ?", id);
        if (j.isEmpty() || !w.shops.contains(str(j.get(0).get("shop_no")))) return null;
        return j.get(0);
    }

    @PostMapping("/stat/msg/cancel")
    public void cancel(@RequestParam("id") long id, HttpServletRequest req, HttpServletResponse res) throws IOException {
        Who w = api(req, res, true);
        if (w == null) return;
        if (mine(w, id) == null) { json(res, 200, PosJson.map("ok", 0, "err", "없는 보내기입니다")); return; }
        int n = jdbc.update("UPDATE msg_job SET status = 'X', done_dt = NOW() WHERE job_id = ? AND status = 'R'", id);
        if (n == 0) { json(res, 200, PosJson.map("ok", 0, "err", "이미 보내기 시작해 취소할 수 없습니다")); return; }
        logAct(w.id, "MSG", "#" + id + " 취소", req);
        json(res, 200, PosJson.map("ok", 1));
    }

    /** 실패한 회원에게 다시 (같은 내용, 바로) */
    @PostMapping("/stat/msg/retry")
    public void retry(@RequestParam("id") long id, HttpServletRequest req, HttpServletResponse res) throws IOException {
        Who w = api(req, res, true);
        if (w == null) return;
        Map<String, Object> j = mine(w, id);
        if (j == null) { json(res, 200, PosJson.map("ok", 0, "err", "없는 보내기입니다")); return; }
        if (!w.hq() && !w.memDl) { json(res, 200, PosJson.map("ok", 0, "err", "이 아이디는 메시지를 보낼 수 없습니다")); return; }
        List<Map<String, Object>> f = jdbc.queryForList("SELECT mem_no, mem_nm, hp, body FROM msg_target WHERE job_id = ? AND result = 'F' AND IFNULL(fail_msg, '') NOT LIKE '수신거부%'", id);
        if (f.isEmpty()) { json(res, 200, PosJson.map("ok", 0, "err", "다시 보낼 실패 회원이 없습니다")); return; }
        LocalDateTime at = LocalDateTime.now(KST);
        if ("Y".equals(j.get("ad")) && quiet(at)) at = at.getHour() >= 21 ? at.toLocalDate().plusDays(1).atTime(8, 0) : at.toLocalDate().atTime(8, 0);
        final Timestamp fAt = Timestamp.valueOf(at);
        KeyHolder kh = new GeneratedKeyHolder();
        jdbc.update(con -> {
            java.sql.PreparedStatement ps = con.prepareStatement("INSERT INTO msg_job (shop_no, kind, ad_yn, tpl_id, title, body, btn_nm, btn_url, fb_yn, target_cnt, send_at, status, user_id, reg_dt) " +
                    "SELECT shop_no, kind, ad_yn, tpl_id, LEFT(CONCAT('[다시] ', title), 60), body, btn_nm, btn_url, fb_yn, ?, ?, 'R', ?, NOW() FROM msg_job WHERE job_id = ?",
                    java.sql.Statement.RETURN_GENERATED_KEYS);
            ps.setInt(1, f.size()); ps.setTimestamp(2, fAt); ps.setString(3, w.id); ps.setLong(4, id);
            return ps;
        }, kh);
        long nj = kh.getKey().longValue();
        List<Object[]> rows = new ArrayList<>();
        int seq = 0;
        for (Map<String, Object> t : f) rows.add(new Object[]{nj, ++seq, t.get("mem_no"), t.get("mem_nm"), t.get("hp"), t.get("body")});
        jdbc.batchUpdate("INSERT INTO msg_target (job_id, seq, mem_no, mem_nm, hp, body, result) VALUES (?,?,?,?,?,?,'W')", rows);
        logAct(w.id, "MSG", "#" + nj + " 다시 보내기 (#" + id + " 실패 " + f.size() + "명)", req);
        wake();
        json(res, 200, PosJson.map("ok", 1, "job", nj, "cnt", f.size()));
    }

    @GetMapping("/stat/msg/job.csv")
    public void jobCsv(@RequestParam("id") long id, HttpServletRequest req, HttpServletResponse res) throws IOException {
        Who w = api(req, res, false);
        if (w == null) return;
        if (mine(w, id) == null) { json(res, 200, PosJson.map("ok", 0, "err", "없는 보내기입니다")); return; }
        final boolean open = w.memDl;
        List<List<Object>> rows = jdbc.query("SELECT seq, mem_no, mem_nm, hp, result, sent_dt, sms_type, fail_msg, cost FROM msg_target WHERE job_id = ? ORDER BY seq",
                (rs, i) -> Arrays.<Object>asList(rs.getInt(1), rs.getString(2), open ? rs.getString(3) : maskNm(rs.getString(3)), open ? rs.getString(4) : maskHp(rs.getString(4)),
                        resultNm(rs.getString(5)), rs.getTimestamp(6), "L".equals(rs.getString(7)) ? "장문" : "S".equals(rs.getString(7)) ? "단문" : "", rs.getString(8), rs.getBigDecimal(9)), id);
        logAct(w.id, "DL", "보내기 #" + id + " 결과 " + rows.size() + "줄", req);
        csv(res, "보낸결과_" + id + ".csv", Arrays.asList("순번", "회원번호", "이름", "휴대폰", "결과", "보낸 시각", "문자 종류", "실패 이유", "비용"), rows);
    }

    static String resultNm(String r) { return "K".equals(r) ? "카톡" : "M".equals(r) ? "문자" : "F".equals(r) ? "실패" : "기다림"; }

    // ================================================================== 건수 관리
    @GetMapping("/stat/msg/count.json")
    public void count(@RequestParam(value = "month", defaultValue = "") String month, @RequestParam(value = "shop", defaultValue = "") String shop,
                      HttpServletRequest req, HttpServletResponse res) throws IOException {
        Who w = api(req, res, false);
        if (w == null) return;
        try {
            LocalDate mon = month.matches("\\d{4}-\\d{2}") ? LocalDate.parse(month + "-01") : LocalDate.now(KST).withDayOfMonth(1);
            List<Map<String, Object>> shops = new ArrayList<>();
            long[] tot = new long[3];
            BigDecimal cost = BigDecimal.ZERO;
            for (String s : w.shops) {
                Map<String, Object> c = conf(s);
                Map<String, Long> u = used(s, mon);
                BigDecimal mc = jdbc.queryForObject("SELECT IFNULL(SUM(cost), 0) FROM msg_job WHERE shop_no = ? AND status <> 'X' AND send_at >= ? AND send_at < ?", BigDecimal.class,
                        s, java.sql.Date.valueOf(mon), java.sql.Date.valueOf(mon.plusMonths(1)));
                cost = cost.add(mc);
                tot[0] += u.get("A"); tot[1] += u.get("B"); tot[2] += u.get("S");
                shops.add(PosJson.map("no", s, "nm", w.shopNm.get(s), "A", u.get("A"), "B", u.get("B"), "S", u.get("S"),
                        "limA", c.get("at_lim"), "limB", c.get("bm_lim"), "limS", c.get("sm_lim"), "wallet", wallet(s), "payMode", c.get("pay_mode"), "cost", mc));
            }
            // 월별 (12개월)
            List<Object> a = new ArrayList<Object>(Collections.singletonList(java.sql.Date.valueOf(mon.minusMonths(11))));
            a.add(java.sql.Date.valueOf(mon.plusMonths(1)));
            String sw = inList("shop_no", w.shops, a);
            Map<String, long[]> ml = new LinkedHashMap<>();
            for (LocalDate x = mon.minusMonths(11); !x.isAfter(mon); x = x.plusMonths(1)) ml.put(x.toString().substring(0, 7), new long[3]);
            jdbc.query("SELECT DATE_FORMAT(send_at, '%Y-%m'), kind, SUM(target_cnt) FROM msg_job WHERE status <> 'X' AND send_at >= ? AND send_at < ? AND " + sw + " GROUP BY 1, 2",
                    (RowCallbackHandler) rs -> {
                        long[] v = ml.get(rs.getString(1));
                        if (v != null) v["A".equals(rs.getString(2)) ? 0 : "B".equals(rs.getString(2)) ? 1 : 2] = rs.getLong(3);
                    }, a.toArray());
            List<List<Object>> months = new ArrayList<>();
            for (Map.Entry<String, long[]> e : ml.entrySet()) months.add(Arrays.<Object>asList(e.getKey(), e.getValue()[0], e.getValue()[1], e.getValue()[2]));
            List<Object> b = new ArrayList<>();
            String sb = inList("l.shop_no", w.shops, b);
            List<Map<String, Object>> logs = jdbc.queryForList("SELECT DATE_FORMAT(l.log_dt, '%m-%d %H:%i') AS dt, IFNULL(s.shop_nm, l.shop_no) AS shop, l.kind, l.amt, l.bal, IFNULL(l.memo, '') AS memo " +
                    "FROM msg_wallet_log l LEFT JOIN pos_shop s ON s.shop_no = l.shop_no WHERE " + sb + " ORDER BY l.log_id DESC LIMIT 30", b.toArray());
            String cs = w.shops.contains(shop) ? shop : w.shops.isEmpty() ? "" : w.shops.get(0);
            Map<String, Object> conf = cs.isEmpty() ? null : conf(cs);
            // 카카오 발신 프로필 키 = ipserver shop_list.kkokey (kindshop = 01 + 매장번호)
            if (conf != null && ips != null && !"*".equals(cs)) {
                conf = new HashMap<>(conf);
                try {
                    List<String> kk = ips.queryForList("SELECT kkokey FROM shop_list WHERE kindshop = ?", String.class,
                            get("msg.sendmst.kind", "01") + cs);
                    conf.put("sender_key", kk.isEmpty() || kk.get(0) == null ? "" : kk.get(0).trim());
                } catch (RuntimeException e) {
                    log.warn("shop_list.kkokey 읽기 실패 : " + e.getMessage());
                }
            }
            if (conf != null && !w.hq()) { conf.remove("sender_key"); }
            List<Object> c2 = new ArrayList<>();
            String so = inList("o.shop_no", w.shops, c2);
            Long optout = jdbc.queryForObject("SELECT COUNT(*) FROM msg_optout o WHERE " + so, Long.class, c2.toArray());
            json(res, 200, PosJson.map("ok", 1, "month", mon.toString().substring(0, 7), "shops", shops, "tot", Arrays.asList(tot[0], tot[1], tot[2]), "cost", cost, "months", months, "logs", logs,
                    "confShop", cs, "conf", conf, "optout", optout, "hq", w.hq(),
                    "tpls", w.hq() ? jdbc.queryForList("SELECT tpl_id AS id, shop_no AS shop, kind, tpl_code AS code, tpl_nm AS nm, body, btn_nm AS btn, btn_url AS url FROM msg_tpl WHERE use_yn = 'Y' AND kind = 'A' ORDER BY tpl_nm") : null));
        } catch (org.springframework.dao.DataAccessException e) {
            json(res, 200, PosJson.map("ok", 0, "err", "표가 없습니다. sql/add_stat.sql 을 실행해 주세요."));
        }
    }

    /** 카카오 발신 프로필 키 가져오기 : ipserver shop_list.kkokey (kindshop = 01 + 매장번호).  본사만 */
    @GetMapping("/stat/msg/kkokey.json")
    public void kkokey(@RequestParam(value = "shop", defaultValue = "") String shop, HttpServletRequest req, HttpServletResponse res) throws IOException {
        Who w = api(req, res, false);
        if (w == null) return;
        if (!w.hq()) { json(res, 403, PosJson.map("ok", 0, "err", "본사 아이디만 볼 수 있습니다")); return; }
        if (!w.shops.contains(shop)) { json(res, 200, PosJson.map("ok", 0, "err", "매장을 골라 주세요")); return; }
        if (ips == null) { json(res, 200, PosJson.map("ok", 0, "err", "ipserver 연결이 없습니다")); return; }
        String ks = get("msg.sendmst.kind", "01") + shop;
        try {
            List<String> k = ips.queryForList("SELECT kkokey FROM shop_list WHERE kindshop = ?", String.class, ks);
            if (k.isEmpty()) { json(res, 200, PosJson.map("ok", 1, "found", 0, "kindshop", ks, "msg", "ipserver shop_list 에 " + ks + " 가 없습니다")); return; }
            String key = k.get(0) == null ? "" : k.get(0).trim();
            json(res, 200, PosJson.map("ok", 1, "found", key.isEmpty() ? 0 : 1, "kindshop", ks, "key", key,
                    "msg", key.isEmpty() ? ks + " 의 kkokey 가 비어 있습니다" : ""));
        } catch (RuntimeException e) {
            json(res, 200, PosJson.map("ok", 0, "err", "ipserver 읽기 실패 : " + e.getMessage()));
        }
    }

    @PostMapping("/stat/msg/conf")
    public void confSave(HttpServletRequest req, HttpServletResponse res) throws IOException {
        Who w = api(req, res, true);
        if (w == null) return;
        if (!w.hq()) { json(res, 403, PosJson.map("ok", 0, "err", "본사 아이디만 바꿀 수 있습니다")); return; }
        String shop = nz(req.getParameter("shop"));
        if (!"*".equals(shop) && !w.shops.contains(shop)) { json(res, 200, PosJson.map("ok", 0, "err", "매장을 골라 주세요")); return; }
        try {
            jdbc.update("INSERT INTO msg_conf (shop_no, sender_key, sender_tel, optout_tel, at_lim, bm_lim, sm_lim, at_price, bm_price, sms_price, lms_price, pay_mode, warn80_yn, over_yn) " +
                    "VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?) ON DUPLICATE KEY UPDATE sender_key = VALUES(sender_key), sender_tel = VALUES(sender_tel), optout_tel = VALUES(optout_tel), " +
                    "at_lim = VALUES(at_lim), bm_lim = VALUES(bm_lim), sm_lim = VALUES(sm_lim), at_price = VALUES(at_price), bm_price = VALUES(bm_price), sms_price = VALUES(sms_price), " +
                    "lms_price = VALUES(lms_price), pay_mode = VALUES(pay_mode), warn80_yn = VALUES(warn80_yn), over_yn = VALUES(over_yn)",
                    shop, cut(clean(req.getParameter("sender_key")), 60), cut(clean(req.getParameter("sender_tel")).replaceAll("[^0-9-]", ""), 20),
                    cut(clean(req.getParameter("optout_tel")).replaceAll("[^0-9-]", ""), 20),
                    lim(req, "at_lim"), lim(req, "bm_lim"), lim(req, "sm_lim"), price(req, "at_price"), price(req, "bm_price"), price(req, "sms_price"), price(req, "lms_price"),
                    "B".equals(req.getParameter("pay_mode")) ? "B" : "W", "N".equals(req.getParameter("warn80_yn")) ? "N" : "Y", "Y".equals(req.getParameter("over_yn")) ? "Y" : "N");
        } catch (IllegalArgumentException e) {
            json(res, 200, PosJson.map("ok", 0, "err", e.getMessage()));
            return;
        }
        // 카카오 발신 프로필 키는 ipserver shop_list.kkokey 에 저장
        if (!"*".equals(shop) && ips != null) {
            String key = cut(clean(req.getParameter("sender_key")), 60);
            try {
                int n = ips.update("UPDATE shop_list SET kkokey = ? WHERE kindshop = ?", key, get("msg.sendmst.kind", "01") + shop);
                if (n == 0) { json(res, 200, PosJson.map("ok", 0, "err", "ipserver shop_list 에 매장 " + shop + " 이 없어 카카오 키를 저장하지 못했습니다 (다른 설정은 저장됨)")); return; }
            } catch (RuntimeException e) {
                json(res, 200, PosJson.map("ok", 0, "err", "카카오 키 저장 실패 (ipserver) : " + e.getMessage())); return;
            }
        }
        logAct(w.id, "ACCT", "메시지 설정 " + shop, req);
        json(res, 200, PosJson.map("ok", 1));
    }

    static int lim(HttpServletRequest req, String k) {
        int v = num(nz(req.getParameter(k)), -1);
        if (v < 0 || v > 1000000) throw new IllegalArgumentException("한도는 0 ~ 1,000,000 건");
        return v;
    }

    static BigDecimal price(HttpServletRequest req, String k) {
        try {
            BigDecimal v = new BigDecimal(nz(req.getParameter(k)).trim());
            if (v.signum() < 0 || v.compareTo(new BigDecimal(1000)) > 0) throw new IllegalArgumentException("단가는 0 ~ 1,000원");
            return v;
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("단가를 숫자로 넣어 주세요");
        }
    }

    @PostMapping("/stat/msg/charge")
    public void charge(@RequestParam("shop") String shop, @RequestParam("amt") long amt, @RequestParam(value = "memo", defaultValue = "") String memo,
                       HttpServletRequest req, HttpServletResponse res) throws IOException {
        Who w = api(req, res, true);
        if (w == null) return;
        if (!w.hq()) { json(res, 403, PosJson.map("ok", 0, "err", "본사 아이디만 충전할 수 있습니다")); return; }
        if (!w.shops.contains(shop) || amt == 0 || Math.abs(amt) > 100000000L) { json(res, 200, PosJson.map("ok", 0, "err", "매장과 금액을 확인해 주세요")); return; }
        BigDecimal bal = walletAdd(shop, new BigDecimal(amt), amt > 0 ? "C" : "A", null, cut(clean(memo), 100), w.id);
        logAct(w.id, "ACCT", "충전금 " + shop + " " + amt, req);
        json(res, 200, PosJson.map("ok", 1, "bal", bal));
    }

    synchronized BigDecimal walletAdd(String shop, BigDecimal amt, String kind, Long job, String memo, String user) {
        jdbc.update("INSERT INTO msg_wallet (shop_no, bal) VALUES (?, ?) ON DUPLICATE KEY UPDATE bal = bal + VALUES(bal)", shop, amt);
        BigDecimal bal = wallet(shop);
        jdbc.update("INSERT INTO msg_wallet_log (shop_no, kind, amt, bal, job_id, memo, user_id, log_dt) VALUES (?,?,?,?,?,?,?,NOW())", shop, kind, amt, bal, job, memo, user);
        return bal;
    }

    @PostMapping("/stat/msg/tpl")
    public void tplSave(@RequestParam(value = "id", defaultValue = "0") int id, @RequestParam(value = "shop", defaultValue = "") String shop,
                        @RequestParam(value = "kind", defaultValue = "") String kind, @RequestParam(value = "code", defaultValue = "") String code,
                        @RequestParam(value = "nm", defaultValue = "") String nm, @RequestParam(value = "body", defaultValue = "") String body,
                        @RequestParam(value = "btn", defaultValue = "") String btn, @RequestParam(value = "url", defaultValue = "") String url,
                        @RequestParam(value = "del", defaultValue = "") String del, HttpServletRequest req, HttpServletResponse res) throws IOException {
        Who w = api(req, res, true);
        if (w == null) return;
        if (!Arrays.asList("A", "B", "S").contains(kind)) { json(res, 200, PosJson.map("ok", 0, "err", "종류가 없습니다")); return; }
        if ("A".equals(kind) && !w.hq()) { json(res, 403, PosJson.map("ok", 0, "err", "알림톡 템플릿은 본사가 등록합니다 (카카오 승인 뒤)")); return; }
        if (!"*".equals(shop) && !w.shops.contains(shop)) { json(res, 200, PosJson.map("ok", 0, "err", "매장을 골라 주세요")); return; }
        if ("*".equals(shop) && !w.hq()) { json(res, 403, PosJson.map("ok", 0, "err", "모든 매장용은 본사만")); return; }
        if (id > 0) {
            List<String> o = jdbc.queryForList("SELECT shop_no FROM msg_tpl WHERE tpl_id = ?", String.class, id);
            if (o.isEmpty() || (!w.hq() && !w.shops.contains(o.get(0)))) { json(res, 200, PosJson.map("ok", 0, "err", "없는 문구입니다")); return; }
        }
        if ("Y".equals(del)) {
            jdbc.update("UPDATE msg_tpl SET use_yn = 'N' WHERE tpl_id = ?", id);
        } else {
            body = body.replace("\r\n", "\n").trim();
            if (clean(nm).isEmpty() || body.isEmpty() || body.length() > 900) { json(res, 200, PosJson.map("ok", 0, "err", "이름과 내용 (900자까지) 을 넣어 주세요")); return; }
            if (!url.isEmpty() && !url.matches("^https?://.+")) { json(res, 200, PosJson.map("ok", 0, "err", "버튼 주소는 http:// 또는 https:// 로")); return; }
            if (id > 0) jdbc.update("UPDATE msg_tpl SET shop_no = ?, kind = ?, tpl_code = ?, tpl_nm = ?, body = ?, btn_nm = ?, btn_url = ? WHERE tpl_id = ?",
                    shop, kind, cut(clean(code), 40), cut(clean(nm), 50), body, cut(clean(btn), 20), cut(clean(url), 200), id);
            else jdbc.update("INSERT INTO msg_tpl (shop_no, kind, tpl_code, tpl_nm, body, btn_nm, btn_url) VALUES (?,?,?,?,?,?,?)",
                    shop, kind, cut(clean(code), 40), cut(clean(nm), 50), body, cut(clean(btn), 20), cut(clean(url), 200));
        }
        json(res, 200, PosJson.map("ok", 1));
    }

    @PostMapping("/stat/msg/optout")
    public void optout(@RequestParam("shop") String shop, @RequestParam("hp") String hp, @RequestParam(value = "del", defaultValue = "") String del,
                       HttpServletRequest req, HttpServletResponse res) throws IOException {
        Who w = api(req, res, true);
        if (w == null) return;
        String h = hp.replaceAll("[^0-9]", "");
        if (!w.shops.contains(shop) || !h.matches("01[0-9]{8,9}")) { json(res, 200, PosJson.map("ok", 0, "err", "매장과 휴대폰 번호를 확인해 주세요")); return; }
        if ("Y".equals(del)) jdbc.update("DELETE FROM msg_optout WHERE shop_no = ? AND hp = ?", shop, h);
        else jdbc.update("INSERT IGNORE INTO msg_optout (shop_no, hp, memo, reg_dt) VALUES (?,?,?,NOW())", shop, h, "직접 등록 " + w.id);
        logAct(w.id, "MSG", "수신거부 " + ("Y".equals(del) ? "풀기 " : "") + shop + " " + maskHp(h), req);
        json(res, 200, PosJson.map("ok", 1));
    }

    // ================================================================== 발송 일꾼
    private ScheduledExecutorService ex;

    @Override
    public void afterPropertiesSet() {
        ex = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "sens-msg-sender");
            t.setDaemon(true);
            return t;
        });
        // 확인 간격 (sens-pos.properties msg.worker.sec, 기본 30초).  0 = 주기 확인 안 함 :
        //   [보내기] 누를 때 바로 (wake), 예약 발송은 그 시각에 한 번, 500명씩 나눠 보내는 중이면 2초 뒤 이어서
        if (pollSec() > 0) ex.scheduleWithFixedDelay(this::tick, 40, pollSec(), TimeUnit.SECONDS);
        else ex.schedule(this::tick, 40, TimeUnit.SECONDS);   // 톰캣 시작 때 남은 예약 한 번 확인
    }

    int pollSec() {
        try { return Math.max(0, Integer.parseInt(get("msg.worker.sec", "30").trim())); } catch (NumberFormatException e) { return 30; }
    }

    private volatile java.util.concurrent.ScheduledFuture<?> nextRun;

    /** 주기 확인을 끈 경우 (msg.worker.sec=0) : 다음에 확인할 때를 한 번만 예약 */
    void planNext(boolean more) {
        if (pollSec() > 0 || ex == null) return;
        long delay;
        if (more) delay = 2;   // 500명씩 보내는 중 → 바로 이어서
        else {
            Long due = jdbc.queryForObject("SELECT COUNT(*) FROM msg_job WHERE status IN ('R', 'S') AND send_at <= NOW()", Long.class);
            if (due != null && due > 0) delay = 60;   // 광고 야간 대기 등 남은 것 → 1분 뒤 다시
            else {
                Long sec = jdbc.queryForObject("SELECT TIMESTAMPDIFF(SECOND, NOW(), MIN(send_at)) FROM msg_job WHERE status IN ('R', 'S') AND send_at > NOW()", Long.class);
                if (sec == null) return;   // 예약 없음 → [보내기] 누를 때까지 쉼
                delay = Math.max(1, sec + 1);
            }
        }
        java.util.concurrent.ScheduledFuture<?> f = nextRun;
        if (f != null) f.cancel(false);
        nextRun = ex.schedule(this::tick, delay, TimeUnit.SECONDS);
    }

    @Override
    public void destroy() {
        if (ex != null) ex.shutdownNow();
    }

    void wake() {
        if (ex != null) ex.schedule(this::tick, 1, TimeUnit.SECONDS);
    }

    private final Object lock = new Object();

    private volatile long tickWarn = 0;

    void tick() {
        synchronized (lock) {
            try {
                List<Map<String, Object>> jobs = jdbc.queryForList("SELECT job_id, shop_no, kind, ad_yn, fb_yn, btn_nm, btn_url, title, send_at FROM msg_job " +
                        "WHERE status IN ('R', 'S') AND send_at <= NOW() ORDER BY send_at LIMIT 5");
                boolean more = false;
                for (Map<String, Object> j : jobs) {
                    // 광고는 8시까지 기다림 (내 휴대폰으로 보내는 [시험] 은 바로)
                    if ("Y".equals(j.get("ad_yn")) && quiet(LocalDateTime.now(KST)) && !str(j.get("title")).startsWith("[시험]")) continue;
                    run(j);
                    Long w = jdbc.queryForObject("SELECT COUNT(*) FROM msg_target WHERE job_id = ? AND result = 'W'", Long.class, lng(j.get("job_id")));
                    if (w != null && w > 0) more = true;
                }
                planNext(more);
            } catch (org.springframework.dao.DataAccessException e) {
                // 표가 아직 없으면 조용히, 그 밖의 오류는 5분에 한 번 기록
                String m = String.valueOf(e.getMessage());
                if (!m.contains("doesn't exist") && System.currentTimeMillis() - tickWarn > 300000) {
                    tickWarn = System.currentTimeMillis();
                    log.warn("메시지 발송 일꾼 DB 오류 : " + m, e);
                }
            } catch (RuntimeException e) {
                log.warn("메시지 발송 일꾼 오류 : " + e.getMessage(), e);
            }
        }
    }

    void run(Map<String, Object> j) {
        long id = lng(j.get("job_id"));
        System.out.println("[" + LocalDateTime.now(KST).format(DateTimeFormatter.ofPattern("MM-dd HH:mm:ss")) + "] 메시지 보내기 #" + id + " 시작 (" + j.get("kind") + ", 업체 " + get("msg.provider", "TEST") + (ips() ? " ipserver" : "") + ")");
        jdbc.update("UPDATE msg_job SET status = 'S' WHERE job_id = ? AND status = 'R'", id);
        String shop = str(j.get("shop_no")), kind = str(j.get("kind"));
        Map<String, Object> conf = conf(shop);
        BigDecimal[] pr = prices(conf);
        List<Map<String, Object>> tg = jdbc.queryForList("SELECT seq, hp, body, mem_no, mem_nm FROM msg_target WHERE job_id = ? AND result = 'W' ORDER BY seq LIMIT 500", id);
        boolean viaIps = ips();
        int queued = 0;
        for (Map<String, Object> t : tg) {
            String body = str(t.get("body"));
            String[] r = viaIps ? ipsQueue(j, conf, t, body)
                    : provider(kind, "Y".equals(j.get("fb_yn")), conf, str(t.get("hp")), body, str(j.get("btn_nm")), str(j.get("btn_url")));
            String sms = "M".equals(r[0]) ? (bytes(body) > 90 ? "L" : "S") : null;
            BigDecimal c = "K".equals(r[0]) ? ("A".equals(kind) ? pr[0] : pr[1]) : "M".equals(r[0]) ? ("L".equals(sms) ? pr[3] : pr[2]) : BigDecimal.ZERO;
            jdbc.update("UPDATE msg_target SET result = ?, sms_type = ?, sent_dt = NOW(), fail_msg = ?, msg_key = ?, cost = ? WHERE job_id = ? AND seq = ?",
                    r[0], sms, cut(r[1], 100), cut(r[2], 60), c, id, lng(t.get("seq")));
            if (viaIps && "M".equals(r[0])) queued++;
        }
        // 기존 프로그램처럼 보낸 만큼 문자 잔량 (shop_tb.cnt) 을 줄임
        if (queued > 0) {
            try {
                ips.update("UPDATE shop_tb SET cnt = cnt - ? WHERE kindshop = ?", queued, get("msg.sendmst.kind", "01") + shop);
            } catch (RuntimeException e) {
                log.warn("shop_tb 잔량 줄이기 실패 (보내기 #" + id + ", " + queued + "건) : " + e.getMessage());
            }
        }
        Map<String, Object> s = jdbc.queryForMap("SELECT SUM(result = 'K') AS k, SUM(result = 'M') AS m, SUM(result = 'F') AS f, SUM(result = 'W') AS w, IFNULL(SUM(cost), 0) AS c " +
                "FROM msg_target WHERE job_id = ?", id);
        long ok = "S".equals(kind) ? lng(s.get("m")) : lng(s.get("k")), fb = "S".equals(kind) ? 0 : lng(s.get("m"));
        BigDecimal cost = bd(s.get("c")).setScale(0, RoundingMode.HALF_UP);
        boolean done = lng(s.get("w")) == 0;
        jdbc.update("UPDATE msg_job SET ok_cnt = ?, fb_cnt = ?, fail_cnt = ?, cost = ?" + (done ? ", status = 'D', done_dt = NOW()" : "") + " WHERE job_id = ?",
                ok, fb, lng(s.get("f")), cost, id);
        if (done && cost.signum() > 0 && "W".equals(conf.get("pay_mode")) && !ips())
            walletAdd(shop, cost.negate(), "U", id, "보내기 #" + id, "auto");
        if (done) sendMst(j, shop, str(j.get("title")), ok + fb + lng(s.get("f")), ok + fb, lng(s.get("f")));
    }

    /** 발송 업체가 ipserver 대기열 (msg.provider=IPS) 인지 */
    boolean ips() { return ips != null && "IPS".equalsIgnoreCase(get("msg.provider", "TEST")); }

    /**
     * ipserver 남은 건수 = shop_tb.cnt (kindshop = 01 + 매장번호, 문자 잔량)
     *   - 아직 안 보낸 SHOP2026 보내기 (예약 · 보내는 중, send_mst 에 아직 없음) 건수를 뺌.   연결 실패면 Long.MIN_VALUE
     */
    private volatile String ipsInfo = "";   // 마지막 잔량 확인 내용 (화면에 표시)

    long ipsBalance(String shop) {
        String ks = get("msg.sendmst.kind", "01") + shop;
        try {
            List<Number> r = ips.queryForList("SELECT cnt FROM shop_tb WHERE kindshop = ?", Number.class, ks);
            if (r.isEmpty()) { ipsInfo = "shop_tb 에 " + ks + " 없음"; return 0; }
            long b = r.get(0) == null ? 0 : r.get(0).longValue();
            Long p = jdbc.queryForObject("SELECT IFNULL(SUM(target_cnt), 0) FROM msg_job WHERE shop_no = ? AND status IN ('R', 'S')", Long.class, shop);
            long pend = p == null ? 0 : p;
            ipsInfo = ks + " cnt " + b + (pend > 0 ? " - 보낼 예정 " + pend : "");
            return b - pend;
        } catch (RuntimeException e) {
            log.warn("shop_tb 문자 잔량 확인 실패 (" + ks + ") : " + e.getMessage(), e);
            ipsInfo = "ipserver 확인 실패 : " + cut(String.valueOf(e.getMessage()), 120);
            return Long.MIN_VALUE;
        }
    }

    /** 기존 프로그램과 같은 sendkey : kind + 매장번호 + 보낼 날 MMdd + 보내기번호 8자리 (20자) */
    String sendKey(Map<String, Object> j) {
        Object at = j.get("send_at");
        LocalDateTime d = at instanceof Timestamp ? ((Timestamp) at).toLocalDateTime() : LocalDateTime.now(KST);
        return get("msg.sendmst.kind", "01") + str(j.get("shop_no")) + d.format(DateTimeFormatter.ofPattern("MMdd"))
                + String.format("%08d", lng(j.get("job_id")) % 100000000L);
    }

    /**
     * ipserver sms_data 에 한 줄 (stat '' : 에이전트가 처리).  에이전트가 보낸 뒤 send_data 로 옮기고 sms_data 는 지움.
     *   지금은 SMS (단문 90바이트) 만.  알림톡 KKO 는 msg JSON 형식 확인 후 (subname = msg.ips.subname, 보낸 프로그램 표시)
     *   돌려줌 : provider() 와 같음 [M 넣음 / F 실패, 이유, sendkey]
     */
    String[] ipsQueue(Map<String, Object> j, Map<String, Object> conf, Map<String, Object> t, String body) {
        if (!"S".equals(str(j.get("kind")))) return new String[]{"F", "알림톡 연결 전", null};
        if (bytes(body) > 90) return new String[]{"F", "단문 90바이트 넘음", null};
        String call = str(conf.get("sender_tel")).replaceAll("[^0-9]", "");
        if (call.isEmpty()) return new String[]{"F", "매장 발신번호 없음", null};
        String hp = str(t.get("hp")).replaceAll("[^0-9]", "");
        String shop = str(j.get("shop_no")), key = sendKey(j);
        LocalDateTime now = LocalDateTime.now(KST);
        try {
            ips.update("INSERT INTO sms_data (kindshop, memno, memname, sendkey, seq, handno, callno, stat, sdate, stime, msg, subname, msgtype) " +
                            "VALUES (?,?,?,?,?,?,?,'',?,?,?,?,'SMS')",
                    get("msg.sendmst.kind", "01") + shop, str(t.get("mem_no")), cut(str(t.get("mem_nm")), 20), key, lng(t.get("seq")), hp, call,
                    now.format(DateTimeFormatter.BASIC_ISO_DATE), now.format(DateTimeFormatter.ofPattern("HHmm")), body, "");
            return new String[]{"M", "", key};
        } catch (RuntimeException e) {
            log.warn("sms_data 넣기 실패 (보내기 #" + j.get("job_id") + ") : " + e.getMessage());
            return new String[]{"F", "ipserver 넣기 실패", null};
        }
    }

    /**
     * 보내기가 끝나면 기존 프로그램과 같은 방식으로 ipserver send_mst 에 한 줄 기록 (건수 정산용).
     *   설정 msg.sendmst = Y (기본) | N,  msg.sendmst.kind = 01
     *   발송 업체가 TEST 이면 실제로 안 보냈으므로 기록하지 않음 (msg.sendmst.test = Y 이면 기록)
     */
    void sendMst(Map<String, Object> j, String shop, String title, long tot, long ok, long fail) {
        if (ips == null || !"Y".equalsIgnoreCase(get("msg.sendmst", "Y")) || tot <= 0) return;
        if ("TEST".equalsIgnoreCase(get("msg.provider", "TEST")) && !"Y".equalsIgnoreCase(get("msg.sendmst.test", "N"))) return;
        LocalDateTime now = LocalDateTime.now(KST);
        String kind = get("msg.sendmst.kind", "01"), ks = kind + shop, key = sendKey(j);
        String d = now.format(DateTimeFormatter.BASIC_ISO_DATE);
        String remk = title.replace("[시험] ", "").replace("[다시] ", "");
        if (remk.length() > 15) remk = remk.substring(0, 15);
        try {
            Integer n = ips.queryForObject("SELECT COUNT(*) FROM send_mst WHERE sendkey = ?", Integer.class, key);
            if (n != null && n > 0) return;
            ips.update("INSERT INTO send_mst (kind, kindshop, sendkey, syymm, sdate, stime, remk, totcnt, success, fail, sendkindshop, intot, incnt, inservice, finish) " +
                            "VALUES (?,?,?,?,?,?,?,?,?,?,?,0,0,0,'WB')",
                    kind, ks, key, d.substring(0, 6), d, now.format(DateTimeFormatter.ofPattern("HHmm")), remk, tot, ok, fail, shop);
        } catch (RuntimeException e) {
            log.warn("send_mst 기록 실패 (보내기 #" + j.get("job_id") + ") : " + e.getMessage());
        }
    }

    /**
     * 발송 업체로 보내기.  돌려줌 : [결과 K 카톡 / M 문자 / F 실패, 실패 이유, 업체 접수번호]
     *   msg.provider = TEST (기본) : 실제로 보내지 않고 결과만 만듦 (끝 4자리 0000 은 카톡 실패 → 문자, 9999 는 실패).
     *   발송 업체를 정하면 여기에 그 업체 API 호출을 넣습니다 (매장 sender_key · sender_tel 사용).
     */
    String[] provider(String kind, boolean fb, Map<String, Object> conf, String hp, String body, String btnNm, String btnUrl) {
        String p = get("msg.provider", "TEST");
        if ("TEST".equalsIgnoreCase(p)) {
            if (hp.endsWith("9999")) return new String[]{"F", "없는 번호 (시험)", null};
            if (!"S".equals(kind) && hp.endsWith("0000")) return fb ? new String[]{"M", "카톡 사용 안 함 → 문자 (시험)", null} : new String[]{"F", "카톡 사용 안 함 (시험)", null};
            return new String[]{"S".equals(kind) ? "M" : "K", "", "TEST-" + System.nanoTime()};
        }
        return new String[]{"F", "발송 업체 연결 전 (설정 msg.provider=" + p + ")", null};
    }
}
