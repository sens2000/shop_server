<%@ page contentType="text/html; charset=UTF-8" pageEncoding="UTF-8" %>
<%@ include file="include/stat_top.jspf" %>
<div class="filters" id="filters"></div>
<div id="out" style="display:flex;flex-direction:column;gap:14px">
  <div class="kpis" id="kpis"></div>
  <section class="panel"><div class="hd"><h2>회원에게 알리기</h2><a class="btn pri sm" href="${ctx}/stat/msg">알림톡 · 문자 보내기</a><a class="btn sm" href="${ctx}/stat/msg/hist">보낸 내역</a></div>
    <div class="note">조건 (마지막 구매 · 등급 · 생일 · 포인트) 으로 회원을 골라 알림톡 · 브랜드 메시지 · 문자를 보냅니다. 광고는 광고 동의 회원에게만 갑니다.</div></section>
  <div class="row r32">
    <section class="panel"><div class="hd"><h2>월별 새 회원 · 구매 회원</h2></div><div id="g_mon"></div>
      <div id="g_leg"></div></section>
    <section class="panel"><div class="hd"><h2>등급별 회원 · 매출 (기간)</h2></div><div id="grades"></div></section>
  </div>
  <div class="row">
    <section class="panel"><div class="hd"><h2>마지막 구매 뒤 지난 날 (휴면 빼고)</h2></div><div id="g_rec"></div><div id="rec_btn" class="chips"></div></section>
    <section class="panel"><div class="hd"><h2>나이</h2></div><div id="g_age"></div></section>
  </div>
  <section class="panel" id="p_shops"><div class="hd"><h2>매장별 회원</h2></div><div id="shops"></div></section>
  <section class="panel"><div class="hd"><h2>개인정보 보호</h2><button type="button" class="btn sm" id="b_csv">회원 명단 받기</button></div>
    <div class="note" id="pv"></div></section>
</div>
<script>
(function () {
  var data, REC = ["", "~30일", "31~60일", "61~90일", "91~180일", "180일~", "산 적 없음"];
  function load() {
    St.busy(St.$("out"), 1);
    St.get("/stat/members.json", St.f).then(function (j) { data = j; draw(); }).catch(St.fail(St.$("kpis"))).then(function () { St.busy(St.$("out"), 0); });
  }
  function draw() {
    var j = data, k = j.kpi;
    St.$("kpis").innerHTML =
      St.kpi("전체 회원", St.won(k.total) + "명", "휴면 " + St.won(k.dormant) + " · 광고 동의 " + St.won(k.mkt), "c-blue") +
      St.kpi("새 회원 (기간)", St.won(k.newm) + "명", "이번 달 생일 " + St.won(k.birth) + "명") +
      St.kpi("구매 회원 (기간)", St.won(k.buyers) + "명", "2번 넘게 산 회원 " + St.won(k.repeats) + " · " + St.pct(k.repeats, k.buyers), "c-teal") +
      St.kpi("포인트 잔액", St.money(k.pts) + "P", "회원 매출 " + St.money(k.amt));
    St.bars("g_mon", j.months.map(function (r) { return r[0].slice(2); }), [{v: j.months.map(function (r) { return r[2]; }), name: "구매 회원"}, {v: j.months.map(function (r) { return r[1]; }), name: "새 회원", c: "#0E9F9A"}], {h: 210});
    St.$("g_leg").innerHTML = St.legend([["#1E5AA8", "구매 회원"], ["#0E9F9A", "새 회원"]]);
    St.table("grades", [{t: "등급", n: 0}, {t: "회원", n: 1}, {t: "구매 회원", n: 1}, {t: "매출", n: 1}, {t: "1인 평균", n: 2}], j.grades, {name: "등급별회원"});
    var rc = j.recency.map(function (r) { return [REC[r[0]], r[1]]; });
    St.hbars("g_rec", rc, {c: "#1E5AA8"});
    St.$("rec_btn").innerHTML = '<span class="note" style="align-self:center">이 회원에게 :</span>' + j.recency.filter(function (r) { return r[0] >= 4; }).map(function (r) {
      return '<a class="chip" style="display:inline-flex;align-items:center" href="' + CTX + "/stat/msg?rec=" + r[0] + (St.f.shop ? "&shop=" + encodeURIComponent(St.f.shop) : "") + '">' + REC[r[0]] + " " + St.won(r[1]) + "명 →</a>";
    }).join("");
    var AG = {1: "10대", 2: "20대", 3: "30대", 4: "40대", 5: "50대", 6: "60대~", 9: "모름"};
    St.hbars("g_age", j.ages.map(function (r) { return [AG[r[0]] || r[0], r[1], St.won(r[1]) + "명"]; }), {c: "#0E9F9A"});
    St.$("p_shops").style.display = SHOPS.length > 1 ? "" : "none";
    St.table("shops", [{t: "매장", n: 0}, {t: "회원", n: 1}, {t: "새 회원", n: 1}, {t: "구매 회원", n: 1}, {t: "휴면", n: 1}, {t: "광고 동의", n: 1}], j.shops, {name: "매장별회원"});
    St.$("pv").textContent = "화면에는 이름 · 전화번호를 보여 주지 않습니다. 명단 받기는 " + (WHO.dl ? "이 아이디는 가림 없이 받을 수 있고, " : "이름 · 전화를 가려서 (홍*동, 010-****-1234) 받고, ") + "받은 기록 (아이디 · 시각 · 인원) 을 남깁니다.";
  }
  St.$("b_csv").onclick = function () {
    if (!confirm("회원 명단을 받을까요? 받은 기록이 남습니다.")) return;
    location.href = CTX + "/stat/members.csv?shop=" + encodeURIComponent(St.f.shop || "");
  };
  St.redraw = function () { if (data) draw(); };
  St.filters({onGo: load});
  load();
})();
</script>
<%@ include file="include/stat_bottom.jspf" %>
