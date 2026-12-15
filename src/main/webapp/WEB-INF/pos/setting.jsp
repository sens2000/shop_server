<%@ page contentType="text/html; charset=UTF-8" pageEncoding="UTF-8" %>
<%@ taglib prefix="c" uri="http://java.sun.com/jsp/jstl/core" %>
<%@ taglib prefix="fn" uri="http://java.sun.com/jsp/jstl/functions" %>
<c:set var="title" value="환경설정"/><c:set var="menu" value="setting"/>
<%@ include file="include/admin_top.jspf" %>
<h2 class="h5 fw-bold mb-2">환경설정</h2>
<c:if test="${not empty msg}"><div class="alert alert-success py-2" style="max-width:900px">${fn:escapeXml(msg)}</div></c:if>
<c:if test="${not empty err}"><div class="alert alert-danger py-2" style="max-width:900px">${fn:escapeXml(err)}</div></c:if>

<div class="card card-body mb-3" style="max-width:900px">
  <h5 class="fw-bold" style="font-size:16px">AI 기능 사용 매장</h5>
  <p class="text-muted small mb-2">체크한 매장만 AI 매출 브리핑 · 이상 감지 · 문자 문구 만들기 · 아침 브리핑 알림톡을 씁니다.
    여러 매장을 보는 그룹 · 본사 아이디는 체크한 매장만 묶어서 봅니다.  지금 <b>${aiOn}</b>곳 사용.</p>
  <div class="small mb-3 p-2 rounded" style="background:#F6F8FB">
    서버 설정 (server.properties) :
    AI 키 <b class="${st.key ? 'text-success' : 'text-danger'}">${st.key ? '있음' : '없음 (ai.claude.key)'}</b>
    · 모델 ${fn:escapeXml(st.model)} · 아이디당 하루 ${fn:escapeXml(st.limit)}번
    · 알림톡 앱키 <b class="${st.kko ? 'text-success' : 'text-danger'}">${st.kko ? '있음' : '없음'}</b>
    · 아침 브리핑 ${st.briefOn ? '자동 발송' : '<b class="text-danger">꺼짐</b>'} ${fn:escapeXml(st.briefHour)}시~ · 템플릿 ${fn:escapeXml(st.briefTpl)} · ${st.briefSender}
  </div>
  <form method="post" action="${ctx}/admin/setting/ai">
    <input type="hidden" name="csrf" value="${fn:escapeXml(sessionScope.posCsrf)}">
    <div class="d-flex gap-2 mb-2 align-items-center">
      <input id="q" class="form-control form-control-sm" style="width:220px" placeholder="매장번호 · 매장명 찾기">
      <button type="button" class="btn btn-outline-secondary btn-sm" id="b_all">보이는 매장 모두 체크</button>
      <button type="button" class="btn btn-outline-secondary btn-sm" id="b_none">보이는 매장 모두 해제</button>
      <span class="ms-auto small text-muted" id="cnt"></span>
    </div>
    <div style="max-height:60vh;overflow:auto;border:1px solid #E3E8EF;border-radius:8px">
      <table class="table table-sm mb-0 bg-white" id="t_ai">
        <thead class="table-light" style="position:sticky;top:0"><tr><th style="width:60px" class="text-center">AI</th><th>매장번호</th><th>매장명</th><th>상태</th></tr></thead>
        <tbody>
        <c:forEach var="s" items="${shops}">
          <tr data-k="${fn:escapeXml(s.shop_no)} ${fn:escapeXml(s.shop_nm)}">
            <td class="text-center"><input type="checkbox" class="form-check-input" name="ai" value="${fn:escapeXml(s.shop_no)}" ${s.ai_yn == 'Y' ? 'checked' : ''}></td>
            <td>${fn:escapeXml(s.shop_no)}</td><td>${fn:escapeXml(s.shop_nm)}</td>
            <td>${s.status == 'S' ? '<span class="badge text-bg-danger">정지</span>' : s.status == 'L' ? '<span class="badge text-bg-warning">판매 제한</span>' : ''}</td>
          </tr>
        </c:forEach>
        </tbody>
      </table>
    </div>
    <button type="submit" class="btn btn-primary mt-3">저장</button>
  </form>
</div>

<div class="card card-body mb-3" style="max-width:900px">
  <h5 class="fw-bold" style="font-size:16px">재구매 시기 알림 사용 매장</h5>
  <p class="text-muted small mb-2">회원이 평소 다시 사던 때가 된 상품 (다 떨어질 때) 을 매일 계산해 문자로 알립니다.  지금 <b>${rbOn}</b>곳 사용 (자동 발송 <b>${rbAuto}</b>곳).<br>
    <b>목록 확인 후 발송</b> : 통계 [알림톡 · 문자] 에서 <b>재구매 시기</b> 를 누르면 오늘 대상 회원이 나오고, 명단을 보고 골라 보냅니다.<br>
    <b>자동 발송</b> : 매일 ${fn:escapeXml(rbHour)}시쯤 대상 회원에게 자동으로 보냅니다 (매장당 하루 ${fn:escapeXml(rbMax)}명까지).
    문구는 매장 문구 관리의 문자 문구 <b>"재구매 안내"</b>, 없으면 기본 문구 "${fn:escapeXml(rbBody)}".</p>
  <div class="small mb-3 p-2 rounded" style="background:#FFF8E6">
    광고 문자로 보냅니다 : 광고 동의 회원만 · 수신거부 번호 (080) 있어야 함 · 밤 9시 ~ 아침 8시 안 보냄 · 문자 한도 · 잔량 차감.
    알림톡은 광고를 담을 수 없어 쓰지 않습니다.  한 번 알린 상품은 30일 동안 다시 안 알립니다.
  </div>
  <form method="post" action="${ctx}/admin/setting/rebuy">
    <input type="hidden" name="csrf" value="${fn:escapeXml(sessionScope.posCsrf)}">
    <div class="d-flex gap-2 mb-2 align-items-center">
      <input id="q2" class="form-control form-control-sm" style="width:220px" placeholder="매장번호 · 매장명 찾기">
      <button type="button" class="btn btn-outline-secondary btn-sm" id="b_all2">보이는 매장 모두 체크</button>
      <button type="button" class="btn btn-outline-secondary btn-sm" id="b_none2">보이는 매장 모두 해제</button>
      <span class="ms-auto small text-muted" id="cnt2"></span>
    </div>
    <div style="max-height:60vh;overflow:auto;border:1px solid #E3E8EF;border-radius:8px">
      <table class="table table-sm mb-0 bg-white align-middle" id="t_rb">
        <thead class="table-light" style="position:sticky;top:0"><tr><th style="width:60px" class="text-center">사용</th><th>매장번호</th><th>매장명</th>
          <th style="width:170px">방식</th><th class="text-end">오늘 대상</th><th class="text-end">보냄</th><th>상태</th><th></th></tr></thead>
        <tbody>
        <c:forEach var="s" items="${rbShops}">
          <tr data-k="${fn:escapeXml(s.shop_no)} ${fn:escapeXml(s.shop_nm)}">
            <td class="text-center"><input type="checkbox" class="form-check-input" name="rb" value="${fn:escapeXml(s.shop_no)}" ${s.rebuy_yn == 'Y' ? 'checked' : ''}></td>
            <td>${fn:escapeXml(s.shop_no)}</td><td>${fn:escapeXml(s.shop_nm)}</td>
            <td><select class="form-select form-select-sm" name="mode_${fn:escapeXml(s.shop_no)}">
              <option value="C" ${s.rebuy_mode != 'A' ? 'selected' : ''}>목록 확인 후 발송</option>
              <option value="A" ${s.rebuy_mode == 'A' ? 'selected' : ''}>자동 발송</option></select></td>
            <td class="text-end">${s.rebuy_yn == 'Y' ? s.cnt : ''}</td>
            <td class="text-end">${s.rebuy_yn == 'Y' && s.done > 0 ? s.done : ''}</td>
            <td>${s.status == 'S' ? '<span class="badge text-bg-danger">정지</span>' : s.status == 'L' ? '<span class="badge text-bg-warning">판매 제한</span>' : ''}</td>
            <td>${s.rebuy_yn == 'Y' ? '<button type="button" class="btn btn-link btn-sm p-0 b_calc">다시 계산</button>' : ''}</td>
          </tr>
        </c:forEach>
        </tbody>
      </table>
    </div>
    <button type="submit" class="btn btn-primary mt-3">저장</button>
  </form>
  <form method="post" action="${ctx}/admin/setting/rebuy_calc" id="f_calc" style="display:none">
    <input type="hidden" name="csrf" value="${fn:escapeXml(sessionScope.posCsrf)}"><input type="hidden" name="shop" id="calc_shop">
  </form>
</div>
<script>
(function () {
  function box(tbl, qId, allId, noneId, cntId, name) {
    var rows = [].slice.call(document.querySelectorAll(tbl + " tbody tr[data-k]"));
    function cnt() { document.getElementById(cntId).textContent = "체크 " + document.querySelectorAll('input[name="' + name + '"]:checked').length + " / " + rows.length + "곳"; }
    function vis() { return rows.filter(function (r) { return r.style.display !== "none"; }); }
    document.getElementById(qId).addEventListener("input", function () {
      var v = this.value.trim();
      rows.forEach(function (r) { r.style.display = !v || r.getAttribute("data-k").indexOf(v) >= 0 ? "" : "none"; });
    });
    document.getElementById(allId).onclick = function () { vis().forEach(function (r) { r.querySelector('input[name="' + name + '"]').checked = true; }); cnt(); };
    document.getElementById(noneId).onclick = function () { vis().forEach(function (r) { r.querySelector('input[name="' + name + '"]').checked = false; }); cnt(); };
    document.addEventListener("change", function (e) { if (e.target.name === name) cnt(); });
    cnt();
  }
  box("#t_ai", "q", "b_all", "b_none", "cnt", "ai");
  box("#t_rb", "q2", "b_all2", "b_none2", "cnt2", "rb");
  [].forEach.call(document.querySelectorAll(".b_calc"), function (b) {
    b.onclick = function () {
      document.getElementById("calc_shop").value = b.closest("tr").querySelector('input[name="rb"]').value;
      document.getElementById("f_calc").submit();
    };
  });
})();
</script>
<%@ include file="include/admin_bottom.jspf" %>
