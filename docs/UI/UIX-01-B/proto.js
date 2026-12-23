/* UIX-01-B prototype helpers: icons, shell, demo state bar, toast. Preview only. */
(function (global) {
  var ICONS = {
    sparkles: '<path d="M12 3l1.9 5.1L19 10l-5.1 1.9L12 17l-1.9-5.1L5 10l5.1-1.9L12 3z"/><path d="M19 15l.8 2.2L22 18l-2.2.8L19 21l-.8-2.2L16 18l2.2-.8L19 15z"/>',
    home: '<path d="M3 10.5L12 3l9 7.5"/><path d="M5 9.5V21h14V9.5"/><path d="M9.5 21v-6h5v6"/>',
    book: '<path d="M4 5.5A2.5 2.5 0 016.5 3H20v15H6.5A2.5 2.5 0 004 20.5z"/><path d="M4 20.5A2.5 2.5 0 016.5 18H20v3H6.5A2.5 2.5 0 014 20.5z"/>',
    bookmark: '<path d="M6 3h12v18l-6-4-6 4z"/>',
    chat: '<path d="M21 12a8 8 0 01-11.6 7.1L4 21l1.9-5.4A8 8 0 1121 12z"/><path d="M8 11h.01M12 11h.01M16 11h.01"/>',
    clipboard: '<rect x="6" y="4" width="12" height="17" rx="2"/><path d="M9 4V3h6v1"/><path d="M9 10h6M9 14h6M9 18h4"/>',
    file: '<path d="M14 3H7a2 2 0 00-2 2v14a2 2 0 002 2h10a2 2 0 002-2V8z"/><path d="M14 3v5h5"/><path d="M9 13h6M9 17h4"/>',
    chart: '<path d="M5 20V10M12 20V4M19 20v-7"/>',
    help: '<circle cx="12" cy="12" r="9"/><path d="M9.5 9.5a2.5 2.5 0 115 0c0 1.5-1.5 2-2.5 3"/><path d="M12 17h.01"/>',
    shield: '<path d="M12 3l8 3v6c0 5-3.5 8-8 9-4.5-1-8-4-8-9V6z"/>',
    collapse: '<path d="M15 6l-6 6 6 6"/>',
    expand: '<path d="M9 6l6 6-6 6"/>',
    'arrow-left': '<path d="M19 12H5M11 6l-6 6 6 6"/>',
    'arrow-right': '<path d="M5 12h14M13 6l6 6-6 6"/>',
    check: '<path d="M5 13l4 4L19 7"/>',
    clock: '<circle cx="12" cy="12" r="9"/><path d="M12 7v5l3 2"/>',
    upload: '<path d="M7 16a4 4 0 01-.9-7.9A5 5 0 0115.9 6 5 5 0 0116 16"/><path d="M9 19l3 3 3-3M12 22V10"/>',
    download: '<path d="M12 3v12M7 10l5 5 5-5M5 21h14"/>',
    print: '<path d="M7 8V3h10v5"/><rect x="5" y="8" width="14" height="9" rx="2"/><path d="M7 14h10v7H7z"/>',
    x: '<path d="M6 6l12 12M18 6L6 18"/>',
    alert: '<path d="M12 9v4M12 17h.01"/><path d="M10.3 4.2L2.6 17.5A2 2 0 004.3 20.5h15.4a2 2 0 001.7-3L13.7 4.2a2 2 0 00-3.4 0z"/>',
    info: '<circle cx="12" cy="12" r="9"/><path d="M12 11v5M12 8h.01"/>',
    'chevron-down': '<path d="M6 9l6 6 6-6"/>',
    'chevron-right': '<path d="M9 6l6 6-6 6"/>',
    'chevron-left': '<path d="M15 6l-6 6 6 6"/>',
    mic: '<rect x="9" y="3" width="6" height="11" rx="3"/>',
    bolt: '<path d="M13 2L4 14h7l-1 8 9-12h-7z"/>',
    target: '<circle cx="12" cy="12" r="9"/><circle cx="12" cy="12" r="5"/><circle cx="12" cy="12" r="1.5"/>',
    code: '<path d="M8 8l-4 4 4 4M16 8l4 4-4 4M13 5l-2 14"/>',
    briefcase: '<rect x="3" y="7" width="18" height="13" rx="2"/><path d="M9 7V5a2 2 0 012-2h2a2 2 0 012 2v2M3 13h18"/>',
    send: '<path d="M22 2L11 13"/><path d="M22 2l-7 20-4-9-9-4z"/>',
    play: '<path d="M7 4l12 8-12 8z"/>',
    refresh: '<path d="M4 4v5h5M20 20v-5h-5"/><path d="M20 9a8 8 0 00-14.5-3M4 15a8 8 0 0014.5 3"/>',
    lock: '<rect x="5" y="11" width="14" height="10" rx="2"/><path d="M8 11V8a4 4 0 018 0v3"/>'
  };

  function icon(name, cls) {
    var body = ICONS[name] || ICONS.info;
    return '<svg class="ico ' + (cls || '') + '" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true">' + body + '</svg>';
  }

  var NAV = [
    { label: '工作台', items: [{ key: 'dashboard', label: '首页', icon: 'home' }] },
    { label: '学习提升', items: [{ key: 'practice', label: '题库练习', icon: 'book' }, { key: 'mistakes', label: '错题本', icon: 'bookmark' }] },
    { label: '面试训练', items: [{ key: 'setup', label: 'AI 模拟面试', icon: 'chat' }, { key: 'reports', label: '面试记录', icon: 'clipboard' }] },
    { label: '求职准备', items: [{ key: 'resume', label: '简历优化', icon: 'file' }] },
    { label: '个人成长', items: [{ key: 'overview', label: '学习概览', icon: 'chart' }] }
  ];

  function sidebarHtml(active) {
    var groups = NAV.map(function (g) {
      return '<div class="side-group"><div class="group-label">' + g.label + '</div>' + g.items.map(function (it) {
        var on = it.key === active;
        return '<button type="button" class="side-item' + (on ? ' active' : '') + '" data-nav="' + it.label + '" title="' + it.label + '">' + icon(it.icon) + '<span class="item-label">' + it.label + '</span></button>';
      }).join('') + '</div>';
    }).join('');
    return '<aside class="sidebar" aria-label="主导航（A 侧外壳示意）">' +
      '<div class="side-logo"><span class="mark">' + icon('sparkles') + '</span><span class="name">面试达人</span></div>' +
      groups +
      '<div class="side-foot">' +
      '<button type="button" class="side-item" data-nav="帮助与反馈">' + icon('help') + '<span class="item-label">帮助与反馈</span></button>' +
      '<button type="button" class="side-user" data-nav="用户账户"><span class="avatar">文</span><span class="side-user-text"><b>文杰</b><span>普通用户 · 连续 8 天</span></span></button>' +
      '</div></aside>';
  }

  function mobileTopbarHtml() {
    return '<div class="m-topbar"><div class="brand">' + icon('sparkles') + '<span>面试达人</span></div><span class="avatar">文</span></div>';
  }

  function bottomNavHtml(active) {
    var items = [
      { k: 'dashboard', label: '首页', icon: 'home' },
      { k: 'practice', label: '学习', icon: 'book' },
      { k: 'setup', label: '面试', icon: 'chat', match: ['setup', 'reports'] },
      { k: 'resume', label: '求职', icon: 'file' },
      { k: 'overview', label: '我的', icon: 'chart' }
    ];
    return '<nav class="bottom-nav" aria-label="移动端底部导航">' + items.map(function (it) {
      var on = active === it.k || (it.match && it.match.indexOf(active) >= 0);
      return '<a href="javascript:void(0)" class="' + (on ? 'active' : '') + '" data-nav="' + it.label + '">' + icon(it.icon) + '<span>' + it.label + '</span></a>';
    }).join('') + '</nav>';
  }

  function mountShell(active, opts) {
    opts = opts || {};
    var side = document.getElementById('shell-sidebar');
    if (side && opts.sidebar !== false) side.outerHTML = sidebarHtml(active);
    var top = document.getElementById('shell-topbar');
    if (top && opts.topbar !== false) top.outerHTML = mobileTopbarHtml();
    var nav = document.getElementById('shell-bottomnav');
    if (nav) nav.outerHTML = bottomNavHtml(active);
    document.body.classList.toggle('has-bottom-nav', opts.bottomNav !== false);
    document.body.classList.toggle('no-bottom-nav', opts.bottomNav === false);
    document.querySelectorAll('[data-nav]').forEach(function (el) {
      el.addEventListener('click', function () {
        toast('「' + el.getAttribute('data-nav') + '」由 A 侧外壳或对应页面负责（原型中不跳转）');
      });
    });
  }

  var toastTimer = null;
  function toast(text) {
    var el = document.querySelector('.toast');
    if (!el) { el = document.createElement('div'); el.className = 'toast'; el.setAttribute('role', 'status'); document.body.appendChild(el); }
    el.textContent = text;
    el.classList.add('show');
    clearTimeout(toastTimer);
    toastTimer = setTimeout(function () { el.classList.remove('show'); }, 2200);
  }

  /* Demo state bar: states = [{id,label}], onChange(id) */
  function initDemo(states, onChange) {
    var params = new URLSearchParams(location.search);
    var initial = params.get('state') || states[0].id;
    if (params.get('demo') === '0') document.body.classList.add('no-demo');
    var bar = document.createElement('div');
    bar.className = 'demo-bar';
    bar.setAttribute('role', 'group');
    bar.setAttribute('aria-label', '原型状态切换（仅演示用）');
    bar.innerHTML = '<span class="label">原型状态</span>' + states.map(function (s) {
      return '<button type="button" data-demo-state="' + s.id + '">' + s.label + '</button>';
    }).join('');
    document.body.appendChild(bar);
    function apply(id) {
      if (!states.some(function (s) { return s.id === id; })) id = states[0].id;
      document.body.setAttribute('data-state', id);
      bar.querySelectorAll('button').forEach(function (b) { b.classList.toggle('on', b.getAttribute('data-demo-state') === id); });
      if (onChange) onChange(id);
    }
    bar.addEventListener('click', function (e) {
      var b = e.target.closest('[data-demo-state]');
      if (b) apply(b.getAttribute('data-demo-state'));
    });
    apply(initial);
    return { apply: apply };
  }

  function qs(sel, root) { return (root || document).querySelector(sel); }
  function qsa(sel, root) { return Array.prototype.slice.call((root || document).querySelectorAll(sel)); }

  /* "Step" buttons (stepper) for B01/B04: sets body data-step and optional state callback */
  function initToggleGroup(rootSel, itemSel, activeAttr, onChange) {
    var root = qs(rootSel);
    if (!root) return;
    root.addEventListener('click', function (e) {
      var item = e.target.closest(itemSel);
      if (!item) return;
      qsa(itemSel, root).forEach(function (el) { el.classList.toggle('on', el === item); });
      if (onChange) onChange(item, item.getAttribute(activeAttr));
    });
  }

  global.Proto = { icon: icon, mountShell: mountShell, toast: toast, initDemo: initDemo, qs: qs, qsa: qsa };
})(window);
