<%@ page contentType="text/html; charset=UTF-8" pageEncoding="UTF-8" %>
<%@ include file="include/stat_top.jspf" %>
<script src="${ctx}/resources/stat/om.js?v=20261209"></script>
<div class="filters"><div id="shopbox"></div>
  <label class="fl">찾기<input class="in" id="q" placeholder="코드 · 이름 · 브랜드 · 옵션 · 바코드" style="min-width:220px"></label>
  <label class="fl" id="brandbox">브랜드<select class="in" id="brand"><option value="">전체</option></select></label>
  <label class="fl" id="mallbox" style="display:none">쇼핑몰<select class="in" id="mall"></select></label>
  <div style="display:flex;gap:8px;align-items:flex-end"><button type="button" class="btn pri" id="b_go">조회</button></div></div>
<section class="panel">
  <div class="hd"><div class="chips" id="tabs"></div><div style="display:flex;gap:6px;flex-wrap:wrap" id="acts"></div></div>
  <div id="list"></div>
  <span class="note" id="tip"></span>
</section>
<script>
(function () {
  var tab = new URLSearchParams(location.search).get("tab") || "items", MALLS = [], cur = [], BRANDS = [];
  var TABS = [["items", "제품"], ["maps", "맵핑"], ["unmap", "맵핑 필요"]];
  var TIPS = {
    items: "주문관리에서 쓰는 제품입니다. [POS 제품 가져오기] 로 매장 POS 제품을 그대로 가져오거나 (시술 · 회원권 제외), 직접 등록 · 엑셀로 올릴 수 있습니다.<br>제품코드는 매장 POS 와 같이 20자까지입니다 (길면 POS 재고에 반영되지 않음).<br>엑셀 양식 : A 제품코드, B 제품명, C 옵션, D 바코드, E 판매가, F 원가, G 브랜드 (첫 줄은 제목).",
    maps: "쇼핑몰 상품 (상품코드, 없으면 상품명) + 옵션을 우리 제품에 연결합니다. 제품을 여러 개 넣으면 세트로 보고 제품별로 나눠 출고합니다.<br>쇼핑몰 [공통] 은 모든 쇼핑몰에 쓰이고, 옵션을 비우면 옵션과 상관없이 맞춥니다.  쇼핑몰 상품코드가 우리 제품코드 · 바코드와 같으면 맵핑 없이도 자동으로 연결됩니다.<br>" +
      "엑셀 양식 : A 쇼핑몰코드 (비우면 공통), B 쇼핑몰 상품코드 또는 상품명, C 옵션, D 우리 제품코드, E 수량 (첫 줄은 제목).",
    unmap: "올린 주문 중 맵핑이 안 된 쇼핑몰 상품입니다. 줄을 눌러 우리 제품을 고르면 같은 상품의 주문이 모두 출고 대기로 넘어갑니다."
  };
  St.chips("tabs", TABS, tab, function (v) { tab = v; draw(); });

  function acts() {
    var b = {
      items: '<button type="button" class="btn sm pri" id="a_new">제품 추가</button><button type="button" class="btn sm" id="a_pos">POS 제품 가져오기</button>' +
        '<button type="button" class="btn sm" id="a_up">엑셀 올리기</button><button type="button" class="btn sm" id="a_form">양식 받기</button><button type="button" class="btn sm" id="a_xls">엑셀 받기</button>',
      maps: '<button type="button" class="btn sm pri" id="a_new">맵핑 추가</button><button type="button" class="btn sm" id="a_up">엑셀 올리기</button>' +
        '<button type="button" class="btn sm" id="a_form">양식 받기</button><button type="button" class="btn sm" id="a_xls">엑셀 받기</button>',
      unmap: '<button type="button" class="btn sm" id="a_xls">엑셀 받기</button>'
    }[tab];
    St.$("acts").innerHTML = b;
    St.$("tip").innerHTML = TIPS[tab];
    St.$("mallbox").style.display = tab === "maps" ? "" : "none";
    St.$("brandbox").style.display = tab === "items" ? "" : "none";
    var on = function (id, f) { if (St.$(id)) St.$(id).onclick = f; };
    on("a_new", function () { tab === "items" ? itemDlg(null) : mapDlg(null); });
    on("a_pos", importPos);
    on("a_up", function () {
      Om.pickFile(function (f) {
        Om.up(tab === "items" ? "/stat/om/item_upload" : "/stat/om/map_upload", f).then(function (j) {
          var m = "저장 " + j.saved + "건" + (j.bad ? ", 못 넣은 줄 " + j.bad + "건" : "") + (j.mapped != null ? "\n맵핑되어 출고 대기로 간 주문 " + j.mapped + "건, 아직 맵핑 필요 " + j.left + "건" : "");
          if (j.errs && j.errs.length) m += "\n\n" + j.errs.join("\n");
          alert(m);
          draw();
        }).catch(Om.err);
      });
    });
    on("a_form", function () {
      if (tab === "items") St.xlsx("제품_양식.xlsx", ["제품코드", "제품명", "옵션", "바코드", "판매가", "원가", "브랜드"], [["A0001", "수분크림 50ml", "", "8801234567890", 25000, 9000, "마몽드"]]);
      else St.xlsx("맵핑_양식.xlsx", ["쇼핑몰코드(비우면 공통)", "쇼핑몰 상품코드 또는 상품명", "옵션", "우리 제품코드", "수량"],
        [["", "12345678", "색상: 레드", "A0001", 1], ["M001", "수분크림 2개 세트", "", "A0001", 2]]);
    });
    on("a_xls", function () {
      var L = St.lastTable;
      if (!L || !cur.length) { alert("받을 자료가 없습니다"); return; }
      St.xlsx(L.name + ".xlsx", L.cols.map(function (c) { return c.t; }), cur.map(function (r) { return L.cols.map(function (c) { var v = r[c.k]; return c.n ? St.num(v) : v == null ? "" : String(v); }); }));
    });
  }

  function draw() {
    acts();
    var q = St.$("q").value;
    if (tab === "items") Om.get("/stat/om/items.json", {q: q, brand: St.$("brand").value}).then(function (j) {
      cur = j.rows;
      BRANDS = j.brands || [];
      var bsel = St.$("brand").value;
      St.$("brand").innerHTML = '<option value="">전체</option>' + BRANDS.map(function (b) { return '<option' + (b === bsel ? " selected" : "") + ">" + St.esc(b) + "</option>"; }).join("");
      var cols = [{k: "item_cd", t: "제품코드"}, {k: "brand_nm", t: "브랜드"}, {k: "item_nm", t: "제품명", w: 280}, {k: "opt_nm", t: "옵션"}, {k: "barcode", t: "바코드"},
        {k: "price", t: "판매가", n: 1, sum: false}, {k: "cost", t: "원가", n: 1, sum: false},
        {k: "src", t: "출처", f: function (v) { return v === "P" ? '<span class="tag b">POS</span>' : '<span class="tag s">웹</span>'; }},
        {k: "use_yn", t: "사용", f: function (v) { return v === "N" ? '<span class="tag s">사용 안 함</span>' : "사용"; }}, {k: "map_cnt", t: "맵핑", n: 1, sum: false}];
      St.lastTable = {name: "주문관리_제품", cols: cols};
      Om.grid("list", cols, j.rows, {click: itemDlg, sum: false, empty: "제품이 없습니다. [POS 제품 가져오기] 또는 [제품 추가] 를 눌러 주세요"});
      if (j.rows.length >= j.limit) St.toast("앞 " + j.limit + "건만 보입니다. 찾기로 좁혀 주세요");
    }).catch(St.fail(St.$("list")));
    else if (tab === "maps") Om.get("/stat/om/maps.json", {q: q, mall: St.$("mall").value}).then(function (j) {
      cur = j.rows;
      var cols = [{k: "mall_nm", t: "쇼핑몰", f: function (v, r) { return r.mall_cd ? St.esc(v || r.mall_cd) : '<span class="tag s">공통</span>'; }},
        {k: "map_key", t: "쇼핑몰 상품 (코드 · 이름)", w: 300}, {k: "map_opt", t: "옵션", w: 200, f: function (v) { return v ? St.esc(v) : '<span class="note">옵션 상관없이</span>'; }},
        {k: "item_cd", t: "우리 제품코드"}, {k: "brand_nm", t: "브랜드"}, {k: "item_nm", t: "제품명", w: 240}, {k: "qty", t: "수량", n: 1, sum: false}];
      St.lastTable = {name: "주문관리_맵핑", cols: cols};
      Om.grid("list", cols, j.rows, {click: function (r) { mapDlg(r); }, sum: false, empty: "맵핑이 없습니다"});
    }).catch(St.fail(St.$("list")));
    else Om.get("/stat/om/unmapped.json").then(function (j) {
      cur = j.rows;
      var cols = [{k: "mall_nm", t: "쇼핑몰"}, {k: "mall_item_cd", t: "쇼핑몰 상품코드"}, {k: "item_nm", t: "상품명", w: 320}, {k: "opt_nm", t: "옵션", w: 240},
        {k: "cnt", t: "주문", n: 1}, {k: "qty", t: "수량", n: 1}];
      St.lastTable = {name: "주문관리_맵핑필요", cols: cols};
      Om.grid("list", cols, j.rows, {click: function (r) { mapDlg({mall_cd: r.mall_cd, map_key: r.map_key, map_opt: r.map_opt, unmap: r}); },
        empty: "맵핑이 필요한 주문이 없습니다"});
    }).catch(St.fail(St.$("list")));
  }

  // ---------------------------------------------------------------- 제품
  function itemDlg(r) {
    var v = r || {item_cd: "", brand_nm: "", item_nm: "", opt_nm: "", barcode: "", price: 0, cost: 0, use_yn: "Y"};
    Om.dlg("dlg_item", r ? "제품 고치기" : "제품 추가",
      '<div style="display:grid;grid-template-columns:repeat(2,minmax(0,1fr));gap:10px">' +
      '<label class="fl">제품코드 (20자까지)<input class="in" id="i_cd" maxlength="20" value="' + St.esc(v.item_cd) + '"' + (r ? " disabled" : "") + "></label>" +
      '<label class="fl">바코드<input class="in" id="i_bar" value="' + St.esc(v.barcode) + '"></label>' +
      '<label class="fl">브랜드<input class="in" id="i_brand" list="i_brands" value="' + St.esc(v.brand_nm) + '" placeholder="고르거나 새로 입력"><datalist id="i_brands">' +
        BRANDS.map(function (b) { return '<option value="' + St.esc(b) + '">'; }).join("") + "</datalist></label>" +
      '<label class="fl">제품명<input class="in" id="i_nm" value="' + St.esc(v.item_nm) + '"></label>' +
      '<label class="fl">옵션<input class="in" id="i_opt" value="' + St.esc(v.opt_nm) + '"></label>' +
      '<label class="fl">사용<select class="in" id="i_use"><option value="Y">사용</option><option value="N"' + (v.use_yn === "N" ? " selected" : "") + ">사용 안 함</option></select></label>" +
      '<label class="fl">판매가<input class="in" id="i_pr" type="number" value="' + St.num(v.price) + '"></label>' +
      '<label class="fl">원가<input class="in" id="i_co" type="number" value="' + St.num(v.cost) + '"></label></div>' +
      (r && r.src === "P" ? '<span class="note">POS 에서 가져온 제품입니다. [POS 제품 가져오기 → 바뀐 것도] 를 하면 이름 · 가격이 POS 값으로 바뀝니다.</span>' : ""),
      (r ? '<button type="button" class="btn red" id="i_del">지우기</button>' : "") + '<button type="button" class="btn pri" id="i_save">저장</button>');
    St.$("i_save").onclick = function () {
      Om.post("/stat/om/item_save", {"new": r ? "N" : "Y", item_cd: r ? r.item_cd : St.$("i_cd").value, item_nm: St.$("i_nm").value, brand_nm: St.$("i_brand").value, opt_nm: St.$("i_opt").value,
        barcode: St.$("i_bar").value, price: St.$("i_pr").value, cost: St.$("i_co").value, use_yn: St.$("i_use").value})
        .then(function () { St.dlg("dlg_item", false); St.toast("저장했습니다"); draw(); }).catch(Om.err);
    };
    if (r) St.$("i_del").onclick = function () {
      if (!confirm(r.item_nm + " 제품을 지울까요?")) return;
      Om.post("/stat/om/item_del", {item_cd: r.item_cd}).then(function () { St.dlg("dlg_item", false); draw(); }).catch(Om.err);
    };
  }

  function importPos() {
    Om.dlg("dlg_pos", "POS 제품 가져오기",
      '<div class="note">매장 POS 에서 본사로 올라온 제품 (시술 · 회원권 제외) 을 주문관리 제품으로 가져옵니다.</div>' +
      '<label style="display:flex;gap:8px;align-items:center"><input type="radio" name="pmode" value="Y" checked> 새 제품만 넣기</label>' +
      '<label style="display:flex;gap:8px;align-items:center"><input type="radio" name="pmode" value="N"> 새 제품 넣고, POS 에서 가져온 제품은 이름 · 가격도 POS 값으로 바꾸기 (웹에서 등록한 제품은 그대로)</label>',
      '<button type="button" class="btn pri" id="p_go">가져오기</button>');
    St.$("p_go").onclick = function () {
      var only = document.querySelector('input[name="pmode"]:checked').value;
      Om.post("/stat/om/item_import_pos", {only_new: only}).then(function (j) {
        St.dlg("dlg_pos", false);
        alert("새 제품 " + j.added + "건을 넣었습니다.");
        draw();
      }).catch(Om.err);
    };
  }

  // ---------------------------------------------------------------- 맵핑
  function mapDlg(r) {
    var init = [];
    var mall = r ? r.mall_cd || "" : "", key = r ? r.map_key : "", opt = r ? r.map_opt || "" : "";
    var editing = r && !r.unmap;
    if (editing) cur.forEach(function (x) { if (x.mall_cd === r.mall_cd && x.map_key === r.map_key && x.map_opt === r.map_opt) init.push({cd: x.item_cd, nm: x.item_nm, qty: St.num(x.qty)}); });
    var mallOpts = '<option value="">공통 (모든 쇼핑몰)</option>' + MALLS.map(function (m) { return '<option value="' + St.esc(m.mall_cd) + '"' + (m.mall_cd === mall && editing ? " selected" : "") + ">" + St.esc(m.mall_nm) + "</option>"; }).join("");
    var u = r && r.unmap;
    var info = (u ? "<b>" + St.esc(u.mall_nm) + "</b> 주문 " + u.cnt + "건 · " + St.esc(u.item_nm) + (u.opt_nm ? " / " + St.esc(u.opt_nm) : "") + "<br>" : "") +
      '<div style="display:grid;grid-template-columns:1fr 2fr 2fr;gap:8px;margin-top:6px">' +
      '<label class="fl">쇼핑몰<select class="in" id="mp_mall">' + mallOpts + "</select></label>" +
      '<label class="fl">쇼핑몰 상품코드 또는 상품명<input class="in" id="mp_key" value="' + St.esc(key) + '"></label>' +
      '<label class="fl">옵션 (비우면 옵션 상관없이)<input class="in" id="mp_opt" value="' + St.esc(opt) + '"></label></div>';
    Om.pickItems(editing ? "맵핑 고치기" : "맵핑 추가", info, init, function (items, close) {
      Om.post("/stat/om/map_save", {mall_cd: St.$("mp_mall").value, map_key: St.$("mp_key").value, map_opt: St.$("mp_opt").value, items: JSON.stringify(items),
        old_mall_cd: editing ? r.mall_cd : "", old_map_key: editing ? r.map_key : "", old_map_opt: editing ? r.map_opt : ""})
        .then(function (j) { close(); St.toast("저장했습니다. 출고 대기로 간 주문 " + j.mapped + "건 · 남은 맵핑 필요 " + j.left + "건", 4500); draw(); }).catch(Om.err);
    });
    if (editing) {
      var foot = document.querySelector("#dlg_pick [data-close]");
      var del = document.createElement("button");
      del.type = "button"; del.className = "btn red"; del.textContent = "맵핑 지우기";
      del.onclick = function () {
        if (!confirm("이 맵핑을 지울까요? (이미 출고 대기인 주문은 그대로)")) return;
        Om.post("/stat/om/map_del", {mall_cd: r.mall_cd, map_key: r.map_key, map_opt: r.map_opt}).then(function () { St.dlg("dlg_pick", false); draw(); }).catch(Om.err);
      };
      foot.parentNode.insertBefore(del, foot.parentNode.firstChild);
    }
  }

  function loadMalls() {
    Om.get("/stat/om/malls.json").then(function (j) {
      MALLS = j.malls;
      St.$("mall").innerHTML = '<option value="">전체</option><option value="*">공통만</option>' + MALLS.map(function (m) { return '<option value="' + St.esc(m.mall_cd) + '">' + St.esc(m.mall_nm) + "</option>"; }).join("");
    }).catch(function () { });
  }

  St.$("b_go").onclick = draw;
  St.$("q").onkeydown = function (e) { if (e.key === "Enter") draw(); };
  St.$("brand").onchange = draw;
  Om.shopBox("shopbox", function () { loadMalls(); draw(); });
  loadMalls();
  draw();
})();
</script>
<%@ include file="include/stat_bottom.jspf" %>
