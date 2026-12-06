package com.sens.lush;

import static com.sens.lush.util.PosConf.*;

import com.sens.lush.util.PosJson;
import com.sens.lush.util.SqlLogDataSource;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import javax.servlet.http.HttpServletResponse;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;

/**
 * SQL 로그 보기 (/admin/sqllog) : 서버가 실행한 SQL (SqlLogDataSource) 최근 2000줄을 화면에서.
 *   글자 찾기 · DB 고르기 · 느린 것만 · 3초마다 새로 고침.  파일 (톰캣 logs/sql_YYYYMMDD.log) · 콘솔 ([SQL] …) 에도 같은 줄
 */
@Controller
public class pos_sqllog_Controller {

    @GetMapping("/admin/sqllog")
    public String page() { return "pos/sqllog"; }

    /** {"rows":[{"t","db","ms","res","th","sql"}], "on":1} 최신이 위 */
    @GetMapping("/admin/sqllog.json")
    public void list(@RequestParam(value = "q", defaultValue = "") String q, @RequestParam(value = "db", defaultValue = "") String db,
                     @RequestParam(value = "ms", defaultValue = "0") long ms, @RequestParam(value = "max", defaultValue = "500") int max,
                     HttpServletResponse res) throws IOException {
        String qq = q.trim().toLowerCase();
        List<Object> out = new ArrayList<>();
        for (String line : SqlLogDataSource.recent(2000)) {
            String[] p = line.split(" \\| ", 6);
            if (p.length < 6) continue;
            if (!db.isEmpty() && !db.equals(p[1])) continue;
            long m = 0;
            try { m = Long.parseLong(p[2].replace("ms", "").trim()); } catch (NumberFormatException ignored) { }
            if (m < ms) continue;
            if (!qq.isEmpty() && !line.toLowerCase().contains(qq)) continue;
            out.add(PosJson.map("t", p[0], "db", p[1], "ms", m, "res", p[3], "th", p[4], "sql", p[5]));
            if (out.size() >= Math.min(Math.max(max, 50), 2000)) break;
        }
        json(res, 200, PosJson.map("rows", out, "on", "N".equalsIgnoreCase(get("sql.log", "Y")) ? 0 : 1,
                "select", get("sql.log.select", "Y"), "slow", get("sql.log.slow_ms", "0"),
                "file", SqlLogDataSource.logFile(), "err", SqlLogDataSource.logError()));
    }
}
