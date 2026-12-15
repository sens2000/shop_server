package com.sens.lush;

import static com.sens.lush.util.PosConf.*;

import com.sens.lush.util.PosJson;
import com.sens.lush.util.PosUpdate;
import java.io.IOException;
import java.util.*;
import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowCallbackHandler;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

/** 배포 내역 (2026-12-14) : 저장 · 배포 · 되돌리기 할 때마다 app_ver_hist 에 한 줄 (버전, 변경 내용, 파일, 아이디, 시각) */
/** 프로그램 버전 : POS 버전보다 높게 적으면 POS 로그인 때 '새 버전' 안내 → [업데이트] 로 아래 파일을 받아 바꿈.
 *  업데이트 파일 : 올리기 (stage) → [배포] (live, 전 것은 prev) → POS 가 /api/update · /api/update_file 로 받음 */
@Controller
public class pos_config_Controller {

    /** 본사 DB (MySQL sens_pos) */
    @Autowired @Qualifier("jdbcSensdb") private JdbcTemplate jdbc;

    private volatile boolean histOk = false;

    /** app_ver_hist 표 (없으면 만듦) */
    boolean histTable() {
        if (histOk) return true;
        try {
            jdbc.execute("CREATE TABLE IF NOT EXISTS app_ver_hist (hist_id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY, act VARCHAR(10) NOT NULL COMMENT 'PUBLISH 배포 / SAVE 저장 / ROLLBACK 되돌리기', " +
                    "app_ver VARCHAR(30) NULL, app_memo VARCHAR(1000) NULL, files VARCHAR(2000) NULL, user_id VARCHAR(30) NULL, reg_dt DATETIME NOT NULL, KEY ix_app_ver_hist_dt (reg_dt)) COMMENT 'POS 프로그램 배포 내역'");
            histOk = true;
        } catch (RuntimeException e) {
            System.out.println("app_ver_hist 표를 만들지 못함 : " + e.getMessage());
        }
        return histOk;
    }

    /** 내역 한 줄 (실패해도 본 작업은 그대로) */
    void hist(String act, String ver, String memo, List<Map<String, Object>> files, HttpServletRequest req) {
        if (!histTable()) return;
        try {
            StringBuilder f = new StringBuilder();
            if (files != null) for (Map<String, Object> m : files) {
                if (f.length() > 0) f.append(", ");
                f.append(nz(String.valueOf(m.get("name"))));
                Object sz = m.get("size");
                if (sz instanceof Number) f.append(" (").append(Math.max(1, ((Number) sz).longValue() / 1024)).append("KB)");
            }
            Object u = req.getSession(false) == null ? null : req.getSession(false).getAttribute("posAdmin");
            String fs = f.toString();
            jdbc.update("INSERT INTO app_ver_hist (act, app_ver, app_memo, files, user_id, reg_dt) VALUES (?,?,?,?,?,NOW())", act,
                    cut(nz(ver), 30), cut(nz(memo), 1000), fs.isEmpty() ? null : cut(fs, 2000), u == null ? null : cut(String.valueOf(u), 30));
        } catch (RuntimeException e) {
            System.out.println("배포 내역 기록 실패 : " + e.getMessage());
        }
    }

    @GetMapping("/admin/config")
    public String config(Model model) {
        Map<String, String> v = new HashMap<>();
        jdbc.query("SELECT k, v FROM hq_config", (RowCallbackHandler) rs -> { v.put(rs.getString(1), nz(rs.getString(2))); });
        model.addAttribute("v", v);
        List<Map<String, Object>> shops = jdbc.queryForList("SELECT shop_no, shop_nm, status, app_ver, last_lic_dt FROM pos_shop ORDER BY shop_no");
        // 최신과 비교 (POS 와 같이 글자 순서) : ok 최신 · low 낮음 (업데이트 필요) · none 확인 안 됨
        String cur = nz(v.get("app_ver")).trim();
        int nOk = 0, nLow = 0, nNone = 0;
        for (Map<String, Object> s : shops) {
            String sv = s.get("app_ver") == null ? "" : String.valueOf(s.get("app_ver")).trim();
            String st = sv.isEmpty() ? "none" : cur.isEmpty() || sv.compareTo(cur) >= 0 ? "ok" : "low";
            s.put("vst", st);
            if ("ok".equals(st)) nOk++; else if ("low".equals(st)) nLow++; else nNone++;
        }
        model.addAttribute("shops", shops);
        model.addAttribute("nOk", nOk); model.addAttribute("nLow", nLow); model.addAttribute("nNone", nNone);
        model.addAttribute("hist", histTable() ? jdbc.queryForList("SELECT hist_id, act, app_ver, app_memo, files, user_id, DATE_FORMAT(reg_dt, '%Y-%m-%d %H:%i') AS dt " +
                "FROM app_ver_hist ORDER BY hist_id DESC LIMIT 100") : Collections.emptyList());
        model.addAttribute("updDir", PosUpdate.base().getAbsolutePath());
        return "pos/config";
    }

    @PostMapping("/admin/config")
    public String configSave(@RequestParam Map<String, String> p, HttpServletRequest req, RedirectAttributes ra) {
        Map<String, String> old = new HashMap<>();
        jdbc.query("SELECT k, v FROM hq_config WHERE k IN ('app_ver', 'app_url', 'app_memo')", (RowCallbackHandler) rs -> { old.put(rs.getString(1), nz(rs.getString(2))); });
        List<Object[]> a = new ArrayList<>();
        for (String k : new String[]{"app_ver", "app_url", "app_memo"}) a.add(new Object[]{k, nz(p.get(k)).trim()});
        jdbc.batchUpdate("INSERT INTO hq_config (k, v) VALUES (?, ?) ON DUPLICATE KEY UPDATE v = VALUES(v)", a);
        String nv = nz(p.get("app_ver")).trim(), nm = nz(p.get("app_memo")).trim();
        if (!nv.equals(nz(old.get("app_ver")).trim()) || !nm.equals(nz(old.get("app_memo")).trim()) || !nz(p.get("app_url")).trim().equals(nz(old.get("app_url")).trim()))
            hist("SAVE", nv, nm, null, req);   // 바뀐 게 있을 때만
        ra.addFlashAttribute("msg", "저장했습니다.");
        return "redirect:/admin/config";
    }

    // ------------------------------------------------------------ 업데이트 파일
    @GetMapping("/admin/config/files.json")
    public void files(HttpServletResponse res) throws IOException {
        json(res, 200, PosJson.map("ok", 1, "stage", PosUpdate.list("stage"), "live", PosUpdate.list("live"), "prev", PosUpdate.list("prev"),
                "dir", PosUpdate.base().getAbsolutePath()));
    }

    /** 파일 하나 올리기 : 본문 = 파일 내용 그대로 (화면 JS 가 파일마다 보냄),  ?name=&csrf= */
    @PostMapping("/admin/config/upload")
    public void upload(@RequestParam("name") String name, HttpServletRequest req, HttpServletResponse res) throws IOException {
        try {
            long n = PosUpdate.save(name, req.getInputStream());
            json(res, 200, PosJson.map("ok", 1, "size", n));
        } catch (IOException e) {
            json(res, 200, PosJson.map("ok", 0, "err", e.getMessage()));
        }
    }

    @PostMapping("/admin/config/stage_del")
    public void stageDel(@RequestParam("name") String name, HttpServletResponse res) throws IOException {
        json(res, 200, PosJson.map("ok", PosUpdate.remove("stage", name) ? 1 : 0, "err", "지우지 못했습니다"));
    }

    /** 배포 : 올린 파일을 POS 가 받을 파일로 + 버전 · 변경 내용 저장 */
    @PostMapping("/admin/config/publish")
    public void publish(@RequestParam Map<String, String> p, HttpServletRequest req, HttpServletResponse res) throws IOException {
        String ver = nz(p.get("app_ver")).trim();
        if (ver.isEmpty()) { json(res, 200, PosJson.map("ok", 0, "err", "새 버전을 넣으세요")); return; }
        try {
            if (!PosUpdate.publish()) { json(res, 200, PosJson.map("ok", 0, "err", "올린 파일이 없습니다")); return; }
        } catch (IOException e) {
            json(res, 200, PosJson.map("ok", 0, "err", e.getMessage()));
            return;
        }
        jdbc.batchUpdate("INSERT INTO hq_config (k, v) VALUES (?, ?) ON DUPLICATE KEY UPDATE v = VALUES(v)",
                Arrays.asList(new Object[]{"app_ver", ver}, new Object[]{"app_memo", nz(p.get("app_memo")).trim()}));
        hist("PUBLISH", ver, nz(p.get("app_memo")).trim(), PosUpdate.list("live"), req);
        json(res, 200, PosJson.map("ok", 1));
    }

    /** 되돌리기 : 바로 전 배포 파일로 (버전은 화면에서 직접 맞춤) */
    @PostMapping("/admin/config/rollback")
    public void rollback(HttpServletRequest req, HttpServletResponse res) throws IOException {
        try {
            boolean ok = PosUpdate.rollback();
            if (ok) {
                List<String> v = jdbc.queryForList("SELECT v FROM hq_config WHERE k = 'app_ver'", String.class);
                hist("ROLLBACK", v.isEmpty() ? "" : v.get(0), "전 배포 파일로 되돌림 (버전 칸은 그대로)", PosUpdate.list("live"), req);
            }
            json(res, 200, PosJson.map("ok", ok ? 1 : 0, "err", "전 배포 파일이 없습니다"));
        } catch (IOException e) {
            json(res, 200, PosJson.map("ok", 0, "err", e.getMessage()));
        }
    }
}
