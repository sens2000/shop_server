package com.sens.lush;

import static com.sens.lush.util.PosConf.*;

import com.sens.lush.util.PosAi;
import com.sens.lush.util.PosRebuy;
import java.util.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

/**
 * 본사 환경설정 (2026-12-13)
 *   AI 기능 (매출 브리핑 · 이상 감지 · 문구 만들기 · 아침 브리핑 알림톡) 을 쓸 매장 고르기 : pos_shop.ai_yn
 *   재구매 시기 알림을 쓸 매장 · 방식 (A 자동 발송 / C 목록 확인 후 발송) : pos_shop.rebuy_yn, rebuy_mode
 *   서버 설정 (server.properties) 은 보여 주기만 (키 값은 안 보임)
 */
@Controller
public class pos_setting_Controller {

    /** 본사 DB (MySQL sens_pos) */
    @Autowired @Qualifier("jdbcSensdb") private JdbcTemplate jdbc;

    @GetMapping("/admin/setting")
    public String setting(Model model) {
        PosAi.aiCol(jdbc);
        List<Map<String, Object>> shops;
        try {
            shops = jdbc.queryForList("SELECT shop_no, shop_nm, status, ai_yn FROM pos_shop ORDER BY shop_no");
        } catch (RuntimeException e) {
            shops = jdbc.queryForList("SELECT shop_no, shop_nm, status, 'N' AS ai_yn FROM pos_shop ORDER BY shop_no");
            model.addAttribute("err", "pos_shop.ai_yn 칸을 만들지 못했습니다. DB 권한을 확인하세요 : ALTER TABLE pos_shop ADD COLUMN ai_yn CHAR(1) NOT NULL DEFAULT 'N'");
        }
        int on = 0;
        for (Map<String, Object> r : shops) if ("Y".equals(r.get("ai_yn"))) on++;
        model.addAttribute("shops", shops);
        model.addAttribute("aiOn", on);
        // 서버 설정 상태 (값은 안 보임)
        Map<String, Object> st = new LinkedHashMap<>();
        st.put("key", PosAi.on());
        st.put("model", get("ai.claude.model", "claude-haiku-5-5"));
        st.put("limit", get("ai.day_limit", "100"));
        st.put("briefOn", !"N".equalsIgnoreCase(get("ai.brief.on", "Y")));
        st.put("briefHour", get("ai.brief.hour", "9"));
        st.put("briefTpl", get("ai.brief.tpl", "SENS_BRIEF"));
        st.put("briefSender", "COMPANY".equalsIgnoreCase(get("ai.brief.sender", "SHOP")) ? "회사 채널" : "매장 채널");
        st.put("kko", !get("nhn.kko.appkey", "").isEmpty());
        model.addAttribute("st", st);
        // 재구매 시기 알림
        if (PosRebuy.table(jdbc)) {
            List<Map<String, Object>> rb = jdbc.queryForList("SELECT p.shop_no, p.shop_nm, p.status, p.rebuy_yn, p.rebuy_mode, DATE_FORMAT(p.rebuy_sent, '%m-%d') AS sent, " +
                    "(SELECT COUNT(*) FROM st_rebuy r WHERE r.shop_no = p.shop_no AND r.calc_dt = CURDATE()) AS cnt, " +
                    "(SELECT COUNT(*) FROM st_rebuy r WHERE r.shop_no = p.shop_no AND r.calc_dt = CURDATE() AND r.sent_dt IS NOT NULL) AS done FROM pos_shop p ORDER BY p.shop_no");
            int rOn = 0, rAuto = 0;
            for (Map<String, Object> r : rb) if ("Y".equals(r.get("rebuy_yn"))) { rOn++; if ("A".equals(r.get("rebuy_mode"))) rAuto++; }
            model.addAttribute("rbShops", rb);
            model.addAttribute("rbOn", rOn);
            model.addAttribute("rbAuto", rAuto);
        } else {
            model.addAttribute("rbShops", Collections.emptyList());
            model.addAttribute("err", "재구매 알림 표 (st_rebuy) · pos_shop.rebuy_yn 칸을 만들지 못했습니다. DB 권한을 확인하세요.");
        }
        model.addAttribute("rbHour", get("rebuy.hour", "11"));
        model.addAttribute("rbMax", get("rebuy.auto_max", "300"));
        model.addAttribute("rbBody", PosRebuy.DEFAULT_BODY);
        return "pos/setting";
    }

    /** AI 사용 매장 저장 : 체크한 매장 = Y, 나머지 = N */
    @PostMapping("/admin/setting/ai")
    public String saveAi(@RequestParam(value = "ai", required = false) List<String> ai, RedirectAttributes ra) {
        PosAi.aiCol(jdbc);
        Set<String> on = new HashSet<>();
        if (ai != null) for (String s : ai) if (s != null && s.matches("[0-9A-Za-z_-]{1,20}")) on.add(s);
        List<Object[]> up = new ArrayList<>();
        for (String s : jdbc.queryForList("SELECT shop_no FROM pos_shop", String.class)) up.add(new Object[]{on.contains(s) ? "Y" : "N", s});
        jdbc.batchUpdate("UPDATE pos_shop SET ai_yn = ? WHERE shop_no = ?", up);
        ra.addFlashAttribute("msg", "AI 사용 매장을 저장했습니다 (" + on.size() + "곳).");
        return "redirect:/admin/setting";
    }

    /** 재구매 알림 사용 매장 · 방식 저장 : 체크한 매장 = Y, 방식은 매장마다 (mode_매장번호 = A / C) */
    @PostMapping("/admin/setting/rebuy")
    public String saveRebuy(@RequestParam(value = "rb", required = false) List<String> rb, @RequestParam Map<String, String> all, RedirectAttributes ra) {
        if (!PosRebuy.table(jdbc)) { ra.addFlashAttribute("err", "재구매 알림 표를 만들지 못했습니다."); return "redirect:/admin/setting"; }
        Set<String> on = new HashSet<>();
        if (rb != null) for (String s : rb) if (s != null && s.matches("[0-9A-Za-z_-]{1,20}")) on.add(s);
        List<Object[]> up = new ArrayList<>();
        int auto = 0;
        for (String s : jdbc.queryForList("SELECT shop_no FROM pos_shop", String.class)) {
            String m = "A".equals(all.get("mode_" + s)) ? "A" : "C";
            if (on.contains(s) && "A".equals(m)) auto++;
            up.add(new Object[]{on.contains(s) ? "Y" : "N", m, s});
        }
        jdbc.batchUpdate("UPDATE pos_shop SET rebuy_yn = ?, rebuy_mode = ? WHERE shop_no = ?", up);
        ra.addFlashAttribute("msg", "재구매 알림 매장을 저장했습니다 (" + on.size() + "곳, 자동 발송 " + auto + "곳).");
        return "redirect:/admin/setting";
    }

    /** 매장 하나 오늘 대상 다시 계산 (확인용) */
    @PostMapping("/admin/setting/rebuy_calc")
    public String calcRebuy(@RequestParam("shop") String shop, RedirectAttributes ra) {
        if (!PosRebuy.on(jdbc, shop)) { ra.addFlashAttribute("err", "재구매 알림을 켠 매장만 계산합니다 (먼저 저장)."); return "redirect:/admin/setting"; }
        int n = PosRebuy.compute(jdbc, shop);
        ra.addFlashAttribute("msg", "매장 " + shop + " 오늘 재구매 대상 " + n + "명 (보낸 회원 빼고 새로 계산).");
        return "redirect:/admin/setting";
    }
}
