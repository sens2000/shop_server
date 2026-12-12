package com.sens.lush;

import static com.sens.lush.util.PosConf.*;

import com.sens.lush.util.PosJson;
import java.io.IOException;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.Date;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.util.*;
import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;
import org.springframework.jdbc.core.RowCallbackHandler;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;

/**
 * 본사 통계 : 카드 승인 · 매입 · 재고 · 회원 (자료는 add_stat.sql 의 st_ 표).
 */
@Controller
public class pos_stat_report_Controller extends pos_stat_Base {

    static final String RCPT = pos_stat_Controller.RCPT;
    /** 카드사 이름 (간편결제는 결제 종류 이름) */
    static final String CNM = "CASE c.pay_type WHEN 'WC' THEN '위챗페이' WHEN 'AL' THEN '알리페이' WHEN 'UP' THEN IFNULL(NULLIF(c.card_nm, ''), '은련') " +
            "WHEN 'EZ' THEN IFNULL(NULLIF(c.card_nm, ''), '간편결제') ELSE IFNULL(NULLIF(c.card_nm, ''), '(카드사 없음)') END";
    static final String SAMT = "CASE WHEN c.tr_type = 'C' THEN -c.amt ELSE c.amt END";
    static final String NOTEST = "IFNULL(c.input_type, '') <> 'T'";

    void err(HttpServletResponse res, Exception e) throws IOException {
        if (e instanceof Denied) json(res, 403, PosJson.map("ok", 0, "err", e.getMessage()));
        else json(res, 200, PosJson.map("ok", 0, "err", "통계 표가 없습니다. sql/add_stat.sql 을 실행하고 관리 화면 /admin/stat 에서 [통계 자료 다시 만들기] 를 눌러 주세요."));
    }

    // ================================================================== 카드 승인
    @GetMapping("/stat/card.json")
    public void cardJson(@RequestParam(value = "from", defaultValue = "") String from, @RequestParam(value = "to", defaultValue = "") String to,
                         @RequestParam(value = "shop", defaultValue = "") String shop,
                         @RequestParam(value = "card", defaultValue = "") String card, @RequestParam(value = "tr", defaultValue = "") String tr,
                         @RequestParam(value = "q", defaultValue = "") String q, @RequestParam(value = "view", defaultValue = "card") String view,
                         @RequestParam(value = "page", defaultValue = "0") int page, @RequestParam(value = "diff", defaultValue = "") String diffOnly,
                         HttpServletRequest req, HttpServletResponse res) throws IOException {
        Who w = api(req, res, false);
        if (w == null) return;
        try {
            F f = filter(w, from, to, shop);
            Map<String, Object> out = new LinkedHashMap<>();
            Fee fee = new Fee();
            // 조건 (기간 · 매장 · 시험 승인 뺌) + 카드사 · 승인/취소
            List<Object> a = new ArrayList<Object>(Arrays.asList(f.d1, f.d2));
            StringBuilder wh = new StringBuilder(" WHERE c.appr_date BETWEEN ? AND ? AND " + NOTEST + " AND " + inList("c.shop_no", f.shops, a));
            if (!card.isEmpty()) { wh.append(" AND ").append(CNM).append(" = ?"); a.add(card); }
            if ("A".equals(tr) || "C".equals(tr)) { wh.append(" AND c.tr_type = ?"); a.add(tr); }
            String where = wh.toString();

            // 카드사별 (매장마다 수수료율이 달라 매장 · 카드사로 묶어 계산한 뒤 합침)
            Map<String, Object[]> by = new TreeMap<>();
            final BigDecimal[] tot = new BigDecimal[]{BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO};
            final long[] cnt = new long[2];
            jdbc.query("SELECT c.shop_no, " + CNM + " AS cnm, SUM(CASE WHEN c.tr_type = 'A' THEN 1 ELSE 0 END), SUM(CASE WHEN c.tr_type = 'A' THEN c.amt ELSE 0 END), " +
                    "SUM(CASE WHEN c.tr_type = 'C' THEN 1 ELSE 0 END), SUM(CASE WHEN c.tr_type = 'C' THEN c.amt ELSE 0 END) FROM st_card c" + where + " GROUP BY c.shop_no, cnm",
                    (RowCallbackHandler) rs -> {
                        String nm = rs.getString(2);
                        BigDecimal ap = nz0(rs.getBigDecimal(4)), cx = nz0(rs.getBigDecimal(6)), net = ap.subtract(cx);
                        BigDecimal rate = fee.rate(rs.getString(1), nm);
                        BigDecimal fe = net.multiply(rate).divide(new BigDecimal(100), 0, RoundingMode.HALF_UP);
                        Object[] r = by.get(nm);
                        if (r == null) by.put(nm, r = new Object[]{nm, 0L, BigDecimal.ZERO, 0L, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO});
                        r[1] = (Long) r[1] + rs.getLong(3);
                        r[2] = ((BigDecimal) r[2]).add(ap);
                        r[3] = (Long) r[3] + rs.getLong(5);
                        r[4] = ((BigDecimal) r[4]).add(cx);
                        r[5] = ((BigDecimal) r[5]).add(net);
                        r[6] = ((BigDecimal) r[6]).add(fe);
                        cnt[0] += rs.getLong(3);
                        cnt[1] += rs.getLong(5);
                        tot[0] = tot[0].add(ap); tot[1] = tot[1].add(cx); tot[2] = tot[2].add(net); tot[3] = tot[3].add(fe);
                    }, a.toArray());
            List<List<Object>> cards = new ArrayList<>();
            for (Object[] r : by.values()) {
                BigDecimal net = (BigDecimal) r[5], fe = (BigDecimal) r[6];
                BigDecimal rate = net.signum() == 0 ? BigDecimal.ZERO : fe.multiply(new BigDecimal(100)).divide(net, 2, RoundingMode.HALF_UP);
                cards.add(Arrays.<Object>asList(r[0], r[1], r[2], r[3], r[4], net, rate, fe, net.subtract(fe)));
            }
            cards.sort((x, y) -> ((BigDecimal) y.get(5)).compareTo((BigDecimal) x.get(5)));
            out.put("cards", cards);
            BigDecimal dep = tot[2].subtract(tot[3]);
            // 같은 기간 POS 매출 중 카드 비율
            List<Object> a2 = new ArrayList<Object>(Arrays.asList(f.d1, f.d2));
            BigDecimal sales = jdbc.queryForObject("SELECT SUM(h.sale_amt) FROM sale_h h WHERE h.sale_date BETWEEN ? AND ? AND " + inList("h.shop_no", f.shops, a2), BigDecimal.class, a2.toArray());
            out.put("kpi", PosJson.map("apprCnt", cnt[0], "appr", tot[0], "cxlCnt", cnt[1], "cxl", tot[1], "net", tot[2], "fee", tot[3], "dep", dep,
                    "sales", nz0(sales), "feeRate", tot[2].signum() == 0 ? BigDecimal.ZERO : tot[3].multiply(new BigDecimal(100)).divide(tot[2], 2, RoundingMode.HALF_UP)));

            // 일별 승인 · 취소
            out.put("daily", jdbc.query("SELECT c.appr_date, SUM(CASE WHEN c.tr_type = 'A' THEN c.amt ELSE 0 END), SUM(CASE WHEN c.tr_type = 'C' THEN c.amt ELSE 0 END) " +
                    "FROM st_card c" + where + " GROUP BY c.appr_date ORDER BY c.appr_date",
                    (rs, i) -> Arrays.<Object>asList(String.valueOf(rs.getDate(1)), rs.getBigDecimal(2), rs.getBigDecimal(3)), a.toArray()));

            // 보는 방법 (카드사별 말고)
            String vs = null;
            String[] hd = null;
            int[] num = null;
            switch (view) {
                case "daily":
                    vs = "SELECT c.appr_date, SUM(CASE WHEN c.tr_type = 'A' THEN 1 ELSE 0 END), SUM(CASE WHEN c.tr_type = 'A' THEN c.amt ELSE 0 END), " +
                         "SUM(CASE WHEN c.tr_type = 'C' THEN 1 ELSE 0 END), SUM(CASE WHEN c.tr_type = 'C' THEN c.amt ELSE 0 END), SUM(" + SAMT + ") FROM st_card c" + where +
                         " GROUP BY c.appr_date ORDER BY c.appr_date DESC";
                    hd = new String[]{"날짜", "승인 건수", "승인", "취소 건수", "취소", "순 금액"}; num = new int[]{0, 1, 1, 1, 1, 1};
                    break;
                case "shop":
                    vs = "SELECT CONCAT(c.shop_no, ' ', IFNULL(MAX(s.shop_nm), '')), SUM(CASE WHEN c.tr_type = 'A' THEN 1 ELSE 0 END), SUM(CASE WHEN c.tr_type = 'A' THEN c.amt ELSE 0 END), " +
                         "SUM(CASE WHEN c.tr_type = 'C' THEN c.amt ELSE 0 END), SUM(" + SAMT + "), SUM(CASE WHEN c.sale_no IS NULL AND c.tr_type = 'A' THEN 1 ELSE 0 END) " +
                         "FROM st_card c LEFT JOIN pos_shop s ON s.shop_no = c.shop_no" + where + " GROUP BY c.shop_no ORDER BY SUM(" + SAMT + ") DESC";
                    hd = new String[]{"매장", "승인 건수", "승인", "취소", "순 금액", "영수증 없는 승인"}; num = new int[]{0, 1, 1, 1, 1, 1};
                    break;
                case "hour":
                    vs = "SELECT CONCAT(LPAD(HOUR(c.appr_dt), 2, '0'), '시'), SUM(CASE WHEN c.tr_type = 'A' THEN 1 ELSE 0 END), SUM(" + SAMT + ") FROM st_card c" + where + " GROUP BY 1 ORDER BY 1";
                    hd = new String[]{"시간", "승인 건수", "순 금액"}; num = new int[]{0, 1, 1};
                    break;
                case "inst":
                    vs = "SELECT CASE WHEN c.inst_mon <= 1 THEN '일시불' ELSE CONCAT(LPAD(c.inst_mon, 2, '0'), '개월') END, SUM(CASE WHEN c.tr_type = 'A' THEN 1 ELSE 0 END), SUM(" + SAMT + ") " +
                         "FROM st_card c" + where + " GROUP BY 1 ORDER BY 1";
                    hd = new String[]{"할부", "승인 건수", "순 금액"}; num = new int[]{0, 1, 1};
                    break;
                case "input":
                    vs = "SELECT CASE c.input_type WHEN 'V' THEN 'POS 연동 (VAN)' WHEN 'M' THEN '단말기 승인 (손으로 입력)' ELSE '기타' END, SUM(CASE WHEN c.tr_type = 'A' THEN 1 ELSE 0 END), " +
                         "SUM(" + SAMT + "), SUM(CASE WHEN c.sale_no IS NULL AND c.tr_type = 'A' THEN 1 ELSE 0 END) FROM st_card c" + where + " GROUP BY 1 ORDER BY 1";
                    hd = new String[]{"승인 방식", "승인 건수", "순 금액", "영수증 없는 승인"}; num = new int[]{0, 1, 1, 1};
                    break;
                case "easy":
                    vs = "SELECT CASE c.pay_type WHEN 'CD' THEN '신용 · 체크카드' WHEN 'UP' THEN '은련' WHEN 'WC' THEN '위챗페이' WHEN 'AL' THEN '알리페이' ELSE '간편결제' END, " +
                         "SUM(CASE WHEN c.tr_type = 'A' THEN 1 ELSE 0 END), SUM(" + SAMT + ") FROM st_card c" + where + " GROUP BY 1 ORDER BY SUM(" + SAMT + ") DESC";
                    hd = new String[]{"결제 종류", "승인 건수", "순 금액"}; num = new int[]{0, 1, 1};
                    break;
                default:
            }
            if (vs != null) out.put("table", tbl(vs, a, hd, num));

            // POS 매출 ↔ 카드 승인 맞춰보기 (날짜 · 매장)
            Map<String, Object[]> rc = new TreeMap<>(Comparator.reverseOrder());
            List<Object> a3 = new ArrayList<Object>(Arrays.asList(f.d1, f.d2));
            String s3 = inList("h.shop_no", f.shops, a3);
            jdbc.query("SELECT h.sale_date, h.shop_no, SUM(p.amt) FROM sale_pay p JOIN sale_h h ON h.shop_no = p.shop_no AND h.sale_no = p.sale_no " +
                    "WHERE p.pay_type IN " + pos_stat_Controller.CARD_PAY + " AND h.sale_date BETWEEN ? AND ? AND " + s3 + " GROUP BY h.sale_date, h.shop_no",
                    (RowCallbackHandler) rs -> rcRow(rc, w, rs.getDate(1), rs.getString(2))[2] = nz0(rs.getBigDecimal(3)), a3.toArray());
            List<Object> a4 = new ArrayList<Object>(Arrays.asList(f.d1, f.d2));
            String s4 = inList("c.shop_no", f.shops, a4);
            jdbc.query("SELECT c.appr_date, c.shop_no, SUM(" + SAMT + "), SUM(CASE WHEN c.sale_no IS NULL AND c.tr_type = 'A' AND IFNULL(c.status, 'A') <> 'X' THEN 1 ELSE 0 END), " +
                    "SUM(CASE WHEN c.tr_type = 'C' AND c.org_appr_id IS NULL THEN 1 ELSE 0 END) FROM st_card c " +
                    "WHERE c.appr_date BETWEEN ? AND ? AND " + NOTEST + " AND " + s4 + " GROUP BY c.appr_date, c.shop_no",
                    (RowCallbackHandler) rs -> {
                        Object[] r = rcRow(rc, w, rs.getDate(1), rs.getString(2));
                        r[3] = nz0(rs.getBigDecimal(3));
                        r[5] = rs.getLong(4);
                        r[6] = rs.getLong(5);
                    }, a4.toArray());
            List<List<Object>> recon = new ArrayList<>();
            int diffDays = 0;
            for (Object[] r : rc.values()) {
                BigDecimal d = ((BigDecimal) r[3]).subtract((BigDecimal) r[2]);
                if (d.signum() != 0) diffDays++;
                if ("Y".equals(diffOnly) && d.signum() == 0) continue;
                String why = d.signum() == 0 ? "" : (Long) r[5] > 0 ? "영수증 없는 승인 " + r[5] + "건" : d.signum() < 0 ? "카드 취소 · 승인이 POS 에만 있음" : "POS 에 없는 승인";
                if (recon.size() < 200) recon.add(Arrays.<Object>asList(r[0], r[1], r[2], r[3], d, why));
            }
            out.put("recon", recon);
            out.put("diffDays", diffDays);

            // 입금 예정 (오늘부터 7일) : 최근 15일 승인에 카드사별 입금일 (영업일) 을 더함
            LocalDate today = LocalDate.now(KST);
            Map<String, Object[]> dp = new TreeMap<>();
            List<Object> a5 = new ArrayList<Object>(Collections.singletonList(Date.valueOf(today.minusDays(15))));
            String s5 = inList("c.shop_no", f.shops, a5);
            jdbc.query("SELECT c.appr_date, c.shop_no, " + CNM + " AS cnm, COUNT(*), SUM(" + SAMT + ") FROM st_card c WHERE c.appr_date >= ? AND " + NOTEST + " AND " + s5 +
                    " GROUP BY c.appr_date, c.shop_no, cnm", (RowCallbackHandler) rs -> {
                LocalDate pay = addBiz(rs.getDate(1).toLocalDate(), fee.days(rs.getString(2), rs.getString(3)));
                if (pay.isBefore(today) || pay.isAfter(today.plusDays(7))) return;
                BigDecimal net = nz0(rs.getBigDecimal(5));
                BigDecimal fe = net.multiply(fee.rate(rs.getString(2), rs.getString(3))).divide(new BigDecimal(100), 0, RoundingMode.HALF_UP);
                String k = pay + "|" + rs.getString(3);
                Object[] r = dp.get(k);
                if (r == null) dp.put(k, r = new Object[]{pay.toString() + " (" + "월화수목금토일".charAt(pay.getDayOfWeek().getValue() - 1) + ")", rs.getString(3), 0L, BigDecimal.ZERO});
                r[2] = (Long) r[2] + rs.getLong(4);
                r[3] = ((BigDecimal) r[3]).add(net.subtract(fe));
            }, a5.toArray());
            List<List<Object>> deps = new ArrayList<>();
            for (Object[] r : dp.values()) deps.add(Arrays.asList(r));
            out.put("deposit", deps);

            // 승인 내역 (50 줄씩)
            List<Object> a6 = new ArrayList<>(a);
            String w6 = where;
            String qq = q.replaceAll("[^0-9]", "");
            if (!qq.isEmpty()) {
                w6 += " AND (c.appr_no = ? OR c.card_no LIKE ?)";
                a6.add(qq);
                a6.add("%" + (qq.length() > 4 ? qq.substring(qq.length() - 4) : qq));
            }
            Integer total = jdbc.queryForObject("SELECT COUNT(*) FROM st_card c" + w6, Integer.class, a6.toArray());
            out.put("total", total);
            int pg = Math.max(0, page);
            out.put("list", jdbc.query("SELECT DATE_FORMAT(c.appr_dt, '%m-%d %H:%i:%s'), IFNULL(s.shop_nm, c.shop_no), IFNULL(c.sale_no, ''), " + CNM + ", IFNULL(c.card_no, ''), " +
                    "c.inst_mon, IFNULL(c.appr_no, ''), " + SAMT + ", c.tr_type, IFNULL(c.input_type, ''), IFNULL(c.status, '') FROM st_card c LEFT JOIN pos_shop s ON s.shop_no = c.shop_no" + w6 +
                    " ORDER BY c.appr_dt DESC LIMIT 50 OFFSET " + (pg * 50), (rs, i) -> {
                List<Object> r = new ArrayList<>();
                for (int k = 1; k <= 11; k++) r.add(k == 6 ? (Object) rs.getInt(k) : k == 8 ? rs.getBigDecimal(k) : rs.getString(k));
                return r;
            }, a6.toArray()));
            out.put("page", pg);
            // 카드사 이름 목록 (고르기용)
            out.put("cardNames", new ArrayList<>(by.keySet()));
            out.put("fees", fee.list());
            out.put("ok", 1);
            json(res, 200, out);
        } catch (Denied e) {
            err(res, e);
        } catch (org.springframework.dao.DataAccessException e) {
            err(res, e);
        }
    }

    Object[] rcRow(Map<String, Object[]> rc, Who w, Date d, String shop) {
        String k = d + "|" + shop;
        Object[] r = rc.get(k);
        if (r == null) rc.put(k, r = new Object[]{String.valueOf(d), w.shopNm.containsKey(shop) ? w.shopNm.get(shop) : shop, BigDecimal.ZERO, BigDecimal.ZERO, null, 0L, 0L});
        return r;
    }

    static LocalDate addBiz(LocalDate d, int n) {
        LocalDate x = d;
        int k = 0;
        while (k < n) {
            x = x.plusDays(1);
            if (x.getDayOfWeek() != DayOfWeek.SATURDAY && x.getDayOfWeek() != DayOfWeek.SUNDAY) k++;
        }
        return x;
    }

    /** 수수료율 : (매장, 카드사) → (매장, *) → (*, 카드사) → (*, *) */
    final class Fee {
        final Map<String, BigDecimal> rate = new HashMap<>();
        final Map<String, Integer> days = new HashMap<>();
        final List<List<Object>> rows = new ArrayList<>();
        Fee() {
            try {
                jdbc.query("SELECT shop_no, card_nm, rate, pay_days FROM st_card_fee ORDER BY shop_no, card_nm", (RowCallbackHandler) rs -> {
                    rate.put(rs.getString(1) + "|" + rs.getString(2), rs.getBigDecimal(3));
                    days.put(rs.getString(1) + "|" + rs.getString(2), rs.getInt(4));
                    rows.add(Arrays.<Object>asList(rs.getString(1), rs.getString(2), rs.getBigDecimal(3), rs.getInt(4)));
                });
            } catch (Exception ignored) { }
        }
        String key(String shop, String card) {
            for (String k : new String[]{shop + "|" + card, shop + "|*", "*|" + card, "*|*"}) if (rate.containsKey(k)) return k;
            return null;
        }
        BigDecimal rate(String shop, String card) { String k = key(shop, card); return k == null ? new BigDecimal("1.5") : rate.get(k); }
        int days(String shop, String card) { String k = key(shop, card); return k == null ? 2 : days.get(k); }
        List<List<Object>> list() { return rows; }
    }

    /** 카드 수수료율 고치기 (본사) : del=Y 면 지움 */
    @PostMapping("/stat/card_fee")
    public void cardFee(@RequestParam(value = "shop", defaultValue = "*") String shop, @RequestParam(value = "card", defaultValue = "*") String card,
                        @RequestParam(value = "rate", defaultValue = "") String rate, @RequestParam(value = "days", defaultValue = "2") int days,
                        @RequestParam(value = "del", defaultValue = "") String del, HttpServletRequest req, HttpServletResponse res) throws IOException {
        Who w = api(req, res, true);
        if (w == null) return;
        if (!w.hq()) { json(res, 403, PosJson.map("ok", 0, "err", "본사 아이디만 바꿀 수 있습니다")); return; }
        shop = clean(shop).isEmpty() ? "*" : cut(clean(shop), 6);
        card = clean(card).isEmpty() ? "*" : cut(clean(card), 30);
        if ("Y".equals(del)) {
            if ("*".equals(shop) && "*".equals(card)) { json(res, 200, PosJson.map("ok", 0, "err", "기본 수수료율은 지울 수 없습니다")); return; }
            jdbc.update("DELETE FROM st_card_fee WHERE shop_no = ? AND card_nm = ?", shop, card);
        } else {
            BigDecimal r;
            try { r = new BigDecimal(rate.trim()); } catch (Exception e) { json(res, 200, PosJson.map("ok", 0, "err", "수수료율을 숫자로 넣어 주세요 (예: 1.5)")); return; }
            if (r.signum() < 0 || r.compareTo(new BigDecimal(10)) > 0 || days < 0 || days > 30) { json(res, 200, PosJson.map("ok", 0, "err", "수수료율 0~10%, 입금일 0~30일")); return; }
            jdbc.update("INSERT INTO st_card_fee (shop_no, card_nm, rate, pay_days) VALUES (?,?,?,?) ON DUPLICATE KEY UPDATE rate = VALUES(rate), pay_days = VALUES(pay_days)",
                    shop, card, r, days);
        }
        logAct(w.id, "ACCT", "카드 수수료 " + shop + " " + card + " " + rate, req);
        json(res, 200, PosJson.map("ok", 1));
    }

    // ================================================================== 매입
    @GetMapping("/stat/purchase.json")
    public void purchaseJson(@RequestParam(value = "from", defaultValue = "") String from, @RequestParam(value = "to", defaultValue = "") String to,
                             @RequestParam(value = "shop", defaultValue = "") String shop, @RequestParam(value = "view", defaultValue = "vendor") String view,
                             HttpServletRequest req, HttpServletResponse res) throws IOException {
        Who w = api(req, res, false);
        if (w == null) return;
        try {
            F f = filter(w, from, to, shop);
            Map<String, Object> out = new LinkedHashMap<>();
            List<Object> a = new ArrayList<Object>(Arrays.asList(f.d1, f.d2));
            String sw = inList("h.shop_no", f.shops, a);
            String where = " WHERE h.status = 'N' AND h.in_dt BETWEEN ? AND ? AND " + sw;
            Map<String, Object> k = jdbc.queryForMap("SELECT COUNT(*) AS cnt, SUM(h.supply_amt) AS supply, SUM(h.vat_amt) AS vat, SUM(h.in_amt) AS amt FROM st_in_h h" + where, a.toArray());
            List<Object> ap = new ArrayList<Object>(Arrays.asList(f.d1, f.d2));
            BigDecimal paid = jdbc.queryForObject("SELECT SUM(h.amt) FROM st_vendor_pay h WHERE h.pay_dt BETWEEN ? AND ? AND " + inList("h.shop_no", f.shops, ap), BigDecimal.class, ap.toArray());
            // 거래처별 : 기간 매입 + 지금 미지급 (st_vendor.mijigb = 시작 잔액 + 모든 매입 - 모든 지급 - 할인)
            List<Object> av = new ArrayList<Object>(Arrays.asList(f.d1, f.d2, f.d1, f.d2));
            String sv = inList("v.shop_no", f.shops, av);
            String vq = "SELECT x.vendor_nm, SUM(x.cnt) AS cnt, SUM(x.amt) AS amt, SUM(x.bal) AS bal FROM (SELECT v.vendor_nm, " +
                    "(SELECT COUNT(*) FROM st_in_h h WHERE h.shop_no = v.shop_no AND h.vendor_cd = v.vendor_cd AND h.status = 'N' AND h.in_dt BETWEEN ? AND ?) AS cnt, " +
                    "(SELECT IFNULL(SUM(h.in_amt), 0) FROM st_in_h h WHERE h.shop_no = v.shop_no AND h.vendor_cd = v.vendor_cd AND h.status = 'N' AND h.in_dt BETWEEN ? AND ?) AS amt, " +
                    vendorBal() + " AS bal " +
                    "FROM st_vendor v WHERE " + sv + ") x GROUP BY x.vendor_nm HAVING SUM(x.cnt) > 0 OR SUM(x.bal) <> 0 ORDER BY SUM(x.amt) DESC, SUM(x.bal) DESC";
            List<List<Object>> vend = jdbc.query(vq, (rs, i) -> Arrays.<Object>asList(rs.getString(1), rs.getLong(2), nz0(rs.getBigDecimal(3)), nz0(rs.getBigDecimal(4))), av.toArray());
            BigDecimal unpaid = BigDecimal.ZERO;
            for (List<Object> r : vend) unpaid = unpaid.add((BigDecimal) r.get(3));
            out.put("kpi", PosJson.map("cnt", k.get("cnt"), "supply", nz0((BigDecimal) k.get("supply")), "vat", nz0((BigDecimal) k.get("vat")),
                    "amt", nz0((BigDecimal) k.get("amt")), "paid", nz0(paid), "unpaid", unpaid));
            out.put("vendors", vend);
            out.put("daily", jdbc.query("SELECT h.in_dt, SUM(h.in_amt) FROM st_in_h h" + where + " GROUP BY h.in_dt ORDER BY h.in_dt",
                    (rs, i) -> Arrays.<Object>asList(String.valueOf(rs.getDate(1)), rs.getBigDecimal(2)), a.toArray()));
            out.put("slips", jdbc.query("SELECT h.in_dt, IFNULL(s.shop_nm, h.shop_no), h.in_no, IFNULL(v.vendor_nm, h.vendor_cd), " +
                    "(SELECT COUNT(*) FROM st_in_d d WHERE d.shop_no = h.shop_no AND d.in_no = h.in_no), " +
                    "(SELECT IFNULL(SUM(d.qty), 0) FROM st_in_d d WHERE d.shop_no = h.shop_no AND d.in_no = h.in_no), h.in_amt " +
                    "FROM st_in_h h LEFT JOIN pos_shop s ON s.shop_no = h.shop_no LEFT JOIN st_vendor v ON v.shop_no = h.shop_no AND v.vendor_cd = h.vendor_cd" + where +
                    " ORDER BY h.in_dt DESC, h.in_no DESC LIMIT 30",
                    (rs, i) -> Arrays.<Object>asList(String.valueOf(rs.getDate(1)), rs.getString(2), rs.getString(3), rs.getString(4), rs.getLong(5), rs.getLong(6), rs.getBigDecimal(7)), a.toArray()));
            if ("item".equals(view)) {
                out.put("table", tbl("SELECT d.item_cd, IFNULL(MAX(i.item_nm), ''), SUM(d.qty), SUM(d.amt), ROUND(SUM(d.amt) / NULLIF(SUM(d.qty), 0)) FROM st_in_d d " +
                        "JOIN st_in_h h ON h.shop_no = d.shop_no AND h.in_no = d.in_no LEFT JOIN st_item i ON i.shop_no = d.shop_no AND i.item_cd = d.item_cd" + where +
                        " GROUP BY d.item_cd ORDER BY SUM(d.amt) DESC LIMIT 300", a, new String[]{"바코드", "상품명", "수량", "금액", "평균 단가"}, new int[]{0, 0, 1, 1, 2}));
            } else if ("shop".equals(view)) {
                out.put("table", tbl("SELECT CONCAT(h.shop_no, ' ', IFNULL(MAX(s.shop_nm), '')), COUNT(*), SUM(h.supply_amt), SUM(h.vat_amt), SUM(h.in_amt) FROM st_in_h h " +
                        "LEFT JOIN pos_shop s ON s.shop_no = h.shop_no" + where + " GROUP BY h.shop_no ORDER BY SUM(h.in_amt) DESC", a,
                        new String[]{"매장", "전표", "공급가", "부가세", "합계"}, new int[]{0, 1, 1, 1, 1}));
            } else if ("daily".equals(view)) {
                out.put("table", tbl("SELECT h.in_dt, COUNT(*), SUM(h.supply_amt), SUM(h.vat_amt), SUM(h.in_amt) FROM st_in_h h" + where + " GROUP BY h.in_dt ORDER BY h.in_dt DESC", a,
                        new String[]{"날짜", "전표", "공급가", "부가세", "합계"}, new int[]{0, 1, 1, 1, 1}));
            }
            out.put("ok", 1);
            json(res, 200, out);
        } catch (Denied e) {
            err(res, e);
        } catch (org.springframework.dao.DataAccessException e) {
            err(res, e);
        }
    }

    // ================================================================== 재고
    @GetMapping("/stat/stock.json")
    public void stockJson(@RequestParam(value = "shop", defaultValue = "") String shop, @RequestParam(value = "q", defaultValue = "") String q,
                          @RequestParam(value = "filter", defaultValue = "all") String filt, HttpServletRequest req, HttpServletResponse res) throws IOException {
        Who w = api(req, res, false);
        if (w == null) return;
        try {
            F f = filter(w, "", "", shop);
            Map<String, Object> out = new LinkedHashMap<>();
            Date d90 = Date.valueOf(LocalDate.now(KST).minusDays(90));
            String prod = " AND i.sale_yn = 'Y' AND IFNULL(i.item_kind, 'P') NOT IN ('S','O')";
            String slow = "NOT EXISTS (SELECT 1 FROM sale_d d JOIN sale_h h ON h.shop_no = d.shop_no AND h.sale_no = d.sale_no WHERE d.shop_no = k.shop_no AND d.item_cd = k.item_cd AND h.sale_date >= ?)";
            List<Object> a = new ArrayList<Object>(Collections.singletonList(d90));
            String sw = inList("k.shop_no", f.shops, a);
            Map<String, Object> kp = jdbc.queryForMap("SELECT COUNT(DISTINCT k.item_cd) AS items, SUM(CASE WHEN k.qty > 0 THEN k.qty ELSE 0 END) AS qty, " +
                    "SUM(CASE WHEN k.qty > 0 THEN k.qty * i.cost ELSE 0 END) AS cost, SUM(CASE WHEN k.qty > 0 THEN k.qty * i.price ELSE 0 END) AS price, " +
                    "SUM(CASE WHEN k.qty <= 0 THEN 1 ELSE 0 END) AS outs, SUM(CASE WHEN k.qty BETWEEN 1 AND 2 THEN 1 ELSE 0 END) AS low, " +
                    "SUM(CASE WHEN k.qty > 0 AND " + slow + " THEN 1 ELSE 0 END) AS slow " +
                    "FROM st_stock k JOIN st_item i ON i.shop_no = k.shop_no AND i.item_cd = k.item_cd WHERE 1 = 1" + prod + " AND " + sw,
                    a.toArray());
            out.put("kpi", kp);
            // 목록 (상품별, 여러 매장이면 합계)
            List<Object> b = new ArrayList<>();
            StringBuilder wh = new StringBuilder(" WHERE 1 = 1" + prod + " AND " + inList("k.shop_no", f.shops, b));
            String qq = clean(q);
            if (!qq.isEmpty()) {
                wh.append(" AND (k.item_cd = ? OR i.item_nm LIKE ? OR i.brand_cd = ?)");
                b.add(qq); b.add("%" + qq.replace("%", "") + "%"); b.add(qq);
            }
            String having = "";
            switch (filt) {
                case "out": having = " HAVING MIN(k.qty) <= 0"; break;
                case "low": having = " HAVING MIN(k.qty) BETWEEN 1 AND 2"; break;
                case "slow":
                    wh.append(" AND k.qty > 0 AND ").append(slow);
                    b.add(d90);
                    break;
                default:
            }
            // 브랜드별 : 브랜드 · 재고 · 매입가 금액 (입고가 × 재고) · 정가 금액 (정가 × 재고) · 판매가 금액 (판매가 × 재고)
            //   정가 = st_item.list_price (add_item_list_price.sql 전이면 매장이 올린 원본 sync_row 에서), 브랜드 이름은 sync_row 에서
            if ("brand".equals(filt)) {
                final boolean hlp = hasItemLp();
                List<Object[]> its = jdbc.query("SELECT k.shop_no, k.item_cd, IFNULL(i.brand_cd, ''), k.qty, IFNULL(i.cost, 0), IFNULL(i.price, 0), " +
                        (hlp ? "IFNULL(i.list_price, 0)" : "0") + " FROM st_stock k JOIN st_item i ON i.shop_no = k.shop_no AND i.item_cd = k.item_cd" + wh,
                        (rs, i) -> new Object[]{rs.getString(1), rs.getString(2), rs.getString(3), rs.getLong(4), rs.getBigDecimal(5), rs.getBigDecimal(6), rs.getBigDecimal(7)}, b.toArray());
                Map<String, BigDecimal> lp = new HashMap<>();
                Map<String, String> bn = new HashMap<>();
                if (hlp) for (Object[] x : its) if (((BigDecimal) x[6]).signum() != 0) lp.put(x[0] + "|" + x[1], (BigDecimal) x[6]);
                try {
                    List<Object> la = new ArrayList<>();
                    if (!hlp) jdbc.query("SELECT shop_no, row_key, JSON_UNQUOTE(JSON_EXTRACT(data, '$.list_price')) FROM sync_row WHERE " + inList("shop_no", f.shops, la) +
                            " AND tbl = 'tb_item' AND del_yn = 'N'", (org.springframework.jdbc.core.RowCallbackHandler) rs -> {
                                String v = rs.getString(3);
                                if (v == null || v.isEmpty() || "null".equals(v)) return;
                                try { lp.put(rs.getString(1) + "|" + rs.getString(2), new BigDecimal(v)); } catch (NumberFormatException ignored) { }
                            }, la.toArray());
                    List<Object> ba = new ArrayList<>();
                    jdbc.query("SELECT JSON_UNQUOTE(JSON_EXTRACT(data, '$.brand_cd')), JSON_UNQUOTE(JSON_EXTRACT(data, '$.brand_nm')) FROM sync_row WHERE " +
                            inList("shop_no", f.shops, ba) + " AND tbl = 'tb_brand' AND del_yn = 'N'", (org.springframework.jdbc.core.RowCallbackHandler) rs -> {
                                String v = rs.getString(2);
                                if (v != null && !v.isEmpty() && !"null".equals(v)) bn.putIfAbsent(rs.getString(1), v);
                            }, ba.toArray());
                } catch (org.springframework.dao.DataAccessException ignored) { }
                Map<String, Object[]> agg = new LinkedHashMap<>();   // 브랜드 코드 → [재고, 매입가, 정가, 판매가]
                for (Object[] x : its) {
                    String bc = (String) x[2];
                    long q2 = (Long) x[3];
                    BigDecimal qd = BigDecimal.valueOf(q2);
                    BigDecimal l = lp.get(x[0] + "|" + x[1]);
                    Object[] a2 = agg.computeIfAbsent(bc, k2 -> new Object[]{0L, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO});
                    a2[0] = (Long) a2[0] + q2;
                    a2[1] = ((BigDecimal) a2[1]).add(qd.multiply((BigDecimal) x[4]));
                    if (l != null) a2[2] = ((BigDecimal) a2[2]).add(qd.multiply(l));
                    a2[3] = ((BigDecimal) a2[3]).add(qd.multiply((BigDecimal) x[5]));
                }
                List<List<Object>> brs = new ArrayList<>();
                for (Map.Entry<String, Object[]> e2 : agg.entrySet()) {
                    String bc = e2.getKey();
                    Object[] a2 = e2.getValue();
                    brs.add(Arrays.<Object>asList(bc, bc.isEmpty() ? "(브랜드 없음)" : bn.getOrDefault(bc, bc), a2[0], a2[1], a2[2], a2[3]));
                }
                brs.sort((p1, p2) -> ((BigDecimal) p2.get(3)).compareTo((BigDecimal) p1.get(3)));
                out.put("brands", brs);
                out.put("multi", f.shops.size() > 1);
                out.put("ok", 1);
                json(res, 200, out);
                return;
            }
            String order = "value".equals(filt) ? "SUM(CASE WHEN k.qty > 0 THEN k.qty * i.cost ELSE 0 END) DESC" : "slow".equals(filt) ? "SUM(k.qty * i.cost) DESC" : "MIN(k.qty), MAX(i.item_nm)";
            // 줄 = [브랜드, 바코드, 상품명, 정가, 판매가, 입고가, 재고, 재고금액 (재고 × 입고가), 품절 매장, 매장 수, 변경시간]
            //   정가 = st_item.list_price (add_item_list_price.sql 전이면 매장이 올린 원본 sync_row 에서), 브랜드 이름 (tb_brand) 은 sync_row 에서
            final boolean hlp = hasItemLp();
            List<List<Object>> list = jdbc.query("SELECT k.item_cd, MAX(i.item_nm), MAX(IFNULL(i.brand_cd, '')), SUM(k.qty), MAX(i.price), MAX(i.cost), SUM(k.qty * IFNULL(i.cost, 0)), " +
                    "SUM(CASE WHEN k.qty <= 0 THEN 1 ELSE 0 END), COUNT(*), DATE_FORMAT(MAX(k.upd_dt), '%Y-%m-%d %H:%i'), " + (hlp ? "MAX(IFNULL(i.list_price, 0))" : "0") + " FROM st_stock k JOIN st_item i ON i.shop_no = k.shop_no AND i.item_cd = k.item_cd" +
                    wh + " GROUP BY k.item_cd" + having + " ORDER BY " + order + " LIMIT 300",
                    (rs, i) -> Arrays.<Object>asList(rs.getString(1), rs.getString(2), rs.getString(3), rs.getLong(4), rs.getBigDecimal(5), rs.getBigDecimal(6),
                            rs.getBigDecimal(7), rs.getLong(8), rs.getLong(9), rs.getString(10), rs.getBigDecimal(11)), b.toArray());
            Map<String, BigDecimal> lp = new HashMap<>();
            Map<String, String> bn = new HashMap<>();
            if (hlp) for (List<Object> r : list) if (r.get(10) != null && ((BigDecimal) r.get(10)).signum() != 0) lp.put(String.valueOf(r.get(0)), (BigDecimal) r.get(10));
            if (!list.isEmpty()) {
                try {
                    List<Object> la = new ArrayList<>();
                    String lsw = inList("shop_no", f.shops, la);
                    StringBuilder in = new StringBuilder();
                    for (List<Object> r : list) { in.append(in.length() == 0 ? "?" : ",?"); la.add(r.get(0)); }
                    if (!hlp) jdbc.query("SELECT row_key, JSON_UNQUOTE(JSON_EXTRACT(data, '$.list_price')) FROM sync_row WHERE " + lsw + " AND tbl = 'tb_item' AND del_yn = 'N' AND row_key IN (" + in + ")",
                            (org.springframework.jdbc.core.RowCallbackHandler) rs -> {
                                String v = rs.getString(2);
                                if (v == null || v.isEmpty() || "null".equals(v)) return;
                                try { BigDecimal x = new BigDecimal(v); lp.merge(rs.getString(1), x, BigDecimal::max); } catch (NumberFormatException ignored) { }
                            }, la.toArray());
                    List<Object> ba = new ArrayList<>();
                    jdbc.query("SELECT JSON_UNQUOTE(JSON_EXTRACT(data, '$.brand_cd')), JSON_UNQUOTE(JSON_EXTRACT(data, '$.brand_nm')) FROM sync_row WHERE " +
                            inList("shop_no", f.shops, ba) + " AND tbl = 'tb_brand' AND del_yn = 'N'",
                            (org.springframework.jdbc.core.RowCallbackHandler) rs -> {
                                String v = rs.getString(2);
                                if (v != null && !v.isEmpty() && !"null".equals(v)) bn.putIfAbsent(rs.getString(1), v);
                            }, ba.toArray());
                } catch (org.springframework.dao.DataAccessException ignored) { }
            }
            List<List<Object>> rows = new ArrayList<>();
            for (List<Object> r : list) {
                String bc = String.valueOf(r.get(2));
                rows.add(Arrays.<Object>asList(bn.getOrDefault(bc, bc), r.get(0), r.get(1), lp.get(String.valueOf(r.get(0))), r.get(4), r.get(5), r.get(3), r.get(6),
                        r.get(7), r.get(8), r.get(9)));
            }
            out.put("list", rows);
            out.put("multi", f.shops.size() > 1);
            out.put("ok", 1);
            json(res, 200, out);
        } catch (Denied e) {
            err(res, e);
        } catch (org.springframework.dao.DataAccessException e) {
            err(res, e);
        }
    }

    /** 재고 브랜드별 → 오른쪽 상세 : 그 브랜드 상품의 매장 · 바코드 · 제품명 · 매입가 (입고가) · 재고 (재고 0 은 뺌) */
    @GetMapping("/stat/stock_brand.json")
    public void stockBrand(@RequestParam(value = "brand", defaultValue = "") String brand, @RequestParam(value = "shop", defaultValue = "") String shop,
                           HttpServletRequest req, HttpServletResponse res) throws IOException {
        Who w = api(req, res, false);
        if (w == null) return;
        try {
            F f = filter(w, "", "", shop);
            List<Object> a = new ArrayList<Object>(Collections.singletonList(brand));
            String sw = inList("k.shop_no", f.shops, a);
            List<List<Object>> rows = jdbc.query("SELECT IFNULL(s.shop_nm, k.shop_no), k.item_cd, i.item_nm, i.cost, k.qty FROM st_stock k " +
                    "JOIN st_item i ON i.shop_no = k.shop_no AND i.item_cd = k.item_cd LEFT JOIN pos_shop s ON s.shop_no = k.shop_no " +
                    "WHERE IFNULL(i.brand_cd, '') = ? AND " + sw + " AND i.sale_yn = 'Y' AND IFNULL(i.item_kind, 'P') NOT IN ('S','O') AND k.qty <> 0 " +
                    "ORDER BY k.shop_no, k.qty DESC, i.item_nm LIMIT 2000",
                    (rs, i) -> Arrays.<Object>asList(rs.getString(1), rs.getString(2), rs.getString(3), rs.getBigDecimal(4), rs.getLong(5)), a.toArray());
            json(res, 200, PosJson.map("ok", 1, "rows", rows));
        } catch (Denied e) {
            err(res, e);
        } catch (org.springframework.dao.DataAccessException e) {
            err(res, e);
        }
    }

    @GetMapping("/stat/stock_item.json")
    public void stockItem(@RequestParam("item") String item, HttpServletRequest req, HttpServletResponse res) throws IOException {
        Who w = api(req, res, false);
        if (w == null) return;
        try {
            List<Object> a = new ArrayList<Object>(Arrays.asList(Date.valueOf(LocalDate.now(KST).minusDays(30)), item));
            String sw = inList("s.shop_no", w.shops, a);
            a.add(item);
            List<List<Object>> rows = jdbc.query("SELECT s.shop_no, s.shop_nm, k.qty, DATE_FORMAT(k.upd_dt, '%m-%d %H:%i'), " +
                    "(SELECT IFNULL(SUM(d.qty), 0) FROM sale_d d JOIN sale_h h ON h.shop_no = d.shop_no AND h.sale_no = d.sale_no WHERE d.shop_no = s.shop_no AND d.item_cd = ? AND h.sale_date >= ?) " +
                    "FROM pos_shop s LEFT JOIN st_stock k ON k.shop_no = s.shop_no AND k.item_cd = ? WHERE " + sw + " ORDER BY s.shop_no",
                    (rs, i) -> Arrays.<Object>asList(rs.getString(1), rs.getString(2), rs.getObject(3) == null ? null : rs.getLong(3), rs.getString(4), rs.getLong(5)),
                    reorderItem(a));
            String nm = "";
            List<String> n = jdbc.queryForList("SELECT item_nm FROM st_item WHERE item_cd = ? LIMIT 1", String.class, item);
            if (!n.isEmpty()) nm = n.get(0);
            json(res, 200, PosJson.map("ok", 1, "item", item, "nm", nm, "rows", rows));
        } catch (org.springframework.dao.DataAccessException e) {
            err(res, e);
        }
    }

    /** a = [d30, item, shops..., item] → SQL 순서 [item, d30, item, shops...] */
    static Object[] reorderItem(List<Object> a) {
        List<Object> x = new ArrayList<>();
        x.add(a.get(1));
        x.add(a.get(0));
        x.add(a.get(a.size() - 1));
        x.addAll(a.subList(2, a.size() - 1));
        return x.toArray();
    }

    // ================================================================== 회원
    @GetMapping("/stat/members.json")
    public void membersJson(@RequestParam(value = "from", defaultValue = "") String from, @RequestParam(value = "to", defaultValue = "") String to,
                            @RequestParam(value = "shop", defaultValue = "") String shop, HttpServletRequest req, HttpServletResponse res) throws IOException {
        Who w = api(req, res, false);
        if (w == null) return;
        try {
            F f = filter(w, from, to, shop);
            com.sens.lush.util.PosStat.lunarRefresh(jdbc);   // 이번 달 생일 : 음력 회원은 올해 양력 생일 (sol_md)
            Map<String, Object> out = new LinkedHashMap<>();
            List<Object> a = new ArrayList<>();
            String sm = inList("m.shop_no", f.shops, a);
            String md = LocalDate.now(KST).toString().substring(5, 7);
            List<Object> k1 = new ArrayList<Object>(Arrays.asList(f.d1, f.d2, md));
            k1.addAll(a);
            Map<String, Object> k = jdbc.queryForMap("SELECT COUNT(*) AS total, SUM(CASE WHEN m.dormant_yn = 'Y' THEN 1 ELSE 0 END) AS dormant, " +
                    "SUM(CASE WHEN m.join_dt BETWEEN ? AND ? THEN 1 ELSE 0 END) AS newm, SUM(m.point_bal) AS pts, SUM(CASE WHEN m.mkt_yn = 'Y' THEN 1 ELSE 0 END) AS mkt, " +
                    "SUM(CASE WHEN LEFT(" + com.sens.lush.util.PosStat.BMD + ", 2) = ? THEN 1 ELSE 0 END) AS birth FROM st_member m WHERE " + sm, k1.toArray());
            List<Object> k2 = new ArrayList<Object>(Arrays.asList(f.d1, f.d2));
            String sh = inList("h.shop_no", f.shops, k2);
            Map<String, Object> b = jdbc.queryForMap("SELECT COUNT(*) AS buyers, SUM(CASE WHEN x.n >= 2 THEN 1 ELSE 0 END) AS repeats, SUM(x.amt) AS amt FROM (" +
                    "SELECT h.shop_no, h.mem_no, SUM(CASE WHEN " + RCPT + " THEN 1 ELSE 0 END) AS n, SUM(h.sale_amt) AS amt FROM sale_h h " +
                    "WHERE h.mem_no IS NOT NULL AND h.mem_no <> '' AND h.sale_date BETWEEN ? AND ? AND " + sh + " GROUP BY h.shop_no, h.mem_no) x", k2.toArray());
            k.putAll(b);
            out.put("kpi", k);
            // 월별 새 회원 · 구매 회원 (12개월)
            LocalDate end = f.d2.toLocalDate(), beg = end.withDayOfMonth(1).minusMonths(11);
            Map<String, long[]> mon = new LinkedHashMap<>();
            for (LocalDate x = beg; !x.isAfter(end); x = x.plusMonths(1)) mon.put(x.toString().substring(0, 7), new long[2]);
            List<Object> m1 = new ArrayList<Object>(Arrays.asList(Date.valueOf(beg), f.d2));
            String s1 = inList("m.shop_no", f.shops, m1);
            jdbc.query("SELECT DATE_FORMAT(m.join_dt, '%Y-%m'), COUNT(*) FROM st_member m WHERE m.join_dt BETWEEN ? AND ? AND " + s1 + " GROUP BY 1",
                    (RowCallbackHandler) rs -> { long[] v = mon.get(rs.getString(1)); if (v != null) v[0] = rs.getLong(2); }, m1.toArray());
            List<Object> m2 = new ArrayList<Object>(Arrays.asList(Date.valueOf(beg), f.d2));
            String s2 = inList("h.shop_no", f.shops, m2);
            jdbc.query("SELECT DATE_FORMAT(h.sale_date, '%Y-%m'), COUNT(DISTINCT h.shop_no, h.mem_no) FROM sale_h h WHERE h.mem_no IS NOT NULL AND h.mem_no <> '' AND " + RCPT +
                    " AND h.sale_date BETWEEN ? AND ? AND " + s2 + " GROUP BY 1",
                    (RowCallbackHandler) rs -> { long[] v = mon.get(rs.getString(1)); if (v != null) v[1] = rs.getLong(2); }, m2.toArray());
            List<List<Object>> ml = new ArrayList<>();
            for (Map.Entry<String, long[]> e : mon.entrySet()) ml.add(Arrays.<Object>asList(e.getKey(), e.getValue()[0], e.getValue()[1]));
            out.put("months", ml);
            // 등급별
            List<Object> g = new ArrayList<Object>(Arrays.asList(f.d1, f.d2));
            String gh = inList("h.shop_no", f.shops, g);
            String gm = inList("m.shop_no", f.shops, g);
            out.put("grades", jdbc.query("SELECT IFNULL(gr.grade_nm, IFNULL(m.grade_cd, '(없음)')) AS gnm, COUNT(*), COUNT(b.mem_no), IFNULL(SUM(b.amt), 0), " +
                    "ROUND(IFNULL(SUM(b.amt), 0) / NULLIF(COUNT(b.mem_no), 0)) FROM st_member m LEFT JOIN st_grade gr ON gr.shop_no = m.shop_no AND gr.grade_cd = m.grade_cd " +
                    "LEFT JOIN (SELECT h.shop_no, h.mem_no, SUM(h.sale_amt) AS amt FROM sale_h h WHERE h.mem_no <> '' AND h.sale_date BETWEEN ? AND ? AND " + gh +
                    " GROUP BY h.shop_no, h.mem_no) b ON b.shop_no = m.shop_no AND b.mem_no = m.mem_no WHERE " + gm + " GROUP BY gnm ORDER BY MAX(IFNULL(gr.sort_no, 0)) DESC, gnm",
                    (rs, i) -> Arrays.<Object>asList(rs.getString(1), rs.getLong(2), rs.getLong(3), rs.getBigDecimal(4), rs.getBigDecimal(5)), g.toArray()));
            // 마지막 구매 뒤 지난 날
            out.put("recency", jdbc.query("SELECT CASE WHEN m.last_buy_dt IS NULL THEN 6 WHEN DATEDIFF(CURDATE(), m.last_buy_dt) <= 30 THEN 1 " +
                    "WHEN DATEDIFF(CURDATE(), m.last_buy_dt) <= 60 THEN 2 WHEN DATEDIFF(CURDATE(), m.last_buy_dt) <= 90 THEN 3 " +
                    "WHEN DATEDIFF(CURDATE(), m.last_buy_dt) <= 180 THEN 4 ELSE 5 END AS b, COUNT(*) FROM st_member m WHERE m.dormant_yn = 'N' AND " + sm + " GROUP BY b ORDER BY b",
                    (rs, i) -> Arrays.<Object>asList(rs.getInt(1), rs.getLong(2)), a.toArray()));
            // 나이
            out.put("ages", jdbc.query("SELECT CASE WHEN m.birth_dt IS NULL THEN 9 ELSE LEAST(GREATEST(FLOOR(TIMESTAMPDIFF(YEAR, m.birth_dt, CURDATE()) / 10), 1), 6) END AS b, COUNT(*) " +
                    "FROM st_member m WHERE " + sm + " GROUP BY b ORDER BY b", (rs, i) -> Arrays.<Object>asList(rs.getInt(1), rs.getLong(2)), a.toArray()));
            // 매장별
            List<Object> s = new ArrayList<Object>(Arrays.asList(f.d1, f.d2, f.d1, f.d2));
            String ss = inList("p.shop_no", f.shops, s);
            out.put("shops", jdbc.query("SELECT CONCAT(p.shop_no, ' ', p.shop_nm), (SELECT COUNT(*) FROM st_member m WHERE m.shop_no = p.shop_no), " +
                    "(SELECT COUNT(*) FROM st_member m WHERE m.shop_no = p.shop_no AND m.join_dt BETWEEN ? AND ?), " +
                    "(SELECT COUNT(DISTINCT h.mem_no) FROM sale_h h WHERE h.shop_no = p.shop_no AND h.mem_no <> '' AND h.sale_date BETWEEN ? AND ?), " +
                    "(SELECT COUNT(*) FROM st_member m WHERE m.shop_no = p.shop_no AND m.dormant_yn = 'Y'), " +
                    "(SELECT COUNT(*) FROM st_member m WHERE m.shop_no = p.shop_no AND m.mkt_yn = 'Y') FROM pos_shop p WHERE " + ss + " ORDER BY p.shop_no",
                    (rs, i) -> Arrays.<Object>asList(rs.getString(1), rs.getLong(2), rs.getLong(3), rs.getLong(4), rs.getLong(5), rs.getLong(6)), s.toArray()));
            out.put("ok", 1);
            json(res, 200, out);
        } catch (Denied e) {
            err(res, e);
        } catch (org.springframework.dao.DataAccessException e) {
            err(res, e);
        }
    }

    /** 회원 명단 받기 : 이름 · 전화는 가림 (명단 받기 허용 아이디만 그대로), 받은 기록 남김 */
    @GetMapping("/stat/members.csv")
    public void membersCsv(@RequestParam(value = "shop", defaultValue = "") String shop, @RequestParam(value = "rec", defaultValue = "0") int rec,
                           HttpServletRequest req, HttpServletResponse res) throws IOException {
        Who w = api(req, res, false);
        if (w == null) return;
        // 회원 명단 받기는 본사 관리자만 (2026-12-13)
        if (!w.hq()) { err(res, new Denied("회원 명단 받기는 본사 관리자만 할 수 있습니다")); return; }
        F f;
        try { f = filter(w, "", "", shop); } catch (Denied e) { err(res, e); return; }
        List<Object> a = new ArrayList<>();
        String sm = inList("m.shop_no", f.shops, a);
        String r = "";
        if (rec >= 1 && rec <= 6) {
            String[] cond = {"", "DATEDIFF(CURDATE(), m.last_buy_dt) <= 30", "DATEDIFF(CURDATE(), m.last_buy_dt) BETWEEN 31 AND 60", "DATEDIFF(CURDATE(), m.last_buy_dt) BETWEEN 61 AND 90",
                    "DATEDIFF(CURDATE(), m.last_buy_dt) BETWEEN 91 AND 180", "DATEDIFF(CURDATE(), m.last_buy_dt) > 180", "m.last_buy_dt IS NULL"};
            r = " AND m.dormant_yn = 'N' AND " + cond[rec];
        }
        final boolean open = w.memDl;
        com.sens.lush.util.PosStat.mgrCol(jdbc);   // 회원 관리자 칸 (없으면 만듦)
        List<List<Object>> rows = jdbc.query("SELECT IFNULL(p.shop_nm, m.shop_no), m.mem_no, m.mem_nm, m.hp, IFNULL(g.grade_nm, m.grade_cd), m.join_dt, m.last_buy_dt, m.point_bal, m.mkt_yn, m.dormant_yn, IFNULL(m.mgr_nm, '') " +
                "FROM st_member m LEFT JOIN pos_shop p ON p.shop_no = m.shop_no LEFT JOIN st_grade g ON g.shop_no = m.shop_no AND g.grade_cd = m.grade_cd WHERE " + sm + r +
                " ORDER BY m.shop_no, m.mem_no LIMIT 100000", (rs, i) -> Arrays.<Object>asList(rs.getString(1), rs.getString(2),
                open ? rs.getString(3) : maskNm(rs.getString(3)), open ? rs.getString(4) : maskHp(rs.getString(4)), rs.getString(5),
                rs.getDate(6), rs.getDate(7), rs.getBigDecimal(8), rs.getString(9), rs.getString(10), rs.getString(11)), a.toArray());
        logAct(w.id, "DL", "회원 명단 " + rows.size() + "명" + (open ? " (가림 없음)" : "") + (f.shop.isEmpty() ? "" : " 매장 " + f.shop), req);
        csv(res, "회원명단_" + LocalDate.now(KST) + ".csv", Arrays.asList("매장", "회원번호", "이름", "휴대폰", "등급", "가입일", "마지막 구매", "포인트", "광고 동의", "휴면", "관리자"), rows);
    }

    // ================================================================== 회원권
    @GetMapping("/stat/pass.json")
    public void passJson(@RequestParam(value = "from", defaultValue = "") String from, @RequestParam(value = "to", defaultValue = "") String to,
                         @RequestParam(value = "shop", defaultValue = "") String shop, @RequestParam(value = "cat", defaultValue = "") String cat,
                         HttpServletRequest req, HttpServletResponse res) throws IOException {
        Who w = api(req, res, false);
        if (w == null) return;
        try {
            F f = filter(w, from, to, shop);
            Map<String, Object> out = new LinkedHashMap<>();
            String cc = Arrays.asList("K", "N", "H").contains(cat) ? cat : "";
            Date today = Date.valueOf(LocalDate.now(KST));
            // 기간 : 판매 (판매 취소 빼고) · 차감 · 환불
            List<Object> a = new ArrayList<Object>(Arrays.asList(f.d1, f.d2));
            String ps = inList("p.shop_no", f.shops, a) + (cc.isEmpty() ? "" : " AND IFNULL(p.cat, 'K') = '" + cc + "'");
            Map<String, Object> k = new LinkedHashMap<>();
            k.putAll(jdbc.queryForMap("SELECT COUNT(*) AS sold_cnt, IFNULL(SUM(p.price), 0) AS sold FROM st_pass p WHERE p.status <> 'X' AND p.price IS NOT NULL " +
                    "AND p.buy_dt BETWEEN ? AND ? AND " + ps, a.toArray()));
            k.putAll(jdbc.queryForMap("SELECT COUNT(*) AS use_cnt, IFNULL(SUM(u.unit_amt), 0) AS used FROM st_pass_use u JOIN st_pass p ON p.shop_no = u.shop_no AND p.pass_id = u.pass_id " +
                    "WHERE u.cxl_yn = 'N' AND u.use_date BETWEEN ? AND ? AND " + ps, a.toArray()));
            k.putAll(jdbc.queryForMap("SELECT COUNT(*) AS ref_cnt, IFNULL(SUM(p.refund_amt), 0) AS refund FROM st_pass p WHERE p.status = 'R' " +
                    "AND DATE(p.refund_dt) BETWEEN ? AND ? AND " + ps, a.toArray()));
            // 지금 : 남은 선수금 (쓰는 중) · 기간 끝났는데 남은 것 · 예전 회원권 (가격 모름)
            List<Object> b = new ArrayList<Object>(Arrays.asList(today, today));
            String ps2 = inList("p.shop_no", f.shops, b) + (cc.isEmpty() ? "" : " AND IFNULL(p.cat, 'K') = '" + cc + "'");
            k.putAll(jdbc.queryForMap("SELECT " +
                    "IFNULL(SUM(CASE WHEN p.price IS NOT NULL AND (p.exp_dt IS NULL OR p.exp_dt >= ?) THEN ROUND(p.price * (p.total_cnt - p.used_cnt) / p.total_cnt) END), 0) AS liab, " +
                    "IFNULL(SUM(CASE WHEN p.price IS NOT NULL AND (p.exp_dt IS NULL OR p.exp_dt >= ?) THEN p.total_cnt - p.used_cnt END), 0) AS liab_cnt, " +
                    "COUNT(DISTINCT CASE WHEN p.exp_dt IS NULL OR p.exp_dt >= CURDATE() THEN p.mem_no END) AS liab_mem, " +
                    "IFNULL(SUM(CASE WHEN p.price IS NOT NULL AND p.exp_dt < CURDATE() THEN ROUND(p.price * (p.total_cnt - p.used_cnt) / p.total_cnt) END), 0) AS expired, " +
                    "IFNULL(SUM(CASE WHEN p.price IS NULL THEN p.total_cnt - p.used_cnt END), 0) AS legacy_cnt " +
                    "FROM st_pass p WHERE p.status = 'A' AND p.used_cnt < p.total_cnt AND p.total_cnt > 0 AND " + ps2, b.toArray()));
            out.put("kpi", k);
            // 회원권 종류별 · 구분별 (기간)
            out.put("kinds", merge(
                    jdbc.query("SELECT p.pass_nm, COUNT(*), IFNULL(SUM(p.price), 0) FROM st_pass p WHERE p.status <> 'X' AND p.buy_dt BETWEEN ? AND ? AND " + ps +
                            " GROUP BY p.pass_nm", (rs, i) -> Arrays.<Object>asList(rs.getString(1), rs.getLong(2), rs.getBigDecimal(3)), a.toArray()),
                    jdbc.query("SELECT p.pass_nm, COUNT(*), IFNULL(SUM(u.unit_amt), 0) FROM st_pass_use u JOIN st_pass p ON p.shop_no = u.shop_no AND p.pass_id = u.pass_id " +
                            "WHERE u.cxl_yn = 'N' AND u.use_date BETWEEN ? AND ? AND " + ps + " GROUP BY p.pass_nm",
                            (rs, i) -> Arrays.<Object>asList(rs.getString(1), rs.getLong(2), rs.getBigDecimal(3)), a.toArray()),
                    jdbc.query("SELECT p.pass_nm, COUNT(*), IFNULL(SUM(p.refund_amt), 0) FROM st_pass p WHERE p.status = 'R' AND DATE(p.refund_dt) BETWEEN ? AND ? AND " + ps +
                            " GROUP BY p.pass_nm", (rs, i) -> Arrays.<Object>asList(rs.getString(1), rs.getLong(2), rs.getBigDecimal(3)), a.toArray())));
            String cn = "CASE IFNULL(p.cat, 'K') WHEN 'N' THEN '네일' WHEN 'H' THEN '미용' ELSE '피부관리' END";
            out.put("cats", merge(
                    jdbc.query("SELECT " + cn + " AS cn, COUNT(*), IFNULL(SUM(p.price), 0) FROM st_pass p WHERE p.status <> 'X' AND p.buy_dt BETWEEN ? AND ? AND " + ps +
                            " GROUP BY cn", (rs, i) -> Arrays.<Object>asList(rs.getString(1), rs.getLong(2), rs.getBigDecimal(3)), a.toArray()),
                    jdbc.query("SELECT " + cn + " AS cn, COUNT(*), IFNULL(SUM(u.unit_amt), 0) FROM st_pass_use u JOIN st_pass p ON p.shop_no = u.shop_no AND p.pass_id = u.pass_id " +
                            "WHERE u.cxl_yn = 'N' AND u.use_date BETWEEN ? AND ? AND " + ps + " GROUP BY cn",
                            (rs, i) -> Arrays.<Object>asList(rs.getString(1), rs.getLong(2), rs.getBigDecimal(3)), a.toArray()),
                    jdbc.query("SELECT " + cn + " AS cn, COUNT(*), IFNULL(SUM(p.refund_amt), 0) FROM st_pass p WHERE p.status = 'R' AND DATE(p.refund_dt) BETWEEN ? AND ? AND " + ps +
                            " GROUP BY cn", (rs, i) -> Arrays.<Object>asList(rs.getString(1), rs.getLong(2), rs.getBigDecimal(3)), a.toArray())));
            // 관리사별 차감 (기간)
            out.put("staff", jdbc.query("SELECT CONCAT(IFNULL(MAX(sp.shop_nm), u.shop_no), ' · ', CASE WHEN u.staff_cd IS NULL THEN '(예약 없이 차감)' ELSE IFNULL(MAX(s.staff_nm), u.staff_cd) END) AS nm, " +
                    "COUNT(*), IFNULL(SUM(u.unit_amt), 0) FROM st_pass_use u JOIN st_pass p ON p.shop_no = u.shop_no AND p.pass_id = u.pass_id " +
                    "LEFT JOIN st_staff s ON s.shop_no = u.shop_no AND s.staff_cd = u.staff_cd LEFT JOIN pos_shop sp ON sp.shop_no = u.shop_no " +
                    "WHERE u.cxl_yn = 'N' AND u.use_date BETWEEN ? AND ? AND " + ps + " GROUP BY u.shop_no, u.staff_cd ORDER BY COUNT(*) DESC",
                    (rs, i) -> Arrays.<Object>asList(rs.getString(1), rs.getLong(2), rs.getBigDecimal(3)), a.toArray()));
            // 월별 판매 · 소진 (12개월)
            LocalDate end = f.d2.toLocalDate(), beg = end.withDayOfMonth(1).minusMonths(11);
            Map<String, BigDecimal[]> mon = new LinkedHashMap<>();
            for (LocalDate x = beg; !x.isAfter(end); x = x.plusMonths(1)) mon.put(x.toString().substring(0, 7), new BigDecimal[]{BigDecimal.ZERO, BigDecimal.ZERO});
            List<Object> m1 = new ArrayList<Object>(Arrays.asList(Date.valueOf(beg), f.d2));
            String pm = inList("p.shop_no", f.shops, m1) + (cc.isEmpty() ? "" : " AND IFNULL(p.cat, 'K') = '" + cc + "'");
            jdbc.query("SELECT DATE_FORMAT(p.buy_dt, '%Y-%m'), SUM(p.price) FROM st_pass p WHERE p.status <> 'X' AND p.buy_dt BETWEEN ? AND ? AND " + pm + " GROUP BY 1",
                    (RowCallbackHandler) rs -> { BigDecimal[] v = mon.get(rs.getString(1)); if (v != null) v[0] = nz0(rs.getBigDecimal(2)); }, m1.toArray());
            jdbc.query("SELECT DATE_FORMAT(u.use_date, '%Y-%m'), SUM(u.unit_amt) FROM st_pass_use u JOIN st_pass p ON p.shop_no = u.shop_no AND p.pass_id = u.pass_id " +
                    "WHERE u.cxl_yn = 'N' AND u.use_date BETWEEN ? AND ? AND " + pm + " GROUP BY 1",
                    (RowCallbackHandler) rs -> { BigDecimal[] v = mon.get(rs.getString(1)); if (v != null) v[1] = nz0(rs.getBigDecimal(2)); }, m1.toArray());
            List<List<Object>> ml = new ArrayList<>();
            for (Map.Entry<String, BigDecimal[]> e : mon.entrySet()) ml.add(Arrays.<Object>asList(e.getKey(), e.getValue()[0], e.getValue()[1]));
            out.put("months", ml);
            // 곧 끝남 (30일 안) · 오래 안 씀 (60일)
            final boolean open = w.memDl;
            List<Object> c = new ArrayList<Object>(Arrays.asList(today, Date.valueOf(LocalDate.now(KST).plusDays(30))));
            String pc = inList("p.shop_no", f.shops, c) + (cc.isEmpty() ? "" : " AND IFNULL(p.cat, 'K') = '" + cc + "'");
            String head = "SELECT IFNULL(sp.shop_nm, p.shop_no), IFNULL(m.mem_nm, p.mem_no), IFNULL(m.hp, ''), p.pass_nm, p.total_cnt - p.used_cnt, " +
                    "CASE WHEN p.price IS NULL THEN NULL ELSE ROUND(p.price * (p.total_cnt - p.used_cnt) / p.total_cnt) END, p.exp_dt, " +
                    "(SELECT MAX(u.use_date) FROM st_pass_use u WHERE u.shop_no = p.shop_no AND u.pass_id = p.pass_id AND u.cxl_yn = 'N') AS last_use " +
                    "FROM st_pass p LEFT JOIN st_member m ON m.shop_no = p.shop_no AND m.mem_no = p.mem_no LEFT JOIN pos_shop sp ON sp.shop_no = p.shop_no " +
                    "WHERE p.status = 'A' AND p.used_cnt < p.total_cnt AND p.total_cnt > 0 AND ";
            org.springframework.jdbc.core.RowMapper<List<Object>> rm = (rs, i) -> Arrays.<Object>asList(rs.getString(1),
                    open ? rs.getString(2) : maskNm(rs.getString(2)), maskHp(rs.getString(3)), rs.getString(4), rs.getLong(5), rs.getBigDecimal(6),
                    rs.getDate(7) == null ? "" : String.valueOf(rs.getDate(7)), rs.getDate(8) == null ? "" : String.valueOf(rs.getDate(8)));
            out.put("expiring", jdbc.query(head + "p.exp_dt BETWEEN ? AND ? AND " + pc + " ORDER BY p.exp_dt LIMIT 200", rm, c.toArray()));
            List<Object> e2 = new ArrayList<Object>(Arrays.asList(today, Date.valueOf(LocalDate.now(KST).minusDays(60))));
            String pe = inList("p.shop_no", f.shops, e2) + (cc.isEmpty() ? "" : " AND IFNULL(p.cat, 'K') = '" + cc + "'");
            out.put("idle", jdbc.query(head + "(p.exp_dt IS NULL OR p.exp_dt >= ?) AND IFNULL((SELECT MAX(u.use_date) FROM st_pass_use u WHERE u.shop_no = p.shop_no " +
                    "AND u.pass_id = p.pass_id AND u.cxl_yn = 'N'), p.buy_dt) < ? AND " + pe + " ORDER BY last_use, p.buy_dt LIMIT 200", rm, e2.toArray()));
            // 매장별
            List<Object> s = new ArrayList<Object>(Arrays.asList(f.d1, f.d2, f.d1, f.d2, today));
            String ss = inList("sp.shop_no", f.shops, s);
            String cq = cc.isEmpty() ? "" : " AND IFNULL(p.cat, 'K') = '" + cc + "'";
            out.put("shops", jdbc.query("SELECT CONCAT(sp.shop_no, ' ', sp.shop_nm), " +
                    "(SELECT IFNULL(SUM(p.price), 0) FROM st_pass p WHERE p.shop_no = sp.shop_no AND p.status <> 'X' AND p.buy_dt BETWEEN ? AND ?" + cq + "), " +
                    "(SELECT IFNULL(SUM(u.unit_amt), 0) FROM st_pass_use u JOIN st_pass p ON p.shop_no = u.shop_no AND p.pass_id = u.pass_id " +
                    " WHERE u.shop_no = sp.shop_no AND u.cxl_yn = 'N' AND u.use_date BETWEEN ? AND ?" + cq + "), " +
                    "(SELECT IFNULL(SUM(ROUND(p.price * (p.total_cnt - p.used_cnt) / p.total_cnt)), 0) FROM st_pass p WHERE p.shop_no = sp.shop_no AND p.status = 'A' " +
                    " AND p.price IS NOT NULL AND p.total_cnt > 0 AND (p.exp_dt IS NULL OR p.exp_dt >= ?)" + cq + ") " +
                    "FROM pos_shop sp WHERE " + ss + " ORDER BY sp.shop_no",
                    (rs, i) -> Arrays.<Object>asList(rs.getString(1), rs.getBigDecimal(2), rs.getBigDecimal(3), rs.getBigDecimal(4)), s.toArray()));
            out.put("ok", 1);
            json(res, 200, out);
        } catch (Denied e) {
            err(res, e);
        } catch (org.springframework.dao.DataAccessException e) {
            json(res, 200, PosJson.map("ok", 0, "err", "회원권 표가 없습니다. sql/add_stat2.sql 을 실행하고 관리 화면 /admin/stat 에서 [통계 자료 다시 만들기] 를 눌러 주세요."));
        }
    }

    /** 이름별 [판매 건수, 판매 금액, 차감 횟수, 소진 금액, 환불 건수, 환불 금액] */
    static List<List<Object>> merge(List<List<Object>> sold, List<List<Object>> used, List<List<Object>> ref) {
        Map<String, Object[]> m = new LinkedHashMap<>();
        List<List<List<Object>>> all = Arrays.asList(sold, used, ref);
        for (int g = 0; g < 3; g++) for (List<Object> r : all.get(g)) {
            String k = String.valueOf(r.get(0));
            Object[] v = m.get(k);
            if (v == null) m.put(k, v = new Object[]{k, 0L, BigDecimal.ZERO, 0L, BigDecimal.ZERO, 0L, BigDecimal.ZERO});
            v[1 + g * 2] = r.get(1);
            v[2 + g * 2] = r.get(2);
        }
        List<List<Object>> out = new ArrayList<>();
        for (Object[] v : m.values()) out.add(Arrays.asList(v));
        out.sort((x, y) -> ((BigDecimal) y.get(2)).compareTo((BigDecimal) x.get(2)));
        return out;
    }

    // ================================================================== 공통
    static BigDecimal nz0(BigDecimal v) { return v == null ? BigDecimal.ZERO : v; }

    Map<String, Object> tbl(String sql, List<Object> args, String[] hd, int[] num) {
        final int nc = hd.length;
        List<List<Object>> rows = jdbc.query(sql, (rs, i) -> {
            List<Object> r = new ArrayList<>(nc);
            for (int c = 0; c < nc; c++) r.add(num[c] == 0 ? (rs.getString(c + 1) == null ? "" : rs.getString(c + 1)) : rs.getBigDecimal(c + 1));
            return r;
        }, args.toArray());
        List<Map<String, Object>> cols = new ArrayList<>();
        for (int c = 0; c < nc; c++) cols.add(PosJson.map("t", hd[c], "n", num[c]));
        return PosJson.map("cols", cols, "rows", rows);
    }

    /** 정가 칸 (st_item.list_price, add_item_list_price.sql) 이 있나.  있으면 그 뒤로는 다시 안 봄 */
    private static volatile boolean itemLpOk = false;
    private static volatile long itemLpChk = 0;
    boolean hasItemLp() {
        if (itemLpOk) return true;
        if (System.currentTimeMillis() - itemLpChk < 60000) return false;
        itemLpChk = System.currentTimeMillis();
        try {
            Integer n = jdbc.queryForObject("SELECT COUNT(*) FROM information_schema.COLUMNS WHERE TABLE_SCHEMA = DATABASE() " +
                    "AND TABLE_NAME = 'st_item' AND COLUMN_NAME = 'list_price'", Integer.class);
            itemLpOk = n != null && n > 0;
        } catch (Exception e) {
            itemLpOk = false;
        }
        return itemLpOk;
    }

    /** 미지급 식 : st_vendor.mijigb (본사가 입고 · 지급 · 거래처를 받을 때 계산해 둔 값, util/PosStat.mijigb).
     *  add_mijigb.sql 을 아직 안 돌렸으면 예전처럼 여기서 계산 */
    private static volatile Boolean hasMijigb = null;
    private String vendorBal() {
        String calc = "(v.open_bal + (SELECT IFNULL(SUM(h.in_amt - h.cash_amt - h.dc_amt), 0) FROM st_in_h h WHERE h.shop_no = v.shop_no AND h.vendor_cd = v.vendor_cd AND h.status = 'N') " +
                "- (SELECT IFNULL(SUM(p.amt + p.dc_amt), 0) FROM st_vendor_pay p WHERE p.shop_no = v.shop_no AND p.vendor_cd = v.vendor_cd))";
        if (hasMijigb == null || !hasMijigb) {
            try {
                Integer n = jdbc.queryForObject("SELECT COUNT(*) FROM information_schema.COLUMNS WHERE TABLE_SCHEMA = DATABASE() " +
                        "AND TABLE_NAME = 'st_vendor' AND COLUMN_NAME = 'mijigb'", Integer.class);
                hasMijigb = n != null && n > 0;
            } catch (Exception e) {
                hasMijigb = false;
            }
        }
        return hasMijigb ? "IFNULL(v.mijigb, 0)" : calc;
    }
}
