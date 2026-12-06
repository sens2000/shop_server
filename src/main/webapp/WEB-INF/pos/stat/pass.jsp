<%@ page contentType="text/html; charset=UTF-8" pageEncoding="UTF-8" %>
<%@ include file="include/stat_top.jspf" %>
<div class="filters" id="filters"></div>
<div id="out" style="display:flex;flex-direction:column;gap:14px">
  <div class="kpis" id="kpis"></div>
  <section class="panel"><div class="hd"><h2>구분</h2></div><div class="chips" id="cats"></div>
    <div class="note">회원권은 <b>판 날</b> 매출로 잡히고 (매출현황 · 카드 승인과 같음), 여기서는 관리할 때마다 <b>차감한 금액 (1회 금액 = 가격 ÷ 횟수)</b> 과 아직 관리해 주지 않은 <b>남은 선수금</b> 을 봅니다.</div></section>
  <section class="panel"><div class="hd"><h2>월별 판매 · 소진 (12개월)</h2></div><div id="g_mon"></div><div id="g_leg"></div></section>
  <section class="panel"><div class="hd"><h2>구분별 (기간)</h2></div><div id="t_cats"></div></section>
  <section class="panel"><div class="hd"><h2>회원권 종류별 (기간)</h2></div><div id="t_kinds"></div></section>
  <div class="row">
    <section class="panel"><div class="hd"><h2>관리사별 차감 (기간)</h2></div><div id="t_staff"></div></section>
    <section class="panel" id="p_shops"><div class="hd"><h2>매장별</h2></div><div id="t_shops"></div></section>
  </div>
  <section class="panel"><div class="hd"><h2>30일 안에 끝나는 회원권 (남은 횟수 있음)</h2><span class="note" id="n_exp"></span></div><div id="t_exp"></div></section>
  <section class="panel"><div class="hd"><h2>60일 넘게 안 쓴 회원권</h2><span class="note" id="n_idle"></span></div><div id="t_idle"></div>
    <span class="note">관리 예약을 권하는 연락 대상입니다. 알림톡은 회원현황 → 알림톡 · 문자에서 보냅니다.</span></section>
</div>
<script>
(function () {
  var cat = new URLSearchParams(location.search).get("cat") || "", data;
  St.chips("cats", [["", "전체"], ["K", "피부관리"], ["N", "네일"], ["H", "미용"]], cat, function (v) { cat = v; load(); });
  function load() {
    St.busy(St.$("out"), 1);
    St.get("/stat/pass.json", Object.assign({cat: cat}, St.f)).then(function (j) { data = j; draw(); }).catch(St.fail(St.$("kpis"))).then(function () { St.busy(St.$("out"), 0); });
  }
  function draw() {
    var j = data, k = j.kpi;
    St.$("kpis").innerHTML =
      St.kpi("회원권 판매 (기간)", St.money(k.sold) + "원", St.won(k.sold_cnt) + "개", "c-blue") +
      St.kpi("차감 · 소진 (기간)", St.money(k.used) + "원", St.won(k.use_cnt) + "회 관리", "c-teal") +
      St.kpi("남은 선수금 (지금)", St.money(k.liab) + "원", "남은 " + St.won(k.liab_cnt) + "회 · 회원 " + St.won(k.liab_mem) + "명") +
      St.kpi("환불 (기간)", St.money(k.refund) + "원", St.won(k.ref_cnt) + "건" + (St.num(k.expired) ? " · 기간 끝 남은 " + St.money(k.expired) + "원" : ""), "c-red");
    St.bars("g_mon", j.months.map(function (r) { return r[0].slice(2); }), [{v: j.months.map(function (r) { return r[1]; }), name: "판매"}, {v: j.months.map(function (r) { return r[2]; }), name: "소진", c: "#0E9F9A"}], {h: 210});
    St.$("g_leg").innerHTML = St.legend([["#1E5AA8", "판매 (판 날)"], ["#0E9F9A", "소진 (차감한 날)"]]) +
      (St.num(k.legacy_cnt) ? '<div class="note">가격 없는 예전 회원권 남은 ' + St.won(k.legacy_cnt) + "회는 금액에서 뺐습니다.</div>" : "");
    var C = [{t: "", n: 0}, {t: "판매", n: 1}, {t: "판매 금액", n: 1}, {t: "차감", n: 1}, {t: "소진 금액", n: 1}, {t: "환불", n: 1}, {t: "환불 금액", n: 1}];
    St.table("t_cats", [{t: "구분", n: 0}].concat(C.slice(1)), j.cats, {empty: "회원권 자료가 없습니다"});
    St.table("t_kinds", [{t: "회원권", n: 0}].concat(C.slice(1)), j.kinds, {name: "회원권_종류별", empty: "회원권 자료가 없습니다"});
    St.table("t_staff", [{t: "관리사", n: 0}, {t: "차감", n: 1}, {t: "소진 금액", n: 1}], j.staff, {empty: "차감 기록이 없습니다"});
    St.$("p_shops").style.display = SHOPS.length > 1 ? "" : "none";
    St.table("t_shops", [{t: "매장", n: 0}, {t: "판매", n: 1}, {t: "소진", n: 1}, {t: "남은 선수금", n: 1}], j.shops);
    var LC = [{t: "매장", n: 0}, {t: "회원", n: 0}, {t: "전화", n: 0}, {t: "회원권", n: 0}, {t: "남은 횟수", n: 1}, {t: "남은 금액", n: 1}, {t: "끝나는 날", n: 0}, {t: "마지막 관리", n: 0}];
    St.table("t_exp", LC, j.expiring, {total: false, empty: "30일 안에 끝나는 회원권이 없습니다"});
    St.$("n_exp").textContent = j.expiring.length + "개";
    St.table("t_idle", LC, j.idle.map(function (r) { var x = r.slice(); if (!x[7]) x[7] = "안 씀"; return x; }), {total: false, empty: "없습니다"});
    St.$("n_idle").textContent = j.idle.length + "개" + (j.idle.length >= 200 ? " (200개까지)" : "");
  }
  St.redraw = function () { if (data) draw(); };
  St.filters({onGo: load});
  load();
})();
</script>
<%@ include file="include/stat_bottom.jspf" %>
