package com.sens.lush;

import static com.sens.lush.util.PosConf.*;

import com.sens.lush.util.PosJson;
import java.io.IOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.sql.Date;
import java.time.LocalDate;
import java.util.*;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;
import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;
import javax.servlet.http.HttpSession;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.ui.Model;

/**
 * 본사 통계 (/stat) 공통 : 로그인한 아이디 (본사 · 그룹 · 매장) 와 볼 수 있는 매장, 기간 · 매장 조건, 비밀번호.
 *   세션 이름 statUser · statCsrf (관리 화면 posAdmin 과 따로).  POST 는 csrf 값 (폼 csrf 또는 머리글 X-CSRF) 확인.
 */
abstract class pos_stat_Base {

    @Autowired @Qualifier("jdbcSensdb") protected JdbcTemplate jdbc;

    /** 지금 요청 (업종 조건 biz 를 filter 에서 읽음) */
    static final ThreadLocal<HttpServletRequest> REQ = new ThreadLocal<>();
    static final List<String> BIZ = Arrays.asList("COS", "APP", "NAIL", "HAIR");

    /** 매출 구분 : 줄마다 (st_item 상품 종류 · 매장 업종 · 회원권 구분).  d = sale_d, i = st_item, c = st_shop_conf(BIZ_TYPE), pk = st_pass_kind */
    static final String KIND = "CASE WHEN i.item_kind = 'M' THEN (CASE pk.cat WHEN 'N' THEN '회원권 (네일)' WHEN 'H' THEN '회원권 (미용)' ELSE '회원권 (피부관리)' END) " +
            "WHEN i.item_kind IN ('S','O') THEN (CASE WHEN d.item_cd LIKE 'SK%' THEN '피부관리 시술' WHEN c.cfg_val = 'HAIR' THEN '미용 시술' ELSE '네일 시술' END) " +
            "WHEN c.cfg_val = 'APP' THEN '의류' ELSE '화장품 · 제품' END";
    static final String KIND_JOIN = " LEFT JOIN st_item i ON i.shop_no = d.shop_no AND i.item_cd = d.item_cd " +
            "LEFT JOIN st_shop_conf c ON c.shop_no = d.shop_no AND c.cfg_key = 'BIZ_TYPE' " +
            "LEFT JOIN st_pass_kind pk ON pk.shop_no = d.shop_no AND pk.pass_cd = d.item_cd";

    /** 로그인한 사람 */
    static final class Who {
        String id, kind, nm, shop;
        boolean memDl, mustChg;
        final List<String> shops = new ArrayList<>();
        final Map<String, String> shopNm = new LinkedHashMap<>();
        boolean hq() { return "H".equals(kind); }
        boolean group() { return "G".equals(kind); }
        String kindNm() { return hq() ? "본사" : group() ? "그룹" : "매장"; }
    }

    /** 기간 · 매장 조건 */
    static final class F {
        String from, to, shop;
        Date d1, d2;
        List<String> shops;
        long days() { return d2.toLocalDate().toEpochDay() - d1.toLocalDate().toEpochDay() + 1; }
    }

    static final class Denied extends RuntimeException {
        Denied(String m) { super(m); }
    }

    // ------------------------------------------------------------ 로그인 확인
    Who who(HttpServletRequest req) {
        HttpSession s = req.getSession(false);
        if (s == null || s.getAttribute("statUser") == null) return null;
        List<Map<String, Object>> u = jdbc.queryForList(
                "SELECT user_id, kind, user_nm, shop_no, mem_dl_yn, must_chg_yn FROM st_user WHERE user_id = ? AND use_yn = 'Y'", s.getAttribute("statUser"));
        if (u.isEmpty()) {
            s.invalidate();
            return null;
        }
        Map<String, Object> m = u.get(0);
        Who w = new Who();
        w.id = str(m.get("user_id"));
        w.kind = str(m.get("kind"));
        w.nm = str(m.get("user_nm"));
        w.shop = str(m.get("shop_no"));
        w.memDl = "Y".equals(m.get("mem_dl_yn"));
        w.mustChg = "Y".equals(m.get("must_chg_yn"));
        List<Map<String, Object>> sh;
        if (w.hq()) sh = jdbc.queryForList("SELECT shop_no, shop_nm FROM pos_shop WHERE status <> 'S' ORDER BY shop_no");
        else if (w.group()) sh = jdbc.queryForList("SELECT p.shop_no, p.shop_nm FROM st_user_shop u JOIN pos_shop p ON p.shop_no = u.shop_no " +
                "WHERE u.user_id = ? ORDER BY p.shop_no", w.id);
        else sh = jdbc.queryForList("SELECT shop_no, shop_nm FROM pos_shop WHERE shop_no = ?", w.shop);
        for (Map<String, Object> x : sh) {
            w.shops.add(str(x.get("shop_no")));
            w.shopNm.put(str(x.get("shop_no")), str(x.get("shop_nm")));
        }
        return w;
    }

    /** 화면 (GET) : 로그인 안 했으면 로그인으로, 비밀번호 바꿀 차례면 바꾸기로.  null 이면 통과 */
    String gate(Who w) {
        if (w == null) return "redirect:/stat/login";
        if (w.mustChg) return "redirect:/stat/pw";
        return null;
    }

    /** JSON : 로그인 · csrf 확인.  안 되면 응답을 쓰고 null */
    Who api(HttpServletRequest req, HttpServletResponse res, boolean post) throws IOException {
        Who w = who(req);
        if (w == null || w.mustChg) {
            json(res, 401, PosJson.map("ok", 0, "err", "다시 로그인해 주세요"));
            return null;
        }
        REQ.set(req);
        if (post) {
            String t = req.getHeader("X-CSRF");
            if (t == null) t = req.getParameter("csrf");
            if (!same(t, String.valueOf(req.getSession().getAttribute("statCsrf")))) {
                json(res, 403, PosJson.map("ok", 0, "err", "화면을 새로 열고 다시 해 주세요"));
                return null;
            }
        }
        return w;
    }

    /**
     * 매출 화면용 : 매장 아이디인데 그 매장이 그룹 (사용 중인 그룹 아이디) 에 묶여 있으면 같은 그룹 매장 매출도 보이게.
     *   매출현황 (화면 · sales.json) 에서만 씀.  회원 · 매입 · 재고 등은 그대로 내 매장만
     */
    Who salesWho(Who w) {
        if (w == null || w.hq() || w.group()) return w;
        List<Map<String, Object>> sh;
        try {
            sh = jdbc.queryForList("SELECT DISTINCT p.shop_no, p.shop_nm FROM st_user_shop a " +
                    "JOIN st_user g ON g.user_id = a.user_id AND g.kind = 'G' AND g.use_yn = 'Y' " +
                    "JOIN st_user_shop b ON b.user_id = g.user_id JOIN pos_shop p ON p.shop_no = b.shop_no " +
                    "WHERE a.shop_no = ? ORDER BY p.shop_no", w.shop);
        } catch (Exception e) {
            return w;
        }
        if (sh.size() <= 1) return w;
        Who g = new Who();
        g.id = w.id; g.kind = w.kind; g.nm = w.nm; g.shop = w.shop; g.memDl = w.memDl; g.mustChg = w.mustChg;
        for (Map<String, Object> x : sh) {
            g.shops.add(str(x.get("shop_no")));
            g.shopNm.put(str(x.get("shop_no")), str(x.get("shop_nm")));
        }
        if (!g.shops.contains(w.shop)) return w;
        return g;
    }

    /** 공통 화면 값 */
    void model(Model m, Who w, HttpServletRequest req, String menu, String title) {
        m.addAttribute("menu", menu);
        m.addAttribute("title", title);
        m.addAttribute("shopCnt", w.shops.size());
        m.addAttribute("whoNm", w.nm);
        m.addAttribute("whoId", w.id);
        m.addAttribute("whoKind", w.kind);
        m.addAttribute("whoKindNm", w.kindNm());
        m.addAttribute("memDl", w.memDl);
        m.addAttribute("csrf", req.getSession().getAttribute("statCsrf"));
        List<Map<String, Object>> sh = new ArrayList<>();
        for (Map.Entry<String, String> e : w.shopNm.entrySet()) sh.add(PosJson.map("no", e.getKey(), "nm", e.getValue()));
        m.addAttribute("shopsJson", PosJson.str(sh).replace("<", "\\u003c").replace(">", "\\u003e"));
        String last = "";
        try {
            List<String> args = new ArrayList<>();
            String q = "SELECT DATE_FORMAT(MAX(last_send_dt), '%m-%d %H:%i') FROM pos_shop WHERE " + inList("shop_no", w.shops, args);
            last = jdbc.queryForObject(q, String.class, args.toArray());
        } catch (Exception ignored) { }
        m.addAttribute("lastSend", last == null ? "" : last);
        // 쇼핑몰 주문관리 (pos_shop.om_yn = Y 인 매장이 있을 때만 메뉴) 2026-12-09
        List<String> om = pos_om_Controller.omShops(jdbc, w.shops);
        m.addAttribute("omUse", !om.isEmpty());
        m.addAttribute("omShopsJson", PosJson.str(om).replace("<", "\\u003c"));
        m.addAttribute("msgTest", !"".equals(get("msg.provider", "TEST")) && "TEST".equalsIgnoreCase(get("msg.provider", "TEST")));
    }

    // ------------------------------------------------------------ 조건
    F filter(Who w, String from, String to, String shop) {
        F f = new F();
        LocalDate today = LocalDate.now(KST);
        f.from = from != null && from.matches("\\d{4}-\\d{2}-\\d{2}") ? from : today.withDayOfMonth(1).toString();
        f.to = to != null && to.matches("\\d{4}-\\d{2}-\\d{2}") ? to : today.toString();
        if (f.to.compareTo(f.from) < 0) { String t = f.to; f.to = f.from; f.from = t; }
        f.d1 = Date.valueOf(f.from);
        f.d2 = Date.valueOf(f.to);
        if (f.days() > 400) throw new Denied("기간은 400일까지 볼 수 있습니다");
        f.shop = shop == null ? "" : shop.trim();
        if (f.shop.isEmpty()) f.shops = w.shops;
        else if (w.shops.contains(f.shop)) f.shops = Collections.singletonList(f.shop);
        else throw new Denied("볼 수 없는 매장입니다");
        // 업종 (그룹 · 본사) : 그 업종 매장만.  업종 설정이 없는 매장은 화장품
        HttpServletRequest rq = REQ.get();
        String biz = rq == null ? null : rq.getParameter("biz");
        if (biz != null && BIZ.contains(biz) && f.shops.size() > 1) {
            Map<String, String> bm = new HashMap<>();
            try {
                for (Map<String, Object> r : jdbc.queryForList("SELECT shop_no, cfg_val FROM st_shop_conf WHERE cfg_key = 'BIZ_TYPE'"))
                    bm.put(str(r.get("shop_no")), str(r.get("cfg_val")));
            } catch (Exception ignored) { }
            List<String> keep = new ArrayList<>();
            for (String sh : f.shops) if (biz.equals(BIZ.contains(bm.get(sh)) ? bm.get(sh) : "COS")) keep.add(sh);
            f.shops = keep;
        }
        return f;
    }

    /** col IN (?,?,...)  매장이 없으면 1 = 0 */
    static String inList(String col, List<String> vals, List<? super String> args) {
        if (vals == null || vals.isEmpty()) return "1 = 0";
        StringBuilder b = new StringBuilder(col).append(" IN (");
        for (int i = 0; i < vals.size(); i++) {
            b.append(i == 0 ? "?" : ",?");
            args.add(vals.get(i));
        }
        return b.append(')').toString();
    }

    // ------------------------------------------------------------ 비밀번호 (PBKDF2)
    static String hashPw(String pw) {
        byte[] salt = new byte[16];
        new SecureRandom().nextBytes(salt);
        int it = 60000;
        return it + ":" + Base64.getEncoder().encodeToString(salt) + ":" + Base64.getEncoder().encodeToString(pbkdf2(pw, salt, it));
    }

    static boolean checkPw(String pw, String stored) {
        if (pw == null || stored == null) return false;
        String[] p = stored.split(":");
        if (p.length != 3) return false;
        try {
            byte[] salt = Base64.getDecoder().decode(p[1]);
            byte[] want = Base64.getDecoder().decode(p[2]);
            return java.security.MessageDigest.isEqual(want, pbkdf2(pw, salt, Integer.parseInt(p[0])));
        } catch (RuntimeException e) {
            return false;
        }
    }

    private static byte[] pbkdf2(String pw, byte[] salt, int it) {
        try {
            PBEKeySpec spec = new PBEKeySpec(pw.toCharArray(), salt, it, 256);
            return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).getEncoded();
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    /** 8자 이상, 영문 · 숫자 섞기.  맞으면 null, 아니면 이유 */
    static String pwRule(String pw, String id) {
        if (pw == null || pw.length() < 8) return "비밀번호는 8자 이상으로 해 주세요";
        if (!pw.matches(".*[A-Za-z].*") || !pw.matches(".*[0-9].*")) return "비밀번호에 영문과 숫자를 섞어 주세요";
        if (id != null && pw.toLowerCase().contains(id.toLowerCase())) return "비밀번호에 아이디를 넣지 마세요";
        return null;
    }

    void logAct(String user, String act, String memo, HttpServletRequest req) {
        try {
            jdbc.update("INSERT INTO st_log (user_id, act, memo, ip, log_dt) VALUES (?,?,?,?,NOW())", cut(user, 20), act, cut(memo, 200),
                    req == null ? null : cut(req.getRemoteAddr(), 45));
        } catch (Exception ignored) { }
    }

    // ------------------------------------------------------------ 값
    static String str(Object o) { return o == null ? "" : String.valueOf(o).trim(); }

    static BigDecimal bd(Object o) {
        if (o == null) return BigDecimal.ZERO;
        if (o instanceof BigDecimal) return (BigDecimal) o;
        try { return new BigDecimal(String.valueOf(o)); } catch (NumberFormatException e) { return BigDecimal.ZERO; }
    }

    static long lng(Object o) { return bd(o).longValue(); }

    /** 휴대폰 가리기 : 010-****-1234 */
    static String maskHp(String hp) {
        String d = hp == null ? "" : hp.replaceAll("[^0-9]", "");
        if (d.length() < 8) return d.isEmpty() ? "" : "****";
        return d.substring(0, 3) + "-****-" + d.substring(d.length() - 4);
    }

    /** 이름 가리기 : 홍*동, 김*  */
    static String maskNm(String nm) {
        if (nm == null || nm.isEmpty()) return "";
        if (nm.length() == 1) return nm;
        if (nm.length() == 2) return nm.charAt(0) + "*";
        StringBuilder b = new StringBuilder().append(nm.charAt(0));
        for (int i = 1; i < nm.length() - 1; i++) b.append('*');
        return b.append(nm.charAt(nm.length() - 1)).toString();
    }

    /**
     * 엑셀 파일로 내려받기 (진짜 .xlsx, 라이브러리 없이 zip + XML).
     *   CSV 는 엑셀 버전 · 설정에 따라 한글이 깨져서 xlsx 로 바꿈 (엑셀 2007 이상).  이름의 .csv 는 .xlsx 로 바뀜
     *   숫자 (Number) 는 숫자 칸, 나머지는 글자 칸 (회원번호 · 휴대폰 앞 0 유지)
     */
    static void csv(HttpServletResponse res, String file, List<String> head, List<List<Object>> rows) throws IOException {
        if (file.toLowerCase().endsWith(".csv")) file = file.substring(0, file.length() - 4) + ".xlsx";
        StringBuilder sh = new StringBuilder("<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>\n" +
                "<worksheet xmlns=\"http://schemas.openxmlformats.org/spreadsheetml/2006/main\">" +
                "<sheetViews><sheetView workbookViewId=\"0\"><pane ySplit=\"1\" topLeftCell=\"A2\" activePane=\"bottomLeft\" state=\"frozen\"/></sheetView></sheetViews>" +
                "<cols>");
        for (int c = 0; c < head.size(); c++) sh.append("<col min=\"").append(c + 1).append("\" max=\"").append(c + 1).append("\" width=\"15\" customWidth=\"1\"/>");
        sh.append("</cols><sheetData>");
        xrow(sh, 1, new ArrayList<Object>(head), true);
        int n = 2;
        for (List<Object> r : rows) xrow(sh, n++, r, false);
        sh.append("</sheetData></worksheet>");
        java.io.ByteArrayOutputStream bo = new java.io.ByteArrayOutputStream();
        try (java.util.zip.ZipOutputStream z = new java.util.zip.ZipOutputStream(bo, StandardCharsets.UTF_8)) {
            zput(z, "[Content_Types].xml", "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>\n" +
                    "<Types xmlns=\"http://schemas.openxmlformats.org/package/2006/content-types\">" +
                    "<Default Extension=\"rels\" ContentType=\"application/vnd.openxmlformats-package.relationships+xml\"/>" +
                    "<Default Extension=\"xml\" ContentType=\"application/xml\"/>" +
                    "<Override PartName=\"/xl/workbook.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml\"/>" +
                    "<Override PartName=\"/xl/worksheets/sheet1.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml\"/>" +
                    "<Override PartName=\"/xl/styles.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.spreadsheetml.styles+xml\"/></Types>");
            zput(z, "_rels/.rels", "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>\n" +
                    "<Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\">" +
                    "<Relationship Id=\"rId1\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument\" Target=\"xl/workbook.xml\"/></Relationships>");
            zput(z, "xl/workbook.xml", "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>\n" +
                    "<workbook xmlns=\"http://schemas.openxmlformats.org/spreadsheetml/2006/main\" xmlns:r=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships\">" +
                    "<sheets><sheet name=\"Sheet1\" sheetId=\"1\" r:id=\"rId1\"/></sheets></workbook>");
            zput(z, "xl/_rels/workbook.xml.rels", "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>\n" +
                    "<Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\">" +
                    "<Relationship Id=\"rId1\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet\" Target=\"worksheets/sheet1.xml\"/>" +
                    "<Relationship Id=\"rId2\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/styles\" Target=\"styles.xml\"/></Relationships>");
            // 0 기본, 1 머리글 (굵게 · 회색 바탕), 2 숫자 #,##0
            zput(z, "xl/styles.xml", "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>\n" +
                    "<styleSheet xmlns=\"http://schemas.openxmlformats.org/spreadsheetml/2006/main\">" +
                    "<fonts count=\"2\"><font><sz val=\"10\"/><name val=\"Malgun Gothic\"/></font><font><b/><sz val=\"10\"/><name val=\"Malgun Gothic\"/></font></fonts>" +
                    "<fills count=\"3\"><fill><patternFill patternType=\"none\"/></fill><fill><patternFill patternType=\"gray125\"/></fill>" +
                    "<fill><patternFill patternType=\"solid\"><fgColor rgb=\"FFE2E8F0\"/><bgColor indexed=\"64\"/></patternFill></fill></fills>" +
                    "<borders count=\"1\"><border><left/><right/><top/><bottom/><diagonal/></border></borders>" +
                    "<cellStyleXfs count=\"1\"><xf numFmtId=\"0\" fontId=\"0\" fillId=\"0\" borderId=\"0\"/></cellStyleXfs>" +
                    "<cellXfs count=\"3\"><xf numFmtId=\"0\" fontId=\"0\" fillId=\"0\" borderId=\"0\" xfId=\"0\"/>" +
                    "<xf numFmtId=\"0\" fontId=\"1\" fillId=\"2\" borderId=\"0\" xfId=\"0\" applyFont=\"1\" applyFill=\"1\"/>" +
                    "<xf numFmtId=\"3\" fontId=\"0\" fillId=\"0\" borderId=\"0\" xfId=\"0\" applyNumberFormat=\"1\"/></cellXfs>" +
                    "<cellStyles count=\"1\"><cellStyle name=\"Normal\" xfId=\"0\" builtinId=\"0\"/></cellStyles></styleSheet>");
            zput(z, "xl/worksheets/sheet1.xml", sh.toString());
        }
        byte[] out = bo.toByteArray();
        res.setContentType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet");
        res.setHeader("Content-Disposition", "attachment; filename*=UTF-8''" + java.net.URLEncoder.encode(file, "UTF-8").replace("+", "%20"));
        res.setHeader("Cache-Control", "no-store");
        res.setContentLength(out.length);
        res.getOutputStream().write(out);
    }

    private static void zput(java.util.zip.ZipOutputStream z, String name, String body) throws IOException {
        z.putNextEntry(new java.util.zip.ZipEntry(name));
        z.write(body.getBytes(StandardCharsets.UTF_8));
        z.closeEntry();
    }

    private static void xrow(StringBuilder b, int rn, List<Object> r, boolean head) {
        b.append("<row r=\"").append(rn).append("\">");
        for (int i = 0; i < r.size(); i++) {
            Object o = r.get(i);
            if (o == null) continue;
            String ref = xcol(i) + rn;
            if (o instanceof Number && !head) {
                b.append("<c r=\"").append(ref).append("\" s=\"2\"><v>").append(new java.math.BigDecimal(o.toString()).toPlainString()).append("</v></c>");
            } else {
                b.append("<c r=\"").append(ref).append("\" t=\"inlineStr\"").append(head ? " s=\"1\"" : "").append("><is><t xml:space=\"preserve\">")
                        .append(xesc(String.valueOf(o))).append("</t></is></c>");
            }
        }
        b.append("</row>");
    }

    private static String xcol(int i) {
        String s = "";
        for (i++; i > 0; i = (i - 1) / 26) s = (char) ('A' + (i - 1) % 26) + s;
        return s;
    }

    private static String xesc(String v) {
        StringBuilder b = new StringBuilder(v.length() + 8);
        for (char ch : v.toCharArray()) {
            if (ch == '&') b.append("&amp;");
            else if (ch == '<') b.append("&lt;");
            else if (ch == '>') b.append("&gt;");
            else if (ch == '"') b.append("&quot;");
            else if (ch < 0x20 && ch != '\t' && ch != '\n' && ch != '\r') b.append(' ');   // XML 에 못 넣는 제어문자
            else b.append(ch);
        }
        return b.toString();
    }
}
