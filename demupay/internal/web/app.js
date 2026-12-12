// DemuPay 前端逻辑：无构建步骤，浏览器直接跑。

const ALIPAY_SCHEME_PREFIX = 'alipays://platformapi/startapp?saId=10000007&qrcode=';
const FALLBACK_DELAY = 2200;
const EMBEDDED_FALLBACK_DELAY = 300;

function yuan(cents) {
  return (cents / 100).toFixed(2);
}

function buildDeepLink(qrCode) {
  if (!qrCode) return '';
  return ALIPAY_SCHEME_PREFIX + encodeURIComponent(qrCode.trim());
}

function isRestrictedBrowser(ua) {
  return /MicroMessenger|MQQBrowser|\bQQ\//i.test(ua || '');
}

function isMobile() {
  return /Android|iPhone|iPad|iPod|Mobile/i.test(navigator.userAgent);
}

/**
 * 唤起支付宝：跳转后监听页面是否进入后台。
 * 没有进后台说明 scheme 没被接管，回调 fallback 让页面继续展示二维码。
 */
function launchAlipay(deepLink, onState) {
  if (!deepLink) {
    onState && onState('fallback');
    return;
  }
  onState && onState('launching');

  let settled = false;
  const finish = (state) => {
    if (settled) return;
    settled = true;
    document.removeEventListener('visibilitychange', onVis);
    window.removeEventListener('pagehide', onHide);
    onState && onState(state);
  };
  const onVis = () => { if (document.hidden) finish('backgrounded'); };
  const onHide = () => finish('backgrounded');

  document.addEventListener('visibilitychange', onVis);
  window.addEventListener('pagehide', onHide);

  try {
    window.location.href = deepLink;
  } catch (e) {
    finish('fallback');
    return;
  }

  const delay = isRestrictedBrowser(navigator.userAgent) ? EMBEDDED_FALLBACK_DELAY : FALLBACK_DELAY;
  setTimeout(() => {
    if (document.hidden) { finish('backgrounded'); return; }
    finish('fallback');
  }, delay);
}

const TOKEN_KEY = 'demupay_token';

function authToken() {
  try { return localStorage.getItem(TOKEN_KEY) || ''; } catch (e) { return ''; }
}

async function api(path, opts = {}) {
  const headers = { 'Content-Type': 'application/json', ...(opts.headers || {}) };
  const token = authToken();
  if (token) headers['Authorization'] = 'Bearer ' + token;
  const res = await fetch(path, { ...opts, headers });
  const text = await res.text();
  let data = null;
  try { data = text ? JSON.parse(text) : null; } catch (e) { data = { error: text }; }
  if (!res.ok) {
    const err = new Error((data && data.error) || ('请求失败 ' + res.status));
    err.status = res.status;
    // 会话失效就丢掉本地 token，页面会退回登录框，避免一直弹同一个错
    if (res.status === 401 && token && !path.endsWith('/admin/api/login')) {
      try { localStorage.removeItem(TOKEN_KEY); } catch (e2) {}
    }
    throw err;
  }
  return data;
}

function toast(msg) {
  let el = document.querySelector('.toast');
  if (!el) {
    el = document.createElement('div');
    el.className = 'toast';
    document.body.appendChild(el);
  }
  el.textContent = msg;
  el.classList.add('show');
  clearTimeout(el._t);
  el._t = setTimeout(() => el.classList.remove('show'), 2200);
}

function statusBadge(status) {
  const map = {
    pending: ['待支付', 'warn'],
    delivering: ['处理中', 'warn'],
    delivered: ['已发货', 'ok'],
    paid_shortage: ['待补发', 'err'],
    closed: ['已关闭', ''],
    refunded: ['已退款', ''],
  };
  const [text, cls] = map[status] || [status, ''];
  return `<span class="badge ${cls}">${text}</span>`;
}

// ---------- 首页 ----------
async function initIndex() {
  const list = document.getElementById('products');
  const emailInput = document.getElementById('email');
  const qtyInput = document.getElementById('qty');

  async function load() {
    try {
      const data = await api('/api/products');
      if (!data.products || !data.products.length) {
        list.innerHTML = '<div class="card muted">还没有上架商品，去后台添加吧。</div>';
        return;
      }
      list.innerHTML = data.products.map((p) => `
        <div class="card">
          <div class="row between">
            <h2 style="margin:0">${escapeHtml(p.name)}</h2>
            <span class="price">¥${yuan(p.price_cents)}</span>
          </div>
          <div class="muted" style="margin:8px 0 12px">${escapeHtml(p.description || '')}</div>
          <div class="row between">
            <span class="muted">库存 ${p.stock} · 单笔限 ${p.max_per_order}</span>
            <button class="btn sm" data-id="${p.id}" ${p.stock <= 0 ? 'disabled' : ''}>
              ${p.stock <= 0 ? '已售罄' : '购买'}
            </button>
          </div>
        </div>`).join('');

      list.querySelectorAll('button[data-id]').forEach((btn) => {
        btn.addEventListener('click', async () => {
          btn.disabled = true;
          try {
            const order = await api('/api/orders', {
              method: 'POST',
              body: JSON.stringify({
                product_id: Number(btn.dataset.id),
                qty: Number(qtyInput.value || 1),
                email: emailInput.value.trim(),
              }),
            });
            location.href = '/pay.html?no=' + encodeURIComponent(order.out_trade_no);
          } catch (e) {
            toast(e.message);
            btn.disabled = false;
          }
        });
      });
    } catch (e) {
      list.innerHTML = '<div class="card">加载失败：' + escapeHtml(e.message) + '</div>';
    }
  }
  load();
}

// ---------- 支付页 ----------
async function initPay() {
  const no = new URLSearchParams(location.search).get('no');
  if (!no) { location.href = '/'; return; }

  const amountEl = document.getElementById('amount');
  const nameEl = document.getElementById('pname');
  const qrEl = document.getElementById('qr');
  const tipEl = document.getElementById('tip');
  const openBtn = document.getElementById('open-alipay');
  const stateEl = document.getElementById('pay-state');

  let timer = null;
  let done = false;

  async function tick() {
    try {
      const o = await api('/api/orders/' + encodeURIComponent(no) + '/refresh', { method: 'POST' });
      amountEl.textContent = '¥' + yuan(o.amount_cents);
      nameEl.textContent = `${o.product_name} ×${o.qty}`;
      stateEl.innerHTML = statusBadge(o.status);

      if (o.status === 'delivered' && o.delivery_url) {
        done = true;
        clearInterval(timer);
        location.href = o.delivery_url;
        return;
      }
      if (o.status === 'paid_shortage') {
        clearInterval(timer);
        tipEl.innerHTML = '<span class="badge err">已付款，库存不足</span><div class="muted" style="margin-top:8px">请联系客服补发，或等待后台处理退款。</div>';
        return;
      }
      if (o.status === 'closed') {
        clearInterval(timer);
        qrEl.parentElement.classList.add('hide');
        tipEl.innerHTML = '<span class="badge">订单已关闭</span><div class="muted" style="margin-top:8px">超时未支付，库存已释放，请重新下单。</div>';
        return;
      }
      if (o.qr_png_url && !document.getElementById('qr-img')) {
        const img = new Image();
        img.id = 'qr-img';
        img.src = o.qr_png_url;
        img.alt = '支付宝扫码支付';
        qrEl.appendChild(img);
        qrEl.parentElement.classList.remove('hide');
      }
      if (o.deep_link) {
        openBtn.classList.remove('hide');
        openBtn.onclick = () => launchAlipay(o.deep_link, (state) => {
          if (state === 'fallback') tipEl.textContent = '没唤起支付宝？直接扫码支付也一样。';
        });
        if (isMobile() && !initPay._launched) {
          initPay._launched = true;
          setTimeout(() => openBtn.click(), 120);
        }
      }
    } catch (e) {
      tipEl.textContent = e.message;
    }
  }

  await tick();
  timer = setInterval(tick, 2000);
  window.addEventListener('pagehide', () => clearInterval(timer));
}

// ---------- 交付页 ----------
async function initDelivery() {
  const params = new URLSearchParams(location.search);
  const no = params.get('no');
  const token = params.get('token');
  const box = document.getElementById('secrets');
  if (!no || !token) { box.textContent = '链接不完整'; return; }

  try {
    const d = await api(`/api/orders/${encodeURIComponent(no)}/delivery?token=${encodeURIComponent(token)}`);
    document.getElementById('dname').textContent = `${d.product_name} ×${d.qty}`;
    document.getElementById('damount').textContent = '¥' + yuan(d.amount_cents);
    box.innerHTML = d.secrets.map((s) => `<div class="secret">${escapeHtml(s)}</div>`).join('');
    document.getElementById('copy-all').onclick = async () => {
      try {
        await navigator.clipboard.writeText(d.secrets.join('\n'));
        toast('已复制 ' + d.secrets.length + ' 条');
      } catch (e) {
        toast('复制失败，请手动选择');
      }
    };
  } catch (e) {
    box.innerHTML = '<div class="badge err">' + escapeHtml(e.message) + '</div>';
  }
}

// ---------- 后台 ----------
function initAdmin() {
  const statsEl = document.getElementById('stats');
  const productsEl = document.getElementById('admin-products');
  const ordersEl = document.getElementById('admin-orders');
  const loginCard = document.getElementById('login-card');
  const adminBody = document.getElementById('admin-body');
  const staffCard = document.getElementById('staff-card');
  const loginTip = document.getElementById('login-tip');

  /** 当前登录人（含 perms），登录前为 null */
  let me = null;
  let permCatalog = { all: [], labels: {} };
  let pickedPerms = new Set();

  function hasPerm(p) {
    if (!me) return false;
    return me.super || (me.perms || []).includes(p);
  }

  function showLogin(tip) {
    me = null;
    adminBody.hidden = true;
    staffCard.hidden = true;
    loginCard.hidden = false;
    loginTip.textContent = tip || '';
  }

  function showAdmin() {
    loginCard.hidden = true;
    adminBody.hidden = false;
    document.getElementById('me-name').textContent =
      me ? (me.name ? me.name + ' · 账户 ' + me.user_id : '账户 ' + me.user_id) : '';
  }

  document.getElementById('login-form').onsubmit = async (ev) => {
    ev.preventDefault();
    const f = ev.target;
    const btn = f.querySelector('button');
    btn.disabled = true;
    loginTip.textContent = '正在登录…';
    try {
      const r = await api('/admin/api/login', {
        method: 'POST',
        body: JSON.stringify({ identifier: f.identifier.value.trim(), password: f.password.value }),
      });
      try { localStorage.setItem(TOKEN_KEY, r.token); } catch (e) {}
      f.reset();
      loginTip.textContent = '';
      await boot();
    } catch (e) {
      loginTip.textContent = e.message;
    }
    btn.disabled = false;
  };

  document.getElementById('logout-btn').onclick = () => {
    try { localStorage.removeItem(TOKEN_KEY); } catch (e) {}
    location.reload();
  };

  async function loadStats() {
    try {
      const s = await api('/admin/api/stats');
      statsEl.innerHTML = `
        <div class="row" style="gap:26px">
          <div><div class="muted">已付款</div><div class="price">¥${yuan(s.paid_cents)}</div></div>
          <div><div class="muted">订单数</div><div class="price">${s.orders}</div></div>
          <div><div class="muted">已发货</div><div class="price">${s.delivered}</div></div>
          <div><div class="muted">待补发</div><div class="price" style="color:var(--err)">${s.shortage}</div></div>
          <div><div class="muted">剩余卡密</div><div class="price">${s.cards_unsold}</div></div>
        </div>`;
    } catch (e) { statsEl.textContent = e.message; }
  }

  async function loadProducts() {
    const data = await api('/admin/api/products');
    productsEl.innerHTML = data.products.map((p) => `
      <tr>
        <td>${p.id}</td>
        <td>${escapeHtml(p.name)}</td>
        <td>¥${yuan(p.price_cents)}</td>
        <td>${(p.kind === 'points') ? `<span class="badge ok">积分 ${p.points_per_unit}/件</span>` : '卡密'}</td>
        <td>${(p.kind === 'points') ? '—' : p.stock}</td>
        <td>${p.active ? '<span class="badge ok">在售</span>' : '<span class="badge">下架</span>'}</td>
        <td>
          ${hasPerm('products.write') ? `<button class="btn ghost sm" data-toggle="${p.id}" data-active="${p.active ? 0 : 1}">${p.active ? '下架' : '上架'}</button>` : ''}
          ${(p.kind === 'points' || !hasPerm('cards.write')) ? '' : `<button class="btn ghost sm" data-cards="${p.id}">导卡密</button>`}
        </td>
      </tr>`).join('') || '<tr><td colspan="7" class="muted">暂无商品</td></tr>';

    productsEl.querySelectorAll('[data-toggle]').forEach((b) => {
      b.onclick = async () => {
        await api(`/admin/api/products/${b.dataset.toggle}/toggle`, {
          method: 'POST',
          body: JSON.stringify({ active: b.dataset.active === '1' }),
        });
        loadProducts(); loadStats();
      };
    });
    productsEl.querySelectorAll('[data-cards]').forEach((b) => {
      b.onclick = async () => {
        const text = prompt('粘贴卡密，一行一条：');
        if (!text) return;
        const secrets = text.split('\n').map((s) => s.trim()).filter(Boolean);
        const r = await api('/admin/api/cards/import', {
          method: 'POST',
          body: JSON.stringify({ product_id: Number(b.dataset.cards), secrets }),
        });
        toast(`导入 ${r.added} 条（提交 ${r.submitted} 条）`);
        loadProducts(); loadStats();
      };
    });
  }

  async function loadOrders() {
    const data = await api('/admin/api/orders?limit=50');
    ordersEl.innerHTML = data.orders.map((o) => `
      <tr>
        <td><code>${o.out_trade_no}</code></td>
        <td>${escapeHtml(o.product_name)} ×${o.qty}</td>
        <td>¥${yuan(o.amount_cents)}</td>
        <td>${statusBadge(o.status)}</td>
        <td>${pushBadge(o)}${o.revoke_status === 'ok' ? '<br><span class="muted">已扣回积分</span>' : (o.revoke_status === 'failed' ? '<br><span class="muted">扣回失败</span>' : '')}</td>
        <td>${escapeHtml(o.buyer_email || '-')}</td>
        <td>${(o.created_at || '').replace('T', ' ').replace('Z', '')}</td>
        <td>
          ${(o.status === 'paid_shortage' && hasPerm('orders.push')) ? `<button class="btn ghost sm" data-redeliver="${o.out_trade_no}">补发</button>` : ''}
          ${(o.kind === 'points' && o.push_status && o.push_status !== 'ok' && hasPerm('orders.push')) ? `<button class="btn ghost sm" data-push="${o.out_trade_no}">重推积分</button>` : ''}
          ${((o.status === 'delivered' || o.status === 'paid_shortage') && hasPerm('orders.refund')) ? `<button class="btn ghost sm" data-refund="${o.out_trade_no}">退款</button>` : ''}
          ${(o.status === 'refunded' && o.kind === 'points' && o.revoke_status !== 'ok' && hasPerm('orders.push')) ? `<button class="btn ghost sm" data-revoke="${o.out_trade_no}">扣回积分</button>` : ''}
        </td>
      </tr>`).join('') || '<tr><td colspan="8" class="muted">暂无订单</td></tr>';

    ordersEl.querySelectorAll('[data-redeliver]').forEach((b) => {
      b.onclick = async () => {
        try {
          await api(`/admin/api/orders/${b.dataset.redeliver}/redeliver`, { method: 'POST', body: '{}' });
          toast('补发成功'); loadOrders(); loadStats();
        } catch (e) { toast(e.message); }
      };
    });
    ordersEl.querySelectorAll('[data-revoke]').forEach((b) => {
      b.onclick = async () => {
        if (!confirm('把这笔订单的积分扣回？')) return;
        b.disabled = true;
        try {
          await api(`/admin/api/orders/${b.dataset.revoke}/revoke`, { method: 'POST', body: '{}' });
          toast('已通知扣回'); loadOrders(); loadStats();
        } catch (e) { toast(e.message); b.disabled = false; }
      };
    });
    ordersEl.querySelectorAll('[data-push]').forEach((b) => {
      b.onclick = async () => {
        try {
          await api(`/admin/api/orders/${b.dataset.push}/push`, { method: 'POST', body: '{}' });
          toast('已重新推送'); loadOrders();
        } catch (e) { toast(e.message); }
      };
    });
    ordersEl.querySelectorAll('[data-refund]').forEach((b) => {
      b.onclick = async () => {
        if (!confirm('确认退款？')) return;
        try {
          await api(`/admin/api/orders/${b.dataset.refund}/refund`, {
            method: 'POST', body: JSON.stringify({ reason: '后台手动退款' }),
          });
          toast('已退款'); loadOrders(); loadStats();
        } catch (e) { toast(e.message); }
      };
    });
  }

  document.getElementById('create-product').onsubmit = async (ev) => {
    ev.preventDefault();
    const f = ev.target;
    try {
      await api('/admin/api/products', {
        method: 'POST',
        body: JSON.stringify({
          name: f.name.value.trim(),
          description: f.description.value.trim(),
          price_cents: Math.round(Number(f.price.value) * 100),
          max_per_order: Number(f.max.value || 10),
          kind: f.kind.value,
          points_per_unit: Number(f.points.value || 0),
        }),
      });
      f.reset();
      toast('已添加');
      loadProducts(); loadStats();
    } catch (e) { toast(e.message); }
  };

  // ---------- 成员管理（按账户配权）----------
  function renderPermPicker() {
    const box = document.getElementById('staff-perms');
    if (!box) return;
    box.innerHTML = permCatalog.all.map((p) => `
      <label class="row" style="gap:6px;align-items:center;cursor:pointer">
        <input type="checkbox" value="${p}" ${pickedPerms.has(p) ? 'checked' : ''}>
        <span class="muted">${escapeHtml(permCatalog.labels[p] || p)}</span>
      </label>`).join('') + `
      <label class="row" style="gap:6px;align-items:center;cursor:pointer">
        <input type="checkbox" value="*" ${pickedPerms.has('*') ? 'checked' : ''}>
        <span class="muted">全部权限（超管）</span>
      </label>`;
    box.querySelectorAll('input').forEach((cb) => {
      cb.onchange = () => {
        if (cb.value === '*') {
          pickedPerms = cb.checked ? new Set(['*']) : new Set();
          renderPermPicker();
          return;
        }
        if (cb.checked) { pickedPerms.delete('*'); pickedPerms.add(cb.value); }
        else pickedPerms.delete(cb.value);
        renderPermPicker();
      };
    });
  }

  async function loadStaff() {
    if (!hasPerm('staff.manage')) return;
    staffCard.hidden = false;
    try {
      const data = await api('/admin/api/staff');
      permCatalog = { all: data.all || [], labels: data.labels || {} };
      renderPermPicker();
      document.getElementById('staff-list').innerHTML = data.items.map((st) => `
        <tr>
          <td>${st.user_id}</td>
          <td>${st.name ? escapeHtml(st.name) : '<span class="muted">未设置（对方登录后自动取 Demu 昵称）</span>'}</td>
          <td>${(st.perms || []).map((p) => escapeHtml(p === '*' ? '全部权限' : (data.labels[p] || p))).join(' / ')}</td>
          <td><button class="btn ghost sm" data-staff-del="${st.user_id}">移除</button></td>
        </tr>`).join('') || '<tr><td colspan="4" class="muted">还没有成员</td></tr>';

      document.getElementById('staff-list').querySelectorAll('[data-staff-del]').forEach((b) => {
        b.onclick = async () => {
          if (!confirm('移除这个账户的后台权限？')) return;
          try {
            await api(`/admin/api/staff/${b.dataset.staffDel}`, { method: 'DELETE' });
            toast('已移除'); loadStaff();
          } catch (e) { toast(e.message); }
        };
      });
    } catch (e) { toast(e.message); }
  }

  document.getElementById('staff-form').onsubmit = async (ev) => {
    ev.preventDefault();
    const f = ev.target;
    const perms = Array.from(pickedPerms);
    if (!perms.length) { toast('先勾选要给他的权限'); return; }
    try {
      await api('/admin/api/staff', {
        method: 'POST',
        body: JSON.stringify({ user_id: Number(f.uid.value), name: f.name.value.trim(), perms }),
      });
      f.reset();
      pickedPerms = new Set();
      renderPermPicker();
      toast('已保存');
      loadStaff();
    } catch (e) { toast(e.message); }
  };

  async function boot() {
    if (!authToken()) { showLogin(); return; }
    try {
      me = await api('/admin/api/me');
    } catch (e) {
      showLogin(e.status === 403 ? e.message : '登录已过期，请重新登录');
      return;
    }
    showAdmin();
    // 没权限的区块直接不渲染，避免点了才报错
    const createForm = document.getElementById('create-product');
    if (createForm && !hasPerm('products.write')) createForm.closest('.card').hidden = true;
    loadStats(); loadProducts(); loadOrders(); loadStaff();
  }

  boot();
}

function escapeHtml(s) {
  return String(s == null ? '' : s).replace(/[&<>"']/g, (c) => ({
    '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;',
  }[c]));
}

document.addEventListener('DOMContentLoaded', () => {
  const page = document.body.dataset.page;
  if (page === 'index') initIndex();
  if (page === 'pay') initPay();
  if (page === 'delivery') initDelivery();
  if (page === 'admin') initAdmin();
});

/** 积分订单的入账状态：空=卡密单（不涉及推送） */
function pushBadge(o) {
  if (!o.push_status) return '<span class="muted">—</span>';
  if (o.push_status === 'ok') return '<span class="badge ok">已入账</span>';
  if (o.push_status === 'pending') return '<span class="badge">待入账</span>';
  return `<span class="badge" title="${escapeHtml(o.push_error || '')}">失败 ${o.push_attempts || 0}</span>`;
}
