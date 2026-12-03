<%@ page contentType="text/html; charset=UTF-8" pageEncoding="UTF-8" %>
<%@ include file="include/top.jspf" %>
<div class="filters" id="filters"></div>
<div id="out" style="display:flex;flex-direction:column;gap:14px">
  <div class="kpis" id="kpis"></div>
  <section class="panel"><div class="hd"><h2>보는 방법</h2></div><div class="chips" id="views"></div></section>
  <section class="panel"><div class="hd"><h2 id="g_title">그래프</h2></div><div id="graph"></div></section>
  <section class="panel"><div class="hd"><h2 id="t_title">표</h2><span class="note" id="t_note"></span></div><div id="tbl"></div></section>
</div>
<script>
(function () {
  var VIEWS = [["daily", "일별"], ["kind", "매출 구분"], ["daykind", "일별 · 매출 구분"], ["monkind", "월별 · 매출 구분"], ["monthly", "월별"], ["monuser", "월별 · 판매사원"], ["monbrand", "월별 · 브랜드"], ["monagency", "월별 · 여행사"], ["shop", "매장별"], ["hour", "시간대"], ["weekday", "요일"], ["item", "상품"], ["brand", "브랜드"],
               ["pay", "결제수단"], ["user", "판매사원"], ["cust", "국내 · 외국인 · 단체"], ["guide", "여행사 · 가이드"]];
  var view = new URLSearchParams(location.search).get("view") || "daily", data;
  if (SHOPS.length < 2) VIEWS = VIEWS.filter(function (v) { return v[0] !== "shop"; });
  St.chips("views", VIEWS, view, function (v) { view = v; var u = new URLSearchParams(location.search); u.set("view", v); history.replaceState(null, "", "?" + u); load(); });
  function load() {
    St.busy(St.$("out"), 1);
    var p = Object.assign({view: view}, St.f);
    St.get("/stat/sales.json", p).then(function (j) { data = j; draw(); }).catch(St.fail(St.$("tbl"))).then(function () { St.busy(St.$("out"), 0); });
  }
  function draw() {
    var j = data, k = j.kpi, nm = (VIEWS.filter(function (v) { return v[0] === view; })[0] || ["", ""])[1];
    St.$("kpis").innerHTML =
      St.kpi("순매출", St.money(k.net), "정상가 " + St.money(k.gross) + " · 할인 " + St.money(k.disc), "c-blue") +
      St.kpi("영수증", St.won(k.rcpt) + "건", "취소 · 반품 " + St.won(k.ret) + "건 (" + St.money(k.ret_amt) + ")") +
      St.kpi("객단가", St.won(k.rcpt ? k.net / k.rcpt : 0) + "원", "포인트 사용 " + St.money(k.pt)) +
      St.kpi("할인율", St.pct(k.disc, k.gross), "정상가 대비");
    if (j.chart === "piv") {
      var PAL = ["#1E5AA8", "#0E9F9A", "#7C3AED", "#DB2777", "#EA580C", "#CA8A04", "#0891B2", "#4D7C0F", "#94A3B8"];
      St.$("g_title").textContent = nm + " (상위 8 + 기타)";
      St.$("t_title").textContent = nm + " 표";
      St.$("t_note").textContent = j.table.rows.length + "줄" + (j.months.length < 2 ? " · 여러 달을 보려면 기간을 [올해] 처럼 넓히세요" : "") +
        (view === "monbrand" ? " · 판매 줄 금액 기준" : " · 순매출 (영수증) 기준") + (view === "monagency" ? " · 단체 판매만" : "");
      var se = j.series.map(function (x, i) { return {name: x.name, c: PAL[i] || "#94A3B8", v: x.v}; });
      if (j.months.length > 1) {
        St.stack("graph", j.months.map(function (m) { return m.slice(2); }), se, {h: 240});
        St.$("graph").insertAdjacentHTML("beforeend", St.legend(se.map(function (x) { return [x.c, x.name]; })));
      } else {
        St.hbars("graph", j.table.rows.map(function (r) { return [r[0], r[r.length - 2]]; }), {max: 15});
      }
      St.table("tbl", j.table.cols, j.table.rows, {name: "매출_" + nm});
      return;
    }
    if (j.chart === "stack") {
      var tr = j.table.rows, rr2 = tr.slice().reverse(), kc = j.kinds;
      St.$("g_title").textContent = nm;
      St.$("t_title").textContent = nm + " 표";
      St.$("t_note").textContent = tr.length + "줄 · 판매 줄 금액 기준 (영수증 전체 할인 · 포인트 사용 전)";
      St.stack("graph", rr2.map(function (r) { return view === "daykind" ? String(r[0]).slice(5) : String(r[0]).slice(2); }),
        kc.map(function (k, i) { return {name: k, c: St.KCOL[k] || "#94A3B8", v: rr2.map(function (r) { return r[i + 1]; })}; }), {h: 240});
      St.$("graph").insertAdjacentHTML("beforeend", St.legend(kc.map(function (k) { return [St.KCOL[k] || "#94A3B8", k]; })));
      St.table("tbl", j.table.cols, tr, {name: "매출_" + nm});
      return;
    }
    var t = j.table, ac = j.amtCol, rows = t.rows;
    St.$("g_title").textContent = nm + " 매출";
    St.$("t_title").textContent = nm + " 표";
    St.$("t_note").textContent = rows.length + "줄";
    if (j.chart === "hbar") St.hbars("graph", rows.map(function (r) { return [r[0] + (view === "item" ? " " + r[1] : ""), r[ac]]; }), {max: 15});
    else {
      var rr = view === "daily" ? rows.slice().reverse() : rows;
      var lb = rr.map(function (r) { return view === "daily" ? String(r[0]).slice(5) : view === "monthly" ? String(r[0]).slice(2) : r[0]; });
      if (j.chart === "line") St.line("graph", lb, [{v: rr.map(function (r) { return r[ac]; }), name: "순매출"}], {h: 220});
      else St.bars("graph", lb, [{v: rr.map(function (r) { return r[ac]; }), name: "순매출", c: view === "hour" ? "#0E9F9A" : "#1E5AA8"}], {h: 220});
    }
    if (view === "kind") {
      var tot = rows.reduce(function (x, r) { return x + St.num(r[3]); }, 0);
      t = {cols: t.cols.concat([{t: "비율", n: 0}]), rows: rows.map(function (r) { return r.concat([St.pct(r[3], tot)]); })};
      rows = t.rows;
      St.$("t_note").textContent = "판매 줄 금액 기준 (영수증 전체 할인 · 포인트 사용 전). 회원권은 판 날 매출, 관리할 때 차감은 [회원권] 보고서";
    }
    St.table("tbl", t.cols, rows, {name: "매출_" + nm});
  }
  St.redraw = function () { if (data) draw(); };
  St.filters({onGo: load});
  load();
})();
</script>
<%@ include file="include/bottom.jspf" %>
