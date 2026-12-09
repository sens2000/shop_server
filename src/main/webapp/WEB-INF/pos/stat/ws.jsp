<%@ page contentType="text/html; charset=UTF-8" pageEncoding="UTF-8" %>
<%@ include file="include/stat_top.jspf" %>
<div class="filters" id="filters"></div>
<div id="out" style="display:flex;flex-direction:column;gap:14px">
  <div class="kpis k5" id="kpis"></div>
  <div class="row r32">
    <section class="panel"><div class="hd"><h2>도매 거래처 · 미수</h2></div><div id="cust"></div>
      <span class="note">출고 · 할인 · 받은 돈 · 외상 · 수금은 고른 기간,  지금 미수는 기간과 관계없이 매장 POS 가 계산한 지금 남은 금액 (이월 + 외상 − 수금) 입니다.</span></section>
    <section class="panel"><div class="hd"><h2>일별 소매 · 도매 매출</h2></div><div id="g_daily"></div></section>
  </div>
  <section class="panel"><div class="hd"><h2>더 보기</h2><div class="chips" id="views"></div></div><div id="more"></div></section>
</div>
<script>
(function () {
  var VIEWS = [["slips", "출고 · 수금 내역"], ["item", "품목별 출고"], ["daily", "일별 소매 · 도매"], ["month", "월별 소매 · 도매"], ["shop", "매장별"]];
  if (SHOPS.length < 2) VIEWS = VIEWS.filter(function (v) { return v[0] !== "shop"; });
  var view = "slips", data;
  St.chips("views", VIEWS, view, function (v) { view = v; load(); });
  function load() {
    St.busy(St.$("out"), 1);
    St.get("/stat/ws.json", Object.assign({view: view}, St.f)).then(function (j) { data = j; draw(); }).catch(St.fail(St.$("cust"))).then(function () { St.busy(St.$("out"), 0); });
  }
  function draw() {
    var j = data, k = j.kpi, tot = St.num(k.retail) + St.num(k.ws);
    var pct = tot ? Math.round(St.num(k.ws) * 1000 / tot) / 10 : 0;
    St.$("kpis").innerHTML =
      St.kpi("소매 매출", St.money(k.retail) + "원", "도매 출고 제외") +
      St.kpi("도매 매출", St.money(k.ws) + "원", "출고 " + St.won(k.ws_cnt) + "건 · 전체의 " + pct + "%", "c-blue") +
      St.kpi("도매 출고 · 할인", St.money(k.ws_tot), "할인 " + St.money(k.ws_dc)) +
      St.kpi("받은 돈 · 수금", St.money(St.num(k.ws_paid) + St.num(k.col)) + "원", "출고 때 " + St.money(k.ws_paid) + " · 수금 " + St.money(k.col) + (St.num(k.col_dc) ? " (할인 " + St.money(k.col_dc) + ")" : "")) +
      St.kpi("지금 미수", St.money(k.misu) + "원", "거래처 " + St.won(k.misu_cnt) + "곳 / " + St.won(k.cust) + "곳", "c-red");
    var cc = [];
    if (j.multi) cc.push({t: "매장", n: 0});
    cc = cc.concat([{t: "거래처", n: 0}, {t: "출고", n: 1}, {t: "출고 금액", n: 1}, {t: "할인", n: 1}, {t: "받은 돈", n: 1}, {t: "외상", n: 1},
      {t: "수금", n: 1}, {t: "지금 미수", n: 1}, {t: "여신 한도", n: 2}]);
    var rows = j.custs.map(function (r) { return r.slice(0, r.length - 1); });   // 끝 칸 (코드) 은 표에 안 보임
    St.table("cust", cc, rows, {name: "도매거래처미수", empty: "도매 거래처가 없습니다",
      fmt: function (c, v, r) {
        var mi = cc.length - 2, lm = cc.length - 1;
        if (c === mi && St.num(r[lm]) > 0 && St.num(v) > St.num(r[lm])) return '<span class="neg" title="여신 한도 넘음">' + St.won(v) + "</span>";
        if (c === lm) return St.num(v) ? St.won(v) : "";
      }});
    St.bars("g_daily", j.daily.map(function (r) { return r[0].slice(5); }),
      [{v: j.daily.map(function (r) { return r[1]; }), name: "소매", c: "#0E9F9A"}, {v: j.daily.map(function (r) { return r[2]; }), name: "도매", c: "#1E5AA8"}], {h: 240});
    if (j.table) St.table("more", j.table.cols, j.table.rows, {name: "도매_" + view});
    St.lastTable = {name: "도매거래처미수", cols: cc, rows: rows};
  }
  St.redraw = function () { if (data) draw(); };
  St.filters({onGo: load});
  load();
})();
</script>
<%@ include file="include/stat_bottom.jspf" %>
