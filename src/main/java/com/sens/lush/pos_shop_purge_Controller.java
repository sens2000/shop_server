package com.sens.lush;

import static com.sens.lush.util.PosConf.*;

import com.sens.lush.util.PosJson;
import java.io.IOException;
import java.time.LocalDate;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;

/**
 * 매장 자료 삭제 (2026-12-14, 본사 관리 → 매장 → [자료 삭제]).  되돌릴 수 없음 · 백업 없음
 *   ALL  : 본사 DB (sens_pos) 에서 shop_no 칸이 있는 모든 표의 그 매장 자료 + 매장번호 (pos_shop) 까지
 *          (msg_target 은 msg_job 을 따라).  ipserver (문자 서버) 자료는 그대로
 *   DATE : 정한 날짜 이전의 거래 자료만 (매출 · 결제 · 입고 · 카드 승인 · 외상 · 거래처 지급 · 마감 · 재고조사 · 장바구니 · 문자 내역 · 동기화 거래 자료)
 *          회원 · 제품 · 재고 · 설정 · 매장번호는 남김
 *   지우기는 뒤에서 (1만 줄씩) 하고, 화면이 진행 상황을 읽음.  매장번호를 똑같이 넣어야 시작
 */
@Controller
public class pos_shop_purge_Controller {

    @Autowired @Qualifier("jdbcSensdb") private JdbcTemplate jdbc;

    static final int CHUNK = 10000;
    /** 진행 상황 : 매장번호 → {run, step, done, total, err, log} */
    static final Map<String, Map<String, Object>> JOBS = new ConcurrentHashMap<>();

    // ------------------------------------------------------------ 날짜 이전 지우기 규칙
    /** {표, 날짜칸 후보 (앞에서부터 있는 것)}  : 그 표에 날짜칸이 있으면 바로 지움 */
    static final String[][] DATE_TBL = {
            {"sale_pay", "sale_date"}, {"sale_d", "sale_date"},
            {"st_in_d", "in_dt"},
            {"st_card", "appr_date,appr_dt"}, {"st_misu_pay", "pay_dt"}, {"st_vendor_pay", "pay_dt"},
            {"st_pass_use", "use_dt,use_date,sale_date,reg_dt"}, {"close_log", "sale_date,close_dt"},
            {"mcart_d", "cart_dt"}, {"mcart_h", "cart_dt"}, {"pos_kko", "reg_dt,send_dt"}};
    /** {자식 표, 부모 표, 잇는 칸, 부모 날짜칸 후보} : 자식에 날짜칸이 없으면 부모 날짜로 */
    static final String[][] DATE_CHILD = {
            {"sale_d", "sale_h", "sale_no", "sale_date"}, {"sale_pay", "sale_h", "sale_no", "sale_date"},
            {"st_in_d", "st_in_h", "in_no", "in_dt"}, {"mstk_scan", "mstk_h", "chk_no", "reg_dt"}};
    /** 부모 표 (자식 뒤에 지움) */
    static final String[][] DATE_PARENT = {{"sale_h", "sale_date"}, {"st_in_h", "in_dt"}, {"mstk_h", "reg_dt"}};
    /** 동기화 표 (sync_row) 에서 지울 거래 자료 : 올린 날짜 (upd_dt) 기준 */
    static final String SYNC_TX = "'tb_sale_h','tb_sale_d','tb_sale_pay','tb_in_h','tb_in_d','tb_point_hist','tb_card_appr','tb_cash_rcpt'," +
            "'tb_pass_use','tb_misu_pay','tb_vendor_pay','tb_day_close','tb_skin_book'";

    // ------------------------------------------------------------ 표 · 칸 알아보기
    Set<String> cols(String tbl) {
        return new HashSet<>(jdbc.queryForList("SELECT LOWER(COLUMN_NAME) FROM information_schema.COLUMNS WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = ?",
                String.class, tbl));
    }

    String firstCol(String tbl, String cands) {
        Set<String> c = cols(tbl);
        for (String k : cands.split(",")) if (c.contains(k.trim())) return k.trim();
        return null;
    }

    /** shop_no 칸이 있는 표 (pos_shop · 본사 공통 hq_ 표 빼고) */
    List<String> shopTables() {
        return jdbc.queryForList("SELECT c.TABLE_NAME FROM information_schema.COLUMNS c JOIN information_schema.TABLES t " +
                "ON t.TABLE_SCHEMA = c.TABLE_SCHEMA AND t.TABLE_NAME = c.TABLE_NAME AND t.TABLE_TYPE = 'BASE TABLE' " +
                "WHERE c.TABLE_SCHEMA = DATABASE() AND c.COLUMN_NAME = 'shop_no' AND c.TABLE_NAME <> 'pos_shop' AND c.TABLE_NAME NOT LIKE 'hq\\_%' " +
                "ORDER BY c.TABLE_NAME", String.class);
    }

    static boolean okTbl(String t) { return t != null && t.matches("[A-Za-z0-9_]{1,64}"); }

    /** 지울 문장 목록 : {이름, 세는 SQL, 지우는 SQL (LIMIT 이 붙음, 한 번에 CHUNK), 인자...} */
    List<Object[]> plan(String shop, String mode, String before) {
        List<Object[]> p = new ArrayList<>();
        if ("ALL".equals(mode)) {
            if (cols("msg_target").contains("job_id") && cols("msg_job").contains("shop_no"))
                p.add(new Object[]{"msg_target (문자 받는 사람)",
                        "SELECT COUNT(*) FROM msg_target WHERE job_id IN (SELECT job_id FROM msg_job WHERE shop_no = ?)",
                        "DELETE FROM msg_target WHERE job_id IN (SELECT job_id FROM (SELECT job_id FROM msg_job WHERE shop_no = ?) x) LIMIT " + CHUNK, shop});
            for (String t : shopTables()) {
                if (!okTbl(t)) continue;
                p.add(new Object[]{t, "SELECT COUNT(*) FROM `" + t + "` WHERE shop_no = ?", "DELETE FROM `" + t + "` WHERE shop_no = ? LIMIT " + CHUNK, shop});
            }
            p.add(new Object[]{"pos_shop (매장번호)", "SELECT COUNT(*) FROM pos_shop WHERE shop_no = ?", "DELETE FROM pos_shop WHERE shop_no = ? LIMIT 1", shop});
            return p;
        }
        // DATE : 문자 내역 (받는 사람 → 보내기)
        if (cols("msg_job").contains("reg_dt") && cols("msg_target").contains("job_id")) {
            p.add(new Object[]{"msg_target (문자 받는 사람)",
                    "SELECT COUNT(*) FROM msg_target WHERE job_id IN (SELECT job_id FROM msg_job WHERE shop_no = ? AND reg_dt < ?)",
                    "DELETE FROM msg_target WHERE job_id IN (SELECT job_id FROM (SELECT job_id FROM msg_job WHERE shop_no = ? AND reg_dt < ?) x) LIMIT " + CHUNK, shop, before});
            p.add(new Object[]{"msg_job (문자 보내기)", "SELECT COUNT(*) FROM msg_job WHERE shop_no = ? AND reg_dt < ?",
                    "DELETE FROM msg_job WHERE shop_no = ? AND reg_dt < ? LIMIT " + CHUNK, shop, before});
        }
        // 자식 표 : 자기 날짜칸이 있으면 그것, 없으면 부모 날짜
        Set<String> doneChild = new HashSet<>();
        for (String[] d : DATE_TBL) {
            Set<String> c = cols(d[0]);
            if (c.isEmpty() || !c.contains("shop_no")) continue;
            String dc = firstCol(d[0], d[1]);
            if (dc == null) continue;
            doneChild.add(d[0]);
            p.add(new Object[]{d[0], "SELECT COUNT(*) FROM `" + d[0] + "` WHERE shop_no = ? AND `" + dc + "` < ?",
                    "DELETE FROM `" + d[0] + "` WHERE shop_no = ? AND `" + dc + "` < ? LIMIT " + CHUNK, shop, before});
        }
        for (String[] d : DATE_CHILD) {
            if (doneChild.contains(d[0])) continue;
            Set<String> c = cols(d[0]), pc = cols(d[1]);
            if (!c.contains("shop_no") || !c.contains(d[2]) || !pc.contains(d[2]) || !pc.contains(d[3])) continue;
            p.add(new Object[]{d[0] + " (" + d[1] + " 날짜로)",
                    "SELECT COUNT(*) FROM `" + d[0] + "` c WHERE c.shop_no = ? AND c.`" + d[2] + "` IN (SELECT p.`" + d[2] + "` FROM `" + d[1] + "` p WHERE p.shop_no = ? AND p.`" + d[3] + "` < ?)",
                    "DELETE FROM `" + d[0] + "` WHERE shop_no = ? AND `" + d[2] + "` IN (SELECT k FROM (SELECT p.`" + d[2] + "` AS k FROM `" + d[1] + "` p WHERE p.shop_no = ? AND p.`" + d[3] + "` < ?) x) LIMIT " + CHUNK,
                    shop, shop, before});
        }
        for (String[] d : DATE_PARENT) {
            Set<String> c = cols(d[0]);
            if (!c.contains("shop_no") || !c.contains(d[1])) continue;
            p.add(new Object[]{d[0], "SELECT COUNT(*) FROM `" + d[0] + "` WHERE shop_no = ? AND `" + d[1] + "` < ?",
                    "DELETE FROM `" + d[0] + "` WHERE shop_no = ? AND `" + d[1] + "` < ? LIMIT " + CHUNK, shop, before});
        }
        if (cols("sync_row").contains("upd_dt"))
            p.add(new Object[]{"sync_row (POS 거래 자료 사본, 올린 날짜 기준)",
                    "SELECT COUNT(*) FROM sync_row WHERE shop_no = ? AND tbl IN (" + SYNC_TX + ") AND upd_dt < ?",
                    "DELETE FROM sync_row WHERE shop_no = ? AND tbl IN (" + SYNC_TX + ") AND upd_dt < ? LIMIT " + CHUNK, shop, before});
        return p;
    }

    static Object[] args(Object[] row) { return Arrays.copyOfRange(row, 3, row.length); }

    // ------------------------------------------------------------ 화면
    @GetMapping("/admin/shop/purge")
    public String page(@RequestParam("shop") String shop, Model model) {
        List<Map<String, Object>> s = jdbc.queryForList("SELECT shop_no, shop_nm, status, DATE_FORMAT(last_send_dt, '%Y-%m-%d %H:%i') AS last_send FROM pos_shop WHERE shop_no = ?", shop);
        model.addAttribute("shop", shop);
        model.addAttribute("s", s.isEmpty() ? null : s.get(0));
        model.addAttribute("today", LocalDate.now(KST).toString());
        model.addAttribute("menu", "shops");
        return "pos/shop_purge";
    }

    /** 지울 건수 (표마다) */
    @GetMapping("/admin/shop/purge/count.json")
    public void count(@RequestParam("shop") String shop, @RequestParam("mode") String mode,
                      @RequestParam(value = "before", defaultValue = "") String before, HttpServletResponse res) throws IOException {
        if (!"ALL".equals(mode) && !before.matches("\\d{4}-\\d{2}-\\d{2}")) { json(res, 200, PosJson.map("ok", 0, "err", "날짜를 고르세요")); return; }
        List<Map<String, Object>> out = new ArrayList<>();
        long tot = 0;
        for (Object[] r : plan(shop, mode, before)) {
            Long n;
            try { n = jdbc.queryForObject((String) r[1], Long.class, args(r)); } catch (RuntimeException e) { n = -1L; }
            if (n != null && n != 0) out.add(PosJson.map("t", r[0], "n", n));
            if (n != null && n > 0) tot += n;
        }
        json(res, 200, PosJson.map("ok", 1, "rows", out, "tot", tot));
    }

    @PostMapping("/admin/shop/purge/run")
    public void run(@RequestParam("shop") String shop, @RequestParam("mode") String mode, @RequestParam(value = "before", defaultValue = "") String before,
                    @RequestParam("confirm") String confirm, HttpServletRequest req, HttpServletResponse res) throws IOException {
        if (!shop.equals(confirm.trim())) { json(res, 200, PosJson.map("ok", 0, "err", "확인용 매장번호가 다릅니다")); return; }
        if (!"ALL".equals(mode) && !"DATE".equals(mode)) { json(res, 200, PosJson.map("ok", 0, "err", "지우는 방법을 고르세요")); return; }
        if ("DATE".equals(mode) && !before.matches("\\d{4}-\\d{2}-\\d{2}")) { json(res, 200, PosJson.map("ok", 0, "err", "날짜를 고르세요")); return; }
        Integer ex = jdbc.queryForObject("SELECT COUNT(*) FROM pos_shop WHERE shop_no = ?", Integer.class, shop);
        if (ex == null || ex == 0) { json(res, 200, PosJson.map("ok", 0, "err", "없는 매장번호입니다")); return; }
        Map<String, Object> cur = JOBS.get(shop);
        if (cur != null && Boolean.TRUE.equals(cur.get("run"))) { json(res, 200, PosJson.map("ok", 0, "err", "이미 지우는 중입니다")); return; }
        Object u = req.getSession(false) == null ? null : req.getSession(false).getAttribute("posAdmin");
        String who = u == null ? "?" : String.valueOf(u), ip = req.getRemoteAddr();
        List<Object[]> plan = plan(shop, mode, before);
        Map<String, Object> st = new ConcurrentHashMap<>();
        st.put("run", true); st.put("done", 0L); st.put("step", ""); st.put("err", ""); st.put("log", Collections.synchronizedList(new ArrayList<String>()));
        JOBS.put(shop, st);
        String what = "ALL".equals(mode) ? "전체 삭제 (매장번호까지)" : before + " 이전 거래 자료 삭제";
        log(who, ip, "매장 자료 삭제 시작 " + shop + " : " + what);
        Thread t = new Thread(() -> {
            long done = 0;
            @SuppressWarnings("unchecked") List<String> lg = (List<String>) st.get("log");
            try {
                for (Object[] r : plan) {
                    st.put("step", String.valueOf(r[0]));
                    long n = 0;
                    while (true) {
                        int k = jdbc.update((String) r[2], args(r));
                        n += k; done += k;
                        st.put("done", done);
                        if (k == 0 || ((String) r[2]).endsWith("LIMIT 1")) break;
                    }
                    if (n > 0) lg.add(r[0] + " : " + String.format("%,d", n) + "줄");
                }
                if ("ALL".equals(mode)) JOBS_GONE.add(shop);
                log(who, ip, "매장 자료 삭제 끝 " + shop + " : " + what + " " + String.format("%,d", done) + "줄");
            } catch (RuntimeException e) {
                st.put("err", e.getMessage() == null ? e.toString() : e.getMessage());
                log(who, ip, "매장 자료 삭제 실패 " + shop + " : " + cut(String.valueOf(st.get("err")), 150));
            } finally {
                st.put("run", false);
                st.put("step", "");
            }
        }, "shop-purge-" + shop);
        t.setDaemon(true);
        t.start();
        json(res, 200, PosJson.map("ok", 1));
    }

    static final Set<String> JOBS_GONE = Collections.synchronizedSet(new HashSet<String>());

    @GetMapping("/admin/shop/purge/status.json")
    public void status(@RequestParam("shop") String shop, HttpServletResponse res) throws IOException {
        Map<String, Object> st = JOBS.get(shop);
        if (st == null) { json(res, 200, PosJson.map("ok", 1, "run", false, "none", 1)); return; }
        json(res, 200, PosJson.map("ok", 1, "run", st.get("run"), "step", st.get("step"), "done", st.get("done"), "err", st.get("err"),
                "log", new ArrayList<>((List<?>) st.get("log")), "gone", JOBS_GONE.contains(shop)));
    }

    void log(String who, String ip, String memo) {
        try {
            jdbc.update("INSERT INTO st_log (user_id, act, memo, ip, log_dt) VALUES (?,?,?,?,NOW())", cut(who, 20), "PURGE", cut(memo, 200), cut(ip, 45));
        } catch (RuntimeException e) {
            System.out.println("[매장 자료 삭제] " + who + " " + memo);
        }
    }
}
