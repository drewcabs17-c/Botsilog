'use strict';
/* Botsilog shop + staff admin. Talks to Supabase via REST/Auth directly
   (no SDK dependency). Falls back to the bundled menu before setup. */
(function () {
  var CFG = (typeof window !== 'undefined' && window.BOTSILOG_CONFIG) || {};
  var FALLBACK = (typeof window !== 'undefined' && window.BOTSILOG_FALLBACK_MENU) || [];
  var CATEGORIES = ['All', 'Silog Meals', 'Solo Meals', 'Sides', 'Add-ons', 'Drinks', 'Cold Desserts'];
  var STATUSES = ['Pending', 'Preparing', 'Ready', 'Completed', 'Cancelled'];
  /* Payment details: SAMPLE placeholders only. Owner replaces these
     constants (and the QR graphic) with real GCash/Bank details later. */
  var PAYMENT_DETAILS = {
    gcash: { number: '09XX XXX XXXX (SAMPLE)', name: 'BOTSILOG (SAMPLE)' },
    bank: { bank: 'Sample Bank (SAMPLE)', accountNumber: 'XXXX XXXX XXXX (SAMPLE)', accountName: 'BOTSILOG (SAMPLE)' }
  };

  /* Round 12: app-mobile lock. Installed PWA (standalone), iOS home-screen
     app, or the APK (?app=1, persisted in sessionStorage) always gets the
     mobile layout + portrait; the normal browser website is untouched. */
  var isAppMobile = false;
  try {
    isAppMobile = document.documentElement.classList.contains('app-mobile') ||
      /[?&]app=1(?:&|$)/.test(location.search) ||
      sessionStorage.getItem('botsilog-app') === '1' ||
      window.matchMedia('(display-mode: standalone)').matches ||
      window.navigator.standalone === true;
    if (isAppMobile) {
      document.documentElement.classList.add('app-mobile');
      /* Round 16 fluid fit: device-width viewport, no fixed canvas. */
      var vpMeta = document.querySelector('meta[name="viewport"]');
      if (vpMeta) vpMeta.setAttribute('content', 'width=device-width, initial-scale=1, maximum-scale=1, user-scalable=no, viewport-fit=cover');
      try { sessionStorage.setItem('botsilog-app', '1'); } catch (e) {}
      if (window.screen && screen.orientation && screen.orientation.lock) {
        var lockResult = screen.orientation.lock('portrait');
        if (lockResult && lockResult.catch) lockResult.catch(function () {});
      }
    }
  } catch (e) { /* older browsers: browser layout rules apply */ }

  function formatPeso(cents) {
    return '₱' + (Number(cents || 0) / 100).toLocaleString('en-PH', { minimumFractionDigits: 2, maximumFractionDigits: 2 });
  }
  function cartQty(entry) { return typeof entry === 'number' ? entry : (entry && entry.qty) || 0; }
  function cartTotalCents(cart, productsById) {
    var total = 0;
    Object.keys(cart).forEach(function (key) {
      var entry = cart[key];
      var p = productsById[typeof entry === 'number' ? key : entry.productId];
      if (p) total += p.price_cents * cartQty(entry);
    });
    return total;
  }
  function cartCount(cart) {
    return Object.keys(cart).reduce(function (n, key) { return n + cartQty(cart[key]); }, 0);
  }
  function choicesFor(product) {
    var d = (product && product.description) || '';
    var m = d.match(/Flavors:\s*([^•]+)/);
    if (m) return m[1].split(',').map(function (x) { return x.trim(); }).filter(Boolean);
    if (/Mild \/ Spicy/.test(d)) return ['Mild', 'Spicy'];
    if (/Marinated \/ Breaded/.test(d)) return ['Marinated', 'Breaded'];
    return [];
  }
  /* Silent refresh: stable signature of fetched data. If the signature
     is unchanged, the poll must touch NOTHING in the DOM. */
  function dataSig(value) { try { return JSON.stringify(value); } catch (e) { return String(value); } }
  function sectionChanged(prevSig, value) { return prevSig !== dataSig(value); }
  function findNewOrders(knownIds, orders) {
    if (!knownIds) return [];
    return (orders || []).filter(function (o) { return !knownIds[o.id]; });
  }
  function validateCheckout(data, cart) {
    if (!cart || cartCount(cart) < 1) return 'Your cart is empty.';
    if (!data.name || data.name.trim().length < 1) return 'Please enter your name.';
    if (String(data.phone || '').replace(/\D/g, '').length < 7) return 'Please enter a valid mobile number.';
    if (data.fulfillment !== 'pickup' && data.fulfillment !== 'delivery') return 'Choose pickup or delivery.';
    if (data.fulfillment === 'delivery' && String(data.address || '').trim().length < 5) return 'Please enter your delivery address.';
    if (['cash', 'gcash', 'bank'].indexOf(data.payment) < 0) return 'Choose a payment method.';
    return '';
  }
  function esc(s) {
    return String(s == null ? '' : s).replace(/[&<>"']/g, function (c) {
      return { '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' }[c];
    });
  }
  function csvCell(v) {
    var s = String(v == null ? '' : v);
    return /[",\n]/.test(s) ? '"' + s.replace(/"/g, '""') + '"' : s;
  }

  // Exported for node-based verification tests.
  var api = { formatPeso: formatPeso, cartTotalCents: cartTotalCents, cartCount: cartCount,
              validateCheckout: validateCheckout, choicesFor: choicesFor, findNewOrders: findNewOrders, groupInfo: groupInfo, dataSig: dataSig, sectionChanged: sectionChanged,
              CATEGORIES: CATEGORIES, STATUSES: STATUSES };
  if (typeof module !== 'undefined' && module.exports) { module.exports = api; }
  if (typeof window !== 'undefined') { window.BotsilogTest = api; }
  if (typeof document === 'undefined') return;

  var $ = function (id) { return document.getElementById(id); };
  var state = {
    products: FALLBACK.slice(), live: false, category: 'All', search: '',
    cart: {}, session: null,
    admin: { orders: [], items: [], payments: [], products: [], customers: [] }
  };
  try { state.session = JSON.parse(sessionStorage.getItem('botsilog_session') || 'null'); } catch (e) { state.session = null; }

  var toastTimer = null;
  function toast(msg, ms, cls) {
    var t = $('toast'); t.textContent = msg; t.hidden = false;
    t.className = 'toast' + (cls ? ' ' + cls : '');
    if (toastTimer) clearTimeout(toastTimer);
    toastTimer = setTimeout(function () { t.hidden = true; }, ms || 3200);
  }
  function productsById() {
    var m = {}; state.products.forEach(function (p) { m[p.id] = p; }); return m;
  }

  /* ------------------------------------------------------------ Supabase */
  function sbFetch(path, opts) {
    opts = opts || {};
    var headers = {
      'apikey': CFG.SUPABASE_ANON_KEY || '',
      'Content-Type': 'application/json'
    };
    if (state.session && state.session.access_token) {
      headers['Authorization'] = 'Bearer ' + state.session.access_token;
    } else {
      headers['Authorization'] = 'Bearer ' + (CFG.SUPABASE_ANON_KEY || '');
    }
    if (opts.prefer) headers['Prefer'] = opts.prefer;
    return fetch(CFG.SUPABASE_URL + path, {
      method: opts.method || 'GET', headers: headers,
      body: opts.body ? JSON.stringify(opts.body) : undefined
    }).then(function (res) {
      return res.text().then(function (text) {
        var data = null;
        try { data = text ? JSON.parse(text) : null; } catch (e) { data = text; }
        if (!res.ok) {
          var msg = (data && (data.message || data.msg || data.error_description || data.error)) || ('Request failed (' + res.status + ')');
          throw new Error(msg);
        }
        return data;
      });
    });
  }
  var lastProductsSig = null;
  function applyProducts(rows, live) {
    var next = rows ? rows.filter(function (p) { return p.category !== 'More'; }) : state.products;
    var sig = dataSig(next) + '|' + live;
    if (sig === lastProductsSig) return false; // unchanged: touch nothing
    lastProductsSig = sig;
    state.products = next; state.live = live;
    if ($('previewNotice').hidden !== live) $('previewNotice').hidden = live;
    renderMenuSilent();
    return true;
  }
  function loadProducts() {
    if (!CFG.SUPABASE_URL || !CFG.SUPABASE_ANON_KEY) { renderMenu(); return; }
    sbFetch('/rest/v1/botsilog_products?select=*&active=eq.true&order=sort_order.asc,name.asc')
      .then(function (rows) {
        if (rows && rows.length) applyProducts(rows, true);
        else if (!state.live) { $('previewNotice').hidden = false; }
      })
      .catch(function () {
        if (state.live || lastProductsSig === null) applyProducts(null, false);
      });
  }

  /* ---------------------------------------------------------------- shop */
  function centerChip(smooth) {
    var box = $('categoryChips');
    var chip = box.querySelector('.chip.active');
    if (!chip) return;
    var target = chip.offsetLeft - (box.clientWidth - chip.offsetWidth) / 2;
    var max = Math.max(0, box.scrollWidth - box.clientWidth);
    target = Math.max(0, Math.min(target, max)); // edge chips clamp
    box.scrollTo({ left: target, behavior: smooth ? 'smooth' : 'auto' });
  }
  function renderChips(smooth) {
    var box = $('categoryChips');
    var existing = box.querySelectorAll('[data-cat]');
    if (existing.length === CATEGORIES.length) {
      // Update in place: no DOM rebuild, no scroll/animation reset.
      Array.prototype.forEach.call(existing, function (b) {
        var on = state.category === b.getAttribute('data-cat');
        if (b.classList.contains('active') !== on) b.classList.toggle('active', on);
      });
    } else {
      box.innerHTML = CATEGORIES.map(function (c) {
        return '<button class="chip' + (state.category === c ? ' active' : '') + '" data-cat="' + esc(c) + '">' + esc(c) + '</button>';
      }).join('');
      Array.prototype.forEach.call(box.querySelectorAll('[data-cat]'), function (b) {
        b.addEventListener('click', function () {
          state.category = b.getAttribute('data-cat');
          renderChips(true); renderMenu();
        });
      });
    }
    if (smooth) requestAnimationFrame(function () { centerChip(true); });
  }
  function isNewItem(p) { return /(^|•\s*)NEW\b/.test(p.description || ''); }
  function cleanDescription(d) {
    var s = String(d || '');
    var hasFlavors = /Flavors:/.test(s);
    s = s.replace(/\s*•\s*Flavors:[^•]*/g, '').replace(/^\s*Flavors:[^•]*•?\s*/, '');
    // NEW! marker: note \b does not match after '!', so match the
    // marker as a whole segment (start/end or between bullets).
    s = s.replace(/\s*•\s*NEW!?(?=\s*(?:•|$))/g, '')
         .replace(/^\s*NEW!?(?=\s*(?:•|$))\s*•?\s*/, '');
    // Redundant "Choices: Mild / Spicy!!!" text when the flavor
    // selector already shows the choices.
    if (hasFlavors) {
      s = s.replace(/\s*•\s*Choices:[^•]*/g, '').replace(/^\s*Choices:[^•]*•?\s*/, '');
    }
    return s.replace(/\s*•\s*$/, '').replace(/^\s*•\s*/, '').replace(/\s{2,}/g, ' ').trim();
  }
  function composeDescription(base, isNew, flavors) {
    var d = cleanDescription(base);
    if (isNew) d = (d ? d + ' • ' : '') + 'NEW!';
    var fl = String(flavors || '').split(',').map(function (x) { return x.trim(); }).filter(Boolean).join(', ');
    if (fl) d = (d ? d + ' • ' : '') + 'Flavors: ' + fl;
    return d;
  }
  /* Poster sub-grouping (display only): variant rows under a group header,
     exactly like the printed menu. Products/order data are unchanged. */
  function groupInfo(p) {
    var n = p.name || '';
    var m = n.match(/^Buldak Samyang \+ Fried Egg \+ Spam \((.+)\)$/);
    if (m) return { group: 'Buldak Samyang + Fried Egg + Spam', label: m[1] };
    m = n.match(/^Pancit Canton \((.+)\)$/);
    if (m) return { group: 'Pancit Canton', label: m[1] };
    if (/^(Coke|Royal|Sprite) Mismo$/.test(n)) return { group: 'Soft Drinks', label: n };
    return null;
  }
  function menuRowsHtml(items, startIdx, inPopup, noReveal) {
    var idx = startIdx || 0, lastGroup = null, html = '';
    items.forEach(function (p) {
      var g = groupInfo(p);
      if (g && g.group !== lastGroup) {
        html += '<div class="menu-group" aria-hidden="true">' + esc(g.group) + '</div>';
      }
      lastGroup = g ? g.group : null;
      html += menuRow(p, idx++, inPopup, g ? g.label : null, noReveal);
    });
    return { html: html, nextIdx: idx };
  }
  function menuRow(p, idx, inPopup, displayLabel, noReveal) {
    var out = p.stock <= 0;
    return '<article class="menu-row' + (displayLabel ? ' menu-row--variant' : '') + (inPopup ? '' : (noReveal ? ' reveal in' : ' reveal')) + (out ? ' sold-out' : '') + '" data-card="' + esc(p.id) +
      '" role="button" tabindex="0" aria-label="' + esc(p.name) + '"' +
      (inPopup || noReveal ? '' : ' style="transition-delay:' + ((idx % 8) * 45) + 'ms"') + '>' +
      thumbHtml(p) +
      '<span class="menu-main"><span class="menu-name"><span class="menu-name-text">' + esc(displayLabel || p.name) + '</span>' +
      (isNewItem(p) ? '<span class="new-badge">NEW!</span>' : '') + '</span>' +
      (out ? '<span class="menu-desc sold">Sold out</span>' :
        (p.stock <= 5 ? '<span class="menu-desc low">Only ' + p.stock + ' left</span>' : '')) +
      '</span>' +
      '<span class="menu-dots" aria-hidden="true"></span>' +
      '<span class="menu-price">' + formatPeso(p.price_cents) + '</span>' +
      '<button class="menu-add" data-add="' + esc(p.id) + '" aria-label="Quick add ' + esc(p.name) + '"' +
      (out ? ' disabled' : '') + '>+</button></article>';
  }
  function bindMenuRows(root) {
    Array.prototype.forEach.call(root.querySelectorAll('[data-add]'), function (b) {
      b.addEventListener('click', function (ev) { ev.stopPropagation(); addToCart(b.getAttribute('data-add')); });
    });
    Array.prototype.forEach.call(root.querySelectorAll('[data-card]'), function (card) {
      var id = card.getAttribute('data-card');
      var timer = null, longPressed = false;
      card.addEventListener('contextmenu', function (ev) { ev.preventDefault(); });
      card.addEventListener('pointerdown', function () {
        longPressed = false;
        card.classList.add('pressing');
        timer = setTimeout(function () {
          longPressed = true;
          if (navigator.vibrate) navigator.vibrate(18);
          openDetail(id);
        }, 480);
      });
      ['pointerup', 'pointerleave', 'pointercancel'].forEach(function (evt) {
        card.addEventListener(evt, function () {
          if (timer) clearTimeout(timer);
          setTimeout(function () { card.classList.remove('pressing'); }, 180);
        });
      });
      card.addEventListener('click', function (ev) {
        if (longPressed) { ev.preventDefault(); return; }
        openDetail(id);
      });
      card.addEventListener('keydown', function (ev) {
        if (ev.key === 'Enter' || ev.key === ' ') { ev.preventDefault(); openDetail(id); }
      });
    });
  }
  function openCategory(cat) {
    var items = state.products.filter(function (p) { return p.category === cat; });
    if (!items.length) return;
    $('catPopupTitle').textContent = cat;
    $('catPopupNote').hidden = cat !== 'Silog Meals';
    $('catPopupRows').innerHTML = menuRowsHtml(items, 0, true).html;
    bindMenuRows($('catPopupRows'));
    // Popup auto-sizes to the list: only large categories (Silog Meals)
    // go wide with two columns; small ones stay narrow, single column.
    var modal = $('catOverlay').querySelector('.cat-modal');
    if (modal) {
      modal.classList.toggle('cat-modal--wide', items.length > 6);
      modal.setAttribute('data-count', items.length);
    }
    $('catOverlay').hidden = false;
    document.body.style.overflow = 'hidden';
    var box = $('catOverlay').querySelector('.cat-modal');
    if (box) box.scrollTop = 0;
  }
  function closeCategory() {
    $('catOverlay').hidden = true;
    if ($('detailOverlay').hidden) document.body.style.overflow = '';
    flushPendingMenu();
  }
  // Masonry packing: measure each category box and give it a grid row
  // span (8px row unit, vertical gap folded in) so boxes auto-fit the
  // page with no vacant space beside short boxes. Mobile stacks normally.
  // Round 7 (Drew): Drinks is as wide as Solo Meals (left column),
  // Add-ons + Cold Desserts as wide as Sides (right column), and the
  // two columns' bottoms align ("tupong ang pinaka-ubos"): the last box
  // of the shorter column stretches, its rows spread evenly inside.
  // v46 (Drew): NO JS masonry. The old measured grid-row spans could be
  // computed before fonts/content settled, letting Add-ons/Drinks boxes
  // overlap Silog Meals on desktop. Layout is now pure CSS grid normal
  // flow (explicit areas, auto rows) at every width, so overlap is
  // impossible by construction on any monitor/screen. This only clears
  // any inline span/height a cached older script may have set.
  function layoutBoard() {
    var board = $('menuGrid');
    if (!board) return;
    Array.prototype.forEach.call(board.querySelectorAll('.cat-box'), function (b) {
      b.classList.remove('cat-box--fill');
      b.style.gridRowEnd = '';
      b.style.height = '';
    });
  }
  var layoutTimer = null;
  if (typeof window !== 'undefined' && window.addEventListener) {
    window.addEventListener('resize', function () {
      clearTimeout(layoutTimer);
      layoutTimer = setTimeout(layoutBoard, 120);
    });
    if (document.fonts && document.fonts.ready) document.fonts.ready.then(layoutBoard);
  }
  var lastMenuSig = null, menuRenderedOnce = false, pendingMenuRender = false;
  function anyOverlayOpen() {
    return ['detailOverlay','catOverlay','cartOverlay','checkoutOverlay','paymentOverlay'].some(function (id) {
      var el = $(id); return el && !el.hidden;
    });
  }
  function renderMenuSilent() {
    if (anyOverlayOpen()) { pendingMenuRender = true; return; }
    renderMenu();
  }
  function flushPendingMenu() {
    if (pendingMenuRender && !anyOverlayOpen()) { pendingMenuRender = false; renderMenu(); }
  }
  function renderMenu() {
    var menuSig = dataSig([state.products, state.category, state.search]);
    if (menuSig === lastMenuSig) return; // unchanged: DOM untouched
    lastMenuSig = menuSig;
    var noReveal = menuRenderedOnce; menuRenderedOnce = true;
    var keepScrollY = window.scrollY || 0;
    var q = state.search.trim().toLowerCase();
    var list = state.products.filter(function (p) {
      if (p.category === 'More') return false;
      if (state.category !== 'All' && p.category !== state.category) return false;
      if (q && (p.name + ' ' + p.description + ' ' + p.category).toLowerCase().indexOf(q) < 0) return false;
      return true;
    });
    if ($('menuEmpty').hidden !== (list.length > 0)) $('menuEmpty').hidden = list.length > 0;
    var cats = CATEGORIES.slice(1).filter(function (c) {
      return list.some(function (p) { return p.category === c; });
    });
    list.forEach(function (p) { if (cats.indexOf(p.category) < 0) cats.push(p.category); });
    var idx = 0;
    $('menuGrid').innerHTML = cats.map(function (c) {
      var items = list.filter(function (p) { return p.category === c; });
      var slug = c.toLowerCase().replace(/[^a-z0-9]+/g, '-');
      return '<section class="cat-box cat-' + slug + (cats.length === 1 ? ' cat-solo' : '') +
        '" aria-label="' + esc(c) + '">' +
        '<h2 class="cat-ribbon"><button type="button" class="cat-ribbon-btn" data-cat-open="' + esc(c) +
        '" aria-label="Open ' + esc(c) + ' full screen"><span>' + esc(c) +
        '<i class="cat-expand" aria-hidden="true">⤢</i></span></button></h2>' +
        (c === 'Silog Meals' ? '<p class="cat-note">(Served with Garlic Rice and Fried Egg)</p>' : '') +
        '<div class="cat-rows">' + (function () { var r = menuRowsHtml(items, idx, false, noReveal); idx = r.nextIdx; return r.html; })() + '</div></section>';
    }).join('');
    // Full menu gets the fixed two-column/poster placement; filtered or
    // searched views pack densely so no column is left vacant.
    $('menuGrid').classList.toggle('menu-board--partial', cats.length < 6);
    bindMenuRows($('menuGrid'));
    Array.prototype.forEach.call($('menuGrid').querySelectorAll('[data-cat-open]'), function (b) {
      b.addEventListener('click', function () { openCategory(b.getAttribute('data-cat-open')); });
    });
    if (!noReveal) observeReveals();
    if (noReveal && Math.abs((window.scrollY || 0) - keepScrollY) > 1) window.scrollTo(0, keepScrollY);
    layoutBoard();
    if (typeof requestAnimationFrame !== 'undefined') requestAnimationFrame(layoutBoard);
    renderCartBadge();
  }
  function cartQtyForProduct(id) {
    return Object.keys(state.cart).reduce(function (n, key) {
      var e = state.cart[key];
      return n + ((typeof e === 'number' ? key : e.productId) === id ? cartQty(e) : 0);
    }, 0);
  }
  function addToCart(id, qty, variant, note) {
    qty = qty || 1; variant = variant || ''; note = note || '';
    var p = productsById()[id];
    if (!p) return false;
    if (cartQtyForProduct(id) + qty > p.stock) {
      toast('Only ' + p.stock + ' left for ' + p.name); return false;
    }
    var key = id + '|' + variant + '|' + note;
    if (!state.cart[key]) state.cart[key] = { productId: id, qty: 0, variant: variant, note: note };
    state.cart[key].qty += qty;
    renderCartBadge(); renderCart();
    var btn = $('cartBtn');
    btn.classList.remove('bump'); void btn.offsetWidth; btn.classList.add('bump');
    toast(p.name + (variant ? ' (' + variant + ')' : '') + ' added 🛒');
    return true;
  }
  function renderCartBadge() { var n = String(cartCount(state.cart)); if ($('cartCount').textContent !== n) $('cartCount').textContent = n; }
  function renderCart() {
    var byId = productsById();
    var keys = Object.keys(state.cart);
    $('cartItems').innerHTML = keys.length ? keys.map(function (key) {
      var entry = state.cart[key];
      var p = byId[typeof entry === 'number' ? key : entry.productId]; if (!p) return '';
      var qty = cartQty(entry);
      var sub = formatPeso(p.price_cents) + ' each' +
        (entry.variant ? ' · ' + esc(entry.variant) : '') +
        (entry.note ? '<br>Note: ' + esc(entry.note) : '');
      return '<div class="cart-line"><div class="cart-line-main"><strong>' + esc(p.name) + '</strong><br>' +
        '<span class="muted small">' + sub + '</span><br>' +
        '<span class="qty"><button data-dec="' + esc(key) + '">−</button><b>' + qty + '</b>' +
        '<button data-inc="' + esc(key) + '">+</button></span></div>' +
        '<strong class="cart-line-price">' + formatPeso(p.price_cents * qty) + '</strong></div>';
    }).join('') : '<p class="muted">Your cart is empty. Add something tasty 🍳</p>';
    var total = formatPeso(cartTotalCents(state.cart, byId));
    $('cartTotal').textContent = total;
    $('checkoutTotal').textContent = total;
    Array.prototype.forEach.call($('cartItems').querySelectorAll('[data-inc]'), function (b) {
      b.addEventListener('click', function () {
        var e = state.cart[b.getAttribute('data-inc')];
        if (e) addToCart(e.productId, 1, e.variant, e.note);
      });
    });
    Array.prototype.forEach.call($('cartItems').querySelectorAll('[data-dec]'), function (b) {
      b.addEventListener('click', function () {
        var key = b.getAttribute('data-dec');
        if (!state.cart[key]) return;
        state.cart[key].qty -= 1;
        if (state.cart[key].qty <= 0) delete state.cart[key];
        renderCartBadge(); renderCart();
      });
    });
  }


  var paymentReady = false;
  function paymentTotalText() {
    return formatPeso(cartTotalCents(state.cart, productsById()));
  }
  function drawSampleQr() {
    var box = $('sampleQr'); if (!box || box.dataset.done) return;
    box.dataset.done = '1';
    var seed = 20261229;
    function rnd() { seed = (seed * 1103515245 + 12345) % 2147483648; return seed / 2147483648; }
    var html = '';
    for (var y = 0; y < 25; y++) for (var x = 0; x < 25; x++) {
      var finder = (x < 7 && y < 7) || (x > 17 && y < 7) || (x < 7 && y > 17);
      var on;
      if (finder) {
        var fx = x > 17 ? x - 18 : x, fy = y > 17 ? y - 18 : y;
        on = fx === 0 || fx === 6 || fy === 0 || fy === 6 || (fx >= 2 && fx <= 4 && fy >= 2 && fy <= 4);
      } else on = rnd() > 0.52;
      html += '<i class="' + (on ? 'on' : '') + '"></i>';
    }
    box.innerHTML = html + '<span>SAMPLE</span>';
  }
  function updatePaymentUi() {
    var pay = $('coPayment').value;
    var online = pay !== 'cash';
    $('payOnlineFields').hidden = !online;
    if (pay === 'cash') {
      $('payInfo').innerHTML = '💵 <strong>Cash on pickup/delivery.</strong><br>Proceed lang sa Place order — tawagan ka sa Botsilog for confirmation.';
    } else if (pay === 'gcash') {
      $('payInfo').innerHTML = '📱 <strong>GCash — bayad una bag-o place order.</strong><br>SAMPLE pa ni, dili pa tinuod nga QR/number. Tap here to show QR.<br>GCash number: <strong>' +
        esc(PAYMENT_DETAILS.gcash.number) + '</strong><br>Account name: <strong>' + esc(PAYMENT_DETAILS.gcash.name) +
        '</strong><br>Amount: <strong>' + paymentTotalText() + '</strong>';
    } else {
      $('payInfo').innerHTML = '🏦 <strong>Bank — bayad una bag-o place order.</strong><br>SAMPLE pa ni, dili pa tinuod nga QR/account. Tap here to show QR.<br>Bank: <strong>' +
        esc(PAYMENT_DETAILS.bank.bank) + '</strong><br>Account number: <strong>' + esc(PAYMENT_DETAILS.bank.accountNumber) +
        '</strong><br>Account name: <strong>' + esc(PAYMENT_DETAILS.bank.accountName) +
        '</strong><br>Amount: <strong>' + paymentTotalText() + '</strong>';
    }
    var ok = !online || (paymentReady && $('coPayRef').value.trim().length >= 4);
    $('placeOrderBtn').disabled = !ok;
    $('placeOrderBtn').style.opacity = ok ? '' : '0.45';
  }
  function openPaymentSheet() {
    var pay = $('coPayment').value;
    if (pay === 'cash') return;
    drawSampleQr();
    $('paymentTitle').textContent = pay === 'gcash' ? '📱 GCash payment' : '🏦 Bank payment';
    $('paymentDetails').innerHTML = pay === 'gcash'
      ? 'GCash number: <strong>' + esc(PAYMENT_DETAILS.gcash.number) + '</strong><br>Account name: <strong>' +
        esc(PAYMENT_DETAILS.gcash.name) + '</strong><br>Amount to pay: <strong>' + paymentTotalText() + '</strong>'
      : 'Bank: <strong>' + esc(PAYMENT_DETAILS.bank.bank) + '</strong><br>Account number: <strong>' +
        esc(PAYMENT_DETAILS.bank.accountNumber) + '</strong><br>Account name: <strong>' +
        esc(PAYMENT_DETAILS.bank.accountName) + '</strong><br>Amount to pay: <strong>' + paymentTotalText() + '</strong>';
    $('sheetPayRef').value = $('coPayRef').value;
    $('paymentError').textContent = '';
    $('paymentOverlay').hidden = false;
  }
  function closePaymentSheet() { $('paymentOverlay').hidden = true; }

  function placeOrder(ev) {
    ev.preventDefault();
    var data = {
      name: $('coName').value, phone: $('coPhone').value,
      fulfillment: document.querySelector('input[name=fulfillment]:checked').value,
      address: $('coAddress').value, payment: $('coPayment').value, note: $('coNote').value
    };
    var err = validateCheckout(data, state.cart);
    if (!err && data.payment !== 'cash' &&
        ($('coPayRef').value.trim().length < 4 || !paymentReady)) {
      err = 'Bayad una via ' + data.payment.toUpperCase() + ', isulod ang reference, ug pindota ang Done payment!';
      $('checkoutError').textContent = err;
      openPaymentSheet();
      return;
    }
    $('checkoutError').textContent = err;
    if (err) return;
    if (!state.live) {
      $('checkoutError').textContent = 'Online ordering is not activated yet (preview menu). Please message Botsilog on Facebook to order.';
      return;
    }
    var variantNotes = Object.keys(state.cart).map(function (key) {
      var e = state.cart[key], p = productsById()[e.productId];
      if (!p || (!e.variant && !e.note)) return '';
      return p.name + (e.variant ? ': ' + e.variant : '') + (e.note ? ' (' + e.note + ')' : '') + ' x' + e.qty;
    }).filter(Boolean);
    if (variantNotes.length) {
      data.note = (data.note ? data.note + ' · ' : '') + variantNotes.join(' · ');
    }
    data.note = (data.note ? data.note + ' · ' : '') + (data.payment === 'cash'
      ? 'Cash — tawagi customer for confirmation'
      : data.payment.toUpperCase() + ' paid (SAMPLE flow) ref: ' + $('coPayRef').value.trim());
    var btn = $('placeOrderBtn');
    btn.disabled = true; btn.textContent = 'Placing order…';
    sbFetch('/rest/v1/rpc/botsilog_place_order', {
      method: 'POST',
      body: {
        p_customer_name: data.name.trim(), p_phone: data.phone.trim(),
        p_fulfillment: data.fulfillment, p_address: data.address.trim(),
        p_preferred_payment: data.payment, p_note: data.note.trim(),
        p_items: (function () {
          var agg = {};
          Object.keys(state.cart).forEach(function (key) {
            var e = state.cart[key];
            agg[e.productId] = (agg[e.productId] || 0) + e.qty;
          });
          return Object.keys(agg).map(function (id) {
            return { product_id: id, quantity: agg[id] };
          });
        })()
      }
    }).then(function (res) {
      saveOrderForTracking(res.order_number, data.phone.trim());
      state.cart = {}; renderCartBadge(); renderCart();
      $('checkoutForm').hidden = true;
      var s = $('orderSuccess');
      s.hidden = false;
      s.innerHTML = '<div class="success"><div class="big">🎉</div><h3>Order placed!</h3>' +
        '<p>Your order number is</p><p class="ordernum">' + esc(res.order_number) + '</p>' +
        '<p>Total: <strong>' + formatPeso(res.total_cents) + '</strong> · Status: <span class="status">' + esc(res.status) + '</span></p>' +
        '<p class="muted">' + (data.payment === 'cash'
          ? 'Cash payment: tawagan ka sa Botsilog for confirmation. '
          : data.payment.toUpperCase() + ' payment reference ' + esc($('coPayRef').value.trim()) + ' na-save. I-confirm sa Botsilog imong payment. ') +
        'Track it anytime with your order number + mobile number.</p>' +
        '<button class="btn primary" id="successTrack">Track my order</button> ' +
        '<button class="btn ghost" id="successClose">Done</button></div>';
      $('successClose').addEventListener('click', closeCheckout);
      $('successTrack').addEventListener('click', function () {
        closeCheckout(); showView('track');
        $('trackOrderNumber').value = res.order_number;
        $('trackPhone').value = data.phone;
      });
      loadProducts();
    }).catch(function (e) {
      $('checkoutError').textContent = e.message;
    }).finally(function () {
      btn.textContent = 'Place order'; updatePaymentUi();
    });
  }
  function closeCheckout() {
    $('checkoutOverlay').hidden = true;
    flushPendingMenu();
    $('checkoutForm').hidden = false;
    $('orderSuccess').hidden = true;
    $('checkoutError').textContent = '';
  }


  /* -------------------------------------------------- product detail popup */
  var detail = { id: null, qty: 1 };
  function openDetail(id) {
    var p = productsById()[id];
    if (!p) return;
    detail = { id: id, qty: 1 };
    $('detailCategory').textContent = p.category;
    var dPhoto = $('detailPhoto'), dLogo = $('detailLogo');
    if (dPhoto && p.image_url) { dPhoto.src = p.image_url; dPhoto.alt = p.name; dPhoto.hidden = false; if (dLogo) dLogo.hidden = true; }
    else if (dPhoto) { dPhoto.hidden = true; dPhoto.removeAttribute('src'); if (dLogo) dLogo.hidden = false; }
    $('detailName').textContent = p.name;
    var dNew = $('detailNew'); if (dNew) dNew.hidden = !isNewItem(p);
    var cleanDesc = cleanDescription(p.description);
    $('detailDescription').textContent = cleanDesc;
    $('detailDescription').hidden = !cleanDesc;
    $('detailPrice').textContent = formatPeso(p.price_cents);
    $('detailStock').textContent = p.stock > 0 ? 'Stock ' + p.stock : 'Sold out';
    $('detailStock').className = 'stock' + (p.stock <= 5 ? ' low' : '');
    var choices = choicesFor(p);
    $('detailChoiceWrap').hidden = choices.length < 1;
    $('detailChoice').innerHTML = choices.map(function (c) {
      return '<option>' + esc(c) + '</option>';
    }).join('');
    if (choices.length) $('detailChoice').selectedIndex = 0;
    $('detailNote').value = '';
    updateDetail();
    $('detailOverlay').hidden = false;
    document.body.style.overflow = 'hidden';
  }
  function updateDetail() {
    var p = productsById()[detail.id];
    if (!p) return;
    detail.qty = Math.max(1, Math.min(detail.qty, Math.max(p.stock, 1)));
    $('detailQty').textContent = detail.qty;
    $('detailTotal').textContent = formatPeso(p.price_cents * detail.qty);
    $('detailAdd').disabled = p.stock <= 0;
    $('detailAdd').firstChild.textContent = p.stock <= 0 ? 'Sold out · ' : 'Add to order · ';
  }
  function closeDetail() { $('detailOverlay').hidden = true; if ($('catOverlay').hidden) document.body.style.overflow = ''; flushPendingMenu(); }

  /* ------------------------------------------------------ scroll animation */
  var revealObserver = null;
  function observeReveals() {
    var els = document.querySelectorAll('.reveal:not(.in)');
    if (!('IntersectionObserver' in window) ||
        window.matchMedia('(prefers-reduced-motion: reduce)').matches) {
      Array.prototype.forEach.call(els, function (el) { el.classList.add('in'); });
      return;
    }
    if (!revealObserver) {
      revealObserver = new IntersectionObserver(function (entries) {
        entries.forEach(function (entry) {
          if (entry.isIntersecting) {
            entry.target.classList.add('in');
            revealObserver.unobserve(entry.target);
          }
        });
      }, { threshold: 0.12, rootMargin: '0px 0px -30px 0px' });
    }
    Array.prototype.forEach.call(els, function (el) { revealObserver.observe(el); });
  }
  (function heroParallax() {
    var logo = document.querySelector('.hero-logo');
    if (!logo || window.matchMedia('(prefers-reduced-motion: reduce)').matches) return;
    var ticking = false;
    window.addEventListener('scroll', function () {
      if (ticking) return;
      ticking = true;
      requestAnimationFrame(function () {
        var y = Math.min(window.scrollY || 0, 420);
        logo.style.transform = 'translateY(' + (y * 0.14) + 'px) rotate(' + (y * 0.035) + 'deg)';
        ticking = false;
      });
    }, { passive: true });
  })();

  /* --------------------------------------------------------------- track */
  /* Saved orders persist in localStorage so leaving Track (or closing
     the browser) never loses the order: reopening Track auto-loads the
     saved order(s) with fresh status. Up to 5 recent, deduped. */
  var SAVED_ORDERS_KEY = 'botsilog_saved_orders';
  var trackTimer = null;
  var trackExpiryTimers = {};
  function loadSavedOrders() {
    try {
      var list = JSON.parse(localStorage.getItem(SAVED_ORDERS_KEY) || '[]');
      return Array.isArray(list) ? list.filter(function (o) {
        return o && o.order_number && o.phone;
      }).slice(0, 5) : [];
    } catch (e) { return []; }
  }
  function storeSavedOrders(list) {
    try { localStorage.setItem(SAVED_ORDERS_KEY, JSON.stringify(list.slice(0, 5))); } catch (e) {}
  }
  function saveOrderForTracking(orderNumber, phone) {
    if (!orderNumber || !phone) return;
    var list = loadSavedOrders().filter(function (o) {
      return !(o.order_number === orderNumber && o.phone === phone);
    });
    list.unshift({ order_number: orderNumber, phone: phone });
    storeSavedOrders(list);
  }
  function trackKey(o) { return o.order_number + '|' + o.phone; }
  function isFinishedStatus(status) { return status === 'Completed' || status === 'Cancelled'; }
  /* Completed/Cancelled orders stay visible 1 minute, then auto-remove. */
  function pruneExpiredSavedOrders() {
    var now = Date.now();
    var list = loadSavedOrders();
    var kept = list.filter(function (o) { return !(o.finished_at && now - o.finished_at >= 60000); });
    if (kept.length !== list.length) storeSavedOrders(kept);
    return kept;
  }
  function expireSavedOrder(key) {
    delete trackExpiryTimers[key];
    storeSavedOrders(loadSavedOrders().filter(function (o) { return trackKey(o) !== key; }));
    var box = $('savedTrack'); if (!box) return;
    var card = box.querySelector('[data-track-key="' + key.replace(/"/g, '') + '"]');
    if (card) {
      card.style.transition = 'opacity .45s ease';
      card.style.opacity = '0';
      setTimeout(function () {
        if (card.parentNode) card.parentNode.removeChild(card);
        if (!box.querySelector('.order-card') && currentView === 'track') renderSavedTrack();
      }, 460);
    }
  }
  function scheduleTrackExpiry(saved) {
    var key = trackKey(saved);
    if (!saved.finished_at || trackExpiryTimers[key]) return;
    var wait = Math.max(0, 60000 - (Date.now() - saved.finished_at));
    trackExpiryTimers[key] = setTimeout(function () { expireSavedOrder(key); }, wait);
  }
  function noteTrackStatus(saved, status) {
    var list = loadSavedOrders(); var changed = false;
    list.forEach(function (o) {
      if (trackKey(o) !== trackKey(saved)) return;
      if (isFinishedStatus(status) && !o.finished_at) { o.finished_at = Date.now(); changed = true; }
      if (!isFinishedStatus(status) && o.finished_at) { delete o.finished_at; changed = true; }
      saved.finished_at = o.finished_at;
    });
    if (changed) storeSavedOrders(list);
    if (saved.finished_at) scheduleTrackExpiry(saved);
    else if (trackExpiryTimers[trackKey(saved)]) {
      clearTimeout(trackExpiryTimers[trackKey(saved)]);
      delete trackExpiryTimers[trackKey(saved)];
    }
  }
  function trackStatusText(status) {
    switch (status) {
      case 'Ready': return '✅ READY NA! Kuhaa na 🎉';
      case 'Preparing': return '🍳 Preparing — giluto na';
      case 'Completed': return '✔ Completed — nahuman na, salamat!';
      case 'Cancelled': return '❌ Cancelled';
      default: return '⏳ Pending — gihulat pa ma-confirm';
    }
  }
  function trackUpdatedText() {
    return 'Updated ' + new Date().toLocaleTimeString([], { hour: 'numeric', minute: '2-digit' });
  }
  function trackCardInner(res) {
    return '<div class="track-ordernum">' + esc(res.order_number) + '</div>' +
      '<div class="track-status-big ' + esc(res.status) + '">' + esc(trackStatusText(res.status)) + '</div>' +
      '<ul>' + (res.items || []).map(function (i) {
        return '<li>' + i.quantity + ' × ' + esc(i.product_name) + ' — ' + formatPeso(i.unit_price_cents * i.quantity) + '</li>';
      }).join('') + '</ul>' +
      '<p>Total <strong>' + formatPeso(res.total_cents) + '</strong> · Paid <strong>' + formatPeso(res.paid_cents) +
      '</strong> · Balance <strong>' + formatPeso(res.balance_cents) + '</strong></p>' +
      '<p class="muted small">' + esc(res.fulfillment) + ' · preferred payment: ' + esc(res.preferred_payment) + '</p>' +
      '<p class="muted small track-updated">' + trackUpdatedText() + '</p>';
  }
  function renderSavedTrack() {
    var box = $('savedTrack'); if (!box) return;
    var saved = pruneExpiredSavedOrders();
    saved.forEach(scheduleTrackExpiry);
    if (!saved.length) {
      var emptyHtml = '<p class="muted">Wala pa kay saved order. Pag-order nimo, automatic ma-save diri. ' +
        'Pwede pud nimo i-track manually sa ubos.</p>';
      if (box.innerHTML !== emptyHtml) box.innerHTML = emptyHtml;
      return;
    }
    /* Build one stable card slot per saved order once; silent polls only
       touch a card's inner text when its data actually changed. */
    var wanted = {};
    saved.forEach(function (o) { wanted[trackKey(o)] = true; });
    Array.prototype.forEach.call(box.querySelectorAll('[data-track-key]'), function (card) {
      if (!wanted[card.getAttribute('data-track-key')]) card.parentNode.removeChild(card);
    });
    var placeholder = box.querySelector(':scope > p.muted');
    if (placeholder) placeholder.parentNode.removeChild(placeholder);
    saved.forEach(function (o) {
      if (!box.querySelector('[data-track-key="' + trackKey(o).replace(/"/g, '') + '"]')) {
        var card = document.createElement('div');
        card.className = 'order-card';
        card.style.marginTop = '16px';
        card.setAttribute('data-track-key', trackKey(o));
        card.innerHTML = '<div class="track-ordernum">' + esc(o.order_number) + '</div>' +
          '<p class="muted">Checking saved order status…</p>';
        box.appendChild(card);
      }
    });
    Promise.all(saved.map(function (o) {
      return sbFetch('/rest/v1/rpc/botsilog_track_order', {
        method: 'POST', body: { p_order_number: o.order_number, p_phone: o.phone }
      }).then(function (res) { return { saved: o, res: res }; })
        .catch(function (e) { return { saved: o, error: e.message }; });
    })).then(function (rows) {
      if (currentView !== 'track') return;
      rows.forEach(function (r) {
        var card = box.querySelector('[data-track-key="' + trackKey(r.saved).replace(/"/g, '') + '"]');
        if (!card) return;
        var sig, inner;
        if (r.error) {
          sig = 'err:' + r.error;
          inner = '<div class="track-ordernum">' + esc(r.saved.order_number) + '</div>' +
            '<p class="error">' + esc(r.error) + '</p>';
        } else if (!r.res) {
          sig = 'missing';
          inner = '<div class="track-ordernum">' + esc(r.saved.order_number) + '</div>' +
            '<p class="error">Wala na nakit-an ni nga order.</p>';
        } else {
          noteTrackStatus(r.saved, r.res.status);
          if (r.saved.finished_at && Date.now() - r.saved.finished_at >= 60000) {
            expireSavedOrder(trackKey(r.saved)); return;
          }
          sig = JSON.stringify(r.res);
          inner = trackCardInner(r.res);
        }
        if (card.getAttribute('data-track-sig') === sig) return; // unchanged: touch nothing
        card.setAttribute('data-track-sig', sig);
        card.innerHTML = inner;
      });
    });
  }
  function startTrackAutoRefresh() {
    if (trackTimer) return;
    trackTimer = setInterval(function () {
      if (currentView === 'track' && !document.hidden && loadSavedOrders().length) renderSavedTrack();
    }, 10000);
  }
  function trackOrder(ev) {
    ev.preventDefault();
    var orderNumber = $('trackOrderNumber').value.trim();
    var phone = $('trackPhone').value.trim();
    var msg = $('trackMsg');
    msg.innerHTML = '<p class="muted">Checking…</p>';
    sbFetch('/rest/v1/rpc/botsilog_track_order', {
      method: 'POST', body: { p_order_number: orderNumber, p_phone: phone }
    }).then(function (res) {
      if (!res) {
        msg.innerHTML = '<p class="error">No order found for that number + mobile. Please double-check.</p>';
        return;
      }
      saveOrderForTracking(res.order_number || orderNumber, phone);
      msg.innerHTML = '<p class="muted">✅ Na-save! Makita nimo ni pirme diri sa Track bisag mo-exit ka.</p>';
      renderSavedTrack();
      window.scrollTo({ top: 0, behavior: 'smooth' });
    }).catch(function (e) {
      msg.innerHTML = '<p class="error">' + esc(e.message) + '</p>';
    });
  }

  /* ------------------------------------------- new-order notifications */
  var knownOrderIds = null;   // null until first admin load (no ding for old orders)
  /* Staff pending badge (topbar, left overlay): pulses while there are
     Pending orders Staff has not opened yet; opening Staff marks them
     seen (badge stays static); a new Pending order pulses again. */
  var currentView = 'shop';
  var pendingIds = [];
  var seenPendingIds = {};
  function renderStaffBadge() {
    var el = $('staffBadge'); if (!el) return;
    var show = !!(state.session && state.session.access_token && pendingIds.length);
    if (el.hidden === show) el.hidden = !show;
    if (!show) { if (el.classList.contains('pulse')) el.classList.remove('pulse'); return; }
    var txt = pendingIds.length > 99 ? '99+' : String(pendingIds.length);
    if (el.textContent !== txt) el.textContent = txt;
    var unseen = pendingIds.some(function (id) { return !seenPendingIds[id]; });
    var pulse = unseen && currentView !== 'staff';
    if (el.classList.contains('pulse') !== pulse) el.classList.toggle('pulse', pulse);
  }
  function setPendingIds(ids) {
    pendingIds = ids || [];
    if (currentView === 'staff') markPendingSeen();
    renderStaffBadge();
  }
  function markPendingSeen() {
    pendingIds.forEach(function (id) { seenPendingIds[id] = true; });
    renderStaffBadge();
  }
  function fetchStaffBadge() {
    if (!state.session || !state.session.access_token) { pendingIds = []; renderStaffBadge(); return; }
    sbFetch('/rest/v1/botsilog_orders?select=id&status=eq.Pending&limit=200')
      .then(function (rows) { setPendingIds((rows || []).map(function (r) { return r.id; })); })
      .catch(function () { /* keep last known badge */ });
  }
  var orderPollTimer = null;
  var soundOn = true;
  var audioCtx = null;
  function ensureAudio() {
    try {
      var AC = window.AudioContext || window.webkitAudioContext;
      if (!AC) return;
      if (!audioCtx) audioCtx = new AC();
      if (audioCtx.state === 'suspended') audioCtx.resume();
    } catch (e) { /* sound is best-effort */ }
  }
  function playChime() {
    if (!soundOn) return;
    ensureAudio();
    if (!audioCtx) return;
    try {
      // Drew's chosen sound #3: Happy Marimba Pop — same C-E-G-C pattern,
      // timing and marimba-like decay as the preview WAV (synthesized here
      // so the page does not carry the 117 KB audio file).
      var t0 = audioCtx.currentTime + 0.02;
      [[523.25, 0], [659.25, 0.16], [783.99, 0.32], [1046.5, 0.5]].forEach(function (note) {
        [[1, 0.42, 0.85], [4, 0.1, 0.28], [10, 0.035, 0.12]].forEach(function (partial) {
          var osc = audioCtx.createOscillator();
          var gain = audioCtx.createGain();
          var start = t0 + note[1];
          osc.type = 'sine'; osc.frequency.value = note[0] * partial[0];
          gain.gain.setValueAtTime(0.0001, start);
          gain.gain.exponentialRampToValueAtTime(partial[1], start + 0.008);
          gain.gain.exponentialRampToValueAtTime(0.0001, start + partial[2]);
          osc.connect(gain); gain.connect(audioCtx.destination);
          osc.start(start); osc.stop(start + partial[2] + 0.05);
        });
      });
    } catch (e) { /* ignore */ }
    if (navigator.vibrate) navigator.vibrate([120, 60, 120]);
  }
  function notifyNewOrders(newOrders) {
    if (!newOrders.length) return;
    playChime();
    var o = newOrders[0];
    var msg = '🔔 New order ' + o.order_number + ' — ' + o.customer_name + ' · ' + formatPeso(o.total_cents) +
      (newOrders.length > 1 ? ' (+' + (newOrders.length - 1) + ' more)' : '');
    toast(msg, 8000, 'new-order');
    try {
      if ('Notification' in window && Notification.permission === 'granted') {
        new Notification('Botsilog — new order! 🍳', {
          body: o.order_number + ' · ' + o.customer_name + ' · ' + formatPeso(o.total_cents),
          icon: 'icons/icon.svg', tag: 'botsilog-' + o.order_number
        });
      }
    } catch (e) { /* in-page toast already shown */ }
  }
  function rememberOrders(orders) {
    knownOrderIds = {};
    (orders || []).forEach(function (o) { knownOrderIds[o.id] = true; });
  }
  function isEditingAdmin() {
    var ae = document.activeElement;
    if (!ae || !/INPUT|SELECT|TEXTAREA/.test(ae.tagName || '')) return false;
    if (/Search$/.test(ae.id || '')) return false; // search boxes keep their value on re-render
    var admin = $('staffAdmin');
    return !!(admin && admin.contains && admin.contains(ae));
  }
  function pollOrders() {
    if (!state.session || !state.session.access_token) return;
    sbFetch('/rest/v1/botsilog_orders?select=id,order_number,customer_name,total_cents&order=created_at.desc&limit=50')
      .then(function (rows) {
        if (knownOrderIds === null) { rememberOrders(rows); }
        else {
          var fresh = findNewOrders(knownOrderIds, rows);
          if (fresh.length) { notifyNewOrders(fresh); rememberOrders(rows); }
        }
        fetchStaffBadge();
        // Auto-refresh all admin data, unless staff is mid-edit/typing.
        if (!isEditingAdmin()) loadAdmin();
      })
      .catch(function () { /* keep polling quietly */ })
      .finally(function () { scheduleOrderPoll(); });
  }
  function scheduleOrderPoll() {
    if (orderPollTimer) clearTimeout(orderPollTimer);
    if (!state.session || !state.session.access_token) return;
    orderPollTimer = setTimeout(pollOrders, document.hidden ? 30000 : 15000);
  }
  function startOrderPolling() { scheduleOrderPoll(); }
  function stopOrderPolling() {
    if (orderPollTimer) clearTimeout(orderPollTimer);
    orderPollTimer = null; knownOrderIds = null;
    pendingIds = []; seenPendingIds = {}; renderStaffBadge();
  }

  /* --------------------------------------------------------------- staff */
  function saveSession(s) {
    state.session = s;
    if (s) sessionStorage.setItem('botsilog_session', JSON.stringify(s));
    else sessionStorage.removeItem('botsilog_session');
  }
  function login(ev) {
    ev.preventDefault();
    ensureAudio();
    try {
      if ('Notification' in window && Notification.permission === 'default') Notification.requestPermission();
    } catch (e) { /* optional */ }
    $('loginError').textContent = '';
    fetch(CFG.SUPABASE_URL + '/auth/v1/token?grant_type=password', {
      method: 'POST',
      headers: { 'apikey': CFG.SUPABASE_ANON_KEY, 'Content-Type': 'application/json' },
      body: JSON.stringify({ email: $('loginEmail').value.trim(), password: $('loginPassword').value })
    }).then(function (res) {
      return res.json().then(function (data) {
        if (!res.ok) throw new Error(data.error_description || data.msg || 'Sign in failed');
        try { localStorage.setItem('botsilog_staff_email', $('loginEmail').value.trim()); } catch (e) {}
        saveSession(data);
        showAdmin();
      });
    }).catch(function (e) { $('loginError').textContent = e.message; });
  }
  function showAdmin() {
    $('staffLogin').hidden = true;
    $('staffAdmin').hidden = false;
    startOrderPolling();
    fetchStaffBadge();
    loadAdmin();
  }
  var adminSigs = {};
  function loadAdmin() {
    var q = '?select=*&order=created_at.desc&limit=500';
    Promise.all([
      sbFetch('/rest/v1/botsilog_orders' + q),
      sbFetch('/rest/v1/botsilog_order_items?select=*&order=created_at.asc&limit=2000'),
      sbFetch('/rest/v1/botsilog_payments?select=*&order=paid_at.desc&limit=1000'),
      sbFetch('/rest/v1/botsilog_products?select=*&order=sort_order.asc,name.asc'),
      sbFetch('/rest/v1/botsilog_customers?select=*&order=created_at.desc&limit=500')
    ]).then(function (r) {
      state.admin = { orders: r[0] || [], items: r[1] || [], payments: r[2] || [], products: r[3] || [], customers: r[4] || [] };
      if (knownOrderIds === null) rememberOrders(state.admin.orders);
      else {
        var freshOrders = findNewOrders(knownOrderIds, state.admin.orders);
        rememberOrders(state.admin.orders);
        if (freshOrders.length) notifyNewOrders(freshOrders);
      }
      setPendingIds(state.admin.orders.filter(function (o) { return o.status === 'Pending'; })
        .map(function (o) { return o.id; }));
      var keepY = window.scrollY || 0;
      var ae = document.activeElement;
      var focusId = ae && ae.id, selStart = null, selEnd = null;
      try { selStart = ae && ae.selectionStart; selEnd = ae && ae.selectionEnd; } catch (e) {}
      var sections = {
        stats: dataSig([new Date().toDateString(), state.admin.orders, state.admin.payments, state.admin.products]),
        orders: dataSig([state.admin.orders, state.admin.items, state.admin.payments]),
        products: dataSig(state.admin.products),
        customers: dataSig([state.admin.customers, state.admin.orders.map(function (o) { return o.customer_id; })]),
        payments: dataSig([state.admin.payments, state.admin.orders.map(function (o) { return [o.id, o.order_number, o.customer_name]; })])
      };
      var changed = {};
      Object.keys(sections).forEach(function (k) {
        changed[k] = adminSigs[k] !== sections[k]; adminSigs[k] = sections[k];
      });
      if (changed.products) {
        applyProducts(state.admin.products.filter(function (p) { return p.active; }), true);
      } else if (!state.live) { state.live = true; $('previewNotice').hidden = true; }
      if (changed.stats) renderStats();
      if (changed.orders) renderOrders();
      if (changed.products) renderAdminProducts();
      if (changed.customers) renderCustomers();
      if (changed.payments) renderPayments();
      var anyChanged = Object.keys(changed).some(function (k) { return changed[k]; });
      if (anyChanged) {
        if (Math.abs((window.scrollY || 0) - keepY) > 1) window.scrollTo(0, keepY);
        if (focusId && document.activeElement !== ae) {
          var again = $(focusId);
          if (again) { again.focus(); try { again.setSelectionRange(selStart, selEnd); } catch (e) {} }
        }
      }
      var info = $('autoRefreshInfo');
      if (info) {
        var txt = 'Updated ' + new Date().toLocaleTimeString('en-PH',
          { timeZone: 'Asia/Manila', hour: 'numeric', minute: '2-digit' });
        if (info.textContent !== txt) info.textContent = txt;
      }
    }).catch(function (e) {
      toast('Could not load admin data: ' + e.message);
      if (/jwt|token|401/i.test(e.message)) { stopOrderPolling(); saveSession(null); $('staffAdmin').hidden = true; $('staffLogin').hidden = false; }
    });
  }
  function paidFor(orderId) {
    return state.admin.payments.filter(function (p) { return p.order_id === orderId; })
      .reduce(function (n, p) { return n + p.amount_cents; }, 0);
  }
  function itemsFor(orderId) {
    return state.admin.items.filter(function (i) { return i.order_id === orderId; });
  }
  function manilaDay(iso) {
    return new Date(iso).toLocaleDateString('en-CA', { timeZone: 'Asia/Manila' });
  }
  function renderStats() {
    var today = new Date().toLocaleDateString('en-CA', { timeZone: 'Asia/Manila' });
    var salesToday = state.admin.payments
      .filter(function (p) { return manilaDay(p.paid_at) === today; })
      .reduce(function (n, p) { return n + p.amount_cents; }, 0);
    var ordersToday = state.admin.orders.filter(function (o) { return manilaDay(o.created_at) === today; }).length;
    var unpaid = state.admin.orders
      .filter(function (o) { return o.status !== 'Cancelled'; })
      .reduce(function (n, o) { return n + Math.max(o.total_cents - paidFor(o.id), 0); }, 0);
    var pending = state.admin.orders.filter(function (o) { return o.status === 'Pending'; }).length;
    var low = state.admin.products.filter(function (p) { return p.active && p.stock <= 5; }).length;
    $('adminStats').innerHTML =
      stat(formatPeso(salesToday), 'Collected today') + stat(ordersToday, 'Orders today') +
      stat(pending, 'Pending orders') + stat(formatPeso(unpaid), 'Unpaid balances') +
      stat(low, 'Low-stock items (≤5)');
    function stat(v, label) { return '<div class="stat"><b>' + esc(v) + '</b><span>' + esc(label) + '</span></div>'; }
  }
  function renderOrders() {
    var q = $('orderSearch').value.trim().toLowerCase();
    var sf = $('orderStatusFilter').value;
    var list = state.admin.orders.filter(function (o) {
      if (sf && o.status !== sf) return false;
      if (q && (o.order_number + ' ' + o.customer_name + ' ' + o.customer_phone).toLowerCase().indexOf(q) < 0) return false;
      return true;
    });
    $('ordersList').innerHTML = list.length ? list.map(function (o) {
      var paid = paidFor(o.id), bal = Math.max(o.total_cents - paid, 0);
      var pays = state.admin.payments.filter(function (p) { return p.order_id === o.id; });
      return '<article class="order-card" data-order="' + o.id + '">' +
        '<div class="head"><div><strong>' + esc(o.order_number) + '</strong>' +
        (o.source === 'customer' ? '<span class="badge">Online order</span>' : '') +
        '<br><span class="muted small">' + esc(o.customer_name) + ' · ' + esc(o.customer_phone) + ' · ' +
        esc(o.fulfillment) + (o.address ? ' · ' + esc(o.address) : '') + '<br>' +
        new Date(o.created_at).toLocaleString('en-PH', { timeZone: 'Asia/Manila' }) +
        (o.note ? '<br>Note: ' + esc(o.note) : '') + '</span></div>' +
        '<span class="status ' + esc(o.status) + '">' + esc(o.status) + '</span></div>' +
        '<ul>' + itemsFor(o.id).map(function (i) {
          return '<li>' + i.quantity + ' × ' + esc(i.product_name) + ' — ' + formatPeso(i.unit_price_cents * i.quantity) + '</li>';
        }).join('') + '</ul>' +
        '<p>Total <strong>' + formatPeso(o.total_cents) + '</strong> · Paid <strong>' + formatPeso(paid) +
        '</strong> · Balance <strong>' + formatPeso(bal) + '</strong> · Preferred: ' + esc(o.preferred_payment) + '</p>' +
        (pays.length ? '<p class="muted small">Payments: ' + pays.map(function (p) {
          return formatPeso(p.amount_cents) + ' ' + esc(p.method) + (p.reference ? ' (' + esc(p.reference) + ')' : '');
        }).join(' · ') + '</p>' : '') +
        '<div class="row"><label style="margin:0">Status <select data-status="' + o.id + '">' +
        STATUSES.map(function (s) { return '<option' + (s === o.status ? ' selected' : '') + '>' + s + '</option>'; }).join('') +
        '</select></label>' +
        '<button class="btn danger small" data-del-order="' + o.id + '">Delete order</button></div>' +
        (bal > 0 && o.status !== 'Cancelled' ?
          '<form class="pay-form" data-pay="' + o.id + '">' +
          '<label>Amount (₱)<input name="amount" type="number" min="0.01" step="0.01" value="' + (bal / 100) + '" required></label>' +
          '<label>Method<select name="method"><option value="cash">Cash</option><option value="gcash">GCash</option><option value="bank">Bank</option></select></label>' +
          '<label>Reference<input name="reference" placeholder="GCash ref #"></label>' +
          '<label>&nbsp;<button class="btn primary small" type="submit">Record payment</button></label></form>' : '') +
        '</article>';
    }).join('') : '<p class="muted">No orders found.</p>';

    Array.prototype.forEach.call($('ordersList').querySelectorAll('[data-status]'), function (sel) {
      sel.addEventListener('change', function () {
        sbFetch('/rest/v1/rpc/botsilog_set_order_status', {
          method: 'POST', body: { p_order_id: sel.getAttribute('data-status'), p_status: sel.value }
        }).then(function () { toast('Status updated'); loadAdmin(); })
          .catch(function (e) { toast(e.message); loadAdmin(); });
      });
    });
    Array.prototype.forEach.call($('ordersList').querySelectorAll('[data-del-order]'), function (b) {
      b.addEventListener('click', function () {
        if (!confirm('Delete this order? Stock will be returned.')) return;
        sbFetch('/rest/v1/rpc/botsilog_delete_order', {
          method: 'POST', body: { p_order_id: b.getAttribute('data-del-order') }
        }).then(function () { toast('Order deleted'); loadAdmin(); })
          .catch(function (e) { toast(e.message); });
      });
    });
    Array.prototype.forEach.call($('ordersList').querySelectorAll('[data-pay]'), function (form) {
      form.addEventListener('submit', function (ev) {
        ev.preventDefault();
        var fd = new FormData(form);
        sbFetch('/rest/v1/botsilog_payments', {
          method: 'POST', prefer: 'return=minimal',
          body: {
            order_id: form.getAttribute('data-pay'),
            amount_cents: Math.round(parseFloat(fd.get('amount')) * 100),
            method: fd.get('method'), reference: String(fd.get('reference') || '')
          }
        }).then(function () { toast('Payment recorded 💸'); loadAdmin(); })
          .catch(function (e) { toast(e.message); });
      });
    });
  }

  /* ------------------------------------------------ menu photos (v5.3)
     Staff upload -> auto professional polish in the browser:
     center-crop square, brightness/contrast/saturation/sharpen,
     background removal (free @imgly ISNet model, dynamic-loaded ONLY
     when staff uploads; customers never download it), composited on a
     clean cream/orange Botsilog gradient with soft shadow. Staff picks
     Original (enhanced) vs Polished. Stored in Supabase Storage bucket
     botsilog-images; URL in botsilog_products.image_url. Before Drew
     runs botsilog-image-setup.sql, upload fails gracefully with a
     friendly setup message and the menu keeps working. */
  var photoState = { originalBlob: null, polishedBlob: null, remove: false };
  function catEmojiWeb(cat) {
    return { 'Silog Meals': '🍳', 'Solo Meals': '🍜', 'Sides': '🥟',
      'Add-ons': '🍚', 'Drinks': '🥤', 'Cold Desserts': '🍧' }[cat] || '🍽️';
  }
  function thumbHtml(p, cls) {
    if (p && p.image_url) {
      return '<span class="menu-thumb ' + (cls || '') + '"><img src="' + esc(p.image_url) +
        '" alt="" loading="lazy" onerror="this.parentNode.classList.add(\'thumb-fallback\');this.remove()"></span>';
    }
    return '<span class="menu-thumb thumb-placeholder ' + (cls || '') + '" aria-hidden="true">' +
      catEmojiWeb(p && p.category) + '</span>';
  }
  function setPhotoCurrent(url) {
    photoState = { originalBlob: null, polishedBlob: null, remove: false };
    var cur = $('pfPhotoCurrent'), choices = $('pfPhotoChoices'), status = $('pfPhotoStatus');
    if (!cur) return;
    if (url) { $('pfPhotoCurrentImg').src = url; cur.hidden = false; }
    else cur.hidden = true;
    if (choices) choices.hidden = true;
    if (status) status.textContent = '';
    var file = $('pfPhoto'); if (file) file.value = '';
  }
  function chosenPhotoBlob() {
    if (!photoState.originalBlob && !photoState.polishedBlob) return null;
    var sel = document.querySelector('input[name=pfPhotoChoice]:checked');
    if (sel && sel.value === 'original') return photoState.originalBlob;
    return photoState.polishedBlob || photoState.originalBlob;
  }
  function syncPhotoChoiceUI() {
    var sel = document.querySelector('input[name=pfPhotoChoice]:checked');
    var value = sel ? sel.value : 'polished';
    Array.prototype.forEach.call(document.querySelectorAll('.photo-choice'), function (card) {
      var on = card.getAttribute('data-photo-choice') === value;
      card.classList.toggle('selected', on);
      card.setAttribute('aria-checked', on ? 'true' : 'false');
      var check = card.querySelector('.photo-check');
      if (check) check.hidden = !on;
    });
  }
  function selectPhotoChoice(value) {
    Array.prototype.forEach.call(document.querySelectorAll('input[name=pfPhotoChoice]'), function (r) {
      r.checked = r.value === value;
    });
    syncPhotoChoiceUI();
  }
  function photoSetupHint(e) {
    var m = String((e && e.message) || e || '');
    if (/bucket|image_url|schema cache|column|not found|404/i.test(m)) {
      return 'run botsilog-image-setup.sql once in Supabase SQL Editor, then upload again.';
    }
    return m;
  }
  function decodeImage(blob) {
    if (window.createImageBitmap) {
      return createImageBitmap(blob).catch(function () { return decodeImageFallback(blob); });
    }
    return decodeImageFallback(blob);
  }
  function decodeImageFallback(blob) {
    return new Promise(function (resolve, reject) {
      var url = URL.createObjectURL(blob), img = new Image();
      img.onload = function () { resolve(img); };
      img.onerror = function () { URL.revokeObjectURL(url); reject(new Error('Dili mabasa ang photo.')); };
      img.src = url;
    });
  }
  function canvasBlob(canvas, quality) {
    return new Promise(function (resolve) {
      canvas.toBlob(function (b) { resolve(b); }, 'image/jpeg', quality || 0.86);
    });
  }
  function sharpen(ctx, size, strength) {
    try {
      var img = ctx.getImageData(0, 0, size, size), src = img.data;
      var out = ctx.createImageData(size, size), dst = out.data;
      var s = strength == null ? 0.6 : strength;
      var k = [0, -s, 0, -s, 1 + 4 * s, -s, 0, -s, 0];
      for (var y = 0; y < size; y++) for (var x = 0; x < size; x++) {
        var i = (y * size + x) * 4;
        if (x === 0 || y === 0 || x === size - 1 || y === size - 1) {
          dst[i] = src[i]; dst[i + 1] = src[i + 1]; dst[i + 2] = src[i + 2]; dst[i + 3] = 255; continue;
        }
        for (var c = 0; c < 3; c++) {
          var v = 0, n = 0;
          for (var dy = -1; dy <= 1; dy++) for (var dx = -1; dx <= 1; dx++) {
            v += src[((y + dy) * size + (x + dx)) * 4 + c] * k[n++];
          }
          dst[i + c] = Math.max(0, Math.min(255, v));
        }
        dst[i + 3] = 255;
      }
      ctx.putImageData(out, 0, 0);
    } catch (e) { /* sharpen is optional polish */ }
  }
  function enhanceSquare(file) {
    return decodeImage(file).then(function (img) {
      var size = 900, canvas = document.createElement('canvas');
      canvas.width = size; canvas.height = size;
      var ctx = canvas.getContext('2d');
      var side = Math.min(img.width, img.height);
      var sx = (img.width - side) / 2, sy = (img.height - side) / 2;
      try { ctx.filter = 'brightness(1.07) contrast(1.11) saturate(1.24)'; } catch (e) {}
      ctx.drawImage(img, sx, sy, side, side, 0, 0, size, size);
      try { ctx.filter = 'none'; } catch (e) {}
      sharpen(ctx, size, 0.75);
      return canvasBlob(canvas, 0.88);
    });
  }
  function cleanCutout(img) {
    // Work at <=1000px, clean alpha fringe/halo + stray specks, enhance
    // subject color, then crop to the subject bounding box so the
    // product fills the frame (v5.3: was far/small with dirty edges).
    var maxDim = 1000;
    var scale = Math.min(1, maxDim / Math.max(img.width, img.height));
    var w = Math.max(1, Math.round(img.width * scale));
    var h = Math.max(1, Math.round(img.height * scale));
    var canvas = document.createElement('canvas'); canvas.width = w; canvas.height = h;
    var ctx = canvas.getContext('2d');
    ctx.drawImage(img, 0, 0, w, h);
    var data;
    try { data = ctx.getImageData(0, 0, w, h); } catch (e) { return { canvas: canvas, x: 0, y: 0, w: w, h: h }; }
    var px = data.data;
    var alpha = new Uint8ClampedArray(w * h);
    for (var i = 0; i < w * h; i++) {
      var a = px[i * 4 + 3];
      // Threshold + steepen: kills halo/fringe, feathers the edge.
      a = a < 30 ? 0 : Math.min(255, Math.round((a - 30) * 1.45));
      alpha[i] = a;
    }
    // Slight erosion: edge pixels next to transparency get pulled down.
    var eroded = new Uint8ClampedArray(alpha);
    for (var y = 1; y < h - 1; y++) for (var x = 1; x < w - 1; x++) {
      var idx = y * w + x;
      if (!alpha[idx]) continue;
      var mn = Math.min(alpha[idx - 1], alpha[idx + 1], alpha[idx - w], alpha[idx + w]);
      if (mn < 36) eroded[idx] = Math.round(alpha[idx] * 0.45);
      else if (mn < 110) eroded[idx] = Math.round(alpha[idx] * 0.78);
    }
    // Bounding box by alpha mass (ignores stray specks: trim 0.08% mass).
    var rowMass = new Float64Array(h), colMass = new Float64Array(w), total = 0;
    for (var j = 0; j < w * h; j++) {
      if (eroded[j] > 40) { rowMass[(j / w) | 0] += eroded[j]; colMass[j % w] += eroded[j]; total += eroded[j]; }
    }
    function trimBounds(mass, len) {
      var lo = 0, hi = len - 1, acc = 0, cut = total * 0.0008;
      while (lo < hi && acc + mass[lo] <= cut) { acc += mass[lo]; lo++; }
      acc = 0;
      while (hi > lo && acc + mass[hi] <= cut) { acc += mass[hi]; hi--; }
      return [lo, hi];
    }
    var yb = trimBounds(rowMass, h), xb = trimBounds(colMass, w);
    // Write cleaned alpha + stronger natural color enhance on subject.
    for (var k = 0; k < w * h; k++) {
      var o = k * 4, av = eroded[k];
      px[o + 3] = av;
      if (av > 0) {
        var r = px[o], g = px[o + 1], b = px[o + 2];
        var gray = 0.299 * r + 0.587 * g + 0.114 * b, sat = 1.24;
        r = gray + (r - gray) * sat; g = gray + (g - gray) * sat; b = gray + (b - gray) * sat;
        px[o] = Math.max(0, Math.min(255, (r - 128) * 1.11 + 128 + 7));
        px[o + 1] = Math.max(0, Math.min(255, (g - 128) * 1.11 + 128 + 7));
        px[o + 2] = Math.max(0, Math.min(255, (b - 128) * 1.11 + 128 + 7));
      }
    }
    ctx.putImageData(data, 0, 0);
    var padX = Math.max(2, Math.round((xb[1] - xb[0] + 1) * 0.015));
    var padY = Math.max(2, Math.round((yb[1] - yb[0] + 1) * 0.015));
    var bx = Math.max(0, xb[0] - padX), by = Math.max(0, yb[0] - padY);
    return { canvas: canvas, x: bx, y: by,
             w: Math.min(w - bx, xb[1] - xb[0] + 1 + padX * 2),
             h: Math.min(h - by, yb[1] - yb[0] + 1 + padY * 2) };
  }
  function compositePolished(cutoutBlob) {
    return decodeImage(cutoutBlob).then(function (img) {
      var size = 900, canvas = document.createElement('canvas');
      canvas.width = size; canvas.height = size;
      var ctx = canvas.getContext('2d');
      var grad = ctx.createLinearGradient(0, 0, size, size);
      grad.addColorStop(0, '#FFF7E8'); grad.addColorStop(0.55, '#FFE8C2'); grad.addColorStop(1, '#FDBA74');
      ctx.fillStyle = grad; ctx.fillRect(0, 0, size, size);
      var glow = ctx.createRadialGradient(size / 2, size * 0.42, 60, size / 2, size * 0.42, size * 0.62);
      glow.addColorStop(0, 'rgba(255,255,255,0.85)'); glow.addColorStop(1, 'rgba(255,255,255,0)');
      ctx.fillStyle = glow; ctx.fillRect(0, 0, size, size);
      var subject = cleanCutout(img);
      // Zoom: subject's long side fills ~87% of the frame.
      var maxSide = size * 0.87;
      var scale = Math.min(maxSide / subject.w, maxSide / subject.h);
      var dw = subject.w * scale, dh = subject.h * scale;
      var dx = (size - dw) / 2, dy = (size - dh) / 2 - size * 0.01;
      // Shadow close + small, hugging the subject's base.
      ctx.save();
      ctx.fillStyle = 'rgba(124,45,18,0.24)';
      ctx.beginPath();
      ctx.ellipse(size / 2, dy + dh + size * 0.012,
        Math.max(size * 0.10, dw * 0.40), Math.max(10, size * 0.028), 0, 0, Math.PI * 2);
      try { ctx.filter = 'blur(13px)'; } catch (e) {}
      ctx.fill(); ctx.restore();
      ctx.drawImage(subject.canvas, subject.x, subject.y, subject.w, subject.h, dx, dy, dw, dh);
      sharpen(ctx, size, 0.45);
      return canvasBlob(canvas, 0.9);
    });
  }
  function removeBackgroundFree(file, onProgress) {
    // Dynamic import: model (~44MB smallest ISNet quint8) downloads only
    // on first staff upload, then browser-cached. No API key, no cost.
    var timeout = new Promise(function (_, reject) {
      setTimeout(function () { reject(new Error('background removal timed out')); }, 240000);
    });
    var work = import('https://cdn.jsdelivr.net/npm/@imgly/background-removal@1.7.0/+esm')
      .then(function (mod) {
        var removeBackground = mod.removeBackground || mod.default;
        if (!removeBackground) throw new Error('background removal unavailable');
        return removeBackground(file, {
          model: 'isnet_quint8',
          output: { format: 'image/png', type: 'foreground' },
          progress: function (key, current, total) {
            if (onProgress && total > 0) onProgress(key, Math.round(current / total * 100));
          }
        });
      });
    return Promise.race([work, timeout]);
  }
  function onPhotoSelected(ev) {
    var file = ev.target.files && ev.target.files[0];
    if (!file) return;
    var status = $('pfPhotoStatus');
    photoState.remove = false;
    status.textContent = '✨ Polishing photo… enhance + crop';
    enhanceSquare(file).then(function (enhanced) {
      photoState.originalBlob = enhanced;
      $('pfPhotoOriginal').src = URL.createObjectURL(enhanced);
      status.textContent = '✨ Removing background… first time downloads free model (~44 MB, cached after)';
      return removeBackgroundFree(file, function (key, pct) {
        status.textContent = '✨ Removing background… ' + key + ' ' + pct + '%';
      }).then(function (cutout) {
        return compositePolished(cutout);
      }).then(function (polished) {
        photoState.polishedBlob = polished;
        $('pfPhotoPolished').src = URL.createObjectURL(polished);
        status.textContent = '✅ Polished! Pilia Original or Polished, dayon Save product.';
      }).catch(function () {
        photoState.polishedBlob = enhanced;
        $('pfPhotoPolished').src = URL.createObjectURL(enhanced);
        status.textContent = '⚠️ Background removal wala ni-work ani nga photo/device — enhanced original ang gamiton. Pwede ra gihapon Save.';
      });
    }).then(function () {
      $('pfPhotoChoices').hidden = false;
      selectPhotoChoice('polished');
    }).catch(function (e) {
      status.textContent = '⚠️ ' + e.message;
    });
  }
  function uploadProductPhoto(productId, blob) {
    var path = productId + '/' + Date.now() + '.jpg';
    var headers = {
      'apikey': CFG.SUPABASE_ANON_KEY || '',
      'Authorization': 'Bearer ' + ((state.session && state.session.access_token) || CFG.SUPABASE_ANON_KEY || ''),
      'Content-Type': 'image/jpeg', 'x-upsert': 'true'
    };
    return fetch(CFG.SUPABASE_URL + '/storage/v1/object/botsilog-images/' + path, {
      method: 'POST', headers: headers, body: blob
    }).then(function (res) {
      if (!res.ok) {
        return res.text().then(function (t) { throw new Error(t || ('upload failed ' + res.status)); });
      }
      return CFG.SUPABASE_URL + '/storage/v1/object/public/botsilog-images/' + path;
    });
  }

  function renderAdminProducts() {
    var q = $('productSearch').value.trim().toLowerCase();
    var list = state.admin.products.filter(function (p) {
      return !q || (p.name + ' ' + p.category + ' ' + p.sku).toLowerCase().indexOf(q) >= 0;
    });
    $('productsList').innerHTML = list.map(function (p) {
      return '<div class="list-card"><div class="head row" style="justify-content:space-between">' +
        '<div class="admin-product-main">' + thumbHtml(p, 'admin-thumb') + '<div><strong>' + esc(p.name) + '</strong>' + (isNewItem(p) ? ' <span class="new-badge">NEW!</span>' : '') + ' <span class="badge">' + esc(p.category) + '</span>' +
        (p.active ? '' : '<span class="badge">Inactive</span>') +
        '<br><span class="muted small">' + esc(p.sku) + ' · ' + esc(cleanDescription(p.description)) + (choicesFor(p).length ? ' · Flavors/choice: ' + esc(choicesFor(p).join(', ')) : '') + '</span></div></div>' +
        '<div><strong>' + formatPeso(p.price_cents) + '</strong> · Stock ' + p.stock + '</div></div>' +
        '<div class="row" style="margin-top:10px"><button class="btn ghost small" data-edit-product="' + p.id + '">Edit</button>' +
        '<button class="btn danger small" data-del-product="' + p.id + '">Delete</button></div></div>';
    }).join('') || '<p class="muted">No products.</p>';
    Array.prototype.forEach.call($('productsList').querySelectorAll('[data-edit-product]'), function (b) {
      b.addEventListener('click', function () {
        var p = state.admin.products.filter(function (x) { return x.id === b.getAttribute('data-edit-product'); })[0];
        if (!p) return;
        $('pfId').value = p.id; $('pfName').value = p.name; $('pfSku').value = p.sku;
        $('pfCategory').value = p.category; $('pfPrice').value = p.price_cents / 100;
        $('pfStock').value = p.stock; $('pfDescription').value = cleanDescription(p.description);
        $('pfFlavors').value = choicesFor(p).join(', '); $('pfNew').checked = isNewItem(p);
        $('pfActive').checked = !!p.active;
        setPhotoCurrent(p.image_url || '');
        $('productFormTitle').textContent = 'Edit product';
        $('productForm').scrollIntoView({ behavior: 'smooth' });
      });
    });
    Array.prototype.forEach.call($('productsList').querySelectorAll('[data-del-product]'), function (b) {
      b.addEventListener('click', function () {
        if (!confirm('Delete this product? Past orders keep their item names.')) return;
        sbFetch('/rest/v1/botsilog_products?id=eq.' + b.getAttribute('data-del-product'), { method: 'DELETE' })
          .then(function () { toast('Product deleted'); loadAdmin(); })
          .catch(function (e) { toast(e.message); });
      });
    });
  }
  function saveProduct(ev) {
    ev.preventDefault();
    var body = {
      name: $('pfName').value.trim(), sku: $('pfSku').value.trim(),
      category: $('pfCategory').value, description: composeDescription($('pfDescription').value, $('pfNew').checked, $('pfFlavors').value),
      price_cents: Math.round(parseFloat($('pfPrice').value) * 100),
      stock: parseInt($('pfStock').value, 10), active: $('pfActive').checked
    };
    var id = $('pfId').value;
    var chosen = chosenPhotoBlob();
    var req = id
      ? sbFetch('/rest/v1/botsilog_products?id=eq.' + id, { method: 'PATCH', prefer: 'return=representation', body: body })
      : sbFetch('/rest/v1/botsilog_products', { method: 'POST', prefer: 'return=representation', body: body });
    req.then(function (rows) {
      var savedId = id || (rows && rows[0] && rows[0].id);
      var photoStep = Promise.resolve();
      if (savedId && photoState.remove) {
        photoStep = sbFetch('/rest/v1/botsilog_products?id=eq.' + savedId,
          { method: 'PATCH', prefer: 'return=minimal', body: { image_url: null } });
      } else if (savedId && chosen) {
        photoStep = uploadProductPhoto(savedId, chosen).then(function (url) {
          return sbFetch('/rest/v1/botsilog_products?id=eq.' + savedId,
            { method: 'PATCH', prefer: 'return=minimal', body: { image_url: url } });
        });
      }
      return photoStep.then(function () {
        toast(chosen ? 'Product + photo saved 📸' : 'Product saved');
      }).catch(function (e) {
        toast('Product saved, pero photo wala: ' + photoSetupHint(e), 7000);
      });
    }).then(function () { resetProductForm(); loadAdmin(); loadProducts(); })
      .catch(function (e) { toast(e.message); });
  }
  function resetProductForm() {
    $('productForm').reset(); $('pfId').value = ''; $('pfActive').checked = true; $('pfNew').checked = false; $('pfFlavors').value = '';
    setPhotoCurrent('');
    $('productFormTitle').textContent = 'Add product';
  }
  function renderCustomers() {
    var q = $('customerSearch').value.trim().toLowerCase();
    var list = state.admin.customers.filter(function (c) {
      return !q || (c.name + ' ' + c.phone + ' ' + c.address).toLowerCase().indexOf(q) >= 0;
    });
    $('customersList').innerHTML = list.map(function (c) {
      var orders = state.admin.orders.filter(function (o) { return o.customer_id === c.id; }).length;
      return '<div class="list-card"><div class="row" style="justify-content:space-between">' +
        '<div><strong>' + esc(c.name) + '</strong><br>' +
        '<span class="muted small">' + esc(c.phone) + (c.address ? ' · ' + esc(c.address) : '') +
        ' · ' + orders + ' order(s)</span></div>' +
        '<button class="btn danger small" data-del-customer="' + c.id + '">Delete customer</button></div></div>';
    }).join('') || '<p class="muted">No customers yet.</p>';
    Array.prototype.forEach.call($('customersList').querySelectorAll('[data-del-customer]'), function (b) {
      b.addEventListener('click', function () {
        var c = state.admin.customers.filter(function (x) { return x.id === b.getAttribute('data-del-customer'); })[0];
        if (!confirm('Delete customer ' + (c ? c.name : '') + '? Their past orders will stay, only the customer record is removed.')) return;
        sbFetch('/rest/v1/botsilog_customers?id=eq.' + b.getAttribute('data-del-customer'), { method: 'DELETE' })
          .then(function () { toast('Customer deleted'); loadAdmin(); })
          .catch(function (e) { toast('Could not delete customer: ' + e.message); });
      });
    });
  }
  function renderPayments() {
    var q = $('paymentSearch').value.trim().toLowerCase();
    var byId = {}; state.admin.orders.forEach(function (o) { byId[o.id] = o; });
    var list = state.admin.payments.filter(function (p) {
      var o = byId[p.order_id] || {};
      return !q || ((o.order_number || '') + ' ' + p.method + ' ' + p.reference).toLowerCase().indexOf(q) >= 0;
    });
    $('paymentsList').innerHTML = list.map(function (p) {
      var o = byId[p.order_id] || {};
      return '<div class="list-card"><div class="row" style="justify-content:space-between">' +
        '<div><strong>' + formatPeso(p.amount_cents) + '</strong> · ' + esc(p.method) +
        (p.reference ? ' · Ref ' + esc(p.reference) : '') +
        '<br><span class="muted small">' + esc(o.order_number || '') + ' · ' + esc(o.customer_name || '') + ' · ' +
        new Date(p.paid_at).toLocaleString('en-PH', { timeZone: 'Asia/Manila' }) + '</span></div>' +
        '<button class="btn danger small" data-del-payment="' + p.id + '">Delete</button></div></div>';
    }).join('') || '<p class="muted">No payments yet.</p>';
    Array.prototype.forEach.call($('paymentsList').querySelectorAll('[data-del-payment]'), function (b) {
      b.addEventListener('click', function () {
        if (!confirm('Delete this payment record?')) return;
        sbFetch('/rest/v1/botsilog_payments?id=eq.' + b.getAttribute('data-del-payment'), { method: 'DELETE' })
          .then(function () { toast('Payment deleted'); loadAdmin(); })
          .catch(function (e) { toast(e.message); });
      });
    });
  }
  function downloadCsv(filename, rows) {
    var csv = rows.map(function (r) { return r.map(csvCell).join(','); }).join('\n');
    var a = document.createElement('a');
    a.href = URL.createObjectURL(new Blob([csv], { type: 'text/csv' }));
    a.download = filename; a.click();
    URL.revokeObjectURL(a.href);
  }
  function exportOrders() {
    var rows = [['Order number', 'Date', 'Customer', 'Phone', 'Fulfillment', 'Address', 'Status',
      'Preferred payment', 'Items', 'Total PHP', 'Paid PHP', 'Balance PHP', 'Note']];
    state.admin.orders.forEach(function (o) {
      var paid = paidFor(o.id);
      rows.push([o.order_number, o.created_at, o.customer_name, o.customer_phone, o.fulfillment,
        o.address, o.status, o.preferred_payment,
        itemsFor(o.id).map(function (i) { return i.quantity + 'x ' + i.product_name; }).join('; '),
        (o.total_cents / 100).toFixed(2), (paid / 100).toFixed(2),
        (Math.max(o.total_cents - paid, 0) / 100).toFixed(2), o.note]);
    });
    downloadCsv('botsilog-orders.csv', rows);
  }
  function exportPayments() {
    var byId = {}; state.admin.orders.forEach(function (o) { byId[o.id] = o; });
    var rows = [['Date', 'Order number', 'Customer', 'Amount PHP', 'Method', 'Reference', 'Note']];
    state.admin.payments.forEach(function (p) {
      var o = byId[p.order_id] || {};
      rows.push([p.paid_at, o.order_number || '', o.customer_name || '',
        (p.amount_cents / 100).toFixed(2), p.method, p.reference, p.note]);
    });
    downloadCsv('botsilog-payments.csv', rows);
  }

  /* ----------------------------------------------------------------- nav */
  function showView(name) {
    currentView = name;
    if (name === 'staff') markPendingSeen();
    ['shop', 'track', 'staff'].forEach(function (v) {
      $('view-' + v).hidden = v !== name;
    });
    Array.prototype.forEach.call(document.querySelectorAll('[data-nav]'), function (b) {
      if (b.classList.contains('navbtn')) b.classList.toggle('active', b.getAttribute('data-nav') === name);
    });
    window.scrollTo({ top: 0, behavior: 'smooth' });
    if (name === 'track') { renderSavedTrack(); startTrackAutoRefresh(); }
  }
  Array.prototype.forEach.call(document.querySelectorAll('[data-nav]'), function (b) {
    b.addEventListener('click', function (ev) { ev.preventDefault(); showView(b.getAttribute('data-nav')); });
  });
  $('searchInput').addEventListener('input', function () { state.search = this.value; renderMenu(); });
  $('cartBtn').addEventListener('click', function () { renderCart(); $('cartOverlay').hidden = false; });
  $('cartClose').addEventListener('click', function () { $('cartOverlay').hidden = true; });
  $('cartOverlay').addEventListener('click', function (ev) { if (ev.target === this) this.hidden = true; });
  $('checkoutOpen').addEventListener('click', function () {
    if (cartCount(state.cart) < 1) { toast('Your cart is empty'); return; }
    $('cartOverlay').hidden = true;
    renderCart();
    paymentReady = false; $('coPayRef').value = '';
    $('checkoutOverlay').hidden = false;
    updatePaymentUi();
  });
  $('checkoutClose').addEventListener('click', closeCheckout);
  Array.prototype.forEach.call(document.querySelectorAll('input[name=fulfillment]'), function (r) {
    r.addEventListener('change', function () {
      var wrap = $('coAddressWrap');
      var showAddr = document.querySelector('input[name=fulfillment]:checked').value === 'delivery';
      wrap.hidden = !showAddr;
      wrap.classList.remove('addr-reveal');
      if (showAddr) { void wrap.offsetWidth; wrap.classList.add('addr-reveal'); $('coAddress').focus(); }
    });
  });
  $('checkoutForm').addEventListener('submit', placeOrder);
  $('coPayment').addEventListener('change', function () {
    paymentReady = false;
    updatePaymentUi();
    if (this.value !== 'cash') setTimeout(openPaymentSheet, 200);
  });
  $('coPayRef').addEventListener('input', updatePaymentUi);
  $('payInfo').addEventListener('click', openPaymentSheet);
  $('paymentClose').addEventListener('click', closePaymentSheet);
  $('paymentOverlay').addEventListener('click', function (ev) { if (ev.target === this) closePaymentSheet(); });
  $('confirmPaymentBtn').addEventListener('click', function () {
    var ref = $('sheetPayRef').value.trim();
    if (ref.length < 4) { $('paymentError').textContent = 'Palihug isulod ang reference number.'; return; }
    $('coPayRef').value = ref; paymentReady = true;
    $('checkoutError').textContent = '';
    closePaymentSheet(); updatePaymentUi();
    toast('Payment reference saved ✅ Pwede na mo-place order.');
  });
  $('detailClose').addEventListener('click', closeDetail);
  $('detailOverlay').addEventListener('click', function (ev) { if (ev.target === this) closeDetail(); });
  $('detailInc').addEventListener('click', function () { detail.qty += 1; updateDetail(); });
  $('detailDec').addEventListener('click', function () { detail.qty -= 1; updateDetail(); });
  $('detailAdd').addEventListener('click', function () {
    var variant = $('detailChoiceWrap').hidden ? '' : $('detailChoice').value;
    if (addToCart(detail.id, detail.qty, variant, $('detailNote').value.trim())) closeDetail();
  });
  $('catClose').addEventListener('click', closeCategory);
  $('catOverlay').addEventListener('click', function (ev) { if (ev.target === this) closeCategory(); });
  document.addEventListener('keydown', function (ev) {
    if (ev.key !== 'Escape') return;
    if (!$('detailOverlay').hidden) closeDetail();
    else if (!$('catOverlay').hidden) closeCategory();
  });
  $('trackForm').addEventListener('submit', trackOrder);
  $('loginForm').addEventListener('submit', login);
  $('logoutBtn').addEventListener('click', function () {
    stopOrderPolling();
    saveSession(null);
    $('staffAdmin').hidden = true; $('staffLogin').hidden = false;
  });
  $('refreshAdmin').addEventListener('click', loadAdmin);
  $('soundToggle').addEventListener('click', function () {
    soundOn = !soundOn;
    this.textContent = soundOn ? '🔔 Sound on' : '🔕 Sound off';
    if (soundOn) playChime();
    toast(soundOn ? 'New-order sound on 🔔' : 'New-order sound off 🔕');
  });
  document.addEventListener('pointerdown', function () { if (state.session) ensureAudio(); });
  Array.prototype.forEach.call(document.querySelectorAll('[data-admin-tab]'), function (b) {
    b.addEventListener('click', function () {
      Array.prototype.forEach.call(document.querySelectorAll('[data-admin-tab]'), function (x) {
        x.classList.toggle('active', x === b);
        $('admin-' + x.getAttribute('data-admin-tab')).hidden = x !== b;
      });
    });
  });
  $('orderSearch').addEventListener('input', renderOrders);
  $('orderStatusFilter').addEventListener('change', renderOrders);
  $('productSearch').addEventListener('input', renderAdminProducts);
  $('customerSearch').addEventListener('input', renderCustomers);
  $('paymentSearch').addEventListener('input', renderPayments);
  $('productForm').addEventListener('submit', saveProduct);
  if ($('pfPhoto')) $('pfPhoto').addEventListener('change', onPhotoSelected);
  Array.prototype.forEach.call(document.querySelectorAll('.photo-choice'), function (card) {
    card.addEventListener('click', function () {
      selectPhotoChoice(card.getAttribute('data-photo-choice'));
    });
  });
  Array.prototype.forEach.call(document.querySelectorAll('input[name=pfPhotoChoice]'), function (r) {
    r.addEventListener('change', syncPhotoChoiceUI);
  });
  syncPhotoChoiceUI();
  if ($('pfPhotoRemove')) $('pfPhotoRemove').addEventListener('click', function () {
    photoState.remove = true; photoState.originalBlob = null; photoState.polishedBlob = null;
    $('pfPhotoCurrent').hidden = true; $('pfPhotoChoices').hidden = true;
    $('pfPhotoStatus').textContent = 'Photo will be removed when you tap Save product.';
  });
  $('pfReset').addEventListener('click', resetProductForm);
  $('exportOrders').addEventListener('click', exportOrders);
  $('exportPayments').addEventListener('click', exportPayments);

  /* ----------------------------------------------------------------- PWA */
  /* Download / Install Online Order App — matik, no instructions popup.
     Android: direct Botsilog.apk download. iOS: native Share sheet.
     Desktop: native install prompt. Hidden when already installed. */
  var installBtn = $('installBtn');
  function downloadApk() {
    toast('Downloading Botsilog Native App v5.3… 📲', 4500);
    Promise.all(['botsilog-apk.js', 'botsilog-apk-2.js'].map(function (f) {
        return fetch(f + '?v=50&t=' + Date.now(), { cache: 'no-store' })
          .then(function (r) { if (!r.ok) throw new Error('apk fetch'); return r.text(); });
      }))
      .then(function (parts) {
        var b64 = parts.map(function (txt) {
          return txt.replace(/^[^"]*"/, '').replace(/";?\s*$/, '');
        }).join('');
        var bin = atob(b64);
        var bytes = new Uint8Array(bin.length);
        for (var i = 0; i < bin.length; i++) bytes[i] = bin.charCodeAt(i);
        var blob = new Blob([bytes], { type: 'application/vnd.android.package-archive' });
        var url = URL.createObjectURL(blob);
        var link = document.createElement('a');
        link.href = url; link.download = 'Botsilog-v5.3.apk';
        document.body.appendChild(link); link.click(); link.remove();
        toast('Na-download ang Native App v5.3 — ablihi aron ma-install 📲', 5000);
        setTimeout(function () { URL.revokeObjectURL(url); }, 60000);
      })
      .catch(function () { toast('Wala ma-download, sulayi balik 📲'); });
  }
  function onInstallClick() {
    var ua = navigator.userAgent || '';
    var isIos = /iPhone|iPad|iPod/i.test(ua) ||
      (navigator.platform === 'MacIntel' && navigator.maxTouchPoints > 1 && !/Android/i.test(ua));
    if (isIos) {
      if (navigator.share) navigator.share({ title: 'Botsilog — Online Order App', url: location.href }).catch(function () {});
      else toast('Tap Share, dayon Add to Home Screen 📲');
      return;
    }
    /* Android incl. Desktop-site UA (no "Android" token), touch laptops,
       and desktop: ALWAYS the native APK, never the PWA install prompt. */
    downloadApk();
  }
  if (installBtn) installBtn.addEventListener('click', onInstallClick);
  window.addEventListener('beforeinstallprompt', function (ev) { ev.preventDefault(); });
  if ('serviceWorker' in navigator) {
    // Force-update: when a new service worker takes control, reload once
    // (guarded) so open tabs/apps cannot stay on an old cached layout.
    var hadController = !!navigator.serviceWorker.controller;
    var swReloaded = false;
    try { swReloaded = sessionStorage.getItem('botsilog-sw-reloaded') === '50'; } catch (e) {}
    function swReloadSafe() {
      if (anyOverlayOpen()) return false;
      var ae = document.activeElement;
      if (ae && /INPUT|TEXTAREA|SELECT/.test(ae.tagName || '') && ae.value) return false;
      if (cartCount(state.cart) > 0 && currentView === 'shop') return false;
      return true;
    }
    navigator.serviceWorker.addEventListener('controllerchange', function () {
      if (!hadController || swReloaded) return; // first install: no reload
      swReloaded = true;
      var tryReload = function () {
        if (!swReloadSafe()) { setTimeout(tryReload, 5000); return; }
        try { sessionStorage.setItem('botsilog-sw-reloaded', '50'); } catch (e) {}
        window.location.reload();
      };
      tryReload();
    });
    navigator.serviceWorker.register('sw.js').then(function (reg) {
      if (reg && reg.update) reg.update();
    }).catch(function () { /* offline cache is optional */ });
  }

  /* Shared/customer link ALWAYS opens the shop first — never Staff.
     Staff login appears only when the Staff button is tapped, and the
     email field stays empty unless this device previously signed in
     successfully (no staff email shown to signed-out visitors). */
  try {
    var rememberedStaffEmail = localStorage.getItem('botsilog_staff_email') || '';
    if (rememberedStaffEmail) $('loginEmail').value = rememberedStaffEmail;
  } catch (e) {}
  showView('shop');
  renderChips();
  renderMenu();
  renderCart();
  loadProducts();
  if (state.session && state.session.access_token) showAdmin();
})();
