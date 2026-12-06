<%@ page contentType="text/html; charset=UTF-8" pageEncoding="UTF-8" %>
<%@ include file="include/stat_top.jspf" %>
<nav class="tabs"><a href="${ctx}/stat/msg">보내기</a><a href="${ctx}/stat/msg/hist" class="on">보낸 내역</a><a href="${ctx}/stat/msg/count">건수 관리</a></nav>
<div class="filters" id="filters"></div>
<div id="out" style="display:flex;flex-direction:column;gap:14px">
  <div class="kpis" id="kpis"></div>
  <section class="panel"><div class="hd"><h2>보내기 목록</h2><span class="note" id="j_note"></span></div><div id="jobs"></div>
    <span class="note">줄을 누르면 아래에 회원별 결과가 나옵니다. 예약은 보내기 전까지 취소할 수 있습니다. (자동) 은 POS 에서 결제 · 예약할 때 저절로 보낸 것입니다.</span></section>
  <div class="row r32" id="detail" style="display:none">
    <section class="panel"><div class="hd"><h2>고른 보내기</h2></div><div id="sum"></div></section>
    <section class="panel"><div class="hd"><h2 id="r_title">회원별 결과</h2></div><div class="chips" id="rf"></div><div id="res"></div>
      <div style="display:flex;gap:8px;justify-content:flex-end"><button type="button" class="btn sm" id="r_prev">이전</button><button type="button" class="btn sm" id="r_next">다음</button></div></section>
  </div>
  <section class="panel"><div class="note">보낸 내용과 결과는 1년 보관합니다 (광고는 동의 · 거부 기록과 함께). 전화번호는 가려서 보여 주고, 원래 번호는 서버에만 있습니다.</div></section>
</div>
<script>
(function () {
  var KIND = {A: '<span class="tag k">알림톡</span>', B: '<span class="tag bm">브랜드</span>', S: '<span class="tag s">문자</span>'};
  var ST = {R: '<span class="tag y">예약</span>', S: '<span class="tag b">보내는 중</span>', D: '<span class="tag g">완료</span>', X: '<span class="tag s">취소함</span>'};
  var data, cur = null, rf = "", rpage = 0;
  var ex = '<label class="fl">종류<select class="in" id="f_kind"><option value="">전체</option><option value="A">알림톡</option><option value="B">브랜드 메시지</option><option value="S">문자</option></select></label>' +
    '<label class="fl">상태<select class="in" id="f_st"><option value="">전체</option><option value="R">예약</option><option value="S">보내는 중</option><option value="D">완료</option><option value="F">실패 있음</option><option value="X">취소함</option></select></label>' +
    '<label class="fl">받는 사람 (끝 4자리)<input class="in" id="f_hp4" inputmode="numeric" maxlength="4" placeholder="1234" style="width:120px"></label>';
  function load() {
    St.busy(St.$("out"), 1);
    St.get("/stat/msg/hist.json", Object.assign({kind: St.$("f_kind").value, status: St.$("f_st").value, hp4: St.$("f_hp4").value}, St.f))
      .then(function (j) { data = j; draw(); }).catch(St.fail(St.$("jobs"))).then(function () { St.busy(St.$("out"), 0); });
  }
  function draw() {
    var k = data.kpi;
    St.$("kpis").innerHTML =
      St.kpi("보낸 건수", St.won(k.cnt) + "건", "보내기 " + St.won(k.jobs) + "번", "c-blue") +
      St.kpi("카톡으로 받음", St.won(k.ok) + "건", St.pct(k.ok, k.cnt), "c-teal") +
      St.kpi("문자로 대신 보냄", St.won(k.fb) + "건", St.pct(k.fb, k.cnt) + " · 카톡 없음 · 차단") +
      St.kpi("실패", St.won(k.fail) + "건", St.pct(k.fail, k.cnt) + " · 비용 합계 " + St.won(k.cost) + "원", "c-red");
    St.$("j_note").textContent = data.jobs.length + "번";
    St.table("jobs", [{t: "보낸 시각", n: 0}, {t: "매장", n: 0}, {t: "종류", n: "h"}, {t: "내용", n: 0}, {t: "보낸 사람", n: 0}, {t: "대상", n: 1}, {t: "카톡", n: 1}, {t: "문자 대체", n: 1}, {t: "실패", n: 1}, {t: "비용", n: 1}, {t: "상태", n: "h"}],
      data.jobs.map(function (j) { return [j.at, j.shop, KIND[j.kind] + (j.ad === "Y" ? ' <span class="c-mute" style="font-size:12px">광고</span>' : ""), j.title.length > 28 ? j.title.slice(0, 28) + "…" : j.title, j.who, j.cnt, j.kind === "S" ? "-" : j.ok, j.kind === "S" ? j.ok : j.fb, j.fail, j.cost, ST[j.status]]; }),
      {empty: "보낸 내역이 없습니다", click: function (r, i) { cur = data.jobs[i].id; rf = ""; rpage = 0; job(); }, fmt: function (i, v) { if (i === 6 && v === "-") return "-"; }});
    St.lastTable = {name: "보낸내역", cols: [{t: "보낸 시각"}, {t: "매장"}, {t: "종류"}, {t: "내용"}, {t: "보낸 사람"}, {t: "대상"}, {t: "성공"}, {t: "문자 대체"}, {t: "실패"}, {t: "비용"}, {t: "상태"}],
      rows: data.jobs.map(function (j) { return [j.at, j.shop, j.kind, j.title, j.who, j.cnt, j.ok, j.fb, j.fail, j.cost, j.status]; })};
  }
  function job() {
    St.get("/stat/msg/job.json", {id: cur, result: rf, page: rpage}).then(function (d) {
      var j = d.job, c = d.cnt;
      St.$("detail").style.display = "";
      var btns = (j.status === "R" ? '<button type="button" class="btn sm red" id="d_cancel">예약 취소</button>' : "") +
        (St.num(c.f) > 0 && (WHO.kind === "H" || WHO.dl) ? '<button type="button" class="btn sm" id="d_retry">실패한 ' + St.won(c.f) + "명 다시 보내기</button>" : "") +
        '<a class="btn sm" href="' + CTX + "/stat/msg/job.csv?id=" + j.id + '">결과 엑셀</a>' +
        '<a class="btn sm" href="' + CTX + "/stat/msg?shop=" + encodeURIComponent(j.shop_no) + "&kind=" + j.kind + '">새로 보내기</a>';
      St.$("sum").innerHTML = '<div style="display:flex;gap:8px;align-items:center;flex-wrap:wrap">' + KIND[j.kind] + "<b>" + St.esc(j.title) + '</b><span class="c-mute">' + St.esc(j.at) + " · " + St.esc(j.shop) + " · " + St.esc(j.user_id) + "</span>" + ST[j.status] + "</div>" +
        '<div class="box" style="white-space:pre-wrap;font-size:13px;line-height:1.65">' + St.esc(d.job.sample && d.job.sample[0] ? d.job.sample[0] : j.body) + "</div>" +
        '<div class="box"><div class="ln"><span>카톡</span><b>' + St.won(c.k) + '</b></div><div class="ln"><span>문자</span><b>' + St.won(c.m) + '</b></div><div class="ln"><span>실패</span><b class="c-red">' + St.won(c.f) + "</b></div>" +
        (St.num(c.w) ? '<div class="ln"><span>기다림</span><b>' + St.won(c.w) + "</b></div>" : "") + '<div class="ln tot"><span>비용</span><span>' + St.won(j.cost) + "원</span></div></div>" +
        '<div style="display:flex;gap:8px;flex-wrap:wrap">' + btns + "</div>";
      if (St.$("d_cancel")) St.$("d_cancel").onclick = function () { if (confirm("이 예약을 취소할까요?")) St.post("/stat/msg/cancel", {id: j.id}).then(function () { St.toast("취소했습니다"); load(); job(); }).catch(St.fail()); };
      if (St.$("d_retry")) St.$("d_retry").onclick = function () { if (confirm("실패한 회원에게 같은 내용으로 다시 보낼까요?")) St.post("/stat/msg/retry", {id: j.id}).then(function (r) { St.toast(St.won(r.cnt) + "명 다시 보내기를 접수했습니다"); load(); }).catch(St.fail()); };
      St.$("r_title").textContent = "회원별 결과 (" + St.won(j.cnt) + "명 중)";
      St.chips("rf", [["", "전체"], ["K", "카톡"], ["M", "문자"], ["F", "실패"], ["W", "기다림"]], rf, function (v) { rf = v; rpage = 0; job(); });
      var R = {K: '<span class="tag g">카톡</span>', M: '<span class="tag s">문자</span>', F: '<span class="tag r">실패</span>', W: '<span class="tag y">기다림</span>'};
      St.table("res", [{t: "받는 회원", n: 0}, {t: "전화", n: 0}, {t: "결과", n: "h"}, {t: "보낸 시각", n: 0}, {t: "문자", n: 0}, {t: "실패 이유", n: 0}],
        d.rows.map(function (r) { return [r[0], r[1], R[r[2]] || r[2], r[3] || "-", r[4] === "L" ? "장문" : r[4] === "S" ? "단문" : "", r[5]]; }), {total: false});
      St.$("r_prev").disabled = rpage <= 0; St.$("r_next").disabled = d.rows.length < 100;
      if (St.mobile()) St.$("detail").scrollIntoView({behavior: "smooth"});
    }).catch(St.fail());
  }
  St.$("r_prev").onclick = function () { if (rpage > 0) { rpage--; job(); } };
  St.$("r_next").onclick = function () { rpage++; job(); };
  St.filters({extra: ex, onGo: load});
  load();
})();
</script>
<%@ include file="include/stat_bottom.jspf" %>
