<%@ page contentType="text/html; charset=UTF-8" pageEncoding="UTF-8" %>
<%@ taglib prefix="c" uri="http://java.sun.com/jsp/jstl/core" %>
<%@ taglib prefix="fn" uri="http://java.sun.com/jsp/jstl/functions" %>
<c:set var="title" value="매장 자료"/><c:set var="menu" value="data"/>
<%@ include file="include/admin_top.jspf" %>
<h2 class="h5 fw-bold mb-2">매장 자료 (받은 현황)</h2>
<p class="text-muted small">매장 전송 프로그램이 보낸 자료입니다. 매출 · 상품은 1분, 그 밖의 자료는 10분마다 바뀐 것만 올라옵니다. 숫자 = 받은 건수 (지워진 건 제외), 아래 = 마지막으로 받은 때.</p>
<div id="tbl"></div>
<script>
  function fmtCnt(cell) {
    var v = cell.getValue();
    if (!v) return '<span class="text-muted">-</span>';
    var p = String(v).split("|");
    return Number(p[0]).toLocaleString("ko-KR") + '<br><small>' + ago(p[1]) + '</small>';
  }
  fetch(CTX + "/admin/data.json").then(function (r) { return r.json(); }).then(function (j) {
    var cols = [{ title: "매장", field: "shop_no", frozen: true }, { title: "매장명", field: "shop_nm", frozen: true }];
    j.cols.forEach(function (c) { cols.push({ title: c.title, field: c.field, hozAlign: "right", formatter: fmtCnt, variableHeight: true }); });
    new Tabulator("#tbl", Object.assign({}, TAB_DEF, { data: j.rows, columns: cols, height: "calc(100vh - 200px)" }));
  });
</script>
<%@ include file="include/admin_bottom.jspf" %>
