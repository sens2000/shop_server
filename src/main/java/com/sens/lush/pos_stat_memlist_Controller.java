package com.sens.lush;

import static com.sens.lush.util.PosConf.*;

import com.sens.lush.util.PosJson;
import com.sens.lush.util.PosStat;
import java.io.IOException;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.*;
import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;

/**
 * 회원현황 : 인원수 (전체 · 새 회원 · 구매 회원 …) 를 누르면 아래에 그 회원 목록  (2026-12-12)
 *   GET /stat/members/list.json?kind=all|new|buy|repeat|dormant|mkt|birth&from&to&shop&grade=등급이름&mgr=관리자
 *   등급 · 관리자 고르기 목록 (grades · mgrs) 도 같이 돌려줌
 *   화면에는 이름 · 휴대폰을 가려서 보여 줌 (홍*동, 010-****-1234).  최대 5,000명.  본 기록은 st_log (MEMV)
 */
@Controller
public class pos_stat_memlist_Controller extends pos_stat_Base {
    // 2026-12-12 : 인원 제한 없음

    @GetMapping("/stat/members/list.json")
    public void list(@RequestParam(value = "kind", defaultValue = "all") String kind,
                     @RequestParam(value = "from", defaultValue = "") String from, @RequestParam(value = "to", defaultValue = "") String to,
                     @RequestParam(value = "shop", defaultValue = "") String shop,
                     @RequestParam(value = "grade", defaultValue = "") String grade, @RequestParam(value = "mgr", defaultValue = "") String mgr,
                     HttpServletRequest req, HttpServletResponse res) throws IOException {
        Who w = api(req, res, false);
        if (w == null) return;
        F f;
        try {
            f = filter(w, from, to, shop);
        } catch (Denied e) {
            json(res, 403, PosJson.map("ok", 0, "err", e.getMessage()));
            return;
        }
        try {
            PosStat.mgrCol(jdbc);   // 관리자 칸 (없으면 만듦)
            PosStat.lunarRefresh(jdbc);   // 생일 양력 / 음력 칸 (없으면 만듦) · 음력 생일의 올해 양력 날짜
            List<Object> a = new ArrayList<>();
            boolean buy = "buy".equals(kind) || "repeat".equals(kind);
            boolean bday = "birth".equals(kind);   // 생일 회원 : 생일 칸 (음력이면 "MM-DD (음 MM-DD)")
            String title;
            StringBuilder sql = new StringBuilder("SELECT IFNULL(p.shop_nm, m.shop_no), m.mem_no, m.mem_nm, m.hp, IFNULL(g.grade_nm, m.grade_cd), m.join_dt, m.last_buy_dt, m.point_bal, " +
                    "IFNULL(m.mgr_nm, ''), m.mkt_yn, m.dormant_yn");
            if (buy) sql.append(", b.n, b.amt");
            if (bday) sql.append(", ").append(PosStat.BMD).append(", m.lunar_yn, m.birth_md");
            sql.append(", m.shop_no");   // 맨 끝 (숨김) : 구매 내역 팝업용
            sql.append(" FROM st_member m LEFT JOIN pos_shop p ON p.shop_no = m.shop_no LEFT JOIN st_grade g ON g.shop_no = m.shop_no AND g.grade_cd = m.grade_cd");
            if (buy) {
                List<Object> b = new ArrayList<Object>(Arrays.asList(f.d1, f.d2));
                String sh = inList("h.shop_no", f.shops, b);
                sql.append(" JOIN (SELECT h.shop_no, h.mem_no, SUM(CASE WHEN ").append(pos_stat_Controller.RCPT).append(" THEN 1 ELSE 0 END) AS n, SUM(h.sale_amt) AS amt FROM sale_h h ")
                   .append("WHERE h.mem_no IS NOT NULL AND h.mem_no <> '' AND h.sale_date BETWEEN ? AND ? AND ").append(sh).append(" GROUP BY h.shop_no, h.mem_no) b ON b.shop_no = m.shop_no AND b.mem_no = m.mem_no");
                a.addAll(b);
            }
            sql.append(" WHERE ").append(inList("m.shop_no", f.shops, a));
            switch (kind) {
                case "new":
                    sql.append(" AND m.join_dt BETWEEN ? AND ?");
                    a.add(f.d1); a.add(f.d2);
                    title = "새 회원 (" + f.from + " ~ " + f.to + ")";
                    break;
                case "buy":
                    title = "구매 회원 (" + f.from + " ~ " + f.to + ")";
                    break;
                case "repeat":
                    sql.append(" AND b.n >= 2");
                    title = "2번 넘게 산 회원 (" + f.from + " ~ " + f.to + ")";
                    break;
                case "dormant":
                    sql.append(" AND m.dormant_yn = 'Y'");
                    title = "휴면 회원";
                    break;
                case "mkt":
                    sql.append(" AND m.mkt_yn = 'Y'");
                    title = "광고 동의 회원";
                    break;
                case "birth":
                    // 음력 회원은 올해 양력 생일 (sol_md) 로
                    sql.append(" AND LEFT(").append(PosStat.BMD).append(", 2) = ?");
                    a.add(LocalDate.now(KST).toString().substring(5, 7));
                    title = "이번 달 생일 회원";
                    break;
                default:
                    kind = "all";
                    title = "전체 회원";
            }
            // 등급 (이름) · 관리자 고르기.  관리자 "(없음)" = 비어 있는 회원
            if (!grade.isEmpty()) {
                sql.append(" AND IFNULL(g.grade_nm, m.grade_cd) = ?");
                a.add(grade);
                title += " · 등급 " + grade;
            }
            if (!mgr.isEmpty()) {
                if ("(없음)".equals(mgr)) sql.append(" AND IFNULL(m.mgr_nm, '') = ''");
                else { sql.append(" AND m.mgr_nm = ?"); a.add(mgr); }
                title += " · 관리자 " + mgr;
            }
            sql.append(buy ? " ORDER BY b.amt DESC, m.mem_no" : bday ? " ORDER BY " + PosStat.BMD + ", m.mem_no" : " ORDER BY m.shop_no, m.join_dt DESC, m.mem_no");
            final boolean fbuy = buy, fbday = bday;
            List<List<Object>> rows = jdbc.query(sql.toString(), (rs, i) -> {
                List<Object> r = new ArrayList<Object>(Arrays.<Object>asList(rs.getString(1), rs.getString(2), rs.getString(3) == null ? "" : rs.getString(3), maskHp(rs.getString(4)),
                        rs.getString(5), rs.getDate(6) == null ? "" : rs.getDate(6).toString(), rs.getDate(7) == null ? "" : rs.getDate(7).toString(),
                        rs.getBigDecimal(8), rs.getString(9), "Y".equals(rs.getString(10)) ? "동의" : "", "Y".equals(rs.getString(11)) ? "휴면" : ""));
                int c = 12;
                if (fbuy) { r.add(rs.getLong(c++)); r.add(rs.getBigDecimal(c++)); }
                if (fbday) {
                    String sm = rs.getString(c++), lu = rs.getString(c++), bm = rs.getString(c++);
                    String sd = sm != null && sm.length() == 4 ? sm.substring(0, 2) + "-" + sm.substring(2) : "";
                    if ("Y".equals(lu) && bm != null && bm.length() == 4) sd += " (음 " + bm.substring(0, 2) + "-" + bm.substring(2) + ")";
                    r.add(sd);
                }
                r.add(rs.getString(c));   // 매장번호 (표에는 안 나옴)
                return r;
            }, a.toArray());
            logAct(w.id, "MEMV", "회원 목록 보기 " + title + " " + rows.size() + "명" + (f.shop.isEmpty() ? "" : " 매장 " + f.shop), req);
            // 고르기 목록 : 이 매장들의 등급 이름 · 관리자
            List<Object> ga = new ArrayList<>();
            String gs = inList("m.shop_no", f.shops, ga);
            List<String> grades = jdbc.queryForList("SELECT IFNULL(g.grade_nm, m.grade_cd) AS gnm FROM st_member m LEFT JOIN st_grade g ON g.shop_no = m.shop_no AND g.grade_cd = m.grade_cd " +
                    "WHERE " + gs + " GROUP BY gnm ORDER BY MAX(IFNULL(g.sort_no, 0)), gnm", String.class, ga.toArray());
            List<String> mgrs = jdbc.queryForList("SELECT DISTINCT m.mgr_nm FROM st_member m WHERE " + gs + " AND IFNULL(m.mgr_nm, '') <> '' ORDER BY m.mgr_nm LIMIT 300", String.class, ga.toArray());
            json(res, 200, PosJson.map("ok", 1, "kind", kind, "title", title, "buy", buy ? 1 : 0, "bday", bday ? 1 : 0, "more", 0, "rows", rows,
                    "grades", grades, "mgrs", mgrs));
        } catch (org.springframework.dao.DataAccessException e) {
            json(res, 200, PosJson.map("ok", 0, "err", "회원 목록을 읽지 못했습니다 : " + e.getMostSpecificCause().getMessage()));
        }
    }

    // ---- 회원 구매 내역 (팝업)  2026-12-12   이름은 다 보여 줌 · 휴대폰은 가림
    //   GET /stat/members/buys.json?shop=매장번호&mem=회원번호 : 산 상품 줄 (전체 기간, 최근 순) — 제품별 묶음은 화면에서
    @GetMapping("/stat/members/buys.json")
    public void buys(@RequestParam(value = "shop") String shop, @RequestParam(value = "mem") String mem,
                     HttpServletRequest req, HttpServletResponse res) throws IOException {
        Who w = api(req, res, false);
        if (w == null) return;
        F f;
        try {
            f = filter(w, "", "", shop);
        } catch (Denied e) {
            json(res, 403, PosJson.map("ok", 0, "err", e.getMessage()));
            return;
        }
        if (!f.shops.contains(shop)) {
            json(res, 403, PosJson.map("ok", 0, "err", "볼 수 없는 매장입니다"));
            return;
        }
        try {
            List<String> who = jdbc.query("SELECT IFNULL(m.mem_nm, ''), IFNULL(m.hp, ''), IFNULL(g.grade_nm, IFNULL(m.grade_cd, '')), IFNULL(m.mgr_nm, ''), IFNULL(p.shop_nm, m.shop_no) " +
                    "FROM st_member m LEFT JOIN st_grade g ON g.shop_no = m.shop_no AND g.grade_cd = m.grade_cd LEFT JOIN pos_shop p ON p.shop_no = m.shop_no " +
                    "WHERE m.shop_no = ? AND m.mem_no = ?",
                    (rs, i) -> rs.getString(1) + "\t" + maskHp(rs.getString(2)) + "\t" + rs.getString(3) + "\t" + rs.getString(4) + "\t" + rs.getString(5), shop, mem);
            // 상품 줄 : 구매일 · 브랜드 · 제품명 · 판매가 · 수량 · 상품코드 · 구분.  취소 영수증은 뺌, 반품은 그대로 (구분 = 반품)
            List<List<Object>> rows = jdbc.query("SELECT DATE_FORMAT(h.sale_date, '%Y-%m-%d'), IFNULL(d.brand_nm, ''), IFNULL(d.item_nm, ''), d.price, d.qty, " +
                    "IFNULL(d.item_cd, ''), CASE WHEN h.status = 'R' THEN '반품' ELSE '' END " +
                    "FROM sale_d d JOIN sale_h h ON h.shop_no = d.shop_no AND h.sale_no = d.sale_no " +
                    "WHERE h.shop_no = ? AND h.mem_no = ? AND IFNULL(h.cxl_yn, 'N') = 'N' " +
                    "ORDER BY h.sale_date DESC, h.sale_dt DESC, h.sale_no DESC, d.seq",
                    (rs, i) -> new ArrayList<Object>(Arrays.<Object>asList(rs.getString(1), rs.getString(2), rs.getString(3), rs.getBigDecimal(4), rs.getInt(5),
                            rs.getString(6), rs.getString(7))),
                    shop, mem);
            Integer rc = jdbc.queryForObject("SELECT COUNT(*) FROM sale_h h WHERE h.shop_no = ? AND h.mem_no = ? AND " + pos_stat_Controller.RCPT, Integer.class, shop, mem);
            BigDecimal net = jdbc.queryForObject("SELECT IFNULL(SUM(h.sale_amt), 0) FROM sale_h h WHERE h.shop_no = ? AND h.mem_no = ? AND IFNULL(h.cxl_yn, 'N') = 'N'", BigDecimal.class, shop, mem);
            logAct(w.id, "MEMV", "회원 구매 내역 보기 매장 " + shop + " 회원 " + mem + " " + rows.size() + "줄", req);
            String[] m = who.isEmpty() ? new String[]{"", "", "", "", shop} : who.get(0).split("\t", -1);
            json(res, 200, PosJson.map("ok", 1, "mem", mem, "name", m[0], "hp", m[1], "grade", m[2], "mgr", m[3], "shop", m[4], "rows", rows, "rcpt", rc == null ? 0 : rc, "amt", net));
        } catch (org.springframework.dao.DataAccessException e) {
            json(res, 200, PosJson.map("ok", 0, "err", "구매 내역을 읽지 못했습니다 : " + e.getMostSpecificCause().getMessage()));
        }
    }
}
