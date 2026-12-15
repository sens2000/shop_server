package com.sens.lush;

import static com.sens.lush.util.PosConf.*;

import com.sens.lush.util.PosAi;
import com.sens.lush.util.PosJson;
import com.sens.lush.util.PosStat;
import java.io.IOException;
import java.math.BigDecimal;
import java.sql.Date;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.*;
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
 * AI 고객 조언 (POS 판매 화면, 2026-12-13) : POST /api/ai_cust {"shop_no","key","mem_no","extra","user"}
 *   → {"ok":1,"text":"· …\n· …"}   AI 사용 매장 (pos_shop.ai_yn = Y) 이 아니면 {"ok":0,"off":1,"err"}
 *   서버가 회원의 구매 패턴 · 재구매 시기 · 추천 후보 (우리 매장에 재고 있는 상품) 를 계산하고, AI 는 응대 메모 문장만 씀
 *   개인정보 (이름 · 휴대폰 · 회원번호) 는 AI 에 보내지 않음.  같은 회원은 하루 한 번 답을 저장해 다시 씀
 *   extra : POS 가 아는 것 (다음 등급까지 금액 등) 한두 줄
 */
@Controller
public class pos_ai_cust_Controller {
    private static final Log log = LogFactory.getLog(pos_ai_cust_Controller.class);
    static final String RCPT = "h.status <> 'R' AND IFNULL(h.cxl_yn, 'N') = 'N'";

    @Autowired @Qualifier("jdbcSensdb") private JdbcTemplate jdbc;

    static final String SYS =
            "너는 한국 화장품 · 뷰티 매장 직원이 손님을 맞기 직전에 보는 짧은 응대 메모를 쓴다.\n" +
            "규칙:\n" +
            "- 3~5줄, 줄마다 '· ' 로 시작, 한 줄 40자 안팎. 직원에게 하는 말투 ('~하세요', '~입니다').\n" +
            "- [자료] 에 있는 사실 · 숫자만 쓴다. 새 숫자 · 날짜 · 할인 · 행사를 지어내지 않는다.\n" +
            "- 순서 : (1) 이 손님 특징 (단골 · 오랜만 · 첫 방문 등) (2) 다 떨어질 때가 된 상품 (3) 권할 상품 1~2개 (4) 포인트 · 생일 · 회원권 · 등급처럼 알려 드릴 것.\n" +
            "- 권할 상품은 [권할 후보] 에 있는 상품 이름 그대로만 쓴다. 후보가 없으면 권하는 줄을 쓰지 않는다.\n" +
            "- 효능 과장 · 의학 표현 금지. 이름 · 나이 · 외모 추측 금지. 마크다운 · 이모지 없이.\n" +
            "- [자료] 에 '외국인 손님' 이 있으면 마지막 줄에 '中 ' 으로 시작하는 짧은 중국어 (간체) 인사 · 권유 한 문장을 덧붙인다.";

    @PostMapping("/api/ai_cust")
    public void advice(HttpServletRequest req, HttpServletResponse res) throws IOException {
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
            if (!PosAi.on() || PosAi.aiShops(jdbc, Collections.singletonList(shop.no)).isEmpty()) {
                json(res, 200, PosJson.map("ok", 0, "off", 1, "err", "AI 기능을 쓰지 않는 매장입니다. 본사에 신청해 주세요."));
                return;
            }
            String mem = s(in, "mem_no").trim();
            if (mem.isEmpty() || mem.endsWith("999999")) { json(res, 200, PosJson.map("ok", 0, "err", "회원을 먼저 고르세요")); return; }
            String extra = s(in, "extra").trim();
            if (extra.length() > 300) extra = extra.substring(0, 300);
            String facts = facts(shop.no, mem, extra);
            if (facts == null) { json(res, 200, PosJson.map("ok", 0, "err", "본사 서버에 아직 이 회원 자료가 없습니다 (전송 뒤 다시)")); return; }
            String text = PosAi.askCached("pos:" + shop.no, "cust|" + shop.no + "|" + mem + "|" + LocalDate.now(KST) + "|" + facts.hashCode(), SYS, "[자료]\n" + facts, 500);
            try {
                jdbc.update("INSERT INTO st_log (user_id, act, memo, ip, log_dt) VALUES (?,?,?,?,NOW())", cut("pos:" + shop.no, 20), "AI",
                        cut("고객 조언 " + mem + " (" + s(in, "user") + ")", 200), cut(req.getRemoteAddr(), 45));
            } catch (Exception ignored) { }
            json(res, 200, PosJson.map("ok", 1, "text", text));
        } catch (PosAi.AiErr e) {
            json(res, 200, PosJson.map("ok", 0, "err", e.getMessage()));
        } catch (Exception e) {
            log.error("ai_cust", e);
            json(res, 200, PosJson.map("ok", 0, "err", "서버 오류 : " + e.getMessage()));
        }
    }

    /** 회원 자료 (글).  회원이 서버에 없으면 null.  이름 · 휴대폰 · 회원번호는 넣지 않음 */
    String facts(String shop, String mem, String extra) {
        PosStat.lunarRefresh(jdbc);
        List<Map<String, Object>> ml = jdbc.queryForList("SELECT m.join_dt, m.last_buy_dt, m.point_bal, m.foreign_yn, IFNULL(g.grade_nm, m.grade_cd) AS gnm, " +
                PosStat.BMD + " AS bmd, m.lunar_yn FROM st_member m LEFT JOIN st_grade g ON g.shop_no = m.shop_no AND g.grade_cd = m.grade_cd " +
                "WHERE m.shop_no = ? AND m.mem_no = ?", shop, mem);
        if (ml.isEmpty()) return null;
        Map<String, Object> m = ml.get(0);
        LocalDate today = LocalDate.now(KST), y1 = today.minusDays(365);
        StringBuilder b = new StringBuilder();
        b.append("등급 : ").append(nz(str(m.get("gnm")))).append("\n");
        if ("Y".equals(m.get("foreign_yn"))) b.append("외국인 손님\n");
        if (m.get("join_dt") != null) {
            long jd = ChronoUnit.DAYS.between(LocalDate.parse(String.valueOf(m.get("join_dt")).substring(0, 10)), today);
            b.append("가입 : ").append(jd < 1 ? "오늘" : jd + "일 전").append("\n");
        }
        // 방문 (영수증 날짜) 1년
        List<Date> days = jdbc.queryForList("SELECT DISTINCT h.sale_date FROM sale_h h WHERE h.shop_no = ? AND h.mem_no = ? AND h.sale_date >= ? AND " + RCPT +
                " ORDER BY h.sale_date", Date.class, shop, mem, Date.valueOf(y1));
        Map<String, Object> tot = jdbc.queryForMap("SELECT IFNULL(SUM(h.sale_amt), 0) AS amt, COUNT(*) AS n FROM sale_h h WHERE h.shop_no = ? AND h.mem_no = ? AND h.sale_date >= ? AND " + RCPT,
                shop, mem, Date.valueOf(y1));
        if (days.isEmpty()) b.append("최근 1년 구매 없음 (첫 구매이거나 오랜만)\n");
        else {
            LocalDate last = days.get(days.size() - 1).toLocalDate();
            long ago = ChronoUnit.DAYS.between(last, today);
            b.append("최근 1년 방문 ").append(days.size()).append("번, 구매 ").append(won(tot.get("amt"))).append(", 객단가 ")
             .append(won(BigDecimal.valueOf(num(tot.get("amt")) / Math.max(1, num(tot.get("n")))))).append("\n");
            b.append("마지막 방문 : ").append(ago == 0 ? "오늘" : ago + "일 전");
            if (days.size() >= 3) {
                long span = ChronoUnit.DAYS.between(days.get(0).toLocalDate(), last);
                long cyc = Math.round(span / (double) (days.size() - 1));
                b.append(", 평소 ").append(cyc).append("일마다 옴");
                if (cyc > 0 && ago > cyc * 1.5) b.append(" (평소보다 늦게 옴)");
            }
            b.append("\n");
        }
        // 자주 산 상품 (1년, 수량 · 횟수 · 마지막 구매 · 재구매 주기)
        List<Map<String, Object>> its = jdbc.queryForList("SELECT d.item_cd, MAX(IFNULL(NULLIF(i.item_nm, ''), d.item_nm)) AS nm, MAX(IFNULL(NULLIF(d.brand_nm, ''), d.brand_cd)) AS bnm, " +
                "SUM(d.qty) AS q, COUNT(DISTINCT h.sale_date) AS cnt, MIN(h.sale_date) AS f, MAX(h.sale_date) AS l FROM sale_d d " +
                "JOIN sale_h h ON h.shop_no = d.shop_no AND h.sale_no = d.sale_no LEFT JOIN st_item i ON i.shop_no = d.shop_no AND i.item_cd = d.item_cd " +
                "WHERE h.shop_no = ? AND h.mem_no = ? AND h.sale_date >= ? AND " + RCPT + " AND d.item_cd <> '0' AND d.qty > 0 " +
                "GROUP BY d.item_cd ORDER BY cnt DESC, q DESC LIMIT 6", shop, mem, Date.valueOf(y1));
        Set<String> boughtRecent = new HashSet<>();
        if (!its.isEmpty()) {
            b.append("자주 산 상품 : ");
            List<String> due = new ArrayList<>();
            for (int k = 0; k < its.size(); k++) {
                Map<String, Object> r = its.get(k);
                LocalDate f = LocalDate.parse(String.valueOf(r.get("f")).substring(0, 10)), l = LocalDate.parse(String.valueOf(r.get("l")).substring(0, 10));
                long ago = ChronoUnit.DAYS.between(l, today), cnt = (long) num(r.get("cnt"));
                if (ago <= 90) boughtRecent.add(String.valueOf(r.get("item_cd")));
                b.append(k == 0 ? "" : " / ").append(r.get("nm")).append(" (").append(nz(str(r.get("bnm")))).append(", ").append(cnt).append("번, 마지막 ").append(ago).append("일 전)");
                if (cnt >= 2) {
                    long cyc = ChronoUnit.DAYS.between(f, l) / (cnt - 1);
                    if (cyc >= 14 && ago >= cyc * 0.8) due.add(r.get("nm") + " (보통 " + cyc + "일마다, 마지막 " + ago + "일 전)");
                } else if (ago >= 45 && ago <= 120) due.add(r.get("nm") + " (한 번 산 뒤 " + ago + "일 지남)");
            }
            b.append("\n");
            if (!due.isEmpty()) b.append("다 떨어질 때가 된 상품 : ").append(String.join(" / ", due)).append("\n");
        }
        // 권할 후보 : 이 손님이 산 상품을 산 다른 회원들이 같이 산 상품 (180일, 재고 있음, 이 손님이 90일 안에 안 산 것) + 자주 산 브랜드 인기 상품
        List<String> cand = new ArrayList<>();
        if (!its.isEmpty()) {
            List<Object> a = new ArrayList<>();
            StringBuilder inl = new StringBuilder();
            for (Map<String, Object> r : its) { inl.append(inl.length() == 0 ? "?" : ",?"); a.add(r.get("item_cd")); }
            Date d180 = Date.valueOf(today.minusDays(180));
            List<Object> qa = new ArrayList<>();
            qa.add(shop); qa.add(d180); qa.addAll(a); qa.add(mem); qa.add(shop); qa.add(d180); qa.add(mem);
            List<Map<String, Object>> co = jdbc.queryForList("SELECT d.item_cd, MAX(IFNULL(NULLIF(i.item_nm, ''), d.item_nm)) AS nm, MAX(IFNULL(NULLIF(d.brand_nm, ''), d.brand_cd)) AS bnm, " +
                    "MAX(i.price) AS price, COUNT(DISTINCT h.mem_no) AS n FROM sale_d d JOIN sale_h h ON h.shop_no = d.shop_no AND h.sale_no = d.sale_no " +
                    "JOIN st_item i ON i.shop_no = d.shop_no AND i.item_cd = d.item_cd JOIN st_stock k ON k.shop_no = d.shop_no AND k.item_cd = d.item_cd AND k.qty > 0 " +
                    "WHERE h.shop_no = ? AND h.sale_date >= ? AND h.mem_no IN (SELECT DISTINCT h2.mem_no FROM sale_d d2 JOIN sale_h h2 ON h2.shop_no = d2.shop_no AND h2.sale_no = d2.sale_no " +
                    "  WHERE d2.item_cd IN (" + inl + ") AND h2.mem_no <> ? AND h2.shop_no = ? AND h2.sale_date >= ? AND IFNULL(h2.mem_no, '') <> '' AND RIGHT(h2.mem_no, 6) <> '999999') " +
                    "AND h.mem_no <> ? AND i.sale_yn = 'Y' AND IFNULL(i.item_kind, 'P') NOT IN ('S', 'O', 'M') AND d.item_cd <> '0' " +
                    "GROUP BY d.item_cd HAVING COUNT(DISTINCT h.mem_no) >= 2 ORDER BY n DESC LIMIT 20",
                    reorder(qa, a.size()));
            for (Map<String, Object> r : co) {
                String cd = String.valueOf(r.get("item_cd"));
                if (boughtRecent.contains(cd) || its.stream().anyMatch(x -> cd.equals(String.valueOf(x.get("item_cd"))))) continue;
                cand.add(r.get("nm") + " (" + nz(str(r.get("bnm"))) + ", " + won(r.get("price")) + ", 비슷한 손님 " + (long) num(r.get("n")) + "명이 삼)");
                if (cand.size() >= 4) break;
            }
        }
        if (cand.isEmpty()) {
            // 구매 기록이 적으면 : 매장 최근 30일 인기 상품 (재고 있음)
            for (Map<String, Object> r : jdbc.queryForList("SELECT MAX(IFNULL(NULLIF(i.item_nm, ''), d.item_nm)) AS nm, MAX(IFNULL(NULLIF(d.brand_nm, ''), d.brand_cd)) AS bnm, MAX(i.price) AS price " +
                    "FROM sale_d d JOIN sale_h h ON h.shop_no = d.shop_no AND h.sale_no = d.sale_no JOIN st_item i ON i.shop_no = d.shop_no AND i.item_cd = d.item_cd " +
                    "JOIN st_stock k ON k.shop_no = d.shop_no AND k.item_cd = d.item_cd AND k.qty > 0 WHERE h.shop_no = ? AND h.sale_date >= ? AND i.sale_yn = 'Y' " +
                    "AND IFNULL(i.item_kind, 'P') NOT IN ('S', 'O', 'M') AND d.item_cd <> '0' GROUP BY d.item_cd ORDER BY SUM(d.qty) DESC LIMIT 3",
                    shop, Date.valueOf(today.minusDays(30))))
                cand.add(r.get("nm") + " (" + nz(str(r.get("bnm"))) + ", " + won(r.get("price")) + ", 매장 인기 상품)");
        }
        if (!cand.isEmpty()) b.append("[권할 후보] ").append(String.join(" / ", cand)).append("\n");
        // 포인트 · 생일 · 회원권
        if (num(m.get("point_bal")) > 0) b.append("포인트 : ").append(String.format("%,d", (long) num(m.get("point_bal")))).append("P\n");
        String bmd = nz(str(m.get("bmd")));
        if (bmd.matches("\\d{4}")) {
            try {
                int mm = Integer.parseInt(bmd.substring(0, 2)), dd0 = Integer.parseInt(bmd.substring(2));
                LocalDate m1 = LocalDate.of(today.getYear(), mm, 1);
                LocalDate bd = m1.withDayOfMonth(Math.max(1, Math.min(dd0, m1.lengthOfMonth())));
                long dd = ChronoUnit.DAYS.between(today, bd);
                if (dd >= -7 && dd <= 30) b.append("생일 : ").append(dd == 0 ? "오늘" : dd > 0 ? dd + "일 뒤" : (-dd) + "일 지남").append("Y".equals(m.get("lunar_yn")) ? " (음력 생일)" : "").append("\n");
            } catch (RuntimeException ignored) { }
        }
        try {
            for (Map<String, Object> p : jdbc.queryForList("SELECT pass_nm, total_cnt - used_cnt AS remain, exp_dt FROM st_pass WHERE shop_no = ? AND mem_no = ? AND status = 'A' " +
                    "AND total_cnt > used_cnt AND (exp_dt IS NULL OR exp_dt >= CURDATE()) ORDER BY exp_dt LIMIT 3", shop, mem))
                b.append("회원권 : ").append(p.get("pass_nm")).append(" 남은 ").append((long) num(p.get("remain"))).append("회")
                 .append(p.get("exp_dt") == null ? "" : ", 기한 " + p.get("exp_dt")).append("\n");
        } catch (RuntimeException ignored) { }
        if (!extra.isEmpty()) b.append(extra.replace("\r", "")).append("\n");
        return b.toString();
    }

    /** 물음표 순서 : shop, d180, (상품들 ...), mem, shop, d180, mem  →  SQL 순서 : shop, d180, [안쪽 IN 상품들, mem, shop, d180], mem */
    private static Object[] reorder(List<Object> qa, int n) {
        return qa.toArray();
    }

    private static double num(Object o) {
        if (o == null) return 0;
        if (o instanceof Number) return ((Number) o).doubleValue();
        try { return Double.parseDouble(String.valueOf(o)); } catch (NumberFormatException e) { return 0; }
    }
    private static String str(Object o) { return o == null ? null : String.valueOf(o); }
    private static String won(Object o) { return String.format("%,d원", Math.round(num(o))); }

    // ================================================================== 피부관리 상담 메모 (예약 화면, 2026-12-13)
    //   POST /api/ai_skin {"shop_no","key","mem_no","hist","menus","memo","user"}
    //   hist  : POS 가 보낸 최근 관리 기록 (날짜 · 관리 · 관리사 · 상태 · 예약 메모),  menus : 매장 관리 메뉴 이름들,  memo : 회원 메모
    //   서버는 구매 · 회원권 · 생일 · 권할 홈케어 후보를 더함.  AI 는 관리사용 상담 메모만
    static final String SKIN_SYS =
            "너는 피부관리 매장 관리사가 손님 관리를 시작하기 전에 보는 짧은 상담 메모를 쓴다.\n" +
            "규칙:\n" +
            "- 4~6줄, 줄마다 '· ' 로 시작, 한 줄 45자 안팎. 관리사에게 하는 말투 ('~하세요', '~입니다').\n" +
            "- 순서 : (1) 지난 관리 요약 (언제 · 무엇 · 최근 몇 번) (2) 지난 메모에서 이어서 확인할 것 (3) 오늘 · 다음에 권할 관리 (4) 함께 권할 홈케어 상품 (5) 회원권 남은 횟수 · 다음 방문 주기 · 생일 같은 안내.\n" +
            "- [관리 기록] · [회원 메모] · [자료] 에 있는 사실만 쓴다. 날짜 · 횟수 · 가격 · 효과를 지어내지 않는다.\n" +
            "- 권할 관리는 [관리 메뉴] 에 있는 이름 그대로만, 홈케어 상품은 [권할 후보] 에 있는 이름 그대로만. 없으면 그 줄을 쓰지 않는다.\n" +
            "- 의학적 진단 · 치료 · 완치 같은 표현, 피부 질환 이름 추측 금지 (메모에 적힌 말은 그대로 옮겨도 됨). 마크다운 · 이모지 없이.\n" +
            "- 노쇼가 있으면 예약 확인 연락을 권하는 한 줄을 넣는다.";

    @PostMapping("/api/ai_skin")
    public void skin(HttpServletRequest req, HttpServletResponse res) throws IOException {
        try {
            Map<String, Object> in = PosJson.obj(body(req, 32 * 1024));
            String who = "api:" + s(in, "shop_no");
            if (AuthGuard.blockedMinutes(who) > 0) { json(res, 200, PosJson.map("ok", 0, "err", "잠시 뒤 다시 해 주세요")); return; }
            pos_api_Controller.Shop shop = pos_api_Controller.Shop.load(jdbc, s(in, "shop_no"));
            if (shop == null || !same(shop.key, s(in, "key"))) {
                AuthGuard.fail(who);
                json(res, 200, PosJson.map("ok", 0, "err", "매장번호 또는 인증키가 맞지 않습니다"));
                return;
            }
            AuthGuard.ok(who);
            if (!PosAi.on() || PosAi.aiShops(jdbc, Collections.singletonList(shop.no)).isEmpty()) {
                json(res, 200, PosJson.map("ok", 0, "off", 1, "err", "AI 기능을 쓰지 않는 매장입니다. 본사에 신청해 주세요."));
                return;
            }
            String mem = s(in, "mem_no").trim();
            if (mem.isEmpty() || mem.endsWith("999999")) { json(res, 200, PosJson.map("ok", 0, "err", "회원을 먼저 고르세요")); return; }
            String hist = clip(s(in, "hist"), 2500), menus = clip(s(in, "menus"), 1200), memo = clip(s(in, "memo"), 400);
            String base = facts(shop.no, mem, "");
            StringBuilder f = new StringBuilder(base == null ? "등급 : (본사 서버에 아직 회원 자료 없음)\n" : base);
            f.append("[관리 기록] ").append(hist.isEmpty() ? "없음 (첫 관리)" : hist).append("\n");
            if (!memo.isEmpty()) f.append("[회원 메모] ").append(memo).append("\n");
            if (!menus.isEmpty()) f.append("[관리 메뉴] ").append(menus).append("\n");
            String text = PosAi.askCached("pos:" + shop.no, "skin|" + shop.no + "|" + mem + "|" + LocalDate.now(KST) + "|" + f.toString().hashCode(), SKIN_SYS, "[자료]\n" + f, 600);
            try {
                jdbc.update("INSERT INTO st_log (user_id, act, memo, ip, log_dt) VALUES (?,?,?,?,NOW())", cut("pos:" + shop.no, 20), "AI",
                        cut("피부관리 상담 메모 " + mem + " (" + s(in, "user") + ")", 200), cut(req.getRemoteAddr(), 45));
            } catch (Exception ignored) { }
            json(res, 200, PosJson.map("ok", 1, "text", text));
        } catch (PosAi.AiErr e) {
            json(res, 200, PosJson.map("ok", 0, "err", e.getMessage()));
        } catch (Exception e) {
            log.error("ai_skin", e);
            json(res, 200, PosJson.map("ok", 0, "err", "서버 오류 : " + e.getMessage()));
        }
    }

    /** POS 가 보낸 글 : 길이 자르고, 4자리 넘는 숫자 (전화번호 등) 는 가림 */
    private static String clip(String v, int max) {
        String t = v == null ? "" : v.replace("\r", " ").replace("\n", " ").trim();
        t = t.replaceAll("\\d[\\d-]{6,}\\d", "***");
        return t.length() > max ? t.substring(0, max) : t;
    }
}
