<%@ page contentType="text/html; charset=UTF-8" pageEncoding="UTF-8" %>
<%@ taglib prefix="c" uri="http://java.sun.com/jsp/jstl/core" %>
<%@ taglib prefix="fn" uri="http://java.sun.com/jsp/jstl/functions" %>
<c:set var="title" value="공지"/><c:set var="menu" value="notices"/>
<%@ include file="include/admin_top.jspf" %>
<div class="d-flex justify-content-between align-items-center mb-3">
  <h2 class="h5 fw-bold m-0">${empty id ? '공지 쓰기' : '공지 고치기'}</h2>
  <a href="${ctx}/admin/notices">← 목록</a>
</div>
<form method="post" action="${ctx}/admin/notice" class="card card-body" style="max-width:860px">
  <input type="hidden" name="csrf" value="${fn:escapeXml(sessionScope.posCsrf)}">
  <input type="hidden" name="id" value="${fn:escapeXml(id)}">
  <label class="form-label small text-muted">제목</label>
  <input class="form-control mb-2" name="title" maxlength="100" required value="${fn:escapeXml(v.title)}">
  <label class="form-label small text-muted">내용</label>
  <textarea class="form-control mb-2" name="body" rows="10">${fn:escapeXml(v.body)}</textarea>
  <div class="row g-2 mb-2">
    <div class="col-4"><label class="form-label small text-muted">대상 매장 (비우면 전체)</label><input class="form-control" name="shop_no" maxlength="6" value="${fn:escapeXml(v.shop_no)}"></div>
    <div class="col-4"><label class="form-label small text-muted">시작일 (비우면 바로)</label><input class="form-control" type="date" name="start_dt" value="${v.start_dt}"></div>
    <div class="col-4"><label class="form-label small text-muted">종료일 (비우면 계속)</label><input class="form-control" type="date" name="end_dt" value="${v.end_dt}"></div>
  </div>
  <div class="form-check"><input class="form-check-input" type="checkbox" id="pp" name="popup_yn" value="Y"${v.popup_yn == 'Y' ? ' checked' : ''}><label class="form-check-label" for="pp">POS 로그인 때 띄움</label></div>
  <c:if test="${not empty id}">
    <div class="form-check"><input class="form-check-input" type="checkbox" id="dd" name="del_yn" value="Y"${v.del_yn == 'Y' ? ' checked' : ''}><label class="form-check-label" for="dd">지움 (매장 POS 에서도 지워짐)</label></div>
  </c:if>
  <div class="mt-3"><button class="btn btn-primary">저장</button></div>
</form>
<%@ include file="include/admin_bottom.jspf" %>
