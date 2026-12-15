package com.sens.lush;

import static com.sens.lush.util.PosConf.*;

import com.sens.lush.util.PosConf;
import com.sens.lush.util.PosJson;
import java.io.IOException;
import java.sql.Date;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.*;
import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

/** 매장 · 사용 관리 : 목록 (Tabulator) · 등록/수정 · 인증키 · 수동 승인 코드 · 모바일 키 · 포스 */
@Controller
public class pos_shop_Controller {
    private static final Logger log = LoggerFactory.getLogger(pos_shop_Controller.class);

    /** 본사 DB (MySQL sens_pos) */
    @Autowired @Qualifier("jdbcSensdb") private JdbcTemplate jdbc;

    @GetMapping({"/admin", "/admin/", "/admin/shops"})
    public String shops() { return "pos/shops"; }

    /** 목록 자료 (Tabulator) */
    @GetMapping("/admin/shops.json")
    public void shopsJson(HttpServletResponse res) throws IOException {
        LocalDate today = LocalDate.now(KST);
        List<Map<String, Object>> rows = jdbc.queryForList(
                "SELECT s.shop_no, s.shop_nm, s.status, s.expire_dt, s.max_pos, s.last_lic_dt, s.last_send_dt, s.app_ver, " +
                "(SELECT COUNT(*) FROM pos_device d WHERE d.shop_no = s.shop_no AND d.use_yn = 'Y') AS pos_used, " +
                "(SELECT COUNT(*) FROM close_log l WHERE l.shop_no = s.shop_no AND l.match_yn = 'N' AND l.sale_date >= ?) AS bad7, " +
                "(SELECT COALESCE(SUM(h.sale_amt), 0) FROM sale_h h WHERE h.shop_no = s.shop_no AND h.sale_date = ?) AS today_amt, " +
                "CASE WHEN s.m_key IS NULL OR s.m_key = '' THEN 'N' ELSE 'Y' END AS mobile_yn " +
                "FROM pos_shop s ORDER BY s.shop_no", Date.valueOf(today.minusDays(7)), Date.valueOf(today));
        // 쇼핑몰 주문관리 사용 (pos_shop.om_yn).  칸이 없으면 (add_om.sql 전) 모두 N
        Map<String, String> om = new HashMap<>();
        try {
            jdbc.query("SELECT shop_no, om_yn FROM pos_shop", (org.springframework.jdbc.core.RowCallbackHandler) rs -> om.put(rs.getString(1), rs.getString(2)));
        } catch (org.springframework.dao.DataAccessException ignored) { }
        // AI 기능 사용 (pos_shop.ai_yn, 본사 환경설정)
        Map<String, String> ai = new HashMap<>();
        try {
            jdbc.query("SELECT shop_no, ai_yn FROM pos_shop", (org.springframework.jdbc.core.RowCallbackHandler) rs -> ai.put(rs.getString(1), rs.getString(2)));
        } catch (org.springframework.dao.DataAccessException ignored) { }
        for (Map<String, Object> r : rows) {
            r.put("ai_yn", "Y".equals(ai.get(String.valueOf(r.get("shop_no")))) ? "Y" : "N");
            r.put("om_yn", "Y".equals(om.get(String.valueOf(r.get("shop_no")))) ? "Y" : "N");
            Object e = r.get("expire_dt");
            r.put("expired", e != null && today.isAfter(LocalDate.parse(String.valueOf(e).substring(0, 10))));
        }
        json(res, 200, rows);
    }

    // ------------------------------------------------------------ 등록 · 수정 화면
    @GetMapping("/admin/shop")
    public String shopForm(@RequestParam(value = "no", defaultValue = "") String no,
                           @RequestParam(value = "mdays", defaultValue = "") String mdays,
                           HttpServletRequest req, Model model, HttpServletResponse res) throws IOException {
        Map<String, Object> v;
        if (no.isEmpty()) {
            v = new HashMap<>();
            v.put("status", "A"); v.put("max_pos", 3); v.put("grace_days", 7); v.put("send_days", 3);
        } else {
            List<Map<String, Object>> l = jdbc.queryForList("SELECT * FROM pos_shop WHERE shop_no = ?", no);
            if (l.isEmpty()) { res.sendError(404, "없는 매장"); return null; }
            v = l.get(0);
            model.addAttribute("devices", jdbc.queryForList(
                    "SELECT pos_no, pc_nm, first_dt, last_dt, app_ver, use_yn FROM pos_device WHERE shop_no = ? ORDER BY pos_no", no));
            // 수동 승인 코드 : 인터넷이 안 되는 매장에 전화로 불러 줌 (POS 로그인 화면 [사용 승인])
            if (!mdays.isEmpty()) {
                int days = Math.max(1, Math.min(60, num(mdays, 7)));
                String until = LocalDate.now(KST).plusDays(days).format(DateTimeFormatter.BASIC_ISO_DATE);
                String code = until + "-" + md5(no + "|" + until + "|MANUAL|" + PosConf.get("app.secret", "")).substring(0, 8).toUpperCase();
                model.addAttribute("mcode", code);
                model.addAttribute("mcodeUntil", until.substring(0, 4) + "-" + until.substring(4, 6) + "-" + until.substring(6));
                log.info("수동 승인 코드 발급 : " + no + " ~ " + until + " (" + req.getSession().getAttribute("posAdmin") + ")");
            }
            // 휴대폰 주소 · 연결된 휴대폰 (POS 6자리 연결 코드로 연결)
            String base = PosConf.get("public.url", "");
            if (base.isEmpty()) {
                int port = req.getServerPort();
                boolean std = ("https".equals(req.getScheme()) && port == 443) || ("http".equals(req.getScheme()) && port == 80);
                base = req.getScheme() + "://" + req.getServerName() + (std ? "" : ":" + port) + req.getContextPath();
            }
            while (base.endsWith("/")) base = base.substring(0, base.length() - 1);
            model.addAttribute("mbase", base + "/m/");
            model.addAttribute("mbaseJson", PosJson.str(base + "/m/").replace("<", "\\u003c"));
            model.addAttribute("mdevs", jdbc.queryForList(
                    "SELECT dev_id, IFNULL(dev_nm, '') AS dev_nm, status, pos_no, pair_dt, last_dt, last_ip FROM m_device " +
                    "WHERE shop_no = ? AND status = 'A' ORDER BY dev_id", no));
            // 예전 방식 : 모바일 키 QR 주소
            String mk = nz((String) v.get("m_key"));
            if (!mk.isEmpty()) {
                String url = base + "/m/?s=" + no + "&k=" + mk;
                model.addAttribute("murl", url);
                model.addAttribute("murlJson", PosJson.str(url).replace("<", "\\u003c"));
            }
        }
        model.addAttribute("v", v);
        model.addAttribute("isNew", no.isEmpty());
        return "pos/shop";
    }

    @PostMapping("/admin/shop")
    public String shopSave(@RequestParam Map<String, String> p, RedirectAttributes ra) {
        String no = nz(p.get("no")).trim();
        if (!no.matches("[0-9]{6}")) {
            ra.addFlashAttribute("err", "매장번호는 숫자 6자리입니다.");
            return "redirect:/admin/shop";
        }
        String exp = nz(p.get("expire_dt")).trim(), st = nz(p.get("status"));
        Object[] args = {nz(p.get("shop_nm")).trim(), st.matches("[ALS]") ? st : "A", exp.isEmpty() ? null : Date.valueOf(exp),
                num(nz(p.get("max_pos")), 3), num(nz(p.get("grace_days")), 7), num(nz(p.get("send_days")), 3),
                nz(p.get("notice")).trim(), nz(p.get("memo")).trim(), nz(p.get("biz_no")).trim(), nz(p.get("ceo_nm")).trim(),
                nz(p.get("tel")).trim(), no};
        Integer cnt = jdbc.queryForObject("SELECT COUNT(*) FROM pos_shop WHERE shop_no = ?", Integer.class, no);
        if (cnt != null && cnt > 0) {
            jdbc.update("UPDATE pos_shop SET shop_nm=?, status=?, expire_dt=?, max_pos=?, grace_days=?, send_days=?, notice=?, memo=?, " +
                    "biz_no=?, ceo_nm=?, tel=?, upd_dt=NOW() WHERE shop_no=?", args);
        } else {
            Object[] a2 = Arrays.copyOf(args, args.length + 1);
            a2[args.length] = newShopKey();
            jdbc.update("INSERT INTO pos_shop (shop_nm, status, expire_dt, max_pos, grace_days, send_days, notice, memo, biz_no, ceo_nm, tel, " +
                    "shop_no, api_key, reg_dt) VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,NOW())", a2);
        }
        // 쇼핑몰 주문관리 메뉴 (sql/add_om.sql 후)
        try {
            jdbc.update("UPDATE pos_shop SET om_yn = ? WHERE shop_no = ?", "Y".equals(p.get("om_yn")) ? "Y" : "N", no);
        } catch (org.springframework.dao.DataAccessException e) {
            if ("Y".equals(p.get("om_yn"))) ra.addFlashAttribute("err", "쇼핑몰 주문관리를 켜려면 서버에서 sql/add_om.sql 을 먼저 실행해 주세요.");
        }
        ra.addFlashAttribute("msg", "저장했습니다.");
        return "redirect:/admin/shop?no=" + no;
    }

    /** 매장 인증키 : 숫자 6자리, 다른 매장과 겹치지 않게 */
    String newShopKey() {
        for (int i = 0; i < 50; i++) {
            String k = newPin6();
            Integer c = jdbc.queryForObject("SELECT COUNT(*) FROM pos_shop WHERE api_key = ?", Integer.class, k);
            if (c == null || c == 0) return k;
        }
        throw new IllegalStateException("인증키를 만들지 못했습니다. 다시 눌러 주세요.");
    }

    /** 매장 인증키 새로 만들기 (POS [매장 정보] 에 다시 넣어야 함) */
    @PostMapping("/admin/shop/key")
    public String shopKey(@RequestParam("no") String no, RedirectAttributes ra) {
        jdbc.update("UPDATE pos_shop SET api_key = ?, upd_dt = NOW() WHERE shop_no = ?", newShopKey(), no);
        ra.addFlashAttribute("msg", "인증키를 새로 만들었습니다. 매장 POS 에 새 키를 넣으세요.");
        return "redirect:/admin/shop?no=" + no;
    }

    /** 휴대폰 끊기 (dev=0 이면 이 매장 모두) */
    @PostMapping("/admin/shop/mdev_off")
    public String mdevOff(@RequestParam("no") String no, @RequestParam("dev") long dev, RedirectAttributes ra) {
        int n = dev == 0
                ? jdbc.update("UPDATE m_device SET status = 'X', token_hash = NULL, pair_code = NULL WHERE shop_no = ? AND status IN ('A', 'P')", no)
                : jdbc.update("UPDATE m_device SET status = 'X', token_hash = NULL, pair_code = NULL WHERE shop_no = ? AND dev_id = ?", no, dev);
        ra.addFlashAttribute("msg", "휴대폰 " + n + "대 연결을 끊었습니다.");
        return "redirect:/admin/shop?no=" + no;
    }

    /** 모바일 키 만들기 · 새로 만들기 · 끄기 (off=1) */
    @PostMapping("/admin/shop/mkey")
    public String shopMkey(@RequestParam("no") String no, @RequestParam(value = "off", defaultValue = "") String off, RedirectAttributes ra) {
        jdbc.update("UPDATE pos_shop SET m_key = ?, upd_dt = NOW() WHERE shop_no = ?", "1".equals(off) ? null : newKey().substring(0, 12), no);
        ra.addFlashAttribute("msg", "1".equals(off) ? "모바일 장바구니를 껐습니다." : "모바일 키를 만들었습니다. 휴대폰에서 새 QR 을 찍으세요.");
        return "redirect:/admin/shop?no=" + no;
    }

    /** 포스 빼기 · 다시 사용 */
    @PostMapping("/admin/device")
    public String device(@RequestParam("no") String no, @RequestParam("pos") String pos, @RequestParam("use") String use) {
        jdbc.update("UPDATE pos_device SET use_yn = ? WHERE shop_no = ? AND pos_no = ?", "Y".equals(use) ? "Y" : "N", no, pos);
        return "redirect:/admin/shop?no=" + no;
    }
}
