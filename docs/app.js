(function () {
  var RELEASE_TAG = "tarmaczero-latest";
  var APK_ASSET = "tarmaczero.apk";

  var body = document.body;
  var configuredRepo = (body.getAttribute("data-repo") || "").trim();
  var configuredVersion = (body.getAttribute("data-version") || "").trim();

  function inferRepoFromPagesHost() {
    var host = window.location.hostname || "";
    if (!host.endsWith(".github.io")) {
      return "";
    }
    var owner = host.slice(0, -".github.io".length);
    var parts = (window.location.pathname || "/").split("/").filter(Boolean);
    if (!owner || parts.length === 0) {
      return "";
    }
    return owner + "/" + parts[0];
  }

  var repo = configuredRepo && configuredRepo.indexOf("__GITHUB_REPO__") === -1
    ? configuredRepo
    : inferRepoFromPagesHost();

  var directUrl = repo
    ? "https://github.com/" + repo + "/releases/download/" + RELEASE_TAG + "/" + APK_ASSET
    : "";
  var releaseUrl = repo
    ? "https://github.com/" + repo + "/releases/tag/" + RELEASE_TAG
    : "";
  var repoUrl = repo ? "https://github.com/" + repo : "";

  if (configuredVersion && configuredVersion.indexOf("__APP_VERSION__") !== -1) {
    var verEl = document.querySelector('[data-role="version-label"]');
    if (verEl) {
      verEl.textContent = "0.2.3.2 (Beta)";
    }
  }

  function applyDownloadFallback() {
    if (!directUrl) {
      return;
    }
    document.querySelectorAll('[data-role="direct-download"]').forEach(function (el) {
      el.setAttribute("href", directUrl);
      el.removeAttribute("download");
    });
  }

  if (directUrl) {
    document.querySelectorAll('[data-role="direct-download"]').forEach(function (el) {
      el.setAttribute("data-fallback-href", directUrl);
    });
    if (window.fetch && (window.location.protocol === "http:" || window.location.protocol === "https:")) {
      fetch("./tarmaczero.apk", { method: "HEAD" })
        .then(function (res) {
          var ct = (res.headers.get("content-type") || "").toLowerCase();
          if (!res.ok || ct.indexOf("text/html") !== -1) {
            applyDownloadFallback();
          }
        })
        .catch(function () {
          applyDownloadFallback();
        });
    } else {
      applyDownloadFallback();
    }
  }
  if (releaseUrl) {
    document.querySelectorAll('[data-role="release-page"]').forEach(function (el) {
      el.setAttribute("href", releaseUrl);
    });
  }
  if (repoUrl) {
    document.querySelectorAll('[data-role="repo-page"]').forEach(function (el) {
      el.setAttribute("href", repoUrl);
    });
  }

  var copyBtn = document.getElementById("copy-link-btn");
  var releaseMeta = document.getElementById("release-meta");
  if (copyBtn && directUrl && navigator.clipboard && window.isSecureContext) {
    copyBtn.hidden = false;
    copyBtn.addEventListener("click", function () {
      navigator.clipboard.writeText(directUrl).then(function () {
        var original = copyBtn.textContent;
        copyBtn.textContent = "Link Copied";
        copyBtn.disabled = true;
        window.setTimeout(function () {
          copyBtn.textContent = original;
          copyBtn.disabled = false;
        }, 1800);
      }).catch(function () {
        if (releaseMeta) {
          releaseMeta.textContent = "Direct URL: " + directUrl;
        }
      });
    });
  }

  function formatBytes(bytes) {
    if (typeof bytes !== "number" || !isFinite(bytes) || bytes <= 0) {
      return "";
    }
    var mb = bytes / (1024 * 1024);
    if (mb >= 1) {
      return mb.toFixed(2) + " MB";
    }
    return Math.round(bytes / 1024) + " KB";
  }

  if (!repo || !window.fetch) {
    return;
  }

  fetch("https://api.github.com/repos/" + repo + "/releases/tags/" + RELEASE_TAG, {
    headers: { Accept: "application/vnd.github+json" }
  })
    .then(function (res) {
      if (!res.ok) {
        return null;
      }
      return res.json();
    })
    .then(function (data) {
      if (!data || !Array.isArray(data.assets)) {
        return;
      }
      var asset = data.assets.find(function (item) {
        return item && item.name === APK_ASSET;
      });
      if (!asset) {
        return;
      }
      var sizeLabel = formatBytes(asset.size);
      var updatedLabel = "";
      if (typeof asset.updated_at === "string" && asset.updated_at.length >= 10) {
        updatedLabel = asset.updated_at.slice(0, 10);
      }
      var parts = ["Asset: " + APK_ASSET];
      if (sizeLabel) {
        parts.push(sizeLabel);
      }
      if (updatedLabel) {
        parts.push("Updated " + updatedLabel);
      }
      if (releaseMeta) {
        releaseMeta.textContent = parts.join("  |  ");
      }
      var liveNote = document.getElementById("live-size-note");
      if (liveNote && sizeLabel) {
        liveNote.hidden = false;
        liveNote.textContent = "Latest published build size: " + sizeLabel + (updatedLabel ? " (updated " + updatedLabel + ")" : "");
      }
    })
    .catch(function () {
      // Keep static fallback metadata when offline or rate-limited.
    });
})();
