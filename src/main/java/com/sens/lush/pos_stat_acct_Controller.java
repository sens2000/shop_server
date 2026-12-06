package com.sens.lush;

import static com.sens.lush.util.PosConf.*;

import com.sens.lush.util.PosJson;
import com.sens.lush.util.PosStat;
import java.io.IOException;
import java.security.SecureRandom;
import java.util.*;
import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;

/**
 * 본사 통계 계정 관리 (/stat/accounts, 본사 아이디만) + 관리 화면 (/admin/stat) 의 통계 자료 다시 만들기 · 첫 본사 아이디.
 */
@Controller
public class pos_stat_acct_Controller extends pos_stat_Base {

    @GetMapping("/stat/accounts.json")
    public void list(HttpServletRequest req, HttpServletResponse res) throws IOException {
        Who w = api(req, res, false);
        if (w == null) return;
        if (!w.hq()) { json(res, 403, PosJson.map("ok", 0, "err", "본사 아이디만 볼 수 있습니다")); return; }
        Map<String, List<String>> gs = new HashMap<>();
        for (Map<String, Object> r : jdbc.queryForList("SELECT user_id, shop_no FROM st_user_shop ORDER BY shop_no"))
            gs.computeIfAbsent(str(r.get("user_id")), k -> new ArrayList<>()).add(str(r.get("shop_no")));
        List<Map<String, Object>> users = jdbc.queryForList("SELECT user_id AS id, kind, user_nm AS nm, shop_no AS shop, mem_dl_yn AS dl, must_chg_yn AS mustchg, use_yn AS use_yn, " +
                "DATE_FORMAT(last_login_dt, '%m-%d %H:%i') AS last, IFNULL(last_ip, '') AS ip, lock_until > NOW() AS locked, DATE_FORMAT(pw_chg_dt, '%Y-%m-%d') AS pwdt " +
                "FROM st_user ORDER BY FIELD(kind, 'H', 'G', 'S'), user_id");
        Map<String, String> reps = new HashMap<>();
        try {
            for (Map<String, Object> r : jdbc.queryForList("SELECT user_id, IFNULL(rep_shop_no, '') AS rep FROM st_user WHERE kind = 'G'"))
                reps.put(str(r.get("user_id")), str(r.get("rep")));
        } catch (Exception ignore) { }     // add_grp_item.sql 전
        for (Map<String, Object> u : users) {
            u.put("shops", gs.getOrDefault(str(u.get("id")), Collections.<String>emptyList()));
            u.put("rep", reps.getOrDefault(str(u.get("id")), ""));
        }
        json(res, 200, PosJson.map("ok", 1, "users", users, "allShops", jdbc.queryForList("SELECT shop_no AS no, shop_nm AS nm, status FROM pos_shop ORDER BY shop_no")));
    }

    @PostMapping("/stat/accounts/save")
    public void save(@RequestParam(value = "isnew", defaultValue = "N") String isNew, @RequestParam("id") String id, @RequestParam("kind") String kind,
                     @RequestParam(value = "nm", defaultValue = "") String nm, @RequestParam(value = "shop", defaultValue = "") String shop,
                     @RequestParam(value = "shops", defaultValue = "") String shops, @RequestParam(value = "pw", defaultValue = "") String pw,
                     @RequestParam(value = "dl", defaultValue = "N") String dl, @RequestParam(value = "use", defaultValue = "Y") String use,
                     @RequestParam(value = "rep", defaultValue = "") String rep,
                     HttpServletRequest req, HttpServletResponse res) throws IOException {
        Who w = api(req, res, true);
        if (w == null) return;
        if (!w.hq()) { json(res, 403, PosJson.map("ok", 0, "err", "본사 아이디만 바꿀 수 있습니다")); return; }
        id = clean(id);
        nm = cut(clean(nm), 50);
        if (!id.matches("[A-Za-z0-9_]{3,20}")) { json(res, 200, PosJson.map("ok", 0, "err", "아이디는 영문 · 숫자 3~20자")); return; }
        if (!Arrays.asList("H", "G", "S").contains(kind)) { json(res, 200, PosJson.map("ok", 0, "err", "구분을 골라 주세요")); return; }
        if ("S".equals(kind) && jdbc.queryForObject("SELECT COUNT(*) FROM pos_shop WHERE shop_no = ?", Integer.class, shop) == 0) {
            json(res, 200, PosJson.map("ok", 0, "err", "매장 아이디는 매장을 골라 주세요")); return;
        }
        List<String> gl = new ArrayList<>();
        if ("G".equals(kind)) {
            for (String s : shops.split(",")) if (!clean(s).isEmpty()) gl.add(cut(clean(s), 6));
            if (gl.isEmpty()) { json(res, 200, PosJson.map("ok", 0, "err", "그룹에 묶을 매장을 골라 주세요")); return; }
        }
        // 대표 매장 (그룹 제품 공유) : 묶을 매장 중 하나,  한 매장이 대표가 정해진 그룹 두 곳에 들어가면 안 됨
        rep = cut(clean(rep), 6);
        if (!"G".equals(kind) || !gl.contains(rep)) rep = "";
        if (!rep.isEmpty()) {
            for (String s : gl) {
                List<String> other;
                try {
                    other = jdbc.queryForList("SELECT u.user_id FROM st_user u JOIN st_user_shop x ON x.user_id = u.user_id " +
                            "WHERE x.shop_no = ? AND u.kind = 'G' AND u.user_id <> ? AND IFNULL(u.rep_shop_no, '') <> ''", String.class, s, id);
                } catch (Exception e) {
                    json(res, 200, PosJson.map("ok", 0, "err", "서버에 sql/add_grp_item.sql 을 먼저 실행하세요")); return;
                }
                if (!other.isEmpty()) {
                    json(res, 200, PosJson.map("ok", 0, "err", "매장 " + s + " 은(는) 이미 대표 매장이 정해진 그룹 " + other.get(0) + " 에 있습니다 (제품 공유 그룹은 매장당 하나)")); return;
                }
            }
        }
        if (nm.isEmpty()) nm = id;
        if (id.equals(w.id) && (!"H".equals(kind) || "N".equals(use))) { json(res, 200, PosJson.map("ok", 0, "err", "지금 로그인한 본사 아이디는 구분을 바꾸거나 멈출 수 없습니다")); return; }
        boolean exists = jdbc.queryForObject("SELECT COUNT(*) FROM st_user WHERE user_id = ?", Integer.class, id) > 0;
        if ("Y".equals(isNew)) {
            if (exists) { json(res, 200, PosJson.map("ok", 0, "err", "이미 있는 아이디입니다")); return; }
            String rule = pwRule(pw, id);
            if (rule != null) { json(res, 200, PosJson.map("ok", 0, "err", "처음 " + rule)); return; }
            jdbc.update("INSERT INTO st_user (user_id, kind, user_nm, shop_no, pw_hash, must_chg_yn, mem_dl_yn, use_yn, reg_dt) VALUES (?,?,?,?,?,'Y',?,?,NOW())",
                    id, kind, nm, "S".equals(kind) ? shop : null, hashPw(pw), "Y".equals(dl) ? "Y" : "N", "N".equals(use) ? "N" : "Y");
        } else {
            if (!exists) { json(res, 200, PosJson.map("ok", 0, "err", "없는 아이디입니다")); return; }
            jdbc.update("UPDATE st_user SET kind = ?, user_nm = ?, shop_no = ?, mem_dl_yn = ?, use_yn = ? WHERE user_id = ?",
                    kind, nm, "S".equals(kind) ? shop : null, "Y".equals(dl) ? "Y" : "N", "N".equals(use) ? "N" : "Y", id);
        }
        String oldRep = "";
        try { oldRep = str(jdbc.queryForObject("SELECT IFNULL(rep_shop_no, '') FROM st_user WHERE user_id = ?", String.class, id)); } catch (Exception ignore) { }
        try { jdbc.update("UPDATE st_user SET rep_shop_no = ? WHERE user_id = ?", rep.isEmpty() ? null : rep, id); } catch (Exception ignore) { }
        if (!oldRep.equals(rep)) logAct(w.id, "ACCT", "그룹 " + id + " 대표 매장 " + (oldRep.isEmpty() ? "없음" : oldRep) + " → " + (rep.isEmpty() ? "없음" : rep), req);
        jdbc.update("DELETE FROM st_user_shop WHERE user_id = ?", id);
        for (String s : gl) jdbc.update("INSERT IGNORE INTO st_user_shop (user_id, shop_no) VALUES (?,?)", id, s);
        logAct(w.id, "ACCT", ("Y".equals(isNew) ? "만듦 " : "고침 ") + id + " " + kind, req);
        json(res, 200, PosJson.map("ok", 1));
    }

    /** 비밀번호 초기화 : 임시 비밀번호를 한 번 보여 주고, 다음 로그인 때 바꾸게 함 */
    @PostMapping("/stat/accounts/reset")
    public void reset(@RequestParam("id") String id, HttpServletRequest req, HttpServletResponse res) throws IOException {
        Who w = api(req, res, true);
        if (w == null) return;
        if (!w.hq()) { json(res, 403, PosJson.map("ok", 0, "err", "본사 아이디만")); return; }
        String tmp = tempPw();
        int n = jdbc.update("UPDATE st_user SET pw_hash = ?, must_chg_yn = 'Y', fail_cnt = 0, lock_until = NULL WHERE user_id = ?", hashPw(tmp), id);
        if (n == 0) { json(res, 200, PosJson.map("ok", 0, "err", "없는 아이디입니다")); return; }
        logAct(w.id, "ACCT", "비밀번호 초기화 " + id, req);
        json(res, 200, PosJson.map("ok", 1, "tmp", tmp));
    }

    @PostMapping("/stat/accounts/unlock")
    public void unlock(@RequestParam("id") String id, HttpServletRequest req, HttpServletResponse res) throws IOException {
        Who w = api(req, res, true);
        if (w == null) return;
        if (!w.hq()) { json(res, 403, PosJson.map("ok", 0, "err", "본사 아이디만")); return; }
        jdbc.update("UPDATE st_user SET fail_cnt = 0, lock_until = NULL WHERE user_id = ?", id);
        logAct(w.id, "ACCT", "잠금 풀기 " + id, req);
        json(res, 200, PosJson.map("ok", 1));
    }

    @GetMapping("/stat/accounts/log.json")
    public void logs(@RequestParam(value = "id", defaultValue = "") String id, HttpServletRequest req, HttpServletResponse res) throws IOException {
        Who w = api(req, res, false);
        if (w == null) return;
        if (!w.hq()) { json(res, 403, PosJson.map("ok", 0, "err", "본사 아이디만")); return; }
        List<Object> a = new ArrayList<>();
        String wh = "";
        if (!id.isEmpty()) { wh = " WHERE user_id = ?"; a.add(id); }
        json(res, 200, PosJson.map("ok", 1, "rows", jdbc.queryForList("SELECT DATE_FORMAT(log_dt, '%Y-%m-%d %H:%i') AS dt, user_id AS id, act, IFNULL(memo, '') AS memo, IFNULL(ip, '') AS ip " +
                "FROM st_log" + wh + " ORDER BY log_id DESC LIMIT 200", a.toArray())));
    }

    static String tempPw() {
        String cs = "abcdefghjkmnpqrstuvwxyz23456789";
        SecureRandom r = new SecureRandom();
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < 8; i++) b.append(cs.charAt(r.nextInt(cs.length())));
        return b.append(2 + r.nextInt(8)).toString();
    }

    // ================================================================== 관리 화면 (/admin, 기존 관리자 로그인)
    @GetMapping("/admin/stat")
    public String admin(Model m) {
        m.addAttribute("menu", "stat");
        m.addAttribute("title", "본사 통계 설정");
        boolean ready;
        try {
            jdbc.queryForObject("SELECT COUNT(*) FROM st_user", Integer.class);
            ready = true;
            m.addAttribute("hqCnt", jdbc.queryForObject("SELECT COUNT(*) FROM st_user WHERE kind = 'H'", Integer.class));
            m.addAttribute("userCnt", jdbc.queryForObject("SELECT COUNT(*) FROM st_user", Integer.class));
            m.addAttribute("memCnt", jdbc.queryForObject("SELECT COUNT(*) FROM st_member", Integer.class));
            m.addAttribute("cardCnt", jdbc.queryForObject("SELECT COUNT(*) FROM st_card", Integer.class));
        } catch (Exception e) {
            ready = false;
        }
        m.addAttribute("ready", ready);
        m.addAttribute("provider", get("msg.provider", "TEST"));
        return "pos/stat_admin";
    }

    /** 통계 다시 만들기 : 뒤에서 돌리고 바로 돌아옴 (화면이 /admin/stat/rebuild.json 으로 진행 표시) */
    @PostMapping("/admin/stat/rebuild")
    public String rebuild(Model m, HttpServletRequest req) {
        if (!PosStat.startRebuild(jdbc, String.valueOf(req.getSession().getAttribute("posAdmin"))))
            m.addAttribute("err", "이미 만드는 중입니다");
        else
            m.addAttribute("msg", "통계 자료 다시 만들기를 시작했습니다. 이 화면에서 진행 상황을 볼 수 있고, 화면을 닫아도 계속 돕니다.");
        return admin(m);
    }

    @PostMapping("/admin/stat/rebuild_stop")
    public void rebuildStop(HttpServletResponse res) throws IOException {
        PosStat.JOB.stop = true;
        json(res, 200, PosJson.map("ok", 1));
    }

    @GetMapping("/admin/stat/rebuild.json")
    public void rebuildJson(HttpServletResponse res) throws IOException {
        PosStat.Job j = PosStat.JOB;
        long end = j.running ? System.currentTimeMillis() : j.ended;
        json(res, 200, PosJson.map("ok", 1, "running", j.running ? 1 : 0, "started", j.started, "sec", j.started == 0 ? 0 : (end - j.started) / 1000,
                "tbl", j.tbl, "shop", j.shop, "rows", j.rows, "err", j.err, "cnt", new LinkedHashMap<>(j.cnt), "done", j.ended > 0 ? 1 : 0));
    }

    @PostMapping("/admin/stat/hq")
    public String hq(@RequestParam("id") String id, @RequestParam(value = "nm", defaultValue = "본사") String nm, @RequestParam("pw") String pw, Model m) {
        id = clean(id);
        if (!id.matches("[A-Za-z0-9_]{3,20}")) { m.addAttribute("err", "아이디는 영문 · 숫자 3~20자"); return admin(m); }
        String rule = pwRule(pw, id);
        if (rule != null) { m.addAttribute("err", rule); return admin(m); }
        jdbc.update("INSERT INTO st_user (user_id, kind, user_nm, pw_hash, must_chg_yn, mem_dl_yn, use_yn, reg_dt) VALUES (?, 'H', ?, ?, 'N', 'Y', 'Y', NOW()) " +
                "ON DUPLICATE KEY UPDATE kind = 'H', user_nm = VALUES(user_nm), pw_hash = VALUES(pw_hash), fail_cnt = 0, lock_until = NULL, use_yn = 'Y'",
                id, cut(clean(nm), 50), hashPw(pw));
        logAct("admin", "ACCT", "본사 아이디 " + id + " (관리 화면)", null);
        m.addAttribute("msg", "본사 아이디 " + id + " 를 만들었습니다. /stat/login 에서 로그인하세요.");
        return admin(m);
    }
}
