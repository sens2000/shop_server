<%@ page contentType="text/html; charset=UTF-8" pageEncoding="UTF-8" %>
<%@ taglib prefix="c" uri="http://java.sun.com/jsp/jstl/core" %>
<%@ taglib prefix="fn" uri="http://java.sun.com/jsp/jstl/functions" %>
<c:set var="title" value="SQL 로그"/><c:set var="menu" value="sqllog"/>
<%@ include file="include/admin_top.jspf" %>
<style>
  #t_log .tabulator-cell { font-family: Consolas, "D2Coding", monospace; font-size: 12px; }
  .slow { color: #b91c1c; font-weight: 700; }
</style>
<div class="d-flex align-items-center gap-2 mb-2 flex-wrap">
  <h2 class="h5 fw-bold mb-0 me-2">SQL 로그</h2>
  <input id="q" class="form-control form-control-sm" style="width:260px" placeholder="찾을 글자 (표 이름 · 매장번호 …)">
  <select id="db" class="form-select form-select-sm" style="width:140px"><option value="">모든 DB</option></select>
  <select id="ms" class="form-select form-select-sm" style="width:150px">
    <option value="0">전부</option><option value="100">100ms 이상</option><option value="500">500ms 이상</option><option value="1000">1초 이상</option>
  </select>
  <div class="form-check form-switch ms-2"><input class="form-check-input" type="checkbox" id="auto" checked><label class="form-check-label small" for="auto">3초마다 새로 고침</label></div>
  <button class="btn btn-sm btn-outline-secondary" onclick="load()">지금 새로 고침</button>
  <span id="info" class="small text-muted ms-2"></span>
</div>
<div id="off" class="alert alert-warning py-2 d-none">SQL 로그가 꺼져 있습니다 (sens-pos.properties 의 sql.log=N).</div>
<div class="small mb-1">파일 : <code id="file"></code> <span id="ferr" class="text-danger fw-bold"></span></div>
<div id="t_log"></div>
<p class="text-muted small mt-2">
  서버가 실행한 SQL 최근 2000줄 (최신이 위).  같은 줄이 톰캣 <code>logs/sql_YYYYMMDD.log</code> 파일과 톰캣 콘솔 (<code>[SQL]</code>) 에도 남습니다.
  줄을 누르면 SQL 전체를 복사합니다.  콘솔 출력은 <code>sql.log.console=N</code> 으로 끕니다.
</p>
<script>
  var tb, dbs = {}, timer = null;
  function fmtMs(c) { var v = Number(c.getValue()); return v >= 500 ? '<span class="slow">' + v.toLocaleString("ko-KR") + "</span>" : v.toLocaleString("ko-KR"); }
  function load() {
    var p = new URLSearchParams({ q: document.getElementById("q").value, db: document.getElementById("db").value, ms: document.getElementById("ms").value, max: 500 });
    fetch(CTX + "/admin/sqllog.json?" + p).then(function (r) { return r.json(); }).then(function (j) {
      document.getElementById("off").classList.toggle("d-none", j.on === 1);
      document.getElementById("file").textContent = j.file || "";
      document.getElementById("ferr").textContent = j.err || "";
      var sel = document.getElementById("db");
      j.rows.forEach(function (r) {
        if (!dbs[r.db]) { dbs[r.db] = 1; var o = document.createElement("option"); o.value = o.textContent = r.db; sel.appendChild(o); }
      });
      document.getElementById("info").textContent = j.rows.length + "줄" + (j.select === "N" ? " · SELECT 는 안 남김 (sql.log.select=N)" : "") +
        (Number(j.slow) > 0 ? " · " + j.slow + "ms 이상만 남김" : "");
      var cols = [{ title: "시각", field: "t", width: 170 }, { title: "DB", field: "db", width: 90 },
        { title: "ms", field: "ms", hozAlign: "right", width: 70, formatter: fmtMs }, { title: "결과", field: "res", width: 90 },
        { title: "SQL", field: "sql", formatter: function (c) { return esc(c.getValue()); }, widthGrow: 1 }];
      if (tb) tb.replaceData(j.rows);
      else {
        tb = new Tabulator("#t_log", Object.assign({}, TAB_DEF, { data: j.rows, columns: cols, layout: "fitColumns", height: "calc(100vh - 230px)" }));
        tb.on("rowClick", function (e, row) {
          var s = row.getData().sql;
          if (navigator.clipboard) navigator.clipboard.writeText(s);
          document.getElementById("info").textContent = "SQL 을 복사했습니다 (" + s.length + "자)";
        });
      }
    });
  }
  function auto() {
    if (timer) clearInterval(timer);
    timer = document.getElementById("auto").checked ? setInterval(load, 3000) : null;
  }
  ["q"].forEach(function (id) { document.getElementById(id).addEventListener("keydown", function (e) { if (e.key === "Enter") load(); }); });
  ["db", "ms"].forEach(function (id) { document.getElementById(id).addEventListener("change", load); });
  document.getElementById("auto").addEventListener("change", auto);
  load(); auto();
</script>
<%@ include file="include/admin_bottom.jspf" %>
