<%@ page contentType="text/html; charset=UTF-8" pageEncoding="UTF-8" %>
<%@ taglib prefix="c" uri="http://java.sun.com/jsp/jstl/core" %>
<%@ taglib prefix="fn" uri="http://java.sun.com/jsp/jstl/functions" %>
<c:set var="title" value="프로그램 버전"/><c:set var="menu" value="config"/>
<%@ include file="include/top.jspf" %>
<h2 class="h5 fw-bold mb-2">프로그램 버전</h2>
<p class="text-muted small">매장 POS 버전보다 높게 적으면, POS 로그인 때 '새 버전이 나왔습니다' 안내가 나옵니다. (버전은 글자 순서로 비교 : 2026.11 &lt; 2026.12)</p>
<form method="post" action="${ctx}/admin/config" class="card card-body mb-3" style="max-width:640px">
  <input type="hidden" name="csrf" value="${fn:escapeXml(sessionScope.posCsrf)}">
  <label class="form-label small text-muted">최신 POS 버전</label>
  <input class="form-control mb-2" name="app_ver" value="${fn:escapeXml(v.app_ver)}">
  <label class="form-label small text-muted">내려받기 주소 · 안내 문구</label>
  <input class="form-control mb-3" name="app_url" maxlength="100" value="${fn:escapeXml(v.app_url)}">
  <div><button class="btn btn-primary">저장</button></div>
</form>
<h5 class="fw-bold" style="font-size:16px">매장별 POS 버전</h5>
<table class="table table-sm bg-white" style="max-width:900px">
  <thead><tr><th>매장</th><th>매장명</th><th>버전</th><th>마지막 확인</th></tr></thead>
  <tbody>
  <c:forEach var="s" items="${shops}">
    <tr><td>${fn:escapeXml(s.shop_no)}</td><td>${fn:escapeXml(s.shop_nm)}</td>
      <td class="${s.app_ver != v.app_ver ? 'text-danger' : ''}">${fn:escapeXml(s.app_ver)}</td><td>${fn:replace(s.last_lic_dt, 'T', ' ')}</td></tr>
  </c:forEach>
  </tbody>
</table>
<%@ include file="include/bottom.jspf" %>
