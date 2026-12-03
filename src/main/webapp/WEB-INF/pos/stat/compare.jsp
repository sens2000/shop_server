<%@ page contentType="text/html; charset=UTF-8" pageEncoding="UTF-8" %>
<%@ include file="include/top.jspf" %>
<div class="filters" id="filters"></div>
<div id="out" style="display:flex;flex-direction:column;gap:14px">
  <div class="kpis" id="kpis"></div>
  <section class="panel"><div class="hd"><h2>월별 매출 · 매입 · 판매 원가 (12개월)</h2></div><div id="g_mon"></div><div id="g_leg"></div></section>
  <div class="row r32">
    <section class="panel"><div class="hd"><h2>월별 표</h2></div><div id="mon"></div></section>
    <section class="panel"><div class="hd"><h2>매장별 (기간)</h2></div><div id="shops"></div></section>
  </div>
  <section class="panel"><div class="note">판매 원가 = 판매 수량 × 상품 입고가 (상품에 등록된 원가).  이익 (예상) = 매출 − 판매 원가.  카드 수수료 · 임대료 · 인건비는 넣지 않았습니다.  매입은 입고 전표 합계 (부가세 포함) 입니다.</div></section>
</div>
<script>
(function () {
  var data;
  function load() {
    St.busy(St.$("out"), 1);
    St.get("/stat/compare.json", St.f).then(function (j) { data = j; draw(); }).catch(St.fail(St.$("mon"))).then(function () { St.busy(St.$("out"), 0); });
  }
  function draw() {
    var j = data, s = 0, b = 0, c = 0;
    j.shops.forEach(function (r) { s += St.num(r[1]); b += St.num(r[2]); c += St.num(r[3]); });
    St.$("kpis").innerHTML =
      St.kpi("매출 (기간)", St.money(s) + "원", "", "c-blue") +
      St.kpi("매입 (기간)", St.money(b) + "원", "매출 대비 " + St.pct(b, s)) +
      St.kpi("판매 원가", St.money(c) + "원", "원가율 " + St.pct(c, s)) +
      St.kpi("이익 (예상)", St.money(s - c) + "원", "이익률 " + St.pct(s - c, s), "c-teal");
    var lb = j.months.map(function (r) { return r[0].slice(2); });
    St.bars("g_mon", lb, [{v: j.months.map(function (r) { return r[1]; }), name: "매출"}, {v: j.months.map(function (r) { return r[2]; }), name: "매입", c: "#0E9F9A"},
      {v: j.months.map(function (r) { return r[3]; }), name: "판매 원가", c: "#F59E0B"}], {h: 230});
    St.$("g_leg").innerHTML = St.legend([["#1E5AA8", "매출"], ["#0E9F9A", "매입"], ["#F59E0B", "판매 원가"]]);
    St.table("mon", [{t: "월", n: 0}, {t: "매출", n: 1}, {t: "매입", n: 1}, {t: "판매 원가", n: 1}, {t: "이익 (예상)", n: 1}, {t: "이익률", n: 0}],
      j.months.slice().reverse().map(function (r) { return [r[0], r[1], r[2], r[3], St.num(r[1]) - St.num(r[3]), St.pct(St.num(r[1]) - St.num(r[3]), r[1])]; }), {name: "월별손익"});
    St.table("shops", [{t: "매장", n: 0}, {t: "매출", n: 1}, {t: "매입", n: 1}, {t: "이익 (예상)", n: 1}, {t: "이익률", n: 0}],
      j.shops.map(function (r) { return [r[0], r[1], r[2], St.num(r[1]) - St.num(r[3]), St.pct(St.num(r[1]) - St.num(r[3]), r[1])]; }));
    if (!j.stat) St.$("mon").insertAdjacentHTML("beforebegin", '<div class="alert amber">매입 · 원가 표가 없습니다 (sql/add_stat.sql 실행 필요). 매출만 보여 줍니다.</div>');
    St.lastTable = {name: "월별손익", cols: [{t: "월"}, {t: "매출"}, {t: "매입"}, {t: "판매 원가"}], rows: j.months};
  }
  St.redraw = function () { if (data) draw(); };
  St.filters({onGo: load});
  load();
})();
</script>
<%@ include file="include/bottom.jspf" %>
