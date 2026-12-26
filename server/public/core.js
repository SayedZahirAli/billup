// BillUp web: data model and sync logic (no screen code, so it can be tested in Node).
(function (root, factory) {
  if (typeof module === 'object' && module.exports) module.exports = factory();
  else root.BillCore = factory();
})(typeof self !== 'undefined' ? self : this, function () {
  'use strict';

  function Model(storage, now) {
    this.storage = storage || { load: function () { return null; }, save: function () {} };
    this.now = now || Date.now;
    var s = this.storage.load() || {};
    this.products = s.products || [];
    this.bills = s.bills || [];
    this.tombP = s.tombP || []; // deleted products: { id, updatedAt }
    this.tombB = s.tombB || [];
    this.cursor = s.cursor || 0;
    this.lastPush = s.lastPush || 0;
    this.lastSyncMs = s.lastSyncMs || 0;
    this._last = 0;
    this.pushedCount = 0;
  }
  var P = Model.prototype;

  P.nextId = function () {
    var t = this.now();
    this._last = t > this._last ? t : this._last + 1;
    return this._last;
  };
  P.newId = function () { return String(this.nextId()); };

  P.save = function () {
    this.storage.save({
      products: this.products, bills: this.bills, tombP: this.tombP, tombB: this.tombB,
      cursor: this.cursor, lastPush: this.lastPush, lastSyncMs: this.lastSyncMs
    });
  };

  function setTomb(list, id, ts) {
    var t = list.find(function (x) { return x.id === id; });
    if (!t) list.push({ id: id, updatedAt: ts });
    else if (ts > t.updatedAt) t.updatedAt = ts;
  }
  function byId(list, id) { return list.find(function (x) { return x.id === id; }); }
  function drop(list, id) {
    var i = list.findIndex(function (x) { return x.id === id; });
    if (i >= 0) list.splice(i, 1);
  }

  // ---- products ----
  P.addProduct = function (f) {
    var id = this.newId();
    this.products.push({
      id: id, name: f.name, purchase: f.purchase || 0, price: f.price || 0,
      from: f.from || '', updatedAt: this.nextId()
    });
    this.save();
    return id;
  };
  P.updateProduct = function (id, f) {
    var p = byId(this.products, id);
    if (!p) return;
    p.name = f.name; p.purchase = f.purchase || 0; p.price = f.price || 0; p.from = f.from || '';
    p.updatedAt = this.nextId();
    this.save();
  };
  P.removeProduct = function (id) {
    drop(this.products, id);
    setTomb(this.tombP, id, this.nextId());
    this.save();
  };

  // ---- bills ----
  P.saveBill = function (items, editingId) {
    var copy = items.map(function (i) { return { name: i.name, price: i.price, qty: i.qty }; });
    var b = editingId ? byId(this.bills, editingId) : null;
    if (b) {
      b.items = copy;
      b.updatedAt = this.nextId();
    } else {
      var id = this.nextId();
      // number 0 = "pending": the server gives the next number of the shared series.
      b = { id: String(id), number: 0, date: id, items: copy, updatedAt: id };
      this.bills.unshift(b);
    }
    this.save();
    return b;
  };
  P.removeBill = function (id) {
    drop(this.bills, id);
    setTomb(this.tombB, id, this.nextId());
    this.save();
  };

  // ---- importing products from a table (CSV or Excel rows) ----
  function cell(row, i) { return String(row[i] == null ? '' : row[i]).trim(); }
  function numOrNull(s) {
    if (s === '') return null;
    var n = Number(s);
    return isFinite(n) ? n : null;
  }
  P.importProducts = function (rows) {
    if (!rows.length) return 'The file is empty.';
    var hasHeader = String(rows[0][0] == null ? '' : rows[0][0]).toLowerCase().indexOf('name') >= 0;
    var h = hasHeader ? rows[0].map(function (x) { return String(x == null ? '' : x).trim().toLowerCase(); }) : [];
    function find(fn, dflt) {
      var i = h.findIndex(fn);
      return i >= 0 ? i : dflt;
    }
    var nameI = find(function (x) { return x.indexOf('name') >= 0; }, 0);
    var fromI = find(function (x) { return x.indexOf('from') >= 0 || x.indexOf('supplier') >= 0; }, 3);
    var sellI = find(function (x) { return x.indexOf('sell') >= 0 || x.indexOf('mrp') >= 0 || x === 'price'; }, 2);
    var buyI = find(function (x) {
      return (x.indexOf('purchase') >= 0 || x.indexOf('cost') >= 0) && x.indexOf('from') < 0;
    }, 1);
    var added = 0, updated = 0, skipped = [];
    for (var r = hasHeader ? 1 : 0; r < rows.length; r++) {
      var row = rows[r];
      if (row.every(function (x) { return String(x == null ? '' : x).trim() === ''; })) continue;
      var name = cell(row, nameI);
      var sell = numOrNull(cell(row, sellI));
      if (!name) { skipped.push('row ' + (r + 1) + ' (no name)'); continue; }
      if (sell === null) { skipped.push('row ' + (r + 1) + ' (selling price is missing or not a number)'); continue; }
      var f = { name: name, purchase: numOrNull(cell(row, buyI)) || 0, price: sell, from: cell(row, fromI) };
      var ex = this.products.find(function (p) { return p.name.toLowerCase() === name.toLowerCase(); });
      if (ex) { this.updateProduct(ex.id, f); updated++; } else { this.addProduct(f); added++; }
    }
    var msg = 'Import done: ' + added + ' added, ' + updated + ' updated, ' + skipped.length + ' skipped.';
    if (skipped.length) msg += ' Skipped: ' + skipped.slice(0, 5).join('; ') + (skipped.length > 5 ? '; ...' : '') + '.';
    return msg;
  };

  // ---- sync ----
  P.buildRequest = function () {
    var full = this.lastPush === 0, lp = this.lastPush;
    function dirty(t) { return full || t > lp; }
    var products = [], bills = [];
    this.products.filter(function (p) { return dirty(p.updatedAt); }).forEach(function (p) {
      products.push({ id: p.id, name: p.name, purchase: p.purchase, price: p.price, from: p.from, updatedAt: p.updatedAt, deleted: false });
    });
    this.tombP.filter(function (t) { return dirty(t.updatedAt); }).forEach(function (t) {
      products.push({ id: t.id, updatedAt: t.updatedAt, deleted: true });
    });
    this.bills.filter(function (b) { return dirty(b.updatedAt); }).forEach(function (b) {
      bills.push({ id: b.id, number: b.number, date: b.date, items: b.items, updatedAt: b.updatedAt, deleted: false });
    });
    this.tombB.filter(function (t) { return dirty(t.updatedAt); }).forEach(function (t) {
      bills.push({ id: t.id, updatedAt: t.updatedAt, deleted: true });
    });
    this.pushedCount = products.length + bills.length;
    // A little overlap with the saved position, so nothing is missed. Receiving a record twice is harmless.
    return { since: Math.max(0, this.cursor - 100), products: products, bills: bills };
  };

  P.apply = function (resp, startMs) {
    var received = 0, numbered = 0, changed = false, receivedProducts = {};
    var self = this;

    (resp.products || []).forEach(function (r) {
      var id = String(r.id), ts = Number(r.updatedAt || 0);
      var local = byId(self.products, id), tomb = byId(self.tombP, id);
      if (r.deleted === true) {
        if (!local || ts >= local.updatedAt) {
          if (local) { drop(self.products, id); received++; }
          setTomb(self.tombP, id, ts);
        }
      } else {
        if (tomb && tomb.updatedAt >= ts) return;
        if (!local || ts > local.updatedAt) {
          var np = { id: id, name: String(r.name || ''), purchase: Number(r.purchase || 0), price: Number(r.price || 0), from: String(r.from || ''), updatedAt: ts };
          if (local) Object.assign(local, np); else self.products.push(np);
          drop(self.tombP, id);
          receivedProducts[id] = true;
          received++;
        }
      }
    });

    (resp.bills || []).forEach(function (r) {
      var id = String(r.id), ts = Number(r.updatedAt || 0);
      var local = byId(self.bills, id), tomb = byId(self.tombB, id);
      if (r.deleted === true) {
        if (!local || ts >= local.updatedAt) {
          if (local) { drop(self.bills, id); received++; }
          setTomb(self.tombB, id, ts);
        }
      } else {
        if (tomb && tomb.updatedAt >= ts) return;
        if (!local || ts >= local.updatedAt) {
          var nb = {
            id: id, number: Number(r.number || 0), date: Number(r.date || id), updatedAt: ts,
            items: (r.items || []).map(function (i) { return { name: String(i.name || ''), price: Number(i.price || 0), qty: Number(i.qty || 1) }; })
          };
          if (!local) { self.bills.push(nb); received++; }
          else if (JSON.stringify(local) !== JSON.stringify(nb)) {
            if (local.number === 0 && nb.number > 0) numbered++; else received++;
            Object.assign(local, nb);
          }
          drop(self.tombB, id);
        }
      }
    });

    this.bills.sort(function (a, b) { return b.date - a.date; });

    // Two phones may both have added a product with the same name: keep the newest one.
    var groups = {};
    this.products.forEach(function (p) {
      var k = p.name.trim().toLowerCase();
      (groups[k] = groups[k] || []).push(p);
    });
    Object.keys(groups).forEach(function (k) {
      var g = groups[k];
      if (g.length < 2 || !g.some(function (p) { return receivedProducts[p.id]; })) return;
      var keep = g.reduce(function (a, b) {
        return (b.updatedAt > a.updatedAt || (b.updatedAt === a.updatedAt && Number(b.id) > Number(a.id))) ? b : a;
      });
      g.forEach(function (p) {
        if (p.id !== keep.id) { drop(self.products, p.id); setTomb(self.tombP, p.id, self.nextId()); changed = true; }
      });
    });

    if (resp.cursor != null) this.cursor = Number(resp.cursor);
    this.lastPush = startMs;
    this.lastSyncMs = this.now();
    this.save();
    return { received: received, numbered: numbered, sent: this.pushedCount, changed: changed };
  };

  /** post(requestObject) must resolve to the server's response object. */
  P.sync = function (post) {
    var self = this;
    var start = this.nextId();
    var req = this.buildRequest();
    return Promise.resolve(post(req)).then(function (resp) { return self.apply(resp, start); });
  };

  // ---- helpers ----
  function billTotal(b) { return b.items.reduce(function (s, i) { return s + i.price * i.qty; }, 0); }
  function money(v) { return '\u20B9' + Number(v).toFixed(2); }
  function billLabel(b) { return b.number > 0 ? 'Bill #' + b.number : 'Bill (number pending)'; }

  function parseCsv(text) {
    text = String(text).replace(/^\uFEFF/, '');
    var first = text.split(/\r?\n/)[0] || '';
    var counts = { ',': 0, ';': 0, '\t': 0 };
    for (var k = 0; k < first.length; k++) if (counts[first[k]] !== undefined) counts[first[k]]++;
    var delim = ',';
    if (counts[';'] > counts[delim]) delim = ';';
    if (counts['\t'] > counts[delim]) delim = '\t';
    var rows = [], row = [], cur = '', q = false;
    for (var i = 0; i < text.length; i++) {
      var c = text[i];
      if (q) {
        if (c === '"') { if (text[i + 1] === '"') { cur += '"'; i++; } else q = false; }
        else cur += c;
      } else if (c === '"') q = true;
      else if (c === delim) { row.push(cur); cur = ''; }
      else if (c === '\n' || c === '\r') {
        if (c === '\r' && text[i + 1] === '\n') i++;
        row.push(cur); cur = '';
        rows.push(row); row = [];
      } else cur += c;
    }
    if (cur !== '' || row.length) { row.push(cur); rows.push(row); }
    return rows.filter(function (r) { return !(r.length === 1 && r[0] === ''); });
  }

  function toCsv(rows) {
    return rows.map(function (r) {
      return r.map(function (v) {
        var s = String(v == null ? '' : v);
        return /[",\n\r;]/.test(s) ? '"' + s.replace(/"/g, '""') + '"' : s;
      }).join(',');
    }).join('\r\n');
  }

  return { Model: Model, billTotal: billTotal, money: money, billLabel: billLabel, parseCsv: parseCsv, toCsv: toCsv };
});
