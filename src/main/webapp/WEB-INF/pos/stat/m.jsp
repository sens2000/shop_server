<%@ page contentType="text/html; charset=UTF-8" pageEncoding="UTF-8" %>
<%@ taglib prefix="c" uri="http://java.sun.com/jsp/jstl/core" %>
<%@ taglib prefix="fn" uri="http://java.sun.com/jsp/jstl/functions" %>
<c:set var="ctx" value="${pageContext.request.contextPath}"/>
<%-- 스마트폰 매출관리 (2026-12-13) : 본사 통계 아이디로 로그인.  자료는 PC 통계와 같은 JSON (sales · dash · rcpt_detail · purchase · stock · members) --%>
<!DOCTYPE html>
<html lang="ko">
<head>
<meta charset="utf-8">
<meta name="viewport" content="width=device-width,initial-scale=1,viewport-fit=cover">
<meta name="theme-color" content="#0F2747">
<meta name="robots" content="noindex">
<meta name="apple-mobile-web-app-capable" content="yes">
<meta name="mobile-web-app-capable" content="yes">
<title>매출관리 - SHOP2026</title>
<style>
  :root { --bg:#F2F5F9; --card:#fff; --ink:#152238; --mute:#6B7A90; --line:#E3E8EF; --pri:#1E5AA8; --navy:#0F2747; --teal:#0E9F9A; --red:#D23B3B; --amber:#B7791F; }
  * { box-sizing: border-box; -webkit-tap-highlight-color: transparent; }
  html, body { margin: 0; background: var(--bg); color: var(--ink); font: 15px/1.45 -apple-system, "Apple SD Gothic Neo", "Malgun Gothic", "맑은 고딕", sans-serif; }
  body { padding-bottom: calc(64px + env(safe-area-inset-bottom)); }
  header { position: sticky; top: 0; z-index: 20; background: var(--navy); color: #fff; padding: calc(10px + env(safe-area-inset-top)) 14px 10px; }
  header .top { display: flex; align-items: center; gap: 8px; }
  header .top b { font-size: 17px; flex: 1; white-space: nowrap; overflow: hidden; text-overflow: ellipsis; }
  header .top a { color: #9FB6D6; font-size: 13px; text-decoration: none; padding: 4px 6px; }
  header select { margin-top: 8px; width: 100%; height: 38px; border-radius: 9px; border: 0; padding: 0 10px; font-size: 15px; background: #1B3A63; color: #fff; }
  .per { display: flex; gap: 6px; overflow-x: auto; margin-top: 8px; scrollbar-width: none; }
  .per::-webkit-scrollbar { display: none; }
  .per button { flex: 0 0 auto; border: 0; border-radius: 16px; padding: 6px 12px; font-size: 14px; background: #1B3A63; color: #CFDBEB; }
  .per button.on { background: #fff; color: var(--navy); font-weight: 700; }
  .rng { display: none; gap: 6px; margin-top: 8px; align-items: center; }
  .rng.on { display: flex; }
  .rng input { flex: 1; min-width: 0; height: 36px; border: 0; border-radius: 8px; padding: 0 8px; font-size: 15px; }
  .rng button { height: 36px; border: 0; border-radius: 8px; padding: 0 12px; background: var(--teal); color: #fff; font-weight: 700; }
  .rlab { font-size: 13px; color: #9FB6D6; margin-top: 6px; }
  main { padding: 12px; }
  .card { background: var(--card); border-radius: 14px; padding: 14px; margin-bottom: 12px; box-shadow: 0 1px 2px rgba(16,32,64,.06); }
  .card h3 { margin: 0 0 10px; font-size: 15px; }
  .big { font-size: 30px; font-weight: 800; letter-spacing: -.5px; }
  .sub { color: var(--mute); font-size: 13px; }
  .up { color: var(--red); } .dn { color: var(--pri); }
  .grid { display: grid; grid-template-columns: 1fr 1fr; gap: 8px; }
  .kp { background: #F6F8FB; border-radius: 10px; padding: 10px; }
  .kp span { display: block; color: var(--mute); font-size: 12px; }
  .kp b { font-size: 17px; }
  .bar { display: grid; grid-template-columns: 54px 1fr 96px; align-items: center; gap: 8px; font-size: 13px; padding: 3px 0; }
  .bar i { display: block; height: 10px; border-radius: 5px; background: var(--pri); min-width: 2px; }
  .bar em { font-style: normal; text-align: right; font-variant-numeric: tabular-nums; }
  .seg { display: flex; gap: 6px; overflow-x: auto; margin-bottom: 10px; scrollbar-width: none; }
  .seg::-webkit-scrollbar { display: none; }
  .seg button { flex: 0 0 auto; border: 1px solid var(--line); background: #fff; border-radius: 16px; padding: 6px 12px; font-size: 14px; color: var(--ink); }
  .seg button.on { background: var(--navy); border-color: var(--navy); color: #fff; font-weight: 700; }
  .rc { display: flex; align-items: center; gap: 10px; padding: 11px 2px; border-bottom: 1px solid var(--line); }
  .rc:last-child { border-bottom: 0; }
  .rc .t { width: 50px; color: var(--mute); font-size: 13px; font-variant-numeric: tabular-nums; }
  .rc .m { flex: 1; min-width: 0; }
  .rc .m b { display: block; white-space: nowrap; overflow: hidden; text-overflow: ellipsis; font-weight: 600; }
  .rc .m span { font-size: 12px; color: var(--mute); }
  .rc .a { text-align: right; font-weight: 700; font-variant-numeric: tabular-nums; }
  .rc .a small { display: block; font-weight: 400; font-size: 12px; color: var(--mute); }
  .tag { display: inline-block; font-size: 11px; border-radius: 6px; padding: 1px 6px; margin-left: 4px; background: #FDE8E8; color: var(--red); font-weight: 700; }
  .tw { overflow-x: auto; -webkit-overflow-scrolling: touch; margin: 0 -14px; padding: 0 14px; }
  table { border-collapse: collapse; font-size: 13px; min-width: 100%; }
  th, td { padding: 8px 8px; border-bottom: 1px solid var(--line); white-space: nowrap; }
  th { color: var(--mute); font-weight: 600; text-align: left; background: #fff; }
  td.n, th.n { text-align: right; font-variant-numeric: tabular-nums; }
  th:first-child, td:first-child { position: sticky; left: 0; background: #fff; z-index: 1; max-width: 140px; overflow: hidden; text-overflow: ellipsis; }
  tr.sum td { font-weight: 700; background: #F6F8FB; }
  tr.sum td:first-child { background: #F6F8FB; }
  .neg { color: var(--red); }
  .empty, .err, .busy { text-align: center; color: var(--mute); padding: 24px 0; font-size: 14px; }
  .err { color: var(--red); }
  .more { display: block; width: 100%; margin-top: 10px; height: 42px; border: 1px solid var(--line); border-radius: 10px; background: #fff; font-size: 14px; color: var(--pri); }
  .li { display: flex; justify-content: space-between; padding: 7px 0; border-bottom: 1px solid var(--line); font-size: 14px; }
  .li:last-child { border-bottom: 0; }
  .li span { color: var(--mute); }
  .li b { font-variant-numeric: tabular-nums; }
  nav.tab { position: fixed; left: 0; right: 0; bottom: 0; z-index: 30; display: flex; background: #fff; border-top: 1px solid var(--line); padding-bottom: env(safe-area-inset-bottom); }
  nav.tab button { flex: 1; border: 0; background: none; padding: 8px 0 9px; font-size: 12px; color: var(--mute); display: flex; flex-direction: column; align-items: center; gap: 3px; }
  nav.tab button svg { width: 22px; height: 22px; stroke: currentColor; fill: none; stroke-width: 2; stroke-linecap: round; stroke-linejoin: round; }
  nav.tab button.on { color: var(--pri); font-weight: 700; }
  .sheet-bg { position: fixed; inset: 0; background: rgba(10,20,40,.45); z-index: 40; display: none; }
  .sheet { position: fixed; left: 0; right: 0; bottom: 0; z-index: 41; background: #fff; border-radius: 18px 18px 0 0; max-height: 86vh; overflow-y: auto;
           padding: 8px 16px calc(18px + env(safe-area-inset-bottom)); transform: translateY(105%); transition: transform .22s ease; }
  .sheet.on { transform: none; }
  .sheet .grip { width: 40px; height: 5px; border-radius: 3px; background: #D5DCE6; margin: 4px auto 10px; }
  .sheet h3 { margin: 0 0 4px; font-size: 17px; }
  .sheet .x { position: sticky; top: 0; float: right; border: 0; background: #EEF2F7; border-radius: 16px; padding: 5px 12px; font-size: 14px; }
  .it { display: flex; justify-content: space-between; gap: 10px; padding: 8px 0; border-bottom: 1px solid var(--line); font-size: 14px; }
  .it .nm { flex: 1; min-width: 0; }
  .it .nm span { display: block; font-size: 12px; color: var(--mute); }
  .it .am { text-align: right; font-variant-numeric: tabular-nums; }
  .it .am span { display: block; font-size: 12px; color: var(--mute); }
  .tot { margin-top: 8px; }
  .tot .li b.big2 { font-size: 18px; }
</style>
<script>
  var CTX = "${ctx}", CSRF = "${csrf}", SHOPS = ${shopsJson};
  var WHO = {id: "${fn:escapeXml(whoId)}", nm: "${fn:escapeXml(whoNm)}", kind: "${whoKind}"};
</script>
</head>
<body>
<header>
  <div class="top"><b id="h_nm">매출관리</b><a href="${ctx}/stat/">PC 화면</a><a href="${ctx}/stat/logout" id="h_out">로그아웃</a></div>
  <select id="f_shop" style="display:none"></select>
  <div class="per" id="f_per"></div>
  <div class="rng" id="f_rng"><input type="date" id="f_from"><span>~</span><input type="date" id="f_to"><button type="button" id="f_go">보기</button></div>
  <div class="rlab" id="f_lab"></div>
</header>
<main id="main"></main>
<nav class="tab" id="tabs">
  <button type="button" data-t="sum"><svg viewBox="0 0 24 24"><path d="M4 19V9M10 19V5M16 19v-7M22 19H2"/></svg>요약</button>
  <button type="button" data-t="rcpt"><svg viewBox="0 0 24 24"><path d="M6 2h12v20l-3-2-3 2-3-2-3 2z"/><path d="M9 7h6M9 11h6M9 15h4"/></svg>영수건</button>
  <button type="button" data-t="tbl"><svg viewBox="0 0 24 24"><rect x="3" y="4" width="18" height="16" rx="2"/><path d="M3 10h18M9 4v16"/></svg>매출표</button>
  <button type="button" data-t="etc"><svg viewBox="0 0 24 24"><path d="M3 7l9-4 9 4-9 4z"/><path d="M3 12l9 4 9-4M3 17l9 4 9-4"/></svg>매입·재고·회원</button>
</nav>
<div class="sheet-bg" id="sh_bg"></div>
<div class="sheet" id="sh"><div class="grip"></div><button type="button" class="x" id="sh_x">닫기</button><div id="sh_body"></div></div>
<script>
(function () {
  "use strict";
  var $ = function (id) { return document.getElementById(id); };
  function esc(v) { return String(v == null ? "" : v).replace(/[&<>"']/g, function (c) { return {"&": "&amp;", "<": "&lt;", ">": "&gt;", '"': "&quot;", "'": "&#39;"}[c]; }); }
  function num(v) { var n = Number(v); return isFinite(n) ? n : 0; }
  function won(v) { if (v === null || v === undefined || v === "") return ""; return Math.round(num(v)).toLocaleString("ko-KR"); }
  function money(v) { var n = num(v), a = Math.abs(n), s = n < 0 ? "-" : "";
    if (a >= 100000000) return s + (a / 100000000).toFixed(a >= 1e9 ? 1 : 2).replace(/\.?0+$/, "") + "억";
    if (a >= 10000) return s + Math.round(a / 10000).toLocaleString("ko-KR") + "만";
    return s + Math.round(a).toLocaleString("ko-KR"); }
  function ymd(d) { var m = d.getMonth() + 1, x = d.getDate(); return d.getFullYear() + "-" + (m < 10 ? "0" : "") + m + "-" + (x < 10 ? "0" : "") + x; }
  function add(d, n) { var x = new Date(d); x.setDate(x.getDate() + n); return x; }

  // ---------------------------------------------------------------- 조건 (매장 · 기간).  기억 : 이 기기 (localStorage, 안 되면 그냥 기본값)
  var S = {shop: "", per: "today", from: "", to: "", tab: "sum", tview: "daily"};
  try { var sv = JSON.parse(localStorage.getItem("m_stat") || "{}"); ["shop", "per", "tab", "tview"].forEach(function (k) { if (sv[k]) S[k] = sv[k]; }); if (sv.per === "custom") { S.from = sv.from; S.to = sv.to; } } catch (e) { }
  function keep() { try { localStorage.setItem("m_stat", JSON.stringify(S)); } catch (e) { } }

  var PER = [["today", "오늘"], ["yday", "어제"], ["week", "이번 주"], ["month", "이번 달"], ["lmonth", "지난 달"], ["d30", "최근 30일"], ["custom", "직접"]];
  function range(p) {
    var t = new Date(); t.setHours(0, 0, 0, 0);
    switch (p) {
      case "yday": return [ymd(add(t, -1)), ymd(add(t, -1))];
      case "week": return [ymd(add(t, -((t.getDay() + 6) % 7))), ymd(t)];
      case "month": return [ymd(new Date(t.getFullYear(), t.getMonth(), 1)), ymd(t)];
      case "lmonth": return [ymd(new Date(t.getFullYear(), t.getMonth() - 1, 1)), ymd(new Date(t.getFullYear(), t.getMonth(), 0))];
      case "d30": return [ymd(add(t, -29)), ymd(t)];
      case "custom": return [S.from || ymd(t), S.to || ymd(t)];
      default: return [ymd(t), ymd(t)];
    }
  }
  function setPer(p) {
    S.per = p;
    var r = range(p); S.from = r[0]; S.to = r[1];
    $("f_per").querySelectorAll("button").forEach(function (b) { b.className = b.getAttribute("data-p") === p ? "on" : ""; });
    $("f_rng").className = "rng" + (p === "custom" ? " on" : "");
    $("f_from").value = S.from; $("f_to").value = S.to;
    label();
  }
  function label() { $("f_lab").textContent = (S.from === S.to ? S.from : S.from + " ~ " + S.to) + (SHOPS.length > 1 ? " · " + (S.shop ? shopNm(S.shop) : "전체 매장") : ""); }
  function shopNm(no) { for (var i = 0; i < SHOPS.length; i++) if (SHOPS[i].no === no) return SHOPS[i].nm || no; return no; }

  $("f_per").innerHTML = PER.map(function (p) { return '<button type="button" data-p="' + p[0] + '">' + p[1] + "</button>"; }).join("");
  $("f_per").onclick = function (e) { var b = e.target.closest("button"); if (!b) return; setPer(b.getAttribute("data-p")); keep(); if (S.per !== "custom") load(); };
  $("f_go").onclick = function () {
    var a = $("f_from").value, b = $("f_to").value;
    if (!a || !b) return;
    if (a > b) { var x = a; a = b; b = x; }
    S.from = a; S.to = b; label(); keep(); load();
  };
  if (SHOPS.length > 1) {
    $("f_shop").style.display = "";
    $("f_shop").innerHTML = '<option value="">전체 매장 (' + SHOPS.length + "곳)</option>" + SHOPS.map(function (s) { return '<option value="' + esc(s.no) + '">' + esc(s.nm || s.no) + " (" + esc(s.no) + ")</option>"; }).join("");
    if (!SHOPS.some(function (s) { return s.no === S.shop; })) S.shop = "";
    $("f_shop").value = S.shop;
    $("f_shop").onchange = function () { S.shop = this.value; label(); keep(); load(); };
    $("h_nm").textContent = WHO.nm || "매출관리";
  } else {
    S.shop = "";
    $("h_nm").textContent = SHOPS.length ? (SHOPS[0].nm || "매출관리") : "매출관리";
  }

  // ---------------------------------------------------------------- 서버 자료
  function get(url, p) {
    var q = [];
    for (var k in p) if (p[k] !== undefined && p[k] !== null && p[k] !== "") q.push(encodeURIComponent(k) + "=" + encodeURIComponent(p[k]));
    return fetch(CTX + url + (q.length ? "?" + q.join("&") : ""), {credentials: "same-origin"}).then(function (r) {
      if (r.status === 401) { location.href = CTX + "/stat/login?next=m"; throw new Error("login"); }
      return r.json().then(function (j) { if (!j.ok) { var e = new Error(j.err || "오류"); e.user = true; throw e; } return j; });
    });
  }
  function base() { return {from: S.from, to: S.to, shop: S.shop}; }
  function fail(el) { return function (e) { if (e && e.message === "login") return; el.innerHTML = '<div class="err">' + esc(e && e.user ? e.message : "서버에 연결하지 못했습니다. 잠시 뒤 다시 해 주세요.") + "</div>"; }; }
  var seq = 0;   // 늦게 온 응답이 새 화면을 덮지 않게

  // ---------------------------------------------------------------- 탭
  $("tabs").onclick = function (e) { var b = e.target.closest("button"); if (!b) return; S.tab = b.getAttribute("data-t"); keep(); load(); window.scrollTo(0, 0); };
  function load() {
    $("tabs").querySelectorAll("button").forEach(function (b) { b.className = b.getAttribute("data-t") === S.tab ? "on" : ""; });
    var my = ++seq;
    var M = $("main");
    M.innerHTML = '<div class="card"><div class="busy">불러오는 중…</div></div>';
    if (S.tab === "rcpt") return tabRcpt(M, my);
    if (S.tab === "tbl") return tabTbl(M, my);
    if (S.tab === "etc") return tabEtc(M, my);
    return tabSum(M, my);
  }

  // ---------------------------------------------------------------- 요약
  function tabSum(M, my) {
    Promise.all([get("/stat/sales.json", Object.assign({view: "daily"}, base())), get("/stat/dash.json", base())]).then(function (r) {
      if (my !== seq) return;
      var s = r[0], d = r[1], k = s.kpi || {}, net = num(k.net), rc = num(k.rcpt), prev = num(d.prev);
      var diff = prev ? (net - prev) * 100 / Math.abs(prev) : null;
      var days = s.table && s.table.rows ? s.table.rows : [];
      var h = '<div class="card"><div class="sub">순매출 (매출 − 할인 − 포인트사용)</div><div class="big">' + won(net) + '<small style="font-size:16px;font-weight:600"> 원</small></div>' +
        '<div class="sub">' + (diff === null ? "전 기간 매출 없음" : '전 기간 대비 <b class="' + (diff >= 0 ? "up" : "dn") + '">' + (diff >= 0 ? "▲ " : "▼ ") + Math.abs(diff).toFixed(1) + "%</b> (" + money(prev) + ")") + "</div>" +
        (S.per !== "today" ? '<div class="sub" style="margin-top:4px">오늘 ' + won(d.today) + "원 · " + won(d.todayRcpt) + "건</div>" : "") + "</div>";
      var cards = [["영수건", won(rc) + "건"], ["객단가", won(rc ? net / rc : 0) + "원"], ["현금", won(k.cash) + "원"], ["카드", won(k.card) + "원"],
        ["할인 · 포인트", won(num(k.disc) + num(k.pt)) + "원"], ["취소 · 반품", won(k.ret) + "건 (" + money(k.ret_amt) + ")"]];
      if (s.hasCost && k.cost != null) cards.push(["매출이익", won(num(k.cash) + num(k.card) - num(k.cost)) + "원"], ["매입 (입고)", won(d.buy) + "원"]);
      else cards.push(["매입 (입고)", won(d.buy) + "원"], ["새 회원", won(d.memNew) + "명"]);
      h += '<div class="card"><div class="grid">' + cards.map(function (c) { return '<div class="kp"><span>' + c[0] + "</span><b>" + c[1] + "</b></div>"; }).join("") + "</div></div>";
      // 일별 막대 (순매출).  표는 최근 날짜가 위
      if (days.length > 1) {
        var ni = 6, mx = 0;
        (s.table.cols || []).forEach(function (c, i) { if (c.t === "순매출") ni = i; });
        days.forEach(function (x) { mx = Math.max(mx, num(x[ni])); });
        h += '<div class="card"><h3>일별 순매출</h3>' + days.map(function (x) {
          var v = num(x[ni]), w = mx > 0 ? Math.max(0, v) * 100 / mx : 0;
          return '<div class="bar"><span>' + esc(String(x[0]).slice(5)) + '</span><i style="width:' + w.toFixed(1) + '%"></i><em>' + won(v) + "</em></div>";
        }).join("") + "</div>";
      }
      if (d.kinds && d.kinds.length > 1) {
        h += '<div class="card"><h3>매출 구분</h3>' + d.kinds.map(function (x) { return '<div class="li"><span>' + esc(x[0]) + "</span><b>" + won(x[1]) + "</b></div>"; }).join("") + "</div>";
      }
      if (d.shops && d.shops.length > 1) {
        h += '<div class="card"><h3>매장별 순매출</h3>' + d.shops.map(function (x) { return '<div class="li"><span>' + esc(x[1] || x[0]) + "</span><b>" + won(x[2]) + "</b></div>"; }).join("") + "</div>";
      }
      if (d.alerts && d.alerts.length) {
        h += '<div class="card"><h3>알림</h3>' + d.alerts.map(function (a) { return '<div class="li"><span class="' + (a.lv === "red" ? "neg" : "") + '" style="color:' + (a.lv === "red" ? "var(--red)" : "var(--amber)") + '">' + esc(a.t) + "</span></div>"; }).join("") + "</div>";
      }
      M.innerHTML = '<div class="card" id="ai_c" style="border-left:4px solid var(--teal)"><h3 style="display:flex;justify-content:space-between;align-items:center">✦ AI 브리핑' +
        '<button type="button" id="ai_re" style="border:0;background:#EEF2F7;border-radius:14px;padding:4px 10px;font-size:12px">다시 쓰기</button></h3><div id="ai_t" class="sub">AI 가 매출을 읽는 중…</div></div>' + h;
      ai(my, false);
    }).catch(fail(M));
  }
  // AI 매출 브리핑 : 서버가 계산한 숫자로 AI 가 문장만.  설정이 없으면 칸을 숨김
  function ai(my, again) {
    if ($("ai_t")) $("ai_t").textContent = "AI 가 매출을 읽는 중…";
    get("/stat/ai/brief.json", Object.assign({again: again ? "Y" : ""}, base())).then(function (j) {
      if (my !== seq || !$("ai_c")) return;
      if (j.off) { $("ai_c").remove(); return; }
      $("ai_t").style.color = "var(--ink)"; $("ai_t").style.fontSize = "15px"; $("ai_t").style.lineHeight = "1.6";
      $("ai_t").textContent = j.text;
      $("ai_t").insertAdjacentHTML("beforeend", (j.alerts || []).map(function (a) {
        return '<div style="margin-top:8px;padding:8px 10px;border-radius:8px;font-size:13px;background:' + (a.lv === "red" ? "#FDE8E8;color:var(--red)" : "#FEF3C7;color:#92400E") + '">' + (a.lv === "red" ? "⚠ " : "• ") + esc(a.t) + "</div>";
      }).join("") + '<div class="sub" style="margin-top:6px">' + esc(j.at) + ' 기준 · AI 가 쓴 글이니 숫자는 아래 표로 확인하세요 · <a href="#" id="ai_cf" style="color:var(--pri)">아침 알림톡 받기</a></div>');
      $("ai_cf").onclick = function (e) { e.preventDefault(); briefConf(); };
    }).catch(function (e) { if (my === seq && $("ai_t")) $("ai_t").textContent = e && e.message ? e.message : "AI 브리핑을 못 했습니다"; });
    if ($("ai_re")) $("ai_re").onclick = function () { ai(seq, true); };
  }

  // 아침 매출 브리핑 알림톡 설정 (아래에서 올라오는 창)
  function briefConf() {
    var B = $("sh_body");
    B.innerHTML = '<div class="busy">불러오는 중…</div>';
    sheet(true);
    get("/stat/ai/brief_conf.json", {}).then(function (c) {
      B.innerHTML = "<h3>아침 매출 브리핑 알림톡</h3>" + '<div class="sub">매일 아침 ' + c.hour + '시쯤 어제 매출 브리핑 (주의할 점 포함) 을 카카오톡으로 받습니다.</div>' +
        '<label style="display:flex;gap:8px;align-items:center;margin:14px 0 8px;font-size:15px"><input type="checkbox" id="bf_yn" style="width:22px;height:22px"' + (c.yn === "Y" ? " checked" : "") + "> 받기</label>" +
        '<input id="bf_hp" inputmode="numeric" placeholder="휴대폰 010-0000-0000" value="' + esc(c.hp || "") + '" style="width:100%;height:44px;border:1px solid var(--line);border-radius:10px;padding:0 12px;font-size:16px">' +
        (!c.kko ? '<div class="sub" style="color:var(--amber);margin-top:6px">' + (c.company ? "본사 서버에 회사 카카오 채널 키가 없어 아직 보낼 수 없습니다." : "이 매장은 카카오 채널이 없어 보낼 수 없습니다. 본사에 채널 연결을 요청하세요.") + "</div>" : '<div class="sub" style="margin-top:6px">' + (c.company ? "센스정보통신 채널로 갑니다." : "매장 카카오 채널로 가고, 알림톡 1건이 빠집니다.") + "</div>") +
        '<div style="display:flex;gap:8px;margin-top:12px"><button type="button" id="bf_save" class="more" style="margin:0;background:var(--navy);color:#fff;border:0">저장</button>' +
        '<button type="button" id="bf_test" class="more" style="margin:0">지금 시험 보내기</button></div><div class="sub" id="bf_msg" style="margin-top:8px"></div>';
      $("bf_save").onclick = function () {
        post("/stat/ai/brief_conf", {yn: $("bf_yn").checked ? "Y" : "N", hp: $("bf_hp").value}).then(function () { $("bf_msg").textContent = $("bf_yn").checked ? "저장했습니다. 내일 아침부터 보냅니다." : "받지 않도록 저장했습니다."; })
          .catch(function (e) { $("bf_msg").textContent = e.message; });
      };
      $("bf_test").onclick = function () {
        $("bf_msg").textContent = "어제 브리핑을 만들어 보내는 중…";
        post("/stat/ai/brief_test", {hp: $("bf_hp").value}).then(function (r) { $("bf_msg").textContent = "결과 : " + r.msg; }).catch(function (e) { $("bf_msg").textContent = e.message; });
      };
    }).catch(fail(B));
  }
  function post(url, p) {
    var b = new URLSearchParams();
    for (var k in p) if (p[k] !== undefined && p[k] !== null) b.append(k, p[k]);
    return fetch(CTX + url, {method: "POST", credentials: "same-origin", headers: {"X-CSRF": CSRF}, body: b}).then(function (r) {
      if (r.status === 401) { location.href = CTX + "/stat/login?next=m"; throw new Error("login"); }
      return r.json().then(function (j) { if (!j.ok) { var e = new Error(j.err || "오류"); e.user = true; throw e; } return j; });
    });
  }

  // ---------------------------------------------------------------- 영수건 : 목록 (최근 순) → 누르면 상세
  var RC = {rows: [], shop: "", shown: 0};
  function tabRcpt(M, my) {
    get("/stat/sales.json", Object.assign({view: "rcpt"}, base())).then(function (j) {
      if (my !== seq) return;
      RC.rows = j.table.rows || []; RC.shop = j.rshop || ""; RC.shown = 0;
      var k = j.kpi || {};
      M.innerHTML = '<div class="card"><div class="grid"><div class="kp"><span>영수건</span><b>' + won(k.rcpt) + '건</b></div><div class="kp"><span>순매출</span><b>' + won(k.net) + "원</b></div></div></div>" +
        '<div class="card" id="rc_list" style="padding-top:4px;padding-bottom:4px"></div>';
      more();
    }).catch(fail(M));
  }
  function more() {
    var L = $("rc_list"); if (!L) return;
    if (!RC.rows.length) { L.innerHTML = '<div class="empty">기간 안에 영수증이 없습니다</div>'; return; }
    var end = Math.min(RC.rows.length, RC.shown + 100), h = "";
    for (var i = RC.shown; i < end; i++) {
      var r = RC.rows[i], st = r[11];
      h += '<div class="rc" data-i="' + i + '"><div class="t">' + (S.from === S.to ? esc(r[1]) : esc(String(r[0]).slice(5)) + "<br>" + esc(r[1])) + "</div>" +
        '<div class="m"><b>' + esc(r[3] || "비회원") + (st && st !== "정상" ? '<span class="tag">' + esc(st) + "</span>" : "") + "</b><span>" + esc(r[2]) + (r[4] ? " · " + esc(r[4]) : "") + "</span></div>" +
        '<div class="a"><span class="' + (num(r[8]) < 0 ? "neg" : "") + '">' + won(r[8]) + "</span><small>" + (num(r[10]) ? "카드 " + money(r[10]) : num(r[9]) ? "현금 " + money(r[9]) : "") + "</small></div></div>";
    }
    var old = L.querySelector(".more"); if (old) old.remove();
    L.insertAdjacentHTML("beforeend", h);
    RC.shown = end;
    if (RC.shown < RC.rows.length) L.insertAdjacentHTML("beforeend", '<button type="button" class="more">더 보기 (' + won(RC.rows.length - RC.shown) + "건 남음)</button>");
    if (RC.rows.length >= 10000 && RC.shown >= RC.rows.length) L.insertAdjacentHTML("beforeend", '<div class="sub" style="text-align:center;padding:8px">최근 10,000건까지 보입니다. 기간을 줄여 보세요.</div>');
  }
  document.addEventListener("click", function (e) {
    if (e.target.closest(".more") && !e.target.closest("#sh")) { more(); return; }
    var rc = e.target.closest(".rc");
    if (rc && S.tab === "rcpt") {
      var r = RC.rows[+rc.getAttribute("data-i")], key = String(r[2]), shop = RC.shop, no = key, k = key.indexOf(" · ");
      if (k > 0) { shop = key.slice(0, k); no = key.slice(k + 3); }
      detail(shop, no);
    }
  });

  // 상세 : 아래에서 올라오는 창
  function sheet(on) { $("sh").className = "sheet" + (on ? " on" : ""); $("sh_bg").style.display = on ? "block" : "none"; document.body.style.overflow = on ? "hidden" : ""; }
  $("sh_bg").onclick = $("sh_x").onclick = function () { sheet(false); };
  function detail(shop, no) {
    var B = $("sh_body");
    B.innerHTML = '<div class="busy">불러오는 중…</div>';
    sheet(true);
    get("/stat/rcpt_detail.json", {shop: shop, no: no}).then(function (d) {
      var h = d.h, li = function (a, b, c) { return '<div class="li"><span>' + a + "</span><b" + (c ? ' class="' + c + '"' : "") + ">" + b + "</b></div>"; };
      B.innerHTML = "<h3>영수증 " + esc(h.sale_no) + (h.st !== "정상" ? '<span class="tag">' + esc(h.st) + "</span>" : "") + "</h3>" +
        '<div class="sub">' + esc(h.dt + " " + (h.tm || "")) + " · " + esc(h.mem) + (h.user ? " · " + esc(h.user) : "") + "</div>" +
        '<div style="margin-top:10px">' + (d.items.length ? d.items.map(function (x) {
          return '<div class="it"><div class="nm">' + esc(x[0]) + "<span>" + esc(x[1] || "") + (x[1] ? " · " : "") + won(x[3]) + " × " + won(x[2]) + "</span></div>" +
            '<div class="am">' + won(x[5]) + (num(x[4]) ? "<span>할인 " + won(x[4]) + "</span>" : "") + "</div></div>";
        }).join("") : '<div class="empty">상품 줄이 없습니다</div>') + "</div>" +
        '<div class="tot">' + li("매출 (정상가)", won(h.tot_amt)) + li("할인", won(h.disc_amt)) + li("포인트사용", won(h.use_point)) +
        '<div class="li"><span><b style="color:var(--ink)">순매출</b></span><b class="big2">' + won(h.net) + "원</b></div>" +
        li("현금", won(h.cash)) + li("카드", won(h.card)) + "</div>" +
        (d.pays.length ? '<h3 style="margin-top:14px">결제</h3>' + d.pays.map(function (p) { return li(esc(p[0]), won(p[1])); }).join("") : "");
    }).catch(fail(B));
  }

  // ---------------------------------------------------------------- 매출표 : 일별 · 월별 · 상품 · 브랜드 · 판매사원 (PC 매출현황과 같은 표)
  var TV = [["daily", "일별"], ["monthly", "월별"], ["item", "상품"], ["brand", "브랜드"], ["user", "판매사원"], ["grade", "등급"], ["hour", "시간대"], ["pay", "결제수단"]];
  function tabTbl(M, my) {
    if (!TV.some(function (v) { return v[0] === S.tview; })) S.tview = "daily";
    M.innerHTML = '<div class="seg" id="tv">' + TV.map(function (v) { return '<button type="button" data-v="' + v[0] + '" class="' + (v[0] === S.tview ? "on" : "") + '">' + v[1] + "</button>"; }).join("") + "</div>" +
      '<div class="card" id="tv_box"><div class="busy">불러오는 중…</div></div>';
    $("tv").onclick = function (e) { var b = e.target.closest("button"); if (!b) return; S.tview = b.getAttribute("data-v"); keep(); load(); };
    var p = Object.assign({view: S.tview}, base());
    if (S.tview === "user") p.rdays = 31;
    get("/stat/sales.json", p).then(function (j) {
      if (my !== seq) return;
      var t = j.table || {cols: [], rows: []}, B = $("tv_box");
      if (!t.rows.length) { B.innerHTML = '<div class="empty">자료가 없습니다</div>'; return; }
      var cols = t.cols, rows = t.rows, sum = cols.map(function () { return 0; });
      var h = '<div class="sub" style="margin-bottom:6px">' + won(rows.length) + "줄 · 옆으로 밀어 보세요</div>" + '<div class="tw"><table><thead><tr>' +
        cols.map(function (c) { return '<th class="' + (c.n && c.n !== "h" ? "n" : "") + '">' + esc(c.t) + "</th>"; }).join("") + "</tr></thead><tbody>";
      rows.forEach(function (r) {
        h += "<tr>" + cols.map(function (c, i) {
          var v = r[i], s;
          if (c.n === "h") s = String(v == null ? "" : v);
          else if (c.n === 3) s = v == null ? "" : num(v).toFixed(2) + "%";
          else if (c.n) { s = won(v); if (num(v) < 0) s = '<span class="neg">' + s + "</span>"; }
          else s = esc(v);
          if (c.n === 1) sum[i] += num(v);
          return '<td class="' + (c.n && c.n !== "h" ? "n" : "") + '">' + s + "</td>";
        }).join("") + "</tr>";
      });
      if (rows.length > 1 && cols.some(function (c) { return c.n === 1; }))
        h += '<tr class="sum">' + cols.map(function (c, i) { return '<td class="' + (c.n ? "n" : "") + '">' + (i === 0 ? "합계" : c.n === 1 ? won(sum[i]) : "") + "</td>"; }).join("") + "</tr>";
      B.innerHTML = h + "</tbody></table></div>";
    }).catch(fail($("tv_box")));
  }

  // ---------------------------------------------------------------- 매입 · 재고 · 회원 요약
  function tabEtc(M, my) {
    M.innerHTML = '<div class="card" id="e_buy"><h3>매입 (입고)</h3><div class="busy">불러오는 중…</div></div>' +
      '<div class="card" id="e_stk"><h3>재고 (지금)</h3><div class="busy">불러오는 중…</div></div>' +
      '<div class="card" id="e_mem"><h3>회원</h3><div class="busy">불러오는 중…</div></div>';
    var li = function (a, b) { return '<div class="li"><span>' + a + "</span><b>" + b + "</b></div>"; };
    get("/stat/purchase.json", base()).then(function (j) {
      if (my !== seq) return;
      var k = j.kpi || {}, v = (j.vendors || []).filter(function (x) { return num(x[2]) !== 0; }).slice(0, 10);
      $("e_buy").innerHTML = "<h3>매입 (입고)</h3>" + '<div class="grid" style="margin-bottom:8px"><div class="kp"><span>매입 금액</span><b>' + won(k.amt) + '원</b></div><div class="kp"><span>전표</span><b>' + won(k.cnt) + "건</b></div>" +
        '<div class="kp"><span>기간 지급</span><b>' + won(k.paid) + '원</b></div><div class="kp"><span>지금 미지급</span><b' + (num(k.unpaid) > 0 ? ' class="neg"' : "") + ">" + won(k.unpaid) + "원</b></div></div>" +
        (v.length ? '<div class="sub">거래처별 매입 (상위 ' + v.length + ")</div>" + v.map(function (x) { return li(esc(x[0]), won(x[2])); }).join("") : "");
    }).catch(fail($("e_buy")));
    get("/stat/stock.json", {shop: S.shop}).then(function (j) {
      if (my !== seq) return;
      var k = j.kpi || {};
      $("e_stk").innerHTML = "<h3>재고 (지금)</h3>" + '<div class="grid"><div class="kp"><span>재고 (판매가)</span><b>' + money(k.price) + '원</b></div><div class="kp"><span>재고 (원가)</span><b>' + money(k.cost) + "원</b></div>" +
        '<div class="kp"><span>품목 · 수량</span><b>' + won(k.items) + " · " + won(k.qty) + '</b></div><div class="kp"><span>품절 · 부족 (1~2)</span><b' + (num(k.outs) > 0 ? ' class="neg"' : "") + ">" + won(k.outs) + " · " + won(k.low) + "</b></div>" +
        '<div class="kp" style="grid-column:1/3"><span>90일 동안 안 팔린 품목</span><b>' + won(k.slow) + "개</b></div></div>";
    }).catch(fail($("e_stk")));
    get("/stat/members.json", base()).then(function (j) {
      if (my !== seq) return;
      var k = j.kpi || {};
      $("e_mem").innerHTML = "<h3>회원</h3>" + '<div class="grid"><div class="kp"><span>전체 회원</span><b>' + won(k.total) + '명</b></div><div class="kp"><span>기간 새 회원</span><b>' + won(k.newm) + "명</b></div>" +
        '<div class="kp"><span>기간 구매 회원</span><b>' + won(k.buyers) + '명</b></div><div class="kp"><span>2번 넘게 구매</span><b>' + won(k.repeats) + "명</b></div>" +
        '<div class="kp"><span>이번 달 생일</span><b>' + won(k.birth) + '명</b></div><div class="kp"><span>휴면</span><b>' + won(k.dormant) + "명</b></div>" +
        '<div class="kp"><span>광고 동의</span><b>' + won(k.mkt) + '명</b></div><div class="kp"><span>포인트 잔액</span><b>' + money(k.pts) + "P</b></div></div>";
    }).catch(fail($("e_mem")));
  }

  setPer(S.per);
  load();
})();
</script>
</body>
</html>
