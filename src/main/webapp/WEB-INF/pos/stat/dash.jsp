<%@ page contentType="text/html; charset=UTF-8" pageEncoding="UTF-8" %>
<%@ include file="include/stat_top.jspf" %>
<c:if test="${param.pw == '1'}"><div class="okmsg">비밀번호를 바꿨습니다.</div></c:if>
<div class="filters" id="filters"></div>
<div id="out">
  <section class="panel" id="ai_p" style="display:none;margin-bottom:14px"><div class="hd"><h2>✦ AI 매출 브리핑</h2><span class="note" id="ai_at"></span><button type="button" class="btn sm no-print" id="ai_re">다시 쓰기</button><button type="button" class="btn sm no-print" id="ai_cf">아침 알림톡</button></div>
    <div id="ai_t" style="font-size:15px;line-height:1.65"></div><div id="ai_al" style="display:flex;flex-direction:column;gap:6px;margin-top:10px"></div></section>
  <div class="dlg" id="dlg_brief"><div style="max-width:460px"><h3 style="margin:0">아침 매출 브리핑 알림톡</h3>
    <span class="note">매일 아침 <b id="bf_hour">9</b>시쯤 어제 매출 브리핑 (주의할 점 포함) 을 카카오톡으로 받습니다.  <span id="bf_ch">매장 카카오 채널로 가고, 알림톡 1건이 빠집니다.</span></span>
    <label class="chk"><input type="checkbox" id="bf_yn"> 받기</label>
    <label class="fl">휴대폰<input class="in" id="bf_hp" inputmode="numeric" placeholder="010-0000-0000"></label>
    <span class="note c-amber" id="bf_warn"></span>
    <div style="display:flex;gap:8px"><button type="button" class="btn pri" id="bf_save" style="flex:1">저장</button><button type="button" class="btn" id="bf_test">지금 시험 보내기</button><button type="button" class="btn" onclick="St.dlg('dlg_brief', false)">닫기</button></div>
    <span class="note" id="bf_msg"></span>
  </div></div>
  <div class="kpis" id="kpis"></div>
  <div class="row r32" style="margin-top:14px">
    <section class="panel"><div class="hd"><h2>일별 매출</h2><a href="${ctx}/stat/sales" class="no-print">자세히</a></div><div id="g_daily"></div></section>
    <section class="panel"><div class="hd"><h2 id="g_shops_t">매장별 매출</h2></div><div id="g_shops"></div></section>
  </div>
  <div class="row" style="margin-top:14px">
    <section class="panel"><div class="hd"><h2>매출 구분</h2></div><div id="g_kinds"></div></section>
    <section class="panel"><div class="hd"><h2>알림</h2></div><div id="alerts" style="display:flex;flex-direction:column;gap:8px"></div></section>
  </div>
</div>
<script>
(function () {
  var data;
  function load() {
    St.busy(St.$("out"), 1);
    St.get("/stat/dash.json", St.f).then(function (j) { data = j; draw(); }).catch(St.fail(St.$("kpis"))).then(function () { St.busy(St.$("out"), 0); });
    ai(false);
  }
  // AI 매출 브리핑 (2026-12-13) : 서버가 계산한 숫자로 AI 가 문장만.  설정이 없으면 (off) 칸을 숨김
  function ai(again) {
    St.$("ai_t").innerHTML = '<span class="c-mute">AI 가 매출을 읽는 중…</span>';
    St.get("/stat/ai/brief.json", Object.assign({again: again ? "Y" : ""}, St.f)).then(function (j) {
      if (j.off) { St.$("ai_p").style.display = "none"; return; }
      St.$("ai_p").style.display = "";
      St.$("ai_t").textContent = j.text;
      St.$("ai_at").textContent = j.at + " 기준";
      St.$("ai_al").innerHTML = (j.alerts || []).map(function (a) {
        return '<div class="alert ' + (a.lv === "red" ? "red" : "amber") + '" style="margin:0">' + (a.lv === "red" ? "⚠ " : "• ") + St.esc(a.t) + "</div>";
      }).join("");
    }).catch(function (e) { St.$("ai_p").style.display = ""; St.$("ai_t").innerHTML = '<span class="c-mute">' + St.esc(e && e.message ? e.message : "AI 브리핑을 못 했습니다") + "</span>"; });
  }
  St.$("ai_re").onclick = function () { ai(true); };
  // 아침 브리핑 알림톡 설정 (내 아이디)
  St.$("ai_cf").onclick = function () {
    St.$("bf_msg").textContent = "";
    St.get("/stat/ai/brief_conf.json", {}).then(function (c) {
      St.$("bf_yn").checked = c.yn === "Y";
      St.$("bf_hp").value = c.hp || "";
      St.$("bf_hour").textContent = c.hour;
      St.$("bf_ch").textContent = c.company ? "센스정보통신 채널로 갑니다." : "매장 카카오 채널로 가고, 알림톡 1건이 빠집니다.";
      St.$("bf_warn").textContent = !c.kko ? (c.company ? "본사 서버에 회사 카카오 채널 키 (nhn.kko.default_key) 가 없어 아직 보낼 수 없습니다." : "이 매장은 카카오 채널 (발신 프로필 키) 이 없어 보낼 수 없습니다. 본사에 채널 연결을 요청하세요.") :
        !c.auto ? "자동 발송이 꺼져 있습니다 (ai.brief.on=N).  시험 보내기만 됩니다." : (c.last ? "마지막으로 보낸 날 " + c.last : "");
      St.dlg("dlg_brief", true);
    }).catch(St.fail());
  };
  St.$("bf_save").onclick = function () {
    St.post("/stat/ai/brief_conf", {yn: St.$("bf_yn").checked ? "Y" : "N", hp: St.$("bf_hp").value}).then(function () {
      St.toast(St.$("bf_yn").checked ? "내일 아침부터 브리핑을 보냅니다" : "브리핑을 받지 않습니다"); St.dlg("dlg_brief", false);
    }).catch(St.fail(St.$("bf_msg")));
  };
  St.$("bf_test").onclick = function () {
    var b = this; b.disabled = true; St.$("bf_msg").textContent = "어제 브리핑을 만들어 보내는 중…";
    St.post("/stat/ai/brief_test", {hp: St.$("bf_hp").value}).then(function (r) { St.$("bf_msg").textContent = "결과 : " + r.msg; })
      .catch(St.fail(St.$("bf_msg"))).then(function () { b.disabled = false; });
  };
  function draw() {
    var j = data, up = j.prev ? (j.net - j.prev) * 100 / Math.abs(j.prev) : null;
    St.$("kpis").innerHTML =
      St.kpi("순매출", St.money(j.net), up == null ? "영수증 " + St.won(j.rcpt) + "건" : "같은 기간 앞 " + (up >= 0 ? "▲ " : "▼ ") + Math.abs(up).toFixed(1) + "% · 영수증 " + St.won(j.rcpt), "c-blue") +
      (j.hasWs && St.num(j.netW) !== 0 ? St.kpi("소매 · 도매", St.money(St.num(j.net) - St.num(j.netW)) + " · " + St.money(j.netW), "도매 " + St.pct(j.netW, j.net) + " · 오늘 도매 " + St.money(j.todayW), "c-teal") : "") +
      St.kpi("오늘 매출", St.money(j.today), "영수증 " + St.won(j.todayRcpt) + "건") +
      St.kpi("매입", St.money(j.buy), "입고 전표 " + St.won(j.buyCnt) + "건") +
      St.kpi("회원", St.won(j.mem) + "명", "새 회원 " + St.won(j.memNew) + " · 휴면 " + St.won(j.dormant), "c-teal");
    var lb = j.daily.map(function (r) { return r[0].slice(5); }), v = j.daily.map(function (r) { return r[1]; });
    if (j.hasWs && St.num(j.netW) !== 0)   // 소매 · 도매 나눠서
      St.bars("g_daily", lb, [{v: j.daily.map(function (r) { return St.num(r[1]) - St.num(r[2]); }), name: "소매", c: "#0E9F9A"},
                              {v: j.daily.map(function (r) { return r[2]; }), name: "도매", c: "#1E5AA8"}], {h: 210, label: "일별 매출"});
    else St.bars("g_daily", lb, [{v: v, name: "순매출"}], {h: 210, label: "일별 매출"});
    // 매장 아이디 + 그룹 : 같은 그룹 매장 (내 매장 ★)
    St.$("g_shops_t").textContent = j.shopsGrp ? "같은 그룹 매장 매출" : "매장별 매출";
    St.hbars("g_shops", j.shops.map(function (r) { return [(j.shopsGrp && r[0] === j.myShop ? "★ " : "") + (r[1] || r[0]), r[2]]; }));
    var kt = (j.kinds || []).reduce(function (x, r) { return x + St.num(r[1]); }, 0);
    St.hbars("g_kinds", (j.kinds || []).map(function (r) { return [r[0], r[1], St.money(r[1]) + " · " + St.pct(r[1], kt, 1)]; }), {c: "#0E9F9A"});
    St.$("alerts").innerHTML = j.alerts.length ? j.alerts.map(function (a) {
      var t = St.esc(a.t);
      return '<div class="alert ' + a.lv + '">' + (a.href ? '<a href="' + CTX + "/stat/" + a.href + '" style="color:inherit">' + t + " →</a>" : t) + "</div>";
    }).join("") : '<div class="note">알릴 것이 없습니다.</div>';
  }
  St.redraw = function () { if (data) draw(); };
  St.filters({onGo: load, excel: false});
  load();
})();
</script>
<%@ include file="include/stat_bottom.jspf" %>
