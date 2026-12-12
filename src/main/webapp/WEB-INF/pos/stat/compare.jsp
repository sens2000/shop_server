<%@ page contentType="text/html; charset=UTF-8" pageEncoding="UTF-8" %>
<%@ include file="include/stat_top.jspf" %>
<div class="filters" id="filters"></div>
<div id="out" style="display:flex;flex-direction:column;gap:14px">
  <div class="kpis" id="kpis"></div>
  <section class="panel"><div class="hd"><h2>월별 매출 · 매입 · 판매 원가 (12개월)</h2></div><div id="g_mon"></div><div id="g_leg"></div></section>
  <section class="panel"><div class="hd" style="gap:14px"><h2 style="margin-right:0">매입 · 매출 대비</h2><div class="chips" id="units"></div><span id="d_search" style="display:flex;align-items:center;gap:6px;font-size:13px"></span></div><div class="note" id="d_note"></div><div id="daily"></div></section>
  <section class="panel"><div class="note">판매 원가 = 판매 수량 × 상품 입고가 (상품에 등록된 원가).  이익 (예상) = 매출 − 판매 원가.  카드 수수료 · 임대료 · 인건비는 넣지 않았습니다.  매입은 입고 전표 합계 (부가세 포함) 입니다.</div></section>
</div>
<script>
(function () {
  var data;
  function load() {
    St.busy(St.$("out"), 1);
    St.get("/stat/compare.json", St.f).then(function (j) { data = j; draw(); }).catch(St.fail(St.$("g_mon"))).then(function () { St.busy(St.$("out"), 0); });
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
    St.$("g_leg").innerHTML = St.legend([["#1E5AA8", "매출"], ["#0E9F9A", "매입"], ["#F59E0B", "판매 원가"]]) +
      (j.stat ? "" : '<div class="alert amber">매입 · 원가 표가 없습니다 (sql/add_stat.sql 실행 필요). 매출만 보여 줍니다.</div>');
  }

  // 매입 · 매출 대비 표 : [일별] · [월별].  판매자 검색 (매출에만, 매입은 전체), 재방문 설정일 (기본 31일)
  var DM = {unit: "day", seller: "", rdays: 31}, dd;
  St.chips("units", [["day", "일별"], ["month", "월별"], ["brand", "브랜드"]], DM.unit, function (v) { DM.unit = v; loadDaily(); });
  function loadDaily() {
    St.busy(St.$("daily"), 1);
    var br = DM.unit === "brand";
    St.get(br ? "/stat/compare_brand.json" : "/stat/compare_daily.json",
      Object.assign(br ? {seller: DM.seller} : {unit: DM.unit, seller: DM.seller, rdays: DM.rdays}, St.f)).then(function (j) { dd = j; drawDaily(); })
      .catch(function (e) { dd = null; St.$("d_note").innerHTML = ""; St.fail(St.$("daily"))(e); }).then(function () { St.busy(St.$("daily"), 0); });
  }
  // 검색 : 전체 / 판매자 (매출 · 판매에만, 매입은 늘 전체)
  function seller(j) {
    St.$("d_search").innerHTML = '<b>검색</b> <select class="in" id="d_seller" style="width:auto"><option value="">전체</option>' +
      (j.sellers || []).map(function (x) {
        return '<option value="' + St.esc(x.id) + '"' + (x.id === DM.seller ? " selected" : "") + ">" + St.esc(x.nm) + "</option>"; }).join("") + "</select>" +
      ' <span class="c-mute">(매입은 전체)</span>';
    St.$("d_seller").onchange = function () { DM.seller = this.value; loadDaily(); };
  }
  function drawDaily() {
    if (dd && dd.unit === "brand") { drawBrand(); return; }
    var j = dd, t = j.table, cols = t.cols, mon = j.unit === "month";
    St.$("d_note").innerHTML = St.esc(t.rows.length + (mon ? "개월" : "일")) +
      ' · 재방문 설정일 <input class="in" id="d_rd" style="width:60px;text-align:right" value="' + St.esc(String(j.rdays || DM.rdays)) + '"> 일 ' +
      '<button class="btn sm" id="d_go">적용</button>' +
      ' <span class="c-mute">· ' + (mon ? "월별은 조회 기간을 달로 묶음" : "일별") +
      ' · 판매자 검색은 매출에만 (매입은 전체) · 영수건 = 영수증 수 (반품 · 취소 제외) · 판매금액 = 정상가 합 · 매출 = 판매금액 − 할인 − 포인트사용 · 할인 = 할인 + 포인트사용' +
      (j.hasCost ? " · 이익 = 현금 + 카드 − 판매원가" : "") +
      ' · 방문수 = 영수증 (반품 · 취소 제외, 회원 하루 1번) · 객단가 = 매출 ÷ 방문수 · 신규 = 등록일에 산 건수 · 신규매출 = 기간 안 등록 회원 매출' +
      ' · 재방문 = 등록 다음날 ~ 설정일 안에 온 회원 수</span>' +
      (j.inCash ? "" : ' <span class="c-mute">· 매입현금 (지급액) · 매입할인은 sql/add_in_cash.sql 실행 후 POS 가 보낸 매입부터 나옵니다</span>');
    seller(j);
    function go() { var v = parseInt(St.$("d_rd").value.replace(/[^0-9]/g, ""), 10); DM.rdays = v > 0 ? v : 31; loadDaily(); }
    St.$("d_go").onclick = go;
    St.$("d_rd").onkeydown = function (e) { if (e.key === "Enter") go(); };
    // 합계 줄 : 이익율 = 이익 합 / 매출 합
    var at = function (n) { for (var i = 0; i < cols.length; i++) if (cols[i].t === n) return i; return -1; };
    var sc = {}, amt = at("매출"), pf = at("이익"), vis = at("방문수");
    if (at("이익율") >= 0 && pf >= 0) sc[at("이익율")] = function (sum) { var a = sum(amt); return a ? sum(pf) * 100 / a : null; };
    // 객단가 = 매출 합 / 방문수 합
    if (at("객단가") >= 0) sc[at("객단가")] = function (sum) { var v = sum(vis); return v ? Math.round(sum(amt) / v) : null; };
    St.table("daily", cols, t.rows, {name: mon ? "월별매입매출" : "일별매입매출", sumCalc: sc});
  }
  // 브랜드별 : 판매 (판매자 검색) · 매입 (전체) · 판매가재고 (지금)
  function drawBrand() {
    var j = dd, t = j.table, cols = t.cols;
    St.$("d_note").innerHTML = St.esc(t.rows.length + "개 브랜드") +
      ' <span class="c-mute">· 판매자 검색은 판매에만 (매입 · 재고는 전체) · 판매금액 = 판매가 × 수량 · 할인 = 정가금액 (상품 판매가 × 수량) − 판매금액' +
      ' · 고객수 = 기간 안 그 브랜드를 산 회원 수' + (j.hasCost ? " · 이익 = 판매금액 − 매입금액 (판매 줄 입고가 × 수량)" : "") +
      ' · 매입금액 = 입고 금액 · 매입율 = 매입금액 ÷ (상품 판매가 × 입고수량) · 판매가재고 = 지금 재고 × 상품 판매가</span>';
    seller(j);
    // 합계 줄 : 비율 · 비중 = 100%, 이익율 = 이익 합 / 판매금액 합, 매입율 = 매입금액 합 / 입고 정가금액 합 (서버 합계)
    var idx = function (n, from) { for (var i = from || 0; i < cols.length; i++) if (cols[i].t === n) return i; return -1; };
    var sc = {}, amt = idx("판매금액"), pf = idx("이익"), inAmt = idx("매입금액");
    sc[idx("비율")] = function (sum) { return sum(amt) ? 100 : null; };
    if (pf >= 0) {
      sc[idx("이익율")] = function (sum) { var a = sum(amt); return a ? sum(pf) * 100 / a : null; };
      sc[idx("비중")] = function (sum) { return sum(pf) ? 100 : null; };
    }
    sc[idx("매입율")] = function (sum) { var l = St.num(j.tot.inList); return l ? sum(inAmt) * 100 / l : null; };
    sc[idx("비중", inAmt)] = function (sum) { return sum(inAmt) ? 100 : null; };
    St.table("daily", cols, t.rows, {name: "브랜드별매입매출", sumCalc: sc});
  }
  St.redraw = function () { if (data) draw(); if (dd) drawDaily(); };
  St.filters({onGo: function () { load(); loadDaily(); }});
  load();
  loadDaily();
})();
</script>
<%@ include file="include/stat_bottom.jspf" %>
