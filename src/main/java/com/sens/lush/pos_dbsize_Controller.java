package com.sens.lush;

import static com.sens.lush.util.PosConf.*;

import com.sens.lush.util.PosJson;
import java.io.IOException;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.*;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;
import org.apache.commons.logging.Log;
import org.apache.commons.logging.LogFactory;
import org.springframework.beans.factory.DisposableBean;
import org.springframework.beans.factory.InitializingBean;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;

/**
 * DB 크기 관리 (/admin/dbsize) : 표 크기 · 매장별 매장 자료 · 30일 증가량 보기,  날마다 크기 기록 + 오래된 자료 자동 정리.
 * <pre>
 *   설정 (sens-pos.properties → C:/sens-pos/server.properties 로 바꿈)
 *     db.job=Y                    날마다 자동 (N 이면 화면 버튼으로만)
 *     db.job.time=03:30           실행 시각 (한국 시각)
 *     db.purge.sync_del_days=90   매장 자료 지움 표시 줄 (sync_row del_yn = 'Y') 보관 일수
 *     db.purge.msg_days=365       문자 받는 사람 내역 (msg_target, 끝난 보내기) 보관 일수
 *     db.purge.log_days=730       통계 사이트 작업 기록 (st_log) 보관 일수
 *     db.purge.mobile_days=90     모바일 장바구니 (mcart) · 끝난 재고조사 (mstk) 보관 일수
 *     db.size.keep_days=400       크기 기록 보관 일수
 *   0 이면 그 항목은 정리하지 않음.  매출 (sale_*) · 살아 있는 매장 자료 · 통계 표 · 사진은 지우지 않음
 *   지울 때는 5000 줄씩 나눠서 (DB 를 오래 붙잡지 않게),  한 번에 최대 20분
 * </pre>
 */
@Controller
public class pos_dbsize_Controller implements InitializingBean, DisposableBean {

    static final Log log = LogFactory.getLog(pos_dbsize_Controller.class);
    static final ZoneId KST = ZoneId.of("Asia/Seoul");

    @Autowired @Qualifier("jdbcSensdb") private JdbcTemplate jdbc;

    private ScheduledExecutorService ex;
    private final AtomicBoolean busy = new AtomicBoolean(false);
    private volatile String state = "";

    // ================================================================== 화면
    @GetMapping("/admin/dbsize")
    public String page() { return "pos/dbsize"; }

    @GetMapping("/admin/dbsize.json")
    public void dataJson(HttpServletResponse res) throws IOException {
        Map<String, Object> out = new LinkedHashMap<>();
        // 지금 표 크기
        List<Map<String, Object>> now = jdbc.queryForList("SELECT table_name AS tbl, table_rows AS rows_cnt, " +
                "ROUND(data_length / 1048576, 1) AS data_mb, ROUND(index_length / 1048576, 1) AS index_mb, ROUND(data_free / 1048576, 1) AS free_mb " +
                "FROM information_schema.tables WHERE table_schema = DATABASE() AND table_type = 'BASE TABLE' ORDER BY data_length + index_length DESC");
        // 30일 전 (없으면 가장 오래된 기록) 과 비교
        Map<String, Map<String, Object>> old = new HashMap<>();
        String base = null;
        try {
            base = jdbc.queryForObject("SELECT DATE_FORMAT(IFNULL(MAX(snap_dt), (SELECT MIN(snap_dt) FROM db_size_log)), '%Y-%m-%d') FROM db_size_log " +
                    "WHERE snap_dt <= CURDATE() - INTERVAL 30 DAY", String.class);
            if (base != null)
                for (Map<String, Object> r : jdbc.queryForList("SELECT tbl, rows_cnt, data_mb + index_mb AS mb FROM db_size_log WHERE snap_dt = ?", base))
                    old.put(String.valueOf(r.get("tbl")), r);
        } catch (RuntimeException e) {
            out.put("err", "add_dbsize.sql 을 먼저 실행하세요 (" + e.getMessage() + ")");
        }
        double tot = 0, totOld = 0;
        for (Map<String, Object> r : now) {
            double mb = num(r.get("data_mb")) + num(r.get("index_mb"));
            r.put("mb", Math.round(mb * 10) / 10.0);
            tot += mb;
            Map<String, Object> o = old.get(String.valueOf(r.get("tbl")));
            if (o != null) {
                r.put("grow_mb", Math.round((mb - num(o.get("mb"))) * 10) / 10.0);
                r.put("grow_rows", (long) num(r.get("rows_cnt")) - (long) num(o.get("rows_cnt")));
                totOld += num(o.get("mb"));
            }
        }
        out.put("tables", now);
        out.put("total_mb", Math.round(tot * 10) / 10.0);
        out.put("base_dt", base == null ? "" : base);
        out.put("grow_mb", base == null ? null : Math.round((tot - totOld) * 10) / 10.0);
        // 매장별 매장 자료 (마지막 기록)
        try {
            out.put("shops", jdbc.queryForList("SELECT s.shop_no, IFNULL(p.shop_nm, '') AS shop_nm, SUM(s.rows_cnt) AS rows_cnt, SUM(s.del_cnt) AS del_cnt, " +
                    "DATE_FORMAT(s.snap_dt, '%Y-%m-%d') AS snap_dt FROM db_size_shop s LEFT JOIN pos_shop p ON p.shop_no = s.shop_no " +
                    "WHERE s.snap_dt = (SELECT MAX(snap_dt) FROM db_size_shop) GROUP BY s.shop_no, p.shop_nm, s.snap_dt ORDER BY SUM(s.rows_cnt) + SUM(s.del_cnt) DESC LIMIT 100"));
            out.put("shop_tbls", jdbc.queryForList("SELECT shop_no, tbl, rows_cnt, del_cnt FROM db_size_shop WHERE snap_dt = (SELECT MAX(snap_dt) FROM db_size_shop) " +
                    "ORDER BY rows_cnt + del_cnt DESC LIMIT 50"));
            // 날마다 전체 크기 (그래프)
            out.put("days", jdbc.queryForList("SELECT DATE_FORMAT(snap_dt, '%m-%d') AS d, ROUND(SUM(data_mb + index_mb)) AS mb FROM db_size_log " +
                    "WHERE snap_dt >= CURDATE() - INTERVAL 60 DAY GROUP BY snap_dt ORDER BY snap_dt"));
            out.put("logs", jdbc.queryForList("SELECT DATE_FORMAT(run_dt, '%Y-%m-%d %H:%i') AS run_dt, kind, cnt, ms, memo FROM db_purge_log ORDER BY run_id DESC LIMIT 60"));
        } catch (RuntimeException ignored) { }
        out.put("conf", PosJson.map("job", get("db.job", "Y"), "time", get("db.job.time", "03:30"),
                "sync_del_days", days("db.purge.sync_del_days", 90), "msg_days", days("db.purge.msg_days", 365),
                "log_days", days("db.purge.log_days", 730), "mobile_days", days("db.purge.mobile_days", 90)));
        out.put("busy", busy.get() ? 1 : 0);
        out.put("state", state);
        json(res, 200, out);
    }

    /** 화면 버튼 : what = size (크기 기록) / purge (정리) / optimize (sync_row 공간 회수).  뒤에서 돌리고 바로 돌아옴 */
    @PostMapping("/admin/dbsize/run")
    public void run(@RequestParam("what") String what, HttpServletRequest req, HttpServletResponse res) throws IOException {
        if (!Arrays.asList("size", "purge", "optimize").contains(what)) { json(res, 200, PosJson.map("ok", 0, "err", "알 수 없는 작업")); return; }
        if (!busy.compareAndSet(false, true)) { json(res, 200, PosJson.map("ok", 0, "err", "다른 작업이 돌고 있습니다 : " + state)); return; }
        String who = String.valueOf(req.getSession().getAttribute("posAdmin"));
        ex.execute(() -> {
            try {
                if ("size".equals(what)) snapshot("화면 " + who);
                else if ("purge".equals(what)) purge("화면 " + who);
                else optimize("화면 " + who);
            } finally {
                state = "";
                busy.set(false);
            }
        });
        json(res, 200, PosJson.map("ok", 1));
    }

    // ================================================================== 날마다
    @Override
    public void afterPropertiesSet() {
        ex = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "sens-db-job");
            t.setDaemon(true);
            return t;
        });
        LocalTime at;
        try { at = LocalTime.parse(get("db.job.time", "03:30")); } catch (RuntimeException e) { at = LocalTime.of(3, 30); }
        LocalDateTime now = LocalDateTime.now(KST), next = now.toLocalDate().atTime(at);
        if (!next.isAfter(now)) next = next.plusDays(1);
        ex.scheduleAtFixedRate(this::daily, Duration.between(now, next).getSeconds(), TimeUnit.DAYS.toSeconds(1), TimeUnit.SECONDS);
    }

    @Override
    public void destroy() {
        if (ex != null) ex.shutdownNow();
    }

    void daily() {
        if (!"Y".equalsIgnoreCase(get("db.job", "Y"))) return;
        if (!busy.compareAndSet(false, true)) return;
        try {
            purge("자동");
            snapshot("자동");    // 정리한 뒤 크기
        } catch (RuntimeException e) {
            log.warn("DB 자동 정리 오류 : " + e.getMessage(), e);
        } finally {
            state = "";
            busy.set(false);
        }
    }

    // ================================================================== 크기 기록
    void snapshot(String by) {
        long t0 = System.currentTimeMillis();
        try {
            state = "표 크기 기록 중";
            int n = jdbc.update("INSERT INTO db_size_log (snap_dt, tbl, rows_cnt, data_mb, index_mb) " +
                    "SELECT CURDATE(), table_name, IFNULL(table_rows, 0), ROUND(data_length / 1048576, 1), ROUND(index_length / 1048576, 1) " +
                    "FROM information_schema.tables WHERE table_schema = DATABASE() AND table_type = 'BASE TABLE' " +
                    "ON DUPLICATE KEY UPDATE rows_cnt = VALUES(rows_cnt), data_mb = VALUES(data_mb), index_mb = VALUES(index_mb)");
            state = "매장별 매장 자료 세는 중";
            jdbc.update("DELETE FROM db_size_shop WHERE snap_dt = CURDATE()");
            jdbc.update("INSERT INTO db_size_shop (snap_dt, shop_no, tbl, rows_cnt, del_cnt) " +
                    "SELECT CURDATE(), shop_no, tbl, SUM(del_yn = 'N'), SUM(del_yn = 'Y') FROM sync_row GROUP BY shop_no, tbl");
            int keep = days("db.size.keep_days", 400);
            if (keep > 0) {
                jdbc.update("DELETE FROM db_size_log WHERE snap_dt < CURDATE() - INTERVAL ? DAY", keep);
                jdbc.update("DELETE FROM db_size_shop WHERE snap_dt < CURDATE() - INTERVAL ? DAY", keep);
            }
            plog("SIZE", n, t0, by + " · 표 " + n + "개");
        } catch (RuntimeException e) {
            plog("SIZE", -1, t0, by + " · 오류 " + cut(e.getMessage()));
            log.warn("DB 크기 기록 오류 : " + e.getMessage());
        }
    }

    // ================================================================== 정리
    void purge(String by) {
        long end = System.currentTimeMillis() + 20 * 60000L;   // 한 번에 최대 20분
        int d;
        // 1) 매장 자료 지움 표시 줄 (이미 매장에서 지운 줄의 흔적)
        if ((d = days("db.purge.sync_del_days", 90)) > 0)
            chunk("SYNC_DEL", "DELETE FROM sync_row WHERE del_yn = 'Y' AND upd_dt < NOW() - INTERVAL " + d + " DAY LIMIT 5000", end, by + " · " + d + "일 지난 지움 표시 줄");
        // 2) 문자 받는 사람 내역 (끝났거나 취소한 보내기만, 보내기 합계는 msg_job 에 남음)
        if ((d = days("db.purge.msg_days", 365)) > 0) {
            long t0 = System.currentTimeMillis(), n = 0;
            try {
                state = "문자 받는 사람 내역 정리 중";
                List<Long> ids = jdbc.queryForList("SELECT job_id FROM msg_job WHERE status IN ('D', 'X') AND IFNULL(done_dt, send_at) < NOW() - INTERVAL ? DAY " +
                        "AND EXISTS (SELECT 1 FROM msg_target t WHERE t.job_id = msg_job.job_id) ORDER BY job_id LIMIT 5000", Long.class, d);
                for (Long id : ids) {
                    if (System.currentTimeMillis() > end) break;
                    n += jdbc.update("DELETE FROM msg_target WHERE job_id = ?", id);
                }
                if (n > 0 || !ids.isEmpty()) plog("MSG", n, t0, by + " · " + d + "일 지난 보내기 " + ids.size() + "건의 받는 사람");
            } catch (RuntimeException e) {
                plog("MSG", -1, t0, by + " · 오류 " + cut(e.getMessage()));
            }
        }
        // 3) 통계 사이트 작업 기록
        if ((d = days("db.purge.log_days", 730)) > 0)
            chunk("LOG", "DELETE FROM st_log WHERE log_dt < NOW() - INTERVAL " + d + " DAY LIMIT 5000", end, by + " · " + d + "일 지난 작업 기록");
        // 4) 모바일 장바구니 · 끝난 재고조사
        if ((d = days("db.purge.mobile_days", 90)) > 0) {
            long t0 = System.currentTimeMillis();
            try {
                state = "모바일 자료 정리 중";
                int a = jdbc.update("DELETE d FROM mcart_d d JOIN mcart_h h ON h.shop_no = d.shop_no AND h.cart_dt = d.cart_dt AND h.cart_seq = d.cart_seq " +
                        "WHERE h.reg_dt < NOW() - INTERVAL ? DAY", d);
                int b = jdbc.update("DELETE FROM mcart_h WHERE reg_dt < NOW() - INTERVAL ? DAY", d);
                if (a + b > 0) plog("MCART", a + b, t0, by + " · " + d + "일 지난 장바구니 " + b + "개");
                t0 = System.currentTimeMillis();
                int c = jdbc.update("DELETE s FROM mstk_scan s JOIN mstk_h h ON h.shop_no = s.shop_no AND h.chk_no = s.chk_no " +
                        "WHERE h.status IN ('C', 'X') AND IFNULL(h.upd_dt, h.reg_dt) < NOW() - INTERVAL ? DAY", d);
                int e2 = jdbc.update("DELETE FROM mstk_h WHERE status IN ('C', 'X') AND IFNULL(upd_dt, reg_dt) < NOW() - INTERVAL ? DAY", d);
                if (c + e2 > 0) plog("MSTK", c + e2, t0, by + " · " + d + "일 지난 끝난 재고조사 " + e2 + "개");
            } catch (RuntimeException e) {
                plog("MCART", -1, t0, by + " · 오류 " + cut(e.getMessage()));
            }
        }
    }

    /** 5000 줄씩 지움 (0 줄이 될 때까지, 끝 시각까지) */
    void chunk(String kind, String sql, long end, String memo) {
        long t0 = System.currentTimeMillis(), n = 0;
        try {
            state = memo + " 정리 중";
            int k;
            do {
                k = jdbc.update(sql);
                n += k;
                state = memo + " 정리 중 (" + n + "줄)";
                if (k > 0) Thread.sleep(200);   // 다른 작업에 틈
            } while (k >= 5000 && System.currentTimeMillis() < end);
            if (n > 0) plog(kind, n, t0, memo + (k >= 5000 ? " (시간이 다 되어 다음에 이어서)" : ""));
        } catch (InterruptedException ie) {
            Thread.currentThread().interrupt();
        } catch (RuntimeException e) {
            plog(kind, -1, t0, memo + " · 오류 " + cut(e.getMessage()));
        }
    }

    // ================================================================== 공간 회수
    void optimize(String by) {
        long t0 = System.currentTimeMillis();
        try {
            state = "sync_row 공간 회수 중 (OPTIMIZE, 표가 크면 오래 걸림)";
            jdbc.queryForList("OPTIMIZE TABLE sync_row");
            plog("OPTIMIZE", 0, t0, by + " · sync_row");
        } catch (RuntimeException e) {
            plog("OPTIMIZE", -1, t0, by + " · 오류 " + cut(e.getMessage()));
        }
    }

    // ================================================================== 도움
    void plog(String kind, long cnt, long t0, String memo) {
        try {
            jdbc.update("INSERT INTO db_purge_log (kind, cnt, ms, memo) VALUES (?,?,?,?)", kind, cnt, System.currentTimeMillis() - t0, cut(memo));
        } catch (RuntimeException e) {
            log.warn("db_purge_log 기록 실패 (add_dbsize.sql 실행 필요) : " + e.getMessage());
        }
    }

    static int days(String k, int def) {
        try { return Integer.parseInt(get(k, String.valueOf(def))); } catch (RuntimeException e) { return def; }
    }

    static double num(Object o) {
        if (o == null) return 0;
        try { return Double.parseDouble(String.valueOf(o)); } catch (RuntimeException e) { return 0; }
    }

    static String cut(String s) {
        if (s == null) return "";
        return s.length() > 190 ? s.substring(0, 190) : s;
    }
}
