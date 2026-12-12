(function () {
  "use strict";

  const ADMIN_PIN_STORAGE_KEY = "estas_muy_lejos_admin_pin_v1";
  const ADMIN_ALIASES_KEY = "estas_muy_lejos_admin_aliases_v1";
  const IGNORE_TELEMETRY_KEY = "estas_muy_lejos_ignore_telemetry_v1";
  const TELEMETRY_PATH = "vault/telemetry.json";
  const STATE_PATH = "vault/state.json";
  const ONLINE_WINDOW_MS = 150 * 1000; // 2.5 minutos
  const REFRESH_INTERVAL_MS = 20000;

  const panel = {
    unlocked: false,
    pin: "",
    keyPair: null,
    repoCfg: null,
    telemetrySha: null,
    telemetry: { v: 1, totalVisits: 0, devices: {}, dailyStats: {}, events: [] },
    sharedState: null,
    aliases: {},
    refreshTimer: null
  };

  function escapeHtml(str) {
    return String(str ?? "")
      .replace(/&/g, "&amp;")
      .replace(/</g, "&lt;")
      .replace(/>/g, "&gt;")
      .replace(/"/g, "&quot;");
  }

  function showToast(msg) {
    const wrap = document.getElementById("adminToastWrap");
    if (!wrap) return;
    const el = document.createElement("div");
    el.className = "admin-toast";
    el.textContent = msg;
    wrap.appendChild(el);
    setTimeout(() => el.remove(), 3000);
  }

  function utf8ToB64(str) {
    return window.CryptoVault.bytesToB64(new TextEncoder().encode(str));
  }

  function b64ToUtf8(b64) {
    const clean = String(b64).replace(/\s+/g, "");
    return new TextDecoder().decode(window.CryptoVault.b64ToBytes(clean));
  }

  function getLocalDayKey(dateObj) {
    const d = dateObj || new Date();
    return `${d.getFullYear()}-${String(d.getMonth() + 1).padStart(2, "0")}-${String(d.getDate()).padStart(2, "0")}`;
  }

  function formatDateTime(isoStr) {
    if (!isoStr) return "—";
    const d = new Date(isoStr);
    if (isNaN(d.getTime())) return "—";
    return d.toLocaleString("es-CO", {
      day: "2-digit",
      month: "short",
      hour: "2-digit",
      minute: "2-digit"
    });
  }

  function formatRelative(isoStr) {
    if (!isoStr) return "—";
    const t = Date.parse(isoStr);
    if (!Number.isFinite(t)) return "—";
    const diffSec = Math.max(0, Math.floor((Date.now() - t) / 1000));
    if (diffSec < 45) return "hace unos segundos";
    if (diffSec < 3600) return `hace ${Math.floor(diffSec / 60)} min`;
    if (diffSec < 86400) return `hace ${Math.floor(diffSec / 3600)} h`;
    return `hace ${Math.floor(diffSec / 86400)} d`;
  }

  function isDeviceOnline(dev) {
    const t = Date.parse(dev?.lastSeenAt || "");
    return Number.isFinite(t) && (Date.now() - t) <= ONLINE_WINDOW_MS;
  }

  function computeDayNumber(startDateStr) {
    const parts = String(startDateStr || "2026-12-11").split("-").map(Number);
    const startMidnight = new Date(parts[0] || 2026, (parts[1] || 12) - 1, parts[2] || 11, 0, 0, 0, 0);
    const now = new Date();
    const todayMidnight = new Date(now.getFullYear(), now.getMonth(), now.getDate(), 0, 0, 0, 0);
    return Math.max(1, Math.round((todayMidnight.getTime() - startMidnight.getTime()) / 86400000) + 1);
  }

  function loadAliases() {
    try {
      const raw = localStorage.getItem(ADMIN_ALIASES_KEY);
      panel.aliases = raw ? JSON.parse(raw) : {};
    } catch (_e) {
      panel.aliases = {};
    }
  }

  function saveAliases() {
    try {
      localStorage.setItem(ADMIN_ALIASES_KEY, JSON.stringify(panel.aliases));
    } catch (_e) {}
  }

  function getDeviceLabel(dev) {
    if (!dev) return "Dispositivo";
    const alias = panel.aliases[dev.id];
    const meta = dev.meta || {};
    const base = `${meta.deviceType || "Equipo"} ${meta.os || ""}`.trim();
    if (alias) return alias;
    if (dev.authorName) return `${dev.authorName} (${base})`;
    return `${base} • ${meta.browser || ""}`.trim();
  }

  // --- GITHUB API (SOLO LECTURA DE TELEMETRÍA Y ESTADO) ---
  function ghHeaders() {
    return {
      Authorization: `Bearer ${panel.repoCfg.token}`,
      Accept: "application/vnd.github+json",
      "X-GitHub-Api-Version": "2022-11-28"
    };
  }

  async function githubGetFile(path) {
    const url = `https://api.github.com/repos/${panel.repoCfg.owner}/${panel.repoCfg.repo}/contents/${path}?ref=${encodeURIComponent(panel.repoCfg.branch)}&_t=${Date.now()}`;
    const res = await fetch(url, { headers: ghHeaders() });
    if (res.status === 404) return null;
    if (!res.ok) throw new Error(`Error ${res.status}`);
    const json = await res.json();
    let contentText = "";
    if (json.content) {
      contentText = b64ToUtf8(json.content);
    } else if (json.git_url) {
      const blobRes = await fetch(json.git_url, { headers: ghHeaders() });
      if (blobRes.ok) {
        const blobJson = await blobRes.json();
        contentText = b64ToUtf8(blobJson.content || "");
      }
    }
    return { sha: json.sha, text: contentText };
  }

  async function githubPutFile(path, contentString, message, sha) {
    const url = `https://api.github.com/repos/${panel.repoCfg.owner}/${panel.repoCfg.repo}/contents/${path}`;
    const body = {
      message,
      content: utf8ToB64(contentString),
      branch: panel.repoCfg.branch
    };
    if (sha) body.sha = sha;
    const res = await fetch(url, {
      method: "PUT",
      headers: { ...ghHeaders(), "Content-Type": "application/json" },
      body: JSON.stringify(body)
    });
    if (!res.ok) throw new Error(`Error ${res.status}`);
    return await res.json();
  }

  async function refreshAllData() {
    if (!panel.unlocked) return;
    const statusEl = document.getElementById("adminSyncStatus");
    statusEl.textContent = "Actualizando...";

    try {
      const [telFile, stFile] = await Promise.all([
        githubGetFile(TELEMETRY_PATH),
        githubGetFile(STATE_PATH).catch(() => null)
      ]);

      if (telFile) {
        panel.telemetrySha = telFile.sha;
        const dec = await window.CryptoVault.decryptJson(JSON.parse(telFile.text), panel.keyPair);
        panel.telemetry = {
          v: 1,
          totalVisits: dec.totalVisits || 0,
          devices: dec.devices || {},
          dailyStats: dec.dailyStats || {},
          events: Array.isArray(dec.events) ? dec.events : []
        };
      } else {
        panel.telemetrySha = null;
        panel.telemetry = { v: 1, totalVisits: 0, devices: {}, dailyStats: {}, events: [] };
      }

      if (stFile) {
        try {
          panel.sharedState = await window.CryptoVault.decryptJson(JSON.parse(stFile.text), panel.keyPair);
        } catch (_e) {}
      }

      renderDashboard();
      const nowTime = new Date().toLocaleTimeString("es-CO", { hour: "2-digit", minute: "2-digit", second: "2-digit" });
      statusEl.textContent = `Actualizado ${nowTime}`;
    } catch (_err) {
      statusEl.textContent = "Error de conexión";
    }
  }

  // --- RENDERIZADO ---
  function renderKpis(devicesList) {
    const onlineCount = devicesList.filter(isDeviceOnline).length;
    const mobiles = devicesList.filter((d) => d.meta?.deviceType === "Celular" || d.meta?.deviceType === "Tablet").length;
    const pcs = devicesList.length - mobiles;

    const todayKey = getLocalDayKey(new Date());
    const todayStats = panel.telemetry.dailyStats?.[todayKey] || {};

    let totalInteractions = 0;
    let totalMinutes = 0;
    for (const d of devicesList) {
      const a = d.actions || {};
      totalInteractions += (a.reactions || 0) + (a.messages || 0) + (a.photos || 0);
      totalMinutes += d.totalActiveMinutes || 0;
    }

    document.getElementById("kpiOnlineNow").textContent = String(onlineCount);
    document.getElementById("kpiUniqueDevices").textContent = String(devicesList.length);
    document.getElementById("kpiUniqueDevicesSub").textContent = `${mobiles} móvil(es) • ${pcs} computador(es)`;
    document.getElementById("kpiTotalVisits").textContent = String(panel.telemetry.totalVisits || 0);
    document.getElementById("kpiTotalVisitsSub").textContent = `${todayStats.visits || 0} visita(s) hoy`;
    document.getElementById("kpiInteractions").textContent = String(totalInteractions);
    document.getElementById("kpiInteractionsSub").textContent = `${totalMinutes} min activos acumulados`;
  }

  function renderContentOverview() {
    const bar = document.getElementById("contentOverviewBar");
    const st = panel.sharedState;
    if (!st) {
      bar.innerHTML = `<span style="color:var(--text-muted);">Resumen del contenido principal no disponible aún.</span>`;
      return;
    }
    const dayNum = computeDayNumber(st.startDate);
    const profilesTxt = (st.profiles || []).length > 0 ? st.profiles.join(", ") : "Ninguno";
    bar.innerHTML = `
      <strong>Resumen del rincón:</strong>
      <span class="ov-chip">📅 Día ${dayNum}</span>
      <span class="ov-chip">🌷 Perfiles (${(st.profiles || []).length}): ${escapeHtml(profilesTxt)}</span>
      <span class="ov-chip">🌹 Cariños: ${(st.reactions || []).length}</span>
      <span class="ov-chip">💌 Mensajes: ${(st.messages || []).length}</span>
      <span class="ov-chip">📸 Fotos: ${(st.photos || []).length}</span>
      ${st.lastActivityAt ? `<span class="ov-chip">🕒 Última actividad: ${escapeHtml(formatRelative(st.lastActivityAt))}</span>` : ""}
    `;
  }

  function renderDailyChart() {
    const container = document.getElementById("dailyChartContainer");
    const days = [];
    const now = new Date();
    for (let i = 13; i >= 0; i--) {
      const d = new Date(now.getFullYear(), now.getMonth(), now.getDate() - i);
      const key = getLocalDayKey(d);
      const st = panel.telemetry.dailyStats?.[key] || { visits: 0, interactions: 0 };
      days.push({
        key,
        label: `${d.getDate()}/${d.getMonth() + 1}`,
        visits: st.visits || 0,
        interactions: st.interactions || 0
      });
    }

    const maxVal = Math.max(1, ...days.map((d) => Math.max(d.visits, d.interactions)));
    container.innerHTML = days
      .map((d) => {
        const vh = Math.max(d.visits > 0 ? 6 : 2, Math.round((d.visits / maxVal) * 105));
        const ah = Math.max(d.interactions > 0 ? 6 : 2, Math.round((d.interactions / maxVal) * 105));
        return `
          <div class="day-bar-col" title="${escapeHtml(d.key)}: ${d.visits} visita(s), ${d.interactions} interacción(es)">
            <div class="day-bars-pair">
              <div class="bar-v" style="height:${vh}px;"></div>
              <div class="bar-a" style="height:${ah}px;"></div>
            </div>
            <span class="day-bar-lbl">${escapeHtml(d.label)}</span>
          </div>`;
      })
      .join("");
  }

  function renderBreakdown(devicesList) {
    const container = document.getElementById("breakdownContainer");
    if (devicesList.length === 0) {
      container.innerHTML = `<div class="empty-box">Sin datos de dispositivos todavía.</div>`;
      return;
    }

    function countGroup(getter) {
      const counts = new Map();
      for (const d of devicesList) {
        const val = getter(d) || "Desconocido";
        counts.set(val, (counts.get(val) || 0) + 1);
      }
      return Array.from(counts.entries()).sort((a, b) => b[1] - a[1]);
    }

    function renderGroup(title, entries) {
      const rows = entries
        .map(([name, cnt]) => {
          const pct = Math.round((cnt / devicesList.length) * 100);
          return `
            <div class="bd-row">
              <div class="bd-row-top"><span>${escapeHtml(name)}</span><strong>${cnt} (${pct}%)</strong></div>
              <div class="bd-track"><div class="bd-fill" style="width:${pct}%;"></div></div>
            </div>`;
        })
        .join("");
      return `<div><div class="bd-group-title">${escapeHtml(title)}</div>${rows}</div>`;
    }

    container.innerHTML =
      renderGroup("Tipo de dispositivo", countGroup((d) => d.meta?.deviceType)) +
      renderGroup("Sistema operativo", countGroup((d) => d.meta?.os)) +
      renderGroup("Navegador / App", countGroup((d) => d.meta?.browser));
  }

  function renderDevices(devicesList) {
    const grid = document.getElementById("devicesGrid");
    document.getElementById("devicesCountBadge").textContent =
      `${devicesList.length} ${devicesList.length === 1 ? "dispositivo" : "dispositivos"}`;

    if (devicesList.length === 0) {
      grid.innerHTML = `<div class="empty-box" style="grid-column:1/-1;">Aún no se ha conectado ningún dispositivo desde que se activó el monitoreo.</div>`;
      return;
    }

    grid.innerHTML = devicesList
      .map((d) => {
        const online = isDeviceOnline(d);
        const m = d.meta || {};
        const act = d.actions || {};
        const icon = m.deviceType === "Celular" ? "📱" : m.deviceType === "Tablet" ? "📲" : "💻";
        const alias = panel.aliases[d.id] || "";
        return `
          <article class="device-card ${online ? "is-online" : ""}">
            <div class="device-top">
              <div class="device-name-wrap">
                <div class="device-title">
                  <span>${icon} ${escapeHtml(getDeviceLabel(d))}</span>
                  <button type="button" class="alias-btn" data-edit-alias="${escapeHtml(d.id)}">
                    ${alias ? "✎ Etiqueta" : "+ Etiquetar"}
                  </button>
                </div>
                <div style="font-size:11.5px;color:var(--text-muted);margin-top:2px;">
                  Perfil usado: <strong style="color:var(--text-2);">${escapeHtml(d.authorName || "Sin perfil aún")}</strong> • ID: ${escapeHtml(d.id)}
                </div>
              </div>
              <span class="online-badge ${online ? "now" : "away"}">
                ${online ? "● Conectado ahora" : escapeHtml(formatRelative(d.lastSeenAt))}
              </span>
            </div>

            <div class="meta-chips">
              <span class="meta-chip">${escapeHtml(m.os || "SO ?")}</span>
              <span class="meta-chip">${escapeHtml(m.browser || "Navegador ?")}</span>
              <span class="meta-chip">Pantalla ${escapeHtml(m.screen || "?")} (${escapeHtml(m.orientation || "")})</span>
              <span class="meta-chip">Ventana ${escapeHtml(m.viewport || "?")}</span>
              ${m.timezone ? `<span class="meta-chip">${escapeHtml(m.timezone)}</span>` : ""}
              ${m.connection ? `<span class="meta-chip">Red: ${escapeHtml(m.connection)}</span>` : ""}
              <span class="meta-chip">PIN recordado: ${m.rememberedPin ? "Sí" : "No"}</span>
            </div>

            <div class="device-stats-row">
              <span>Visitas: <strong>${d.visitCount || 0}</strong> • Activo: <strong>${d.totalActiveMinutes || 0} min</strong></span>
              <span>🌹 ${act.reactions || 0} &nbsp; 💌 ${act.messages || 0} &nbsp; 📸 ${act.photos || 0}</span>
            </div>
            <div style="font-size:11px;color:var(--text-muted);display:flex;justify-content:space-between;gap:8px;flex-wrap:wrap;">
              <span>1ª vez: ${escapeHtml(formatDateTime(d.firstSeenAt))}</span>
              <span>Última: ${escapeHtml(formatDateTime(d.lastSeenAt))}</span>
            </div>
          </article>`;
      })
      .join("");
  }

  function populateDeviceFilter(devicesList) {
    const sel = document.getElementById("filterEventDevice");
    const prev = sel.value;
    sel.innerHTML = `<option value="ALL">Todos los dispositivos (${devicesList.length})</option>`;
    for (const d of devicesList) {
      sel.insertAdjacentHTML(
        "beforeend",
        `<option value="${escapeHtml(d.id)}">${escapeHtml(getDeviceLabel(d))}</option>`
      );
    }
    sel.value = devicesList.some((d) => d.id === prev) ? prev : "ALL";
  }

  function renderEventsTable() {
    const devFilter = document.getElementById("filterEventDevice").value;
    const typeFilter = document.getElementById("filterEventType").value;
    const tbody = document.getElementById("eventsTableBody");

    const typeLabels = {
      visit: "🟢 Ingreso",
      return: "🔄 Regreso",
      profile: "🌷 Perfil",
      reaction: "🌹 Cariño",
      message: "💌 Mensaje",
      photo: "📸 Foto"
    };

    const filtered = (panel.telemetry.events || []).filter((ev) => {
      if (devFilter !== "ALL" && ev.deviceId !== devFilter) return false;
      if (typeFilter === "connections" && ev.type !== "visit" && ev.type !== "return") return false;
      if (typeFilter === "interactions" && !["reaction", "message", "photo"].includes(ev.type)) return false;
      return true;
    });

    if (filtered.length === 0) {
      tbody.innerHTML = `<tr><td colspan="5" class="empty-box">No hay eventos registrados con este filtro.</td></tr>`;
      return;
    }

    tbody.innerHTML = filtered
      .slice(0, 80)
      .map((ev) => {
        const dev = panel.telemetry.devices?.[ev.deviceId];
        const devName = dev ? getDeviceLabel(dev) : (ev.summary || ev.deviceId);
        return `
          <tr>
            <td style="white-space:nowrap;">${escapeHtml(formatDateTime(ev.at))}</td>
            <td>${escapeHtml(devName)}</td>
            <td><strong>${escapeHtml(ev.authorName || "—")}</strong></td>
            <td><span class="ev-badge">${escapeHtml(typeLabels[ev.type] || ev.type)}</span></td>
            <td>${escapeHtml(ev.detail || "—")}</td>
          </tr>`;
      })
      .join("");
  }

  function renderDashboard() {
    const devicesList = Object.values(panel.telemetry.devices || {}).sort(
      (a, b) => (Date.parse(b.lastSeenAt || "") || 0) - (Date.parse(a.lastSeenAt || "") || 0)
    );
    renderKpis(devicesList);
    renderContentOverview();
    renderDailyChart();
    renderBreakdown(devicesList);
    renderDevices(devicesList);
    populateDeviceFilter(devicesList);
    renderEventsTable();
  }

  // --- DESBLOQUEO ---
  async function tryUnlockAdmin(pinValue, remember) {
    const errEl = document.getElementById("adminLockError");
    const btn = document.getElementById("btnAdminUnlock");
    errEl.textContent = "";
    btn.disabled = true;

    try {
      const keys = await window.CryptoVault.deriveKeys(pinValue);
      const cfg = await window.CryptoVault.decryptJson(window.ENCRYPTED_VAULT_CONFIG, keys);

      panel.pin = String(pinValue).trim();
      panel.keyPair = keys;
      panel.repoCfg = cfg;
      panel.unlocked = true;

      if (remember) {
        try { localStorage.setItem(ADMIN_PIN_STORAGE_KEY, panel.pin); } catch (_e) {}
      } else {
        try { localStorage.removeItem(ADMIN_PIN_STORAGE_KEY); } catch (_e) {}
      }

      document.getElementById("adminLockScreen").classList.add("hidden");
      document.getElementById("adminShell").classList.remove("hidden");

      await refreshAllData();

      if (panel.refreshTimer) clearInterval(panel.refreshTimer);
      panel.refreshTimer = setInterval(() => {
        if (!document.hidden && panel.unlocked) refreshAllData();
      }, REFRESH_INTERVAL_MS);
    } catch (_err) {
      errEl.textContent = "Clave incorrecta";
    } finally {
      btn.disabled = false;
    }
  }

  function bindEvents() {
    document.getElementById("adminUnlockForm").addEventListener("submit", (e) => {
      e.preventDefault();
      tryUnlockAdmin(
        document.getElementById("adminPinInput").value,
        document.getElementById("chkAdminRemember").checked
      );
    });

    document.getElementById("btnAdminLock").addEventListener("click", () => {
      panel.unlocked = false;
      panel.keyPair = null;
      panel.repoCfg = null;
      try { localStorage.removeItem(ADMIN_PIN_STORAGE_KEY); } catch (_e) {}
      if (panel.refreshTimer) clearInterval(panel.refreshTimer);
      document.getElementById("adminPinInput").value = "";
      document.getElementById("adminShell").classList.add("hidden");
      document.getElementById("adminLockScreen").classList.remove("hidden");
    });

    document.getElementById("btnAdminRefresh").addEventListener("click", refreshAllData);
    document.addEventListener("visibilitychange", () => {
      if (!document.hidden && panel.unlocked) refreshAllData();
    });

    // Excluir este navegador del registro de estadísticas en la web principal
    const chkIgnore = document.getElementById("chkIgnoreMyDevice");
    try {
      chkIgnore.checked = localStorage.getItem(IGNORE_TELEMETRY_KEY) === "1";
    } catch (_e) {}
    chkIgnore.addEventListener("change", () => {
      try {
        if (chkIgnore.checked) localStorage.setItem(IGNORE_TELEMETRY_KEY, "1");
        else localStorage.removeItem(IGNORE_TELEMETRY_KEY);
        showToast(
          chkIgnore.checked
            ? "Este navegador ya no registrará visitas en la web principal."
            : "Este navegador volverá a registrarse en las estadísticas."
        );
      } catch (_e) {}
    });

    // Etiquetar dispositivos localmente
    document.getElementById("devicesGrid").addEventListener("click", (e) => {
      const btn = e.target.closest("[data-edit-alias]");
      if (!btn) return;
      const devId = btn.dataset.editAlias;
      const current = panel.aliases[devId] || "";
      const next = prompt("Etiqueta para identificar este dispositivo (ej. Mi celular, Mi PC):", current);
      if (next === null) return;
      if (next.trim()) panel.aliases[devId] = next.trim();
      else delete panel.aliases[devId];
      saveAliases();
      renderDashboard();
    });

    document.getElementById("filterEventDevice").addEventListener("change", renderEventsTable);
    document.getElementById("filterEventType").addEventListener("change", renderEventsTable);

    // Exportar JSON descifrado de estadísticas
    document.getElementById("btnExportStats").addEventListener("click", () => {
      const payload = {
        exportedAt: new Date().toISOString(),
        telemetry: panel.telemetry,
        aliases: panel.aliases
      };
      const blob = new Blob([JSON.stringify(payload, null, 2)], { type: "application/json" });
      const url = URL.createObjectURL(blob);
      const a = document.createElement("a");
      a.href = url;
      a.download = "estadisticas-estas-muy-lejos.json";
      a.click();
      URL.revokeObjectURL(url);
      showToast("Estadísticas exportadas en JSON");
    });

    // Reiniciar estadísticas
    document.getElementById("btnResetStats").addEventListener("click", async () => {
      if (!confirm("¿Reiniciar todas las estadísticas y dispositivos registrados a cero? Los mensajes, cariños y fotos NO se borrarán.")) {
        return;
      }
      try {
        const emptyTel = { v: 1, totalVisits: 0, devices: {}, dailyStats: {}, events: [] };
        const encEnv = await window.CryptoVault.encryptJson(emptyTel, panel.keyPair);
        const putRes = await githubPutFile(
          TELEMETRY_PATH,
          JSON.stringify(encEnv),
          "Reiniciar estadisticas",
          panel.telemetrySha
        );
        panel.telemetrySha = putRes.content?.sha || panel.telemetrySha;
        panel.telemetry = emptyTel;
        renderDashboard();
        showToast("Estadísticas reiniciadas a cero");
      } catch (_err) {
        showToast("No se pudieron reiniciar las estadísticas.");
      }
    });
  }

  function init() {
    loadAliases();
    bindEvents();
    try {
      const savedPin = localStorage.getItem(ADMIN_PIN_STORAGE_KEY);
      if (savedPin) tryUnlockAdmin(savedPin, true);
    } catch (_e) {}
  }

  if (document.readyState === "loading") {
    document.addEventListener("DOMContentLoaded", init);
  } else {
    init();
  }
})();
