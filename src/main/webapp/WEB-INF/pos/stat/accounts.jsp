<%@ page contentType="text/html; charset=UTF-8" pageEncoding="UTF-8" %>
<%@ include file="include/stat_top.jspf" %>
<div class="row r21">
  <section class="panel"><div class="hd"><h2>아이디 목록</h2><button type="button" class="btn dark sm" id="b_new">+ 새 아이디</button></div>
    <div class="chips" id="kf"></div><div id="list"></div></section>
  <section class="panel"><div class="hd"><h2 id="f_title">새 아이디</h2></div>
    <form id="form" style="display:flex;flex-direction:column;gap:12px" onsubmit="return false">
      <fieldset style="border:0;padding:0;margin:0"><legend class="fl" style="margin-bottom:6px">구분</legend>
        <div style="display:flex;gap:16px;flex-wrap:wrap"><label class="chk"><input type="radio" name="kind" value="S" checked> 매장</label><label class="chk"><input type="radio" name="kind" value="G"> 그룹</label><label class="chk"><input type="radio" name="kind" value="H"> 본사</label></div></fieldset>
      <label class="fl">아이디<input class="in" id="a_id" maxlength="20" placeholder="매장은 매장번호, 그룹은 G001 처럼"></label>
      <label class="fl">이름<input class="in" id="a_nm" maxlength="50"></label>
      <label class="fl" id="l_shop">매장<select class="in" id="a_shop"></select></label>
      <fieldset id="l_shops" style="border:1px solid #E2E8F0;border-radius:10px;padding:12px;margin:0;display:none;flex-direction:column;gap:6px">
        <legend class="fl" style="padding:0 4px">묶을 매장</legend><input class="in" id="s_find" type="search" placeholder="매장번호 · 이름 찾기"><div id="s_list" style="max-height:220px;overflow:auto;display:flex;flex-direction:column;gap:4px"></div>
        <label class="fl" style="margin-top:6px">대표 매장 (제품 공유)<select class="in" id="a_rep"><option value="">공유 안 함</option></select></label>
        <div class="note">대표 매장을 정하면 묶인 다른 매장 POS 가 5분마다 대표 매장 제품을 받아 갑니다 (매장 판매가는 그대로). 대표 매장 PC 가 고장 나면 다른 매장으로 바꾸세요.</div></fieldset>
      <label class="fl" id="l_pw">처음 비밀번호 (8자 이상, 영문 · 숫자)<input class="in" id="a_pw" type="text" autocomplete="off"></label>
      <label class="chk"><input type="checkbox" id="a_dl"> 회원 명단 (가림 없이) 받기 · 알림톡 · 문자 보내기 허용</label>
      <label class="chk"><input type="checkbox" id="a_use" checked> 사용</label>
      <div style="display:flex;gap:8px;flex-wrap:wrap"><button type="button" class="btn pri" id="b_save" style="flex:1">저장</button>
        <button type="button" class="btn" id="b_reset" style="display:none">비밀번호 초기화</button><button type="button" class="btn" id="b_unlock" style="display:none">잠금 풀기</button></div>
    </form>
  </section>
</div>
<div class="row r21">
  <section class="panel"><div class="hd"><h2>기록 (로그인 · 명단 받기 · 보내기 · 계정)</h2><span class="note" id="lg_who"></span></div><div id="logs"></div></section>
  <section class="panel"><div class="hd"><h2>구분별로 할 수 있는 것</h2></div><div id="roles"></div>
    <div class="note">비밀번호는 서버에 암호화해서 저장 · 5번 틀리면 10분 잠금 · 처음 로그인하면 비밀번호 바꾸기 · 기록은 6개월 보관.</div></section>
</div>
<script>
(function () {
  var data, isNew = true, kf = "", all = [];
  var KN = {H: '<span class="tag" style="background:#C7D2FE;color:#0F2747">본사</span>', G: '<span class="tag" style="background:#5EEAD4;color:#0F2747">그룹</span>', S: '<span class="tag" style="background:#FCD34D;color:#0F2747">매장</span>'};
  St.chips("kf", [["", "전체"], ["H", "본사"], ["G", "그룹"], ["S", "매장"], ["L", "잠김"]], "", function (v) { kf = v; draw(); });
  function load() { St.get("/stat/accounts.json", {}).then(function (j) { data = j; all = j.allShops; shopsUi(); draw(); }).catch(St.fail(St.$("list"))); }
  function draw() {
    var us = data.users.filter(function (u) { return !kf || (kf === "L" ? St.num(u.locked) === 1 : u.kind === kf); });
    St.table("list", [{t: "아이디", n: 0}, {t: "구분", n: "h"}, {t: "이름", n: 0}, {t: "볼 수 있는 매장", n: 0}, {t: "명단 · 메시지", n: 0}, {t: "마지막 로그인", n: 0}, {t: "상태", n: "h"}],
      us.map(function (u) {
        var sc = u.kind === "H" ? "전체 매장" : u.kind === "S" ? nm(u.shop) : u.shops.map(nm).join(" · ") + " (" + u.shops.length + ")" + (u.rep ? " · 대표 " + nm(u.rep) : "");
        var st = u.use_yn !== "Y" ? '<span class="tag s">멈춤</span>' : St.num(u.locked) === 1 ? '<span class="tag r">잠김</span>' : u.mustchg === "Y" ? '<span class="tag y">비밀번호 바꿀 차례</span>' : '<span class="tag g">사용</span>';
        return [u.id, KN[u.kind], u.nm, sc.length > 40 ? sc.slice(0, 40) + "…" : sc, u.dl === "Y" ? "예" : "아니오", u.last || "-", st];
      }), {total: false, click: function (r, i) { edit(us[i]); }});
  }
  function nm(no) { var s = all.filter(function (x) { return x.no === no; })[0]; return s ? s.nm : no; }
  function shopsUi() {
    St.$("a_shop").innerHTML = '<option value="">— 매장을 고르세요 —</option>' + all.map(function (s) { return '<option value="' + St.esc(s.no) + '">' + St.esc(s.no + " " + s.nm) + "</option>"; }).join("");
    St.$("s_list").innerHTML = all.map(function (s) { return '<label class="chk" data-t="' + St.esc((s.no + " " + s.nm).toLowerCase()) + '"><input type="checkbox" value="' + St.esc(s.no) + '"> ' + St.esc(s.no + " " + s.nm) + "</label>"; }).join("");
  }
  St.$("s_find").oninput = function () { var q = this.value.toLowerCase(); St.$("s_list").querySelectorAll("label").forEach(function (l) { l.style.display = l.getAttribute("data-t").indexOf(q) >= 0 ? "" : "none"; }); };
  function kind() { return document.querySelector('input[name="kind"]:checked').value; }
  function kindUi() {
    var k = kind();
    St.$("l_shop").style.display = k === "S" ? "" : "none";
    St.$("l_shops").style.display = k === "G" ? "flex" : "none";
  }
  document.querySelectorAll('input[name="kind"]').forEach(function (r) { r.onchange = kindUi; });
  St.$("a_shop").onchange = function () { if (isNew && kind() === "S") { St.$("a_id").value = this.value; St.$("a_nm").value = nm(this.value); } };
  function edit(u) {
    isNew = !u;
    St.$("f_title").textContent = u ? "고치기 : " + u.id : "새 아이디";
    document.querySelectorAll('input[name="kind"]').forEach(function (r) { r.checked = r.value === (u ? u.kind : "S"); });
    St.$("a_id").value = u ? u.id : ""; St.$("a_id").readOnly = !!u;
    St.$("a_nm").value = u ? u.nm : ""; St.$("a_pw").value = "";
    // 매장 아이디일 때만 그 매장, 그 밖 (새 아이디 · 그룹 · 본사) 은 비워서 꼭 고르게
    St.$("a_shop").value = (u && u.kind === "S" && u.shop) ? u.shop : "";
    St.$("s_list").querySelectorAll("input").forEach(function (c) { c.checked = !!u && u.shops.indexOf(c.value) >= 0; });
    repOpts(u ? (u.rep || "") : "");
    St.$("a_dl").checked = !!u && u.dl === "Y"; St.$("a_use").checked = !u || u.use_yn === "Y";
    St.$("l_pw").style.display = u ? "none" : "";
    St.$("b_reset").style.display = u ? "" : "none"; St.$("b_unlock").style.display = u && St.num(u.locked) === 1 ? "" : "none";
    kindUi();
    logs(u ? u.id : "");
    if (St.mobile()) St.$("form").scrollIntoView({behavior: "smooth"});
  }
  // 대표 매장 고르기 : 묶을 매장으로 체크한 매장만
  function repOpts(cur) {
    var sel = St.$("a_rep"), keep = cur === undefined ? sel.value : cur, h = '<option value="">공유 안 함</option>';
    St.$("s_list").querySelectorAll("input:checked").forEach(function (c) { h += '<option value="' + St.esc(c.value) + '">' + St.esc(c.value + " " + nm(c.value)) + "</option>"; });
    sel.innerHTML = h; sel.value = keep; if (sel.value !== keep) sel.value = "";
  }
  St.$("s_list").addEventListener("change", function () { repOpts(); });
  St.$("b_new").onclick = function () { edit(null); };
  St.$("b_save").onclick = function () {
    var sh = []; St.$("s_list").querySelectorAll("input:checked").forEach(function (c) { sh.push(c.value); });
    if (kind() === "S" && !St.$("a_shop").value) { St.toast("매장을 고르세요"); St.$("a_shop").focus(); return; }
    if (kind() === "G" && !sh.length) { St.toast("묶을 매장을 하나 이상 고르세요"); return; }
    St.post("/stat/accounts/save", {isnew: isNew ? "Y" : "N", id: St.$("a_id").value, kind: kind(), nm: St.$("a_nm").value, shop: St.$("a_shop").value, shops: sh.join(","),
      pw: St.$("a_pw").value, dl: St.$("a_dl").checked ? "Y" : "N", use: St.$("a_use").checked ? "Y" : "N", rep: St.$("a_rep").value})
      .then(function () { St.toast("저장했습니다" + (isNew ? ". 처음 로그인하면 비밀번호를 바꾸게 됩니다." : "")); load(); }).catch(St.fail());
  };
  St.$("b_reset").onclick = function () {
    var id = St.$("a_id").value;
    if (!confirm(id + " 의 비밀번호를 초기화할까요?")) return;
    St.post("/stat/accounts/reset", {id: id}).then(function (r) { alert("임시 비밀번호 : " + r.tmp + "\n\n이 창을 닫으면 다시 볼 수 없습니다. 매장에 알려 주세요. 로그인하면 바로 바꾸게 됩니다."); load(); }).catch(St.fail());
  };
  St.$("b_unlock").onclick = function () { St.post("/stat/accounts/unlock", {id: St.$("a_id").value}).then(function () { St.toast("잠금을 풀었습니다"); load(); }).catch(St.fail()); };
  function logs(id) {
    St.$("lg_who").textContent = id ? id + " 만" : "모든 아이디";
    var AN = {LOGIN: "로그인", FAIL: "비밀번호 틀림", LOCK: "잠김", PW: "비밀번호 바꿈", DL: "명단 받기", MSG: "메시지", ACCT: "계정"};
    St.get("/stat/accounts/log.json", {id: id}).then(function (j) {
      St.table("logs", [{t: "시각", n: 0}, {t: "아이디", n: 0}, {t: "한 일", n: 0}, {t: "내용", n: 0}, {t: "IP", n: 0}], j.rows.map(function (r) { return [r.dt, r.id, AN[r.act] || r.act, r.memo, r.ip]; }), {total: false, empty: "기록이 없습니다"});
    }).catch(St.fail(St.$("logs")));
  }
  St.table("roles", [{t: "구분", n: 0}, {t: "볼 수 있는 자료", n: 0}, {t: "계정", n: 0}], [["본사", "모든 매장 · 모든 그룹", "아이디 만들기 · 잠금 풀기 · 한도"], ["그룹", "묶인 매장 (합계 · 매장별)", "내 비밀번호만"], ["매장", "내 매장만", "내 비밀번호만"]], {total: false});
  shopsUi(); edit(null); load();
})();
</script>
<%@ include file="include/stat_bottom.jspf" %>
