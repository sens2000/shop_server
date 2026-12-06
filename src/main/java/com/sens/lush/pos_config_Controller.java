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

/** 프로그램 버전 : POS 버전보다 높게 적으면 POS 로그인 때 '새 버전' 안내 → [업데이트] 로 아래 파일을 받아 바꿈.
 *  업데이트 파일 : 올리기 (stage) → [배포] (live, 전 것은 prev) → POS 가 /api/update · /api/update_file 로 받음 */
@Controller
public class pos_config_Controller {

    /** 본사 DB (MySQL sens_pos) */
    @Autowired @Qualifier("jdbcSensdb") private JdbcTemplate jdbc;

    @GetMapping("/admin/config")
    public String config(Model model) {
        Map<String, String> v = new HashMap<>();
        jdbc.query("SELECT k, v FROM hq_config", (RowCallbackHandler) rs -> { v.put(rs.getString(1), nz(rs.getString(2))); });
        model.addAttribute("v", v);
        model.addAttribute("shops", jdbc.queryForList("SELECT shop_no, shop_nm, app_ver, last_lic_dt FROM pos_shop ORDER BY shop_no"));
        model.addAttribute("updDir", PosUpdate.base().getAbsolutePath());
        return "pos/config";
    }

    @PostMapping("/admin/config")
    public String configSave(@RequestParam Map<String, String> p, RedirectAttributes ra) {
        List<Object[]> a = new ArrayList<>();
        for (String k : new String[]{"app_ver", "app_url", "app_memo"}) a.add(new Object[]{k, nz(p.get(k)).trim()});
        jdbc.batchUpdate("INSERT INTO hq_config (k, v) VALUES (?, ?) ON DUPLICATE KEY UPDATE v = VALUES(v)", a);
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
    public void publish(@RequestParam Map<String, String> p, HttpServletResponse res) throws IOException {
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
        json(res, 200, PosJson.map("ok", 1));
    }

    /** 되돌리기 : 바로 전 배포 파일로 (버전은 화면에서 직접 맞춤) */
    @PostMapping("/admin/config/rollback")
    public void rollback(HttpServletResponse res) throws IOException {
        try {
            json(res, 200, PosJson.map("ok", PosUpdate.rollback() ? 1 : 0, "err", "전 배포 파일이 없습니다"));
        } catch (IOException e) {
            json(res, 200, PosJson.map("ok", 0, "err", e.getMessage()));
        }
    }
}
