<%@ page contentType="text/html; charset=UTF-8" pageEncoding="UTF-8" %>
<%@ taglib prefix="c" uri="http://java.sun.com/jsp/jstl/core" %>
<%@ taglib prefix="fn" uri="http://java.sun.com/jsp/jstl/functions" %>
<c:set var="title" value="공지사항"/><c:set var="menu" value="notices"/>
<%@ include file="include/admin_top.jspf" %>
<div class="d-flex justify-content-between align-items-center mb-2">
  <h2 class="h5 fw-bold m-0">공지사항</h2>
  <a class="btn btn-primary btn-sm" href="${ctx}/admin/notice">+ 공지 쓰기</a>
</div>
<p class="text-muted small">매장 전송 프로그램이 30분마다 받아 가고, POS 로그인 때 '띄움' 공지를 보여 줍니다. 줄을 누르면 고치기.</p>
<div id="tbl"></div>
<script>
  var t = new Tabulator("#tbl", Object.assign({}, TAB_DEF, {
    ajaxURL: CTX + "/admin/notices.json", height: "calc(100vh - 200px)",
    columns: [
      { title: "번호", field: "notice_id", width: 70, hozAlign: "right" },
      { title: "제목", field: "title", minWidth: 280 },
      { title: "대상", field: "shop_no", formatter: function (c) { return c.getValue() ? esc(c.getValue()) : "전체 매장"; } },
      { title: "기간", field: "start_dt", formatter: function (c) { var r = c.getRow().getData(); return esc(r.start_dt || "") + " ~ " + esc(r.end_dt || ""); } },
      { title: "로그인 때", field: "popup_yn", hozAlign: "center", formatter: function (c) { return c.getValue() === "Y" ? "띄움" : ""; } },
      { title: "등록", field: "reg_dt" },
      { title: "상태", field: "del_yn", hozAlign: "center", formatter: function (c) { return c.getValue() === "Y" ? '<span class="badge text-bg-danger">지움</span>' : '<span class="badge text-bg-success">게시</span>'; } }
    ]
  }));
  t.on("rowClick", function (e, row) { location.href = CTX + "/admin/notice?id=" + row.getData().notice_id; });
</script>
<%@ include file="include/admin_bottom.jspf" %>
