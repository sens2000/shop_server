package com.sens.lush;

import static com.sens.lush.util.PosConf.*;

import com.sens.lush.util.PosConf;
import com.sens.lush.util.PosJson;
import java.io.IOException;
import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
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

/**
 * 매장 POS (PB n_server) 가 부르는 API.  모두 POST, JSON (UTF-8).  주소는 예전 서블릿과 같음.
 *   /api/license 사용 확인   /api/sales 매출   /api/close 일자 대사   /api/rows 일반 자료
 *   /api/pull 신제품 · 공지 · 버전   /api/mcart_list · /api/mcart_set 모바일 장바구니
 *   /api/mstk_open · /api/mstk_pull 휴대폰 재고조사
 *   /api/mdev_code · /api/mdev_list · /api/mdev_off 휴대폰 연결 (6자리 연결 코드)
 * 공통 요청 : {"shop_no":"000101","key":"매장 인증키", ...}
 */
@Controller
public class pos_api_Controller {
    private static final Logger log = LoggerFactory.getLogger(pos_api_Controller.class);
    static final int MAX_BODY = 20 * 1024 * 1024;
    static final DateTimeFormatter D = DateTimeFormatter.ofPattern("yyyy-MM-dd");
    static final char RS = 0x1e, US = 0x1f;   // PB 가 쉽게 풀도록 행 · 칸 구분

    /** 본사 DB (MySQL sens_pos) */
    @Autowired @Qualifier("jdbcSensdb") private JdbcTemplate jdbc;
    @Autowired @Qualifier("txSensdb") private TransactionTemplate tx;

    /** ipserver (Sybase, 문자 · 알림톡 건수 shop_tb · send_mst).  없으면 건수 기록만 안 함 */
    @Autowired(required = false) @Qualifier("jdbcIps") private JdbcTemplate ips;   // ipserver (MySQL, jdbc.url.ips)

    /** 동작 확인 : 브라우저에서 /api/ping */
    @GetMapping("/api/ping")
    public void ping(HttpServletResponse res) throws IOException {
        json(res, 200, PosJson.map("ok", 1, "server_dt", now()));
    }

    // ---- 톰캣 콘솔 (catalina.out) 에 POS 전송 기록 : sens-pos.properties  pos.log=N 이면 끔,  pos.log=ALL 이면 받기 · 확인도
    private static final java.time.format.DateTimeFormatter LOG_TM = java.time.format.DateTimeFormatter.ofPattern("MM-dd HH:mm:ss");

    private void posLog(String fn, String shopNo, Map<String, Object> in, Map<String, Object> r, long ms) {
        try {
            String mode = PosConf.get("pos.log", "Y").toUpperCase();
            if ("N".equals(mode)) return;
            boolean data = "sales".equals(fn) || "rows".equals(fn) || "close".equals(fn) || fn.startsWith("resync") || "grp_items".equals(fn);
            if (!data && !"ALL".equals(mode)) return;
            Object ok = r == null ? null : r.get("ok");
            StringBuilder b = new StringBuilder();
            b.append('[').append(java.time.LocalDateTime.now(PosConf.KST).format(LOG_TM)).append("] POS ").append(shopNo).append(' ');
            switch (fn) {
                case "sales":
                    b.append("매출 ").append(list(in, "h").size()).append("건 → 저장 ").append(r.get("cnt"));
                    break;
                case "rows":
                    b.append(s(in, "tbl")).append(' ').append(list(in, "rows").size()).append("행");
                    if (!list(in, "del").isEmpty()) b.append(" · 삭제 ").append(list(in, "del").size());
                    b.append(" → 반영 ").append(r.get("cnt"));
                    break;
                case "grp_items":
                    if ("M".equals(r.get("role")) && !"0".equals(String.valueOf(r.get("cnt"))))
                        b.append("그룹 제품 받기 (대표 ").append(r.get("rep")).append(") ").append(r.get("cnt")).append("개");
                    else return;
                    break;
                case "resync_begin":
                    b.append("다시 보내기 시작 (기준 ").append(r.get("since")).append(")");
                    break;
                case "resync_end":
                    b.append(s(in, "tbl")).append(" 다시 보내기 끝 → 매장에 없는 줄 정리 ").append(r.get("cnt"));
                    break;
                case "close":
                    b.append("대사 ").append(s(in, "sale_date")).append(" POS ").append(s(in, "cnt")).append("건");
                    if (r.get("cnt") != null) b.append(" / 서버 ").append(r.get("cnt")).append("건");
                    break;
                default:
                    b.append(fn);
            }
            b.append("  ").append(ms).append("ms");
            if (!"1".equals(String.valueOf(ok))) b.append("  실패 : ").append(r == null ? "" : r.get("err"));
            else if (r.get("err") != null && !String.valueOf(r.get("err")).isEmpty()) b.append("  오류 : ").append(String.valueOf(r.get("err")).replace('\n', ' '));
            System.out.println(b);
        } catch (Exception ignore) { }
    }

    @PostMapping("/api/{fn}")
    public void api(@PathVariable("fn") String fn, HttpServletRequest req, HttpServletResponse res) throws IOException {
        Map<String, Object> in;
        try {
            in = PosJson.obj(body(req, MAX_BODY));
        } catch (Exception e) {
            json(res, 200, PosJson.map("ok", 0, "err", "요청 형식 오류 : " + e.getMessage()));
            return;
        }
        try {
            String who = "api:" + s(in, "shop_no");
            int wait = AuthGuard.blockedMinutes(who);
            if (wait > 0) {
                json(res, 200, PosJson.map("ok", 0, "err", "인증키를 여러 번 틀려 " + wait + "분 동안 막혔습니다. 잠시 후 다시 하세요."));
                return;
            }
            Shop shop = Shop.load(jdbc, s(in, "shop_no"));
            if (shop == null || !same(shop.key, s(in, "key"))) {
                // 인증 실패 : POS 는 '판매 제한' 으로 처리 (인증키 확인 안내)
                AuthGuard.fail(who);
                json(res, 200, PosJson.map("ok", 0, "status", "DENY", "err", "매장번호 또는 인증키가 맞지 않습니다"));
                return;
            }
            AuthGuard.ok(who);
            long t0 = System.currentTimeMillis();
            Map<String, Object> r;
            switch (fn) {
                case "license":    r = tx.execute(st -> license(shop, in, req.getRemoteAddr())); break;
                case "sales":      r = sales(shop, in); break;
                case "close":      r = tx.execute(st -> close(shop, in)); break;
                case "rows":       r = tx.execute(st -> rows(shop, in)); break;
                case "resync_begin": r = resyncBegin(); break;
                case "grp_items":  r = grpItems(shop, in); break;
                case "resync_end": r = tx.execute(st -> resyncEnd(shop, in)); break;
                case "pull":       r = pull(shop, in); break;
                case "mcart_list": r = mcartList(shop, in); break;
                case "mcart_set":  r = tx.execute(st -> mcartSet(shop, in)); break;
                case "mdev_code":  r = tx.execute(st -> mdevCode(shop, in)); break;
                case "mdev_list":  r = mdevList(shop); break;
                case "mdev_off":   r = tx.execute(st -> mdevOff(shop, in)); break;
                case "mstk_open":  r = tx.execute(st -> mstkOpen(shop, in)); break;
                case "mstk_pull":  r = mstkPull(shop, in); break;
                case "restore":    r = restore(shop, in); break;
                case "restore_cnt": r = restoreCnt(shop, in); break;
                case "kko":        r = kko(shop, in); break;
                case "kko_chk":    r = PosJson.map("ok", 1, "sent", com.sens.lush.util.PosKko.sent(jdbc, shop.no, s(in, "tpl"), s(in, "refs"))); break;
                case "update":     r = updateInfo(); break;
                default:           r = PosJson.map("ok", 0, "err", "없는 기능 : " + fn);
            }
            posLog(fn, shop.no, in, r, System.currentTimeMillis() - t0);
            json(res, 200, r);
        } catch (Exception e) {
            log.error("API 오류 " + fn, e);
            json(res, 200, PosJson.map("ok", 0, "err", "서버 오류 : " + e.getMessage()));
        }
    }

    // ------------------------------------------------------------ /api/license
    Map<String, Object> license(Shop shop, Map<String, Object> in, String ip) {
        String pos = s(in, "pos_no"), pc = s(in, "pc_nm"), ver = s(in, "app_ver");
        jdbc.update("UPDATE pos_shop SET last_lic_dt = NOW(), last_ip = ?, app_ver = ? WHERE shop_no = ?", ip, ver, shop.no);
        String status = "OK", msg = "";
        LocalDate today = LocalDate.now(KST);
        // 포스 수 : 새 포스가 허용 수를 넘으면 그 포스만 판매 제한
        if (!pos.isEmpty()) {
            Integer known = jdbc.queryForObject(
                    "SELECT COUNT(*) FROM pos_device WHERE shop_no = ? AND pos_no = ? AND use_yn = 'Y'", Integer.class, shop.no, pos);
            Integer used = jdbc.queryForObject("SELECT COUNT(*) FROM pos_device WHERE shop_no = ? AND use_yn = 'Y'", Integer.class, shop.no);
            if ((known == null || known == 0) && used != null && used >= shop.maxPos) {
                status = "LIMIT";
                msg = "허용된 포스 수(" + shop.maxPos + "대)를 넘었습니다. 본사에 문의하세요.";
            } else {
                jdbc.update("INSERT INTO pos_device (shop_no, pos_no, pc_nm, app_ver, first_dt, last_dt, use_yn) VALUES (?, ?, ?, ?, NOW(), NOW(), 'Y') " +
                        "ON DUPLICATE KEY UPDATE pc_nm = VALUES(pc_nm), app_ver = VALUES(app_ver), last_dt = NOW(), use_yn = 'Y'", shop.no, pos, pc, ver);
            }
        }
        if ("S".equals(shop.status)) {
            status = "STOP"; msg = "사용이 정지된 매장입니다. 본사에 문의하세요.";
        } else if ("L".equals(shop.status)) {
            status = "LIMIT"; msg = "본사에서 판매를 제한한 매장입니다. 본사에 문의하세요.";
        } else if (shop.expire != null && today.isAfter(shop.expire)) {
            status = "LIMIT"; msg = "사용 기간이 " + shop.expire + " 에 끝났습니다. 본사에 문의하세요.";
        } else if ("OK".equals(status) && shop.expire != null && ChronoUnit.DAYS.between(today, shop.expire) <= 7) {
            status = "WARN"; msg = "사용 기간이 " + shop.expire + " 에 끝납니다 (" + ChronoUnit.DAYS.between(today, shop.expire) + "일 남음).";
        }
        if (shop.notice != null && !shop.notice.isEmpty()) msg = msg.isEmpty() ? shop.notice : msg + "\n" + shop.notice;
        String exp = shop.expire == null ? "" : shop.expire.format(D), lic = today.format(D);
        // 서명 : POS 가 오프라인일 때 저장해 둔 결과를 고치지 못하게 (PB IS_SECRET = app.secret)
        String sig = md5(shop.no + "|" + status + "|" + exp + "|" + lic + "|" + shop.grace + "|" + shop.sendDays + "|" + PosConf.get("app.secret", ""));
        return PosJson.map("ok", 1, "status", status, "msg", msg, "expire_dt", exp, "lic_dt", lic,
                "grace", shop.grace, "send_days", shop.sendDays, "sig", sig, "server_dt", now());
    }

    // ------------------------------------------------------------ /api/sales
    // {"h":[헤더 행...], "d":[상세 행...], "pay":[결제 행...]}  영수증마다 따로 저장 (한 장이 틀려도 나머지는 저장)
    @SuppressWarnings("unchecked")
    Map<String, Object> sales(Shop shop, Map<String, Object> in) {
        if ("S".equals(shop.status)) return PosJson.map("ok", 0, "err", "사용이 정지된 매장은 매출을 받지 않습니다");
        Map<String, List<Map<String, Object>>> dBy = group(list(in, "d")), pBy = group(list(in, "pay"));
        List<String> saved = new ArrayList<>(), errs = new ArrayList<>();
        // 1) 묶음 전체를 한 트랜잭션으로 (커밋 한 번 → 영수증마다 커밋하던 것보다 훨씬 빠름)
        List<String> all = new ArrayList<>();
        try {
            tx.execute(st -> {
                for (Object o : list(in, "h")) {
                    Map<String, Object> h = (Map<String, Object>) o;
                    String no = s(h, "sale_no");
                    if (no.isEmpty()) continue;
                    saveSale(shop.no, h, dBy.getOrDefault(no, Collections.emptyList()), pBy.getOrDefault(no, Collections.emptyList()));
                    all.add(no);
                }
                return null;
            });
            saved.addAll(all);
        } catch (Exception batchErr) {
            all.clear();   // 한 건이라도 오류면 전체 되돌리고 아래에서 한 건씩 (오류 건만 빠짐)
        }
        if (saved.isEmpty()) for (Object o : list(in, "h")) {
            Map<String, Object> h = (Map<String, Object>) o;
            String no = s(h, "sale_no");
            if (no.isEmpty()) continue;
            try {
                tx.execute(st -> {
                    saveSale(shop.no, h, dBy.getOrDefault(no, Collections.emptyList()), pBy.getOrDefault(no, Collections.emptyList()));
                    return null;
                });
                saved.add(no);
            } catch (Exception e) {
                errs.add(no + " : " + e.getMessage());
            }
        }
        if (!saved.isEmpty()) jdbc.update("UPDATE pos_shop SET last_send_dt = NOW() WHERE shop_no = ?", shop.no);
        return PosJson.map("ok", 1, "saved", String.join(",", saved), "cnt", saved.size(), "err", String.join("\n", errs));
    }

    // 매출일 : 영업일자 chdate (YYYYMMDD) 가 있으면 그 날, 없으면 판매 시각의 날짜
    static java.sql.Date saleDate(Map<String, Object> h, Timestamp dt) {
        Object o = h.get("chdate");
        String c = o == null ? "" : o.toString().trim().replace("-", "");
        if (c.matches("\\d{8}")) {
            try {
                return java.sql.Date.valueOf(c.substring(0, 4) + "-" + c.substring(4, 6) + "-" + c.substring(6, 8));
            } catch (IllegalArgumentException e) { /* 잘못된 날짜면 판매 시각 */ }
        }
        return new java.sql.Date(dt.getTime());
    }

    void saveSale(String shopNo, Map<String, Object> h, List<Map<String, Object>> ds, List<Map<String, Object>> ps) {
        String no = s(h, "sale_no");
        Timestamp dt = ts(h, "sale_dt");
        if (dt == null) throw new IllegalArgumentException("sale_dt 없음");
        jdbc.update("INSERT INTO sale_h (shop_no, sale_no, sale_dt, sale_date, pos_no, user_id, cust_type, mem_no, team_no, agency_cd, agency_nm, " +
                "guide_cd, guide_nm, tot_amt, disc_amt, use_point, sale_amt, pay_type, cny_rate, status, org_sale_no, cxl_yn, raw, recv_dt) " +
                "VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,NOW()) ON DUPLICATE KEY UPDATE " +
                "sale_dt=VALUES(sale_dt), sale_date=VALUES(sale_date), pos_no=VALUES(pos_no), user_id=VALUES(user_id), cust_type=VALUES(cust_type), " +
                "mem_no=VALUES(mem_no), team_no=VALUES(team_no), agency_cd=VALUES(agency_cd), agency_nm=VALUES(agency_nm), guide_cd=VALUES(guide_cd), " +
                "guide_nm=VALUES(guide_nm), tot_amt=VALUES(tot_amt), disc_amt=VALUES(disc_amt), use_point=VALUES(use_point), sale_amt=VALUES(sale_amt), " +
                "pay_type=VALUES(pay_type), cny_rate=VALUES(cny_rate), status=VALUES(status), org_sale_no=VALUES(org_sale_no), cxl_yn=VALUES(cxl_yn), " +
                "raw=VALUES(raw), recv_dt=NOW()",
                shopNo, no, dt, saleDate(h, dt), n(h, "pos_no"), n(h, "user_id"), n(h, "cust_type"), n(h, "mem_no"),
                n(h, "team_no"), n(h, "agency_cd"), n(h, "agency_nm"), n(h, "guide_cd"), n(h, "guide_nm"),
                d(h, "tot_amt"), d(h, "disc_amt"), d(h, "use_point"), d(h, "sale_amt"), n(h, "pay_type"), dn(h, "cny_rate"),
                def(n(h, "status"), "N"), n(h, "org_sale_no"), def(n(h, "cxl_yn"), "N"), PosJson.str(h));
        // 판매사원 (의류 · add_apparel.sql 을 실행하기 전이면 건너뜀)
        if (n(h, "staff_id") != null) apparel(() -> jdbc.update("UPDATE sale_h SET staff_id = ? WHERE shop_no = ? AND sale_no = ?",
                cut(s(h, "staff_id"), 20), shopNo, no));
        // 영업일자 chdate (add_vendor_pack.sql 전이면 건너뜀)
        if (n(h, "chdate") != null) mig(() -> jdbc.update("UPDATE sale_h SET chdate = ? WHERE shop_no = ? AND sale_no = ?",
                cut(s(h, "chdate"), 8), shopNo, no));
        // 현금 · 카드 금액 (add_cashcard.sql 전이면 건너뜀)
        if (n(h, "cashamt") != null || n(h, "cardamt") != null)
            cashCard(() -> jdbc.update("UPDATE sale_h SET cashamt = ?, cardamt = ? WHERE shop_no = ? AND sale_no = ?",
                    d(h, "cashamt"), d(h, "cardamt"), shopNo, no));
        // 판매원가 inamt (POS 패치 36 · add_salecost.sql 전이면 건너뜀)
        if (n(h, "inamt") != null)
            saleCost(() -> jdbc.update("UPDATE sale_h SET inamt = ? WHERE shop_no = ? AND sale_no = ?", d(h, "inamt"), shopNo, no));
        // 도매 (POS 패치 41 · 42, sql/add_ws.sql 전이면 건너뜀) : sale_kind W = 도매 출고, ar_amt 외상, bef_misu 저장 전 미수
        if (n(h, "sale_kind") != null || n(h, "ar_amt") != null)
            ws(() -> jdbc.update("UPDATE sale_h SET sale_kind = ?, ar_amt = ?, bef_misu = ? WHERE shop_no = ? AND sale_no = ?",
                    cut(n(h, "sale_kind"), 1), d(h, "ar_amt"), dn(h, "bef_misu"), shopNo, no));
        jdbc.update("DELETE FROM sale_d WHERE shop_no = ? AND sale_no = ?", shopNo, no);
        jdbc.update("DELETE FROM sale_pay WHERE shop_no = ? AND sale_no = ?", shopNo, no);
        List<Object[]> dArgs = new ArrayList<>();
        for (Map<String, Object> r : ds)
            // 임의 판매 (상품코드 0, POS 패치 37) : 그때 넣은 품명 free_nm 을 상품명으로
            dArgs.add(new Object[]{shopNo, no, d(r, "seq").intValue(), s(r, "item_cd"), n(r, "free_nm") != null ? cut(s(r, "free_nm"), 100) : n(r, "item_nm"), n(r, "brand_cd"), n(r, "brand_nm"),
                    n(r, "set_cd"), d(r, "qty").intValue(), d(r, "price"), d(r, "disc_amt"), d(r, "amt"), d(r, "comm_rate"), d(r, "comm_amt"), PosJson.str(r)});
        if (!dArgs.isEmpty())
            jdbc.batchUpdate("INSERT INTO sale_d (shop_no, sale_no, seq, item_cd, item_nm, brand_cd, brand_nm, set_cd, qty, price, disc_amt, amt, " +
                    "comm_rate, comm_amt, raw) VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)", dArgs);
        if (n(h, "chdate") != null && !dArgs.isEmpty())
            mig(() -> jdbc.update("UPDATE sale_d SET chdate = ? WHERE shop_no = ? AND sale_no = ?", cut(s(h, "chdate"), 8), shopNo, no));
        // 줄 입고가 inprice (POS 패치 36 · add_salecost.sql 전이면 건너뜀)
        List<Object[]> cArgs = new ArrayList<>();
        for (Map<String, Object> r : ds)
            if (n(r, "inprice") != null) cArgs.add(new Object[]{d(r, "inprice"), shopNo, no, d(r, "seq").intValue()});
        if (!cArgs.isEmpty())
            saleCost(() -> jdbc.batchUpdate("UPDATE sale_d SET inprice = ? WHERE shop_no = ? AND sale_no = ? AND seq = ?", cArgs));
        // 네일 : 줄 디자이너 · 상품구분 (add_nail.sql 을 실행하기 전이면 건너뜀)
        boolean anyDs = false;
        for (Map<String, Object> r : ds) if (n(r, "staff_cd") != null) { anyDs = true; break; }
        if (anyDs) {
            List<Object[]> sArgs = new ArrayList<>();
            for (Map<String, Object> r : ds)
                if (n(r, "staff_cd") != null) sArgs.add(new Object[]{cut(s(r, "staff_cd"), 5), shopNo, no, d(r, "seq").intValue()});
            nail(() -> jdbc.batchUpdate("UPDATE sale_d SET staff_cd = ? WHERE shop_no = ? AND sale_no = ? AND seq = ?", sArgs));
            // 미용 · 네일 지명 (add_hair.sql 전이면 건너뜀)
            List<Object[]> nArgs = new ArrayList<>();
            for (Map<String, Object> r : ds)
                if ("Y".equals(n(r, "nom_yn"))) nArgs.add(new Object[]{shopNo, no, d(r, "seq").intValue()});
            if (!nArgs.isEmpty())
                nail(() -> jdbc.batchUpdate("UPDATE sale_d SET nom_yn = 'Y' WHERE shop_no = ? AND sale_no = ? AND seq = ?", nArgs));
        }
        nail(() -> jdbc.update("UPDATE sale_d d JOIN m_item i ON i.shop_no = d.shop_no AND i.item_cd = d.item_cd " +
                "SET d.item_kind = i.item_kind WHERE d.shop_no = ? AND d.sale_no = ? AND i.item_kind <> 'P'", shopNo, no));
        List<Object[]> pArgs = new ArrayList<>();
        for (Map<String, Object> r : ps)
            pArgs.add(new Object[]{shopNo, no, d(r, "seq").intValue(), n(r, "pay_type"), d(r, "amt"), PosJson.str(r)});
        if (!pArgs.isEmpty())
            jdbc.batchUpdate("INSERT INTO sale_pay (shop_no, sale_no, seq, pay_type, amt, raw) VALUES (?,?,?,?,?,?)", pArgs);
    }

    // ------------------------------------------------------------ /api/close
    // {"sale_date":"2026-11-25","cnt":123,"amt":4567000}  → 서버 합계와 비교, 다르면 POS 가 그날 매출을 다시 보냄
    Map<String, Object> close(Shop shop, Map<String, Object> in) {
        java.sql.Date day = java.sql.Date.valueOf(LocalDate.parse(s(in, "sale_date"), D));
        int posCnt = d(in, "cnt").intValue();
        BigDecimal posAmt = d(in, "amt");
        Map<String, Object> r = jdbc.queryForMap(
                "SELECT COUNT(*) AS cnt, COALESCE(SUM(sale_amt), 0) AS amt FROM sale_h WHERE shop_no = ? AND sale_date = ?", shop.no, day);
        int srvCnt = ((Number) r.get("cnt")).intValue();
        BigDecimal srvAmt = new BigDecimal(String.valueOf(r.get("amt")));
        boolean match = srvCnt == posCnt && srvAmt.compareTo(posAmt) == 0;
        jdbc.update("INSERT INTO close_log (shop_no, sale_date, pos_cnt, pos_amt, srv_cnt, srv_amt, match_yn, chk_dt) VALUES (?,?,?,?,?,?,?,NOW()) " +
                "ON DUPLICATE KEY UPDATE pos_cnt=VALUES(pos_cnt), pos_amt=VALUES(pos_amt), srv_cnt=VALUES(srv_cnt), srv_amt=VALUES(srv_amt), " +
                "match_yn=VALUES(match_yn), chk_dt=NOW()", shop.no, day, posCnt, posAmt, srvCnt, srvAmt, match ? "Y" : "N");
        return PosJson.map("ok", 1, "match", match ? "Y" : "N", "srv_cnt", srvCnt, "srv_amt", srvAmt);
    }

    // ------------------------------------------------------------ /api/rows
    // 일반 자료 : {"tbl":"tb_member","rows":[{"sync_key":"M0001", ...POS 행}],"del":["M0002"]}
    public static final Set<String> TABLES = new HashSet<>(Arrays.asList(
            "tb_vendor", "tb_agency", "tb_guide", "tb_land", "tb_member", "tb_point_hist",
            "tb_in_h", "tb_in_d", "tb_vendor_pay", "tb_card_appr", "tb_cash_rcpt",
            "tb_item", "tb_fav_grp", "tb_set_h",
            // 의류 (POS v1.2)
            "tb_style", "tb_color", "tb_size_grp", "tb_stock", "tb_rebate_rule", "tb_markdown",
            // 네일 (POS v1.4)
            "tb_nail_menu",
            // 복구용 (매장 설정 · 직원 · 세트 구성 · 회원권 · 피부관리 · 단체 팀 · 일마감)
            "tb_set_d", "tb_grade", "tb_point_excl", "tb_mem_pass", "tb_skin_menu", "tb_skin_room", "tb_skin_staff", "tb_skin_book", "tb_pass_kind", "tb_pass_use",
            "tb_user", "tb_config", "tb_shop", "tb_pos", "tb_brand", "tb_brand_rule", "tb_comm_rule", "tb_taxfree_rate", "tb_team",
            "tb_day_close",
            // 도매 수금 (POS 패치 41)
            "tb_misu_pay"));

    @SuppressWarnings("unchecked")
    Map<String, Object> rows(Shop shop, Map<String, Object> in) {
        if ("S".equals(shop.status)) return PosJson.map("ok", 0, "err", "사용이 정지된 매장은 자료를 받지 않습니다");
        String tbl = s(in, "tbl");
        if (!TABLES.contains(tbl)) return PosJson.map("ok", 0, "err", "받지 않는 테이블 : " + tbl);
        List<Object[]> up = new ArrayList<>();
        for (Object o : list(in, "rows")) {
            Map<String, Object> r = new LinkedHashMap<>((Map<String, Object>) o);
            String key = s(r, "sync_key");
            if (key.isEmpty()) continue;
            r.remove("sync_key");
            r.put("shop_no", shop.no);
            up.add(new Object[]{shop.no, tbl, key, PosJson.str(r)});
            mirror(shop.no, tbl, r);
            com.sens.lush.util.PosStat.mirror(jdbc, shop.no, tbl, r);
        }
        if (!up.isEmpty())
            jdbc.batchUpdate("INSERT INTO sync_row (shop_no, tbl, row_key, data, del_yn, upd_dt) VALUES (?, ?, ?, ?, 'N', NOW()) " +
                    "ON DUPLICATE KEY UPDATE data = VALUES(data), del_yn = 'N', upd_dt = NOW()", up);
        List<Object[]> del = new ArrayList<>();
        for (Object o : list(in, "del")) {
            del.add(new Object[]{shop.no, tbl, String.valueOf(o)});
            mirrorDel(shop.no, tbl, String.valueOf(o));
            com.sens.lush.util.PosStat.mirrorDel(jdbc, shop.no, tbl, String.valueOf(o));
        }
        if (!del.isEmpty())
            jdbc.batchUpdate("UPDATE sync_row SET del_yn = 'Y', upd_dt = NOW() WHERE shop_no = ? AND tbl = ? AND row_key = ?", del);
        jdbc.update("UPDATE pos_shop SET last_send_dt = NOW() WHERE shop_no = ?", shop.no);
        return PosJson.map("ok", 1, "cnt", up.size() + del.size());
    }

    // ------------------------------------------------------------ /api/grp_items
    // 그룹 대표 매장 제품 공유 : 그룹 아이디 (st_user.kind = 'G') 에 대표 매장 (rep_shop_no) 을 정하면
    //   그룹의 다른 매장은 대표 매장이 보낸 tb_item (sync_row) 을 받아 감.  지운 · 판매중지 제품은 퍼뜨리지 않음
    //   {"since_dt":"…","since_key":"…","brand_ts":"…","pass_ts":"…"} → role N 그룹 아님 / R 대표 / M 일반 (items · brands · passes · next_dt · next_key · more · brand_ts · pass_ts)
    //   passes : 대표 매장 회원권 종류 (tb_pass_kind) — 회원권 제품 (item_kind M) 을 팔 때 종류가 있어야 함 (2026-12-15)
    static String fld(Object o) {
        String v = o == null ? "" : String.valueOf(o);
        if ("null".equals(v)) v = "";
        return v.replace(RS, ' ').replace(US, ' ').replace('\r', ' ').replace('\n', ' ');
    }

    @SuppressWarnings("unchecked")
    Map<String, Object> grpItems(Shop shop, Map<String, Object> in) {
        List<Map<String, Object>> g;
        try {
            g = jdbc.queryForList("SELECT u.user_id, u.rep_shop_no FROM st_user u JOIN st_user_shop s ON s.user_id = u.user_id " +
                    "WHERE u.kind = 'G' AND u.use_yn = 'Y' AND IFNULL(u.rep_shop_no, '') <> '' AND s.shop_no = ? ORDER BY u.user_id", shop.no);
        } catch (org.springframework.dao.DataAccessException e) {
            return PosJson.map("ok", 1, "role", "N");      // add_grp_item.sql 전
        }
        if (g.isEmpty()) return PosJson.map("ok", 1, "role", "N");
        String grp = String.valueOf(g.get(0).get("user_id")), rep = String.valueOf(g.get(0).get("rep_shop_no"));
        if (rep.equals(shop.no)) return PosJson.map("ok", 1, "role", "R", "grp", grp, "rep", rep);
        String now = jdbc.queryForObject("SELECT DATE_FORMAT(NOW(), '%Y-%m-%d %H:%i:%s')", String.class);
        String sinceDt = s(in, "since_dt"), sinceKey = s(in, "since_key"), brandTs = s(in, "brand_ts");
        if (!sinceDt.matches("\\d{4}-\\d{2}-\\d{2} \\d{2}:\\d{2}:\\d{2}")) { sinceDt = "1970-01-01 00:00:00"; sinceKey = ""; }
        if (!brandTs.matches("\\d{4}-\\d{2}-\\d{2} \\d{2}:\\d{2}:\\d{2}")) brandTs = "1970-01-01 00:00:00";
        String passTs = s(in, "pass_ts");
        if (!passTs.matches("\\d{4}-\\d{2}-\\d{2} \\d{2}:\\d{2}:\\d{2}")) passTs = "1970-01-01 00:00:00";
        // 브랜드 (바뀐 것)
        StringBuilder bs = new StringBuilder();
        for (Map<String, Object> r : jdbc.queryForList("SELECT data FROM sync_row WHERE shop_no = ? AND tbl = 'tb_brand' AND del_yn = 'N' AND upd_dt >= ?", rep, brandTs)) {
            Map<String, Object> d = PosJson.obj(String.valueOf(r.get("data")));
            if (bs.length() > 0) bs.append(RS);
            bs.append(fld(d.get("brand_cd"))).append(US).append(fld(d.get("brand_nm")));
        }
        // 회원권 종류 (바뀐 것) : 코드 · 이름 · 구분 · 횟수 · 가격 · 기간(월) · 순서 · 사용
        StringBuilder ps = new StringBuilder();
        for (Map<String, Object> r : jdbc.queryForList("SELECT data FROM sync_row WHERE shop_no = ? AND tbl = 'tb_pass_kind' AND del_yn = 'N' AND upd_dt >= ?", rep, passTs)) {
            Map<String, Object> d = PosJson.obj(String.valueOf(r.get("data")));
            if (ps.length() > 0) ps.append(RS);
            String[] pc = {"pass_cd", "pass_nm", "cat", "total_cnt", "price", "months", "sort_no", "use_yn"};
            for (int i = 0; i < pc.length; i++) {
                if (i > 0) ps.append(US);
                ps.append(fld(d.get(pc[i])));
            }
        }
        // 제품 (바뀐 순서, 1000 개씩)
        final int LIM = 1000;
        List<Map<String, Object>> rows = jdbc.queryForList("SELECT row_key, data, DATE_FORMAT(upd_dt, '%Y-%m-%d %H:%i:%s') AS ud FROM sync_row " +
                "WHERE shop_no = ? AND tbl = 'tb_item' AND del_yn = 'N' AND (upd_dt > ? OR (upd_dt = ? AND row_key > ?)) " +
                "ORDER BY upd_dt, row_key LIMIT " + LIM, rep, sinceDt, sinceDt, sinceKey);
        StringBuilder is = new StringBuilder();
        String nextDt = s(in, "since_dt"), nextKey = s(in, "since_key");
        for (Map<String, Object> r : rows) {
            Map<String, Object> d = PosJson.obj(String.valueOf(r.get("data")));
            if (is.length() > 0) is.append(RS);
            String[] cols = {"item_cd", "item_nm", "item_cn", "brand_cd", "group_nm", "maker_nm", "price", "list_price", "cost", "sale_yn",
                    "refund_yn", "no_comm_yn", "disc_yn", "pt_earn_yn", "pt_use_yn", "pt_add_rate", "item_kind"};
            for (int i = 0; i < cols.length; i++) {
                if (i > 0) is.append(US);
                is.append(fld(d.get(cols[i])));
            }
            nextDt = String.valueOf(r.get("ud"));
            nextKey = String.valueOf(r.get("row_key"));
        }
        return PosJson.map("ok", 1, "role", "M", "grp", grp, "rep", rep, "items", is.toString(), "brands", bs.toString(), "passes", ps.toString(), "pass_ts", now,
                "cnt", rows.size(), "next_dt", nextDt, "next_key", nextKey, "more", rows.size() >= LIM ? 1 : 0, "brand_ts", now);
    }

    // ------------------------------------------------------------ /api/resync_begin · resync_end
    // POS [다시 보내기 → 모든 표] : begin 이 서버 시각을 주고, POS 가 표 하나를 처음부터 끝까지 다시 보낸 뒤 end 를 부르면
    // 그 시각 전에 받은 줄 (= 이번에 다시 오지 않은 줄 = 매장에서 이미 지워진 줄) 을 지움 표시 (sync_row.del_yn = 'Y') + 펼친 표에서 지움
    Map<String, Object> resyncBegin() {
        String since = jdbc.queryForObject("SELECT DATE_FORMAT(NOW(), '%Y-%m-%d %H:%i:%s')", String.class);
        return PosJson.map("ok", 1, "since", since);
    }

    Map<String, Object> resyncEnd(Shop shop, Map<String, Object> in) {
        String tbl = s(in, "tbl"), since = s(in, "since");
        if (!TABLES.contains(tbl)) return PosJson.map("ok", 0, "err", "받지 않는 테이블 : " + tbl);
        if (!since.matches("\\d{4}-\\d{2}-\\d{2} \\d{2}:\\d{2}:\\d{2}")) return PosJson.map("ok", 0, "err", "시각 형식 오류 : " + since);
        List<String> keys = jdbc.queryForList("SELECT row_key FROM sync_row WHERE shop_no = ? AND tbl = ? AND del_yn = 'N' AND upd_dt < ?",
                String.class, shop.no, tbl, since);
        List<Object[]> del = new ArrayList<>();
        for (String k : keys) {
            del.add(new Object[]{shop.no, tbl, k});
            mirrorDel(shop.no, tbl, k);
            com.sens.lush.util.PosStat.mirrorDel(jdbc, shop.no, tbl, k);
        }
        if (!del.isEmpty())
            jdbc.batchUpdate("UPDATE sync_row SET del_yn = 'Y', upd_dt = NOW() WHERE shop_no = ? AND tbl = ? AND row_key = ?", del);
        return PosJson.map("ok", 1, "cnt", del.size());
    }

    /** 매장 상품 · 즐겨찾기 · 세트 · 세트 구성 → 휴대폰 검색용 표 (m_item · m_fav · m_set · m_set_d) */
    void mirror(String shop, String tbl, Map<String, Object> r) {
        switch (tbl) {
            case "tb_item":
                jdbc.update("INSERT INTO m_item (shop_no, item_cd, item_nm, item_cn, price, list_price, sale_yn, fav_cd, fav_sort, upd_dt) " +
                        "VALUES (?,?,?,?,?,?,?,?,?,NOW()) ON DUPLICATE KEY UPDATE item_nm = VALUES(item_nm), item_cn = VALUES(item_cn), " +
                        "price = VALUES(price), list_price = VALUES(list_price), sale_yn = VALUES(sale_yn), fav_cd = VALUES(fav_cd), " +
                        "fav_sort = VALUES(fav_sort), upd_dt = NOW()",
                        shop, s(r, "item_cd"), cut(s(r, "item_nm"), 60), n(r, "item_cn"), d(r, "price"), d(r, "list_price"),
                        def(n(r, "sale_yn"), "Y"), n(r, "fav_cd"), d(r, "fav_sort").intValue());
                apparel(() -> jdbc.update("UPDATE m_item SET style_cd = ?, color_cd = ?, size_cd = ?, brand_cd = ? WHERE shop_no = ? AND item_cd = ?",
                        n(r, "style_cd"), n(r, "color_cd"), n(r, "size_cd"), n(r, "brand_cd"), shop, s(r, "item_cd")));
                if (n(r, "item_kind") != null)
                    nail(() -> jdbc.update("UPDATE m_item SET item_kind = ? WHERE shop_no = ? AND item_cd = ?",
                            cut(s(r, "item_kind"), 1), shop, s(r, "item_cd")));
                break;
            case "tb_member": {
                // 휴대폰 사진 올릴 때 손님 찾기용 (이름 · 휴대폰 뒷 4자리만)
                String hp = nz(s(r, "hp")).replaceAll("[^0-9]", "");
                final String hp4 = hp.length() >= 4 ? hp.substring(hp.length() - 4) : hp;
                nail(() -> jdbc.update("INSERT INTO m_member (shop_no, mem_no, mem_nm, hp4, dormant_yn, upd_dt) VALUES (?,?,?,?,?,NOW()) " +
                        "ON DUPLICATE KEY UPDATE mem_nm = VALUES(mem_nm), hp4 = VALUES(hp4), dormant_yn = VALUES(dormant_yn), upd_dt = NOW()",
                        shop, s(r, "mem_no"), cut(s(r, "mem_nm"), 40), hp4, def(n(r, "dormant_yn"), "N")));
                break;
            }
            case "tb_nail_menu":
                nail(() -> jdbc.update("INSERT INTO m_nail_menu (shop_no, item_cd, cat, minutes, inc_amt, sort_no) VALUES (?,?,?,?,?,?) " +
                        "ON DUPLICATE KEY UPDATE cat = VALUES(cat), minutes = VALUES(minutes), inc_amt = VALUES(inc_amt), sort_no = VALUES(sort_no)",
                        shop, s(r, "item_cd"), cut(s(r, "cat"), 10), d(r, "minutes").intValue(), d(r, "inc_amt"), d(r, "sort_no").intValue()));
                nail(() -> jdbc.update("UPDATE m_nail_menu SET price1 = ?, price2 = ? WHERE shop_no = ? AND item_cd = ?",
                        dn(r, "price1"), dn(r, "price2"), shop, s(r, "item_cd")));
                break;
            case "tb_skin_staff":
                nail(() -> jdbc.update("INSERT INTO m_nail_staff (shop_no, staff_cd, staff_nm, svc_rate, prod_rate, use_yn) VALUES (?,?,?,?,?,?) " +
                        "ON DUPLICATE KEY UPDATE staff_nm = VALUES(staff_nm), svc_rate = VALUES(svc_rate), prod_rate = VALUES(prod_rate), use_yn = VALUES(use_yn)",
                        shop, s(r, "staff_cd"), cut(s(r, "staff_nm"), 20), d(r, "svc_rate"), d(r, "prod_rate"), def(n(r, "use_yn"), "Y")));
                nail(() -> jdbc.update("UPDATE m_nail_staff SET grade = ?, nom_rate = ?, base_pay = ? WHERE shop_no = ? AND staff_cd = ?",
                        cut(n(r, "grade"), 1), dn(r, "nom_rate"), d(r, "base_pay"), shop, s(r, "staff_cd")));
                break;
            case "tb_style":
                apparel(() -> jdbc.update("INSERT INTO m_style (shop_no, style_cd, style_nm, brand_cd, season, cat_nm, size_grp, tag_price, price, sale_yn, upd_dt) " +
                        "VALUES (?,?,?,?,?,?,?,?,?,?,NOW()) ON DUPLICATE KEY UPDATE style_nm = VALUES(style_nm), brand_cd = VALUES(brand_cd), " +
                        "season = VALUES(season), cat_nm = VALUES(cat_nm), size_grp = VALUES(size_grp), tag_price = VALUES(tag_price), " +
                        "price = VALUES(price), sale_yn = VALUES(sale_yn), upd_dt = NOW()",
                        shop, s(r, "style_cd"), cut(s(r, "style_nm"), 60), n(r, "brand_cd"), n(r, "season"), n(r, "cat_nm"), n(r, "size_grp"),
                        d(r, "tag_price"), d(r, "price"), def(n(r, "sale_yn"), "Y")));
                break;
            case "tb_color":
                apparel(() -> jdbc.update("INSERT INTO m_color (shop_no, color_cd, color_nm, sort_no) VALUES (?,?,?,?) " +
                        "ON DUPLICATE KEY UPDATE color_nm = VALUES(color_nm), sort_no = VALUES(sort_no)",
                        shop, s(r, "color_cd"), cut(s(r, "color_nm"), 20), d(r, "sort_no").intValue()));
                break;
            case "tb_size_grp":
                apparel(() -> jdbc.update("INSERT INTO m_size_grp (shop_no, grp_cd, grp_nm, sizes, sort_no) VALUES (?,?,?,?,?) " +
                        "ON DUPLICATE KEY UPDATE grp_nm = VALUES(grp_nm), sizes = VALUES(sizes), sort_no = VALUES(sort_no)",
                        shop, s(r, "grp_cd"), cut(s(r, "grp_nm"), 30), cut(s(r, "sizes"), 250), d(r, "sort_no").intValue()));
                break;
            case "tb_stock":
                apparel(() -> jdbc.update("INSERT INTO m_stock (shop_no, item_cd, qty, upd_dt) VALUES (?,?,?,NOW()) " +
                        "ON DUPLICATE KEY UPDATE qty = VALUES(qty), upd_dt = NOW()", shop, s(r, "item_cd"), d(r, "qty").intValue()));
                break;
            case "tb_rebate_rule":
                apparel(() -> jdbc.update("INSERT INTO m_rebate_rule (shop_no, rule_id, target_type, target_cd, staff_id, rate, fix_amt, from_dt, to_dt, use_yn) " +
                        "VALUES (?,?,?,?,?,?,?,?,?,?) ON DUPLICATE KEY UPDATE target_type = VALUES(target_type), target_cd = VALUES(target_cd), " +
                        "staff_id = VALUES(staff_id), rate = VALUES(rate), fix_amt = VALUES(fix_amt), from_dt = VALUES(from_dt), to_dt = VALUES(to_dt), use_yn = VALUES(use_yn)",
                        shop, d(r, "rule_id").intValue(), def(n(r, "target_type"), "A"), n(r, "target_cd"), n(r, "staff_id"), d(r, "rate"), d(r, "fix_amt"),
                        date(r, "from_dt"), date(r, "to_dt"), def(n(r, "use_yn"), "Y")));
                break;
            case "tb_markdown":
                apparel(() -> jdbc.update("INSERT INTO m_markdown (shop_no, md_id, target_type, target_cd, rate, from_dt, to_dt, use_yn, memo) " +
                        "VALUES (?,?,?,?,?,?,?,?,?) ON DUPLICATE KEY UPDATE target_type = VALUES(target_type), target_cd = VALUES(target_cd), rate = VALUES(rate), " +
                        "from_dt = VALUES(from_dt), to_dt = VALUES(to_dt), use_yn = VALUES(use_yn), memo = VALUES(memo)",
                        shop, d(r, "md_id").intValue(), def(n(r, "target_type"), "A"), n(r, "target_cd"), d(r, "rate"), date(r, "from_dt"), date(r, "to_dt"),
                        def(n(r, "use_yn"), "Y"), cut(s(r, "memo"), 100)));
                break;
            case "tb_fav_grp":
                jdbc.update("INSERT INTO m_fav (shop_no, fav_cd, fav_nm, sort_no, use_yn) VALUES (?,?,?,?,?) " +
                        "ON DUPLICATE KEY UPDATE fav_nm = VALUES(fav_nm), sort_no = VALUES(sort_no), use_yn = VALUES(use_yn)",
                        shop, s(r, "fav_cd"), cut(s(r, "fav_nm"), 20), d(r, "sort_no").intValue(), def(n(r, "use_yn"), "Y"));
                break;
            case "tb_set_d":
                // 세트 구성 (add_set_d.sql 전이면 건너뜀)
                setD(() -> jdbc.update("INSERT INTO m_set_d (shop_no, set_cd, seq, item_cd, qty) VALUES (?,?,?,?,?) " +
                        "ON DUPLICATE KEY UPDATE item_cd = VALUES(item_cd), qty = VALUES(qty)",
                        shop, s(r, "set_cd"), d(r, "seq").intValue(), cut(s(r, "item_cd"), 20), d(r, "qty").intValue()));
                break;
            case "tb_set_h":
                jdbc.update("INSERT INTO m_set (shop_no, set_cd, set_nm, set_price, fr_dt, to_dt, use_yn) VALUES (?,?,?,?,?,?,?) " +
                        "ON DUPLICATE KEY UPDATE set_nm = VALUES(set_nm), set_price = VALUES(set_price), fr_dt = VALUES(fr_dt), " +
                        "to_dt = VALUES(to_dt), use_yn = VALUES(use_yn)",
                        shop, s(r, "set_cd"), cut(s(r, "set_nm"), 60), d(r, "set_price"), date(r, "fr_dt"), date(r, "to_dt"), def(n(r, "use_yn"), "Y"));
                break;
            default:
        }
    }

    void mirrorDel(String shop, String tbl, String key) {
        switch (tbl) {
            case "tb_item": jdbc.update("DELETE FROM m_item WHERE shop_no = ? AND item_cd = ?", shop, key); break;
            case "tb_fav_grp": jdbc.update("DELETE FROM m_fav WHERE shop_no = ? AND fav_cd = ?", shop, key); break;
            case "tb_set_h":
                jdbc.update("DELETE FROM m_set WHERE shop_no = ? AND set_cd = ?", shop, key);
                setD(() -> jdbc.update("DELETE FROM m_set_d WHERE shop_no = ? AND set_cd = ?", shop, key));
                break;
            case "tb_set_d": {
                // 키 = 세트코드|순번
                int p = key.lastIndexOf('|');
                if (p > 0) {
                    String sc = key.substring(0, p), sq = key.substring(p + 1);
                    setD(() -> jdbc.update("DELETE FROM m_set_d WHERE shop_no = ? AND set_cd = ? AND seq = ?", shop, sc, Integer.parseInt(sq.trim())));
                }
                break;
            }
            case "tb_style": apparel(() -> jdbc.update("DELETE FROM m_style WHERE shop_no = ? AND style_cd = ?", shop, key)); break;
            case "tb_color": apparel(() -> jdbc.update("DELETE FROM m_color WHERE shop_no = ? AND color_cd = ?", shop, key)); break;
            case "tb_size_grp": apparel(() -> jdbc.update("DELETE FROM m_size_grp WHERE shop_no = ? AND grp_cd = ?", shop, key)); break;
            case "tb_stock": apparel(() -> jdbc.update("DELETE FROM m_stock WHERE shop_no = ? AND item_cd = ?", shop, key)); break;
            case "tb_rebate_rule": apparel(() -> jdbc.update("DELETE FROM m_rebate_rule WHERE shop_no = ? AND rule_id = ?", shop, key)); break;
            case "tb_markdown": apparel(() -> jdbc.update("DELETE FROM m_markdown WHERE shop_no = ? AND md_id = ?", shop, key)); break;
            case "tb_member": nail(() -> jdbc.update("DELETE FROM m_member WHERE shop_no = ? AND mem_no = ?", shop, key)); break;
            case "tb_nail_menu": nail(() -> jdbc.update("DELETE FROM m_nail_menu WHERE shop_no = ? AND item_cd = ?", shop, key)); break;
            case "tb_skin_staff": nail(() -> jdbc.update("DELETE FROM m_nail_staff WHERE shop_no = ? AND staff_cd = ?", shop, key)); break;
            default:
        }
    }

    /** 의류 표 반영 : add_apparel.sql 을 아직 실행하지 않았으면 (표 · 칸 없음) 건너뛰고 한 번만 알림 */
    static volatile boolean apparelWarned = false;
    void apparel(Runnable job) {
        try {
            job.run();
        } catch (org.springframework.dao.DataAccessException e) {
            if (!apparelWarned) {
                apparelWarned = true;
                log.warn("의류 자료 반영 건너뜀 (sql/add_apparel.sql 실행 필요) : " + e.getMostSpecificCause().getMessage());
            }
        }
    }

    /** 영업일자 등 (add_vendor_pack.sql) : 아직 실행하지 않았으면 건너뛰고 한 번만 알림 */
    static volatile boolean migWarned = false;
    /** 세트 구성 (m_set_d) : add_set_d.sql 을 아직 실행하지 않았으면 건너뛰고 한 번만 알림 */
    static volatile boolean setDWarned = false;
    void setD(Runnable job) {
        try {
            job.run();
        } catch (org.springframework.dao.DataAccessException e) {
            if (!setDWarned) {
                setDWarned = true;
                log.warn("세트 구성 반영 건너뜀 (sql/add_set_d.sql 실행 필요) : " + e.getMostSpecificCause().getMessage());
            }
        } catch (NumberFormatException ignore) { }
    }

    /** 현금 · 카드 금액 : add_cashcard.sql 을 아직 실행하지 않았으면 건너뛰고 한 번만 알림 */
    static volatile boolean cashCardWarned = false;
    private static volatile boolean saleCostWarned = false;
    void saleCost(Runnable job) {
        try {
            job.run();
        } catch (org.springframework.dao.DataAccessException e) {
            if (!saleCostWarned) {
                saleCostWarned = true;
                log.warn("판매 원가 반영 건너뜀 (sql/add_salecost.sql 실행 필요) : " + e.getMostSpecificCause().getMessage());
            }
        }
    }

    private static volatile boolean wsWarned = false;
    void ws(Runnable job) {
        try {
            job.run();
        } catch (org.springframework.dao.DataAccessException e) {
            if (!wsWarned) {
                wsWarned = true;
                log.warn("도매 칸 반영 건너뜀 (sql/add_ws.sql 실행 필요) : " + e.getMostSpecificCause().getMessage());
            }
        }
    }

    void cashCard(Runnable job) {
        try {
            job.run();
        } catch (org.springframework.dao.DataAccessException e) {
            if (!cashCardWarned) {
                cashCardWarned = true;
                log.warn("현금 · 카드 금액 반영 건너뜀 (sql/add_cashcard.sql 실행 필요) : " + e.getMostSpecificCause().getMessage());
            }
        }
    }

    void mig(Runnable job) {
        try {
            job.run();
        } catch (org.springframework.dao.DataAccessException e) {
            if (!migWarned) {
                migWarned = true;
                log.warn("영업일자 반영 건너뜀 (sql/add_vendor_pack.sql 실행 필요) : " + e.getMostSpecificCause().getMessage());
            }
        }
    }

    /** 네일 표 반영 : add_nail.sql 을 아직 실행하지 않았으면 건너뛰고 한 번만 알림 */
    static volatile boolean nailWarned = false;
    void nail(Runnable job) {
        try {
            job.run();
        } catch (org.springframework.dao.DataAccessException e) {
            if (!nailWarned) {
                nailWarned = true;
                log.warn("네일 자료 반영 건너뜀 (sql/add_nail.sql 실행 필요) : " + e.getMostSpecificCause().getMessage());
            }
        }
    }

    // ------------------------------------------------------------ /api/pull
    // 매장이 받을 것 : 신제품 (item_ts 이후 바뀐 본사 제품) · 공지 (notice_ts 이후) · 최신 버전
    Map<String, Object> pull(Shop shop, Map<String, Object> in) {
        String its = s(in, "item_ts"), nts = s(in, "notice_ts");
        StringBuilder items = new StringBuilder(), notices = new StringBuilder();
        String[] maxI = {its}, maxN = {nts};
        jdbc.query("SELECT item_cd, item_nm, item_cn, brand_cd, brand_nm, group_nm, price, list_price, refund_yn, sale_yn, maker_nm, " +
                "DATE_FORMAT(upd_dt, '%Y-%m-%d %H:%i:%s.%f') FROM hq_item WHERE (? = '' OR upd_dt > ?) ORDER BY upd_dt LIMIT 2000", (RowCallbackHandler) rs -> {
                    if (items.length() > 0) items.append(RS);
                    for (int i = 1; i <= 11; i++) { if (i > 1) items.append(US); items.append(clean(rs.getString(i))); }
                    maxI[0] = rs.getString(12);
                }, its, its.isEmpty() ? "2000-01-01" : its);
        jdbc.query("SELECT notice_id, title, body, start_dt, end_dt, popup_yn, del_yn, DATE_FORMAT(upd_dt, '%Y-%m-%d %H:%i:%s.%f') " +
                "FROM hq_notice WHERE (shop_no IS NULL OR shop_no = ?) AND (? = '' OR upd_dt > ?) ORDER BY upd_dt LIMIT 500", (RowCallbackHandler) rs -> {
                    if (notices.length() > 0) notices.append(RS);
                    for (int i = 1; i <= 7; i++) {
                        if (i > 1) notices.append(US);
                        String v = rs.getString(i);
                        notices.append(i == 3 ? nz(v).replace(String.valueOf(RS), "").replace(String.valueOf(US), "").replace("\r", "") : clean(v));
                    }
                    maxN[0] = rs.getString(8);
                }, shop.no, nts, nts.isEmpty() ? "2000-01-01" : nts);
        String[] ver = {"", ""};
        jdbc.query("SELECT k, v FROM hq_config WHERE k IN ('app_ver', 'app_url')", (RowCallbackHandler) rs -> {
            if ("app_ver".equals(rs.getString(1))) ver[0] = nz(rs.getString(2)); else ver[1] = nz(rs.getString(2));
        });
        return PosJson.map("ok", 1, "items", items.toString(), "notices", notices.toString(),
                "item_ts", maxI[0], "notice_ts", maxN[0], "app_ver", ver[0], "app_url", ver[1]);
    }

    // ------------------------------------------------------------ /api/update  /api/update_file : POS 프로그램 업데이트
    /** 최신 버전 · 변경 내용 · 받을 파일 (이름 US 크기 US md5, 줄 RS) */
    private Map<String, Object> updateInfo() {
        Map<String, String> c = new HashMap<>();
        jdbc.query("SELECT k, v FROM hq_config WHERE k IN ('app_ver', 'app_memo')", (RowCallbackHandler) rs -> { c.put(rs.getString(1), nz(rs.getString(2))); });
        StringBuilder b = new StringBuilder();
        for (Map<String, Object> f : com.sens.lush.util.PosUpdate.list("live")) {
            if (b.length() > 0) b.append(RS);
            b.append(f.get("name")).append(US).append(f.get("size")).append(US).append(f.get("md5"));
        }
        return PosJson.map("ok", 1, "ver", nz(c.get("app_ver")), "memo", nz(c.get("app_memo")).replace("\r", ""), "files", b.toString());
    }

    /** 파일 하나 내려주기 : 본문 {shop_no, key, name} → 파일 그대로 (실패하면 HTTP 4xx + 글) */
    @PostMapping("/api/update_file")
    public void updateFile(HttpServletRequest req, HttpServletResponse res) throws IOException {
        Map<String, Object> in;
        try {
            in = PosJson.obj(body(req, MAX_BODY));
        } catch (Exception e) {
            res.sendError(400, "요청 형식 오류");
            return;
        }
        String who = "api:" + s(in, "shop_no");
        if (AuthGuard.blockedMinutes(who) > 0) { res.sendError(403, "인증키를 여러 번 틀려 잠시 막혔습니다"); return; }
        Shop shop = Shop.load(jdbc, s(in, "shop_no"));
        if (shop == null || !same(shop.key, s(in, "key"))) {
            AuthGuard.fail(who);
            res.sendError(403, "매장번호 또는 인증키가 맞지 않습니다");
            return;
        }
        AuthGuard.ok(who);
        java.io.File f = com.sens.lush.util.PosUpdate.liveFile(s(in, "name"));
        if (f == null) { res.sendError(404, "없는 파일 : " + s(in, "name")); return; }
        res.setContentType("application/octet-stream");
        res.setHeader("Content-Length", String.valueOf(f.length()));
        res.setHeader("Cache-Control", "no-store");
        try (java.io.InputStream i = new java.io.FileInputStream(f); java.io.OutputStream o = res.getOutputStream()) {
            byte[] buf = new byte[65536];
            int k;
            while ((k = i.read(buf)) > 0) o.write(buf, 0, k);
        }
        System.out.println("[" + java.time.LocalDateTime.now(PosConf.KST).format(LOG_TM) + "] POS " + shop.no + " 업데이트 받음 " + f.getName() + " " + f.length() + "B");
    }

    // ------------------------------------------------------------ /api/mcart_list  /api/mcart_set
    // 모바일 장바구니 : POS [모바일] 을 누를 때 오늘 것을 받아 감
    //   carts : 번호 · 메모 · 담당 · 상태 · 수량 · 금액 · POS · 시각   lines : 번호 · 줄 · 구분(I/S) · 코드 · 수량 · 가격
    Map<String, Object> mcartList(Shop shop, Map<String, Object> in) {
        String dt = s(in, "cart_dt");
        if (dt.isEmpty()) dt = pos_mobile_Controller.today();
        StringBuilder hs = new StringBuilder(), ls = new StringBuilder();
        jdbc.query("SELECT cart_seq, memo, staff, status, item_cnt, tot_amt, pos_no, DATE_FORMAT(COALESCE(upd_dt, reg_dt), '%H:%i') " +
                "FROM mcart_h WHERE shop_no = ? AND cart_dt = ? ORDER BY cart_seq", (RowCallbackHandler) rs -> {
                    if (hs.length() > 0) hs.append(RS);
                    for (int i = 1; i <= 8; i++) { if (i > 1) hs.append(US); hs.append(clean(rs.getString(i))); }
                }, shop.no, dt);
        jdbc.query("SELECT cart_seq, line_no, kind, item_cd, qty, price FROM mcart_d WHERE shop_no = ? AND cart_dt = ? ORDER BY cart_seq, line_no", (RowCallbackHandler) rs -> {
            if (ls.length() > 0) ls.append(RS);
            for (int i = 1; i <= 6; i++) { if (i > 1) ls.append(US); ls.append(clean(rs.getString(i))); }
        }, shop.no, dt);
        return PosJson.map("ok", 1, "cart_dt", dt, "carts", hs.toString(), "lines", ls.toString());
    }

    // {"cart_dt":"20261126","seq":7,"status":"L" 또는 "C","expect":"W","pos_no":"01"}
    //   expect 상태일 때만 바꿈 → 두 POS 가 같은 장바구니를 동시에 불러가지 못함
    Map<String, Object> mcartSet(Shop shop, Map<String, Object> in) {
        String dt = s(in, "cart_dt"), st = s(in, "status"), ex = s(in, "expect"), pos = s(in, "pos_no");
        int seq = d(in, "seq").intValue();
        if (!("L".equals(st) || "C".equals(st))) return PosJson.map("ok", 0, "err", "상태 값 오류 : " + st);
        if (ex.isEmpty()) ex = "W";
        int n = jdbc.update("UPDATE mcart_h SET status = ?, pos_no = CASE WHEN ? = 'L' THEN ? ELSE pos_no END, upd_dt = NOW() " +
                "WHERE shop_no = ? AND cart_dt = ? AND cart_seq = ? AND status = ?", st, st, pos, shop.no, dt, seq, ex);
        List<Map<String, Object>> now = jdbc.queryForList(
                "SELECT status, pos_no FROM mcart_h WHERE shop_no = ? AND cart_dt = ? AND cart_seq = ?", shop.no, dt, seq);
        if (now.isEmpty()) return PosJson.map("ok", 0, "err", seq + " 번 장바구니가 서버에 없습니다");
        return PosJson.map("ok", 1, "changed", n, "status", nz((String) now.get(0).get("status")), "pos_no", nz((String) now.get(0).get("pos_no")));
    }

    // ------------------------------------------------------------ /api/mdev_code  /api/mdev_list  /api/mdev_off
    // 휴대폰 연결 코드 : {"pos_no":"01","nm":"김민지"}  → code (숫자 6자리, 5분), sec
    Map<String, Object> mdevCode(Shop shop, Map<String, Object> in) {
        jdbc.update("DELETE FROM m_device WHERE status = 'P' AND code_exp < NOW() - INTERVAL 1 DAY");
        // 이 매장의 쓰지 않은 코드는 지움 (한 번에 한 코드)
        jdbc.update("DELETE FROM m_device WHERE shop_no = ? AND status = 'P'", shop.no);
        String code = null;
        for (int i = 0; i < 50 && code == null; i++) {
            String c = newPin6();
            Integer n = jdbc.queryForObject("SELECT COUNT(*) FROM m_device WHERE pair_code = ? AND status = 'P' AND code_exp > NOW()", Integer.class, c);
            if (n == null || n == 0) code = c;
        }
        if (code == null) return PosJson.map("ok", 0, "err", "코드를 만들지 못했습니다. 다시 눌러 주세요");
        jdbc.update("INSERT INTO m_device (shop_no, dev_nm, status, pair_code, code_exp, pos_no, reg_dt) " +
                "VALUES (?, ?, 'P', ?, NOW() + INTERVAL 5 MINUTE, ?, NOW())", shop.no, cut(s(in, "nm"), 30), code, cut(s(in, "pos_no"), 10));
        return PosJson.map("ok", 1, "code", code, "sec", 300);
    }

    // 연결된 휴대폰 : rows  번호 · 이름 · 상태(A 연결 / P 코드 대기) · 연결 시각 · 마지막 사용 · POS   (행 \u001e, 칸 \u001f)
    Map<String, Object> mdevList(Shop shop) {
        StringBuilder sb = new StringBuilder();
        jdbc.query("SELECT dev_id, IFNULL(dev_nm, ''), status, IFNULL(DATE_FORMAT(pair_dt, '%Y-%m-%d %H:%i'), ''), " +
                "IFNULL(DATE_FORMAT(last_dt, '%Y-%m-%d %H:%i'), ''), IFNULL(pos_no, '') FROM m_device " +
                "WHERE shop_no = ? AND (status = 'A' OR (status = 'P' AND code_exp > NOW())) ORDER BY status, dev_id", (RowCallbackHandler) rs -> {
                    if (sb.length() > 0) sb.append(RS);
                    for (int i = 1; i <= 6; i++) { if (i > 1) sb.append(US); sb.append(clean(rs.getString(i))); }
                }, shop.no);
        return PosJson.map("ok", 1, "rows", sb.toString());
    }

    // 휴대폰 끊기 : {"dev_id":12}   (dev_id 0 = 이 매장 휴대폰 모두)
    Map<String, Object> mdevOff(Shop shop, Map<String, Object> in) {
        long id = d(in, "dev_id").longValue();
        int n = id == 0
                ? jdbc.update("UPDATE m_device SET status = 'X', token_hash = NULL, pair_code = NULL WHERE shop_no = ? AND status IN ('A', 'P')", shop.no)
                : jdbc.update("UPDATE m_device SET status = 'X', token_hash = NULL, pair_code = NULL WHERE shop_no = ? AND dev_id = ?", shop.no, id);
        return PosJson.map("ok", 1, "count", n);
    }

    // ------------------------------------------------------------ /api/mstk_open  /api/mstk_pull
    // {"chk_no":"K20261127-01","title":"전체 재고조사","status":"W"}   W 시작 (휴대폰에 보임) / C 확정 · X 삭제 (휴대폰에서 사라짐)
    Map<String, Object> mstkOpen(Shop shop, Map<String, Object> in) {
        String no = s(in, "chk_no"), title = cut(s(in, "title"), 60), st = s(in, "status");
        if (no.isEmpty() || no.length() > 20) return PosJson.map("ok", 0, "err", "조사번호 오류");
        if (!("W".equals(st) || "C".equals(st) || "X".equals(st))) return PosJson.map("ok", 0, "err", "상태 값 오류 : " + st);
        jdbc.update("INSERT INTO mstk_h (shop_no, chk_no, title, status, reg_dt, upd_dt) VALUES (?, ?, ?, ?, NOW(), NOW()) " +
                "ON DUPLICATE KEY UPDATE title = IF(VALUES(title) = '', title, VALUES(title)), status = VALUES(status), upd_dt = NOW()", shop.no, no, title, st);
        return PosJson.map("ok", 1);
    }

    // {"chk_no":"…","after":123}  → scan_id 가 after 보다 큰 줄 (최대 2000 줄)
    //   rows : scan_id · 바코드 · 수량 · 담당 · 위치   last : 마지막 scan_id   more : 1 이면 더 있음
    Map<String, Object> mstkPull(Shop shop, Map<String, Object> in) {
        String no = s(in, "chk_no");
        long after = d(in, "after").longValue();
        StringBuilder sb = new StringBuilder();
        long[] last = { after };
        int[] cnt = { 0 };
        jdbc.query("SELECT scan_id, item_cd, qty, IFNULL(staff, ''), IFNULL(loc, '') FROM mstk_scan " +
                "WHERE shop_no = ? AND chk_no = ? AND scan_id > ? ORDER BY scan_id LIMIT 2000", (RowCallbackHandler) rs -> {
                    if (sb.length() > 0) sb.append(RS);
                    for (int i = 1; i <= 5; i++) { if (i > 1) sb.append(US); sb.append(clean(rs.getString(i))); }
                    last[0] = rs.getLong(1);
                    cnt[0]++;
                }, shop.no, no, after);
        return PosJson.map("ok", 1, "rows", sb.toString(), "last", last[0], "more", cnt[0] >= 2000 ? 1 : 0);
    }

    // ------------------------------------------------------------ /api/restore  /api/restore_cnt
    // 매장 DB 복구 : 본사에 있는 매장 자료를 POS 로 돌려줌 (sync_row 의 POS 행 JSON, 매출은 sale_h · sale_d · sale_pay 의 raw)
    //   {"tbl":"tb_member","after":"마지막 키"} → rows : 행마다 "칸\u001d값\u001f칸\u001d값…" (NULL = \u0015), 행은 \u001e
    //   last : 다음 요청의 after,  more : 1 이면 더 있음
    static final String GS = "\u001d", NUL = "\u0015";
    static final int RESTORE_PAGE = 300;

    /** 날짜로 거를 수 있는 표 → JSON 의 날짜 칸 (매출 쪽 · 입고 쪽).  "from" 이 있으면 그 날짜 이후 자료만 */
    static final Map<String, String> RS_DATE = new HashMap<>();
    static {
        RS_DATE.put("tb_team", "team_dt");
        RS_DATE.put("tb_day_close", "close_dt");
        RS_DATE.put("tb_card_appr", "appr_dt");
        RS_DATE.put("tb_cash_rcpt", "appr_dt");
        RS_DATE.put("tb_in_h", "in_dt");
        RS_DATE.put("tb_vendor_pay", "pay_dt");
    }

    /** "yyyy-mm-dd" 만 받음 (아니면 "" = 전체) */
    static String ymd(String v) {
        v = v == null ? "" : v.trim();
        if (v.matches("\\d{8}")) v = v.substring(0, 4) + "-" + v.substring(4, 6) + "-" + v.substring(6);
        return v.matches("\\d{4}-\\d{2}-\\d{2}") ? v : "";
    }

    /** 날짜 조건 SQL (r = sync_row 별칭).  안 거르는 표면 "" */
    static String rsDateCond(String tbl) {
        String col = RS_DATE.get(tbl);
        if (col != null) return " AND LEFT(JSON_UNQUOTE(JSON_EXTRACT(r.data, '$." + col + "')), 10) >= ?";
        if ("tb_in_d".equals(tbl))
            return " AND EXISTS (SELECT 1 FROM sync_row h WHERE h.shop_no = r.shop_no AND h.tbl = 'tb_in_h' AND h.del_yn = 'N' " +
                    "AND h.row_key = SUBSTRING_INDEX(r.row_key, '|', 1) AND LEFT(JSON_UNQUOTE(JSON_EXTRACT(h.data, '$.in_dt')), 10) >= ?)";
        return "";
    }

    @SuppressWarnings("unchecked")
    Map<String, Object> restore(Shop shop, Map<String, Object> in) {
        String tbl = s(in, "tbl"), after = s(in, "after"), from = ymd(s(in, "from"));
        List<String[]> got = new ArrayList<>();   // {키, JSON}
        List<Object> args = new ArrayList<>();
        String sql;
        switch (tbl) {
            case "tb_sale_h":
                sql = "SELECT sale_no, raw FROM sale_h WHERE shop_no = ? AND sale_no > ? AND raw IS NOT NULL";
                args.add(shop.no); args.add(after);
                if (!from.isEmpty()) { sql += " AND sale_date >= ?"; args.add(java.sql.Date.valueOf(from)); }
                sql += " ORDER BY sale_no LIMIT " + RESTORE_PAGE;
                break;
            case "tb_sale_d":
            case "tb_sale_pay": {
                String t = "tb_sale_d".equals(tbl) ? "sale_d" : "sale_pay";
                String[] k = after.split("\\|", -1);
                String no = k.length > 0 ? k[0] : "";
                int seq = k.length > 1 && k[1].matches("-?\\d+") ? Integer.parseInt(k[1]) : -1;
                sql = "SELECT CONCAT(t.sale_no, '|', t.seq), t.raw FROM " + t + " t WHERE t.shop_no = ? AND (t.sale_no > ? OR (t.sale_no = ? AND t.seq > ?)) AND t.raw IS NOT NULL";
                args.add(shop.no); args.add(no); args.add(no); args.add(seq);
                if (!from.isEmpty()) {
                    sql += " AND EXISTS (SELECT 1 FROM sale_h h WHERE h.shop_no = t.shop_no AND h.sale_no = t.sale_no AND h.sale_date >= ?)";
                    args.add(java.sql.Date.valueOf(from));
                }
                sql += " ORDER BY t.sale_no, t.seq LIMIT " + RESTORE_PAGE;
                break;
            }
            default:
                if (!TABLES.contains(tbl)) return PosJson.map("ok", 0, "err", "복구하지 않는 테이블 : " + tbl);
                sql = "SELECT r.row_key, r.data FROM sync_row r WHERE r.shop_no = ? AND r.tbl = ? AND r.del_yn = 'N' AND r.row_key > ?";
                args.add(shop.no); args.add(tbl); args.add(after);
                String cond = from.isEmpty() ? "" : rsDateCond(tbl);
                if (!cond.isEmpty()) { sql += cond; args.add(from); }
                sql += " ORDER BY r.row_key LIMIT " + RESTORE_PAGE;
        }
        jdbc.query(sql, (RowCallbackHandler) rs -> got.add(new String[]{rs.getString(1), rs.getString(2)}), args.toArray());
        StringBuilder sb = new StringBuilder();
        String last = after;
        for (String[] g : got) {
            last = g[0];
            Map<String, Object> m;
            try {
                m = new LinkedHashMap<>(PosJson.obj(g[1]));
            } catch (Exception e) {
                continue;
            }
            m.remove("sync_key");
            m.remove("shop_no");
            StringBuilder row = new StringBuilder();
            for (Map.Entry<String, Object> e : m.entrySet()) {
                Object v = e.getValue();
                if (v instanceof Map || v instanceof Collection) continue;
                if (row.length() > 0) row.append(US);
                row.append(clean(e.getKey())).append(GS).append(v == null ? NUL : clean(String.valueOf(v)));
            }
            if (sb.length() > 0) sb.append(RS);
            sb.append(row);
        }
        return PosJson.map("ok", 1, "rows", sb.toString(), "last", last, "more", got.size() >= RESTORE_PAGE ? 1 : 0, "cnt", got.size());
    }

    /** 복구할 자료 수 (테이블별).  sfrom (매출일자) · ifrom (입고일자) 이 있으면 그 날짜 이후 수도 함께 : "tb_in_h=1200  (2026-12-01 이후 35)" */
    Map<String, Object> restoreCnt(Shop shop, Map<String, Object> in) {
        String sfrom = ymd(s(in, "sfrom")), ifrom = ymd(s(in, "ifrom"));
        List<String> out = new ArrayList<>();
        List<Object[]> base = new ArrayList<>();
        jdbc.query("SELECT tbl, COUNT(*) FROM sync_row WHERE shop_no = ? AND del_yn = 'N' GROUP BY tbl ORDER BY tbl",
                (RowCallbackHandler) rs -> base.add(new Object[]{rs.getString(1), rs.getLong(2)}), shop.no);
        for (Object[] b : base) {
            String tbl = (String) b[0];
            String one = tbl + "=" + b[1];
            String from = rsFromOf(tbl, sfrom, ifrom);
            if (!from.isEmpty()) {
                Long c = jdbc.queryForObject("SELECT COUNT(*) FROM sync_row r WHERE r.shop_no = ? AND r.tbl = ? AND r.del_yn = 'N'" + rsDateCond(tbl),
                        Long.class, shop.no, tbl, from);
                one += "  (" + from + " 이후 " + c + ")";
            }
            out.add(one);
        }
        String[][] sale = { {"tb_sale_h", "sale_h"}, {"tb_sale_d", "sale_d"}, {"tb_sale_pay", "sale_pay"} };
        for (String[] t : sale) {
            Long c = jdbc.queryForObject("SELECT COUNT(*) FROM " + t[1] + " WHERE shop_no = ?", Long.class, shop.no);
            String one = t[0] + "=" + c;
            if (!sfrom.isEmpty()) {
                Long f = "sale_h".equals(t[1])
                        ? jdbc.queryForObject("SELECT COUNT(*) FROM sale_h WHERE shop_no = ? AND sale_date >= ?", Long.class, shop.no, java.sql.Date.valueOf(sfrom))
                        : jdbc.queryForObject("SELECT COUNT(*) FROM " + t[1] + " t JOIN sale_h h ON h.shop_no = t.shop_no AND h.sale_no = t.sale_no " +
                                "WHERE t.shop_no = ? AND h.sale_date >= ?", Long.class, shop.no, java.sql.Date.valueOf(sfrom));
                one += "  (" + sfrom + " 이후 " + f + ")";
            }
            out.add(one);
        }
        return PosJson.map("ok", 1, "cnt", String.join(String.valueOf(US), out));
    }

    /** 표가 어느 날짜를 따르는지 : 매출 쪽 → sfrom,  입고 쪽 → ifrom,  그 밖 → "" */
    static String rsFromOf(String tbl, String sfrom, String ifrom) {
        switch (tbl) {
            case "tb_in_h": case "tb_in_d": case "tb_vendor_pay": return ifrom;
            case "tb_team": case "tb_day_close": case "tb_card_appr": case "tb_cash_rcpt": return sfrom;
            default: return "";
        }
    }

    // ------------------------------------------------------------ /api/kko  /api/kko_chk  알림톡 (회원가입 · 피부관리 예약)
    //   {"tpl":"shop24","sms":"JOIN","force":0,"user":"직원","list":[{"hp","mem_no","mem_nm","ref","params":{"고객명":"…"}}]}
    //   한 명이면 list 대신 hp · mem_no · mem_nm · ref · params 를 바로 넣어도 됨
    //   kko_chk : {"tpl","refs":"ref\u001fref…"} → sent : 이미 보낸 ref
    @SuppressWarnings("unchecked")
    Map<String, Object> kko(Shop shop, Map<String, Object> in) {
        List<Object> list;
        if (in.get("list") instanceof List) list = (List<Object>) in.get("list");
        else {
            list = new ArrayList<>();
            Map<String, Object> one = new LinkedHashMap<>();
            for (String k : new String[]{"hp", "mem_no", "mem_nm", "ref", "params"}) one.put(k, in.get(k));
            list.add(one);
        }
        return com.sens.lush.util.PosKko.send(jdbc, ips, shop.no, s(in, "tpl"), s(in, "sms"), list, "1".equals(s(in, "force")), s(in, "user"));
    }

    // ------------------------------------------------------------ 도우미
    @SuppressWarnings("unchecked")
    static Map<String, List<Map<String, Object>>> group(List<Object> rows) {
        Map<String, List<Map<String, Object>>> m = new HashMap<>();
        for (Object o : rows) {
            Map<String, Object> r = (Map<String, Object>) o;
            m.computeIfAbsent(s(r, "sale_no"), k -> new ArrayList<>()).add(r);
        }
        return m;
    }

    @SuppressWarnings("unchecked")
    static List<Object> list(Map<String, Object> m, String k) {
        Object v = m.get(k);
        return v instanceof List ? (List<Object>) v : Collections.emptyList();
    }

    static String def(String v, String d) { return v == null ? d : v; }

    /** "2026-11-25 14:03:11" 또는 "2026-11-25" */
    static Timestamp ts(Map<String, Object> m, String k) {
        String v = s(m, k);
        if (v.isEmpty()) return null;
        if (v.length() == 10) v += " 00:00:00";
        if (v.length() > 19) v = v.substring(0, 19);
        return Timestamp.valueOf(v.replace('T', ' '));
    }

    static java.sql.Date date(Map<String, Object> m, String k) {
        String v = s(m, k);
        if (v.length() < 10) return null;
        try { return java.sql.Date.valueOf(v.substring(0, 10)); } catch (IllegalArgumentException e) { return null; }
    }

    /** pos_shop 한 줄 */
    static final class Shop {
        String no, key, status, notice;
        LocalDate expire;
        int maxPos, grace, sendDays;

        static Shop load(JdbcTemplate jdbc, String no) {
            if (no == null || no.isEmpty()) return null;
            List<Shop> l = jdbc.query("SELECT shop_no, api_key, status, expire_dt, max_pos, grace_days, send_days, notice FROM pos_shop WHERE shop_no = ?",
                    (rs, i) -> {
                        Shop s = new Shop();
                        s.no = rs.getString(1); s.key = rs.getString(2); s.status = rs.getString(3);
                        java.sql.Date e = rs.getDate(4);
                        s.expire = e == null ? null : e.toLocalDate();
                        s.maxPos = rs.getInt(5); s.grace = rs.getInt(6); s.sendDays = rs.getInt(7); s.notice = rs.getString(8);
                        return s;
                    }, no);
            return l.isEmpty() ? null : l.get(0);
        }
    }
}
