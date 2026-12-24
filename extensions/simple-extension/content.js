(function () {
  if (window.__jumpSampleAddonMounted) return;
  window.__jumpSampleAddonMounted = true;

  function mount() {
    if (!document.body || document.getElementById('jump-sample-addon')) return;
    var root = document.createElement('div');
    root.id = 'jump-sample-addon';

    var toggle = document.createElement('button');
    toggle.id = 'jump-sample-toggle';
    toggle.type = 'button';
    toggle.textContent = 'Jump addon';
    toggle.setAttribute('aria-label', 'Toggle Jump addon info panel');

    var panel = document.createElement('div');
    panel.id = 'jump-sample-panel';
    panel.hidden = true;

    toggle.addEventListener('click', function () {
      if (panel.hidden) {
        var title = document.title || '(untitled)';
        var words = (document.body.innerText || '').trim().split(/\s+/).filter(Boolean).length;
        panel.textContent = '';
        var t = document.createElement('div');
        t.className = 'jump-sample-title';
        t.textContent = title;
        var u = document.createElement('div');
        u.className = 'jump-sample-url';
        u.textContent = location.href;
        var m = document.createElement('div');
        m.className = 'jump-sample-meta';
        m.textContent = words + ' words on this page';
        panel.appendChild(t);
        panel.appendChild(u);
        panel.appendChild(m);
      }
      panel.hidden = !panel.hidden;
    });

    root.appendChild(toggle);
    root.appendChild(panel);
    document.body.appendChild(root);
  }

  if (document.readyState === 'loading') {
    document.addEventListener('DOMContentLoaded', mount, { once: true });
  } else {
    mount();
  }
})();
