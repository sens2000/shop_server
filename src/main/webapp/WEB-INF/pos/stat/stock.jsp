<%@ page contentType="text/html; charset=UTF-8" pageEncoding="UTF-8" %>
<%@ include file="include/top.jspf" %>
<div class="filters" id="filters"></div>
<div id="out" style="display:flex;flex-direction:column;gap:14px">
  <div class="kpis" id="kpis"></div>
  <div class="row r32">
    <section class="panel"><div class="hd"><h2>상품 재고</h2><div class="chips" id="views"></div></div><div id="list"></div><span class="note" id="l_note"></span></section>
    <section class="panel"><div class="hd"><h2 id="it_title">매장별 재고</h2></div><div id="item"><div class="note">왼쪽 표에서 상품을 누르면 매장별 재고와 최근 30일 판매가 나옵니다.</div></div></section>
  </div>
  <section class="panel"><div class="note">재고는 매장 POS 가 보낸 마지막 값입니다 (입고 · 판매 · 재고조사 때 바뀜). 시술 · 옵션 메뉴는 뺍니다. 안 팔림 = 재고가 있는데 90일 동안 판매가 없음.</div></section>
</div>
<script>
(function () {
  var VIEWS = [["all", "전체"], ["out", "품절"], ["low", "부족 (1~2개)"], ["slow", "90일 안 팔림"], ["value", "재고 금액 큰 순"]];
  var qs = new URLSearchParams(location.search), filt = qs.get("filter") || "all", data;
  var ex = '<label class="fl">상품 찾기<input class="in" id="f_q" type="search" placeholder="바코드 · 상품명 · 브랜드" style="width:220px"></label>';
  St.chips("views", VIEWS, filt, function (v) { filt = v; load(); });
  function load() {
    St.busy(St.$("out"), 1);
    St.get("/stat/stock.json", {shop: St.f.shop, q: St.$("f_q").value, filter: filt}).then(function (j) { data = j; draw(); }).catch(St.fail(St.$("list"))).then(function () { St.busy(St.$("out"), 0); });
  }
  function draw() {
    var j = data, k = j.kpi;
    St.$("kpis").innerHTML =
      St.kpi("재고 상품", St.won(k.items) + "개", "수량 " + St.won(k.qty) + "개", "c-blue") +
      St.kpi("재고 금액 (원가)", St.money(k.cost) + "원", "판매가로 " + St.money(k.price) + "원") +
      St.kpi("품절 · 부족", St.won(k.outs) + " · " + St.won(k.low), "품절 (0 이하) · 1~2개", "c-red") +
      St.kpi("90일 안 팔림", St.won(k.slow) + "개", "재고는 있는데 판매 없음", "c-amber");
    var cols = [{t: "바코드", n: 0}, {t: "상품명", n: 0}, {t: "브랜드", n: 0}, {t: "재고", n: 2}, {t: "판매가", n: 2}, {t: "재고 금액", n: 1}];
    if (j.multi) cols.push({t: "품절 매장", n: 2}, {t: "매장 수", n: 2});
    cols.push({t: "바뀐 때", n: 0});
    St.table("list", cols, j.list.map(function (r) { var x = r.slice(0, 6); if (j.multi) x.push(r[6], r[7]); x.push(r[8]); return x; }), {
      name: "재고", total: false, empty: "상품이 없습니다",
      fmt: function (i, v) { if (i === 3) return '<b class="' + (St.num(v) <= 0 ? "c-red" : St.num(v) <= 2 ? "c-amber" : "") + '">' + St.won(v) + "</b>"; },
      click: function (r) { item(r[0]); }
    });
    St.$("l_note").textContent = j.list.length >= 300 ? "300개까지 보여 줍니다. 찾기로 좁혀 주세요." : j.list.length + "개";
  }
  function item(cd) {
    St.get("/stat/stock_item.json", {item: cd}).then(function (j) {
      St.$("it_title").textContent = j.nm || cd;
      St.table("item", [{t: "매장", n: 0}, {t: "재고", n: 1}, {t: "30일 판매", n: 1}, {t: "바뀐 때", n: 0}],
        j.rows.map(function (r) { return [r[1] || r[0], r[2], r[4], r[3] || "-"]; }), {empty: "자료 없음",
          fmt: function (i, v) { if (i === 1) return v == null ? '<span class="c-mute">-</span>' : '<b class="' + (St.num(v) <= 0 ? "c-red" : "") + '">' + St.won(v) + "</b>"; }});
      if (St.mobile()) St.$("item").scrollIntoView({behavior: "smooth"});
    }).catch(St.fail(St.$("item")));
  }
  St.redraw = function () { if (data) draw(); };
  St.filters({period: false, extra: ex, onGo: load});
  St.$("f_q").onkeydown = function (e) { if (e.key === "Enter") load(); };
  load();
})();
</script>
<%@ include file="include/bottom.jspf" %>
