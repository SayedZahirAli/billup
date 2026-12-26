// BillUp web: screens. Data and sync rules live in core.js.
(function () {
  'use strict';
  var Core = BillCore;
  var KEY_NAME = 'billup_web_key', DATA_NAME = 'billup_web_data';

  function lsGet(k) { try { return localStorage.getItem(k); } catch (e) { return null; } }
  function lsSet(k, v) { try { localStorage.setItem(k, v); } catch (e) {} }
  function lsDel(k) { try { localStorage.removeItem(k); } catch (e) {} }
  function $(id) { return document.getElementById(id); }
  function esc(s) {
    return String(s == null ? '' : s).replace(/[&<>"']/g, function (c) {
      return { '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' }[c];
    });
  }
  function fmtDate(ms) { return new Date(ms).toLocaleString(); }
  function plain(v) { return String(Number(v)); }

  var key = lsGet(KEY_NAME) || '';
  var model = new Core.Model({
    load: function () { try { return JSON.parse(lsGet(DATA_NAME)); } catch (e) { return null; } },
    save: function (d) { lsSet(DATA_NAME, JSON.stringify(d)); }
  });

  var tab = 'new';
  var cart = [];
  var editingId = null;
  var syncing = false, again = false, timer = null, lastError = '';
  var productFilter = '', productMsg = '';
  var pf = { sort: 'az', min: '', max: '', from: '' };

  var toastTimer;
  function toast(text) {
    var t = $('toast');
    t.textContent = text;
    t.classList.add('show');
    clearTimeout(toastTimer);
    toastTimer = setTimeout(function () { t.classList.remove('show'); }, 2600);
  }

  // ---------- server ----------
  function post(req) {
    var ctl = new AbortController();
    var to = setTimeout(function () { ctl.abort(); }, 25000);
    return fetch('/api/sync', {
      method: 'POST',
      headers: { 'Content-Type': 'application/json', 'x-sync-key': key },
      body: JSON.stringify(req),
      signal: ctl.signal
    }).then(function (res) {
      clearTimeout(to);
      if (res.status === 401) { var e = new Error('Wrong sync key'); e.code = 401; throw e; }
      if (!res.ok) throw new Error('Server replied ' + res.status);
      return res.json();
    }, function (err) {
      clearTimeout(to);
      throw err.name === 'AbortError' ? new Error('The server did not answer in time') : err;
    });
  }

  // A loading box that blocks clicks while the person waits for a sync.
  function setBusy(on, text) {
    $('busyText').textContent = text || 'Syncing your data...';
    $('busy').hidden = !on;
  }
  $('busySkip').addEventListener('click', function () { setBusy(false); });

  function setStatus() {
    var el = $('status');
    if (syncing) { el.innerHTML = '<span class="mini"></span> Syncing...'; el.className = ''; return; }
    if (lastError) { el.textContent = lastError; el.className = 'err'; return; }
    el.className = '';
    el.textContent = model.lastSyncMs ? 'Synced ' + new Date(model.lastSyncMs).toLocaleTimeString() : 'Not synced yet';
  }

  function scheduleSync(ms) {
    clearTimeout(timer);
    timer = setTimeout(doSync, ms);
  }

  function doSync(blocking) {
    if (!key) return Promise.resolve();
    if (syncing) { again = true; return Promise.resolve(); }
    syncing = true; lastError = ''; setStatus();
    if (blocking === true) setBusy(true);
    return model.sync(post).then(function (r) {
      afterSync(r);
    }).catch(function (e) {
      if (e.code === 401) { forceLogin('The sync key was not accepted.'); return; }
      lastError = 'Sync failed: ' + e.message;
    }).then(function () {
      syncing = false;
      setBusy(false);
      setStatus();
      if (again) { again = false; scheduleSync(300); }
    });
  }

  function afterSync(r) {
    if (r.changed) again = true;
    if (document.querySelector('dialog[open]')) return;
    if (tab === 'new') { renderSuggestions(); renderCart(); }
    else if (!(document.activeElement && document.activeElement.tagName === 'INPUT')) renderView();
  }

  // ---------- login ----------
  function forceLogin(msg) {
    key = '';
    lsDel(KEY_NAME);
    showLogin(msg);
  }
  function showLogin(msg) {
    $('app').hidden = true;
    $('login').hidden = false;
    $('loginErr').textContent = msg || '';
    $('keyInput').value = '';
    $('keyInput').focus();
  }
  function showApp() {
    $('login').hidden = true;
    $('app').hidden = false;
    renderAll();
  }
  $('loginForm').addEventListener('submit', function (e) {
    e.preventDefault();
    var k = $('keyInput').value.trim();
    if (!k) return;
    key = k;
    $('loginBtn').disabled = true;
    $('loginErr').textContent = 'Checking...';
    model.sync(post).then(function (r) {
      lsSet(KEY_NAME, key);
      showApp();
      afterSync(r);
      setStatus();
    }).catch(function (err) {
      key = '';
      $('loginErr').textContent = err.code === 401 ? 'Wrong sync key.' : 'Could not connect: ' + err.message;
    }).then(function () { $('loginBtn').disabled = false; });
  });
  $('logoutBtn').addEventListener('click', function () {
    function out() { lsDel(KEY_NAME); lsDel(DATA_NAME); location.reload(); }
    setBusy(true, 'Saving your changes...');
    model.sync(post).then(out).catch(function () {
      setBusy(false);
      if (confirm('Could not sync. Changes made on this computer since the last sync will be lost. Log out anyway?')) out();
    });
  });
  $('syncBtn').addEventListener('click', function () { doSync(true).then(function () { toast(lastError || 'Synced'); }); });

  // ---------- tabs ----------
  $('tabs').addEventListener('click', function (e) {
    var b = e.target.closest('button[data-tab]');
    if (!b) return;
    tab = b.getAttribute('data-tab');
    renderAll();
  });
  function renderAll() {
    Array.prototype.forEach.call($('tabs').children, function (b) {
      b.classList.toggle('on', b.getAttribute('data-tab') === tab);
    });
    renderView();
    setStatus();
  }
  function renderView() {
    if (tab === 'new') renderNew();
    else if (tab === 'bills') renderBills();
    else renderProducts();
  }

  // ---------- new bill ----------
  function cartTotal() { return cart.reduce(function (s, i) { return s + i.price * i.qty; }, 0); }

  function renderNew() {
    var editing = editingId ? model.bills.find(function (b) { return b.id === editingId; }) : null;
    $('view').innerHTML =
      '<div class="grid">' +
      '<section class="card"><h2>Add items</h2>' +
      '<input id="q" type="search" placeholder="Search products..." autocomplete="off">' +
      '<div class="sug" id="sug"></div>' +
      '<details><summary>Add a custom item</summary>' +
      '<label for="cName">Item name</label><input id="cName" type="text">' +
      '<label for="cPrice">Price</label><input id="cPrice" type="number" step="any" min="0">' +
      '<div style="margin-top:10px"><button id="cAdd">Add to bill</button></div></details></section>' +
      '<section class="card"><h2>' + (editing ? 'Editing ' + esc(Core.billLabel(editing)) : 'Bill') + '</h2>' +
      '<div class="tablewrap" id="cart"></div>' +
      '<div class="total"><span>Total</span><span id="total"></span></div>' +
      '<div class="row" style="margin-top:14px">' +
      '<button class="primary" id="save">' + (editing ? 'Update bill' : 'Save bill') + '</button>' +
      '<button id="savePrint">' + (editing ? 'Update and print' : 'Save and print') + '</button>' +
      (editing ? '<button id="cancelEdit">Cancel edit</button>' : '') +
      '</div></section></div>';
    renderSuggestions();
    renderCart();
    $('q').addEventListener('input', renderSuggestions);
    $('q').addEventListener('keydown', function (e) {
      if (e.key === 'Enter') {
        e.preventDefault();
        var first = $('sug').querySelector('button[data-pid]');
        if (first) first.click();
      }
    });
    $('sug').addEventListener('click', function (e) {
      var b = e.target.closest('button[data-pid]');
      if (!b) return;
      var p = model.products.find(function (x) { return x.id === b.getAttribute('data-pid'); });
      if (p) { addToCart(p.name, p.price); $('q').focus(); }
    });
    $('cAdd').addEventListener('click', function () {
      var name = $('cName').value.trim(), price = Number($('cPrice').value);
      if (!name || !isFinite(price) || $('cPrice').value === '') { toast('Enter a name and a price'); return; }
      addToCart(name, price);
      $('cName').value = ''; $('cPrice').value = '';
    });
    $('cart').addEventListener('input', function (e) {
      var inp = e.target.closest('input[data-qty]');
      if (!inp) return;
      var i = Number(inp.getAttribute('data-qty'));
      var q = parseInt(inp.value, 10);
      if (cart[i] && q > 0) {
        cart[i].qty = q;
        var amt = inp.closest('tr').querySelector('.amt');
        if (amt) amt.textContent = Core.money(cart[i].price * q);
        $('total').textContent = Core.money(cartTotal());
      }
    });
    $('cart').addEventListener('click', function (e) {
      var b = e.target.closest('button[data-rm]');
      if (!b) return;
      cart.splice(Number(b.getAttribute('data-rm')), 1);
      renderCart();
    });
    $('save').addEventListener('click', function () { saveCurrentBill(false); });
    $('savePrint').addEventListener('click', function () { saveCurrentBill(true); });
    var ce = $('cancelEdit');
    if (ce) ce.addEventListener('click', function () { cart = []; editingId = null; renderNew(); });
  }

  function addToCart(name, price) {
    var ex = cart.find(function (i) { return i.name === name && i.price === price; });
    if (ex) ex.qty += 1; else cart.push({ name: name, price: price, qty: 1 });
    renderCart();
  }

  function renderSuggestions() {
    var box = $('sug'), q = $('q');
    if (!box || !q) return;
    var term = q.value.trim().toLowerCase();
    var list = model.products.filter(function (p) { return !term || p.name.toLowerCase().indexOf(term) >= 0; })
      .sort(function (a, b) { return a.name.localeCompare(b.name); }).slice(0, 12);
    if (!list.length) {
      box.innerHTML = '<div class="muted">' + (model.products.length ? 'No product matches.' : 'No products yet. Add some in the Products tab.') + '</div>';
      return;
    }
    box.innerHTML = list.map(function (p) {
      return '<button type="button" data-pid="' + esc(p.id) + '"><span>' + esc(p.name) + '</span><span>' + Core.money(p.price) + '</span></button>';
    }).join('');
  }

  function renderCart() {
    var el = $('cart');
    if (!el) return;
    if (!cart.length) {
      el.innerHTML = '<p class="muted">The bill is empty. Pick a product on the left.</p>';
    } else {
      el.innerHTML = '<table><thead><tr><th>Item</th><th class="num">Rate</th><th>Qty</th><th class="num">Amount</th><th></th></tr></thead><tbody>' +
        cart.map(function (i, n) {
          return '<tr><td>' + esc(i.name) + '</td><td class="num">' + Core.money(i.price) + '</td>' +
            '<td><input type="number" min="1" step="1" value="' + i.qty + '" data-qty="' + n + '"></td>' +
            '<td class="num amt">' + Core.money(i.price * i.qty) + '</td>' +
            '<td><button class="small danger" data-rm="' + n + '" title="Remove">&times;</button></td></tr>';
        }).join('') + '</tbody></table>';
    }
    $('total').textContent = Core.money(cartTotal());
  }

  function saveCurrentBill(print) {
    if (!cart.length) { toast('The bill is empty'); return; }
    var wasEditing = !!editingId;
    var b = model.saveBill(cart, editingId);
    cart = []; editingId = null;
    toast(wasEditing ? 'Bill updated' : 'Bill saved');
    renderNew();
    scheduleSync(300);
    if (print) printBill(b);
  }

  // ---------- bills ----------
  function renderBills() {
    var bills = model.bills;
    if (!bills.length) { $('view').innerHTML = '<div class="card"><p class="muted">No bills yet.</p></div>'; return; }
    $('view').innerHTML = '<div class="card tablewrap"><table><thead><tr><th>Bill</th><th>Date</th><th>Items</th><th class="num">Total</th><th></th></tr></thead><tbody>' +
      bills.map(function (b) {
        var items = b.items.map(function (i) { return esc(i.name) + ' x' + i.qty; }).join(', ');
        return '<tr><td><b>' + esc(Core.billLabel(b)) + '</b></td><td>' + esc(fmtDate(b.date)) + '</td>' +
          '<td class="muted">' + items + '</td><td class="num">' + Core.money(Core.billTotal(b)) + '</td>' +
          '<td style="white-space:nowrap"><button class="small" data-act="edit" data-id="' + esc(b.id) + '">Edit</button> ' +
          '<button class="small" data-act="print" data-id="' + esc(b.id) + '">Print</button> ' +
          '<button class="small danger" data-act="del" data-id="' + esc(b.id) + '">Delete</button></td></tr>';
      }).join('') + '</tbody></table></div>';
    $('view').querySelector('table').addEventListener('click', function (e) {
      var btn = e.target.closest('button[data-act]');
      if (!btn) return;
      var b = model.bills.find(function (x) { return x.id === btn.getAttribute('data-id'); });
      if (!b) return;
      var act = btn.getAttribute('data-act');
      if (act === 'edit') {
        cart = b.items.map(function (i) { return { name: i.name, price: i.price, qty: i.qty }; });
        editingId = b.id; tab = 'new'; renderAll();
      } else if (act === 'print') printBill(b);
      else if (act === 'del' && confirm('Delete ' + Core.billLabel(b) + ' (' + Core.money(Core.billTotal(b)) + ')? This cannot be undone.')) {
        model.removeBill(b.id);
        if (editingId === b.id) { cart = []; editingId = null; }
        renderBills();
        scheduleSync(300);
      }
    });
  }

  function printBill(b) {
    var w = window.open('', '_blank');
    if (!w) { toast('Please allow pop-ups to print'); return; }
    var rows = b.items.map(function (i) {
      return '<tr><td>' + esc(i.name) + '</td><td class="r">' + i.qty + '</td><td class="r">' + Core.money(i.price) +
        '</td><td class="r">' + Core.money(i.price * i.qty) + '</td></tr>';
    }).join('');
    w.document.write('<!DOCTYPE html><html><head><meta charset="utf-8"><title>' + esc(Core.billLabel(b)) + '</title><style>' +
      'body{font-family:system-ui,sans-serif;max-width:420px;margin:24px auto;color:#000}h1{font-size:20px;margin:0}' +
      'table{width:100%;border-collapse:collapse;margin-top:14px}th,td{padding:6px 4px;border-bottom:1px solid #ccc;font-size:14px;text-align:left}' +
      '.r{text-align:right}.t{font-size:18px;font-weight:700;text-align:right;margin-top:12px}.m{color:#555;font-size:13px}' +
      '</style></head><body><h1>BillUp</h1><div class="m">' + esc(Core.billLabel(b)) + ' &middot; ' + esc(fmtDate(b.date)) + '</div>' +
      '<table><thead><tr><th>Item</th><th class="r">Qty</th><th class="r">Rate</th><th class="r">Amount</th></tr></thead><tbody>' + rows + '</tbody></table>' +
      '<div class="t">Total: ' + Core.money(Core.billTotal(b)) + '</div></body></html>');
    w.document.close();
    w.focus();
    setTimeout(function () { w.print(); }, 250);
  }

  // ---------- products ----------
  function renderProducts() {
    var term = productFilter.trim().toLowerCase();
    var lo = parseFloat(pf.min), hi = parseFloat(pf.max);
    var list = model.products.filter(function (p) {
      return (!term || p.name.toLowerCase().indexOf(term) >= 0 || (p.from || '').toLowerCase().indexOf(term) >= 0) &&
        (isNaN(lo) || p.price >= lo) && (isNaN(hi) || p.price <= hi) &&
        (!pf.from || (p.from || '').trim().toLowerCase() === pf.from.toLowerCase());
    });
    var sorts = {
      az: function (a, b) { return a.name.localeCompare(b.name, undefined, { numeric: true, sensitivity: 'base' }); },
      za: function (a, b) { return b.name.localeCompare(a.name, undefined, { numeric: true, sensitivity: 'base' }); },
      sell_up: function (a, b) { return a.price - b.price; },
      sell_down: function (a, b) { return b.price - a.price; },
      buy_up: function (a, b) { return a.purchase - b.purchase; },
      buy_down: function (a, b) { return b.purchase - a.purchase; },
      profit: function (a, b) { return (b.price - b.purchase) - (a.price - a.purchase); },
      newest: function (a, b) { return (b.updatedAt || 0) - (a.updatedAt || 0); },
      oldest: function (a, b) { return (a.updatedAt || 0) - (b.updatedAt || 0); }
    };
    list.sort(sorts[pf.sort] || sorts.az);
    var froms = [];
    model.products.forEach(function (p) { var f = (p.from || '').trim(); if (f && froms.indexOf(f) < 0) froms.push(f); });
    froms.sort(function (a, b) { return a.localeCompare(b); });
    var sortOpts = [['az', 'Name A to Z'], ['za', 'Name Z to A'], ['sell_up', 'Selling price: low to high'], ['sell_down', 'Selling price: high to low'],
      ['buy_up', 'Purchase price: low to high'], ['buy_down', 'Purchase price: high to low'], ['profit', 'Profit: high to low'],
      ['newest', 'Recently changed first'], ['oldest', 'Least recently changed first']];
    $('view').innerHTML =
      (productMsg ? '<div class="msg">' + esc(productMsg) + '</div>' : '') +
      '<div class="card"><div class="row">' +
      '<button class="primary" id="pAdd">+ Add product</button>' +
      '<button id="pUpload">Bulk upload (Excel / CSV)</button>' +
      '<button id="pSample">Sample file</button>' +
      '<button id="pExport">Export CSV</button>' +
      '<input id="pFile" type="file" accept=".csv,.xlsx,.xls,text/csv" hidden>' +
      '<input id="pSearch" type="search" placeholder="Search products..." style="flex:1;min-width:160px" value="' + esc(productFilter) + '">' +
      '</div><div class="row" style="margin-top:10px">' +
      '<label>Sort <select id="fSort">' + sortOpts.map(function (o) { return '<option value="' + o[0] + '"' + (pf.sort === o[0] ? ' selected' : '') + '>' + o[1] + '</option>'; }).join('') + '</select></label>' +
      '<label>Selling price from <input id="fMin" type="number" min="0" step="any" style="width:90px" value="' + esc(pf.min) + '"></label>' +
      '<label>to <input id="fMax" type="number" min="0" step="any" style="width:90px" value="' + esc(pf.max) + '"></label>' +
      '<label>Purchased from <select id="fFrom"><option value="">All</option>' + froms.map(function (f) { return '<option' + (pf.from === f ? ' selected' : '') + '>' + esc(f) + '</option>'; }).join('') + '</select></label>' +
      '<button class="small" id="fClear">Clear filters</button>' +
      '<span class="muted">Showing ' + list.length + ' of ' + model.products.length + '</span>' +
      '</div><p class="muted" style="margin-bottom:0">Columns: Name, Purchase Price, Selling Price, Purchased From. A product with the same name is updated. Photos are only in the phone app.</p></div>' +
      '<div class="card tablewrap">' + (list.length
        ? '<table><thead><tr><th>Name</th><th class="num">Buy</th><th class="num">Sell</th><th>From</th><th></th></tr></thead><tbody>' +
          list.map(function (p) {
            return '<tr><td><b>' + esc(p.name) + '</b></td><td class="num">' + Core.money(p.purchase) + '</td><td class="num">' + Core.money(p.price) +
              '</td><td>' + esc(p.from) + '</td><td style="white-space:nowrap"><button class="small" data-act="edit" data-id="' + esc(p.id) + '">Edit</button> ' +
              '<button class="small danger" data-act="del" data-id="' + esc(p.id) + '">Delete</button></td></tr>';
          }).join('') + '</tbody></table>'
        : '<p class="muted">' + (model.products.length ? 'No product matches.' : 'No products yet.') + '</p>') + '</div>';

    $('pAdd').addEventListener('click', function () { openProductDialog(null); });
    $('pSearch').addEventListener('input', function (e) {
      productFilter = e.target.value;
      var pos = e.target.selectionStart;
      renderProducts();
      var s = $('pSearch'); s.focus(); s.setSelectionRange(pos, pos);
    });
    $('fSort').addEventListener('change', function (e) { pf.sort = e.target.value; renderProducts(); });
    $('fFrom').addEventListener('change', function (e) { pf.from = e.target.value; renderProducts(); });
    ['fMin', 'fMax'].forEach(function (id) {
      $(id).addEventListener('change', function (e) { pf[id === 'fMin' ? 'min' : 'max'] = e.target.value; renderProducts(); });
    });
    $('fClear').addEventListener('click', function () { pf.min = ''; pf.max = ''; pf.from = ''; renderProducts(); });
    $('pUpload').addEventListener('click', function () { $('pFile').click(); });
    $('pFile').addEventListener('change', function (e) { if (e.target.files[0]) importFile(e.target.files[0]); });
    $('pSample').addEventListener('click', function () {
      download('BillUp-products-sample.csv', Core.toCsv([
        ['Name', 'Purchase Price', 'Selling Price', 'Purchased From'],
        ['Cricket ball', 45, 60, 'Raj Sports'], ['Notebook', 18, 25, 'City Stationers'], ['Plastic bucket', 70, 99, 'Shree Plastics']]));
    });
    $('pExport').addEventListener('click', function () {
      var rows = [['Name', 'Purchase Price', 'Selling Price', 'Purchased From']];
      model.products.forEach(function (p) { rows.push([p.name, p.purchase, p.price, p.from]); });
      download('BillUp-products.csv', Core.toCsv(rows));
    });
    var tb = $('view').querySelector('table');
    if (tb) tb.addEventListener('click', function (e) {
      var btn = e.target.closest('button[data-act]');
      if (!btn) return;
      var p = model.products.find(function (x) { return x.id === btn.getAttribute('data-id'); });
      if (!p) return;
      if (btn.getAttribute('data-act') === 'edit') openProductDialog(p);
      else if (confirm('Delete "' + p.name + '"? Old bills are not changed.')) {
        model.removeProduct(p.id); renderProducts(); scheduleSync(300);
      }
    });
  }

  function download(name, text) {
    var blob = new Blob(['\uFEFF' + text], { type: 'text/csv;charset=utf-8' });
    var a = document.createElement('a');
    a.href = URL.createObjectURL(blob); a.download = name;
    document.body.appendChild(a); a.click(); a.remove();
    setTimeout(function () { URL.revokeObjectURL(a.href); }, 1000);
  }

  function importFile(file) {
    var name = file.name.toLowerCase();
    var done = function (rows) {
      productMsg = model.importProducts(rows);
      renderProducts(); scheduleSync(300);
    };
    var fail = function (msg) { productMsg = 'Upload failed. ' + msg; renderProducts(); };
    if (/\.xlsx?$/.test(name)) {
      loadSheetJs().then(function () {
        return file.arrayBuffer();
      }).then(function (buf) {
        var wb = XLSX.read(buf, { type: 'array' });
        var rows = XLSX.utils.sheet_to_json(wb.Sheets[wb.SheetNames[0]], { header: 1, defval: '', raw: true });
        done(rows);
      }).catch(function (e) { fail('Could not read the Excel file (' + e.message + '). Try saving it as CSV.'); });
    } else {
      var fr = new FileReader();
      fr.onload = function () { done(Core.parseCsv(fr.result)); };
      fr.onerror = function () { fail('Could not read the file.'); };
      fr.readAsText(file);
    }
  }
  var sheetPromise = null;
  function loadSheetJs() {
    if (window.XLSX) return Promise.resolve();
    if (!sheetPromise) sheetPromise = new Promise(function (resolve, reject) {
      var s = document.createElement('script');
      s.src = 'https://cdn.jsdelivr.net/npm/xlsx@0.18.5/dist/xlsx.full.min.js';
      s.onload = resolve;
      s.onerror = function () { sheetPromise = null; reject(new Error('the Excel reader could not be loaded')); };
      document.head.appendChild(s);
    });
    return sheetPromise;
  }

  var editingProduct = null;
  function openProductDialog(p) {
    editingProduct = p;
    $('ptitle').textContent = p ? 'Edit product' : 'New product';
    $('pName').value = p ? p.name : '';
    $('pBuy').value = p ? plain(p.purchase) : '';
    $('pSell').value = p ? plain(p.price) : '';
    $('pFrom').value = p ? p.from : '';
    $('pdlg').showModal();
    $('pName').focus();
  }
  $('pCancel').addEventListener('click', function () { $('pdlg').close(); });
  $('pform').addEventListener('submit', function (e) {
    e.preventDefault();
    var f = {
      name: $('pName').value.trim(), purchase: Number($('pBuy').value) || 0,
      price: Number($('pSell').value), from: $('pFrom').value.trim()
    };
    if (!f.name || !isFinite(f.price)) { toast('Enter a name and a selling price'); return; }
    if (editingProduct) model.updateProduct(editingProduct.id, f); else model.addProduct(f);
    $('pdlg').close();
    productMsg = '';
    renderProducts();
    scheduleSync(300);
  });

  // ---------- start ----------
  setInterval(function () { if (key) doSync(); }, 60000);
  document.addEventListener('visibilitychange', function () { if (!document.hidden && key) doSync(); });
  window.addEventListener('online', function () { if (key) doSync(); });

  if (key) { showApp(); doSync(true); } else showLogin('');
})();
