/* Hexa — the site behaves like a Hexa home screen.
 * Hives sit on an axial hex grid (pointy-top), fitted to the free space like the app's FieldGeometry.
 * Tap a hive: it unfolds into a panel. Hold the background: edit mode. Search: instant, accent-blind.
 */
(function () {
  "use strict";

  var REPO = "mello13256/launcher-v1";
  var SITE = "https://mello13256.github.io/launcher-v1/";
  var APK = "https://github.com/" + REPO + "/releases/latest/download/hexa.apk";
  var S3 = Math.sqrt(3);
  var HOLD_MS = 600; // InteractionSettings.holdMs default
  var reduceMotion = window.matchMedia("(prefers-reduced-motion: reduce)").matches;
  var DUR = reduceMotion ? 0 : 380;

  // ---- icons (24px, stroked) --------------------------------------------------------------------
  var ICONS = {
    download: '<path d="M12 4v11M7 10l5 5 5-5M5 20h14"/>',
    install: '<rect x="7" y="2.5" width="10" height="19" rx="2.2"/><path d="M12 7v6.5M9.5 11l2.5 2.5 2.5-2.5M11 18.5h2"/>',
    hives: '<path d="M12 3.5 16 5.8v4.6L12 12.7 8 10.4V5.8Z"/><path d="M7.5 12.2l4 2.3v4.6l-4 2.3-4-2.3v-4.6Z"/><path d="M16.5 12.2l4 2.3v4.6l-4 2.3-4-2.3v-4.6Z"/>',
    combo: '<circle cx="5" cy="17" r="2.2"/><circle cx="12" cy="6.5" r="2.2"/><circle cx="19" cy="17" r="2.2"/><path d="M6.3 15.1l4.4-6.7M13.3 8.4l4.4 6.7"/>',
    search: '<circle cx="10.5" cy="10.5" r="6.5"/><path d="m15.5 15.5 5 5"/>',
    widgets: '<rect x="3.5" y="3.5" width="17" height="7" rx="2"/><rect x="3.5" y="13.5" width="7" height="7" rx="2"/><rect x="13.5" y="13.5" width="7" height="7" rx="2"/>',
    lock: '<rect x="5" y="10.5" width="14" height="10" rx="2.2"/><path d="M8 10.5V8a4 4 0 0 1 8 0v2.5"/><circle cx="12" cy="15.5" r="1.2" fill="currentColor" stroke="none"/>',
    games: '<path d="M7 8.5h10a4 4 0 0 1 4 4v1a3 3 0 0 1-5.4 1.8L14.5 14h-5l-1.1 1.3A3 3 0 0 1 3 13.5v-1a4 4 0 0 1 4-4Z"/><path d="M8 10.5v3M6.5 12h3"/><circle cx="15.5" cy="11" r="0.9" fill="currentColor" stroke="none"/><circle cx="17.5" cy="13" r="0.9" fill="currentColor" stroke="none"/>',
    update: '<path d="M19.5 10A7.8 7.8 0 0 0 5.6 7.2L4 9"/><path d="M4 4.5V9h4.5"/><path d="M4.5 14a7.8 7.8 0 0 0 13.9 2.8L20 15"/><path d="M20 19.5V15h-4.5"/>',
    privacy: '<path d="M12 3l7 3v5.2c0 4.3-2.9 7.9-7 9.8-4.1-1.9-7-5.5-7-9.8V6Z"/><path d="m9 12 2.2 2.2L15.5 10"/>',
    help: '<circle cx="12" cy="12" r="8.5"/><path d="M9.6 9.6a2.5 2.5 0 1 1 3.4 2.3c-.6.3-1 .9-1 1.6v.6"/><circle cx="12" cy="17" r="1" fill="currentColor" stroke="none"/>',
    versions: '<path d="M12 3.5 20.5 8 12 12.5 3.5 8Z"/><path d="m3.5 12 8.5 4.5 8.5-4.5"/><path d="m3.5 16 8.5 4.5 8.5-4.5"/>',
    about: '<circle cx="12" cy="8" r="3.8"/><path d="M4.5 20.5a7.5 7.5 0 0 1 15 0"/>',
    memory: '<rect x="4" y="4" width="7" height="7" rx="1.5"/><rect x="13" y="4" width="7" height="7" rx="1.5"/><rect x="4" y="13" width="7" height="7" rx="1.5"/><path d="M14.5 16.5h4M16.5 14.5v4"/>',
    sequence: '<circle cx="6" cy="12" r="2.3"/><circle cx="12" cy="12" r="2.3"/><circle cx="18" cy="12" r="2.3"/><path d="M6 6.5v1M12 5v2.5M18 3.5v4"/>',
    hunt: '<circle cx="12" cy="12" r="7.5"/><circle cx="12" cy="12" r="3"/><path d="M12 2v3M12 19v3M2 12h3M19 12h3"/>'
  };
  function icon(name) {
    return '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.9" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true">' + (ICONS[name] || "") + "</svg>";
  }

  // ---- the hives (colours from DefaultConfig.PALETTE, centre = CENTER_COLOR) ----------------------
  var HIVES = [
    { id: "baixar", label: "Baixar", title: "Baixar o Hexa", icon: "download", color: "#14151f", centre: true, cell: [0, 0],
      desc: "hexa.apk, a versão mais nova", keys: "download apk instalar obter app gratis" },
    { id: "instalar", label: "Instalar", title: "Como instalar", icon: "install", color: "#3d5afe", cell: [0, -1],
      desc: "Passo a passo no celular", keys: "como apk tela inicial padrao launcher voltar" },
    { id: "jogos", label: "Jogos", title: "Jogos nas colmeias", icon: "games", color: "#ff4081", cell: [1, -1],
      desc: "13 jogos, nas suas colmeias", keys: "jogar memoria sequencia caca jogo luzes reflexo inundacao padrao" },
    { id: "widgets", label: "Widgets", title: "Widgets com vidro", icon: "widgets", color: "#00b8d4", cell: [1, 0],
      desc: "Widgets do Android com blur", keys: "blur vidro relogio clima desfoque" },
    { id: "combinacoes", label: "Combinações", title: "Combinações", icon: "combo", color: "#d500f9", cell: [0, 1],
      desc: "Sequências que abrem apps", keys: "combo sequencia toques deslizar" },
    { id: "pesquisa", label: "Pesquisa", title: "Pesquisa instantânea", icon: "search", color: "#00bfa5", cell: [-1, 1],
      desc: "Ache qualquer app ao digitar", keys: "buscar procurar iniciais barra" },
    { id: "colmeias", label: "Colmeias", title: "Colmeias livres", icon: "hives", color: "#7c4dff", cell: [-1, 0],
      desc: "Mover, juntar, tamanhos, cores", keys: "editar mover personalizar cores tamanho grupo" },
    { id: "bloqueio", label: "Bloqueio", title: "Bloqueio por padrão", icon: "lock", color: "#ff6e40", cell: [0, -2],
      desc: "Uma senha de toques", keys: "senha padrao seguranca toques" },
    { id: "atualizar", label: "Atualizar", title: "Atualizações", icon: "update", color: "#2962ff", cell: [2, -2],
      desc: "Atualize pelo próprio app", keys: "atualizacao update versao nova" },
    { id: "privacidade", label: "Privacidade", title: "Privacidade", icon: "privacy", color: "#00c853", cell: [2, 0],
      desc: "Sem conta, anúncio ou rastreio", keys: "dados seguro certificado assinatura internet" },
    { id: "versoes", label: "Versões", title: "Versões", icon: "versions", color: "#6200ea", cell: [0, 2],
      desc: "O que mudou em cada versão", keys: "novidades changelog historico release" },
    { id: "duvidas", label: "Dúvidas", title: "Dúvidas", icon: "help", color: "#ffab00", dark: true, cell: [-2, 2],
      desc: "Perguntas frequentes", keys: "ajuda faq perguntas problema gestos navegacao barra botoes" },
    { id: "sobre", label: "Sobre", title: "Sobre", icon: "about", color: "#c51162", cell: [-2, 0],
      desc: "Quem faz o Hexa, licença", keys: "autor licenca miguel creditos direitos" }
  ];
  var byId = {};
  HIVES.forEach(function (h) { h.home = h.cell.slice(); byId[h.id] = h; });

  function rgba(hex, a) {
    var n = parseInt(hex.slice(1), 16);
    return "rgba(" + (n >> 16 & 255) + "," + (n >> 8 & 255) + "," + (n & 255) + "," + a + ")";
  }
  function fill(h) { return h.centre ? h.color : rgba(h.color, 0.82); }

  // ---- storage (optional) -------------------------------------------------------------------------
  function load(key) { try { return JSON.parse(localStorage.getItem(key)); } catch (e) { return null; } }
  function save(key, v) { try { localStorage.setItem(key, JSON.stringify(v)); } catch (e) { /* private mode */ } }

  (function restoreCells() {
    var saved = load("hexa.cells");
    if (!saved) return;
    var seen = {};
    var ok = HIVES.every(function (h) {
      var c = saved[h.id];
      if (!Array.isArray(c) || c.length !== 2 || !isFinite(c[0]) || !isFinite(c[1])) return false;
      var k = c[0] + "," + c[1];
      if (seen[k]) return false;
      seen[k] = true;
      return true;
    });
    if (ok) HIVES.forEach(function (h) { h.cell = saved[h.id].slice(); });
  })();
  function saveCells() {
    var o = {};
    HIVES.forEach(function (h) { o[h.id] = h.cell; });
    save("hexa.cells", o);
  }

  // ---- DOM ----------------------------------------------------------------------------------------
  var $ = function (id) { return document.getElementById(id); };
  var body = document.body, home = $("home"), field = $("field");
  var panel = $("panel"), scrim = $("scrim"), panelBody = $("panel-body"), sheets = $("sheets");
  var q = $("q"), results = $("results");

  HIVES.forEach(function (h, i) {
    var b = document.createElement("button");
    b.type = "button";
    b.className = "hive appear" + (h.centre ? " centre" : "") + (h.dark ? " dark" : "");
    b.dataset.id = h.id;
    b.setAttribute("aria-label", h.label + ": " + h.desc);
    b.style.setProperty("--fill", fill(h));
    b.style.setProperty("--c", h.color);
    b.style.animationDelay = (reduceMotion ? 0 : 60 + i * 35) + "ms";
    b.innerHTML = '<span class="hex"></span><span class="face">' + icon(h.icon) + '<span class="lbl">' + h.label + "</span></span>";
    b.addEventListener("animationend", function (e) { if (e.animationName === "appear") b.classList.remove("appear"); });
    field.appendChild(b);
    h.el = b;
  });
  document.querySelectorAll("[data-icon]").forEach(function (el) { el.innerHTML = icon(el.dataset.icon); });

  var target = document.createElement("div");
  target.className = "target";
  field.appendChild(target);

  // ---- geometry: the app's FieldGeometry, in CSS pixels ---------------------------------------------
  var G = { R: 40, ox: 0, oy: 0, w: 0, h: 0 };
  function ux(c) { return S3 * (c[0] + c[1] / 2); }
  function uy(c) { return 1.5 * c[1]; }
  function cx(c) { return G.ox + ux(c) * G.R; }
  function cy(c) { return G.oy + uy(c) * G.R; }
  function key(c) { return c[0] + "," + c[1]; }
  function cellAt(x, y) {
    var r = (y - G.oy) / G.R / 1.5;
    var qf = (x - G.ox) / G.R / S3 - r / 2;
    var X = qf, Z = r, Y = -X - Z;
    var rx = Math.round(X), ry = Math.round(Y), rz = Math.round(Z);
    var dx = Math.abs(rx - X), dy = Math.abs(ry - Y), dz = Math.abs(rz - Z);
    if (dx > dy && dx > dz) rx = -ry - rz; else if (dy <= dz) rz = -rx - ry;
    return [rx, rz];
  }
  function fits(c) {
    var x = cx(c), y = cy(c), hw = S3 / 2 * G.R;
    return x - hw >= -0.5 && x + hw <= G.w + 0.5 && y - G.R >= -0.5 && y + G.R <= G.h + 0.5;
  }
  function hiveAt(c) {
    for (var i = 0; i < HIVES.length; i++) if (HIVES[i].cell[0] === c[0] && HIVES[i].cell[1] === c[1]) return HIVES[i];
    return null;
  }

  /** Fits every hive on screen (shrinking the cells if needed), or keeps the scale while editing. */
  function layout(fit) {
    G.w = field.clientWidth;
    G.h = field.clientHeight;
    if (fit) {
      var minX = Infinity, maxX = -Infinity, minY = Infinity, maxY = -Infinity;
      HIVES.forEach(function (h) {
        minX = Math.min(minX, ux(h.cell)); maxX = Math.max(maxX, ux(h.cell));
        minY = Math.min(minY, uy(h.cell)); maxY = Math.max(maxY, uy(h.cell));
      });
      var wu = maxX - minX + S3, hu = maxY - minY + 2;
      var rMax = Math.min(84, Math.max(40, G.h / 7.2));
      G.R = Math.max(16, Math.min(rMax, G.w / wu, G.h / hu));
      G.ox = G.w / 2 - (minX + maxX) / 2 * G.R;
      G.oy = G.h / 2 - (minY + maxY) / 2 * G.R;
    }
    HIVES.forEach(function (h) {
      var r = G.R * (h.centre ? 1.0 : 0.9); // the centre hive is a bit larger, the rest keep a gap
      var s = h.el.style;
      s.left = cx(h.cell) + "px";
      s.top = cy(h.cell) + "px";
      s.width = S3 * r + "px";
      s.height = 2 * r + "px";
      s.setProperty("--r", r + "px");
    });
    if (mode === "edit") drawDots();
  }

  // ---- modes ----------------------------------------------------------------------------------------
  var mode = "normal"; // normal | edit | game | panel

  // ---- the panel: the hive unfolds into it ------------------------------------------------------------
  var openId = null, openSheet = null, closeTimer = null;

  function rectOf(h) {
    var r = h.el.getBoundingClientRect();
    return { left: r.left, top: r.top, width: r.width, height: r.height };
  }
  function place(el, r) {
    el.style.left = r.left + "px";
    el.style.top = r.top + "px";
    el.style.width = r.width + "px";
    el.style.height = r.height + "px";
  }

  function openPanel(id, push) {
    var h = byId[id];
    if (!h) return;
    if (mode === "panel" && openId === id) return;
    if (mode === "panel") closePanel(true);
    if (mode !== "normal") return;
    clearTimeout(closeTimer);
    clearSearch();
    mode = "panel";
    openId = id;

    openSheet = $("p-" + id);
    panelBody.appendChild(openSheet);
    panelBody.scrollTop = 0;
    $("panel-title").textContent = h.title;
    var mark = $("panel-mark");
    mark.innerHTML = icon(h.icon);
    mark.classList.toggle("dark", !!h.dark);
    $("panel-kicker").textContent = latest ? "Hexa " + latest : "Hexa";
    panel.style.setProperty("--fill", h.centre ? "#7c4dff" : fill(h));
    panel.style.setProperty("--c", h.centre ? "#b388ff" : h.color);
    onSheetOpen(id);

    // Measure the natural size at the final width.
    var vw = window.innerWidth, vh = window.innerHeight;
    var W = Math.min(680, vw - 24);
    panel.className = "panel";
    panel.style.display = "block";
    panel.style.visibility = "hidden";
    place(panel, { left: 0, top: 0, width: W, height: 0 });
    panel.style.height = "auto";
    var H = Math.min(panel.offsetHeight, vh - 32);
    var to = { left: (vw - W) / 2, top: Math.max(16, (vh - H) / 2), width: W, height: H };

    // Start as the hive, then unfold.
    panel.style.visibility = "";
    panel.classList.add("hexed");
    panel.style.background = fill(h);
    place(panel, rectOf(h));
    void panel.offsetWidth;
    panel.classList.add("anim");
    panel.classList.remove("hexed");
    panel.style.background = "";
    place(panel, to);
    scrim.classList.add("show");
    home.inert = true;
    setTimeout(function () { if (openId === id) panel.classList.add("content-in"); }, DUR * 0.45);
    setTimeout(function () { if (openId === id) $("panel-close").focus({ preventScroll: true }); }, DUR);

    if (push !== false) history.pushState({ panel: id }, "", "#" + id);
  }

  function closePanel(instant) {
    if (mode !== "panel") return;
    var h = byId[openId];
    var sheet = openSheet;
    mode = "normal";
    openId = null;
    openSheet = null;
    home.inert = false;
    scrim.classList.remove("show");
    panel.classList.remove("content-in");
    var done = function () {
      panel.style.display = "none";
      panel.className = "panel";
      if (sheet) sheets.appendChild(sheet);
    };
    if (instant || !DUR) { done(); }
    else {
      setTimeout(function () {
        panel.classList.add("hexed");
        panel.style.background = fill(h);
        place(panel, rectOf(h));
        closeTimer = setTimeout(function () { panel.style.background = ""; done(); }, DUR);
      }, 110);
    }
    if (h) h.el.focus({ preventScroll: true });
  }

  /** Closing from the page goes through history, so the browser's back button closes too. */
  function requestClose() {
    if (history.state && history.state.panel) history.back();
    else { closePanel(); history.replaceState(null, "", location.pathname + location.search); }
  }
  window.addEventListener("popstate", function () {
    var id = location.hash.slice(1);
    if (mode === "panel" && openId !== id) closePanel();
    if (id && byId[id] && mode === "normal") openPanel(id, false);
  });

  $("panel-close").addEventListener("click", requestClose);
  scrim.addEventListener("click", requestClose);
  panelBody.addEventListener("click", function (e) {
    var a = e.target.closest("a[href^='#']");
    if (a && byId[a.getAttribute("href").slice(1)]) {
      e.preventDefault();
      var next = a.getAttribute("href").slice(1);
      closePanel(true);
      history.replaceState({ panel: next }, "", "#" + next);
      openPanel(next, false);
      return;
    }
    var act = e.target.closest("[data-action]");
    if (!act) return;
    var what = act.dataset.action;
    requestClose();
    setTimeout(function () {
      if (what === "edit") enterEdit();
      else if (what === "search") q.focus();
      else if (what === "game") startGame();
    }, DUR + 150);
  });

  // ---- tapping hives ----------------------------------------------------------------------------------
  field.addEventListener("click", function (e) {
    var b = e.target.closest(".hive");
    if (!b || mode !== "normal") return;
    openPanel(b.dataset.id);
  });

  // ---- hold the background: edit mode (as in the app) ----------------------------------------------
  var hold = null;
  home.addEventListener("pointerdown", function (e) {
    if (mode !== "normal" || e.button > 0) return;
    if (e.target.closest(".hive, .widget, .dock, button, a, input")) return;
    hold = { x: e.clientX, y: e.clientY, t: setTimeout(function () { hold = null; enterEdit(); }, HOLD_MS) };
  });
  function cancelHold(e) {
    if (!hold) return;
    if (e.type === "pointermove" && Math.hypot(e.clientX - hold.x, e.clientY - hold.y) < 10) return;
    clearTimeout(hold.t);
    hold = null;
  }
  ["pointermove", "pointerup", "pointercancel"].forEach(function (t) { home.addEventListener(t, cancelHold); });
  home.addEventListener("contextmenu", function (e) { if (!e.target.closest("a, input")) e.preventDefault(); });

  var dots = [];
  function drawDots() {
    dots.forEach(function (d) { d.remove(); });
    dots = [];
    var n = Math.ceil(Math.max(G.w, G.h) / G.R) + 2;
    var used = {};
    HIVES.forEach(function (h) { used[key(h.cell)] = true; });
    for (var r = -n; r <= n; r++) {
      for (var qq = -n - Math.ceil(n / 2); qq <= n + Math.ceil(n / 2); qq++) {
        var c = [qq, r];
        if (used[key(c)] || !fits(c)) continue;
        var d = document.createElement("div");
        d.className = "dot";
        d.style.left = cx(c) + "px";
        d.style.top = cy(c) + "px";
        field.insertBefore(d, field.firstChild);
        dots.push(d);
      }
    }
  }

  function enterEdit() {
    if (mode !== "normal") return;
    clearSearch();
    mode = "edit";
    body.classList.add("editing");
    if (navigator.vibrate) { try { navigator.vibrate(12); } catch (e) { /* not allowed */ } }
    drawDots();
    toast("Modo de edição");
  }
  function exitEdit() {
    if (mode !== "edit") return;
    mode = "normal";
    body.classList.remove("editing");
    dots.forEach(function (d) { d.remove(); });
    dots = [];
    layout(true);
  }
  $("edit-done").addEventListener("click", exitEdit);
  $("edit-reset").addEventListener("click", function () {
    HIVES.forEach(function (h) { h.cell = h.home.slice(); });
    saveCells();
    layout(true);
    toast("Colmeias repostas");
  });

  // dragging a hive to another cell; an occupied cell swaps, like Arrangement.move
  var drag = null;
  field.addEventListener("pointerdown", function (e) {
    var b = e.target.closest(".hive");
    if (!b || mode !== "edit") return;
    e.preventDefault();
    var h = byId[b.dataset.id];
    b.setPointerCapture(e.pointerId);
    drag = { h: h, x0: e.clientX, y0: e.clientY, cell: null };
    b.classList.add("dragging");
    target.style.width = S3 * G.R * 0.9 + "px";
    target.style.height = 2 * G.R * 0.9 + "px";
  });
  field.addEventListener("pointermove", function (e) {
    if (!drag) return;
    var dx = e.clientX - drag.x0, dy = e.clientY - drag.y0;
    drag.h.el.style.setProperty("--dx", dx + "px");
    drag.h.el.style.setProperty("--dy", dy + "px");
    var c = cellAt(cx(drag.h.cell) + dx, cy(drag.h.cell) + dy);
    drag.cell = c;
    var same = c[0] === drag.h.cell[0] && c[1] === drag.h.cell[1];
    target.classList.toggle("show", !same);
    target.classList.toggle("bad", !fits(c));
    target.style.left = cx(c) + "px";
    target.style.top = cy(c) + "px";
  });
  function endDrag() {
    if (!drag) return;
    var h = drag.h, c = drag.cell;
    h.el.classList.remove("dragging");
    target.classList.remove("show");
    if (c && fits(c) && !(c[0] === h.cell[0] && c[1] === h.cell[1])) {
      var other = hiveAt(c);
      if (other) other.cell = h.cell;
      // keep the hive where it was dropped, then let it glide into its cell
      var dropX = cx(h.cell) + parseFloat(h.el.style.getPropertyValue("--dx") || 0);
      var dropY = cy(h.cell) + parseFloat(h.el.style.getPropertyValue("--dy") || 0);
      h.cell = c;
      h.el.style.setProperty("--dx", dropX - cx(c) + "px");
      h.el.style.setProperty("--dy", dropY - cy(c) + "px");
      layout(false);
      saveCells();
    } else if (c && !fits(c)) {
      toast("Fora do ecrã");
    }
    void h.el.offsetWidth;
    h.el.style.setProperty("--dx", "0px");
    h.el.style.setProperty("--dy", "0px");
    drag = null;
  }
  field.addEventListener("pointerup", endDrag);
  field.addEventListener("pointercancel", endDrag);

  // ---- search: the app's ranking, in miniature ----------------------------------------------------------
  function norm(s) { return s.normalize("NFD").replace(/[̀-ͯ]/g, "").toLowerCase(); }
  function isSubsequence(needle, hay) {
    var i = 0;
    for (var j = 0; j < hay.length && i < needle.length; j++) if (hay[j] === needle[i]) i++;
    return i === needle.length;
  }
  function score(h, s) {
    var name = norm(h.label), words = (name + " " + norm(h.title) + " " + norm(h.keys)).split(/\s+/);
    if (name === s) return 120;
    if (name.indexOf(s) === 0) return 100;
    if (words.some(function (w) { return w.indexOf(s) === 0; })) return 80;
    var initials = norm(h.title).split(/\s+/).map(function (w) { return w[0]; }).join("");
    if (s.length > 1 && initials.indexOf(s) === 0) return 70;
    if (name.indexOf(s) >= 0) return 50;
    if (s.length > 1 && isSubsequence(s, name)) return 30;
    return 0;
  }
  var found = [];
  function runSearch() {
    var s = norm(q.value.trim());
    found = !s ? [] : HIVES.map(function (h) { return { h: h, s: score(h, s) }; })
      .filter(function (x) { return x.s > 0; })
      .sort(function (a, b) { return b.s - a.s; })
      .slice(0, 4)
      .map(function (x) { return x.h; });
    field.classList.toggle("searching", !!s);
    HIVES.forEach(function (h) {
      h.el.classList.toggle("match", found.indexOf(h) >= 0);
      h.el.classList.toggle("top", found[0] === h);
    });
    results.innerHTML = "";
    if (!s) { results.classList.remove("show"); return; }
    if (!found.length) {
      results.innerHTML = '<li><button type="button" disabled><span class="desc">Nada com “' + escapeHtml(q.value.trim()) + '”. Tente “baixar”.</span></button></li>';
    }
    found.forEach(function (h) {
      var li = document.createElement("li");
      li.innerHTML = '<button type="button"><span class="mini" style="--fill:' + (h.centre ? "#7c4dff" : fill(h)) + '">' + icon(h.icon) +
        '</span><span><span class="name">' + h.label + '</span><br><span class="desc">' + h.desc + '</span></span><span class="enter">Enter</span></button>';
      li.firstChild.addEventListener("click", function () { openPanel(h.id); });
      results.appendChild(li);
    });
    results.classList.add("show");
  }
  function clearSearch() {
    if (!q.value && !results.classList.contains("show")) return;
    q.value = "";
    runSearch();
  }
  q.addEventListener("input", runSearch);
  $("search").addEventListener("submit", function (e) {
    e.preventDefault();
    if (found[0]) { var id = found[0].id; q.blur(); openPanel(id); }
  });
  q.addEventListener("keydown", function (e) { if (e.key === "Escape") { clearSearch(); q.blur(); } });

  function escapeHtml(s) {
    return String(s).replace(/[&<>"']/g, function (c) { return { "&": "&amp;", "<": "&lt;", ">": "&gt;", '"': "&quot;", "'": "&#39;" }[c]; });
  }

  // ---- game: Caça à colmeia, on these hives (HuntGame) ---------------------------------------------------
  var GAME_MS = 30000;
  var game = { score: 0, end: 0, lit: null, prev: null, litTimer: 0, tick: 0, running: false };
  function best() { return load("hexa.best.hunt") || 0; }

  function startGame() {
    if (mode !== "normal") return;
    mode = "game";
    body.classList.add("gaming");
    clearSearch();
    game.score = 0;
    game.running = true;
    game.prev = null;
    game.end = performance.now() + GAME_MS;
    $("game-score").textContent = "0";
    $("game-sub").textContent = "Toque na colmeia acesa antes que apague.";
    $("game-again").hidden = true;
    $("game-time").style.transform = "scaleX(1)";
    clearInterval(game.tick);
    game.tick = setInterval(tick, 100);
    setTimeout(spawn, 500);
  }
  function tick() {
    var left = game.end - performance.now();
    $("game-time").style.transform = "scaleX(" + Math.max(0, left / GAME_MS) + ")";
    if (left <= 0) finishGame();
  }
  function spawn() {
    if (!game.running) return;
    var pool = HIVES.filter(function (h) { return h !== game.prev; });
    var h = pool[Math.floor(Math.random() * pool.length)];
    game.lit = h;
    game.prev = h;
    h.el.classList.add("lit");
    clearTimeout(game.litTimer);
    game.litTimer = setTimeout(function () { h.el.classList.remove("lit"); game.lit = null; spawn(); }, Math.max(480, 1100 - game.score * 28));
  }
  function gameTap(h) {
    if (!game.running) return;
    if (h === game.lit) {
      clearTimeout(game.litTimer);
      h.el.classList.remove("lit");
      h.el.classList.add("hit");
      setTimeout(function () { h.el.classList.remove("hit"); }, 160);
      game.lit = null;
      game.score++;
      $("game-score").textContent = game.score;
      setTimeout(spawn, 90);
    } else {
      h.el.classList.remove("miss");
      void h.el.offsetWidth;
      h.el.classList.add("miss");
    }
  }
  function finishGame() {
    game.running = false;
    clearInterval(game.tick);
    clearTimeout(game.litTimer);
    HIVES.forEach(function (h) { h.el.classList.remove("lit", "hit"); });
    var b = best();
    var record = game.score > b;
    if (record) save("hexa.best.hunt", game.score);
    $("game-sub").textContent = record ? "Novo recorde: " + game.score + " colmeias!" : "Fim! " + game.score + " colmeias. Recorde: " + b + ".";
    $("game-again").hidden = false;
    $("game-time").style.transform = "scaleX(0)";
  }
  function exitGame() {
    if (mode !== "game") return;
    game.running = false;
    clearInterval(game.tick);
    clearTimeout(game.litTimer);
    HIVES.forEach(function (h) { h.el.classList.remove("lit", "hit", "miss"); });
    mode = "normal";
    body.classList.remove("gaming");
  }
  field.addEventListener("pointerdown", function (e) {
    if (mode !== "game") return;
    var b = e.target.closest(".hive");
    if (b) { e.preventDefault(); gameTap(byId[b.dataset.id]); }
  });
  $("game-exit").addEventListener("click", exitGame);
  $("game-again").addEventListener("click", function () { exitGame(); startGame(); });

  // ---- keyboard ------------------------------------------------------------------------------------------
  document.addEventListener("keydown", function (e) {
    if (e.key === "Escape") {
      if (mode === "panel") requestClose();
      else if (mode === "edit") exitEdit();
      else if (mode === "game") exitGame();
    } else if (e.key === "/" && mode === "normal" && document.activeElement !== q) {
      e.preventDefault();
      q.focus();
    }
  });

  // ---- toast ----------------------------------------------------------------------------------------------
  var toastTimer = 0;
  function toast(msg) {
    var t = $("toast");
    t.textContent = msg;
    t.classList.add("show");
    clearTimeout(toastTimer);
    toastTimer = setTimeout(function () { t.classList.remove("show"); }, 1800);
  }

  // ---- sheets that need data ----------------------------------------------------------------------------------
  var qrDone = false, releasesLoaded = false, latest = "";
  function onSheetOpen(id) {
    if (id === "baixar" && !qrDone && window.qrcode) {
      try {
        var qr = window.qrcode(0, "M");
        qr.addData(SITE + "#baixar");
        qr.make();
        $("qr").innerHTML = qr.createSvgTag({ cellSize: 4, margin: 0, scalable: true });
        qrDone = true;
      } catch (e) { /* no QR, the button still works */ }
    }
    if (id === "jogos") {
      var b = best();
      $("game-best").textContent = b ? "Seu recorde neste navegador: " + b + " colmeias." : "";
    }
    if (id === "versoes" && !releasesLoaded) loadReleases();
  }

  function fmtDate(s) {
    return new Date(s).toLocaleDateString("pt-BR", { day: "numeric", month: "short", year: "numeric" });
  }
  function loadReleases() {
    fetch("https://api.github.com/repos/" + REPO + "/releases?per_page=6", { headers: { Accept: "application/vnd.github+json" } })
      .then(function (r) { if (!r.ok) throw new Error(r.status); return r.json(); })
      .then(function (list) {
        releasesLoaded = true;
        var ul = $("releases");
        ul.innerHTML = "";
        list.forEach(function (rel, i) {
          var li = document.createElement("li");
          var notes = (rel.body || "").split("\n")[0].replace(/^Build [0-9a-f]+:\s*/, "");
          li.innerHTML = '<span class="tag">' + escapeHtml(rel.tag_name.replace(/^v/, "")) + "</span>" +
            (i === 0 ? '<span class="latest">atual</span>' : "") +
            '<span class="when">' + fmtDate(rel.published_at) + "</span>" +
            (notes ? "<p>" + escapeHtml(notes) + "</p>" : "");
          ul.appendChild(li);
        });
        if (!list.length) ul.innerHTML = "<li>Nenhuma versão publicada ainda.</li>";
      })
      .catch(function () { $("releases").innerHTML = "<li>Não deu para falar com o GitHub agora. Veja o link abaixo.</li>"; });
  }

  // the latest version, for the widget and the download button
  fetch("https://api.github.com/repos/" + REPO + "/releases/latest", { headers: { Accept: "application/vnd.github+json" } })
    .then(function (r) { if (!r.ok) throw new Error(r.status); return r.json(); })
    .then(function (rel) {
      var apk = (rel.assets || []).filter(function (a) { return /\.apk$/i.test(a.name) && !/debug/i.test(a.name); })[0];
      var v = (rel.tag_name || "").replace(/^v/, "");
      latest = v;
      if (v) $("version-line").textContent = "Versão " + v + ", grátis, sem anúncios.";
      if (apk) {
        var mb = (apk.size / 1048576).toLocaleString("pt-BR", { maximumFractionDigits: 1 });
        $("dl-meta").textContent = "Versão " + v + " · " + mb + " MB · " + fmtDate(rel.published_at);
        document.querySelectorAll(".dl-link").forEach(function (a) { a.href = apk.browser_download_url; });
      }
    })
    .catch(function () { /* the stable link still works */ });

  // ---- clock in the widget --------------------------------------------------------------------------------------
  function clock() {
    var d = new Date();
    $("clock").textContent = String(d.getHours()).padStart(2, "0") + ":" + String(d.getMinutes()).padStart(2, "0");
    var date = d.toLocaleDateString("pt-BR", { weekday: "long", day: "numeric", month: "long" });
    $("date").textContent = date.charAt(0).toUpperCase() + date.slice(1);
  }
  clock();
  setInterval(clock, 10000);

  // ---- the honeycomb wallpaper lights up under the pointer ----------------------------------------------------
  var lit = document.querySelector(".wall-lit"), raf = 0, mx = 0, my = 0;
  window.addEventListener("pointermove", function (e) {
    if (e.pointerType !== "mouse") return;
    mx = e.clientX; my = e.clientY;
    if (!raf) raf = requestAnimationFrame(function () {
      raf = 0;
      lit.style.setProperty("--mx", mx + "px");
      lit.style.setProperty("--my", my + "px");
    });
  });

  // ---- start ----------------------------------------------------------------------------------------------------
  // The field changes size with the window, with fonts loading and when the widget becomes the game bar.
  var resizeRaf = 0;
  function relayout() {
    cancelAnimationFrame(resizeRaf);
    resizeRaf = requestAnimationFrame(function () { layout(mode !== "edit"); });
  }
  if (window.ResizeObserver) new ResizeObserver(relayout).observe(field);
  else window.addEventListener("resize", relayout);
  layout(true);
  var start = location.hash.slice(1);
  if (byId[start]) setTimeout(function () { openPanel(start, false); }, reduceMotion ? 0 : 600);
})();
