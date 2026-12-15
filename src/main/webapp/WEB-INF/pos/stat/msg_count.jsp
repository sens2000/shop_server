<%@ page contentType="text/html; charset=UTF-8" pageEncoding="UTF-8" %>
<%@ include file="include/stat_top.jspf" %>
<nav class="tabs"><a href="${ctx}/stat/msg">보내기</a><a href="${ctx}/stat/msg/hist">보낸 내역</a><a href="${ctx}/stat/msg/count" class="on">건수 관리</a></nav>
<div class="filters"><label class="fl">달<input type="month" class="in" id="month"></label><button type="button" class="btn pri grow" id="go">조회</button></div>
<div id="out" style="display:flex;flex-direction:column;gap:14px">
  <div class="kpis" id="kpis"></div>
  <section class="panel"><div class="hd"><h2>매장별 건수 · 한도</h2><button type="button" class="btn sm" id="b_xls">엑셀 받기</button></div><div id="shops"></div>
    <span class="note">80% 넘으면 주황, 한도에 닿으면 빨강 → 그 매장은 더 보내지 못합니다 (본사가 [한도 넘어도 보내기] 를 켜면 보냄). 시험 · 자동 알림톡은 한도에서 뺍니다.</span></section>
  <div class="row" id="hqrow" style="display:none">
    <section class="panel"><div class="hd"><h2>한도 · 단가 · 번호 (본사)</h2></div>
      <label class="fl">매장<select class="in" id="c_shop"></select></label>
      <div class="grid3"><label class="fl">알림톡 한도<input class="in" id="at_lim" inputmode="numeric"></label><label class="fl">브랜드 한도<input class="in" id="bm_lim" inputmode="numeric"></label><label class="fl">문자 한도<input class="in" id="sm_lim" inputmode="numeric"></label></div>
      <div class="grid2" style="grid-template-columns:repeat(4,minmax(0,1fr))"><label class="fl">알림톡 단가<input class="in" id="at_price" inputmode="decimal"></label><label class="fl">브랜드 단가<input class="in" id="bm_price" inputmode="decimal"></label>
        <label class="fl">단문 단가<input class="in" id="sms_price" inputmode="decimal"></label><label class="fl">장문 단가<input class="in" id="lms_price" inputmode="decimal"></label></div>
      <div class="grid3"><label class="fl">카카오 발신 프로필 키<span style="display:flex;gap:6px"><input class="in" id="sender_key" style="flex:1;min-width:0"><button type="button" class="btn sm" id="k_get">가져오기</button></span></label><label class="fl">문자 보내는 번호 (기본)<input class="in" id="sender_tel" placeholder="02-0000-0000"></label><label class="fl">무료 수신거부 번호<input class="in" id="optout_tel" placeholder="080-000-0000"></label></div>
      <label class="fl">더 쓸 발신번호 (여러 개면 쉼표로, 보내기 화면에서 골라 씀)<input class="in" id="sender_tels" placeholder="02-1111-2222, 010-1234-5678"></label>
      <span class="note">발신번호는 문자 업체에 미리 등록된 번호만 보낼 수 있습니다 (발신번호 사전등록제).</span>
      <div style="display:flex;gap:16px;flex-wrap:wrap"><label class="chk"><input type="radio" name="pay_mode" value="W"> 충전금에서 빼기</label><label class="chk"><input type="radio" name="pay_mode" value="B"> 월말 유지보수비에 합쳐 청구</label></div>
      <label class="chk"><input type="checkbox" id="warn80_yn"> 한도의 80% 가 되면 알림</label>
      <label class="chk"><input type="checkbox" id="over_yn"> 한도 넘어도 보내기 (넘은 만큼 다음 달 청구)</label>
      <div style="display:flex;gap:8px"><button type="button" class="btn pri" id="c_save" style="flex:1">저장</button><button type="button" class="btn" id="c_charge">충전금 넣기</button></div>
      <span class="note">매장을 [모든 매장 기본값] 으로 저장하면 따로 정하지 않은 매장에 씁니다. 단가는 발송 업체 계약에 맞춰 넣으세요.</span>
    </section>
    <section class="panel"><div class="hd"><h2>알림톡 템플릿 (카카오 승인된 것만 등록)</h2><button type="button" class="btn sm" id="t_new">새 템플릿</button></div>
      <div id="tpls"></div>
      <div id="tform" style="display:none;flex-direction:column;gap:10px">
        <input type="hidden" id="t_id">
        <div class="grid2"><label class="fl">이름<input class="in" id="t_nm"></label><label class="fl">카카오 템플릿 코드<input class="in" id="t_code"></label></div>
        <label class="fl">매장<select class="in" id="t_shop"></select></label>
        <label class="fl">내용 (승인받은 문구 그대로)<textarea class="in" id="t_body" rows="5"></textarea></label>
        <div class="grid2"><label class="fl">버튼 이름<input class="in" id="t_btn"></label><label class="fl">버튼 주소<input class="in" id="t_url" placeholder="https://"></label></div>
        <div style="display:flex;gap:8px"><button type="button" class="btn pri" id="t_save">저장</button><button type="button" class="btn red" id="t_del">지우기</button><button type="button" class="btn" id="t_close">닫기</button></div>
      </div>
    </section>
  </div>
  <div class="row">
    <section class="panel"><div class="hd"><h2>충전 · 사용 기록</h2></div><div id="logs"></div></section>
    <section class="panel"><div class="hd"><h2>월별 보낸 건수</h2></div><div id="g_mon"></div><div id="g_leg"></div></section>
  </div>
  <div class="row">
    <section class="panel"><div class="hd"><h2>수신거부 번호</h2><span class="note" id="oo_cnt"></span></div>
      <div style="display:flex;gap:8px;flex-wrap:wrap;align-items:flex-end"><label class="fl">매장<select class="in" id="o_shop"></select></label><label class="fl">휴대폰<input class="in" id="o_hp" inputmode="tel" placeholder="010-0000-0000"></label>
        <button type="button" class="btn" id="o_add">수신거부 넣기</button><button type="button" class="btn red" id="o_del">풀기</button></div>
      <span class="note">080 수신거부로 들어온 번호를 넣으면 그 매장 광고는 다시 가지 않습니다.</span></section>
    <section class="panel"><div class="hd"><h2>누가 무엇을 하나</h2></div>
      <div id="roles"></div></section>
  </div>
</div>
<div class="dlg" id="dlg_charge"><div><h3>충전금 넣기</h3>
  <label class="fl">매장<select class="in" id="ch_shop"></select></label>
  <label class="fl">금액 (빼려면 −)<input class="in" id="ch_amt" inputmode="numeric" placeholder="50000"></label>
  <label class="fl">메모<input class="in" id="ch_memo" placeholder="계좌 입금 확인"></label>
  <div style="display:flex;gap:8px"><button type="button" class="btn pri" id="ch_ok" style="flex:1">넣기</button><button type="button" class="btn" onclick="St.dlg('dlg_charge', false)">닫기</button></div>
</div></div>
<script>
(function () {
  var data, hq = WHO.kind === "H";
  var mo = new URLSearchParams(location.search).get("month"); if (!mo) { var d = new Date(); mo = d.getFullYear() + "-" + ("0" + (d.getMonth() + 1)).slice(-2); }
  St.$("month").value = mo;
  ["o_shop", "ch_shop"].forEach(function (id) { St.$(id).innerHTML = St.shopOpts(St.f.shop, false); });
  St.$("c_shop").innerHTML = '<option value="*">모든 매장 기본값</option>' + St.shopOpts("", false);
  St.$("t_shop").innerHTML = '<option value="*">모든 매장</option>' + St.shopOpts("", false);
  function meter(u, l) {
    u = St.num(u); l = St.num(l); var p = l ? Math.min(100, u * 100 / l) : (u ? 100 : 0), c = p >= 100 ? "#B91C1C" : p >= 80 ? "#D97706" : "#1E5AA8";
    return '<div class="meter"><span class="bar"><span style="width:' + p.toFixed(0) + "%;background:" + c + '"></span></span><small>' + St.won(u) + " / " + St.won(l) + "</small></div>";
  }
  function load(cs) {
    St.busy(St.$("out"), 1);
    St.get("/stat/msg/count.json", {month: St.$("month").value, shop: cs || ""}).then(function (j) { data = j; draw(); }).catch(St.fail(St.$("shops"))).then(function () { St.busy(St.$("out"), 0); });
  }
  function draw() {
    var j = data, full = 0, low = 0;
    j.shops.forEach(function (s) { if (St.num(s.A) >= St.num(s.limA) || St.num(s.B) >= St.num(s.limB) || St.num(s.S) >= St.num(s.limS)) full++; if (s.payMode === "W" && St.num(s.wallet) < 5000) low++; });
    St.$("kpis").innerHTML =
      St.kpi("보낸 건수 (" + j.month + ")", St.won(j.tot[0] + j.tot[1] + j.tot[2]) + "건", "알림톡 " + St.won(j.tot[0]) + " · 브랜드 " + St.won(j.tot[1]) + " · 문자 " + St.won(j.tot[2]), "c-blue") +
      St.kpi("한도 다 쓴 매장", full + "곳", "", full ? "c-red" : "");
    St.table("shops", [{t: "매장", n: 0}, {t: "알림톡 (이번 달 / 한도)", n: "h"}, {t: "브랜드 메시지", n: "h"}, {t: "문자", n: "h"}, {t: "충전금 남음", n: "h"}],
      j.shops.map(function (s) { return [s.nm || s.no, meter(s.A, s.limA), meter(s.B, s.limB), meter(s.S, s.limS), s.payMode === "B" ? '<span class="c-mute">월말 청구</span>' : '<b class="' + (St.num(s.wallet) < 5000 ? "c-red" : "") + '">' + St.won(s.wallet) + "</b>"]; }),
      {click: hq ? function (r, i) { load(j.shops[i].no); } : null});
    St.$("b_xls").onclick = function () { St.csv("메시지건수_" + j.month, [{t: "매장"}, {t: "알림톡"}, {t: "알림톡 한도"}, {t: "브랜드"}, {t: "브랜드 한도"}, {t: "문자"}, {t: "문자 한도"}, {t: "충전금"}],
      j.shops.map(function (s) { return [s.nm, s.A, s.limA, s.B, s.limB, s.S, s.limS, s.wallet]; })); };
    var KD = {C: "충전", U: "사용", R: "돌려줌", A: "조정"};
    St.table("logs", [{t: "날짜", n: 0}, {t: "매장", n: 0}, {t: "구분", n: 0}, {t: "금액", n: 2}, {t: "남은 충전금", n: 2}, {t: "메모", n: 0}], j.logs.map(function (l) { return [l.dt, l.shop, KD[l.kind] || l.kind, l.amt, l.bal, l.memo]; }), {total: false, empty: "기록이 없습니다"});
    St.bars("g_mon", j.months.map(function (r) { return r[0].slice(2); }), [{v: j.months.map(function (r) { return r[1]; }), name: "알림톡", c: "#EAB308"}, {v: j.months.map(function (r) { return r[2]; }), name: "브랜드", c: "#1E5AA8"},
      {v: j.months.map(function (r) { return r[3]; }), name: "문자", c: "#94A3B8"}], {h: 180});
    St.$("g_leg").innerHTML = St.legend([["#EAB308", "알림톡"], ["#1E5AA8", "브랜드 메시지"], ["#94A3B8", "문자"]]);
    St.$("oo_cnt").textContent = "등록 " + St.won(j.optout) + "개";
    St.table("roles", [{t: "아이디", n: 0}, {t: "할 수 있는 것", n: 0}], [["본사", "모든 매장 한도 · 단가 · 충전, 알림톡 템플릿 등록"], ["그룹", "묶인 매장 건수 보기, 보내기 (권한 있으면)"], ["매장", "내 매장 건수 · 남은 충전금 보기, 보내기 (권한 있으면)"]], {total: false});
    if (hq) {
      St.$("hqrow").style.display = "";
      var c = j.conf || {};
      St.$("c_shop").value = c.shop_no === "*" && j.confShop ? j.confShop : (c.shop_no || "*");
      ["at_lim", "bm_lim", "sm_lim", "at_price", "bm_price", "sms_price", "lms_price", "sender_key", "sender_tel", "sender_tels", "optout_tel"].forEach(function (k) { St.$(k).value = c[k] == null ? "" : c[k]; });
      document.querySelectorAll('input[name="pay_mode"]').forEach(function (r) { r.checked = r.value === (c.pay_mode || "W"); });
      St.$("warn80_yn").checked = c.warn80_yn !== "N"; St.$("over_yn").checked = c.over_yn === "Y";
      St.table("tpls", [{t: "이름", n: 0}, {t: "코드", n: 0}, {t: "매장", n: 0}, {t: "내용", n: 0}], (j.tpls || []).map(function (t) { return [t.nm, t.code || "", t.shop === "*" ? "모든 매장" : t.shop, t.body.replace(/\n/g, " ").slice(0, 30)]; }),
        {total: false, empty: "등록된 템플릿이 없습니다", click: function (r, i) { tform(j.tpls[i]); }});
    }
  }
  function tform(t) {
    t = t || {}; St.$("tform").style.display = "flex";
    St.$("t_id").value = t.id || ""; St.$("t_nm").value = t.nm || ""; St.$("t_code").value = t.code || ""; St.$("t_shop").value = t.shop || "*";
    St.$("t_body").value = t.body || ""; St.$("t_btn").value = t.btn || ""; St.$("t_url").value = t.url || "";
    St.$("t_del").style.display = t.id ? "" : "none";
  }
  St.$("go").onclick = function () { load(); };
  St.$("c_shop").onchange = function () { if (St.$("c_shop").value !== "*") load(St.$("c_shop").value); };
  // 카카오 발신 프로필 키 : ipserver shop_list.kkokey 에서 가져오기 (저장은 [저장] 버튼)
  St.$("k_get").onclick = function () {
    var sh = St.$("c_shop").value;
    if (!sh || sh === "*") { St.toast("매장을 고르세요"); return; }
    St.get("/stat/msg/kkokey.json", {shop: sh}).then(function (j) {
      if (j.ok !== 1) { St.toast(j.err || "가져오지 못했습니다"); return; }
      if (!j.found) { St.toast(j.msg); return; }
      St.$("sender_key").value = j.key;
      St.toast("가져왔습니다. 확인하고 [저장] 을 누르세요");
    }).catch(St.fail());
  };
  St.$("c_save").onclick = function () {
    var p = {shop: St.$("c_shop").value, pay_mode: (document.querySelector('input[name="pay_mode"]:checked') || {}).value || "W",
      warn80_yn: St.$("warn80_yn").checked ? "Y" : "N", over_yn: St.$("over_yn").checked ? "Y" : "N"};
    ["at_lim", "bm_lim", "sm_lim", "at_price", "bm_price", "sms_price", "lms_price", "sender_key", "sender_tel", "sender_tels", "optout_tel"].forEach(function (k) { p[k] = St.$(k).value; });
    St.post("/stat/msg/conf", p).then(function () { St.toast("저장했습니다"); load(p.shop === "*" ? "" : p.shop); }).catch(St.fail());
  };
  St.$("c_charge").onclick = function () { if (St.$("c_shop").value !== "*") St.$("ch_shop").value = St.$("c_shop").value; St.dlg("dlg_charge"); };
  St.$("ch_ok").onclick = function () {
    var a = St.$("ch_amt").value.replace(/[^\d-]/g, "");
    if (!a || a === "-") { St.toast("금액을 넣어 주세요"); return; }
    St.post("/stat/msg/charge", {shop: St.$("ch_shop").value, amt: a, memo: St.$("ch_memo").value}).then(function (r) { St.dlg("dlg_charge", false); St.toast("남은 충전금 " + St.won(r.bal) + "원"); load(); }).catch(St.fail());
  };
  St.$("t_new").onclick = function () { tform(null); };
  St.$("t_close").onclick = function () { St.$("tform").style.display = "none"; };
  St.$("t_save").onclick = function () {
    St.post("/stat/msg/tpl", {id: St.$("t_id").value || 0, shop: St.$("t_shop").value, kind: "A", code: St.$("t_code").value, nm: St.$("t_nm").value, body: St.$("t_body").value, btn: St.$("t_btn").value, url: St.$("t_url").value})
      .then(function () { St.toast("저장했습니다"); St.$("tform").style.display = "none"; load(); }).catch(St.fail());
  };
  St.$("t_del").onclick = function () {
    if (!confirm("이 템플릿을 지울까요?")) return;
    St.post("/stat/msg/tpl", {id: St.$("t_id").value, shop: St.$("t_shop").value, kind: "A", del: "Y"}).then(function () { St.$("tform").style.display = "none"; load(); }).catch(St.fail());
  };
  function oo(del) {
    St.post("/stat/msg/optout", {shop: St.$("o_shop").value, hp: St.$("o_hp").value, del: del ? "Y" : ""}).then(function () { St.toast(del ? "풀었습니다" : "넣었습니다"); St.$("o_hp").value = ""; load(); }).catch(St.fail());
  }
  St.$("o_add").onclick = function () { oo(false); };
  St.$("o_del").onclick = function () { if (confirm("이 번호의 수신거부를 풀까요? (회원이 다시 동의한 경우만)")) oo(true); };
  St.redraw = function () { if (data) draw(); };
  load();
})();
</script>
<%@ include file="include/stat_bottom.jspf" %>
