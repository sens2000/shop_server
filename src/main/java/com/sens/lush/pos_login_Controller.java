package com.sens.lush;

import com.sens.lush.util.PosConf;
import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpSession;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;

/** 관리 화면 로그인 : 설정 파일 admin.id / admin.pw_sha256 */
@Controller
public class pos_login_Controller {

    @GetMapping("/admin/login")
    public String loginForm() { return "pos/login"; }

    @PostMapping("/admin/login")
    public String login(@RequestParam(value = "id", defaultValue = "") String id,
                        @RequestParam(value = "pw", defaultValue = "") String pw,
                        HttpServletRequest req, Model model) {
        if (id.equals(PosConf.get("admin.id", "admin")) && PosConf.sha256(pw).equalsIgnoreCase(PosConf.get("admin.pw_sha256", "-"))) {
            HttpSession old = req.getSession(false);
            if (old != null) old.invalidate();
            HttpSession s = req.getSession(true);
            s.setAttribute("posAdmin", id);
            s.setAttribute("posCsrf", PosConf.newKey());
            s.setMaxInactiveInterval(4 * 3600);
            return "redirect:/admin/";
        }
        try { Thread.sleep(800); } catch (InterruptedException ignored) { Thread.currentThread().interrupt(); }
        model.addAttribute("err", "아이디 또는 비밀번호가 맞지 않습니다.");
        model.addAttribute("id", id);
        return "pos/login";
    }

    @GetMapping("/admin/logout")
    public String logout(HttpServletRequest req) {
        HttpSession s = req.getSession(false);
        if (s != null) s.invalidate();
        return "redirect:/admin/login";
    }
}
