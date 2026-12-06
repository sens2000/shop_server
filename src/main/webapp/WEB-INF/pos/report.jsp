<%@ page contentType="text/html; charset=UTF-8" pageEncoding="UTF-8" %>
<%@ taglib prefix="c" uri="http://java.sun.com/jsp/jstl/core" %>
<%@ taglib prefix="fn" uri="http://java.sun.com/jsp/jstl/functions" %>
<c:set var="title" value="매출 보고서"/><c:set var="menu" value="report"/>
<%@ include file="include/admin_top.jspf" %>
<h2 class="h5 fw-bold mb-2">매출 보고서</h2>
<ul class="nav nav-pills mb-2">
  <c:forEach var="t" items="${types}">
    <li class="nav-item"><a class="nav-link py-1${t.cd == type ? ' active' : ''}"
      href="${ctx}/admin/report?type=${t.cd}&from=${from}&to=${to}&shop=${fn:escapeXml(shop)}">${t.nm}</a></li>
  </c:forEach>
</ul>
<form class="d-flex gap-2 align-items-center mb-2" method="get" action="${ctx}/admin/report">
  <input type="hidden" name="type" value="${fn:escapeXml(type)}">
  <input class="form-control form-control-sm" style="width:150px" type="date" name="from" value="${from}"> ~
  <input class="form-control form-control-sm" style="width:150px" type="date" name="to" value="${to}">
  <select class="form-select form-select-sm" style="width:220px" name="shop">
    <option value="">전체 매장</option>
    <c:forEach var="s" items="${shops}">
      <option value="${fn:escapeXml(s.shop_no)}"${s.shop_no == shop ? ' selected' : ''}>${fn:escapeXml(s.shop_no)} ${fn:escapeXml(s.shop_nm)}</option>
    </c:forEach>
  </select>
  <button class="btn btn-primary btn-sm">조회</button>
  <button type="button" class="btn btn-outline-success btn-sm" id="xls">엑셀(CSV) 받기</button>
  <span class="text-muted small ms-2" id="cnt"></span>
</form>
<div id="tbl"></div>
<script>
  var P = new URLSearchParams({ type: "${fn:escapeXml(type)}", from: "${from}", to: "${to}", shop: "${fn:escapeXml(shop)}" });
  var tbl = null;
  fetch(CTX + "/admin/report.json?" + P.toString()).then(function (r) { return r.json(); }).then(function (j) {
    var cols = j.cols.map(function (c, i) {
      var col = { title: c.title, field: c.field };
      if (c.num > 0) { col.hozAlign = "right"; col.formatter = fmtWon; col.sorter = "number"; }
      if (c.num === 1) { col.bottomCalc = "sum"; col.bottomCalcFormatter = fmtWon; }
      if (i === 0) { col.bottomCalc = function () { return "합계 (" + j.rows.length + ")"; }; }
      return col;
    });
    document.getElementById("cnt").textContent = j.rows.length + " 줄";
    tbl = new Tabulator("#tbl", Object.assign({}, TAB_DEF, { data: j.rows, columns: cols, height: "calc(100vh - 230px)" }));
  });
  document.getElementById("xls").addEventListener("click", function () {
    if (tbl) tbl.download("csv", "매출_" + P.get("type") + "_" + P.get("from") + "_" + P.get("to") + ".csv", { bom: true });
  });
</script>
<%@ include file="include/admin_bottom.jspf" %>
