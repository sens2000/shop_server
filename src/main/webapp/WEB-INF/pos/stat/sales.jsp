<%@ page contentType="text/html; charset=UTF-8" pageEncoding="UTF-8" %>
<%@ include file="include/stat_top.jspf" %>
<div class="filters" id="filters"></div>
<div id="out" style="display:flex;flex-direction:column;gap:14px">
  <div class="kpis" id="kpis"></div>
  <section class="panel"><div class="hd"><h2>보는 방법</h2><div class="chips" id="sk" title="소매 · 도매 (도매 = 도매 출고)"></div></div><div class="chips" id="views"></div></section>
  <section class="panel" id="g_panel"><div class="hd"><h2 id="g_title">그래프</h2></div><div id="graph"></div></section>
  <section class="panel"><div class="hd"><h2 id="t_title">표</h2><span class="note" id="t_note"></span></div><div id="tbl"></div></section>
</div>
<script>
(function () {
  // 2026-12-03 메뉴 뺌 : 매출 구분 · 일별 매출 구분 · 월별 매출 구분 · 월별 여행사 · 결제수단 · 국내 외국인 단체 · 여행사 가이드 (서버 sales.json 은 그대로)
  // 2026-12-04 메뉴 뺌 : 시간대 · 요일
  var VIEWS = [["daily", "일별"], ["rcpt", "영수건"], ["perf", "실적"], ["grade", "등급"], ["mgrgrade", "관리사+등급"], ["joinmon", "회원등록월판매"], ["memmon", "회원월별"], ["monthly", "월별"], ["monuser", "월별 · 판매사원"], ["monbrand", "월별 · 브랜드"], ["shop", "매장별"], ["item", "상품"], ["brand", "브랜드"],
               ["user", "판매사원"]];
  var view = new URLSearchParams(location.search).get("view") || "daily", data;
  // 등급 표 합계 줄 : 이익율 = 이익 합 / 매출액 합, 객단가 = 매출액 합 / 방문수 합, 비중 = 100%
  // 상품 · 브랜드 : 판매자 검색 (빈 값 = 전체, 두 화면이 같이 씀)
  var IM = {seller: ""};
  function itemFilter(j) {
    St.$("t_note").innerHTML = St.esc(j.table.rows.length + "줄") +
      ' · 판매자 <select class="in" id="im_seller" style="width:auto"><option value="">전체</option>' + (j.sellers || []).map(function (x) {
        return '<option value="' + St.esc(x.id) + '"' + (x.id === IM.seller ? " selected" : "") + ">" + St.esc(x.nm) + "</option>"; }).join("") + "</select>" +
      ' <span class="c-mute">· 판매자 = 판매사원 (없으면 POS 사용자)' + (view === "item" ? " · 금액 큰 순 500개까지" : " · 금액 = 판매 줄 금액, 판매원가 = 입고가 × 수량") + "</span>";
    St.$("im_seller").onchange = function () { IM.seller = this.value; load(); };
  }
  // 브랜드 합계 줄 : 이익율 = 이익 합 / 금액 합, 비중 100%
  function brandSum(cols) {
    var at = function (t) { for (var i = 0; i < cols.length; i++) if (cols[i].t === t) return i; return -1; };
    var amt = at("금액"), pf = at("이익"), o = {};
    if (at("이익율") >= 0 && pf >= 0) o[at("이익율")] = function (sum) { var a = sum(amt); return a ? sum(pf) * 100 / a : null; };
    if (at("비중") >= 0) o[at("비중")] = function (sum) { return sum(amt) ? 100 : null; };
    return o;
  }
  // 판매사원 : 재방문 설정일 (등록일 다음날부터 며칠 안에 다시 왔나, 기본 31일)
  var UM = {rdays: 31};
  function userFilter(j) {
    St.$("t_note").innerHTML = St.esc(j.table.rows.length + "줄") +
      ' · 재방문 설정일 <input class="in" id="um_rd" style="width:60px;text-align:right" value="' + St.esc(String(j.rdays || UM.rdays)) + '"> 일 ' +
      '<button class="btn sm" id="um_go">적용</button>' +
      ' <span class="c-mute">· 판매자 = 판매사원 (없으면 POS 사용자) · 방문수 = 영수증 (반품 · 취소 제외, 회원 하루 1번) · 개수 = 상품코드 0 · 00 제외 수량' +
      ' · 신규 = 등록일에 산 건수 · 신규매출 = 기간 안 등록 회원 매출 · 재방문 = 등록 다음날 ~ 설정일 안에 온 회원 수</span>';
    function go() { var v = parseInt(St.$("um_rd").value.replace(/[^0-9]/g, ""), 10); UM.rdays = v > 0 ? v : 31; load(); }
    St.$("um_go").onclick = go;
    St.$("um_rd").onkeydown = function (e) { if (e.key === "Enter") go(); };
  }
  // 판매사원 합계 줄 : 이익율 · 객단가 · 비중 · 객수량 · 개당판매 는 합계끼리 나눔
  function userSum(cols) {
    var at = function (t) { for (var i = 0; i < cols.length; i++) if (cols[i].t === t) return i; return -1; };
    var amt = at("매출"), pf = at("이익"), vis = at("방문수"), qty = at("개수"), o = {};
    if (at("이익율") >= 0 && pf >= 0) o[at("이익율")] = function (sum) { var a = sum(amt); return a ? sum(pf) * 100 / a : null; };
    o[at("객단가")] = function (sum) { var v = sum(vis); return v ? Math.round(sum(amt) / v) : null; };
    o[at("비중")] = function (sum) { return sum(amt) ? 100 : null; };
    o[at("객수량")] = function (sum) { var v = sum(vis); return v ? (sum(qty) / v).toFixed(2) : null; };
    o[at("개당판매")] = function (sum) { var q = sum(qty); return q ? Math.round(sum(amt) / q) : null; };
    return o;
  }
  // 월별 · 판매사원 : 기준월과 그 앞 2개월 (매출 · 방문수 · 객단가 · 전월대비)
  var MU = {bm: ""};
  function drawMonUser(j) {
    if (!MU.bm) MU.bm = j.bm || "";
    var br = view === "monbrand";
    St.$("t_title").textContent = br ? "월별 · 브랜드 표" : "월별 · 판매사원 표";
    St.$("t_note").innerHTML = St.esc(j.table.rows.length + "줄") +
      ' · 기준월 <input type="month" class="in" id="mu_bm" style="width:auto" value="' + St.esc(MU.bm) + '">' +
      ' <span class="c-mute">(' + St.esc(j.from3 || "") + " ~ " + St.esc(j.bm || "") + ") · " +
      (br ? "매출 = 판매 줄 금액, 이익 = 매출 - 판매원가 (입고가 × 수량)"
          : "판매사원 = 판매사원 (없으면 POS 사용자) · 매출 = 금액 - 할인 - 포인트사용 · 방문수 = 영수증 (반품 · 취소 제외, 회원 하루 1번)") +
      " · 전월대비 = 전월 매출 대비 증감 %</span>";
    St.$("mu_bm").onchange = function () { MU.bm = this.value; load(); };
    // 합계 줄 : 칸 제목으로 찾음.  객단가 = 매출 합 / 방문수 합, 이익율 = 이익 합 / 매출 합, 전월대비 = (이번 달 합 - 전월 합) / 전월 합
    var sc = {}, cols = j.table.cols, cur = -1, prv = -1, vis = -1, pf = -1;
    cols.forEach(function (c, i) {
      if (/ 매출$/.test(c.t)) { prv = cur; cur = i; vis = -1; pf = -1; }
      else if (c.t === "방문수") vis = i;
      else if (c.t === "이익") pf = i;
      else if (c.t === "객단가") (function (m, v) { sc[i] = function (sum) { var n = sum(v); return n ? Math.round(sum(m) / n) : null; }; })(cur, vis);
      else if (c.t === "이익율") (function (m, p) { sc[i] = function (sum) { var n = sum(m); return n ? sum(p) * 100 / n : null; }; })(cur, pf);
      else if (c.t === "전월대비") (function (m, p) { sc[i] = function (sum) { var n = sum(p); return n ? (sum(m) - n) * 100 / Math.abs(n) : null; }; })(cur, prv);
    });
    St.table("tbl", cols, j.table.rows, {name: (br ? "월별브랜드_" : "월별판매사원_") + (j.bm || ""), empty: "자료가 없습니다", sumCalc: sc});
    // 달마다 색 : 기준월-2 주황 · 기준월-1 초록 · 기준월 파랑 (제목은 조금 진하게).  칸을 끌어 옮겨도 색이 칸을 따라감
    var BG = [["#FFEDD5", "#FFF7ED"], ["#DCFCE7", "#F0FDF4"], ["#DBEAFE", "#EFF6FF"]], blk = [], m = -1;
    cols.forEach(function (c, i) { if (/ 매출$/.test(c.t)) m++; blk[i] = m; });
    var tb = St.$("tbl").querySelector("table");
    if (tb) [].forEach.call(tb.rows, function (tr) {
      var head = tr.parentNode.tagName === "THEAD" || tr.classList.contains("sum");   // 제목 · 합계 줄은 진하게
      [].forEach.call(tr.children, function (td, i) {
        var b = blk[i];
        if (b >= 0 && BG[b]) td.style.backgroundColor = BG[b][head ? 0 : 1];
      });
    });
  }
  // 회원월별 : 기준월 포함 6개월 회원별 월 실적.  검색 : 기준월 · 합계실적 (원 이상) · 총방문 (회 이상)
  var MM = {bm: "", amt: "", visit: "", mgr: ""};
  function drawMemMon(j) {
    if (!MM.bm) MM.bm = j.bm || "";
    function n2(v) { return v === "" ? "" : Number(v).toLocaleString("ko-KR"); }
    St.$("t_title").textContent = "회원월별 표";
    St.$("t_note").innerHTML = St.esc(j.table.rows.length + "명") +
      ' · 기준월 <input type="month" class="in" id="mm_bm" style="width:auto" value="' + St.esc(MM.bm) + '">' +
      ' <span class="c-mute">(' + St.esc(j.from6 || "") + ' ~ ' + St.esc(j.bm || "") + ')</span>' +
      ' · 관리사 <select class="in" id="mm_mgr" style="width:auto"><option value="">전체</option>' + (j.mgrs || []).map(function (x) {
        return '<option value="' + St.esc(x.id) + '"' + (x.id === MM.mgr ? " selected" : "") + ">" + St.esc(x.nm) + "</option>"; }).join("") + "</select>" +
      ' · 합계실적 <input class="in" id="mm_amt" style="width:110px;text-align:right" value="' + n2(MM.amt) + '" placeholder="제한 없음"> 원 이상' +
      ' · 총방문 <input class="in" id="mm_vis" style="width:60px;text-align:right" value="' + St.esc(MM.visit) + '" placeholder="-"> 회 이상 ' +
      '<button class="btn sm" id="mm_go">적용</button>' +
      ' <span class="c-mute">· 실적 = 현금 + 카드, 평균 = 합계 ÷ 6, 방문 = 영수증 (취소 · 반품 제외)' + (j.full ? "" : " · 이름 · 휴대폰 일부 가림") + "</span>";
    function go() {
      MM.bm = St.$("mm_bm").value;
      MM.amt = St.$("mm_amt").value.replace(/[^0-9-]/g, "");
      MM.visit = St.$("mm_vis").value.replace(/[^0-9]/g, "");
      MM.mgr = St.$("mm_mgr").value;
      load();
    }
    St.$("mm_go").onclick = go;
    St.$("mm_bm").onchange = go;
    St.$("mm_mgr").onchange = go;
    ["mm_amt", "mm_vis"].forEach(function (id) { St.$(id).onkeydown = function (e) { if (e.key === "Enter") go(); }; });
    var cols = j.table.cols, ti = -1, ai = -1;
    cols.forEach(function (c, i) { if (c.t === "합계") ti = i; if (c.t === "평균") ai = i; });
    var sc = {};
    if (ai >= 0 && ti >= 0) sc[ai] = function (sum) { return Math.round(sum(ti) / 6); };
    St.table("tbl", cols, j.table.rows, {name: "회원월별_" + (j.bm || ""), empty: "조건에 맞는 회원이 없습니다", sumCalc: sc});
  }
  // 회원등록월판매 : 검색 (판매자 · 등급, 빈 값 = 전체)
  var JM = {seller: "", grade: ""};
  function jmFilter(j) {
    function opt(list, cur) {
      return '<option value="">전체</option>' + (list || []).map(function (x) {
        return '<option value="' + St.esc(x) + '"' + (x === cur ? " selected" : "") + ">" + St.esc(x) + "</option>"; }).join("");
    }
    St.$("t_note").innerHTML = St.esc(j.table.rows.length + "줄") +
      ' · 판매자 <select class="in" id="jm_seller" style="width:auto">' + opt(j.sellers, JM.seller) + "</select>" +
      ' · 등급 <select class="in" id="jm_grade" style="width:auto">' + opt(j.grades, JM.grade) + "</select>" +
      ' <span class="c-mute">· 등록수 = 등록한 날 방문수 (매출일자 = 등록일자), 방문수 = 영수증 수 (반품 -1, 매출 · 현금 · 카드 모두 0 이면 0)</span>';
    St.$("jm_seller").onchange = function () { JM.seller = this.value; load(); };
    St.$("jm_grade").onchange = function () { JM.grade = this.value; load(); };
  }
  // 회원등록월판매 합계 줄 : 비중 100%, 이익율 = 이익 합 / 판매금액 합, 객단가 = 판매금액 합 / 방문수 합
  function joinSum(cols) {
    var o = {}, amt = -1, pf = -1, vis = -1, sh = [];
    cols.forEach(function (c, i) { if (c.t === "판매금액") amt = i; if (c.t === "이익") pf = i; if (c.t === "방문수") vis = i; if (c.t === "비중") sh.push(i); });
    // 비중 : 바로 앞쪽 기준 칸 (판매금액 · 이익 · 방문수) 의 비중 → 합계 100%
    sh.forEach(function (i) {
      var b = [amt, pf, vis].filter(function (x) { return x >= 0 && x < i; }).sort(function (a, c) { return c - a; })[0];
      o[i] = function (sum) { return b !== undefined && sum(b) ? 100 : null; };
    });
    cols.forEach(function (c, i) {
      if (c.t === "이익율" && pf >= 0) o[i] = function (sum) { var a = sum(amt); return a ? sum(pf) * 100 / a : null; };
      if (c.t === "객단가") o[i] = function (sum) { var v = sum(vis); return v ? Math.round(sum(amt) / v) : null; };
    });
    return o;
  }
  function gradeSum(cols) {
    var at = function (t) { for (var i = 0; i < cols.length; i++) if (cols[i].t === t) return i; return -1; };
    var amt = at("매출액"), pf = at("이익"), vis = at("방문수"), o = {};
    if (at("이익율") >= 0 && pf >= 0) o[at("이익율")] = function (sum) { var a = sum(amt); return a ? sum(pf) * 100 / a : null; };
    if (at("객단가") >= 0) o[at("객단가")] = function (sum) { var v = sum(vis); return v ? Math.round(sum(amt) / v) : null; };
    if (at("비중") >= 0) o[at("비중")] = function (sum) { return sum(amt) ? 100 : null; };
    return o;
  }
  if (SHOPS.length < 2) VIEWS = VIEWS.filter(function (v) { return v[0] !== "shop"; });
  if (!VIEWS.some(function (v) { return v[0] === view; })) view = "daily";   // 뺀 메뉴 주소로 들어오면 일별
  St.chips("views", VIEWS, view, function (v) { view = v; var u = new URLSearchParams(location.search); u.set("view", v); history.replaceState(null, "", "?" + u); load(); });
  // 소매 · 도매 : 전체 / 소매만 / 도매만 (도매 = POS 도매 출고)
  var SK = new URLSearchParams(location.search).get("sk") || "";
  St.chips("sk", [["", "소매 + 도매"], ["R", "소매"], ["W", "도매"]], SK, function (v) { SK = v; var u = new URLSearchParams(location.search); if (v) u.set("sk", v); else u.delete("sk"); history.replaceState(null, "", "?" + u); load(); });
  function load() {
    St.busy(St.$("out"), 1);
    var p = Object.assign({view: view, sk: SK}, St.f);
    if (view === "perf") { p.amt1 = AMT[0]; p.amt2 = AMT[1]; }
    if (view === "joinmon") { p.seller = JM.seller; p.grade = JM.grade; }
    if (view === "user") p.rdays = UM.rdays;
    if (view === "monuser" || view === "monbrand") p.bm = MU.bm;
    if (view === "item" || view === "brand") p.seller = IM.seller;
    if (view === "memmon") { p.bm = MM.bm; p.amt = MM.amt; p.visit = MM.visit; p.mgr = MM.mgr; }
    St.get("/stat/sales.json", p).then(function (j) { data = j; draw(); }).catch(St.fail(St.$("tbl"))).then(function () { St.busy(St.$("out"), 0); });
  }
  function draw() {
    var j = data, k = j.kpi, nm = (VIEWS.filter(function (v) { return v[0] === view; })[0] || ["", ""])[1];
    var pf = view === "perf";   // 실적 : 위 숫자 카드 · 그래프 없이 표만
    St.$("kpis").style.display = pf ? "none" : "";
    // 그래프 없이 표만 : 실적 · 월별 · 월별 판매사원 · 월별 브랜드 · 상품 · 브랜드 · 판매사원 (2026-12-04)
    var noG = pf || ["rcpt", "grade", "mgrgrade", "joinmon", "memmon", "monthly", "monuser", "monbrand", "item", "brand", "user"].indexOf(view) >= 0;
    St.$("g_panel").style.display = noG ? "none" : "";
    if (noG) St.$("graph").innerHTML = "";
    if (pf) { drawPerf(j); return; }
    if (view === "memmon") { St.$("kpis").style.display = "none"; drawMemMon(j); return; }
    if (view === "monuser" || view === "monbrand") { St.$("kpis").style.display = "none"; drawMonUser(j); return; }
    St.$("kpis").innerHTML =
      // 순매출 = 매출 - 할인 - 포인트사용, 매출이익 = 현금 + 카드 - 판매원가
      St.kpi("순매출", St.money(k.net), "매출 " + St.money(k.gross) + " · 할인 " + St.money(k.disc) + " · 포인트사용 " + St.money(k.pt), "c-blue") +
      St.kpi("영수증", St.won(k.rcpt) + "건", "취소 · 반품 " + St.won(k.ret) + "건 (" + St.money(k.ret_amt) + ")") +
      St.kpi("객단가", St.won(k.rcpt ? St.num(k.net) / k.rcpt : 0) + "원", "현금 " + St.money(k.cash) + " · 카드 " + St.money(k.card)) +
      (j.hasCost ? St.kpi("매출이익", St.money(St.num(k.cash) + St.num(k.card) - St.num(k.cost)),
                          "판매원가 " + St.money(k.cost) + " · 이익률 " + St.pct(St.num(k.cash) + St.num(k.card) - St.num(k.cost), k.net))
                 : St.kpi("할인율", St.pct(k.disc, k.gross), "매출 대비")) +
      (j.hasWs && k.net_w != null && St.num(k.net_w) !== 0 ? St.kpi("소매 · 도매", St.money(k.net_r) + " · " + St.money(k.net_w),
                 "도매 " + St.pct(k.net_w, k.net) + " (도매 출고)", "c-teal") : "");
    // 카드가 5개면 한 줄에 5칸
    St.$("kpis").className = "kpis" + (St.$("kpis").querySelectorAll(".kpi").length === 5 ? " k5" : "");
    if (j.chart === "piv") {
      var PAL = ["#1E5AA8", "#0E9F9A", "#7C3AED", "#DB2777", "#EA580C", "#CA8A04", "#0891B2", "#4D7C0F", "#94A3B8"];
      St.$("g_title").textContent = nm + " (상위 8 + 기타)";
      St.$("t_title").textContent = nm + " 표";
      St.$("t_note").textContent = j.table.rows.length + "줄" + (j.months.length < 2 ? " · 여러 달을 보려면 기간을 [올해] 처럼 넓히세요" : "") +
        (view === "monbrand" ? " · 판매 줄 금액 기준" : " · 순매출 (영수증) 기준") + (view === "monagency" ? " · 단체 판매만" : "");
      var se = j.series.map(function (x, i) { return {name: x.name, c: PAL[i] || "#94A3B8", v: x.v}; });
      if (noG) {
        // 그래프 없음
      } else if (j.months.length > 1) {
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
    St.$("t_note").textContent = rows.length + "줄" + (view === "rcpt" ? " · 영수증 1장씩, 최근 순 (10000건까지) · 순매출 = 매출 − 할인 − 포인트사용" : "");
    if (noG) {
      // 그래프 없음
    } else if (j.chart === "hbar") St.hbars("graph", rows.map(function (r) { return [r[0] + (view === "item" ? " " + r[1] : ""), r[ac]]; }), {max: 15});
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
    if (view === "rcpt") { drawRcpt(j, t, nm); return; }
    if (view === "joinmon") jmFilter(j);
    if (view === "user") userFilter(j);
    if (view === "item" || view === "brand") itemFilter(j);
    St.table("tbl", t.cols, rows, {name: "매출_" + nm,
      sumCalc: view === "grade" || view === "mgrgrade" ? gradeSum(t.cols) : view === "joinmon" ? joinSum(t.cols) : view === "user" ? userSum(t.cols) : view === "brand" ? brandSum(t.cols) : null,
      fmt: view === "user" ? function (i, v) { if (t.cols[i].t === "객수량") return v === null || v === undefined || v === "" ? "" : St.num(v).toFixed(2); } : null});
  }
  // ---------------------------------------------------------------- 영수건 : 왼쪽 영수증 목록, 줄을 누르면 오른쪽에 그 영수증 상세 (상품 · 결제)
  function drawRcpt(j, t, nm) {
    St.$("tbl").innerHTML = '<div style="display:flex;gap:14px;align-items:flex-start;flex-wrap:wrap">' +
      '<div id="rc_list" style="flex:1 1 560px;min-width:0;max-height:72vh;overflow:auto"></div>' +
      '<div id="rc_det" style="flex:0 0 400px;max-width:100%;position:sticky;top:8px;border:1px solid #e2e8f0;border-radius:10px;padding:12px;background:#fff">' +
      '<div class="empty">영수증을 누르면 상세 매출이 나옵니다</div></div></div>';
    St.table("rc_list", t.cols, t.rows, {name: "매출_" + nm, empty: "기간 안에 영수증이 없습니다", click: function (r) {
      var key = String(r[2]), shop = j.rshop || "", no = key, k = key.indexOf(" · ");
      if (k > 0) { shop = key.slice(0, k); no = key.slice(k + 3); }
      rcptDetail(shop, no);
    }});
  }
  function rcptDetail(shop, no) {
    var el = St.$("rc_det");
    el.innerHTML = '<div class="empty">불러오는 중…</div>';
    St.get("/stat/rcpt_detail.json", {shop: shop, no: no}).then(function (d) {
      if (!d.ok) { el.innerHTML = '<div class="empty">' + St.esc(d.err || "오류") + "</div>"; return; }
      var h = d.h, row = function (a, b, c) { return '<div style="display:flex;justify-content:space-between;padding:2px 0' + (c ? ";" + c : "") + '"><span class="c-mute">' + a + "</span><span>" + b + "</span></div>"; };
      var st = h.st === "정상" ? "" : ' <span class="neg">[' + St.esc(h.st) + "]</span>";
      el.innerHTML = '<div style="font-weight:700;font-size:15px;margin-bottom:6px">영수증 ' + St.esc(h.sale_no) + st + "</div>" +
        row("일시", St.esc(h.dt + " " + (h.tm || ""))) + row("회원", St.esc(h.mem)) + row("판매자", St.esc(h.user)) +
        '<div id="rc_items" style="margin:10px 0"></div>' +
        row("매출 (정상가)", St.won(h.tot_amt)) + row("할인", St.won(h.disc_amt)) + row("포인트사용", St.won(h.use_point)) +
        row("<b>순매출</b>", "<b>" + St.won(h.net) + "</b>", "border-top:1px solid #e2e8f0;margin-top:4px;padding-top:6px") +
        row("현금", St.won(h.cash)) + row("카드", St.won(h.card)) +
        '<div style="margin-top:10px;font-weight:600">결제</div><div id="rc_pays"></div>';
      St.table("rc_items", [{t: "상품", n: 0}, {t: "브랜드", n: 0}, {t: "수량", n: 1}, {t: "단가", n: 2}, {t: "할인", n: 1}, {t: "금액", n: 1}], d.items, {empty: "상품 줄이 없습니다", filter: false});
      St.table("rc_pays", [{t: "결제수단", n: 0}, {t: "금액", n: 1}], d.pays, {empty: "결제 내역이 없습니다", total: false, filter: false});
    }).catch(function (e) { el.innerHTML = '<div class="empty">' + St.esc(e && e.message ? e.message : "오류") + "</div>"; });
  }
  // ---------------------------------------------------------------- 실적 : 조회구분 기간실적 (조회 기간 from ~ to), 회원별.  체크한 회원에게 문자
  var PSEL = {}, AMT = ["", ""];   // 검색 옵션 : 기간실적금액 (빈 칸 = 제한 없음, 처음에는 무제한)
  function shopNm(no) { var s = SHOPS.filter(function (x) { return x.no === no; })[0]; return s && s.nm ? s.nm : no; }
  function drawPerf(j) {
    var R = j.perf || [], multi = R.some(function (x) { return x.shop !== (R[0] || {}).shop; });
    St.$("t_title").textContent = "회원 실적 표";
    function n2(v) { return v === "" ? "" : Number(v).toLocaleString("ko-KR"); }
    St.$("t_note").innerHTML = "조회구분 : <b>기간실적</b> " + St.esc(j.from || St.f.from || "") + " ~ " + St.esc(j.to || St.f.to || "") +
      ' · 기간실적금액 <input class="in" id="pf_a1" style="width:110px;text-align:right" value="' + n2(AMT[0]) + '" placeholder="제한 없음"> ~ ' +
      '<input class="in" id="pf_a2" style="width:110px;text-align:right" value="' + n2(AMT[1]) + '" placeholder="제한 없음"> 원 ' +
      '<button class="btn sm" id="pf_go">적용</button>' +
      " · " + R.length + "명" + " · 방문수 = 영수증 (취소 · 반품 제외), 객단가 = 실적 ÷ 방문수" +
      (j.full ? "" : " · 이름 · 휴대폰은 가려서 보여 줌") +
      (j.send ? ' <button class="btn sm" id="pf_send" style="margin-left:8px">고른 회원에게 문자</button> <span id="pf_cnt" class="c-mute"></span>' : "");
    PSEL = {};
    var cols = (j.send ? [{t: '<input type="checkbox" id="pf_all" title="휴대폰 있는 회원 모두">', n: "h"}] : [])
      .concat(multi ? [{t: "매장", n: 0}] : []).concat([{t: "등급", n: 0}, {t: "성명", n: 0}, {t: "생일", n: 0}, {t: "전화번호", n: 0},
        {t: "기간실적", n: 1}, {t: "방문수", n: 1}, {t: "객단가", n: 2}]);
    var rows = R.map(function (x, i) {
      var r = [];
      if (j.send) r.push(+x.hpok ? '<input type="checkbox" data-i="' + i + '">' : '<span class="c-mute" title="휴대폰 없음">-</span>');
      if (multi) r.push(shopNm(x.shop));
      return r.concat([x.grade || "", x.nm || x.no, x.birth || "", x.hp || "", x.amt, x.visit, x.avg]);
    });
    // th 의 체크박스는 글자로 이스케이프되므로 그린 뒤 바꿔 넣음
    St.table("tbl", cols.map(function (c, i) { return i === 0 && j.send ? {t: "", n: "h"} : c; }), rows, {empty: "기간 안에 구매한 회원이 없습니다"});
    var th = St.$("tbl").querySelector("thead th");
    if (j.send && th) th.innerHTML = '<input type="checkbox" id="pf_all" title="휴대폰 있는 회원 모두">';
    // 엑셀 받기 : 체크 칸 없이
    var xc = (multi ? [{t: "매장", n: 0}] : []).concat([{t: "회원번호", n: 0}, {t: "등급", n: 0}, {t: "성명", n: 0}, {t: "생일", n: 0}, {t: "전화번호", n: 0},
      {t: "기간실적", n: 1}, {t: "방문수", n: 1}, {t: "객단가", n: 2}]);
    St.lastTable = {name: "회원실적", cols: xc, rows: R.map(function (x) {
      return (multi ? [x.shop] : []).concat([x.no, x.grade || "", x.nm || "", x.birth || "", x.hp || "", x.amt, x.visit, x.avg]); })};
    function amtGo() {
      AMT = [St.$("pf_a1").value.replace(/[^0-9-]/g, ""), St.$("pf_a2").value.replace(/[^0-9-]/g, "")];
      if (AMT[0] !== "" && AMT[1] !== "" && +AMT[0] > +AMT[1]) { St.toast("앞 금액이 뒤 금액보다 큽니다"); return; }
      load();
    }
    St.$("pf_go").onclick = amtGo;
    ["pf_a1", "pf_a2"].forEach(function (id) {
      St.$(id).onkeydown = function (e) { if (e.key === "Enter") amtGo(); };
      St.$(id).onblur = function () { var v = this.value.replace(/[^0-9-]/g, ""); this.value = n2(v); };
    });
    if (!j.send) return;
    function cnt() { St.$("pf_cnt").textContent = Object.keys(PSEL).length ? Object.keys(PSEL).length + "명 고름" : "휴대폰 있는 회원만 고를 수 있습니다"; }
    St.$("tbl").querySelectorAll("tbody input[data-i]").forEach(function (c) {
      c.onclick = function (e) { e.stopPropagation(); };
      c.onchange = function () { var x = R[+c.getAttribute("data-i")]; if (c.checked) PSEL[x.shop + "|" + x.no] = x; else delete PSEL[x.shop + "|" + x.no]; cnt(); };
    });
    if (St.$("pf_all")) St.$("pf_all").onchange = function () {
      var on = this.checked;
      St.$("tbl").querySelectorAll("tbody input[data-i]").forEach(function (c) { c.checked = on; c.onchange(); });
    };
    St.$("pf_send").onclick = function () {
      var sel = Object.keys(PSEL).map(function (k) { return PSEL[k]; });
      if (!sel.length) { St.toast("문자 보낼 회원을 체크하세요"); return; }
      var shops = sel.map(function (x) { return x.shop; }).filter(function (v, i, a) { return a.indexOf(v) === i; });
      if (shops.length > 1) { alert("문자는 매장마다 따로 보냅니다. 위의 매장을 하나만 골라 조회한 뒤 체크하세요."); return; }
      if (!SHOPS.some(function (x) { return x.no === shops[0]; })) { alert("같은 그룹의 다른 매장 회원입니다. 그 매장 아이디로 보내 주세요."); return; }
      if (sel.length > 1000) { alert("한 번에 1000명까지 보낼 수 있습니다. (지금 " + sel.length + "명)"); return; }
      try { sessionStorage.setItem("st_pick", JSON.stringify({shop: shops[0], rows: sel.map(function (x) { return {no: x.no, nm: x.nm}; })})); }
      catch (e) { St.toast("브라우저가 고른 명단을 넘기지 못했습니다"); return; }
      location.href = CTX + "/stat/msg?pick=1&kind=S&shop=" + encodeURIComponent(shops[0]);
    };
    cnt();
  }
  St.redraw = function () { if (data) draw(); };
  St.filters({onGo: load});
  // 회원이 나오는 표 (실적 · 회원월별 · 영수건) 엑셀 받기는 본사 관리자만 (2026-12-13)
  if (WHO.kind !== "H" && St.$("f_xls")) {
    var xls0 = St.$("f_xls").onclick;
    St.$("f_xls").onclick = function () {
      if (["perf", "memmon", "rcpt"].indexOf(view) >= 0) { St.toast("회원 자료 엑셀 받기는 본사 관리자만 할 수 있습니다"); return; }
      xls0.apply(this, arguments);
    };
  }
  load();
})();
</script>
<%@ include file="include/stat_bottom.jspf" %>
