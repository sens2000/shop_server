package com.sens.lush;

import static com.sens.lush.util.PosConf.*;

import com.sens.lush.util.PosJson;
import java.io.File;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.Files;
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
import org.springframework.jdbc.core.RowCallbackHandler;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;

/**
 * 네일 디자인 사진 : 휴대폰에서 찍어 본사 서버에 올리고, 매장 POS 가 받아 감  (sql/add_nail2.sql)
 *
 *  휴대폰 (기기 키 t = POS 6자리 연결 코드로 연결한 휴대폰)
 *    화면  GET  /m/photo                       (webapp/resources/m/photo.html)
 *    API   POST /m/papi/{fn}  (폼 값)         mem_find · staff · up · list
 *    사진  GET  /m/photo_img?t=&id=           (휴대폰 목록 미리보기)
 *  매장 POS  ({"shop_no","key"} JSON, /api 와 같은 인증)
 *    POST /api/photo_list  {"after_id":0}     → 새 사진 (번호 · 회원 · 디자이너 · 메모 · 찍은 시각)  RS · US 로 구분
 *    POST /api/photo_file  {"id":123}         → 사진 파일 그대로 (image/jpeg)
 *    POST /api/photo_del   {"id":123}         → 지움 표시 (POS 에서 사진을 지웠을 때)
 *  사진 파일 : 설정 photo.dir (기본 톰캣 폴더/sens_pos_photo) / 매장번호 / yyyyMM / 번호.jpg
 */
@Controller
public class pos_photo_Controller {
    private static final Logger log = LoggerFactory.getLogger(pos_photo_Controller.class);
    static final int MAX_IMG = 4 * 1024 * 1024;       // 사진 1장 최대 4MB (휴대폰에서 줄여서 보냄)
    static final char RS = 0x1e, US = 0x1f;

    @Autowired @Qualifier("jdbcSensdb") private JdbcTemplate jdbc;

    static File dir() {
        String d = get("photo.dir", "");
        if (d.isEmpty()) d = System.getProperty("catalina.base", ".") + File.separator + "sens_pos_photo";
        return new File(d);
    }

    static class UserErr extends RuntimeException {
        private static final long serialVersionUID = 1L;
        UserErr(String s) { super(s); }
    }

    // ================================================================ 휴대폰
    @GetMapping({"/m/photo", "/m/photo/"})
    public String page() { return "forward:/resources/m/photo.html"; }

    /** 기기 키 → 매장번호 · 기기 이름 (없으면 null) */
    String[] device(String tok, HttpServletRequest req) {
        if (tok == null || tok.trim().isEmpty()) return null;
        List<Map<String, Object>> d = jdbc.queryForList("SELECT d.dev_id, d.shop_no, IFNULL(d.dev_nm, '') AS dev_nm, IFNULL(s.status, 'S') AS status " +
                "FROM m_device d LEFT JOIN pos_shop s ON s.shop_no = d.shop_no WHERE d.token_hash = ? AND d.status = 'A'", sha256(tok.trim()));
        if (d.isEmpty()) return null;
        Map<String, Object> m = d.get(0);
        if ("S".equals(m.get("status"))) throw new UserErr("사용이 정지된 매장입니다");
        jdbc.update("UPDATE m_device SET last_dt = NOW(), last_ip = ? WHERE dev_id = ?", cut(req.getRemoteAddr(), 45), m.get("dev_id"));
        return new String[]{(String) m.get("shop_no"), nz((String) m.get("dev_nm"))};
    }

    @PostMapping("/m/papi/{fn}")
    public void papi(@PathVariable("fn") String fn, @RequestParam(value = "t", defaultValue = "") String tok,
                     @RequestParam Map<String, String> p, HttpServletRequest req, HttpServletResponse res) throws IOException {
        try {
            String[] dv = device(tok, req);
            if (dv == null) { json(res, 401, "{\"err\":\"휴대폰 연결이 끊겼습니다. POS 에서 연결 코드를 받아 다시 연결하세요\"}"); return; }
            String shop = dv[0];
            String o;
            switch (fn) {
                case "mem_find": o = memFind(shop, nz(p.get("q")).trim()); break;
                case "staff":    o = staff(shop); break;
                case "up":       o = up(shop, dv[1], p); break;
                case "list":     o = list(shop, nz(p.get("mem")).trim()); break;
                default: json(res, 404, "{\"err\":\"없는 기능\"}"); return;
            }
            json(res, 200, o);
        } catch (UserErr e) {
            json(res, 200, "{\"err\":" + pos_mobile_Controller.js(e.getMessage()) + "}");
        } catch (Exception e) {
            log.error("사진 API 오류 " + fn, e);
            json(res, 200, "{\"err\":" + pos_mobile_Controller.js("서버 오류 : " + e.getMessage()) + "}");
        }
    }

    /** 손님 찾기 : 휴대폰 뒷 4자리 또는 이름 (매장 전송 프로그램이 올린 회원 → m_member) */
    String memFind(String shop, String q) {
        if (q.length() < 2) throw new UserErr("휴대폰 뒷 4자리나 이름 (2글자 이상) 을 넣으세요");
        StringBuilder sb = new StringBuilder("[");
        String like = "%" + q.replace("%", "").replace("_", "\\_") + "%";
        jdbc.query("SELECT mem_no, mem_nm, IFNULL(hp4, '') FROM m_member WHERE shop_no = ? AND IFNULL(dormant_yn, 'N') <> 'Y' " +
                "AND (hp4 = ? OR mem_nm LIKE ? OR mem_no = ?) ORDER BY mem_nm LIMIT 30", (RowCallbackHandler) rs -> {
                    if (sb.length() > 1) sb.append(',');
                    sb.append("{\"no\":").append(js(rs.getString(1))).append(",\"nm\":").append(js(rs.getString(2)))
                      .append(",\"hp\":").append(js(rs.getString(3))).append('}');
                }, shop, q, like, q);
        return "{\"ok\":1,\"rows\":" + sb.append(']') + "}";
    }

    String staff(String shop) {
        StringBuilder sb = new StringBuilder("[");
        jdbc.query("SELECT staff_cd, staff_nm FROM m_nail_staff WHERE shop_no = ? AND use_yn = 'Y' ORDER BY staff_nm", (RowCallbackHandler) rs -> {
            if (sb.length() > 1) sb.append(',');
            sb.append("{\"cd\":").append(js(rs.getString(1))).append(",\"nm\":").append(js(rs.getString(2))).append('}');
        }, shop);
        return "{\"ok\":1,\"rows\":" + sb.append(']') + "}";
    }

    /** 사진 올리기 : img = data:image/jpeg;base64,... (휴대폰에서 1600px 로 줄인 것) */
    String up(String shop, String devNm, Map<String, String> p) throws IOException {
        String mem = cut(nz(p.get("mem")).trim(), 12), staffCd = cut(nz(p.get("staff")).trim(), 5), memo = cut(nz(p.get("memo")).trim(), 200);
        String img = nz(p.get("img"));
        if (mem.isEmpty()) throw new UserErr("손님을 고르세요");
        List<String> nm = jdbc.queryForList("SELECT mem_nm FROM m_member WHERE shop_no = ? AND mem_no = ?", String.class, shop, mem);
        if (nm.isEmpty()) throw new UserErr("손님을 찾을 수 없습니다. 다시 찾아 주세요");
        int c = img.indexOf(',');
        if (!img.startsWith("data:image/") || c < 0) throw new UserErr("사진 형식이 맞지 않습니다");
        byte[] b;
        try {
            b = Base64.getDecoder().decode(img.substring(c + 1).replaceAll("\\s", ""));
        } catch (IllegalArgumentException e) {
            throw new UserErr("사진을 읽지 못했습니다. 다시 찍어 주세요");
        }
        if (b.length < 1000) throw new UserErr("사진이 비어 있습니다");
        if (b.length > MAX_IMG) throw new UserErr("사진이 너무 큽니다 (4MB 까지)");
        if ((b[0] & 0xff) != 0xFF || (b[1] & 0xff) != 0xD8) throw new UserErr("JPG 사진만 올릴 수 있습니다");
        String staffNm = "";
        if (!staffCd.isEmpty()) {
            List<String> s = jdbc.queryForList("SELECT staff_nm FROM m_nail_staff WHERE shop_no = ? AND staff_cd = ?", String.class, shop, staffCd);
            staffNm = s.isEmpty() ? "" : nz(s.get(0));
        }
        String ym = LocalDate.now(KST).format(DateTimeFormatter.ofPattern("yyyyMM"));
        // 번호 받기 (같은 연결에서 바로 받도록 KeyHolder)
        final String sNm = cut(nz(nm.get(0)), 40), sStaff = staffCd.isEmpty() ? null : staffCd, sStaffNm = staffNm, sDev = cut(devNm, 30);
        final int size = b.length;
        org.springframework.jdbc.support.GeneratedKeyHolder kh = new org.springframework.jdbc.support.GeneratedKeyHolder();
        jdbc.update((org.springframework.jdbc.core.PreparedStatementCreator) con -> {
            java.sql.PreparedStatement ps = con.prepareStatement(
                    "INSERT INTO m_nail_photo (shop_no, mem_no, mem_nm, staff_cd, staff_nm, memo, file_path, file_size, dev_nm, reg_dt, del_yn) " +
                    "VALUES (?,?,?,?,?,?,'',?,?,NOW(),'N')", java.sql.Statement.RETURN_GENERATED_KEYS);
            ps.setString(1, shop); ps.setString(2, mem); ps.setString(3, sNm); ps.setString(4, sStaff); ps.setString(5, sStaffNm);
            ps.setString(6, memo); ps.setInt(7, size); ps.setString(8, sDev);
            return ps;
        }, kh);
        long id = kh.getKey().longValue();
        String rel = shop + "/" + ym + "/" + id + ".jpg";
        File f = new File(dir(), rel);
        try {
            File parent = f.getParentFile();
            if (!parent.isDirectory() && !parent.mkdirs()) throw new IOException("폴더를 만들 수 없습니다 : " + parent);
            Files.write(f.toPath(), b);
        } catch (IOException e) {
            jdbc.update("DELETE FROM m_nail_photo WHERE photo_id = ?", id);
            throw e;
        }
        jdbc.update("UPDATE m_nail_photo SET file_path = ? WHERE photo_id = ?", rel, id);
        return "{\"ok\":1,\"id\":" + id + "}";
    }

    /** 이 손님이 올린 사진 (최근 30장) */
    String list(String shop, String mem) {
        StringBuilder sb = new StringBuilder("[");
        jdbc.query("SELECT photo_id, DATE_FORMAT(reg_dt, '%m-%d %H:%i'), IFNULL(staff_nm, ''), IFNULL(memo, ''), " +
                "CASE WHEN pos_dt IS NULL THEN 0 ELSE 1 END FROM m_nail_photo " +
                "WHERE shop_no = ? AND mem_no = ? AND del_yn = 'N' ORDER BY photo_id DESC LIMIT 30", (RowCallbackHandler) rs -> {
                    if (sb.length() > 1) sb.append(',');
                    sb.append("{\"id\":").append(rs.getLong(1)).append(",\"dt\":").append(js(rs.getString(2)))
                      .append(",\"staff\":").append(js(rs.getString(3))).append(",\"memo\":").append(js(rs.getString(4)))
                      .append(",\"pos\":").append(rs.getInt(5)).append('}');
                }, shop, mem);
        return "{\"ok\":1,\"rows\":" + sb.append(']') + "}";
    }

    /** 휴대폰 미리보기 : 같은 매장 사진만 */
    @GetMapping("/m/photo_img")
    public void img(@RequestParam(value = "t", defaultValue = "") String tok, @RequestParam(value = "id", defaultValue = "0") long id,
                    HttpServletRequest req, HttpServletResponse res) throws IOException {
        String[] dv;
        try { dv = device(tok, req); } catch (UserErr e) { dv = null; }
        if (dv == null) { res.sendError(401); return; }
        send(res, dv[0], id);
    }

    void send(HttpServletResponse res, String shop, long id) throws IOException {
        List<String> r = jdbc.queryForList("SELECT file_path FROM m_nail_photo WHERE photo_id = ? AND shop_no = ? AND del_yn = 'N'", String.class, id, shop);
        File f = r.isEmpty() || nz(r.get(0)).isEmpty() ? null : new File(dir(), r.get(0));
        if (f == null || !f.isFile()) { res.sendError(404); return; }
        res.setContentType("image/jpeg");
        res.setHeader("Cache-Control", "private, max-age=86400");
        res.setContentLength((int) f.length());
        try (OutputStream o = res.getOutputStream()) {
            Files.copy(f.toPath(), o);
        }
    }

    // ================================================================ 매장 POS
    pos_api_Controller.Shop auth(Map<String, Object> in) {
        String who = "api:" + s(in, "shop_no");
        if (AuthGuard.blockedMinutes(who) > 0) return null;
        pos_api_Controller.Shop shop = pos_api_Controller.Shop.load(jdbc, s(in, "shop_no"));
        if (shop == null || !same(shop.key, s(in, "key"))) { AuthGuard.fail(who); return null; }
        AuthGuard.ok(who);
        return shop;
    }

    /** 새 사진 목록 : 번호 US 회원 US 디자이너 US 메모 US 찍은 시각 (yyyy-MM-dd HH:mm:ss)  RS ... */
    @PostMapping("/api/photo_list")
    public void photoList(HttpServletRequest req, HttpServletResponse res) throws IOException {
        try {
            Map<String, Object> in = PosJson.obj(body(req, 64 * 1024));
            pos_api_Controller.Shop shop = auth(in);
            if (shop == null) { json(res, 200, PosJson.map("ok", 0, "err", "매장번호 또는 인증키가 맞지 않습니다")); return; }
            long after = d(in, "after_id").longValue();
            StringBuilder sb = new StringBuilder();
            long[] last = {after};
            int[] n = {0};
            jdbc.query("SELECT photo_id, mem_no, IFNULL(staff_cd, ''), IFNULL(memo, ''), DATE_FORMAT(reg_dt, '%Y-%m-%d %H:%i:%s') " +
                    "FROM m_nail_photo WHERE shop_no = ? AND photo_id > ? AND del_yn = 'N' AND file_path <> '' ORDER BY photo_id LIMIT 200",
                    (RowCallbackHandler) rs -> {
                        if (sb.length() > 0) sb.append(RS);
                        long id = rs.getLong(1);
                        sb.append(id).append(US).append(clean2(rs.getString(2))).append(US).append(clean2(rs.getString(3)))
                          .append(US).append(clean2(rs.getString(4))).append(US).append(rs.getString(5));
                        last[0] = Math.max(last[0], id);
                        n[0]++;
                    }, shop.no, after);
            if (n[0] > 0)
                jdbc.update("UPDATE m_nail_photo SET pos_dt = IFNULL(pos_dt, NOW()) WHERE shop_no = ? AND photo_id > ? AND photo_id <= ?", shop.no, after, last[0]);
            json(res, 200, PosJson.map("ok", 1, "cnt", n[0], "last_id", last[0], "rows", sb.toString()));
        } catch (Exception e) {
            log.error("photo_list", e);
            json(res, 200, PosJson.map("ok", 0, "err", "서버 오류 : " + e.getMessage()));
        }
    }

    /** 사진 파일 받기 (POS) : 성공이면 image/jpeg, 실패면 404 */
    @PostMapping("/api/photo_file")
    public void photoFile(HttpServletRequest req, HttpServletResponse res) throws IOException {
        Map<String, Object> in;
        try { in = PosJson.obj(body(req, 64 * 1024)); } catch (Exception e) { res.sendError(400); return; }
        pos_api_Controller.Shop shop = auth(in);
        if (shop == null) { res.sendError(401); return; }
        send(res, shop.no, d(in, "id").longValue());
    }

    @PostMapping("/api/photo_del")
    public void photoDel(HttpServletRequest req, HttpServletResponse res) throws IOException {
        try {
            Map<String, Object> in = PosJson.obj(body(req, 64 * 1024));
            pos_api_Controller.Shop shop = auth(in);
            if (shop == null) { json(res, 200, PosJson.map("ok", 0, "err", "매장번호 또는 인증키가 맞지 않습니다")); return; }
            int n = jdbc.update("UPDATE m_nail_photo SET del_yn = 'Y', del_dt = NOW() WHERE shop_no = ? AND photo_id = ?", shop.no, d(in, "id").longValue());
            json(res, 200, PosJson.map("ok", 1, "cnt", n));
        } catch (Exception e) {
            log.error("photo_del", e);
            json(res, 200, PosJson.map("ok", 0, "err", "서버 오류 : " + e.getMessage()));
        }
    }

    static String js(String s) { return pos_mobile_Controller.js(s); }

    /** RS · US · 줄바꿈 빼기 */
    static String clean2(String s) {
        if (s == null) return "";
        StringBuilder b = new StringBuilder();
        for (char ch : s.toCharArray()) b.append(ch < 0x20 ? ' ' : ch);
        return b.toString();
    }
}
