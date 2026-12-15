<%@ page contentType="text/html; charset=UTF-8" pageEncoding="UTF-8" %>
<%@ taglib prefix="c" uri="http://java.sun.com/jsp/jstl/core" %>
<%@ taglib prefix="fn" uri="http://java.sun.com/jsp/jstl/functions" %>
<c:set var="title" value="프로그램 버전"/><c:set var="menu" value="config"/>
<%@ include file="include/admin_top.jspf" %>
<h2 class="h5 fw-bold mb-2">프로그램 버전</h2>
<p class="text-muted small">매장 POS 버전보다 높게 적으면, POS 로그인 때 '새 버전이 나왔습니다' 안내가 나오고 [업데이트] 로 아래 <b>배포 중 파일</b>을 받아 바꿉니다.
  버전은 글자 순서로 비교하므로 <b>2026.12.05</b> 처럼 같은 모양으로 쓰세요.</p>
<form method="post" action="${ctx}/admin/config" class="card card-body mb-3" style="max-width:640px">
  <input type="hidden" name="csrf" value="${fn:escapeXml(sessionScope.posCsrf)}">
  <label class="form-label small text-muted">최신 POS 버전</label>
  <input class="form-control mb-2" name="app_ver" value="${fn:escapeXml(v.app_ver)}">
  <label class="form-label small text-muted">내려받기 주소 · 안내 문구</label>
  <input class="form-control mb-2" name="app_url" maxlength="100" value="${fn:escapeXml(v.app_url)}">
  <label class="form-label small text-muted">변경 내용 (POS 업데이트 화면에 보임)</label>
  <textarea class="form-control mb-3" name="app_memo" rows="3" maxlength="1000">${fn:escapeXml(v.app_memo)}</textarea>
  <div><button class="btn btn-primary">저장</button> <span class="small text-muted ms-2">버전만 바꿀 때.  새 파일과 함께 바꿀 때는 아래 [배포]</span></div>
</form>

<h5 class="fw-bold" style="font-size:16px">POS 업데이트 파일</h5>
<div class="card card-body mb-3" style="max-width:900px">
  <ol class="small text-muted mb-2 ps-3">
    <li>PB 에서 새 버전으로 빌드 (exe · pbd).  <b>n_server 의 IS_VER</b> 도 새 버전으로 바꿔 두면 좋습니다 (안 바꿔도 업데이트 후 POS 가 받은 버전을 기억).</li>
    <li>아래에서 바뀐 파일을 고르고 [올리기] → '올린 파일 (배포 전)' 에 쌓임.  POS 폴더에 그대로 덮어쓰므로 <b>이름이 POS 폴더의 파일과 같아야</b> 합니다.  (pos.ini 는 올리지 마세요)</li>
    <li>새 버전 · 변경 내용을 넣고 [배포] → POS 가 받기 시작.  전 배포 파일은 [되돌리기] 용으로 하나 남김.</li>
  </ol>
  <div class="d-flex gap-2 align-items-center flex-wrap mb-2">
    <input type="file" id="u_files" multiple class="form-control form-control-sm" style="max-width:420px">
    <button class="btn btn-sm btn-outline-primary" id="u_up">올리기</button>
    <span id="u_msg" class="small"></span>
  </div>
  <div class="small fw-bold mt-2">올린 파일 (배포 전)</div>
  <div id="t_stage" class="small"></div>
  <div class="d-flex gap-2 align-items-center flex-wrap mt-2">
    <input class="form-control form-control-sm" id="p_ver" placeholder="새 버전 (예 2026.12.05)" style="max-width:200px" value="${fn:escapeXml(v.app_ver)}">
    <input class="form-control form-control-sm" id="p_memo" placeholder="변경 내용" style="max-width:420px" value="${fn:escapeXml(v.app_memo)}">
    <button class="btn btn-sm btn-primary" id="p_go">배포</button>
  </div>
  <div class="small fw-bold mt-3">배포 중 파일 (POS 가 받는 것) <span class="fw-normal text-muted">버전 ${fn:escapeXml(v.app_ver)}</span>
    <button class="btn btn-link btn-sm p-0 ms-2 text-danger" id="p_back">되돌리기 (전 배포 파일로)</button></div>
  <div id="t_live" class="small"></div>
  <div class="small text-muted mt-2">보관 폴더 : ${fn:escapeXml(updDir)}  (server.properties 의 pos.update.dir 로 바꿀 수 있음)</div>
</div>
<script>
(function () {
  var CTX = "${ctx}", CSRF = "${fn:escapeXml(sessionScope.posCsrf)}";
  function esc(v) { return String(v == null ? "" : v).replace(/[&<>"]/g, function (c) { return {"&": "&amp;", "<": "&lt;", ">": "&gt;", '"': "&quot;"}[c]; }); }
  function kb(n) { n = +n; return n >= 1048576 ? (n / 1048576).toFixed(1) + " MB" : Math.ceil(n / 1024) + " KB"; }
  function tbl(id, l, del) {
    var el = document.getElementById(id);
    if (!l.length) { el.innerHTML = '<div class="text-muted">없음</div>'; return; }
    el.innerHTML = '<table class="table table-sm mb-0"><thead><tr><th>파일</th><th class="text-end">크기</th><th>올린 시각</th><th>md5</th>' + (del ? "<th></th>" : "") + "</tr></thead><tbody>" +
      l.map(function (f) { return "<tr><td>" + esc(f.name) + '</td><td class="text-end">' + kb(f.size) + "</td><td>" + esc(f.dt) + '</td><td class="text-muted">' + esc(f.md5) + "</td>" +
        (del ? '<td><button class="btn btn-link btn-sm p-0 text-danger" data-del="' + esc(f.name) + '">빼기</button></td>' : "") + "</tr>"; }).join("") + "</tbody></table>";
    if (del) el.querySelectorAll("[data-del]").forEach(function (b) {
      b.onclick = function () { post("/admin/config/stage_del", {name: b.getAttribute("data-del")}).then(load); };
    });
  }
  function post(path, p) {
    var b = new URLSearchParams(); b.append("csrf", CSRF);
    Object.keys(p || {}).forEach(function (k) { b.append(k, p[k]); });
    return fetch(CTX + path, {method: "POST", body: b, credentials: "same-origin"}).then(function (r) { return r.json(); });
  }
  function load() {
    fetch(CTX + "/admin/config/files.json", {credentials: "same-origin"}).then(function (r) { return r.json(); }).then(function (j) {
      tbl("t_stage", j.stage || [], true); tbl("t_live", j.live || [], false);
    });
  }
  document.getElementById("u_up").onclick = function () {
    var fs = Array.prototype.slice.call(document.getElementById("u_files").files), msg = document.getElementById("u_msg"), i = 0, btn = this;
    if (!fs.length) { msg.textContent = "파일을 고르세요"; return; }
    btn.disabled = true;
    (function next() {
      if (i >= fs.length) { msg.textContent = fs.length + "개 올림"; btn.disabled = false; document.getElementById("u_files").value = ""; load(); return; }
      var f = fs[i++];
      msg.textContent = "올리는 중 " + i + "/" + fs.length + " " + f.name;
      fetch(CTX + "/admin/config/upload?csrf=" + encodeURIComponent(CSRF) + "&name=" + encodeURIComponent(f.name),
        {method: "POST", body: f, headers: {"Content-Type": "application/octet-stream"}, credentials: "same-origin"})
        .then(function (r) { return r.json(); })
        .then(function (j) { if (!j.ok) { alert(f.name + " : " + j.err); } next(); })
        .catch(function (e) { alert(f.name + " : " + e); next(); });
    })();
  };
  document.getElementById("p_go").onclick = function () {
    var ver = document.getElementById("p_ver").value.trim();
    if (!ver) { alert("새 버전을 넣으세요"); return; }
    if (!confirm("올린 파일을 버전 " + ver + " 로 배포할까요?\n매장 POS 가 다음 로그인 때 업데이트 안내를 받습니다.")) return;
    post("/admin/config/publish", {app_ver: ver, app_memo: document.getElementById("p_memo").value}).then(function (j) {
      if (!j.ok) { alert(j.err); return; }
      location.reload();
    });
  };
  document.getElementById("p_back").onclick = function () {
    if (!confirm("배포 중 파일을 바로 전 배포 파일로 되돌릴까요?\n버전 칸도 전 버전보다 높게 다시 맞춰야 POS 가 받습니다.")) return;
    post("/admin/config/rollback").then(function (j) { if (!j.ok) alert(j.err); load(); });
  };
  load();
})();
</script>
<h5 class="fw-bold" style="font-size:16px">배포 내역</h5>
<div class="card card-body mb-3 p-0" style="max-width:1100px">
  <div style="max-height:360px;overflow:auto">
  <table class="table table-sm mb-0 bg-white align-middle">
    <thead class="table-light" style="position:sticky;top:0"><tr><th style="width:130px">날짜</th><th style="width:80px">작업</th><th style="width:110px">버전</th><th>변경 내용</th><th>파일</th><th style="width:90px">아이디</th></tr></thead>
    <tbody>
    <c:forEach var="h" items="${hist}">
      <tr><td class="small">${h.dt}</td>
        <td>${h.act == 'PUBLISH' ? '<span class="badge text-bg-primary">배포</span>' : h.act == 'ROLLBACK' ? '<span class="badge text-bg-danger">되돌리기</span>' : '<span class="badge text-bg-secondary">저장</span>'}</td>
        <td class="fw-bold">${fn:escapeXml(h.app_ver)}</td>
        <td class="small" style="white-space:pre-wrap">${fn:escapeXml(h.app_memo)}</td>
        <td class="small text-muted">${fn:escapeXml(h.files)}</td>
        <td class="small">${fn:escapeXml(h.user_id)}</td></tr>
    </c:forEach>
    <c:if test="${empty hist}"><tr><td colspan="6" class="text-muted small p-3">아직 내역이 없습니다.  이제부터 [저장] · [배포] · [되돌리기] 를 하면 여기에 남습니다.</td></tr></c:if>
    </tbody>
  </table>
  </div>
</div>

<h5 class="fw-bold" style="font-size:16px">매장별 POS 버전</h5>
<p class="small mb-2">최신 (${fn:escapeXml(v.app_ver)}) <b class="text-success">${nOk}곳</b> ·
  업데이트 필요 <b class="text-danger">${nLow}곳</b> · 확인 안 됨 <b class="text-muted">${nNone}곳</b>
  <label class="ms-3"><input type="checkbox" class="form-check-input" id="only_low"> 업데이트 필요한 매장만</label></p>
<table class="table table-sm bg-white" style="max-width:900px" id="t_shops">
  <thead><tr><th>매장</th><th>매장명</th><th>버전</th><th>상태</th><th>마지막 확인</th></tr></thead>
  <tbody>
  <c:forEach var="s" items="${shops}">
    <tr data-vst="${s.vst}"><td>${fn:escapeXml(s.shop_no)}</td><td>${fn:escapeXml(s.shop_nm)}${s.status == 'S' ? ' <span class="badge text-bg-secondary">정지</span>' : ''}</td>
      <td class="${s.vst == 'low' ? 'text-danger fw-bold' : ''}">${fn:escapeXml(s.app_ver)}</td>
      <td>${s.vst == 'low' ? '<span class="badge text-bg-danger">업데이트 필요</span>' : s.vst == 'none' ? '<span class="text-muted small">확인 안 됨</span>' : '<span class="text-success small">최신</span>'}</td>
      <td>${fn:replace(s.last_lic_dt, 'T', ' ')}</td></tr>
  </c:forEach>
  </tbody>
</table>
<script>
document.getElementById("only_low").onchange = function () {
  var on = this.checked;
  [].forEach.call(document.querySelectorAll("#t_shops tbody tr"), function (r) { r.style.display = !on || r.getAttribute("data-vst") === "low" ? "" : "none"; });
};
</script>
<%@ include file="include/admin_bottom.jspf" %>
