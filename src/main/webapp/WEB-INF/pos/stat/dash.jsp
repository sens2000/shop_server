<%@ page contentType="text/html; charset=UTF-8" pageEncoding="UTF-8" %>
<%@ include file="include/stat_top.jspf" %>
<c:if test="${param.pw == '1'}"><div class="okmsg">비밀번호를 바꿨습니다.</div></c:if>
<div class="filters" id="filters"></div>
<div id="out">
  <div class="kpis" id="kpis"></div>
  <div class="row r32" style="margin-top:14px">
    <section class="panel"><div class="hd"><h2>일별 매출</h2><a href="${ctx}/stat/sales" class="no-print">자세히</a></div><div id="g_daily"></div></section>
    <section class="panel"><div class="hd"><h2>매장별 매출</h2></div><div id="g_shops"></div></section>
  </div>
  <div class="row" style="margin-top:14px">
    <section class="panel"><div class="hd"><h2>매출 구분</h2></div><div id="g_kinds"></div></section>
    <section class="panel"><div class="hd"><h2>알림</h2></div><div id="alerts" style="display:flex;flex-direction:column;gap:8px"></div></section>
  </div>
</div>
<script>
(function () {
  var data;
  function load() {
    St.busy(St.$("out"), 1);
    St.get("/stat/dash.json", St.f).then(function (j) { data = j; draw(); }).catch(St.fail(St.$("kpis"))).then(function () { St.busy(St.$("out"), 0); });
  }
  function draw() {
    var j = data, up = j.prev ? (j.net - j.prev) * 100 / Math.abs(j.prev) : null;
    St.$("kpis").innerHTML =
      St.kpi("순매출", St.money(j.net), up == null ? "영수증 " + St.won(j.rcpt) + "건" : "같은 기간 앞 " + (up >= 0 ? "▲ " : "▼ ") + Math.abs(up).toFixed(1) + "% · 영수증 " + St.won(j.rcpt), "c-blue") +
      (j.hasWs && St.num(j.netW) !== 0 ? St.kpi("소매 · 도매", St.money(St.num(j.net) - St.num(j.netW)) + " · " + St.money(j.netW), "도매 " + St.pct(j.netW, j.net) + " · 오늘 도매 " + St.money(j.todayW), "c-teal") : "") +
      St.kpi("오늘 매출", St.money(j.today), "영수증 " + St.won(j.todayRcpt) + "건") +
      St.kpi("매입", St.money(j.buy), "입고 전표 " + St.won(j.buyCnt) + "건") +
      St.kpi("회원", St.won(j.mem) + "명", "새 회원 " + St.won(j.memNew) + " · 휴면 " + St.won(j.dormant), "c-teal");
    var lb = j.daily.map(function (r) { return r[0].slice(5); }), v = j.daily.map(function (r) { return r[1]; });
    if (j.hasWs && St.num(j.netW) !== 0)   // 소매 · 도매 나눠서
      St.bars("g_daily", lb, [{v: j.daily.map(function (r) { return St.num(r[1]) - St.num(r[2]); }), name: "소매", c: "#0E9F9A"},
                              {v: j.daily.map(function (r) { return r[2]; }), name: "도매", c: "#1E5AA8"}], {h: 210, label: "일별 매출"});
    else St.bars("g_daily", lb, [{v: v, name: "순매출"}], {h: 210, label: "일별 매출"});
    St.hbars("g_shops", j.shops.map(function (r) { return [r[1] || r[0], r[2]]; }));
    var kt = (j.kinds || []).reduce(function (x, r) { return x + St.num(r[1]); }, 0);
    St.hbars("g_kinds", (j.kinds || []).map(function (r) { return [r[0], r[1], St.money(r[1]) + " · " + St.pct(r[1], kt, 1)]; }), {c: "#0E9F9A"});
    St.$("alerts").innerHTML = j.alerts.length ? j.alerts.map(function (a) {
      var t = St.esc(a.t);
      return '<div class="alert ' + a.lv + '">' + (a.href ? '<a href="' + CTX + "/stat/" + a.href + '" style="color:inherit">' + t + " →</a>" : t) + "</div>";
    }).join("") : '<div class="note">알릴 것이 없습니다.</div>';
  }
  St.redraw = function () { if (data) draw(); };
  St.filters({onGo: load, excel: false});
  load();
})();
</script>
<%@ include file="include/stat_bottom.jspf" %>
