import './style.css';

const app = document.querySelector('#app');
const tasks = [];
let filter = 'all';
let search = '';

const icons = {
  all: '▦', downloading: '↓', completed: '✓',
  paused: 'Ⅱ', failed: '!'
};

function formatBytes(n) {
  if (!Number.isFinite(n)) return 'Unknown size';
  if (n < 1024) return n + ' B';
  const units = ['KB', 'MB', 'GB', 'TB'];
  let i = -1;
  do { n /= 1024; i++; } while (n >= 1024 && i < units.length - 1);
  return n.toFixed(1) + ' ' + units[i];
}

function formatSpeed(n) {
  return formatBytes(n) + '/s';
}

function filenameFromResponse(response, url) {
  const disposition = response.headers.get('content-disposition') || '';
  const match = disposition.match(/filename\*?=(?:UTF-8''|")?([^";]+)/i);
  if (match) {
    try { return decodeURIComponent(match[1].replace(/"/g, '')); }
    catch {}
  }
  try {
    return decodeURIComponent(new URL(url).pathname.split('/').pop()) || 'download';
  } catch {
    return 'download';
  }
}

function safe(value) {
  return String(value).replace(/[&<>"']/g, c => ({
    '&': '&amp;', '<': '&lt;', '>': '&gt;',
    '"': '&quot;', "'": '&#39;'
  })[c]);
}

function render() {
  const visible = tasks.filter(t => {
    const matchesFilter = filter === 'all' || t.status === filter;
    const matchesSearch = t.name.toLowerCase().includes(search.toLowerCase());
    return matchesFilter && matchesSearch;
  });

  const count = status => tasks.filter(t => t.status === status).length;
  const total = tasks.length;

  app.innerHTML = `
    <header class="topbar">
      <div class="brand">
        <div class="brand-icon">ID</div>
        <div><strong>Download Manager</strong><small>Fast. Simple. Organized.</small></div>
      </div>
      <div class="online"><span></span> READY</div>
    </header>

    <main>
      <section class="welcome">
        <div>
          <p class="eyebrow">YOUR DOWNLOAD CENTER</p>
          <h1>Downloads</h1>
          <p class="muted">Everything you download, in one place.</p>
        </div>
        <div class="total-box"><strong>${total}</strong><span>Total files</span></div>
      </section>

      <section class="add-panel">
        <div class="panel-title"><span class="download-icon">↓</span><div><strong>Add new download</strong><small>Paste a direct file URL below</small></div></div>
        <form id="download-form">
          <input id="url-input" type="url" placeholder="https://example.com/file.zip" required>
          <button class="add-button" type="submit">＋ Add</button>
        </form>
        <p class="hint">Use a direct download link. Some websites block browser downloads.</p>
      </section>

      <section class="stats">
        <div class="stat"><span class="stat-icon blue">↓</span><div><strong>${count('downloading')}</strong><small>Downloading</small></div></div>
        <div class="stat"><span class="stat-icon green">✓</span><div><strong>${count('completed')}</strong><small>Completed</small></div></div>
        <div class="stat"><span class="stat-icon orange">Ⅱ</span><div><strong>${count('paused')}</strong><small>Paused</small></div></div>
      </section>

      <section class="files-section">
        <div class="section-heading"><div><h2>My downloads</h2><p class="muted">Manage your files</p></div></div>
        <input class="search" id="search" placeholder="⌕  Search downloads..." value="${safe(search)}">
        <div class="filters">
          ${['all','downloading','completed','paused','failed'].map(f =>
            `<button class="filter ${filter === f ? 'selected' : ''}" data-filter="${f}">${icons[f]} ${f[0].toUpperCase()+f.slice(1)}</button>`
          ).join('')}
        </div>
        <div class="file-list">
          ${visible.length ? visible.map(taskCard).join('') : `
            <div class="empty"><div class="empty-icon">↓</div><strong>No downloads here yet</strong><p>Paste a file link above to get started.</p></div>
          `}
        </div>
      </section>
      <p class="footnote">IDM-style Download Manager · Independent demo project</p>
    </main>
    <nav class="bottom-nav">
      <button class="nav-active">▦<span>Downloads</span></button>
      <button id="nav-add">＋<span>Add URL</span></button>
      <button id="nav-about">ⓘ<span>About</span></button>
    </nav>
  `;

  document.querySelector('#download-form').addEventListener('submit', addDownload);
  document.querySelector('#search').addEventListener('input', e => {
    search = e.target.value;
    const pos = e.target.selectionStart;
    render();
    const input = document.querySelector('#search');
    input.focus();
    input.setSelectionRange(pos, pos);
  });

  document.querySelectorAll('[data-filter]').forEach(btn =>
    btn.addEventListener('click', () => {
      filter = btn.dataset.filter;
      render();
    })
  );

  document.querySelectorAll('[data-action]').forEach(btn =>
    btn.addEventListener('click', () => taskAction(btn.dataset.action, btn.dataset.id))
  );

  document.querySelector('#nav-add').addEventListener('click', () => {
    document.querySelector('#url-input').focus();
    window.scrollTo({ top: 0, behavior: 'smooth' });
  });

  document.querySelector('#nav-about').addEventListener('click', () =>
    alert('IDM-style Download Manager\\nVersion 0.1\\nBuilt as an independent learning project.')
  );
}

function taskCard(t) {
  const percent = t.size > 0 ? Math.min(100, t.received / t.size * 100) : 0;
  const statusText = {
    downloading: 'Downloading',
    completed: 'Completed',
    paused: 'Paused',
    failed: 'Failed'
  }[t.status];

  return `
    <article class="file-card">
      <div class="file-top">
        <div class="file-icon">${t.name.toLowerCase().endsWith('.zip') ? '📦' : '📄'}</div>
        <div class="file-info">
          <strong>${safe(t.name)}</strong>
          <small>${formatBytes(t.received)}${t.size ? ' / ' + formatBytes(t.size) : ''}</small>
        </div>
        <span class="status ${t.status}">${statusText}</span>
      </div>
      <div class="progress-track"><div class="progress-fill ${t.status}" style="width:${percent}%"></div></div>
      <div class="file-bottom">
        <span>${t.status === 'downloading' ? formatSpeed(t.speed) : t.status === 'completed' ? 'Ready to save again' : t.status === 'failed' ? safe(t.error || 'Download failed') : Math.round(percent) + '% complete'}</span>
        <div class="actions">
          ${t.status === 'downloading' ? `<button data-action="pause" data-id="${t.id}">Ⅱ Pause</button>` : ''}
          ${t.status === 'paused' ? `<button data-action="resume" data-id="${t.id}">▶ Resume</button>` : ''}
          ${t.status === 'failed' ? `<button data-action="resume" data-id="${t.id}">↻ Retry</button>` : ''}
          ${t.status === 'completed' ? `<button data-action="save" data-id="${t.id}">↓ Save</button>` : ''}
          <button class="remove" data-action="remove" data-id="${t.id}">✕</button>
        </div>
      </div>
    </article>`;
}

async function addDownload(event) {
  event.preventDefault();
  const input = document.querySelector('#url-input');
  const url = input.value.trim();
  if (!/^https?:\/\//i.test(url)) {
    alert('Please enter a valid HTTP or HTTPS URL.');
    return;
  }

  let name = 'download';
  try { name = decodeURIComponent(new URL(url).pathname.split('/').pop()) || name; } catch {}

  const task = {
    id: crypto.randomUUID(),
    url, name, status: 'downloading',
    received: 0, size: 0, chunks: [],
    speed: 0, controller: null, error: ''
  };
  tasks.unshift(task);
  input.value = '';
  render();
  await runDownload(task);
}

async function runDownload(t) {
  t.status = 'downloading';
  t.error = '';
  t.controller = new AbortController();
  render();

  try {
    const offset = t.received;
    const headers = offset ? { Range: `bytes=${offset}-` } : {};
    const response = await fetch(t.url, {
      headers,
      signal: t.controller.signal
    });

    if (!response.ok) throw new Error('Server returned HTTP ' + response.status);

    if (offset && response.status !== 206) {
      t.chunks = [];
      t.received = 0;
    }

    const contentLength = Number(response.headers.get('content-length'));
    const range = response.headers.get('content-range');
    if (range) {
      const match = range.match(/\/(\d+)$/);
      if (match) t.size = Number(match[1]);
    } else if (contentLength > 0) {
      t.size = t.received + contentLength;
    }

    t.name = filenameFromResponse(response, t.url) || t.name;

    if (!response.body) throw new Error('This browser cannot stream this response.');

    const reader = response.body.getReader();
    let lastBytes = t.received;
    let lastTime = Date.now();

    while (true) {
      const { done, value } = await reader.read();
      if (done) break;

      t.chunks.push(value);
      t.received += value.byteLength;

      const now = Date.now();
      const elapsed = (now - lastTime) / 1000;
      if (elapsed >= 0.4) {
        t.speed = (t.received - lastBytes) / elapsed;
        lastBytes = t.received;
        lastTime = now;
      }
      render();
    }

    t.status = 'completed';
    t.speed = 0;
    render();
    saveFile(t);
  } catch (error) {
    if (error.name === 'AbortError') {
      if (t.status !== 'paused') {
        t.status = 'paused';
      }
    } else {
      t.status = 'failed';
      t.error = error.message || 'Network error';
    }
    t.speed = 0;
    render();
  } finally {
    t.controller = null;
  }
}

function saveFile(t) {
  if (!t.chunks.length) return;
  const blob = new Blob(t.chunks);
  const url = URL.createObjectURL(blob);
  const a = document.createElement('a');
  a.href = url;
  a.download = t.name;
  document.body.appendChild(a);
  a.click();
  a.remove();
  setTimeout(() => URL.revokeObjectURL(url), 60000);
}

function taskAction(action, id) {
  const t = tasks.find(item => item.id === id);
  if (!t) return;

  if (action === 'pause' && t.controller) {
    t.status = 'paused';
    t.controller.abort();
    render();
  } else if (action === 'resume') {
    runDownload(t);
  } else if (action === 'save') {
    saveFile(t);
  } else if (action === 'remove') {
    if (t.controller) t.controller.abort();
    const index = tasks.indexOf(t);
    if (index >= 0) tasks.splice(index, 1);
    render();
  }
}

render();
