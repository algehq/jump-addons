(function () {
  'use strict';

  var MAX_VISIBLE = 200;
  var PERMISSION_LABELS = {
    storage: 'Storage',
    ui: 'Toasts & UI',
    clipboard: 'Clipboard',
    tabs: 'Tabs',
    'browser.control': 'Browser control',
    settings: 'Settings',
    network: 'Network',
    'page.scripts': 'Page scripts'
  };

  var repoUrl = new URL('repo.json', window.location.href).href;
  var root = document.documentElement;
  var repoUrlEl = document.getElementById('repo-url');
  var copyButton = document.getElementById('copy-url');
  var copyLabel = document.getElementById('copy-label');
  var copyStatus = document.getElementById('copy-status');
  var openRepo = document.getElementById('open-repo');
  var search = document.getElementById('search');
  var searchClear = document.getElementById('search-clear');
  var resultCount = document.getElementById('result-count');
  var catalogGrid = document.getElementById('catalog-grid');
  var listLimit = document.getElementById('list-limit');
  var statTotal = document.getElementById('stat-total');
  var statExt = document.getElementById('stat-ext');
  var statSvc = document.getElementById('stat-svc');
  var themeToggle = document.getElementById('theme-toggle');
  var filterButtons = Array.prototype.slice.call(document.querySelectorAll('.tab'));

  var allAddons = [];
  var activeFilter = 'all';
  var query = '';
  var copyTimer = 0;

  repoUrlEl.textContent = repoUrl.replace(/^https?:\/\//, '');
  if (openRepo) {
    openRepo.href = 'jump://addons/repo?url=' + encodeURIComponent(repoUrl);
  }

  initTheme();

  copyButton.addEventListener('click', function () {
    copyText(repoUrl).then(function () {
      copyButton.classList.add('is-copied');
      copyLabel.textContent = 'Copied';
      copyStatus.textContent = 'Repository URL copied';
      window.clearTimeout(copyTimer);
      copyTimer = window.setTimeout(function () {
        copyButton.classList.remove('is-copied');
        copyLabel.textContent = 'Copy';
      }, 1800);
    }).catch(function () {
      copyStatus.textContent = 'Could not copy automatically. Select the URL and copy it.';
      selectText(repoUrlEl);
    });
  });

  search.addEventListener('input', function () {
    query = search.value.trim().toLowerCase();
    searchClear.hidden = search.value.length === 0;
    render();
  });

  searchClear.addEventListener('click', function () {
    search.value = '';
    query = '';
    searchClear.hidden = true;
    search.focus();
    render();
  });

  document.addEventListener('keydown', function (event) {
    var target = event.target;
    var typing = target && (target.tagName === 'INPUT' || target.tagName === 'TEXTAREA' || target.isContentEditable);
    if (event.key === '/' && !typing && !event.metaKey && !event.ctrlKey && !event.altKey) {
      event.preventDefault();
      search.focus();
    } else if (event.key === 'Escape' && document.activeElement === search && search.value) {
      search.value = '';
      query = '';
      searchClear.hidden = true;
      render();
    }
  });

  filterButtons.forEach(function (button) {
    button.addEventListener('click', function () {
      activeFilter = button.getAttribute('data-filter') || 'all';
      filterButtons.forEach(function (candidate) {
        candidate.setAttribute('aria-pressed', candidate === button ? 'true' : 'false');
      });
      render();
    });
  });

  loadCatalog();

  function initTheme() {
    var current = root.getAttribute('data-theme') === 'dark' ? 'dark' : 'light';
    updateThemeButton(current);
    themeToggle.addEventListener('click', function () {
      current = current === 'dark' ? 'light' : 'dark';
      root.setAttribute('data-theme', current);
      try {
        localStorage.setItem('jump-addons-theme', current);
      } catch (ignored) {
        // Theme still applies for this page view.
      }
      updateThemeButton(current);
    });
  }

  function updateThemeButton(theme) {
    var next = theme === 'dark' ? 'light' : 'dark';
    themeToggle.setAttribute('aria-label', 'Switch to ' + next + ' theme');
    themeToggle.setAttribute('title', 'Switch to ' + next + ' theme');
  }

  function copyText(text) {
    if (navigator.clipboard && window.isSecureContext) {
      return navigator.clipboard.writeText(text);
    }
    return new Promise(function (resolve, reject) {
      var area = document.createElement('textarea');
      area.value = text;
      area.setAttribute('readonly', '');
      area.style.position = 'fixed';
      area.style.opacity = '0';
      document.body.appendChild(area);
      area.select();
      try {
        if (document.execCommand('copy')) resolve();
        else reject(new Error('copy failed'));
      } catch (error) {
        reject(error);
      } finally {
        document.body.removeChild(area);
      }
    });
  }

  function selectText(node) {
    try {
      var range = document.createRange();
      range.selectNodeContents(node);
      var selection = window.getSelection();
      selection.removeAllRanges();
      selection.addRange(range);
    } catch (ignored) {
      // Selection is a convenience fallback only.
    }
  }

  function fetchJson(url) {
    return fetch(url, { cache: 'no-store' }).then(function (response) {
      if (!response.ok) throw new Error('HTTP ' + response.status);
      return response.json();
    });
  }

  function loadCatalog() {
    fetchJson(repoUrl).then(function (catalog) {
      if (catalog && catalog.schema === 2 && Array.isArray(catalog.shards)) {
        return Promise.all(catalog.shards.map(function (shard) {
          return fetchJson(new URL(shard, repoUrl).href);
        })).then(function (shards) {
          return shards.reduce(function (addons, shard) {
            return addons.concat(Array.isArray(shard.addons) ? shard.addons : []);
          }, []);
        });
      }
      return Array.isArray(catalog.addons) ? catalog.addons : [];
    }).then(function (addons) {
      allAddons = addons.filter(function (addon) {
        return addon && addon.id && Array.isArray(addon.versions) && addon.versions.length > 0;
      }).sort(function (a, b) {
        return String(a.name || a.id).localeCompare(String(b.name || b.id));
      });
      allAddons.forEach(function (addon) {
        addon._latest = latestVersion(addon.versions);
        addon._search = [
          addon.name,
          addon.id,
          addon.description,
          addon.type,
          (addon.permissions || []).join(' '),
          (addon._latest.permissions || []).join(' ')
        ].join(' ').toLowerCase();
      });
      var extensions = allAddons.filter(function (addon) { return addon.type === 'extension'; }).length;
      statTotal.textContent = String(allAddons.length);
      statExt.textContent = String(extensions);
      statSvc.textContent = String(allAddons.length - extensions);
      search.disabled = false;
      filterButtons.forEach(function (button) { button.disabled = false; });
      render();
    }).catch(function (error) {
      catalogGrid.setAttribute('aria-busy', 'false');
      catalogGrid.innerHTML = '';
      var note = document.createElement('p');
      note.className = 'state-note';
      note.setAttribute('role', 'alert');
      note.textContent = 'Could not load add-ons (' + error.message + ').';
      catalogGrid.appendChild(note);
      resultCount.textContent = '';
    });
  }

  function latestVersion(versions) {
    return versions.reduce(function (best, version) {
      if (!best || Number(version.versionCode || 0) > Number(best.versionCode || 0)) return version;
      return best;
    }, null) || {};
  }

  function render() {
    var filtered = allAddons.filter(function (addon) {
      if (activeFilter !== 'all' && addon.type !== activeFilter) return false;
      return !query || addon._search.indexOf(query) !== -1;
    });

    resultCount.textContent = filtered.length === allAddons.length
      ? allAddons.length + (allAddons.length === 1 ? ' add-on' : ' add-ons')
      : filtered.length + ' of ' + allAddons.length;
    catalogGrid.setAttribute('aria-busy', 'false');
    catalogGrid.innerHTML = '';

    if (filtered.length === 0) {
      var empty = document.createElement('p');
      empty.className = 'state-note';
      empty.textContent = allAddons.length === 0 ? 'No add-ons published yet.' : 'No add-ons match your search.';
      catalogGrid.appendChild(empty);
      listLimit.hidden = true;
      return;
    }

    var fragment = document.createDocumentFragment();
    filtered.slice(0, MAX_VISIBLE).forEach(function (addon) {
      fragment.appendChild(renderCard(addon));
    });
    catalogGrid.appendChild(fragment);

    if (filtered.length > MAX_VISIBLE) {
      listLimit.hidden = false;
      listLimit.textContent = 'Showing ' + MAX_VISIBLE + ' of ' + filtered.length + '. Search to narrow the list.';
    } else {
      listLimit.hidden = true;
    }
  }

  function renderCard(addon) {
    var isService = addon.type === 'service';
    var article = document.createElement('article');
    article.className = 'card';

    var top = document.createElement('div');
    top.className = 'card-top';

    var icon = document.createElement('div');
    icon.className = 'card-icon' + (isService ? ' is-service' : '');
    icon.innerHTML = '<svg aria-hidden="true"><use href="#icon-' + (isService ? 'service' : 'extension') + '"/></svg>';
    top.appendChild(icon);

    var titleWrap = document.createElement('div');
    titleWrap.className = 'card-title';
    var title = document.createElement('h3');
    title.textContent = addon.name || addon.id;
    titleWrap.appendChild(title);
    var sub = document.createElement('p');
    sub.textContent = (isService ? 'Service' : 'Extension') + ' · v' + (addon._latest.version || '?');
    titleWrap.appendChild(sub);
    top.appendChild(titleWrap);

    article.appendChild(top);

    if (addon.description) {
      var desc = document.createElement('p');
      desc.className = 'card-desc';
      desc.textContent = addon.description;
      article.appendChild(desc);
    }

    var foot = document.createElement('div');
    foot.className = 'card-foot';

    var permissions = Array.isArray(addon._latest.permissions) ? addon._latest.permissions : [];
    var permissionWrap = document.createElement('div');
    permissionWrap.className = 'permissions';
    if (permissions.length) {
      permissions.forEach(function (permission) {
        var chip = document.createElement('span');
        chip.className = 'permission';
        chip.textContent = permissionLabel(permission);
        permissionWrap.appendChild(chip);
      });
    } else {
      var none = document.createElement('span');
      none.className = 'permission is-empty';
      none.textContent = 'No host permissions';
      permissionWrap.appendChild(none);
    }
    foot.appendChild(permissionWrap);

    if (addon.source) {
      var source = document.createElement('a');
      source.className = 'card-source';
      source.href = addon.source;
      source.setAttribute('aria-label', 'Source for ' + (addon.name || addon.id));
      source.innerHTML = '<span>Source</span><svg aria-hidden="true"><use href="#icon-arrow"/></svg>';
      foot.appendChild(source);
    }
    article.appendChild(foot);

    var actions = document.createElement('div');
    actions.className = 'card-actions';

    var install = document.createElement('a');
    install.className = 'install-button android-only';
    install.href = 'jump://addons/install?repo=' + encodeURIComponent(repoUrl)
      + '&id=' + encodeURIComponent(addon.id);
    install.setAttribute('aria-label', 'Install ' + (addon.name || addon.id) + ' in Jump');
    install.innerHTML = '<span>Install in Jump</span>';
    actions.appendChild(install);

    if (addon._latest.url) {
      var download = document.createElement('a');
      download.className = 'download-link';
      download.href = addon._latest.url;
      download.setAttribute('download', '');
      download.setAttribute('aria-label', 'Download ' + (addon.name || addon.id) + ' ' + (isService ? 'APK' : 'ZIP') + ' manually');
      download.innerHTML = '<svg aria-hidden="true"><use href="#icon-download"/></svg><span>Download ' + (isService ? 'APK' : 'ZIP') + '</span>';
      actions.appendChild(download);
    }
    article.appendChild(actions);
    return article;
  }

  function permissionLabel(permission) {
    return PERMISSION_LABELS[permission] || permission;
  }
})();
