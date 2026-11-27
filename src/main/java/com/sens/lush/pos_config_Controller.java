package com.sens.lush;

import static com.sens.lush.util.PosConf.*;

import java.util.*;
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

/** 프로그램 버전 : POS 버전보다 높게 적으면 POS 로그인 때 '새 버전' 안내 */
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
        return "pos/config";
    }

    @PostMapping("/admin/config")
    public String configSave(@RequestParam Map<String, String> p, RedirectAttributes ra) {
        List<Object[]> a = new ArrayList<>();
        for (String k : new String[]{"app_ver", "app_url"}) a.add(new Object[]{k, nz(p.get(k)).trim()});
        jdbc.batchUpdate("INSERT INTO hq_config (k, v) VALUES (?, ?) ON DUPLICATE KEY UPDATE v = VALUES(v)", a);
        ra.addFlashAttribute("msg", "저장했습니다.");
        return "redirect:/admin/config";
    }
}
