<%@ page contentType="text/html; charset=UTF-8" pageEncoding="UTF-8" %>
<%@ taglib prefix="c" uri="http://java.sun.com/jsp/jstl/core" %>
<%@ taglib prefix="fn" uri="http://java.sun.com/jsp/jstl/functions" %>
<c:set var="title" value="의류 보고서"/><c:set var="menu" value="apparel"/>
<%@ include file="include/admin_top.jspf" %>
<h2 class="h5 fw-bold mb-2">의류 보고서</h2>
<c:if test="${not ready}">
  <div class="alert alert-warning py-2">본사 DB 에 의류 표가 없습니다. <b>sql/add_apparel.sql</b> 을 한 번 실행하세요 (실행 뒤 POS 가 보내는 자료부터 쌓임).</div>
</c:if>
<ul class="nav nav-pills mb-2">
  <li class="nav-item"><a class="nav-link py-1${view == 'style' ? ' active' : ''}" href="${ctx}/admin/apparel?view=style&from=${from}&to=${to}&shop=${fn:escapeXml(shop)}">품번별</a></li>
  <li class="nav-item"><a class="nav-link py-1${view == 'matrix' ? ' active' : ''}" href="${ctx}/admin/apparel?view=matrix&from=${from}&to=${to}&shop=${fn:escapeXml(shop)}&style=${fn:escapeXml(style)}">컬러 × 사이즈</a></li>
  <li class="nav-item"><a class="nav-link py-1${view == 'staff' ? ' active' : ''}" href="${ctx}/admin/apparel?view=staff&from=${from}&to=${to}&shop=${fn:escapeXml(shop)}">판매사원 · 리베이트</a></li>
</ul>
<form class="d-flex flex-wrap gap-2 align-items-center mb-2" method="get" action="${ctx}/admin/apparel">
  <input type="hidden" name="view" value="${fn:escapeXml(view)}">
  <input class="form-control form-control-sm" style="width:150px" type="date" name="from" value="${from}"> ~
  <input class="form-control form-control-sm" style="width:150px" type="date" name="to" value="${to}">
  <select class="form-select form-select-sm" style="width:220px" name="shop">
    <option value="">전체 매장</option>
    <c:forEach var="s" items="${shops}">
      <option value="${fn:escapeXml(s.shop_no)}"${s.shop_no == shop ? ' selected' : ''}>${fn:escapeXml(s.shop_no)} ${fn:escapeXml(s.shop_nm)}</option>
    </c:forEach>
  </select>
  <c:if test="${view == 'matrix'}">
    <input class="form-control form-control-sm" style="width:160px" name="style" value="${fn:escapeXml(style)}" placeholder="품번">
    <select class="form-select form-select-sm" style="width:150px" id="mxv">
      <option value="s">기간 판매</option><option value="k">지금 재고</option><option value="r">판매율 %</option>
    </select>
  </c:if>
  <c:if test="${view == 'style'}">
    <input class="form-control form-control-sm" style="width:180px" id="q" placeholder="품번 · 품번명 · 시즌 찾기">
  </c:if>
  <button class="btn btn-primary btn-sm">조회</button>
  <button type="button" class="btn btn-outline-success btn-sm" id="xls">엑셀(CSV) 받기</button>
  <span class="text-muted small ms-2" id="cnt"></span>
</form>
<div id="head" class="fw-bold mb-1"></div>
<div id="tbl"></div>
<div id="tbl2" class="mt-3"></div>
<script>
  var VIEW = "${fn:escapeXml(view)}";
  var P = new URLSearchParams({ from: "${from}", to: "${to}", shop: "${fn:escapeXml(shop)}", style: "${fn:escapeXml(style)}" });
  var tbl = null, tbl2 = null;
  function get(u) { return fetch(CTX + u + "?" + P.toString()).then(function (r) { return r.json(); }); }
  function num(t, f, extra) { return Object.assign({ title: t, field: f, hozAlign: "right", formatter: fmtWon, sorter: "number", bottomCalc: "sum", bottomCalcFormatter: fmtWon }, extra || {}); }
  function pct(t, f) { return { title: t, field: f, hozAlign: "right", sorter: "number", formatter: function (c) { var v = c.getValue(); return v ? v + "%" : ""; } }; }

  if (VIEW === "style") {
    get("/admin/apparel/style.json").then(function (j) {
      document.getElementById("cnt").textContent = j.rows.length + " 품번  ·  줄을 누르면 컬러 × 사이즈";
      tbl = new Tabulator("#tbl", Object.assign({}, TAB_DEF, { data: j.rows, height: "calc(100vh - 230px)", columns: [
        { title: "품번", field: "style_cd", bottomCalc: function () { return "합계 (" + j.rows.length + ")"; } },
        { title: "품번명", field: "style_nm" }, { title: "시즌", field: "season", hozAlign: "center" },
        { title: "복종", field: "cat_nm" }, { title: "브랜드", field: "brand_cd" },
        { title: "판매가", field: "price", hozAlign: "right", formatter: fmtWon },
        { title: "매장", field: "shops", hozAlign: "right" },
        num("판매 수량", "qty"), num("매출", "amt"), num("지금 재고", "stock"), pct("판매율", "rate")
      ] }));
      tbl.on("rowClick", function (e, row) {
        P.set("style", row.getData().style_cd);
        location.href = CTX + "/admin/apparel?view=matrix&" + P.toString();
      });
      var q = document.getElementById("q");
      q.addEventListener("input", function () {
        var v = q.value.trim().toUpperCase();
        if (!v) { tbl.clearFilter(); return; }
        tbl.setFilter(function (d) { return (d.style_cd + " " + d.style_nm + " " + d.season + " " + d.cat_nm).toUpperCase().indexOf(v) >= 0; });
      });
    });
  }

  if (VIEW === "matrix") {
    if (!P.get("style")) {
      document.getElementById("head").textContent = "품번을 넣고 [조회] 하세요 (품번별 화면에서 줄을 눌러도 됩니다).";
    } else get("/admin/apparel/matrix.json").then(function (j) {
      var inf = j.info || {};
      document.getElementById("head").textContent = P.get("style") + "  " + (inf.style_nm || "") + "  " + (inf.season || "") +
        (inf.price ? "  " + Number(inf.price).toLocaleString("ko-KR") + "원" : "") + (P.get("shop") ? "" : "   (전체 매장 합계)");
      var draw = function (v) {
        var cols = [{ title: "컬러 \\ 사이즈", field: "color", frozen: true, bottomCalc: function () { return "합계"; } }];
        j.sizes.forEach(function (z, i) { cols.push(v === "r" ? pct(z || "-", "r" + i) : num(z || "-", v + i)); });
        cols.push(v === "r" ? pct("합계", "r_tot") : num("합계", v + "_tot", { cssClass: "fw-bold" }));
        if (tbl) tbl.destroy();
        tbl = new Tabulator("#tbl", Object.assign({}, TAB_DEF, { data: j.rows, columns: cols, layout: "fitData" }));
      };
      var sel = document.getElementById("mxv");
      sel.addEventListener("change", function () { draw(sel.value); });
      draw("s");
      document.getElementById("cnt").textContent = j.rows.length + " 컬러 × " + j.sizes.length + " 사이즈";
      tbl2 = new Tabulator("#tbl2", Object.assign({}, TAB_DEF, { data: j.shops, layout: "fitData", columns: [
        { title: "매장", field: "shop_no", bottomCalc: function () { return "매장별 합계"; } }, { title: "매장명", field: "shop_nm" },
        num("기간 판매", "sold"), num("지금 재고", "stock"),
        { title: "판매율", field: "sold", hozAlign: "right", formatter: function (c) { var d = c.getData(); return d.sold > 0 ? Math.round(d.sold * 100 / (d.sold + d.stock)) + "%" : ""; } }
      ] }));
    });
  }

  if (VIEW === "staff") {
    get("/admin/apparel/staff.json").then(function (j) {
      document.getElementById("cnt").textContent = j.rows.length + " 줄  ·  리베이트 규칙이 있는 매장 " + j.rule_shops + "곳 (매장 POS 의 규칙으로 계산)";
      tbl = new Tabulator("#tbl", Object.assign({}, TAB_DEF, { data: j.rows, height: "calc(100vh - 230px)", groupBy: P.get("shop") ? false : "shop_nm", columns: [
        { title: "매장", field: "shop_no", bottomCalc: function () { return "합계"; } }, { title: "매장명", field: "shop_nm" },
        { title: "판매사원", field: "staff_id" },
        num("영수증", "cnt"), num("수량", "qty"), num("매출", "amt"), num("리베이트", "rebate", { cssClass: "fw-bold text-primary" })
      ] }));
    });
  }

  document.getElementById("xls").addEventListener("click", function () {
    if (tbl) tbl.download("csv", "의류_" + VIEW + "_" + P.get("from") + "_" + P.get("to") + ".csv", { bom: true });
  });
</script>
<%@ include file="include/admin_bottom.jspf" %>
