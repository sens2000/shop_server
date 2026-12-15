package com.sens.lush;

import static com.sens.lush.util.PosConf.*;

import com.sens.lush.util.PosAi;
import com.sens.lush.util.PosJson;
import com.sens.lush.util.PosKko;
import java.io.IOException;
import java.math.BigDecimal;
import java.nio.charset.Charset;
import java.sql.Date;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.*;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;
import org.apache.commons.logging.Log;
import org.apache.commons.logging.LogFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;

/**
 * AI 기능 (2026-12-13)
 *   GET  /stat/ai/brief.json?from&to&shop  : 매출 한 줄 브리핑 (숫자는 서버가 계산, AI 는 문장만)
 *   POST /stat/ai/msg.json                  : 문자 · 브랜드 메시지 문구 초안 3개
 *   AI 설정이 없으면 (ai.claude.key) brief 는 {ok:1, off:1} 로 조용히 넘어감
 *   (2) 이상 감지 : 취소 · 반품 급증, 판매사원 할인 과다, 큰 할인 영수증, 매출 급감 · 급증, 마감 불일치, 전송 끊김 → brief 의 alerts · 브리핑 글
 *   (3) 아침 브리핑 알림톡 : 통계 아이디마다 휴대폰 · 받기 (st_user.brief_yn · brief_hp).  매일 ai.brief.hour (기본 9) 시에 어제 브리핑을
 *       매장 카카오 채널 (shop_list.kkokey → msg_conf → 없으면 회사 키) 로, 매장 알림톡 남은 건수에서 1건.  템플릿 ai.brief.tpl (기본 SENS_BRIEF : #{매장} #{날짜} #{브리핑})
 *       ai.brief.sender=COMPANY 면 회사 채널 (nhn.kko.default_key) 로, 매장 건수에서 빼지 않음
 */
@Controller
public class pos_stat_ai_Controller extends pos_stat_Base implements org.springframework.beans.factory.InitializingBean, org.springframework.beans.factory.DisposableBean {
    private static final Log log = LogFactory.getLog(pos_stat_ai_Controller.class);
    static final Charset EUCKR = Charset.forName("EUC-KR");
    static final String RCPT = pos_stat_Controller.RCPT;

    @Autowired
    private pos_stat_Controller stat;   // hasStaff · userNames

    /** ipserver (알림톡 건수 기록용, 회사 발송은 안 씀) */
    @Autowired(required = false)
    @Qualifier("jdbcIps")
    private JdbcTemplate ips;

    // ================================================================== 매출 브리핑
    static final String BRIEF_SYS =
            "너는 한국 화장품 · 뷰티 매장 사장님에게 매출을 짧게 알려 주는 비서다.\n" +
            "규칙:\n" +
            "- 아래 [자료] 에 있는 숫자와 증감률만 그대로 쓴다. 새 숫자를 계산하거나 지어내지 않는다.\n" +
            "- 3~4문장, '~습니다' 체. 마크다운 · 목록 · 이모지 · 따옴표 꾸밈 없이 평범한 문장만.\n" +
            "- 첫 문장 : 기간 순매출과 비교 기준 대비 증감.\n" +
            "- 다음 : 변화의 이유가 자료에 보이면 (영수건 · 객단가 · 브랜드 · 상품 · 회원/비회원 · 시간대) 한두 가지만.\n" +
            "- 마지막 : 자료에 근거가 있을 때만 오늘 해 볼 일 하나 (예: 잘 팔린 상품 재고 확인, 줄어든 회원에게 문자). 근거가 없으면 쓰지 않는다.\n" +
            "- [주의할 점] 이 있으면 가장 중요한 것 하나를 한 문장으로 꼭 짚는다 (사실만, 누구를 탓하지 않는 말투로).\n" +
            "- 자료가 거의 없으면 (영수건 0) '매출이 없습니다' 정도로 한 문장만.";

    @GetMapping("/stat/ai/brief.json")
    public void brief(@RequestParam(value = "from", defaultValue = "") String from, @RequestParam(value = "to", defaultValue = "") String to,
                      @RequestParam(value = "shop", defaultValue = "") String shop, @RequestParam(value = "again", defaultValue = "") String again,
                      HttpServletRequest req, HttpServletResponse res) throws IOException {
        Who w = api(req, res, false);
        if (w == null) return;
        if (!PosAi.on()) { json(res, 200, PosJson.map("ok", 1, "off", 1)); return; }
        F f;
        try { f = filter(w, from, to, shop); } catch (Denied e) { json(res, 403, PosJson.map("ok", 0, "err", e.getMessage())); return; }
        // AI 사용 매장만 (본사 환경설정).  하나도 없으면 칸을 숨김
        f.shops = PosAi.aiShops(jdbc, f.shops);
        if (f.shops.isEmpty()) { json(res, 200, PosJson.map("ok", 1, "off", 1, "why", "AI 사용 매장이 아닙니다")); return; }
        try {
            List<Map<String, Object>> al = anomalies(f);
            String facts = facts(f) + alertText(al);
            LocalDate today = LocalDate.now(KST);
            boolean live = !f.d2.toLocalDate().isBefore(today);   // 오늘이 든 기간 : 30분마다 새로 (팔릴 때마다 부르지 않게)
            String key = "brief|" + String.join(",", f.shops) + "|" + f.from + "|" + f.to + "|" +
                    (live ? String.valueOf(System.currentTimeMillis() / (30L * 60 * 1000)) : String.valueOf(facts.hashCode())) + ("Y".equals(again) ? "|" + System.nanoTime() : "");
            String txt = PosAi.askCached(w.id, key, BRIEF_SYS, "[자료]\n" + facts, 400);
            logAct(w.id, "AI", "매출 브리핑 " + f.from + "~" + f.to, req);
            json(res, 200, PosJson.map("ok", 1, "text", txt, "at", LocalTime.now(KST).toString().substring(0, 5), "alerts", al));
        } catch (PosAi.AiErr e) {
            json(res, 200, PosJson.map("ok", 0, "err", e.getMessage()));
        }
    }

    /** 이상 감지만 (AI 없이, AI 설정이 없어도 됨) */
    @GetMapping("/stat/ai/alerts.json")
    public void alerts(@RequestParam(value = "from", defaultValue = "") String from, @RequestParam(value = "to", defaultValue = "") String to,
                       @RequestParam(value = "shop", defaultValue = "") String shop, HttpServletRequest req, HttpServletResponse res) throws IOException {
        Who w = api(req, res, false);
        if (w == null) return;
        F f;
        try { f = filter(w, from, to, shop); } catch (Denied e) { json(res, 403, PosJson.map("ok", 0, "err", e.getMessage())); return; }
        f.shops = PosAi.aiShops(jdbc, f.shops);
        json(res, 200, PosJson.map("ok", 1, "alerts", f.shops.isEmpty() ? Collections.emptyList() : anomalies(f)));
    }

    static String alertText(List<Map<String, Object>> al) {
        if (al.isEmpty()) return "";
        StringBuilder b = new StringBuilder("[주의할 점]\n");
        for (Map<String, Object> a : al) b.append("- ").append(a.get("t")).append("\n");
        return b.toString();
    }

    // ================================================================== 이상 감지
    //   기준 : 기간 바로 앞 28일의 하루 평균 (기간이 여러 날이면 하루 평균끼리 비교)
    //   lv = red (꼭 확인) / amber (살펴볼 것).  기준값은 ai.alert.* 로 바꿀 수 있음
    List<Map<String, Object>> anomalies(F f) {
        List<Map<String, Object>> out = new ArrayList<>();
        try {
            long days = f.days();
            LocalDate b2 = f.d1.toLocalDate().minusDays(1), b1 = b2.minusDays(27);
            Date bd1 = Date.valueOf(b1), bd2 = Date.valueOf(b2);
            boolean multi = f.shops.size() > 1;
            Map<String, String> snm = new HashMap<>();
            if (multi) jdbc.query("SELECT shop_no, shop_nm FROM pos_shop", (org.springframework.jdbc.core.RowCallbackHandler) rs -> snm.put(rs.getString(1), rs.getString(2)));

            // 1) 취소 · 반품 (status R 영수증) : 하루 평균이 기준의 2배 넘고 3건 이상
            Map<String, Object> c = one("SELECT SUM(CASE WHEN h.sale_date BETWEEN ? AND ? AND h.status = 'R' THEN 1 ELSE 0 END) AS n, " +
                    "SUM(CASE WHEN h.sale_date BETWEEN ? AND ? AND h.status = 'R' THEN ABS(h.sale_amt) ELSE 0 END) AS a, " +
                    "SUM(CASE WHEN h.sale_date BETWEEN ? AND ? AND h.status = 'R' THEN 1 ELSE 0 END) AS bn FROM sale_h h WHERE h.sale_date BETWEEN ? AND ? AND ",
                    f.shops, f.d1, f.d2, f.d1, f.d2, bd1, bd2, bd1, f.d2);
            double n = num(c.get("n")), bn = num(c.get("bn")) / 28.0 * days;
            if (n >= num(get("ai.alert.cancel_min", "3")) && n >= bn * 2)
                out.add(PosJson.map("lv", "red", "t", "취소 · 반품 " + (long) n + "건 (" + man(bd(c.get("a"))) + ") : 평소 (" + String.format("%.1f", bn) + "건) 의 " + times(n, bn)));

            // 2) 판매사원 할인 과다 : 할인 + 포인트사용 비율이 매장 평소 비율의 1.5배 넘고, 할인 금액 3만 원 이상
            String who = stat.hasStaff() ? "COALESCE(NULLIF(h.staff_id, ''), h.user_id)" : "h.user_id";
            Map<String, Object> sb = one("SELECT SUM(h.disc_amt + IFNULL(h.use_point, 0)) AS dc, SUM(h.tot_amt) AS tot FROM sale_h h WHERE h.status <> 'R' AND h.sale_date BETWEEN ? AND ? AND ",
                    f.shops, bd1, bd2);
            double baseRate = num(sb.get("tot")) > 0 ? num(sb.get("dc")) / num(sb.get("tot")) : 0;
            if (baseRate > 0) {
                List<Object> a = new ArrayList<Object>(Arrays.asList(f.d1, f.d2));
                String sw = inList("h.shop_no", f.shops, a);
                List<Map<String, Object>> st = jdbc.queryForList("SELECT h.shop_no AS sh, IFNULL(" + who + ", '-') AS uid, SUM(h.disc_amt + IFNULL(h.use_point, 0)) AS dc, SUM(h.tot_amt) AS tot, COUNT(*) AS n " +
                        "FROM sale_h h WHERE h.status <> 'R' AND h.sale_date BETWEEN ? AND ? AND " + sw + " GROUP BY 1, 2 HAVING SUM(h.tot_amt) > 0", a.toArray());
                Map<String, String> unm = stat.userNames(f.shops);
                double minAmt = num(get("ai.alert.disc_min", "30000")), rateX = num(get("ai.alert.disc_x", "1.5"));
                for (Map<String, Object> r : st) {
                    double dc = num(r.get("dc")), tot = num(r.get("tot")), rate = dc / tot;
                    if (dc >= minAmt && rate >= baseRate * rateX && rate >= 0.05) {
                        String uid = String.valueOf(r.get("uid"));
                        String nm = (unm.containsKey(uid) ? unm.get(uid) + " (" + uid + ")" : uid) + (multi ? " · " + nmOf(snm, String.valueOf(r.get("sh"))) : "");
                        out.add(PosJson.map("lv", "amber", "t", "판매사원 " + nm + " 할인 · 포인트 " + man(BigDecimal.valueOf(dc)) + " (판매의 " +
                                String.format("%.1f%%", rate * 100) + ", 매장 평소 " + String.format("%.1f%%", baseRate * 100) + ")"));
                    }
                }
            }

            // 3) 큰 할인 영수증 : 할인 + 포인트가 30% 넘고 5만 원 이상 (상위 3)
            List<Object> a3 = new ArrayList<Object>(Arrays.asList(f.d1, f.d2));
            String sw3 = inList("h.shop_no", f.shops, a3);
            for (Map<String, Object> r : jdbc.queryForList("SELECT h.shop_no AS sh, h.sale_no AS no, DATE_FORMAT(h.sale_dt, '%m-%d %H:%i') AS t, h.tot_amt AS tot, " +
                    "h.disc_amt + IFNULL(h.use_point, 0) AS dc FROM sale_h h WHERE h.status <> 'R' AND IFNULL(h.cxl_yn, 'N') = 'N' AND h.sale_date BETWEEN ? AND ? AND " + sw3 +
                    " AND h.tot_amt > 0 AND h.disc_amt + IFNULL(h.use_point, 0) >= GREATEST(?, h.tot_amt * ?) ORDER BY dc DESC LIMIT 3",
                    concat(a3, num(get("ai.alert.big_disc", "50000")), num(get("ai.alert.big_rate", "0.3"))))) {
                out.add(PosJson.map("lv", "amber", "t", "큰 할인 영수증 " + r.get("no") + (multi ? " (" + nmOf(snm, String.valueOf(r.get("sh"))) + ")" : "") + " " + r.get("t") +
                        " : " + man(bd(r.get("tot"))) + " 중 " + man(bd(r.get("dc"))) + " 할인 (" + String.format("%.0f%%", num(r.get("dc")) * 100 / num(r.get("tot"))) + ")"));
            }

            // 4) 매출 급감 · 급증 : 하루면 앞 4주 같은 요일 평균과, 여러 날이면 앞 28일 하루 평균과 (평소 하루 10만 원 이상일 때만)
            Map<String, Object> m = one("SELECT SUM(CASE WHEN h.sale_date BETWEEN ? AND ? THEN h.sale_amt ELSE 0 END) AS a, " +
                    "SUM(CASE WHEN h.sale_date BETWEEN ? AND ? " + (days == 1 ? "AND DAYOFWEEK(h.sale_date) = DAYOFWEEK(?) " : "") + "THEN h.sale_amt ELSE 0 END) AS b FROM sale_h h WHERE h.sale_date BETWEEN ? AND ? AND ",
                    f.shops, days == 1 ? new Object[]{f.d1, f.d2, bd1, bd2, f.d1, bd1, f.d2} : new Object[]{f.d1, f.d2, bd1, bd2, bd1, f.d2});
            double cur = num(m.get("a")) / days, base = num(m.get("b")) / (days == 1 ? 4.0 : 28.0);
            boolean partial = !f.d2.toLocalDate().isBefore(LocalDate.now(KST));   // 오늘이 든 기간은 덜 팔린 게 당연 → 급감은 안 봄
            if (base >= 100000) {
                if (!partial && cur < base * 0.5)
                    out.add(PosJson.map("lv", "red", "t", "매출 급감 : 하루 " + man(BigDecimal.valueOf(cur)) + " (평소 " + man(BigDecimal.valueOf(base)) + " 의 " + String.format("%.0f%%", cur * 100 / base) + ")"));
                else if (cur > base * 2)
                    out.add(PosJson.map("lv", "amber", "t", "매출 급증 : 하루 " + man(BigDecimal.valueOf(cur)) + " (평소 " + man(BigDecimal.valueOf(base)) + " 의 " + times(cur, base) + ")"));
            }

            // 5) 마감 불일치 (POS 마감 금액 ≠ 서버)
            List<Object> a5 = new ArrayList<Object>(Arrays.asList(f.d1, f.d2));
            String sw5 = inList("c.shop_no", f.shops, a5);
            for (Map<String, Object> r : jdbc.queryForList("SELECT c.shop_no AS sh, c.sale_date AS d, c.pos_amt - c.srv_amt AS diff FROM close_log c WHERE c.match_yn = 'N' AND c.sale_date BETWEEN ? AND ? AND " + sw5 +
                    " ORDER BY c.sale_date DESC LIMIT 3", a5.toArray()))
                out.add(PosJson.map("lv", "red", "t", "마감 불일치 " + r.get("d") + (multi ? " " + nmOf(snm, String.valueOf(r.get("sh"))) : "") + " : POS 와 서버가 " + man(bd(r.get("diff"))) + " 다름"));

            // 6) 전송 끊김 (하루 넘게 POS 자료가 안 옴)
            List<Object> a6 = new ArrayList<>();
            for (Map<String, Object> r : jdbc.queryForList("SELECT shop_nm, DATE_FORMAT(last_send_dt, '%m-%d %H:%i') AS t FROM pos_shop WHERE " + inList("shop_no", f.shops, a6) +
                    " AND status <> 'S' AND last_send_dt IS NOT NULL AND last_send_dt < DATE_SUB(NOW(), INTERVAL 1 DAY) ORDER BY last_send_dt LIMIT 3", a6.toArray()))
                out.add(PosJson.map("lv", "red", "t", r.get("shop_nm") + " POS 자료가 " + r.get("t") + " 뒤로 안 옴 (전송 프로그램 확인)"));
        } catch (RuntimeException e) {
            log.warn("이상 감지 실패 : " + e);
        }
        return out;
    }

    private Map<String, Object> one(String sqlHead, List<String> shops, Object... args) {
        List<Object> a = new ArrayList<Object>(Arrays.asList(args));
        return jdbc.queryForMap(sqlHead + inList("h.shop_no", shops, a), a.toArray());
    }
    private static Object[] concat(List<Object> a, Object... more) {
        List<Object> x = new ArrayList<>();
        // 날짜 2개 뒤에 매장 목록, 그 뒤에 more : SQL 물음표 순서와 같음
        x.addAll(a);
        x.addAll(Arrays.asList(more));
        return x.toArray();
    }
    private static double num(Object o) { return o == null ? 0 : bd(o).doubleValue(); }
    private static String times(double a, double b) { return b <= 0 ? "많음" : String.format("%.1f배", a / b); }
    private static String nmOf(Map<String, String> snm, String sh) { String n = snm.get(sh); return n == null || n.isEmpty() ? sh : n; }

    /** 브리핑 자료 (글).  금액은 만 원 단위 글로 바꿔서 줌 (AI 가 계산하지 않게) */
    String facts(F f) {
        StringBuilder b = new StringBuilder();
        LocalDate d1 = f.d1.toLocalDate(), d2 = f.d2.toLocalDate();
        long days = f.days();
        // 비교 기준 : 하루면 지난주 같은 요일, 여러 날이면 바로 앞 같은 길이
        LocalDate p1, p2;
        String cmp;
        if (days == 1) { p1 = d1.minusDays(7); p2 = p1; cmp = "지난주 같은 요일 (" + p1 + ")"; }
        else { p2 = d1.minusDays(1); p1 = p2.minusDays(days - 1); cmp = "바로 앞 " + days + "일 (" + p1 + " ~ " + p2 + ")"; }
        boolean multi = f.shops.size() > 1;
        b.append("기간 : ").append(f.from.equals(f.to) ? f.from : f.from + " ~ " + f.to).append(" (").append(days).append("일)");
        if (multi) b.append(", 매장 ").append(f.shops.size()).append("곳 합계");
        b.append("\n비교 기준 : ").append(cmp).append("\n");
        boolean partial = !d2.isBefore(LocalDate.now(KST));
        if (partial) b.append("주의 : 오늘이 들어 있어 오늘 매출은 ").append(LocalTime.now(KST).toString(), 0, 5).append(" 까지 (비교 기준은 하루 전체)\n");

        Map<String, Object> a = sumH(f.shops, f.d1, f.d2), p = sumH(f.shops, Date.valueOf(p1), Date.valueOf(p2));
        BigDecimal net = bd(a.get("net")), pnet = bd(p.get("net"));
        long rc = lng(a.get("rcpt")), prc = lng(p.get("rcpt"));
        b.append("순매출 : ").append(man(net)).append(" (비교 ").append(man(pnet)).append(", ").append(pct(net, pnet)).append(")\n");
        b.append("영수건 : ").append(rc).append("건 (비교 ").append(prc).append("건, ").append(pct(BigDecimal.valueOf(rc), BigDecimal.valueOf(prc))).append(")\n");
        BigDecimal avg = rc == 0 ? BigDecimal.ZERO : net.divide(BigDecimal.valueOf(rc), 0, java.math.RoundingMode.HALF_UP);
        BigDecimal pavg = prc == 0 ? BigDecimal.ZERO : pnet.divide(BigDecimal.valueOf(prc), 0, java.math.RoundingMode.HALF_UP);
        b.append("객단가 : ").append(String.format("%,d원", avg.longValue())).append(" (비교 ").append(String.format("%,d원", pavg.longValue())).append(", ").append(pct(avg, pavg)).append(")\n");
        b.append("회원 영수건 : ").append(lng(a.get("mrc"))).append("건 (비교 ").append(lng(p.get("mrc"))).append("건),  비회원 : ").append(rc - lng(a.get("mrc"))).append("건 (비교 ").append(prc - lng(p.get("mrc"))).append("건)\n");
        b.append("할인 + 포인트사용 : ").append(man(bd(a.get("dc")))).append(",  취소 · 반품 : ").append(lng(a.get("ret"))).append("건\n");
        if (rc == 0) return b.toString();

        // 브랜드 상위 5 (판매 줄 금액) + 비교 기간 금액
        List<Object> ba = new ArrayList<Object>(Arrays.asList(f.d1, f.d2, Date.valueOf(p1), Date.valueOf(p2), f.d1, f.d2));
        String sw = inList("h.shop_no", f.shops, ba);
        List<Map<String, Object>> brs = jdbc.queryForList("SELECT COALESCE(NULLIF(d.brand_nm, ''), d.brand_cd, '(없음)') AS nm, " +
                "SUM(CASE WHEN h.sale_date BETWEEN ? AND ? THEN d.amt ELSE 0 END) AS a, SUM(CASE WHEN h.sale_date BETWEEN ? AND ? THEN d.amt ELSE 0 END) AS p " +
                "FROM sale_d d JOIN sale_h h ON h.shop_no = d.shop_no AND h.sale_no = d.sale_no WHERE (h.sale_date BETWEEN ? AND ? OR h.sale_date BETWEEN ? AND ?) AND " + sw +
                " GROUP BY 1 ORDER BY a DESC LIMIT 5", reorder(ba, f, p1, p2));
        if (!brs.isEmpty()) {
            b.append("브랜드 상위 (판매 금액, 비교) : ");
            for (int i = 0; i < brs.size(); i++) {
                Map<String, Object> r = brs.get(i);
                if (i > 0) b.append(" / ");
                b.append(r.get("nm")).append(" ").append(man(bd(r.get("a")))).append(" (").append(man(bd(r.get("p")))).append(", ").append(pct(bd(r.get("a")), bd(r.get("p")))).append(")");
            }
            b.append("\n");
        }
        // 상품 상위 5 (수량 · 금액)
        List<Object> ia = new ArrayList<Object>(Arrays.asList(f.d1, f.d2));
        String sw2 = inList("h.shop_no", f.shops, ia);
        List<Map<String, Object>> its = jdbc.queryForList("SELECT MAX(IFNULL(NULLIF(d.item_nm, ''), d.item_cd)) AS nm, SUM(d.qty) AS q, SUM(d.amt) AS a " +
                "FROM sale_d d JOIN sale_h h ON h.shop_no = d.shop_no AND h.sale_no = d.sale_no WHERE h.sale_date BETWEEN ? AND ? AND " + sw2 +
                " AND d.item_cd <> '0' GROUP BY d.item_cd ORDER BY a DESC LIMIT 5", ia.toArray());
        if (!its.isEmpty()) {
            b.append("상품 상위 (수량, 금액) : ");
            for (int i = 0; i < its.size(); i++) {
                Map<String, Object> r = its.get(i);
                if (i > 0) b.append(" / ");
                b.append(r.get("nm")).append(" ").append(bd(r.get("q")).stripTrailingZeros().toPlainString()).append("개 ").append(man(bd(r.get("a"))));
            }
            b.append("\n");
        }
        // 시간대 (가장 많이 판 시간)
        List<Object> ha = new ArrayList<Object>(Arrays.asList(f.d1, f.d2));
        List<Map<String, Object>> hs = jdbc.queryForList("SELECT HOUR(h.sale_dt) AS hh, SUM(h.sale_amt) AS a, SUM(CASE WHEN " + RCPT + " THEN 1 ELSE 0 END) AS n FROM sale_h h " +
                "WHERE h.sale_date BETWEEN ? AND ? AND " + inList("h.shop_no", f.shops, ha) + " GROUP BY 1 ORDER BY a DESC LIMIT 2", ha.toArray());
        if (!hs.isEmpty()) {
            b.append("많이 판 시간 : ");
            for (int i = 0; i < hs.size(); i++) {
                if (i > 0) b.append(", ");
                b.append(hs.get(i).get("hh")).append("시 ").append(man(bd(hs.get(i).get("a")))).append(" (").append(lng(hs.get(i).get("n"))).append("건)");
            }
            b.append("\n");
        }
        // 여러 날 : 가장 많이 · 적게 판 날
        if (days > 1) {
            List<Object> da = new ArrayList<Object>(Arrays.asList(f.d1, f.d2));
            List<Map<String, Object>> ds = jdbc.queryForList("SELECT h.sale_date AS d, SUM(h.sale_amt) AS a FROM sale_h h WHERE h.sale_date BETWEEN ? AND ? AND " +
                    inList("h.shop_no", f.shops, da) + " GROUP BY 1 ORDER BY a DESC", da.toArray());
            if (ds.size() > 1) {
                Map<String, Object> hi = ds.get(0), lo = ds.get(ds.size() - 1);
                b.append("가장 많이 판 날 : ").append(hi.get("d")).append(" ").append(man(bd(hi.get("a"))))
                 .append(",  가장 적게 판 날 : ").append(lo.get("d")).append(" ").append(man(bd(lo.get("a")))).append("\n");
            }
        }
        // 여러 매장 : 매장별 상위 3
        if (multi) {
            List<Object> sa = new ArrayList<Object>(Arrays.asList(f.d1, f.d2));
            List<Map<String, Object>> ss = jdbc.queryForList("SELECT MAX(IFNULL(s.shop_nm, h.shop_no)) AS nm, SUM(h.sale_amt) AS a FROM sale_h h LEFT JOIN pos_shop s ON s.shop_no = h.shop_no " +
                    "WHERE h.sale_date BETWEEN ? AND ? AND " + inList("h.shop_no", f.shops, sa) + " GROUP BY h.shop_no ORDER BY a DESC LIMIT 3", sa.toArray());
            if (!ss.isEmpty()) {
                b.append("매장 상위 : ");
                for (int i = 0; i < ss.size(); i++) { if (i > 0) b.append(" / "); b.append(ss.get(i).get("nm")).append(" ").append(man(bd(ss.get(i).get("a")))); }
                b.append("\n");
            }
        }
        return b.toString();
    }

    /** 브랜드 조회 물음표 순서 : 기간 · 비교 (SUM 안) → 기간 OR 비교 (WHERE) → 매장 */
    private Object[] reorder(List<Object> ba, F f, LocalDate p1, LocalDate p2) {
        List<Object> o = new ArrayList<Object>(Arrays.asList(f.d1, f.d2, Date.valueOf(p1), Date.valueOf(p2), f.d1, f.d2, Date.valueOf(p1), Date.valueOf(p2)));
        o.addAll(ba.subList(6, ba.size()));
        return o.toArray();
    }

    private Map<String, Object> sumH(List<String> shops, Date d1, Date d2) {
        List<Object> a = new ArrayList<Object>(Arrays.asList(d1, d2));
        String nonMem = "(IFNULL(h.mem_no, '') = '' OR RIGHT(h.mem_no, 6) = '999999')";
        return jdbc.queryForMap("SELECT IFNULL(SUM(h.tot_amt) - SUM(h.disc_amt) - SUM(IFNULL(h.use_point, 0)), 0) AS net, " +
                "IFNULL(SUM(CASE WHEN " + RCPT + " THEN 1 ELSE 0 END), 0) AS rcpt, " +
                "IFNULL(SUM(CASE WHEN " + RCPT + " AND NOT " + nonMem + " THEN 1 ELSE 0 END), 0) AS mrc, " +
                "IFNULL(SUM(h.disc_amt) + SUM(IFNULL(h.use_point, 0)), 0) AS dc, IFNULL(SUM(CASE WHEN h.status = 'R' THEN 1 ELSE 0 END), 0) AS ret " +
                "FROM sale_h h WHERE h.sale_date BETWEEN ? AND ? AND " + inList("h.shop_no", shops, a), a.toArray());
    }

    static BigDecimal bd(Object o) {
        if (o == null) return BigDecimal.ZERO;
        if (o instanceof BigDecimal) return (BigDecimal) o;
        try { return new BigDecimal(String.valueOf(o)); } catch (NumberFormatException e) { return BigDecimal.ZERO; }
    }

    /** 금액 글 : 1만 원 넘으면 "312만 원", 1억 넘으면 "1억 2,300만 원" */
    static String man(BigDecimal v) {
        long n = v.setScale(0, java.math.RoundingMode.HALF_UP).longValue(), a = Math.abs(n);
        String s = n < 0 ? "-" : "";
        if (a < 10000) return s + String.format("%,d원", a);
        long m = Math.round(a / 10000.0);
        if (m >= 10000) return s + (m / 10000) + "억" + (m % 10000 == 0 ? "" : " " + String.format("%,d", m % 10000) + "만") + " 원";
        return s + String.format("%,d", m) + "만 원";
    }

    /** 증감률 글 */
    static String pct(BigDecimal a, BigDecimal p) {
        if (p.signum() == 0) return a.signum() == 0 ? "변화 없음" : "비교 기간 0";
        double x = a.subtract(p).doubleValue() * 100 / Math.abs(p.doubleValue());
        return (x >= 0 ? "+" : "") + String.format("%.1f%%", x);
    }

    // ================================================================== 문자 · 브랜드 메시지 문구 초안
    static final String MSG_SYS =
            "너는 한국 화장품 · 뷰티 매장이 회원에게 보내는 문자 · 카카오 메시지 문구를 쓰는 카피라이터다.\n" +
            "규칙:\n" +
            "- 서로 다른 접근으로 3개 안을 쓴다 (예: 혜택 강조 / 다정한 안부 / 짧고 간결).\n" +
            "- 사장님이 준 내용 (행사 · 혜택 · 기간 · 상품) 만 쓴다. 할인율 · 가격 · 날짜 · 사은품을 지어내지 않는다. 내용에 없으면 '매장에 들러 주세요' 정도로만.\n" +
            "- 쓸 수 있는 자리 표시는 #{이름} #{매장} #{포인트} #{등급} 뿐이다 (그대로 적으면 보낼 때 바뀜). 다른 #{...} 는 쓰지 않는다.\n" +
            "- '(광고)', 맨 앞 매장 이름 머리, 수신거부 · 080 번호는 쓰지 않는다 (보낼 때 자동으로 붙음).\n" +
            "- 과장 · 의학적 효능 (치료, 완치, 100% 등) · 불안 조장 표현 금지. 화장품법 · 표시광고법에 걸릴 말 금지.\n" +
            "- 이모지는 쓰지 않는다 (문자에서 깨질 수 있음). 특수기호는 ★ ♥ ▶ · 정도만.\n" +
            "- 출력은 JSON 배열만, 다른 말 없이 : [{\"label\":\"혜택 강조\",\"body\":\"...\"},{\"label\":\"...\",\"body\":\"...\"},{\"label\":\"...\",\"body\":\"...\"}]";

    @PostMapping("/stat/ai/msg.json")
    public void msg(@RequestParam(value = "shop", defaultValue = "") String shop, @RequestParam(value = "kind", defaultValue = "S") String kind,
                    @RequestParam(value = "what", defaultValue = "") String what, @RequestParam(value = "target", defaultValue = "") String target,
                    @RequestParam(value = "tone", defaultValue = "") String tone, @RequestParam(value = "sms90", defaultValue = "N") String sms90,
                    HttpServletRequest req, HttpServletResponse res) throws IOException {
        Who w = api(req, res, true);
        if (w == null) return;
        String sh = shop.trim();
        if (!sh.isEmpty() && !w.shops.contains(sh)) { json(res, 403, PosJson.map("ok", 0, "err", "볼 수 없는 매장입니다")); return; }
        List<String> ais = PosAi.aiShops(jdbc, sh.isEmpty() ? w.shops : Collections.singletonList(sh));
        if (ais.isEmpty()) { json(res, 200, PosJson.map("ok", 0, "err", "AI 기능을 쓰지 않는 매장입니다. 본사에 신청해 주세요.")); return; }
        String wt = what.trim();
        if (wt.length() < 2) { json(res, 200, PosJson.map("ok", 0, "err", "무엇을 알릴지 적어 주세요 (예: 겨울 세일 20%, 12월 20일까지)")); return; }
        if (wt.length() > 500) wt = wt.substring(0, 500);
        String tg = target.trim().length() > 300 ? target.trim().substring(0, 300) : target.trim();
        boolean s90 = "Y".equals(sms90) && "S".equals(kind);
        String shopNm = sh.isEmpty() ? "" : nz(w.shopNm.get(sh));
        StringBuilder u = new StringBuilder();
        u.append("매장 : ").append(shopNm.isEmpty() ? "(매장 이름은 #{매장} 으로)" : shopNm).append("\n");
        u.append("보내는 방법 : ").append("B".equals(kind) ? "카카오 브랜드 메시지 (400자 안, 3~6줄)" : s90 ? "문자 단문 : 한글 40자 안 (공백 포함, #{이름} 은 3자로 계산), 한두 줄" : "문자 (장문 가능, 300자 안, 3~6줄)").append("\n");
        if (!tg.isEmpty()) u.append("받는 회원 : ").append(tg).append("\n");
        if (!tone.trim().isEmpty()) u.append("말투 : ").append(cut(tone.trim(), 30)).append("\n");
        u.append("알릴 내용 (사장님이 적은 것) : ").append(wt);
        try {
            String a = PosAi.ask(w.id, MSG_SYS, u.toString(), 1200);
            List<?> arr = PosAi.jsonArray(a);
            List<Map<String, Object>> out = new ArrayList<>();
            if (arr != null) for (Object o : arr) {
                if (!(o instanceof Map)) continue;
                String body = clean2(String.valueOf(((Map<?, ?>) o).get("body")));
                if (body.isEmpty() || "null".equals(body)) continue;
                String lb = String.valueOf(((Map<?, ?>) o).get("label"));
                out.add(PosJson.map("label", "null".equals(lb) ? "안 " + (out.size() + 1) : cut(lb, 20), "body", body, "bytes", bytes(body)));
                if (out.size() >= 3) break;
            }
            if (out.isEmpty()) { json(res, 200, PosJson.map("ok", 0, "err", "AI 답을 읽지 못했습니다. 다시 해 주세요.")); return; }
            logAct(w.id, "AI", "문구 초안 " + ("B".equals(kind) ? "브랜드" : "문자") + (sh.isEmpty() ? "" : " 매장 " + sh), req);
            json(res, 200, PosJson.map("ok", 1, "drafts", out));
        } catch (PosAi.AiErr e) {
            json(res, 200, PosJson.map("ok", 0, "err", e.getMessage()));
        }
    }

    /** AI 문구 다듬기 : 앞뒤 공백, 맨 앞 (광고) · 끝 수신거부 줄이 붙어 오면 뺌, 허용 안 된 자리 표시는 그대로 두되 화면에서 보임 */
    static String clean2(String s) {
        if (s == null) return "";
        String t = s.replace("\r", "").trim();
        t = t.replaceFirst("^\\(광고\\)\\s*", "");
        t = t.replaceAll("\\n?[^\\n]*(수신거부|080-?\\d{3,4}-?\\d{4})[^\\n]*$", "").trim();
        return t;
    }

    /** 문자 바이트 (EUC-KR, 자리 표시는 보낼 때 값으로 바뀌므로 대략 #{이름} = 6바이트로) */
    static int bytes(String s) {
        String t = s.replace("#{이름}", "홍길동").replace("#{매장}", "매장이름").replace("#{포인트}", "12,000").replace("#{등급}", "VIP");
        return t.getBytes(EUCKR).length;
    }

    // ================================================================== 아침 매출 브리핑 알림톡
    //   통계 아이디마다 : st_user.brief_yn (Y 받기) · brief_hp (휴대폰) · brief_last (마지막으로 보낸 날)
    //   매일 ai.brief.hour (기본 9) 시 ~ 21시 사이 5분마다 확인 → 오늘 안 보낸 아이디에 어제 브리핑
    //   설정 : ai.brief.tpl (회사 채널 알림톡 템플릿 코드, 기본 SENS_BRIEF),  ai.brief.on (N 이면 자동 발송 끔)
    private static volatile boolean colOk = false;
    void briefCol() {
        if (colOk) return;
        String[][] cols = {{"brief_yn", "CHAR(1) NOT NULL DEFAULT 'N' COMMENT '아침 매출 브리핑 알림톡 받기'"},
                {"brief_hp", "VARCHAR(20) NULL COMMENT '브리핑 받을 휴대폰'"}, {"brief_last", "DATE NULL COMMENT '브리핑 마지막으로 보낸 날'"}};
        for (String[] c : cols) {
            Integer n = jdbc.queryForObject("SELECT COUNT(*) FROM information_schema.COLUMNS WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'st_user' AND COLUMN_NAME = ?", Integer.class, c[0]);
            if (n == null || n == 0) jdbc.execute("ALTER TABLE st_user ADD COLUMN " + c[0] + " " + c[1]);
        }
        colOk = true;
    }

    @GetMapping("/stat/ai/brief_conf.json")
    public void briefConf(HttpServletRequest req, HttpServletResponse res) throws IOException {
        Who w = api(req, res, false);
        if (w == null) return;
        briefCol();
        Map<String, Object> u = jdbc.queryForMap("SELECT brief_yn, IFNULL(brief_hp, '') AS hp, brief_last FROM st_user WHERE user_id = ?", w.id);
        boolean kko = !get("nhn.kko.appkey", "").isEmpty() && !(company() ? get("nhn.kko.default_key", "") : PosKko.senderKey(jdbc, ips, sendShop(w))).isEmpty();
        json(res, 200, PosJson.map("ok", 1, "yn", u.get("brief_yn"), "hp", u.get("hp"), "last", u.get("brief_last") == null ? "" : String.valueOf(u.get("brief_last")),
                "ai", PosAi.on() && !PosAi.aiShops(jdbc, w.shops).isEmpty() ? 1 : 0, "kko", kko ? 1 : 0, "company", company() ? 1 : 0,
                "hour", hour(), "auto", "N".equalsIgnoreCase(get("ai.brief.on", "Y")) ? 0 : 1));
    }

    @PostMapping("/stat/ai/brief_conf")
    public void briefSave(@RequestParam(value = "yn", defaultValue = "N") String yn, @RequestParam(value = "hp", defaultValue = "") String hp,
                          HttpServletRequest req, HttpServletResponse res) throws IOException {
        Who w = api(req, res, true);
        if (w == null) return;
        briefCol();
        String h = hp.replaceAll("[^0-9]", "");
        if ("Y".equals(yn) && !h.matches("01[0-9]{8,9}")) { json(res, 200, PosJson.map("ok", 0, "err", "휴대폰 번호를 확인해 주세요 (010 으로 시작)")); return; }
        jdbc.update("UPDATE st_user SET brief_yn = ?, brief_hp = ? WHERE user_id = ?", "Y".equals(yn) ? "Y" : "N", h.isEmpty() ? null : h, w.id);
        logAct(w.id, "AI", "아침 브리핑 알림톡 " + ("Y".equals(yn) ? "받기 " + mask(h) : "안 받기"), req);
        json(res, 200, PosJson.map("ok", 1));
    }

    /** 시험 : 지금 내 휴대폰으로 (어제 브리핑) */
    @PostMapping("/stat/ai/brief_test")
    public void briefTest(@RequestParam(value = "hp", defaultValue = "") String hp, HttpServletRequest req, HttpServletResponse res) throws IOException {
        Who w = api(req, res, true);
        if (w == null) return;
        String h = hp.replaceAll("[^0-9]", "");
        if (!h.matches("01[0-9]{8,9}")) { json(res, 200, PosJson.map("ok", 0, "err", "휴대폰 번호를 확인해 주세요")); return; }
        Map<String, Object> r = sendBrief(w, h, LocalDate.now(KST).minusDays(1), true);
        logAct(w.id, "AI", "아침 브리핑 시험 " + mask(h) + " : " + r.get("msg"), req);
        json(res, 200, r);
    }

    /** 브리핑 만들어 알림톡으로.  {ok, msg, text} */
    Map<String, Object> sendBrief(Who w, String hp, LocalDate day, boolean force) {
        if (!PosAi.on()) return PosJson.map("ok", 0, "err", "AI 설정 (ai.claude.key) 이 없습니다", "msg", "AI 설정 없음");
        if (w.shops.isEmpty()) return PosJson.map("ok", 0, "err", "볼 수 있는 매장이 없습니다", "msg", "매장 없음");
        // AI 사용 매장만 (본사 환경설정)
        List<String> ais = PosAi.aiShops(jdbc, w.shops);
        if (ais.isEmpty()) return PosJson.map("ok", 0, "err", "AI 기능을 쓰지 않는 매장입니다. 본사에 신청해 주세요.", "msg", "AI 사용 매장 아님");
        String ds = day.toString();
        F f;
        try { f = filter(w, ds, ds, ""); } catch (Denied e) { return PosJson.map("ok", 0, "err", e.getMessage(), "msg", e.getMessage()); }
        f.shops = ais;
        String text;
        try {
            List<Map<String, Object>> al = anomalies(f);
            String facts = facts(f) + alertText(al);
            text = PosAi.askCached(w.id, "brief|" + String.join(",", f.shops) + "|" + ds + "|" + ds + "|" + facts.hashCode(), BRIEF_SYS, "[자료]\n" + facts, 400);
        } catch (PosAi.AiErr e) {
            return PosJson.map("ok", 0, "err", e.getMessage(), "msg", e.getMessage());
        }
        String[] wk = {"월", "화", "수", "목", "금", "토", "일"};
        String label = ais.size() == 1 ? nz(w.shopNm.get(ais.get(0))) : nz(w.nm) + " (" + ais.size() + "곳)";
        Map<String, Object> params = new LinkedHashMap<>();
        params.put("매장", cut(label.isEmpty() ? w.id : label, 40));
        params.put("날짜", day.getMonthValue() + "월 " + day.getDayOfMonth() + "일 (" + wk[day.getDayOfWeek().getValue() - 1] + ")");
        params.put("브리핑", cut(text, 800));
        List<Object> list = Collections.<Object>singletonList(PosJson.map("hp", hp, "mem_no", "", "mem_nm", cut(w.id, 40), "ref", "BRIEF:" + w.id + ":" + ds, "params", params));
        // 매장 카카오 채널로 (매장 남은 건수 1건),  ai.brief.sender=COMPANY 면 회사 채널로
        boolean co = company();
        String shop = sendShop(w);
        if (!co && PosKko.senderKey(jdbc, ips, shop).isEmpty())
            return PosJson.map("ok", 0, "err", "이 매장은 카카오 채널 (발신 프로필 키) 이 없어 알림톡을 보낼 수 없습니다", "msg", "매장 카카오 키 없음");
        Map<String, Object> r = PosKko.send(jdbc, ips, shop, get("ai.brief.tpl", "SENS_BRIEF"), null, list, force, w.id, co);
        boolean ok = num(r.get("ok")) == 1 && (num(r.get("sent")) > 0 || num(r.get("skip")) > 0);
        String msg = ok ? (num(r.get("skip")) > 0 ? "이미 보냄" : num(r.get("test")) == 1 ? "보냄 (시험 모드 : 실제로는 안 감)" : "보냄") : String.valueOf(r.get("err"));
        return PosJson.map("ok", ok ? 1 : 0, "err", ok ? "" : msg, "msg", msg, "text", text);
    }

    /** 브리핑을 어느 채널로 : 기본 매장 (SHOP),  COMPANY 면 회사 */
    private static boolean company() { return "COMPANY".equalsIgnoreCase(get("ai.brief.sender", "SHOP")); }
    /** 보낼 매장 : 매장 아이디는 그 매장, 그룹 · 본사 아이디는 첫 매장 (회사 채널이면 000000) */
    private String sendShop(Who w) {
        if (w.shop != null && !w.shop.isEmpty() && w.shops.contains(w.shop)) return w.shop;
        if (company()) return "000000";
        List<String> ais = PosAi.aiShops(jdbc, w.shops);
        if (!ais.isEmpty()) return ais.get(0);
        return w.shops.isEmpty() ? "000000" : w.shops.get(0);
    }

    private static String mask(String h) { return h.length() >= 8 ? h.substring(0, 3) + "****" + h.substring(h.length() - 4) : h; }
    private static int hour() { try { return Integer.parseInt(get("ai.brief.hour", "9")); } catch (NumberFormatException e) { return 9; } }

    // ------------------------------------------------------------ 자동 발송 (5분마다 확인)
    private ScheduledExecutorService timer;

    /** 스프링이 이 컨트롤러를 만든 뒤 (javax.annotation 없이 : 자바 버전 상관없음) */
    @Override
    public void afterPropertiesSet() {
        timer = Executors.newSingleThreadScheduledExecutor(r -> { Thread t = new Thread(r, "ai-brief"); t.setDaemon(true); return t; });
        timer.scheduleWithFixedDelay(() -> {
            try { tick(); } catch (Throwable e) { log.warn("아침 브리핑 자동 발송 오류 : " + e); }
        }, 2, 5, TimeUnit.MINUTES);
    }

    @Override
    public void destroy() { if (timer != null) timer.shutdownNow(); }

    void tick() {
        if ("N".equalsIgnoreCase(get("ai.brief.on", "Y")) || !PosAi.on() || get("nhn.kko.appkey", "").isEmpty()) return;
        int h = LocalTime.now(KST).getHour();
        if (h < hour() || h >= 21) return;
        briefCol();
        List<Map<String, Object>> us = jdbc.queryForList("SELECT user_id, brief_hp FROM st_user WHERE use_yn = 'Y' AND brief_yn = 'Y' AND IFNULL(brief_hp, '') <> '' " +
                "AND (brief_last IS NULL OR brief_last < CURDATE()) LIMIT 200");
        LocalDate y = LocalDate.now(KST).minusDays(1);
        for (Map<String, Object> u : us) {
            String id = String.valueOf(u.get("user_id"));
            // 먼저 오늘 날짜로 표시 (실패해도 오늘은 다시 안 함 : AI · 알림톡 비용이 되풀이되지 않게)
            jdbc.update("UPDATE st_user SET brief_last = CURDATE() WHERE user_id = ?", id);
            Who w = whoById(id);
            if (w == null) continue;
            Map<String, Object> r = sendBrief(w, String.valueOf(u.get("brief_hp")), y, false);
            logAct(id, "AI", "아침 브리핑 자동 " + y + " : " + r.get("msg"), null);
            if (num(r.get("ok")) != 1) log.warn("아침 브리핑 " + id + " : " + r.get("msg"));
        }
    }

    /** 로그인 없이 아이디로 (자동 발송용) : who() 와 같은 매장 목록 */
    Who whoById(String id) {
        List<Map<String, Object>> u = jdbc.queryForList("SELECT user_id, kind, user_nm, shop_no, mem_dl_yn FROM st_user WHERE user_id = ? AND use_yn = 'Y'", id);
        if (u.isEmpty()) return null;
        Map<String, Object> m = u.get(0);
        Who w = new Who();
        w.id = str(m.get("user_id")); w.kind = str(m.get("kind")); w.nm = str(m.get("user_nm")); w.shop = str(m.get("shop_no"));
        w.memDl = "Y".equals(m.get("mem_dl_yn"));
        List<Map<String, Object>> sh;
        if (w.hq()) sh = jdbc.queryForList("SELECT shop_no, shop_nm FROM pos_shop WHERE status <> 'S' ORDER BY shop_no");
        else if (w.group()) sh = jdbc.queryForList("SELECT p.shop_no, p.shop_nm FROM st_user_shop u JOIN pos_shop p ON p.shop_no = u.shop_no WHERE u.user_id = ? ORDER BY p.shop_no", w.id);
        else sh = jdbc.queryForList("SELECT shop_no, shop_nm FROM pos_shop WHERE shop_no = ?", w.shop);
        for (Map<String, Object> x : sh) { w.shops.add(str(x.get("shop_no"))); w.shopNm.put(str(x.get("shop_no")), str(x.get("shop_nm"))); }
        return w;
    }
}
