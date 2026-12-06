<%@ page contentType="text/html; charset=UTF-8" pageEncoding="UTF-8" %>
<%@ include file="include/stat_top.jspf" %>
<div class="filters" id="filters"></div>
<div id="out" style="display:flex;flex-direction:column;gap:14px">
  <div class="kpis" id="kpis"></div>
  <div class="row r32">
    <section class="panel"><div class="hd"><h2>거래처별 매입 · 미지급</h2></div><div id="vend"></div><span class="note">미지급은 기간과 관계없이 지금 남은 금액 (시작 잔액 + 모든 매입 − 모든 지급 − 할인) 입니다.</span></section>
    <section class="panel"><div class="hd"><h2>일별 매입</h2></div><div id="g_daily"></div></section>
  </div>
  <section class="panel"><div class="hd"><h2>최근 입고 전표</h2></div><div id="slips"></div></section>
  <section class="panel"><div class="hd"><h2>더 보기</h2><div class="chips" id="views"></div></div><div id="more"></div></section>
</div>
<script>
(function () {
  var VIEWS = [["item", "상품별"], ["daily", "일별"], ["shop", "매장별"]];
  if (SHOPS.length < 2) VIEWS = VIEWS.filter(function (v) { return v[0] !== "shop"; });
  var view = "item", data;
  St.chips("views", VIEWS, view, function (v) { view = v; load(); });
  function load() {
    St.busy(St.$("out"), 1);
    St.get("/stat/purchase.json", Object.assign({view: view}, St.f)).then(function (j) { data = j; draw(); }).catch(St.fail(St.$("vend"))).then(function () { St.busy(St.$("out"), 0); });
  }
  function draw() {
    var j = data, k = j.kpi;
    St.$("kpis").innerHTML =
      St.kpi("매입 합계", St.money(k.amt) + "원", "입고 전표 " + St.won(k.cnt) + "건", "c-blue") +
      St.kpi("공급가 · 부가세", St.money(k.supply), "부가세 " + St.money(k.vat)) +
      St.kpi("지급 (기간)", St.money(k.paid) + "원", "거래처에 준 돈") +
      St.kpi("미지급 (지금)", St.money(k.unpaid) + "원", "거래처 " + j.vendors.filter(function (r) { return St.num(r[3]) > 0; }).length + "곳", "c-red");
    St.table("vend", [{t: "거래처", n: 0}, {t: "전표", n: 1}, {t: "매입", n: 1}, {t: "미지급", n: 1}], j.vendors, {name: "거래처별매입"});
    St.bars("g_daily", j.daily.map(function (r) { return r[0].slice(5); }), [{v: j.daily.map(function (r) { return r[1]; }), name: "매입", c: "#0E9F9A"}], {h: 220});
    St.table("slips", [{t: "날짜", n: 0}, {t: "매장", n: 0}, {t: "전표번호", n: 0}, {t: "거래처", n: 0}, {t: "품목", n: 2}, {t: "수량", n: 1}, {t: "금액", n: 1}], j.slips, {total: false, empty: "전표가 없습니다"});
    if (j.table) St.table("more", j.table.cols, j.table.rows, {name: "매입_" + view});
    St.lastTable = {name: "거래처별매입", cols: [{t: "거래처"}, {t: "전표"}, {t: "매입"}, {t: "미지급"}], rows: j.vendors};
  }
  St.redraw = function () { if (data) draw(); };
  St.filters({onGo: load});
  load();
})();
</script>
<%@ include file="include/stat_bottom.jspf" %>
