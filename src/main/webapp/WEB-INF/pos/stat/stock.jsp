<%@ page contentType="text/html; charset=UTF-8" pageEncoding="UTF-8" %>
<%@ include file="include/stat_top.jspf" %>
<style>
  /* 재고 : 왼쪽 상품 표를 넓게, 오른쪽 매장별 상세는 좁게 (휴대폰은 한 줄씩) */
  .row.rstk{grid-template-columns:minmax(0,1fr) minmax(260px,330px)}
  .row.rstk.wide{grid-template-columns:minmax(0,1fr) minmax(0,1fr)}   /* 브랜드별 : 오른쪽에 제품명이 나오므로 반반 */
  @media (max-width:800px){.row.rstk,.row.rstk.wide{grid-template-columns:1fr}}
</style>
<div class="filters" id="filters"></div>
<div id="out" style="display:flex;flex-direction:column;gap:14px">
  <div class="kpis" id="kpis"></div>
  <div class="row rstk">
    <section class="panel"><div class="hd"><h2>상품 재고</h2><div class="chips" id="views"></div></div><div id="list"></div><span class="note" id="l_note"></span></section>
    <section class="panel"><div class="hd"><h2 id="it_title">매장별 재고</h2></div><div id="item"><div class="note">왼쪽 표에서 상품을 누르면 매장별 재고와 최근 30일 판매가 나옵니다.</div></div></section>
  </div>
  <section class="panel"><div class="note">재고는 매장 POS 가 보낸 마지막 값입니다 (입고 · 판매 · 재고조사 때 바뀜). 시술 · 옵션 메뉴는 뺍니다. 안 팔림 = 재고가 있는데 90일 동안 판매가 없음.</div></section>
</div>
<script>
(function () {
  // 브랜드별은 '상품 재고' 제목 바로 옆 (맨 앞)
  var VIEWS = [["brand", "브랜드별"], ["all", "전체"], ["out", "품절"], ["low", "부족 (1~2개)"], ["slow", "90일 안 팔림"], ["value", "재고 금액 큰 순"]];
  var qs = new URLSearchParams(location.search), filt = qs.get("filter") || "all", data, wasBrand = false;
  var ex = '<label class="fl">상품 찾기<input class="in" id="f_q" type="search" placeholder="바코드 · 상품명 · 브랜드" style="width:220px"></label>';
  St.chips("views", VIEWS, filt, function (v) { filt = v; load(); });
  function load() {
    St.busy(St.$("out"), 1);
    St.get("/stat/stock.json", {shop: St.f.shop, q: St.$("f_q").value, filter: filt}).then(function (j) { data = j; draw(); }).catch(St.fail(St.$("list"))).then(function () { St.busy(St.$("out"), 0); });
  }
  function draw() {
    var j = data, k = j.kpi;
    document.querySelector(".row.rstk").classList.toggle("wide", filt === "brand");
    if (filt === "brand" && j.brands) { wasBrand = true; return drawBrand(j); }
    if (wasBrand) {   // 브랜드별에서 돌아오면 오른쪽을 상품 상세 안내로
      wasBrand = false;
      St.$("it_title").textContent = "매장별 재고";
      St.$("item").innerHTML = '<div class="note">왼쪽 표에서 상품을 누르면 매장별 재고와 최근 30일 판매가 나옵니다.</div>';
    }
    St.$("kpis").innerHTML =
      St.kpi("재고 상품", St.won(k.items) + "개", "수량 " + St.won(k.qty) + "개", "c-blue") +
      St.kpi("재고 금액 (원가)", St.money(k.cost) + "원", "판매가로 " + St.money(k.price) + "원") +
      St.kpi("품절 · 부족", St.won(k.outs) + " · " + St.won(k.low), "품절 (0 이하) · 1~2개", "c-red") +
      St.kpi("90일 안 팔림", St.won(k.slow) + "개", "재고는 있는데 판매 없음", "c-amber");
    // 서버 줄 = [브랜드, 바코드, 상품명, 정가, 판매가, 입고가, 재고, 재고금액, 품절 매장, 매장 수, 변경시간]
    var cols = [{t: "브랜드", n: 0}, {t: "바코드", n: 0}, {t: "상품명", n: 0}, {t: "정가", n: 2}, {t: "판매가", n: 2}, {t: "입고가", n: 2}, {t: "재고", n: 1}, {t: "재고금액", n: 1}];
    if (j.multi) cols.push({t: "품절 매장", n: 2}, {t: "매장 수", n: 2});
    cols.push({t: "변경시간", n: 0});
    St.table("list", cols, j.list.map(function (r) { var x = r.slice(0, 8); if (j.multi) x.push(r[8], r[9]); x.push(r[10]); return x; }), {
      name: "재고", empty: "상품이 없습니다",
      fmt: function (i, v) { if (i === 6) return '<b class="' + (St.num(v) <= 0 ? "c-red" : St.num(v) <= 2 ? "c-amber" : "") + '">' + St.won(v) + "</b>"; },
      click: function (r) { item(r[1]); }
    });
    St.$("l_note").textContent = j.list.length >= 300 ? "300개까지 보여 줍니다. 찾기로 좁혀 주세요." : j.list.length + "개";
  }
  // 브랜드별 : 왼쪽 브랜드 합계, 누르면 오른쪽에 그 브랜드 상품 (매장 · 바코드 · 제품명 · 재고)
  function drawBrand(j) {
    var k = j.kpi;
    St.$("kpis").innerHTML =
      St.kpi("재고 상품", St.won(k.items) + "개", "수량 " + St.won(k.qty) + "개", "c-blue") +
      St.kpi("재고 금액 (원가)", St.money(k.cost) + "원", "판매가로 " + St.money(k.price) + "원") +
      St.kpi("품절 · 부족", St.won(k.outs) + " · " + St.won(k.low), "품절 (0 이하) · 1~2개", "c-red") +
      St.kpi("90일 안 팔림", St.won(k.slow) + "개", "재고는 있는데 판매 없음", "c-amber");
    St.table("list", [{t: "브랜드", n: 0}, {t: "재고", n: 1}, {t: "매입가", n: 1}, {t: "정가", n: 1}, {t: "판매가", n: 1}],
      j.brands.map(function (r) { return r.slice(1); }), {
        name: "재고_브랜드별", empty: "상품이 없습니다",
        click: function (r, i) { brand(j.brands[i][0], j.brands[i][1]); }
      });
    St.$("l_note").textContent = j.brands.length + "개 브랜드 · 금액 = 단가 × 재고 (매입가 = 입고가, 정가 = 상품 정가)";
    St.$("it_title").textContent = "브랜드 상품";
    St.$("item").innerHTML = '<div class="note">왼쪽 표에서 브랜드를 누르면 그 브랜드 상품의 매장별 재고가 나옵니다.</div>';
  }
  function brand(cd, nm) {
    St.get("/stat/stock_brand.json", {brand: cd, shop: St.f.shop}).then(function (j) {
      St.$("it_title").textContent = nm;
      St.table("item", [{t: "매장", n: 0}, {t: "바코드", n: 0}, {t: "제품명", n: 0}, {t: "매입가", n: 2}, {t: "재고수량", n: 1}], j.rows, {
        empty: "재고가 있는 상품이 없습니다",
        fmt: function (i, v) { if (i === 4) return '<b class="' + (St.num(v) <= 0 ? "c-red" : "") + '">' + St.won(v) + "</b>"; }
      });
      if (St.mobile()) St.$("item").scrollIntoView({behavior: "smooth"});
    }).catch(St.fail(St.$("item")));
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
<%@ include file="include/stat_bottom.jspf" %>
