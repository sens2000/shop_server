<%@ page contentType="text/html; charset=UTF-8" pageEncoding="UTF-8" %>
<%@ include file="include/stat_top.jspf" %>
<nav class="tabs"><a href="${ctx}/stat/msg" class="on">보내기</a><a href="${ctx}/stat/msg/hist">보낸 내역</a><a href="${ctx}/stat/msg/count">건수 관리</a></nav>
<c:if test="${!memDl && whoKind != 'H'}"><div class="alert amber">이 아이디는 메시지를 보낼 수 없습니다 (미리보기만). 본사에 [회원 명단 · 메시지] 권한을 요청하세요.</div></c:if>
<div class="row r3">
  <section class="panel"><div class="hd"><h2><span class="step">1</span>받을 회원</h2></div>
    <label class="fl">매장<select class="in" id="shop"></select></label>
    <div class="fl">빠른 대상<div class="chips" id="quick"></div></div>
    <div id="rbbox" style="display:none;margin:6px 0 2px;padding:8px 10px;border-radius:8px;background:#FFF8E6;font-size:13px"></div>
    <div class="grid2">
      <label class="fl">마지막 구매<select class="in" id="rec"><option value="0">전체</option><option value="1">30일 안</option><option value="2">31~60일</option><option value="3">61~90일</option>
        <option value="7">91일 넘게 지남</option><option value="4">91~180일</option><option value="5">180일 넘게</option><option value="6">산 적 없음</option></select></label>
      <label class="fl">등급<select class="in" id="grade"><option value="">전체</option></select></label>
      <label class="fl">나이<select class="in" id="age"><option value="0">전체</option><option value="2">20대</option><option value="3">30대</option><option value="4">40대</option><option value="5">50대</option><option value="6">60대~</option></select></label>
      <label class="fl">생일<select class="in" id="birth"><option value="">전체</option><option value="M">이번 달</option><option value="N">다음 달</option></select></label>
      <label class="fl">포인트 (이상)<input class="in" id="minpt" inputmode="numeric" placeholder="0"></label>
      <label class="fl">가입<select class="in" id="newd"><option value="0">전체</option><option value="7">7일 안</option><option value="30">30일 안</option><option value="90">90일 안</option></select></label>
      <label class="fl">국내 · 외국인<select class="in" id="foreign"><option value="">전체</option><option value="N">국내</option><option value="Y">외국인</option></select></label>
    </div>
    <div class="box" id="cnt"><div class="empty">매장을 고르세요</div></div>
    <span class="note">휴면 회원은 빼고, 광고는 광고 동의 회원 · 수신거부 안 한 회원만 셉니다.</span>
  </section>
  <section class="panel"><div class="hd"><h2><span class="step">2</span>보낼 내용</h2></div>
    <div class="seg" role="tablist"><button type="button" data-k="A">알림톡</button><button type="button" data-k="B">브랜드 메시지</button><button type="button" data-k="S">문자</button></div>
    <div class="alert" id="hint"></div>
    <label class="fl" id="l_tpl"><span id="tpl_lbl">문구</span><select class="in" id="tpl"></select></label>
    <label class="fl">제목 (내 기록용)<input class="in" id="title" maxlength="50" placeholder="예: 겨울 세일 · 휴면 회원"></label>
    <label class="fl"><span style="display:flex;justify-content:space-between;align-items:center">내용<button type="button" class="btn sm" id="b_ai" style="display:none">✦ AI 문구 만들기</button></span><textarea class="in" id="body" rows="7" maxlength="900"></textarea></label>
    <div class="vars" id="vars"></div>
    <div style="display:flex;justify-content:space-between;font-size:13px;color:#64748B"><span id="adnote"></span><span id="len"></span></div>
    <label class="fl" id="l_from" style="display:none">보내는 번호 (문자)<select class="in" id="from"></select></label>
    <label class="chk" id="l_adS"><input type="checkbox" id="adS"> 광고 문자 (할인 · 행사 · 신상품 안내는 광고)</label>
    <div class="grid2" id="btnrow"><label class="fl">버튼 이름<input class="in" id="btn_nm" maxlength="14" placeholder="예: 쿠폰 받기"></label><label class="fl">버튼 주소<input class="in" id="btn_url" placeholder="https://"></label></div>
    <label class="chk" id="l_fb"><input type="checkbox" id="fb" checked> 카카오톡으로 못 받으면 문자로 대신 보내기</label>
    <fieldset style="border:0;padding:0;margin:0;display:flex;flex-direction:column;gap:8px"><legend class="fl" style="margin-bottom:6px">보내는 시각</legend>
      <div style="display:flex;gap:14px;align-items:center;flex-wrap:wrap"><label class="chk"><input type="radio" name="when" value="now" checked> 지금</label>
        <label class="chk"><input type="radio" name="when" value="at"> 예약</label><input type="datetime-local" class="in" id="at"></div>
      <span class="note c-amber" id="quiet">광고는 밤 9시 ~ 아침 8시에 보낼 수 없어 다음 날 8시로 미뤄집니다.</span></fieldset>
    <div style="display:flex;gap:8px"><button type="button" class="btn sm" id="b_save">이 문구 저장</button><button type="button" class="btn sm red" id="b_tdel" style="display:none">저장한 문구 지우기</button></div>
  </section>
  <section class="panel"><div class="hd"><h2><span class="step">3</span>미리보기 · 보내기</h2></div>
    <div class="phone" id="pv"></div>
    <span class="note" id="pv_who"></span>
    <div class="box" id="cost"></div>
    <div style="display:flex;gap:8px"><button type="button" class="btn" id="b_test">내 휴대폰으로 시험</button><button type="button" class="btn pri" id="b_send" style="flex:1">보내기</button></div>
    <span class="note">보내기 전에 한 번 더 묻습니다. 예약은 [보낸 내역] 에서 보내기 전까지 취소할 수 있습니다.</span>
  </section>
</div>
<div class="dlg" id="dlg_list"><div style="max-width:820px;width:96%"><h3 id="ls_t">보낼 회원</h3>
  <div style="display:flex;gap:8px;margin-bottom:8px"><input class="in" id="ls_q" placeholder="이름 · 휴대폰 · 회원번호로 찾기 (비우면 지금 조건)" style="flex:1"><button type="button" class="btn" id="ls_find">찾기</button></div>
  <div id="ls_body" style="max-height:55vh;overflow:auto"></div>
  <div style="display:flex;gap:8px;margin-top:10px;align-items:center"><span class="note" id="ls_note" style="flex:1"></span>
    <button type="button" class="btn pri" id="ls_use">고른 0명에게 보내기</button><button type="button" class="btn" onclick="St.dlg('dlg_list', false)">닫기</button></div>
</div></div>
<div class="dlg" id="dlg_ai"><div style="max-width:680px;width:96%"><h3 style="margin:0">AI 문구 만들기</h3>
  <span class="note" id="ai_who"></span>
  <label class="fl">무엇을 알릴까요? (행사 · 혜택 · 기간 · 상품을 적어 주세요.  적은 것만 씁니다)<textarea class="in" id="ai_what" rows="3" maxlength="500" placeholder="예: 겨울 세일 전 품목 20%, 12월 20일까지.  구매 고객 샘플 증정"></textarea></label>
  <div class="fl">말투<div class="chips" id="ai_tone"></div></div>
  <label class="chk" id="l_ai90"><input type="checkbox" id="ai90" checked> 단문으로 짧게 (90바이트, 한글 약 40자)</label>
  <div style="display:flex;gap:8px"><button type="button" class="btn pri" id="ai_go" style="flex:1">문구 3개 만들기</button><button type="button" class="btn" onclick="St.dlg('dlg_ai', false)">닫기</button></div>
  <div id="ai_out" style="display:flex;flex-direction:column;gap:10px"></div>
  <span class="note">AI 가 쓴 초안입니다. 혜택 · 날짜가 맞는지 꼭 확인하고 고쳐서 보내세요.  (광고) · 수신거부 문구는 보낼 때 자동으로 붙습니다.</span>
</div></div>
<section class="panel"><div class="hd"><h2>지켜야 할 것 (자동으로 막음)</h2></div>
  <ul class="note" style="margin:0;padding-left:18px">
    <li>알림톡은 카카오가 승인한 <b>정보성 템플릿</b>만 (포인트 · 예약 · 적립 안내). 광고 문구는 넣을 수 없습니다.</li>
    <li>광고는 브랜드 메시지나 문자로, <b>광고 수신 동의 회원</b>에게만. 앞에 (광고) 매장 이름, 끝에 무료 수신거부 번호가 자동으로 붙습니다.</li>
    <li>밤 9시 ~ 아침 8시 광고 금지 · 수신거부 회원은 다시 보내지 않음 · 보내는 번호는 매장에 등록된 번호 · 카카오 채널은 매장별.</li>
  </ul>
</section>
<script>
(function () {
  var qs = new URLSearchParams(location.search);
  var kind = "B", T = null, tpls = [], RB = "N", VARS = ["이름", "매장", "포인트", "등급", "상품", "전화"].map(function (v) { return "#" + "{" + v + "}"; });
  var canSend = WHO.kind === "H" || WHO.dl;
  var HINT = {
    A: ["blue", "알림톡 : 정보 안내만 됩니다 (광고 X). 카카오가 승인한 템플릿을 골라 그대로 보냅니다. 채널 친구가 아니어도 받습니다."],
    B: ["amber", "브랜드 메시지 : 광고를 카카오톡으로 보냅니다. 광고 동의 회원에게만, (광고) · 수신거부 문구가 자동으로 붙습니다."],
    S: ["", "문자 : 카카오톡이 없는 회원도 받습니다. 90바이트가 넘으면 장문 (LMS) 으로 바뀝니다."]
  };
  // 매장
  var sh = St.$("shop");
  sh.innerHTML = (SHOPS.length > 1 ? '<option value="">매장을 고르세요</option>' : "") + St.shopOpts(qs.get("shop") || St.f.shop, false);
  if (SHOPS.length > 1 && !(qs.get("shop") || St.f.shop)) sh.value = "";
  ["rec", "grade", "age", "birth", "newd", "foreign"].forEach(function (k) { if (qs.get(k)) St.$(k).value = qs.get(k); });
  if (qs.get("rec") && ["1", "2", "3", "4", "5", "6", "7"].indexOf(qs.get("rec")) >= 0) St.$("rec").value = qs.get("rec");
  var QUICK = [["q91", "91일 넘게 안 온 회원"], ["qbm", "이번 달 생일"], ["qbn", "다음 달 생일"], ["qnew", "새 회원 (30일)"], ["qpt", "포인트 1만 이상"], ["qall", "조건 지우기"]];
  St.chips("quick", QUICK, "", function (v) {
    ["rec", "age", "birth", "newd", "foreign", "grade"].forEach(function (k) { St.$(k).value = St.$(k).options[0].value; });
    St.$("minpt").value = "";
    RB = "N";
    if (v === "q91") St.$("rec").value = "7";
    if (v === "qbm") St.$("birth").value = "M";
    if (v === "qbn") St.$("birth").value = "N";
    if (v === "qnew") St.$("newd").value = "30";
    if (v === "qpt") St.$("minpt").value = "10000";
    count();
  });
  function cond() {
    var p = {shop: sh.value, kind: kind, ad: kind === "S" && !St.$("adS").checked ? "N" : "Y"};
    ["rec", "grade", "age", "birth", "newd", "foreign"].forEach(function (k) { p[k] = St.$(k).value; });
    p.minpt = St.$("minpt").value.replace(/\D/g, "");
    if (RB === "Y") p.rebuy = "Y";
    return p;
  }
  // 재구매 시기 알림 (본사 환경설정에서 켠 매장만)
  var RB_OPEN = false, RB_BODY = "#" + "{이름}님, #" + "{상품} 다 쓰실 때예요. 들러 주세요";
  function rbBox(r) {
    var bx = St.$("rbbox");
    if (!r || !r.on) { bx.style.display = "none"; if (RB === "Y") { RB = "N"; } return; }
    bx.style.display = "";
    bx.innerHTML = '<b>재구매 시기</b> 오늘 대상 <b class="c-blue">' + St.won(r.cnt) + "명</b>" + (r.sent ? ' <span class="c-mute">(보냄 ' + St.won(r.sent) + "명)</span>" : "") +
      ' <span class="c-mute">· ' + (r.mode === "A" ? "자동 발송 매장 (매일 " + St.esc(r.hour) + "시쯤)" : "목록 확인 후 발송") + "</span> " +
      (RB === "Y" ? '<button type="button" class="btn sm pri" id="b_rblist">재구매 명단 보기</button> <button type="button" class="btn sm" id="b_rboff">재구매 대상 해제</button>' : '<button type="button" class="btn sm pri" id="b_rbon"' + (r.cnt ? "" : " disabled") + ">재구매 대상 보기</button>") +
      '<div class="c-mute" style="font-size:12px;margin-top:4px">다 떨어질 때가 된 상품이 있는 회원 (평소 다시 사던 주기).  문구에 #' + "{상품} 을 넣으면 회원마다 그 상품 이름이 들어감.  한 번 알린 상품은 30일 동안 다시 안 나옴.</div>";
    if (St.$("b_rbon")) St.$("b_rbon").onclick = function () {
      ["rec", "age", "birth", "newd", "foreign", "grade"].forEach(function (k) { St.$(k).value = St.$(k).options[0].value; });
      St.$("minpt").value = "";
      RB = "Y"; PICK = null; drawPick();
      if (kind === "A") setKind("S");
      St.$("adS").checked = true;   // 재구매 안내는 광고 (수신거부 번호 필요)
      if (!St.$("body").value.trim()) St.$("body").value = RB_BODY;
      RB_OPEN = true;
      count();
    };
    if (St.$("b_rblist")) St.$("b_rblist").onclick = function () { showList(); };
    if (St.$("b_rboff")) St.$("b_rboff").onclick = function () { RB = "N"; PICK = null; drawPick(); count(); };
  }
  // 발신번호 고르기 : 번호가 2개 넘고 문자로 (또는 카톡 못 받으면 문자로) 나갈 때
  function fromVis() { St.$("l_from").style.display = T && (T.senderTels || []).length > 1 && (kind === "S" || St.$("fb").checked) ? "" : "none"; }
  function isAd() { return kind === "B" || (kind === "S" && St.$("adS").checked); }
  var tmr;
  function count() {
    clearTimeout(tmr);
    if (!sh.value) { St.$("cnt").innerHTML = '<div class="empty">매장을 고르세요</div>'; T = null; preview(); return; }
    tmr = setTimeout(function () {
      St.busy(St.$("cnt"), 1);
      St.get("/stat/msg/target.json", cond()).then(function (j) {
        var g = St.$("grade"), gv = g.value;
        if (!T || T.shop !== sh.value) {
          g.innerHTML = '<option value="">전체</option>' + j.grades.map(function (x) { return '<option value="' + St.esc(x.cd) + '">' + St.esc(x.nm) + "</option>"; }).join("");
          g.value = gv;
        }
        var fv = St.$("from").value;
        if (!T || T.shop !== sh.value) fv = "";
        T = j; T.shop = sh.value; tpls = j.tpls;
        var tl = j.senderTels || [];
        St.$("from").innerHTML = tl.map(function (t, i) { return '<option value="' + St.esc(t) + '">' + St.esc(t) + (i === 0 ? " (기본)" : "") + "</option>"; }).join("");
        if (fv && tl.indexOf(fv) >= 0) St.$("from").value = fv;
        fromVis();
        rbBox(j.rebuy);
        if (T.ips && kind !== "S") setKind("S");
        St.$("cnt").innerHTML = '<div class="ln"><span>조건에 맞는 회원</span><b>' + St.won(j.match) + "명</b></div>" +
          (isAd() ? '<div class="ln c-mute"><span>광고 동의 안 함</span><span>− ' + St.won(j.noad) + "</span></div>" : "") +
          '<div class="ln c-mute"><span>휴대폰 없음' + (isAd() ? " · 수신거부" : "") + '</span><span>− ' + St.won(j.nohpopt) + "</span></div>" +
          '<div class="ln tot"><span>보낼 회원</span><span class="c-blue">' + St.won(j["final"]) + "명" +
            ' <a href="#" id="b_list" style="font-size:12px;font-weight:600;margin-left:6px">명단 보기 · 고르기</a>' + "</span></div>" +
          (j.ips ? '<div class="ln"><span>문자 잔량</span><b class="' + (j.ipsRemain < j["final"] ? "c-red" : "c-blue") + '">' +
            (j.ipsRemain < -1e12 ? "확인 실패" : St.won(j.ipsRemain) + "건") + "</b></div>" +
            (/실패|없음/.test(j.ipsInfo || "") ? '<div class="ln c-red" style="font-size:12px"><span>' + St.esc(j.ipsInfo) + "</span></div>" : "") : "");
        if (St.$("b_list")) St.$("b_list").onclick = function (e) { e.preventDefault(); showList(); };
        if (RB_OPEN) { RB_OPEN = false; if (RB === "Y") showList(); }   // [재구매 대상 보기] → 바로 명단
        fillTpl();
        preview();
      }).catch(St.fail(St.$("cnt"))).then(function () { St.busy(St.$("cnt"), 0); });
    }, 250);
  }
  ["rec", "grade", "age", "birth", "newd", "foreign"].forEach(function (k) { St.$(k).onchange = count; });
  St.$("minpt").oninput = count;
  sh.onchange = function () { T = null; PICK = null; RB = "N"; drawPick(); count(); };
  // 종류
  document.querySelectorAll(".seg [data-k]").forEach(function (b) { b.onclick = function () { setKind(b.getAttribute("data-k")); }; });
  // 보낼 회원 명단 (같은 조건 또는 이름 · 휴대폰 찾기, 300명).  체크한 회원만 보내기 가능, 휴대폰 없음 · 광고 안 됨은 못 고름
  var PICK = null, LS = [], SEL = {};
  function showList() {
    SEL = {};
    (PICK || []).forEach(function (x) { SEL[x.no] = x; });
    St.$("ls_q").value = "";
    St.dlg("dlg_list");
    loadList();
  }
  function loadList() {
    var p = cond(); p.q = St.$("ls_q").value.trim();
    St.$("ls_t").textContent = p.q ? "회원 찾기 : " + p.q : (RB === "Y" ? "재구매 시기 회원 " : "보낼 회원 ") + St.won(T ? T["final"] : 0) + "명";
    St.$("ls_body").innerHTML = '<div class="empty">불러오는 중...</div>';
    St.get("/stat/msg/target_list.json", p).then(function (r) {
      LS = r.rows;
      St.$("ls_body").innerHTML = r.rows.length ? '<table class="t" style="width:100%"><thead><tr><th><input type="checkbox" id="ls_all" title="고를 수 있는 회원 모두"></th><th>회원번호</th><th>이름</th><th>휴대폰</th><th>등급</th><th style="text-align:right">포인트</th><th>마지막 구매</th>' + (RB === "Y" ? "<th>다 떨어질 상품</th>" : "") + '<th>광고 동의</th></tr></thead><tbody>' +
        r.rows.map(function (x, i) {
          return "<tr" + (x.can ? "" : ' style="color:#94A3B8"') + '><td><input type="checkbox" data-i="' + i + '"' + (x.can ? (SEL[x.no] ? " checked" : "") : " disabled") + ' title="' + St.esc(x.why || "") + '"></td><td>' + St.esc(x.no) + "</td><td>" + St.esc(x.nm) + "</td><td>" +
            (x.can ? St.esc(x.hp) : St.esc(x.hp || "") + ' <span class="c-red" style="font-size:11px">' + St.esc(x.why) + "</span>") + "</td><td>" + St.esc(x.grade) + '</td><td style="text-align:right">' + St.won(x.pt) + "</td><td>" + St.esc(x.last || "-") + "</td>" + (RB === "Y" ? "<td>" + St.esc(x.rb || "") + (x.rbcd ? '<div style="font-size:12px;color:#1E5AA8">문자 : ' + St.esc(x.rbsms) +
              ' <a href="#" class="rb_ed" data-cd="' + St.esc(x.rbcd) + '" data-nm="' + St.esc(x.rbsms) + '">✎ 고치기</a></div>' : "") + "</td>" : "") + "<td>" + (x.mkt === "Y" ? "예" : "아니오") + "</td></tr>";
        }).join("") + "</tbody></table>" : '<div class="empty">없습니다</div>';
      St.$("ls_body").querySelectorAll("input[data-i]").forEach(function (c) {
        c.onchange = function () { var x = LS[+c.getAttribute("data-i")]; if (c.checked) SEL[x.no] = {no: x.no, nm: x.nm}; else delete SEL[x.no]; selCnt(); };
      });
      // 문자에 들어갈 상품 이름 고치기 (매장 · 상품마다 저장, 다음에도 그 이름)
      St.$("ls_body").querySelectorAll(".rb_ed").forEach(function (a) {
        a.onclick = function (e) {
          e.preventDefault();
          var v = window.prompt("문자에 넣을 상품 이름 (짧게, 비우면 원래 이름)", a.getAttribute("data-nm"));
          if (v === null) return;
          St.post("/stat/msg/item_short", {shop: sh.value, cd: a.getAttribute("data-cd"), nm: v.trim()}).then(function (r) {
            if (!r.ok) { alert(r.err || "저장 못 함"); return; }
            loadList(); count();
          }).catch(function (er) { alert(er && er.message ? er.message : "저장 못 함"); });
        };
      });
      if (St.$("ls_all")) St.$("ls_all").onchange = function () {
        var on = this.checked;
        St.$("ls_body").querySelectorAll("input[data-i]:not(:disabled)").forEach(function (c) { c.checked = on; c.onchange(); });
      };
      St.$("ls_note").textContent = (r.rows.length >= 300 ? "300명까지 보여 줌 (찾기로 좁히세요). " : "") + (r.full ? "" : "이름 · 휴대폰은 가려서 보여 줌. ") + "회색은 고를 수 없음 (휴대폰 없음 · 광고 안 됨)";
      selCnt();
    }).catch(St.fail(St.$("ls_body")));
  }
  function selCnt() { St.$("ls_use").textContent = "고른 " + Object.keys(SEL).length + "명에게 보내기"; }
  St.$("ls_find").onclick = loadList;
  St.$("ls_q").onkeydown = function (e) { if (e.key === "Enter") loadList(); };
  St.$("ls_use").onclick = function () {
    var k = Object.keys(SEL);
    PICK = k.length ? k.map(function (n) { return SEL[n]; }) : null;
    St.dlg("dlg_list", false);
    drawPick();
    preview();
  };
  function drawPick() {
    var el = St.$("pick_box");
    if (!el) { el = document.createElement("div"); el.id = "pick_box"; St.$("cnt").parentNode.insertBefore(el, St.$("cnt").nextSibling); }
    el.innerHTML = PICK ? '<div class="alert amber" style="margin-top:8px">조건 대신 <b>고른 회원 ' + PICK.length + "명</b>에게만 보냅니다 : " +
      St.esc(PICK.slice(0, 5).map(function (x) { return x.nm; }).join(", ")) + (PICK.length > 5 ? " 외" : "") +
      ' <a href="#" id="pick_edit">다시 고르기</a> · <a href="#" id="pick_clr">고르기 풀기</a></div>' : "";
    if (PICK) {
      St.$("pick_edit").onclick = function (e) { e.preventDefault(); showList(); };
      St.$("pick_clr").onclick = function (e) { e.preventDefault(); PICK = null; drawPick(); preview(); };
    }
  }
  function setKind(k) {
    // ipserver 방식 (msg.provider=IPS) : 지금은 문자 (단문) 만
    if (T && T.ips && k !== "S") { St.toast("알림톡 · 브랜드 메시지는 아직 연결 전입니다. 문자만 보낼 수 있습니다."); k = "S"; }
    kind = k;
    document.querySelectorAll(".seg [data-k]").forEach(function (b) { b.classList.toggle("on", b.getAttribute("data-k") === k); });
    St.$("hint").className = "alert " + HINT[k][0]; St.$("hint").textContent = HINT[k][1];
    St.$("tpl_lbl").textContent = k === "A" ? "승인된 템플릿" : "저장한 문구";
    St.$("body").readOnly = k === "A";
    St.$("btn_nm").readOnly = St.$("btn_url").readOnly = k === "A";
    St.$("l_adS").style.display = k === "S" ? "" : "none";
    fromVis();
    St.$("btnrow").style.display = k === "S" ? "none" : "";
    St.$("l_fb").style.display = k === "S" ? "none" : "";
    St.$("vars").style.display = k === "A" ? "none" : "";
    St.$("b_ai").style.display = k === "A" ? "none" : "";   // AI 문구 : 문자 · 브랜드 메시지만 (알림톡은 승인 템플릿 그대로)
    if (k === "A") St.$("body").value = "";
    fillTpl();
    count();
  }
  function fillTpl() {
    var s = St.$("tpl"), cur = s.value, list = tpls.filter(function (t) { return t.kind === kind; });
    s.innerHTML = (kind === "A" ? (list.length ? "" : '<option value="">승인된 템플릿이 없습니다 (본사에 요청)</option>') : '<option value="">새로 쓰기</option>') +
      list.map(function (t) { return '<option value="' + t.id + '">' + St.esc(t.nm) + (t.shop === "*" ? " (공통)" : "") + "</option>"; }).join("");
    if (list.some(function (t) { return String(t.id) === cur; })) s.value = cur;
    if (kind === "A" && s.value) useTpl();
    St.$("b_tdel").style.display = kind !== "A" && s.value ? "" : "none";
  }
  function useTpl() {
    var t = tpls.filter(function (x) { return String(x.id) === St.$("tpl").value; })[0];
    if (t) { St.$("body").value = t.body; St.$("btn_nm").value = t.btn || ""; St.$("btn_url").value = t.url || ""; if (!St.$("title").value) St.$("title").value = t.nm; }
    St.$("b_tdel").style.display = kind !== "A" && t && (t.shop !== "*" || WHO.kind === "H") ? "" : "none";
    preview();
  }
  St.$("tpl").onchange = useTpl;
  St.$("vars").innerHTML = VARS.map(function (v) { return '<button type="button" data-v="' + St.esc(v) + '">' + St.esc(v) + "</button>"; }).join("") + '<span class="c-mute">누르면 넣기 · 회원마다 바뀜</span>';
  St.$("vars").querySelectorAll("button").forEach(function (b) {
    b.onclick = function () {
      var ta = St.$("body"), v = b.getAttribute("data-v"), s = ta.selectionStart || ta.value.length;
      ta.value = ta.value.slice(0, s) + v + ta.value.slice(ta.selectionEnd || s); ta.focus(); ta.selectionStart = ta.selectionEnd = s + v.length; preview();
    };
  });
  ["body", "btn_nm", "btn_url", "title"].forEach(function (k) { St.$(k).oninput = preview; });
  // ---------------------------------------------------------------- AI 문구 만들기 (2026-12-13) : 초안 3개 → [이 문구 쓰기]
  var AI_TONE = "기본";
  St.$("ai_tone").innerHTML = ["기본", "친근하게", "정중하게", "짧고 간결하게"].map(function (t) { return '<a href="#" class="chip' + (t === AI_TONE ? " on" : "") + '" data-t="' + t + '">' + t + "</a>"; }).join("");
  St.$("ai_tone").onclick = function (e) {
    var a = e.target.closest("[data-t]"); if (!a) return; e.preventDefault(); AI_TONE = a.getAttribute("data-t");
    St.$("ai_tone").querySelectorAll(".chip").forEach(function (x) { x.classList.toggle("on", x === a); });
  };
  function aiTarget() {
    var t, lb = {rec: "마지막 구매", grade: "등급", age: "나이", birth: "생일", newd: "가입", foreign: ""};
    t = [];
    ["rec", "grade", "age", "birth", "newd", "foreign"].forEach(function (k) {
      var s = St.$(k); if (s.selectedIndex > 0) t.push((lb[k] ? lb[k] + " " : "") + s.options[s.selectedIndex].text);
    });
    return (t.length ? t.join(", ") : "전체 회원") + (T ? " (약 " + St.won(PICK ? PICK.length : T["final"]) + "명)" : "");
  }
  St.$("b_ai").onclick = function () {
    var ips = T && T.ips;
    St.$("l_ai90").style.display = kind === "S" && !ips ? "" : "none";
    St.$("ai_who").textContent = (kind === "B" ? "브랜드 메시지" : ips ? "문자 단문 (90바이트)" : "문자") + " · 받는 회원 : " + aiTarget();
    St.$("ai_out").innerHTML = "";
    St.dlg("dlg_ai", true);
    St.$("ai_what").focus();
  };
  St.$("ai_go").onclick = function () {
    var what = St.$("ai_what").value.trim();
    if (what.length < 2) { St.toast("무엇을 알릴지 적어 주세요"); return; }
    var b = this, s90 = kind === "S" && ((T && T.ips) || St.$("ai90").checked);
    b.disabled = true; b.textContent = "만드는 중… (10초쯤)";
    St.$("ai_out").innerHTML = "";
    St.post("/stat/ai/msg.json", {shop: sh.value, kind: kind, what: what, target: aiTarget(), tone: AI_TONE === "기본" ? "" : AI_TONE, sms90: s90 ? "Y" : "N"}).then(function (j) {
      St.$("ai_out").innerHTML = j.drafts.map(function (d, i) {
        var over = kind === "S" && s90 && d.bytes > 90;
        return '<div class="box" style="display:flex;flex-direction:column;gap:6px"><div style="display:flex;justify-content:space-between;font-size:13px"><b>' + St.esc(d.label) + "</b>" +
          '<span class="' + (over ? "c-red" : "c-mute") + '">' + (kind === "S" ? St.won(d.bytes) + "바이트" + (over ? " (90 넘음)" : "") : St.won(d.body.length) + "자") + "</span></div>" +
          '<div style="white-space:pre-wrap;font-size:14px;line-height:1.5">' + St.esc(d.body) + "</div>" +
          '<button type="button" class="btn sm pri" data-i="' + i + '" style="align-self:flex-end">이 문구 쓰기</button></div>';
      }).join("");
      St.$("ai_out").querySelectorAll("button[data-i]").forEach(function (x) {
        x.onclick = function () {
          St.$("body").value = j.drafts[+x.getAttribute("data-i")].body;
          St.$("tpl").value = "";
          St.dlg("dlg_ai", false);
          preview();
          St.toast("문구를 넣었습니다. 확인하고 고쳐서 보내세요.");
        };
      });
    }).catch(St.fail(St.$("ai_out"))).then(function () { b.disabled = false; b.textContent = "문구 3개 만들기"; });
  };
  St.$("adS").onchange = count;
  St.$("from").onchange = preview;
  St.$("fb").onchange = function () { fromVis(); preview(); };
  // 예약 시각 기본 : 내일 10시
  (function () { var d = new Date(); d.setDate(d.getDate() + 1); St.$("at").value = St.ymd(d) + "T10:00"; })();
  document.querySelectorAll('input[name="when"]').forEach(function (r) { r.onchange = preview; });
  St.$("at").onchange = function () { document.querySelector('input[name="when"][value="at"]').checked = true; preview(); };
  function bytes(s) { var n = 0; for (var i = 0; i < s.length; i++) n += s.charCodeAt(i) > 127 ? 2 : 1; return n; }
  function filled() {
    var s = T && T.sample ? T.sample : {nm: "홍*동", pt: 12400, grade: "VIP"};
    var b = St.$("body").value.split(VARS[0]).join(s.nm).split(VARS[1]).join(T ? T.shopNm : "매장").split(VARS[2]).join(St.won(s.pt)).split(VARS[3]).join(s.grade || "").split(VARS[4]).join(s.item || "수분 크림").split(VARS[5]).join(T && T.shopTel ? T.shopTel : "02-000-0000");
    if (isAd()) b = "(광고) " + (T ? T.shopNm : "매장") + "\n" + b + "\n\n무료수신거부 " + (T && T.optoutTel ? T.optoutTel : "080-000-0000");
    return b;
  }
  function preview() {
    var b = filled(), sms = kind === "S", len = St.$("body").value.length;
    St.$("pv").style.background = sms ? "#E2E8F0" : "#B2C7DA";
    var head = kind === "A" ? '<div class="h">알림톡 도착</div>' : "", btn = !sms && St.$("btn_nm").value ? '<div class="k">' + St.esc(St.$("btn_nm").value) + "</div>" : "";
    St.$("pv").innerHTML = '<span style="font-size:12px;color:#475569;text-align:center">' + (sms ? "문자 · " + St.esc(St.$("from").value || (T && T.senderTel ? T.senderTel : "매장 번호")) : "카카오톡 · " + St.esc(T ? T.shopNm : "매장") + " 채널") + "</span>" +
      '<div style="display:flex;gap:8px;align-items:flex-start"><span style="width:36px;height:36px;border-radius:12px;background:#1E5AA8;color:#fff;font-size:12px;font-weight:800;display:flex;align-items:center;justify-content:center;flex:none">' +
      St.esc((T ? T.shopNm : "매장").slice(0, 2)) + '</span><div class="bubble">' + head + '<div class="b">' + St.esc(sms ? "[Web발신]\n" + b : b) + "</div>" + btn + "</div></div>";
    St.$("pv_who").textContent = T && T.sample ? "보낼 회원 중 \"" + T.sample.nm + "\" 님 예시로 바꿔서 보여 줌" : "";
    var by = bytes(b);
    var ipsM = T && T.ips;
    St.$("len").textContent = sms ? (ipsM ? (by > 90 ? "90바이트 넘음 (단문만 됨) · " : "단문 · ") + by + " / 90바이트" : (by > 90 ? "장문 (LMS) · " : "단문 · ") + by + "바이트") : len + "자 / 900자";
    St.$("len").style.color = sms && ipsM && by > 90 ? "#DC2626" : "";
    St.$("adnote").textContent = kind === "A" ? "템플릿 그대로만 보낼 수 있음" : isAd() ? "(광고) · 수신거부 자동으로 붙음" : "";
    var when = document.querySelector('input[name="when"]:checked').value, at = when === "at" ? new Date(St.$("at").value) : new Date();
    St.$("quiet").style.display = isAd() && (at.getHours() >= 21 || at.getHours() < 8) ? "" : "none";
    // 비용
    if (!T) { St.$("cost").innerHTML = '<div class="note">매장을 고르면 비용이 나옵니다.</div>'; return; }
    var n = PICK ? PICK.length : T["final"], p = T.price, unit = kind === "A" ? p.A : kind === "B" ? p.B : (by > 90 ? p.L : p.S), fbn = kind !== "S" && St.$("fb").checked ? Math.round(n * 0.1) : 0, fbu = by > 90 ? p.L : p.S;
    var sum = n * unit + fbn * fbu, rem = T.remain[kind];
    St.$("cost").innerHTML = '<div class="ln"><span>보낼 회원</span><b>' + St.won(n) + "명</b></div>" +
      '<div class="ln"><span>' + (kind === "A" ? "알림톡" : kind === "B" ? "브랜드 메시지" : by > 90 ? "문자 (장문)" : "문자 (단문)") + " " + St.won(n) + "건 × " + unit + '원</span><span>' + St.won(n * unit) + "원</span></div>" +
      (fbn ? '<div class="ln c-mute"><span>문자 대신 (예상 10%) ' + St.won(fbn) + "건 × " + fbu + '원</span><span>' + St.won(fbn * fbu) + "원</span></div>" : "") +
      '<div class="ln tot"><span>예상 비용</span><span class="c-blue">약 ' + St.won(Math.ceil(sum)) + "원</span></div>" +
      '<span class="note">' + (T.payMode === "W" ? "충전금에서 빠짐 · 남은 충전금 " + St.won(T.wallet) + "원" : "월말 청구") + " · 이번 달 남은 한도 " + St.won(Math.max(0, rem)) + "건</span>" +
      (n > rem ? '<span class="alert red">한도를 넘습니다. 본사에 한도를 요청하세요.</span>' : "") +
      (T.payMode === "W" && sum > St.num(T.wallet) ? '<span class="alert red">충전금이 모자랍니다.</span>' : "");
    if (T.ips) {   // ipserver : 문자 잔량 (shop_tb.cnt) 기준, 단문만
      St.$("cost").innerHTML = '<div class="ln"><span>보낼 회원</span><b>' + St.won(n) + "명</b></div>" +
        '<div class="ln tot"><span>문자 (단문) ' + St.won(n) + '건</span><span class="c-blue">잔량에서 ' + St.won(n) + "건 빠짐</span></div>" +
        '<span class="note">문자 잔량 ' + St.won(Math.max(0, T.ipsRemain)) + "건 (예약해 둔 건수 뺀 값)</span>" +
        (n > T.ipsRemain ? '<span class="alert red">문자 잔량이 모자랍니다. 충전해 주세요.</span>' : "") +
        (by > 90 ? '<span class="alert red">단문 (90바이트, 한글 45자) 까지만 보낼 수 있습니다.</span>' : "");
    }
    St.$("b_send").textContent = St.won(n) + "명에게 " + (when === "at" ? "보내기 예약" : "보내기");
    St.$("b_send").disabled = St.$("b_test").disabled = !canSend || (T.ips && by > 90);
  }
  function payload(testHp) {
    var p = cond(), when = document.querySelector('input[name="when"]:checked').value;
    p.tpl = St.$("tpl").value || 0; p.title = St.$("title").value; p.body = St.$("body").value;
    p.btn_nm = St.$("btn_nm").value; p.btn_url = St.$("btn_url").value; p.fb = St.$("fb").checked ? "Y" : "N";
    p.when = when === "at" ? St.$("at").value : ""; if (testHp) { p.test_hp = testHp; p.when = ""; }
    if (St.$("from").value && St.$("l_from").style.display !== "none") p.from = St.$("from").value;
    if (PICK && !testHp) p.pick = PICK.map(function (x) { return x.no; }).join(",");
    return p;
  }
  St.$("b_send").onclick = function () {
    if (!T || !sh.value) { St.toast("매장을 고르세요"); return; }
    if (!St.$("body").value.trim()) { St.toast("내용을 써 주세요"); return; }
    if (!confirm(St.won(PICK ? PICK.length : T["final"]) + "명에게 " + (PICK ? "(고른 회원) " : "") + (kind === "A" ? "알림톡" : kind === "B" ? "브랜드 메시지" : "문자") + "를 보낼까요?\n예상 비용 " + St.$("cost").querySelector(".tot span:last-child").textContent)) return;
    St.$("b_send").disabled = true;
    St.post("/stat/msg/send", payload()).then(function (j) {
      alert((j.moved ? j.moved + "\n" : "") + St.won(j.cnt) + "명 " + (j.moved ? "" : "보내기를 " + j.at.slice(5, 16) + " 에 ") + "접수했습니다.");
      location.href = CTX + "/stat/msg/hist";
    }).catch(St.fail()).then(function () { St.$("b_send").disabled = false; });
  };
  St.$("b_test").onclick = function () {
    if (!sh.value) { St.toast("매장을 고르세요"); return; }
    var hp = prompt("시험으로 받을 휴대폰 번호 (예시 회원 '홍길동' 으로 바꿔 보냄)");
    if (!hp) return;
    St.post("/stat/msg/send", payload(hp)).then(function (j) { St.toast("시험 보내기를 접수했습니다" + (j.moved ? " (" + j.moved + ")" : "")); }).catch(St.fail());
  };
  St.$("b_save").onclick = function () {
    if (kind === "A") { St.toast("알림톡 템플릿은 본사가 [건수 관리] 에서 등록합니다"); return; }
    if (!sh.value) { St.toast("매장을 고르세요"); return; }
    var nm = prompt("문구 이름", St.$("title").value || "");
    if (!nm) return;
    var id = St.$("tpl").value;
    var t = tpls.filter(function (x) { return String(x.id) === id; })[0];
    if (t && !confirm("저장한 문구 [" + t.nm + "] 를 고칠까요? (취소를 누르면 새로 저장)")) id = 0;
    St.post("/stat/msg/tpl", {id: id || 0, shop: t && id ? t.shop : sh.value, kind: kind, nm: nm, body: St.$("body").value, btn: St.$("btn_nm").value, url: St.$("btn_url").value})
      .then(function () { St.toast("저장했습니다"); T = null; count(); }).catch(St.fail());
  };
  St.$("b_tdel").onclick = function () {
    var id = St.$("tpl").value, t = tpls.filter(function (x) { return String(x.id) === id; })[0];
    if (!t || !confirm("저장한 문구 [" + t.nm + "] 를 지울까요?")) return;
    St.post("/stat/msg/tpl", {id: id, shop: t.shop, kind: kind, del: "Y"}).then(function () { St.$("tpl").value = ""; T = null; count(); }).catch(St.fail());
  };
  // [매출현황 → 회원 실적] 에서 고른 회원 (sessionStorage st_pick = {shop, rows:[{no, nm}]}) : 문자로, 그 회원만
  (function () {
    var pk = null;
    try { pk = JSON.parse(sessionStorage.getItem("st_pick") || "null"); sessionStorage.removeItem("st_pick"); } catch (e) { pk = null; }
    if (qs.get("pick") !== "1" || !pk || !pk.rows || !pk.rows.length) return;
    if (pk.shop) { sh.value = pk.shop; T = null; }
    PICK = pk.rows.slice(0, 1000);
    drawPick();
    if (!qs.get("kind")) qs.set("kind", "S");
  })();
  setKind(qs.get("kind") || "B");
})();
</script>
<%@ include file="include/stat_bottom.jspf" %>
