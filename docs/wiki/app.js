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
    var topV8T = document.getElementById("topDlV8T");
    var topV8D = document.getElementById("topDlV8D");
    var topV7T = document.getElementById("topDlV7T");
    var topV7D = document.getElementById("topDlV7D");
    var topLegT = document.getElementById("topDlLegacyT");
    var topLegD = document.getElementById("topDlLegacyD");
    if (topUniT) topUniT.textContent = isEn ? "Universal APK (Recommended)" : "通用版 APK（推荐）";
    if (topUniD) topUniD.textContent = isEn ? "Android 7.0+ · arm64-v8a & armeabi-v7a" : "Android 7.0+ · 兼容 64 位与 32 位设备";
    if (topV8T) topV8T.textContent = isEn ? "TV / Box 64-bit (arm64-v8a)" : "电视 / 盒子 64 位 (arm64-v8a)";
    if (topV8D) topV8D.textContent = isEn ? "Android 7.0+ · Modern 64-bit TV & boxes" : "Android 7.0+ · 新款智能电视与主流 64 位盒子";
    if (topV7T) topV7T.textContent = isEn ? "Legacy Box 32-bit (armeabi-v7a)" : "老盒子 32 位 (armeabi-v7a)";
    if (topV7D) topV7D.textContent = isEn ? "Android 7.0+ · Classic 32-bit TV boxes" : "Android 7.0+ · 经典 32 位广电 / 运营商机顶盒";
    if (topLegT) topLegT.textContent = isEn ? "Android 4.2–6.0 Legacy APK" : "Android 4.2 ~ 6.0 老设备兼容版";
    if (topLegD) topLegD.textContent = isEn ? "Lightweight APK for Android 4.2–6.0 (API 17+)" : "轻量兼容包 · 适用于 Android 4.2 ~ 6.0 老盒子";
    applyLatestVersion();
  }

  function applyLatestVersion() {
    if (!latestVersion) return;
    if (versionPill) versionPill.textContent = latestVersion + " Wiki";
    articleBody.querySelectorAll('[data-latest-version="badge"]').forEach(function (el) {
      el.textContent = state.lang === "zh" ? ("最新版本 " + latestVersion) : ("Latest " + latestVersion);
    });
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

  function renderNav() {
    var pages = currentPages();
    if (!pages.some(function (p) { return p.id === state.pageId; }) && pages.length) {
      state.pageId = pages[0].id;
    }
    nav.innerHTML = pages
      .map(function (p) {
        var cls = p.id === state.pageId ? "nav-item active" : "nav-item";
        return '<a class="' + cls + '" href="#' + state.lang + "/" + p.id + '"><span>' + p.icon + '</span><span>' + p.title + "</span></a>";
      })
      .join("");
  }

  function renderArticle() {
    var pages = currentPages();
    var idx = pages.findIndex(function (p) { return p.id === state.pageId; });
    if (idx < 0) idx = 0;
    var page = pages[idx];
    if (!page) return;

    articleBody.classList.toggle("home-page", page.id === "home");
    articleBody.innerHTML = page.html;
    applyLatestVersion();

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

    window.scrollTo({ top: 0, behavior: "smooth" });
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
        hits
          .map(function (h) {
            return '<a class="search-hit" href="#' + state.lang + "/" + h.id + '">' + h.icon + " " + h.title + "</a>";
          })
          .join("");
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
    var nextLang = state.lang === "zh" ? "en" : "zh";
    setHash(nextLang, state.pageId);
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
