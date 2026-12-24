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
  var ICONS = {
    extension: '<svg viewBox="0 0 24 24" aria-hidden="true"><path d="M9.5 4.5h3a1.5 1.5 0 0 1 1.5 1.5v1h1.5a1.5 1.5 0 0 1 1.5 1.5v3h-1a1.5 1.5 0 0 0 0 3h1v3a1.5 1.5 0 0 1-1.5 1.5H6.5A1.5 1.5 0 0 1 5 18v-3h1a1.5 1.5 0 0 0 0-3H5V8.5A1.5 1.5 0 0 1 6.5 7H8.5V6a1.5 1.5 0 0 1 1-1.5Z"/></svg>',
    service: '<svg viewBox="0 0 24 24" aria-hidden="true"><path d="M12 3.5 19 7v10l-7 3.5L5 17V7l7-3.5Z"/><path d="m5 7 7 3.5L19 7M12 10.5v10"/></svg>'
  };

  var repoUrl = new URL('repo.json', window.location.href).href;
  var repoUrlEl = document.getElementById('repo-url');
  var copyButton = document.getElementById('copy-url');
  var copyLabel = document.getElementById('copy-label');
  var copyStatus = document.getElementById('copy-status');
  var catalogCount = document.getElementById('catalog-count');
  var catalogList = document.getElementById('catalog-list');
  var listLimit = document.getElementById('list-limit');
  var search = document.getElementById('search');
  var filterButtons = Array.prototype.slice.call(document.querySelectorAll('.filter'));

  var allAddons = [];
  var activeFilter = 'all';
  var query = '';
  var copyTimer = 0;

  repoUrlEl.textContent = repoUrl.replace(/^https?:\/\//, '');
  copyButton.disabled = false;

  copyButton.addEventListener('click', function () {
    copyText(repoUrl).then(function () {
      copyLabel.textContent = 'Copied';
      copyStatus.textContent = 'Repository URL copied';
      window.clearTimeout(copyTimer);
      copyTimer = window.setTimeout(function () {
        copyLabel.textContent = 'Copy';
      }, 1600);
    }).catch(function () {
      copyLabel.textContent = 'Select';
      copyStatus.textContent = 'Could not copy automatically. Select the URL and copy it.';
      selectText(repoUrlEl);
    });
  });

  search.addEventListener('input', function () {
    query = search.value.trim().toLowerCase();
    render();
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
    fetchJson(repoUrl).then(function (root) {
      if (root && root.schema === 2 && Array.isArray(root.shards)) {
        return Promise.all(root.shards.map(function (shard) {
          return fetchJson(new URL(shard, repoUrl).href);
        })).then(function (shards) {
          return shards.reduce(function (addons, shard) {
            return addons.concat(Array.isArray(shard.addons) ? shard.addons : []);
          }, []);
        });
      }
      return Array.isArray(root.addons) ? root.addons : [];
    }).then(function (addons) {
      allAddons = addons.filter(function (addon) {
        return addon && addon.id && Array.isArray(addon.versions) && addon.versions.length > 0;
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
      search.disabled = false;
      filterButtons.forEach(function (button) { button.disabled = false; });
      render();
    }).catch(function (error) {
      catalogList.setAttribute('aria-busy', 'false');
      catalogList.innerHTML = '';
      var note = document.createElement('p');
      note.className = 'state-note';
      note.setAttribute('role', 'alert');
      note.textContent = 'Could not load add-ons (' + error.message + ').';
      catalogList.appendChild(note);
      catalogCount.textContent = 'Unavailable';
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

    catalogCount.textContent = String(allAddons.length);
    catalogList.setAttribute('aria-busy', 'false');
    catalogList.innerHTML = '';

    if (filtered.length === 0) {
      var empty = document.createElement('p');
      empty.className = 'state-note';
      empty.textContent = allAddons.length === 0 ? 'No add-ons yet.' : 'Nothing matches that search.';
      catalogList.appendChild(empty);
      listLimit.hidden = true;
      return;
    }

    var fragment = document.createDocumentFragment();
    filtered.slice(0, MAX_VISIBLE).forEach(function (addon) {
      fragment.appendChild(renderEntry(addon));
    });
    catalogList.appendChild(fragment);

    if (filtered.length > MAX_VISIBLE) {
      listLimit.hidden = false;
      listLimit.textContent = 'Showing ' + MAX_VISIBLE + ' of ' + filtered.length + '. Search to narrow the list.';
    } else {
      listLimit.hidden = true;
    }
  }

  function renderEntry(addon) {
    var article = document.createElement('article');
    article.className = 'entry';

    var isService = addon.type === 'service';
    var icon = document.createElement('div');
    icon.className = 'entry-icon' + (isService ? ' is-service' : '');
    icon.innerHTML = isService ? ICONS.service : ICONS.extension;
    article.appendChild(icon);

    var body = document.createElement('div');
    var title = document.createElement('h3');
    title.textContent = addon.name || addon.id;
    body.appendChild(title);

    if (addon.description) {
      var desc = document.createElement('p');
      desc.className = 'entry-desc';
      desc.textContent = addon.description;
      body.appendChild(desc);
    }

    var meta = document.createElement('p');
    meta.className = 'entry-meta';
    appendMeta(meta, isService ? 'Service' : 'Extension');
    appendMeta(meta, 'v' + (addon._latest.version || '?'));

    var permissions = Array.isArray(addon._latest.permissions) ? addon._latest.permissions : [];
    if (permissions.length) {
      appendMeta(meta, permissions.map(permissionLabel).join(', '));
    }
    body.appendChild(meta);
    article.appendChild(body);

    var actions = document.createElement('div');
    actions.className = 'entry-actions';

    if (addon._latest.url) {
      var download = document.createElement('a');
      download.className = 'download';
      download.href = addon._latest.url;
      download.textContent = 'Download';
      download.setAttribute('aria-label', 'Download ' + (addon.name || addon.id) + ' version ' + (addon._latest.version || ''));
      actions.appendChild(download);
    }

    if (addon.source) {
      var source = document.createElement('a');
      source.className = 'source-link';
      source.href = addon.source;
      source.textContent = 'Source';
      source.setAttribute('aria-label', 'Source for ' + (addon.name || addon.id));
      actions.appendChild(source);
    }

    article.appendChild(actions);
    return article;
  }

  function appendMeta(parent, text) {
    var span = document.createElement('span');
    span.textContent = text;
    parent.appendChild(span);
  }

  function permissionLabel(permission) {
    return PERMISSION_LABELS[permission] || permission;
  }
})();
