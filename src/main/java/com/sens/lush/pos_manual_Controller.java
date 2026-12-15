package com.sens.lush;

import javax.servlet.http.HttpServletRequest;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;

/**
 * 사용설명서 (그림을 누르면 다음 그림)  2026-12-14
 *   /manual          → /manual/pos 로
 *   /manual/{이름}    → WEB-INF/pos/manual/manual.jsp
 *        내용 : /resources/manual/{이름}/manual.json,  그림 : /resources/manual/{이름}/img/
 *   /manual/{이름}?edit=1 → 누르는 곳 잡기 (그림 위를 끌어서 네모 → JSON 복사)
 *   로그인 없이 열림 (거래처에 링크로 보내기).  막으려면 page() 처럼 로그인 확인을 넣으세요.
 */
@Controller
public class pos_manual_Controller {

    @GetMapping("/manual")
    public String home() { return "redirect:/manual/pos"; }

    @GetMapping("/manual/{name}")
    public String manual(@PathVariable("name") String name, HttpServletRequest req, Model m) {
        if (!name.matches("[a-z0-9_]{1,30}")) return "redirect:/manual/pos";   // 폴더 이름만 (../ 등 막음)
        m.addAttribute("name", name);
        m.addAttribute("edit", "1".equals(req.getParameter("edit")));
        return "pos/manual/manual";
    }
}
