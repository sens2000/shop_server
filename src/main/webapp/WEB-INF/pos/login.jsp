<%@ page contentType="text/html; charset=UTF-8" pageEncoding="UTF-8" %>
<%@ taglib prefix="c" uri="http://java.sun.com/jsp/jstl/core" %>
<%@ taglib prefix="fn" uri="http://java.sun.com/jsp/jstl/functions" %>
<!DOCTYPE html>
<html lang="ko">
<head>
<meta charset="utf-8">
<meta name="viewport" content="width=device-width,initial-scale=1">
<title>로그인 - SHOP2026 본사</title>
<link rel="stylesheet" href="https://cdn.jsdelivr.net/npm/bootstrap@5.3.3/dist/css/bootstrap.min.css">
</head>
<body class="bg-light">
<div class="container" style="max-width:360px;margin-top:12vh">
  <form method="post" action="${pageContext.request.contextPath}/admin/login" class="card card-body shadow-sm">
    <h1 class="h5 fw-bold mb-3">SHOP2026 본사</h1>
    <c:if test="${not empty err}"><div class="alert alert-danger py-2">${fn:escapeXml(err)}</div></c:if>
    <label class="form-label small text-muted">아이디</label>
    <input class="form-control mb-2" name="id" value="${fn:escapeXml(id)}" autofocus>
    <label class="form-label small text-muted">비밀번호</label>
    <input class="form-control mb-3" name="pw" type="password">
    <button class="btn btn-primary w-100">로그인</button>
  </form>
</div>
</body>
</html>
