(function () {
  var state = { lang: "zh", pageId: "home", query: "" };

  var brandLink = document.getElementById("brandLink");
  var versionPill = document.getElementById("versionPill");
  var nav = document.getElementById("sidebarNav");
  var sidebar = document.getElementById("sidebar");
  var menuToggle = document.getElementById("menuToggle");
  var langToggle = document.getElementById("langToggle");
  var searchInput = document.getElementById("searchInput");
  var searchBanner = document.getElementById("searchResultsBanner");
  var articleBody = document.getElementById("articleBody");
  var pagerLinks = document.getElementById("pagerLinks");
  var navHeading = document.getElementById("navHeading");
  var releaseLink = document.getElementById("releaseLink");
  var altReadmeLink = document.getElementById("altReadmeLink");
  var footerDisclaimer = document.getElementById("footerDisclaimer");
  var lightbox = document.getElementById("lightbox");
  var lightboxImg = document.getElementById("lightboxImg");
  var lightboxCaption = document.getElementById("lightboxCaption");
  var lightboxClose = document.getElementById("lightboxClose");

  var openGroups = {}; // 记录分组展开状态，切页/搜索后保留

  var latestVersion = "";
  try {
    latestVersion = window.sessionStorage ? (sessionStorage.getItem("iqtvlite_latest_ver") || "") : "";
  } catch (e) {}

  function parseHash() {
    var raw = (window.location.hash || "").replace(/^#/, "");
    if (!raw) return;
    var parts = raw.split("/");
    if (parts[0] === "zh" || parts[0] === "en") {
      state.lang = parts[0];
      if (parts[1]) state.pageId = parts[1];
    } else if (parts[0]) {
      state.pageId = parts[0];
    }
  }

  function currentPages() {
    return (window.WIKI_DATA && window.WIKI_DATA[state.lang]) || [];
  }

  function setHash(lang, pageId) {
    window.location.hash = "#" + lang + "/" + pageId;
  }

  // 顶部版本胶囊 + 下载按钮括号版本号（从 GitHub Releases 同步）
  function applyLatestVersion() {
    if (!latestVersion) return;
    if (versionPill) versionPill.textContent = latestVersion + " Wiki";
    articleBody.querySelectorAll('[data-latest-version="paren"]').forEach(function (el) {
      el.textContent = "(" + latestVersion + ")";
    });
  }

  function syncLatestVersion() {
    if (latestVersion || !window.fetch) return;
    fetch("https://api.github.com/repos/zqs1qiwan/iqtvlite/releases/latest", {
      headers: { Accept: "application/vnd.github+json" }
    })
      .then(function (r) { return r.ok ? r.json() : null; })
      .then(function (data) {
        var tag = data && typeof data.tag_name === "string" ? data.tag_name.trim() : "";
        if (!/^v?\d+\.\d+/.test(tag)) return;
        latestVersion = tag;
        try {
          if (window.sessionStorage) sessionStorage.setItem("iqtvlite_latest_ver", tag);
        } catch (e) {}
        applyLatestVersion();
      })
      .catch(function () {});
  }

  function renderChrome() {
    var meta = window.WIKI_META[state.lang];
    document.documentElement.lang = state.lang === "en" ? "en" : "zh-CN";
    if (brandLink) brandLink.href = "#" + state.lang + "/home";
    navHeading.textContent = meta.navHeading;
    searchInput.placeholder = meta.searchPlaceholder;
    langToggle.textContent = meta.switchToLabel;
    if (releaseLink) releaseLink.textContent = meta.downloadLabel;
    altReadmeLink.textContent = meta.readmeLabel;
    altReadmeLink.href = meta.readmeHref;
    footerDisclaimer.textContent = meta.disclaimer;
    var isEn = state.lang === "en";
    var topUniT = document.getElementById("topDlUniT");
    var topUniD = document.getElementById("topDlUniD");
    var topLegT = document.getElementById("topDlLegacyT");
    var topLegD = document.getElementById("topDlLegacyD");
    if (topUniT) topUniT.textContent = isEn ? "Universal (Recommended)" : "通用版（推荐）";
    if (topUniD) topUniD.textContent = isEn ? "Android 7.0+ · 64-bit + 32-bit" : "Android 7.0+ · 64 位 + 32 位";
    if (topLegT) topLegT.textContent = isEn ? "Legacy Android 32-bit" : "老安卓 32 位";
    if (topLegD) topLegD.textContent = "Android 4.2 ~ 6.0";
  }

  // 分组折叠导航：按 WIKI_META.groups 顺序渲染，当前页所在分组默认展开
  function renderNav() {
    var meta = window.WIKI_META[state.lang];
    var pages = currentPages();
    if (!pages.some(function (p) { return p.id === state.pageId; }) && pages.length) {
      state.pageId = pages[0].id;
    }
    var current = pages.find(function (p) { return p.id === state.pageId; });
    if (current && current.group != null) openGroups[current.group] = true;

    nav.innerHTML = meta.groups.map(function (gname, gi) {
      var groupPages = pages.filter(function (p) { return p.group === gi || p.group === gname; });
      if (!groupPages.length) return "";
      var isOpen = !!openGroups[gi];
      var hasActive = groupPages.some(function (p) { return p.id === state.pageId; });
      var headCls = "nav-group-head" + (isOpen ? " open" : "") + (hasActive ? " has-active" : "");
      var items = groupPages.map(function (p) {
        var cls = p.id === state.pageId ? "nav-item active" : "nav-item";
        return '<a class="' + cls + '" href="#' + state.lang + "/" + p.id + '"><span class="nav-ico">' + p.icon + "</span><span>" + p.title + "</span></a>";
      }).join("");
      return '<div class="nav-group">' +
        '<button type="button" class="' + headCls + '" data-group="' + gi + '">' +
          '<span class="nav-group-name">' + gname + '</span><span class="nav-group-arrow">' + (isOpen ? "▾" : "▸") + "</span>" +
        "</button>" +
        '<div class="nav-group-items' + (isOpen ? "" : " hidden") + '">' + items + "</div>" +
      "</div>";
    }).join("");

    nav.querySelectorAll(".nav-group-head").forEach(function (btn) {
      btn.addEventListener("click", function () {
        var gi = btn.getAttribute("data-group");
        openGroups[gi] = !openGroups[gi];
        renderNav();
      });
    });
  }

  // 页内目录：从 h2/h3 生成，标题自动加 id 锚点
  function renderToc() {
    var old = document.getElementById("pageToc");
    if (old) old.remove();
    var headings = articleBody.querySelectorAll("h2, h3");
    if (headings.length < 2) return;
    var meta = window.WIKI_META[state.lang];
    var links = [];
    headings.forEach(function (h, i) {
      var id = "sec-" + i;
      h.id = id;
      h.classList.add("toc-target");
      var cls = h.tagName === "H3" ? "toc-item toc-sub" : "toc-item";
      links.push('<a class="' + cls + '" href="#' + id + '" data-sec="' + id + '">' + h.textContent + "</a>");
    });
    var toc = document.createElement("aside");
    toc.id = "pageToc";
    toc.className = "page-toc";
    toc.innerHTML = '<div class="toc-title">' + meta.onThisPage + "</div>" + links.join("");
    // 插入到正文前的包裹容器
    var wrap = document.getElementById("articleWrap");
    if (wrap) wrap.insertBefore(toc, articleBody);
    toc.querySelectorAll(".toc-item").forEach(function (a) {
      a.addEventListener("click", function (ev) {
        ev.preventDefault();
        var target = document.getElementById(a.getAttribute("data-sec"));
        if (target) {
          target.scrollIntoView({ behavior: "smooth", block: "start" });
          toc.querySelectorAll(".toc-item").forEach(function (x) { x.classList.remove("active"); });
          a.classList.add("active");
          // 用 replaceState 更新 hash，避免触发 hashchange 重渲染
          if (history.replaceState) history.replaceState(null, "", "#" + state.lang + "/" + state.pageId + "/" + a.getAttribute("data-sec"));
        }
      });
    });
  }

  function renderArticle() {
    var pages = currentPages();
    var idx = pages.findIndex(function (p) { return p.id === state.pageId; });
    if (idx < 0) idx = 0;
    var page = pages[idx];
    if (!page) return;

    articleBody.classList.toggle("home-page", page.id === "home");
    var hashParts = (window.location.hash || "").split("/");
    var anchor = hashParts[2];
    articleBody.innerHTML = page.html;
    applyLatestVersion();
    renderToc();

    var prev = idx > 0 ? pages[idx - 1] : null;
    var next = idx < pages.length - 1 ? pages[idx + 1] : null;
    var meta = window.WIKI_META[state.lang];
    pagerLinks.innerHTML =
      (prev ? '<a href="#' + state.lang + "/" + prev.id + '">← ' + meta.prevLabel + ": " + prev.title + "</a>" : "<span></span>") +
      (next ? '<a href="#' + state.lang + "/" + next.id + '">' + meta.nextLabel + ": " + next.title + " →</a>" : "<span></span>");

    articleBody.querySelectorAll(".shot-card").forEach(function (card) {
      card.addEventListener("click", function () {
        var img = card.querySelector("img");
        var cap = card.querySelector("figcaption");
        if (!img) return;
        lightboxImg.src = img.src;
        lightboxImg.alt = img.alt || "";
        lightboxCaption.textContent = cap ? cap.textContent : "";
        lightbox.classList.remove("hidden");
      });
    });

    if (anchor) {
      var target = document.getElementById(anchor);
      if (target) setTimeout(function () { target.scrollIntoView({ block: "start" }); }, 40);
    } else {
      window.scrollTo({ top: 0, behavior: "instant" });
    }
  }

  function renderSearch() {
    var q = state.query.trim().toLowerCase();
    if (!q) {
      searchBanner.classList.add("hidden");
      searchBanner.innerHTML = "";
      return;
    }
    var pages = currentPages();
    var hits = pages.filter(function (p) {
      var plain = (p.title + " " + p.html.replace(/<[^>]+>/g, " ")).toLowerCase();
      return plain.indexOf(q) >= 0;
    });
    var meta = window.WIKI_META[state.lang];
    if (!hits.length) {
      searchBanner.innerHTML = "<strong>" + meta.noSearchHits + "</strong>";
    } else {
      searchBanner.innerHTML =
        "<div style='margin-bottom:6px;font-weight:600'>" + meta.searchHitsTitle + " (" + hits.length + ")</div>" +
        hits.map(function (h) {
          return '<a class="search-hit" href="#' + state.lang + "/" + h.id + '">' + h.icon + " " + h.title + "</a>";
        }).join("");
    }
    searchBanner.classList.remove("hidden");
  }

  function renderAll() {
    renderChrome();
    renderNav();
    renderArticle();
    renderSearch();
  }

  menuToggle.addEventListener("click", function () {
    sidebar.classList.toggle("open");
  });

  langToggle.addEventListener("click", function () {
    setHash(state.lang === "zh" ? "en" : "zh", state.pageId);
  });

  searchInput.addEventListener("input", function () {
    state.query = searchInput.value;
    renderSearch();
  });

  window.addEventListener("hashchange", function () {
    parseHash();
    sidebar.classList.remove("open");
    renderAll();
  });

  lightboxClose.addEventListener("click", function () {
    lightbox.classList.add("hidden");
  });
  lightbox.addEventListener("click", function (ev) {
    if (ev.target === lightbox) lightbox.classList.add("hidden");
  });
  document.addEventListener("click", function (ev) {
    var toggle = ev.target && ev.target.closest ? ev.target.closest(".dl-toggle") : null;
    if (toggle) {
      ev.preventDefault();
      ev.stopPropagation();
      var parent = toggle.closest(".dl-dropdown");
      var wasOpen = parent && parent.classList.contains("open");
      document.querySelectorAll(".dl-dropdown.open").forEach(function (d) { d.classList.remove("open"); });
      if (parent && !wasOpen) parent.classList.add("open");
      return;
    }
    if (!ev.target || !ev.target.closest || !ev.target.closest(".dl-menu")) {
      document.querySelectorAll(".dl-dropdown.open").forEach(function (d) { d.classList.remove("open"); });
    }
  });
  document.addEventListener("keydown", function (ev) {
    if (ev.key === "Escape") {
      lightbox.classList.add("hidden");
      document.querySelectorAll(".dl-dropdown.open").forEach(function (d) { d.classList.remove("open"); });
    }
  });

  parseHash();
  renderAll();
  syncLatestVersion();
})();
