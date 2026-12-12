package com.sens.lush;

import static com.sens.lush.util.PosConf.*;

import com.sens.lush.util.PosJson;
import com.sens.lush.util.PosRpt;
import java.io.IOException;
import java.util.*;
import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;

/**
 * 매출 알림톡 (사장님께 정한 시각에 매출 현황, 템플릿 shop25)  2026-12-11
 *   POS  : POST /api/rpt_cfg  {"shop_no","key","use_yn","times","hps","tpl","upd","user"} → 설정 맞추기 (PosRpt.sync)
 *   본사 통계 : /stat/msg/rpt 화면, /stat/msg/rpt.json (읽기), POST /stat/msg/rpt (저장).  매장 · 그룹 · 본사 아이디 모두 (내 매장만)
 *   보내기는 POS 의 pos_sync 가 함 (매장 DB 매출로 만들어 /api/kko).
 */
@Controller
public class pos_rpt_Controller extends pos_stat_Base {
    private static final Logger log = LoggerFactory.getLogger(pos_rpt_Controller.class);

    // ------------------------------------------------------------ POS → 설정 맞추기
    @PostMapping("/api/rpt_cfg")
    public void apiCfg(HttpServletRequest req, HttpServletResponse res) throws IOException {
        Map<String, Object> in;
        try {
            in = PosJson.obj(body(req, 64 * 1024));
        } catch (Exception e) {
            json(res, 200, PosJson.map("ok", 0, "err", "요청 형식 오류 : " + e.getMessage()));
            return;
        }
        String shopNo = s(in, "shop_no"), who = "api:" + shopNo;
        int wait = AuthGuard.blockedMinutes(who);
        if (wait > 0) {
            json(res, 200, PosJson.map("ok", 0, "err", "인증키를 여러 번 틀려 " + wait + "분 동안 막혔습니다. 잠시 후 다시 하세요."));
            return;
        }
        List<String> k = shopNo.isEmpty() ? Collections.<String>emptyList()
                : jdbc.queryForList("SELECT api_key FROM pos_shop WHERE shop_no = ?", String.class, shopNo);
        if (k.isEmpty() || !same(k.get(0), s(in, "key"))) {
            AuthGuard.fail(who);
            json(res, 200, PosJson.map("ok", 0, "status", "DENY", "err", "매장번호 또는 인증키가 맞지 않습니다"));
            return;
        }
        AuthGuard.ok(who);
        try {
            json(res, 200, PosRpt.sync(jdbc, shopNo, in));
        } catch (Exception e) {
            log.error("rpt_cfg " + shopNo, e);
            json(res, 200, PosJson.map("ok", 0, "err", "서버 오류 : " + e.getMessage()));
        }
    }

    // ------------------------------------------------------------ 본사 통계 화면
    @GetMapping("/stat/msg/rpt")
    public String page(HttpServletRequest req, Model m) {
        Who w = who(req);
        String g = gate(w);
        if (g != null) return g;
        model(m, w, req, "rpt", "매출 알림톡 (사장님께 자동 발송)");
        return "pos/stat/msg_rpt";
    }

    @GetMapping("/stat/msg/rpt.json")
    public void get(@RequestParam(value = "shop", defaultValue = "") String shop, HttpServletRequest req, HttpServletResponse res) throws IOException {
        Who w = api(req, res, false);
        if (w == null) return;
        if (shop.isEmpty() && w.shops.size() == 1) shop = w.shops.get(0);
        if (!w.shops.contains(shop)) { json(res, 200, PosJson.map("ok", 0, "err", "매장을 골라 주세요")); return; }
        try {
            Map<String, Object> c = PosRpt.get(jdbc, shop);
            json(res, 200, PosJson.map("ok", 1, "shop", shop, "cfg", c, "recent", PosRpt.recent(jdbc, shop, 30),
                    "max_hp", PosRpt.MAX_HP, "max_time", PosRpt.MAX_TIME));
        } catch (RuntimeException e) {
            json(res, 200, PosJson.map("ok", 0, "err", "읽기 실패 : " + e.getMessage()));
        }
    }

    @PostMapping("/stat/msg/rpt")
    public void save(HttpServletRequest req, HttpServletResponse res) throws IOException {
        Who w = api(req, res, true);
        if (w == null) return;
        String shop = nz(req.getParameter("shop"));
        if (!w.shops.contains(shop)) { json(res, 200, PosJson.map("ok", 0, "err", "매장을 골라 주세요")); return; }
        try {
            PosRpt.save(jdbc, shop, "Y".equals(req.getParameter("use_yn")), req.getParameter("times"), req.getParameter("hps"),
                    req.getParameter("tpl"), "통계 " + w.id);
        } catch (IllegalArgumentException e) {
            json(res, 200, PosJson.map("ok", 0, "err", e.getMessage()));
            return;
        }
        logAct(w.id, "MSG", "매출 알림톡 설정 " + shop, req);
        json(res, 200, PosJson.map("ok", 1, "cfg", PosRpt.get(jdbc, shop)));
    }
}
