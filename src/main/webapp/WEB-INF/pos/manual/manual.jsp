<%@ page contentType="text/html; charset=UTF-8" pageEncoding="UTF-8" %>
<%-- 사용설명서 : 그림의 누르는 곳을 누르면 다음 그림  2026-12-14
     내용 = /resources/manual/${name}/manual.json,  그림 = /resources/manual/${name}/img/
     ?edit=1 : 누르는 곳 잡기 --%>
<!DOCTYPE html>
<html lang="ko">
<head>
<meta charset="UTF-8">
<meta name="viewport" content="width=device-width, initial-scale=1">
<title>사용설명서</title>
<style>
  * { box-sizing: border-box; }
  body { margin: 0; font-family: "Malgun Gothic", "맑은 고딕", sans-serif; background: #f3f5f8; color: #222; }
  header { background: #1f3b63; color: #fff; padding: 10px 18px; display: flex; align-items: center; gap: 10px; }
  header h1 { font-size: 17px; margin: 0; flex: 1; }
  header button { background: #2f5a92; color: #fff; border: 0; border-radius: 6px; padding: 6px 12px; cursor: pointer; font-size: 13px; }
  .wrap { display: flex; gap: 14px; padding: 14px; align-items: flex-start; }
  nav { width: 210px; flex: none; background: #fff; border-radius: 8px; padding: 8px; position: sticky; top: 10px; }
  nav a { display: block; padding: 7px 9px; border-radius: 6px; color: #333; text-decoration: none; font-size: 13px; }
  nav a.on { background: #e4edf9; color: #1f3b63; font-weight: bold; }
  nav .grp { font-size: 12px; color: #888; margin: 10px 6px 4px; }
  main { flex: 1; min-width: 0; }
  .card { background: #fff; border-radius: 8px; padding: 14px; }
  .title { display: flex; align-items: center; gap: 10px; margin-bottom: 8px; }
  .title h2 { font-size: 18px; margin: 0; flex: 1; }
  .title .no { color: #888; font-size: 13px; }
  .desc { background: #f7f9fc; border-left: 4px solid #2f6fd0; padding: 10px 12px; margin-bottom: 12px; font-size: 14px; line-height: 1.6; }
  /* 그림 + 누르는 곳 : 위치는 그림 크기에 대한 % → 창 크기가 바뀌어도 맞음 */
  .shot { position: relative; display: inline-block; max-width: 100%; border: 1px solid #ccd; border-radius: 4px; overflow: hidden; user-select: none; }
  .shot img { display: block; max-width: 100%; max-height: calc(100vh - 230px); width: auto; height: auto; -webkit-user-drag: none; }   /* 세로로 긴 휴대폰 사진도 한 화면에 */
  .shot .noimg { width: 1024px; max-width: 100%; aspect-ratio: 4 / 3; background: repeating-linear-gradient(45deg, #eef1f5, #eef1f5 12px, #e5e9ef 12px, #e5e9ef 24px);
    display: flex; align-items: center; justify-content: center; color: #889; font-size: 14px; }
  .spot { position: absolute; border: 3px solid #ff5a36; border-radius: 6px; cursor: pointer; background: rgba(255, 90, 54, .12); animation: blink 1.2s infinite; }
  .spot:hover { background: rgba(255, 90, 54, .3); }
  .spot .tip { position: absolute; left: 0; top: 100%; margin-top: 6px; background: #ff5a36; color: #fff; font-size: 13px; padding: 4px 8px; border-radius: 4px; white-space: nowrap; }
  .spot .tip.up { top: auto; bottom: 100%; margin: 0 0 6px; }
  @keyframes blink { 50% { box-shadow: 0 0 0 6px rgba(255, 90, 54, .25); } }
  .hide-spots .spot { animation: none; border-color: transparent; background: transparent; }
  .hide-spots .spot .tip { display: none; }
  .foot { display: flex; gap: 8px; margin-top: 12px; }
  .foot button { padding: 8px 14px; border: 1px solid #ccd; background: #fff; border-radius: 6px; cursor: pointer; font-size: 14px; }
  .foot button.pri { background: #2f6fd0; border-color: #2f6fd0; color: #fff; }
  .err { padding: 30px; color: #c33; }
  /* 누르는 곳 잡기 (?edit=1) */
  .drag { position: absolute; border: 2px dashed #0a8; background: rgba(0, 170, 136, .15); pointer-events: none; }
  #edit { display: none; margin-top: 12px; background: #fffbe6; border: 1px solid #f0d870; border-radius: 6px; padding: 10px; font-size: 13px; line-height: 1.7; }
  #edit textarea { width: 100%; height: 160px; font-family: Consolas, monospace; font-size: 12px; }
  #edit button { padding: 4px 10px; margin-right: 4px; cursor: pointer; }
  .edit .spot { animation: none; }
  .edit .spot .x { position: absolute; right: -10px; top: -10px; width: 20px; height: 20px; border-radius: 50%; background: #c33; color: #fff; font-size: 12px; line-height: 20px; text-align: center; }
  @media print { header, nav, .foot, #edit { display: none; } .wrap { padding: 0; } .spot { animation: none; } }
  @media (max-width: 800px) { nav { display: none; } }
</style>
</head>
<body class="${edit ? 'edit' : ''}">
<header>
  <h1 id="h1">사용설명서</h1>
  <button type="button" id="b_spot">누르는 곳 숨기기</button>
  <button type="button" id="b_home">처음으로</button>
</header>
<div class="wrap">
  <nav id="toc"></nav>
  <main>
    <div class="card" id="card">
      <div class="title"><h2 id="t"></h2><span class="no" id="no"></span></div>
      <div class="desc" id="d"></div>
      <div class="shot" id="shot"></div>
      <div class="foot">
        <button type="button" id="b_prev">◀ 이전</button>
        <button type="button" class="pri" id="b_next">다음 ▶</button>
      </div>
      <div id="edit">
        <b>누르는 곳 잡기</b> — 그림 위를 마우스로 끌어 네모를 그리면 "어디로 갈지 · 안내 글" 을 묻고 바로 붙습니다.
        네모 오른쪽 위 ✕ 로 지웁니다. 다 했으면 [JSON 만들기] → 아래 글을 전부 복사해
        <code>resources/manual/${name}/manual.json</code> 에 붙여 넣고 저장하세요.<br>
        <button type="button" id="e_json">JSON 만들기</button><button type="button" id="e_copy">복사</button>
        <textarea id="e_out" spellcheck="false"></textarea>
      </div>
    </div>
  </main>
</div>

<script>
(function () {
  var BASE = "${pageContext.request.contextPath}/resources/manual/${name}/";
  var EDIT = ${edit ? "true" : "false"};
  var DOC = null, STEPS = [], cur = 0, HIST = [];
  function $(id) { return document.getElementById(id); }
  function idx(id) { for (var i = 0; i < STEPS.length; i++) if (STEPS[i].id === id) return i; return -1; }
  function esc(s) { return String(s == null ? "" : s).replace(/[&<>"]/g, function (c) { return {"&": "&amp;", "<": "&lt;", ">": "&gt;", '"': "&quot;"}[c]; }); }

  function toc() {
    var h = "", g = null;
    STEPS.forEach(function (s, i) {
      if (s.grp !== g) { g = s.grp; h += '<div class="grp">' + esc(g || "") + "</div>"; }
      h += '<a href="#' + esc(s.id) + '" data-i="' + i + '">' + (i + 1) + ". " + esc(s.title) + "</a>";
    });
    $("toc").innerHTML = h;
  }

  function show(i) {
    if (i < 0 || i >= STEPS.length) i = 0;
    cur = i;
    var s = STEPS[i];
    $("t").textContent = s.title;
    $("no").textContent = (i + 1) + " / " + STEPS.length;
    $("d").innerHTML = s.desc || "";   // 설명은 HTML 가능 (manual.json 은 우리가 쓰는 파일)
    var shot = $("shot");
    shot.innerHTML = '<img src="' + BASE + "img/" + encodeURIComponent(s.img) + '" alt="' + esc(s.title) + '">';   // 한글 파일 이름도 되게
    shot.querySelector("img").onerror = function () { this.outerHTML = '<div class="noimg">img/' + esc(s.img) + " (그림을 넣으세요)</div>"; };
    (s.spots || []).forEach(function (p, k) {
      var d = document.createElement("div");
      d.className = "spot";
      d.style.left = p.x + "%"; d.style.top = p.y + "%"; d.style.width = p.w + "%"; d.style.height = p.h + "%";
      d.innerHTML = (p.tip ? '<span class="tip' + (p.up ? " up" : "") + '">' + esc(p.tip) + (EDIT ? " → " + esc(p.go || "?") : "") + "</span>" : "") +
        (EDIT ? '<span class="x" title="지우기">✕</span>' : "");
      d.onmousedown = function (e) { e.stopPropagation(); };
      d.onclick = function (e) {
        e.stopPropagation();
        if (EDIT) { if (e.target.className === "x") { s.spots.splice(k, 1); show(cur); } return; }
        if (p.go) go(p.go);
      };
      shot.appendChild(d);
    });
    // 누르는 곳 (spots) 이 없는 그림 : 그림 아무 데나 누르면 다음 화면  2026-12-14
    if (!EDIT && !(s.spots && s.spots.length)) {
      shot.style.cursor = "pointer";
      shot.title = "누르면 다음 화면";
      shot.onclick = function () { $("b_next").click(); };
    } else {
      shot.style.cursor = ""; shot.title = ""; shot.onclick = null;
    }
    [].forEach.call(document.querySelectorAll("#toc a"), function (a) { a.classList.toggle("on", +a.getAttribute("data-i") === i); });
    $("b_prev").disabled = i === 0 && !HIST.length;
    $("b_next").textContent = i === STEPS.length - 1 && !s.next ? "처음으로 ▶" : "다음 ▶";
    if (location.hash !== "#" + s.id) history.replaceState(null, "", location.pathname + location.search + "#" + s.id);
    window.scrollTo(0, 0);
  }
  function go(id) { var i = idx(id); if (i >= 0 && i !== cur) { HIST.push(cur); show(i); } }

  $("b_prev").onclick = function () { show(HIST.length ? HIST.pop() : Math.max(0, cur - 1)); };
  $("b_next").onclick = function () { var s = STEPS[cur]; go(s.next || (STEPS[cur + 1] || STEPS[0]).id); };
  $("b_home").onclick = function () { HIST = []; show(0); };
  $("b_spot").onclick = function () { var on = document.body.classList.toggle("hide-spots"); this.textContent = on ? "누르는 곳 보이기" : "누르는 곳 숨기기"; };
  window.onhashchange = function () { var i = idx(location.hash.slice(1)); if (i >= 0 && i !== cur) show(i); };
  document.onkeydown = function (e) {
    if (e.target.tagName === "TEXTAREA") return;
    if (e.key === "ArrowRight") $("b_next").click();
    if (e.key === "ArrowLeft") $("b_prev").click();
  };

  // ---- 누르는 곳 잡기 : 그림 위를 끌어 네모 → 갈 곳 · 안내 글 묻고 STEPS 에 바로 붙임
  function editor() {
    $("edit").style.display = "block";
    var shot = $("shot"), st = null, box = null;
    shot.onmousedown = function (e) {
      var r = shot.getBoundingClientRect();
      st = {x: e.clientX - r.left, y: e.clientY - r.top, r: r};
      box = document.createElement("div"); box.className = "drag"; shot.appendChild(box);
      e.preventDefault();
    };
    document.addEventListener("mousemove", function (e) {
      if (!st) return;
      var x = e.clientX - st.r.left, y = e.clientY - st.r.top;
      box.style.left = Math.min(x, st.x) + "px"; box.style.top = Math.min(y, st.y) + "px";
      box.style.width = Math.abs(x - st.x) + "px"; box.style.height = Math.abs(y - st.y) + "px";
    });
    document.addEventListener("mouseup", function (e) {
      if (!st) return;
      var r = st.r, x = e.clientX - r.left, y = e.clientY - r.top, a = st;
      st = null;
      function p(v, t) { return Math.round(Math.max(0, Math.min(100, v * 100 / t)) * 10) / 10; }
      var sp = {x: p(Math.min(x, a.x), r.width), y: p(Math.min(y, a.y), r.height), w: p(Math.abs(x - a.x), r.width), h: p(Math.abs(y - a.y), r.height)};
      if (sp.w < 1 || sp.h < 1) { box.remove(); return; }
      var ids = STEPS.map(function (s) { return s.id; }).join(", ");
      var goId = prompt("누르면 갈 화면 id (" + ids + ")", (STEPS[cur + 1] || STEPS[0]).id);
      if (goId === null) { box.remove(); return; }
      var tip = prompt("옆에 나올 안내 글 (비워도 됨)", "");
      sp.go = goId.trim(); sp.tip = tip || "";
      if (sp.y > 70) sp.up = 1;   // 그림 아래쪽이면 말풍선을 위에
      (STEPS[cur].spots = STEPS[cur].spots || []).push(sp);
      show(cur);
    });
    $("e_json").onclick = function () {
      var lines = STEPS.map(function (s) {
        var o = JSON.stringify(s);
        return "    " + o;
      });
      $("e_out").value = '{\n  "title": ' + JSON.stringify(DOC.title || "") + ',\n  "steps": [\n' + lines.join(",\n") + "\n  ]\n}\n";
    };
    $("e_copy").onclick = function () { $("e_json").onclick(); $("e_out").select(); document.execCommand("copy"); alert("복사했습니다. manual.json 에 붙여 넣으세요."); };
  }

  // ---- 읽기 (캐시 안 쓰게 시각을 붙임)
  fetch(BASE + "manual.json?t=" + Date.now()).then(function (r) {
    if (!r.ok) throw new Error("manual.json 을 찾지 못했습니다 (" + r.status + ")");
    return r.json();
  }).then(function (j) {
    DOC = j; STEPS = j.steps || [];
    if (!STEPS.length) throw new Error("manual.json 에 steps 가 없습니다");
    document.title = j.title || "사용설명서";
    $("h1").textContent = j.title || "사용설명서";
    toc();
    if (EDIT) editor();
    show(Math.max(0, idx(location.hash.slice(1))));
  }).catch(function (e) {
    $("card").innerHTML = '<div class="err">' + esc(e.message) + "<br>JSON 글자 (쉼표 · 따옴표) 가 틀리면 이 오류가 납니다.</div>";
  });
})();
</script>
</body>
</html>
