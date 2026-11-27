package com.sens.lush;

import static com.sens.lush.util.PosConf.*;

import java.io.IOException;
import java.sql.Date;
import java.util.*;
import javax.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

/** 공지사항 : 매장 전송 프로그램이 30분마다 받아 가고, POS 로그인 때 '띄움' 공지를 보여 줌 */
@Controller
public class pos_notice_Controller {

    /** 본사 DB (MySQL sens_pos) */
    @Autowired @Qualifier("jdbcSensdb") private JdbcTemplate jdbc;

    @GetMapping("/admin/notices")
    public String notices() { return "pos/notices"; }

    @GetMapping("/admin/notices.json")
    public void noticesJson(HttpServletResponse res) throws IOException {
        json(res, 200, jdbc.queryForList(
                "SELECT notice_id, title, shop_no, start_dt, end_dt, popup_yn, reg_dt, del_yn FROM hq_notice ORDER BY notice_id DESC LIMIT 500"));
    }

    @GetMapping("/admin/notice")
    public String noticeForm(@RequestParam(value = "id", defaultValue = "") String id, Model model, HttpServletResponse res) throws IOException {
        Map<String, Object> v = new HashMap<>();
        v.put("popup_yn", "Y");
        if (!id.isEmpty()) {
            List<Map<String, Object>> l = jdbc.queryForList(
                    "SELECT notice_id, title, body, shop_no, start_dt, end_dt, popup_yn, del_yn FROM hq_notice WHERE notice_id = ?", num(id, 0));
            if (l.isEmpty()) { res.sendError(404); return null; }
            v = l.get(0);
        }
        model.addAttribute("v", v);
        model.addAttribute("id", id);
        return "pos/notice";
    }

    @PostMapping("/admin/notice")
    public String noticeSave(@RequestParam Map<String, String> p, RedirectAttributes ra) {
        String id = nz(p.get("id")), shop = nz(p.get("shop_no")).trim();
        String sd = nz(p.get("start_dt")), ed = nz(p.get("end_dt"));
        Object[] a = {nz(p.get("title")).trim(), nz(p.get("body")), shop.isEmpty() ? null : shop,
                sd.isEmpty() ? null : Date.valueOf(sd), ed.isEmpty() ? null : Date.valueOf(ed),
                "Y".equals(p.get("popup_yn")) ? "Y" : "N", "Y".equals(p.get("del_yn")) ? "Y" : "N"};
        if (id.isEmpty()) {
            jdbc.update("INSERT INTO hq_notice (title, body, shop_no, start_dt, end_dt, popup_yn, del_yn) VALUES (?,?,?,?,?,?,?)", a);
        } else {
            Object[] a2 = Arrays.copyOf(a, a.length + 1);
            a2[a.length] = num(id, 0);
            jdbc.update("UPDATE hq_notice SET title=?, body=?, shop_no=?, start_dt=?, end_dt=?, popup_yn=?, del_yn=? WHERE notice_id=?", a2);
        }
        ra.addFlashAttribute("msg", "저장했습니다.");
        return "redirect:/admin/notices";
    }
}
