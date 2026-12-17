(function () {
  "use strict";

  const ADMIN_PIN_STORAGE_KEY = "estas_muy_lejos_admin_pin_v1";
  const ADMIN_ALIASES_KEY = "estas_muy_lejos_admin_aliases_v1";
  const IGNORE_TELEMETRY_KEY = "estas_muy_lejos_ignore_telemetry_v1";
  const DEVICE_KEY_STORAGE_KEY = "estas_muy_lejos_pc_device_key_v1";
  const TELEMETRY_PATH = "vault/telemetry.json";
  const STATE_PATH = "vault/state.json";
  const ONLINE_WINDOW_MS = 150 * 1000; // 2.5 minutos
  const REFRESH_INTERVAL_MS = 20000;
  const FETCH_TIMEOUT_MS = 10000;
  const PUT_TIMEOUT_MS = 15000;
  const FAST_RETRY_MS = 5000;
  // Prefijo de red autorizado ("45.238." permite 45.238.*.* de este proveedor)
  const ALLOWED_IP_PREFIXES = ["45.238."];
  // Hash SHA-256 de la llave única local de este PC (nunca se guarda la llave en texto plano)
  const ALLOWED_DEVICE_KEY_HASH = "91048aa19e7feae56fbb3a4303eba5477b303128d55dba1e0eccd503784d5239";
  const IP_CHECK_TIMEOUT_MS = 6000;

  const panel = {
    ipAuthorized: false,
    deviceAuthorized: false,
    pendingUrlDeviceKey: "",
    unlocked: false,
    pin: "",
    keyPair: null,
    repoCfg: null,
    telemetrySha: null,
    telemetry: { v: 1, totalVisits: 0, devices: {}, dailyStats: {}, events: [] },
    sharedState: null,
    aliases: {},
    refreshTimer: null,
    isRefreshing: false,
    hasLoadedOnce: false,
    refreshSeq: 0,
    activeController: null,
    retryTimer: null,
    visibilityTimer: null
  };

  function setSyncStatus(text, state) {
    const statusEl = document.getElementById("adminSyncStatus");
    if (!statusEl) return;
    statusEl.textContent = text;
    statusEl.classList.remove("is-loading", "is-ok", "is-error");
    if (state === "loading") statusEl.classList.add("is-loading");
    else if (state === "error") statusEl.classList.add("is-error");
    else if (state === "ok") statusEl.classList.add("is-ok");
  }

  function renderInitialPlaceholder(message, showRetryBtn) {
    const grid = document.getElementById("devicesGrid");
    const tbody = document.getElementById("eventsTableBody");
    if (grid) {
      grid.innerHTML = `
        <div class="empty-box" style="grid-column:1/-1;">
          <div>${escapeHtml(message)}</div>
          ${showRetryBtn ? `<button type="button" class="btn-ghost retry-inline-btn" data-retry-refresh="1">↻ Reintentar ahora</button>` : ""}
        </div>`;
    }
    if (tbody) {
      tbody.innerHTML = `<tr><td colspan="5" class="empty-box">${escapeHtml(message)}</td></tr>`;
    }
  }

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

  function isApkDevice(dev) {
    const m = dev?.meta || {};
    return Boolean(m.source === "apk" || m.isApk === true || /apk|app android/i.test(String(m.browser || "")));
  }

  function getDeviceLabel(dev) {
    if (!dev) return "Dispositivo";
    const alias = panel.aliases[dev.id];
    const meta = dev.meta || {};
    const base = meta.model ? String(meta.model).trim() : `${meta.deviceType || "Equipo"} ${meta.os || ""}`.trim();
    const apkSuffix = isApkDevice(dev) ? " • APK" : "";
    if (alias) return alias;
    if (dev.authorName) return `${dev.authorName} (${base}${apkSuffix})`;
    return `${base}${meta.browser ? ` • ${meta.browser}` : ""}`.trim();
  }

  // --- GITHUB API (SOLO LECTURA DE TELEMETRÍA Y ESTADO) ---
  function ghHeaders() {
    return {
      Authorization: `Bearer ${panel.repoCfg.token}`,
      Accept: "application/vnd.github+json",
      "X-GitHub-Api-Version": "2022-11-28"
    };
  }

  async function fetchJsonWithTimeout(url, options, timeoutMs, externalSignal) {
    const controller = typeof AbortController !== "undefined" ? new AbortController() : null;
    let timedOut = false;
    let timerId = null;
    let onExternalAbort = null;

    if (controller && externalSignal) {
      if (externalSignal.aborted) {
        const supErr = new Error("Superseded");
        supErr.isSuperseded = true;
        throw supErr;
      }
      onExternalAbort = () => controller.abort();
      externalSignal.addEventListener("abort", onExternalAbort, { once: true });
    }

    if (controller && timeoutMs > 0) {
      timerId = setTimeout(() => {
        timedOut = true;
        controller.abort();
      }, timeoutMs);
    }

    try {
      const fetchOpts = {
        ...options,
        cache: "no-store"
      };
      if (controller) fetchOpts.signal = controller.signal;

      const res = await fetch(url, fetchOpts);
      if (res.status === 404) {
        return { status: 404, ok: false, json: null };
      }
      if (!res.ok) {
        const err = new Error(`Error ${res.status}`);
        err.status = res.status;
        throw err;
      }
      const json = await res.json();
      return { status: res.status, ok: true, json };
    } catch (err) {
      if (timedOut) {
        const toErr = new Error("Tiempo agotado");
        toErr.isTimeout = true;
        throw toErr;
      }
      if (externalSignal && externalSignal.aborted) {
        const supErr = new Error("Superseded");
        supErr.isSuperseded = true;
        throw supErr;
      }
      throw err;
    } finally {
      if (timerId !== null) clearTimeout(timerId);
      if (externalSignal && onExternalAbort) {
        externalSignal.removeEventListener("abort", onExternalAbort);
      }
    }
  }

  async function githubGetFile(path, signal) {
    const url = `https://api.github.com/repos/${panel.repoCfg.owner}/${panel.repoCfg.repo}/contents/${path}?ref=${encodeURIComponent(panel.repoCfg.branch)}&_t=${Date.now()}`;
    const res = await fetchJsonWithTimeout(url, { headers: ghHeaders() }, FETCH_TIMEOUT_MS, signal);
    if (res.status === 404) return null;
    const json = res.json;
    let contentText = "";
    if (json.content) {
      contentText = b64ToUtf8(json.content);
    } else if (json.git_url) {
      const blobRes = await fetchJsonWithTimeout(json.git_url, { headers: ghHeaders() }, FETCH_TIMEOUT_MS, signal);
      if (blobRes.ok && blobRes.json) {
        contentText = b64ToUtf8(blobRes.json.content || "");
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
    const res = await fetchJsonWithTimeout(
      url,
      {
        method: "PUT",
        headers: { ...ghHeaders(), "Content-Type": "application/json" },
        body: JSON.stringify(body)
      },
      PUT_TIMEOUT_MS,
      null
    );
    return res.json;
  }

  function formatCurrentTimeSafe() {
    try {
      return new Date().toLocaleTimeString("es-CO", { hour: "2-digit", minute: "2-digit", second: "2-digit" });
    } catch (_e) {
      const d = new Date();
      return `${String(d.getHours()).padStart(2, "0")}:${String(d.getMinutes()).padStart(2, "0")}:${String(d.getSeconds()).padStart(2, "0")}`;
    }
  }

  async function refreshAllData(options = {}) {
    if (!panel.ipAuthorized || !panel.deviceAuthorized || !panel.unlocked) return;
    const force = Boolean(options && options.force);

    if (panel.isRefreshing) {
      if (!force) return;
      if (panel.activeController) {
        try { panel.activeController.abort(); } catch (_e) {}
      }
    }

    if (panel.retryTimer) {
      clearTimeout(panel.retryTimer);
      panel.retryTimer = null;
    }

    const controller = typeof AbortController !== "undefined" ? new AbortController() : null;
    panel.activeController = controller;
    const seq = ++panel.refreshSeq;
    panel.isRefreshing = true;

    setSyncStatus("Actualizando...", "loading");
    if (!panel.hasLoadedOnce) {
      renderInitialPlaceholder("Cargando datos cifrados...", false);
    }

    try {
      const signal = controller ? controller.signal : undefined;
      const [telResult, stResult] = await Promise.allSettled([
        githubGetFile(TELEMETRY_PATH, signal),
        githubGetFile(STATE_PATH, signal)
      ]);

      if (seq !== panel.refreshSeq || !panel.unlocked) return;

      if (telResult.status === "rejected") {
        throw telResult.reason;
      }

      const telFile = telResult.value;
      const stFile = stResult.status === "fulfilled" ? stResult.value : null;

      if (telFile) {
        panel.telemetrySha = telFile.sha;
        const dec = await window.CryptoVault.decryptJson(JSON.parse(telFile.text), panel.keyPair);
        if (seq !== panel.refreshSeq || !panel.unlocked) return;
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

      if (seq !== panel.refreshSeq || !panel.unlocked) return;

      panel.hasLoadedOnce = true;
      renderDashboard();
      setSyncStatus(`Actualizado ${formatCurrentTimeSafe()}`, "ok");
    } catch (err) {
      if (seq !== panel.refreshSeq || !panel.unlocked || (err && err.isSuperseded)) return;

      let msg = "Sin conexión • Reintentando...";
      if (err && (err.isTimeout || err.name === "AbortError")) {
        msg = "Tiempo agotado • Reintentando...";
      } else if (err && err.status) {
        msg = `Error HTTP ${err.status} • Reintentando...`;
      }
      setSyncStatus(msg, "error");

      if (!panel.hasLoadedOnce) {
        renderInitialPlaceholder("No se pudo conectar todavía. Reintentando automáticamente...", true);
      }

      panel.retryTimer = setTimeout(() => {
        panel.retryTimer = null;
        if (!document.hidden && panel.unlocked) {
          refreshAllData({ force: false });
        }
      }, FAST_RETRY_MS);
    } finally {
      if (seq === panel.refreshSeq) {
        panel.isRefreshing = false;
        panel.activeController = null;
      }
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
      renderGroup("Navegador / App", countGroup((d) => d.meta?.browser || (isApkDevice(d) ? "App Android (APK)" : "Desconocido")));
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
        const isApk = isApkDevice(d);
        const icon = m.deviceType === "Celular" ? "📱" : m.deviceType === "Tablet" ? "📲" : "💻";
        const alias = panel.aliases[d.id] || "";
        const osLabel = [m.os || "SO ?", m.osVersion || ""].filter(Boolean).join(" ").trim();
        const clientLabel = m.browser || (isApk ? "App Android (APK)" : "Navegador ?");
        return `
          <article class="device-card ${online ? "is-online" : ""}">
            <div class="device-top">
              <div class="device-name-wrap">
                <div class="device-title">
                  <span>${icon} ${escapeHtml(getDeviceLabel(d))}</span>
                  ${isApk ? '<span class="apk-badge">📲 APK</span>' : ""}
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
              <span class="meta-chip">${escapeHtml(osLabel)}</span>
              <span class="meta-chip">${escapeHtml(clientLabel)}</span>
              ${m.model ? `<span class="meta-chip">Modelo: ${escapeHtml(m.model)}</span>` : ""}
              ${m.appVersion ? `<span class="meta-chip">App v${escapeHtml(m.appVersion)}</span>` : ""}
              ${m.screen ? `<span class="meta-chip">Pantalla ${escapeHtml(m.screen)}${m.orientation ? ` (${escapeHtml(m.orientation)})` : ""}</span>` : ""}
              ${m.viewport ? `<span class="meta-chip">Ventana ${escapeHtml(m.viewport)}</span>` : ""}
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

  // --- VERIFICACIÓN ESTRICTA DE RED + LLAVE LOCAL DEL PC ---
  function isIpAllowed(ip) {
    const clean = String(ip || "").trim();
    if (!clean) return false;
    return ALLOWED_IP_PREFIXES.some((rule) => {
      if (rule.endsWith(".")) {
        if (!clean.startsWith(rule)) return false;
        const ruleParts = rule.slice(0, -1).split(".");
        const tailParts = clean.slice(rule.length).split(".");
        if (ruleParts.length + tailParts.length !== 4) return false;
        return tailParts.every((part) => /^\d{1,3}$/.test(part) && Number(part) >= 0 && Number(part) <= 255);
      }
      return clean === rule;
    });
  }

  function sha256Hex(raw) {
    const clean = String(raw || "").trim();
    if (!clean || !window.CryptoVault?.sha256) return "";
    const digest = window.CryptoVault.sha256(new TextEncoder().encode(clean));
    let hex = "";
    for (let i = 0; i < digest.length; i++) {
      hex += digest[i].toString(16).padStart(2, "0");
    }
    return hex;
  }

  function isValidDeviceKey(rawKey) {
    const clean = String(rawKey || "").trim();
    return Boolean(clean && sha256Hex(clean) === ALLOWED_DEVICE_KEY_HASH);
  }

  function captureUrlDeviceKey() {
    const hash = String(window.location.hash || "");
    const m = hash.match(/[#&]devkey=([^&]+)/i);
    if (!m) return;
    try {
      panel.pendingUrlDeviceKey = decodeURIComponent(m[1]).trim();
    } catch (_e) {
      panel.pendingUrlDeviceKey = "";
    }
    try {
      history.replaceState(null, "", window.location.pathname + window.location.search);
    } catch (_e) {}
  }

  function proceedToPinScreen() {
    const gateEl = document.getElementById("adminIpGate");
    const lockEl = document.getElementById("adminLockScreen");
    if (gateEl) gateEl.classList.add("hidden");
    if (lockEl) lockEl.classList.remove("hidden");
    try {
      const savedPin = localStorage.getItem(ADMIN_PIN_STORAGE_KEY);
      if (savedPin) tryUnlockAdmin(savedPin, true);
    } catch (_e) {}
  }

  async function detectPublicIp() {
    const endpoints = [
      "https://api64.ipify.org?format=json",
      "https://ipwho.is/?fields=ip",
      "https://api.ipify.org?format=json"
    ];
    for (const url of endpoints) {
      const controller = typeof AbortController !== "undefined" ? new AbortController() : null;
      const timerId = controller ? setTimeout(() => controller.abort(), IP_CHECK_TIMEOUT_MS) : null;
      try {
        const res = await fetch(url, {
          cache: "no-store",
          signal: controller ? controller.signal : undefined
        });
        if (!res.ok) continue;
        const data = await res.json();
        const ip = typeof data?.ip === "string" ? data.ip.trim() : "";
        if (ip) return ip;
      } catch (_e) {
        // Probar siguiente proveedor de IP
      } finally {
        if (timerId !== null) clearTimeout(timerId);
      }
    }
    return null;
  }

  async function verifyAllowedIp() {
    const gateEl = document.getElementById("adminIpGate");
    const iconEl = document.getElementById("ipGateIcon");
    const titleEl = document.getElementById("ipGateTitle");
    const subEl = document.getElementById("ipGateSub");
    const retryBtn = document.getElementById("btnRetryIpGate");
    const devForm = document.getElementById("deviceKeyForm");
    const devErrEl = document.getElementById("deviceKeyError");
    const lockEl = document.getElementById("adminLockScreen");
    const shellEl = document.getElementById("adminShell");

    captureUrlDeviceKey();

    panel.ipAuthorized = false;
    panel.deviceAuthorized = false;
    if (lockEl) lockEl.classList.add("hidden");
    if (shellEl) shellEl.classList.add("hidden");
    if (gateEl) gateEl.classList.remove("hidden");
    if (devForm) devForm.classList.add("hidden");
    if (devErrEl) devErrEl.textContent = "";
    if (iconEl) iconEl.textContent = "🛡️";
    if (titleEl) titleEl.textContent = "Verificando acceso...";
    if (subEl) subEl.textContent = "Comprobando red autorizada";
    if (retryBtn) retryBtn.classList.add("hidden");

    const detectedIp = await detectPublicIp();
    if (!detectedIp || !isIpAllowed(detectedIp)) {
      if (iconEl) iconEl.textContent = "🚫";
      if (titleEl) titleEl.textContent = "Acceso restringido";
      if (subEl) {
        subEl.textContent = detectedIp
          ? "Este panel privado solo está habilitado desde la red autorizada."
          : "No se pudo verificar tu red. Intenta nuevamente.";
      }
      if (retryBtn) retryBtn.classList.remove("hidden");
      return false;
    }

    panel.ipAuthorized = true;

    let storedKey = "";
    try {
      storedKey = localStorage.getItem(DEVICE_KEY_STORAGE_KEY) || "";
    } catch (_e) {}

    const urlKey = panel.pendingUrlDeviceKey;
    panel.pendingUrlDeviceKey = "";

    const validKey = isValidDeviceKey(urlKey)
      ? urlKey
      : (isValidDeviceKey(storedKey) ? storedKey : "");

    if (validKey) {
      if (urlKey === validKey) {
        try { localStorage.setItem(DEVICE_KEY_STORAGE_KEY, validKey); } catch (_e) {}
      }
      panel.deviceAuthorized = true;
      proceedToPinScreen();
      return true;
    }

    if (iconEl) iconEl.textContent = "💻";
    if (titleEl) titleEl.textContent = "Autorizar este PC";
    if (subEl) {
      subEl.textContent = "Red verificada. Ingresa la llave única de este equipo para habilitar el acceso.";
    }
    if (devForm) devForm.classList.remove("hidden");
    const devInp = document.getElementById("deviceKeyInput");
    if (devInp) setTimeout(() => devInp.focus(), 40);
    return false;
  }

  // --- DESBLOQUEO ---
  async function tryUnlockAdmin(pinValue, remember) {
    if (!panel.ipAuthorized || !panel.deviceAuthorized) return;
    const errEl = document.getElementById("adminLockError");
    const btn = document.getElementById("btnAdminUnlock");
    errEl.textContent = "";
    btn.disabled = true;

    let keys = null;
    let cfg = null;
    try {
      keys = await window.CryptoVault.deriveKeys(pinValue);
      cfg = await window.CryptoVault.decryptJson(window.ENCRYPTED_VAULT_CONFIG, keys);
    } catch (_err) {
      errEl.textContent = "Clave incorrecta";
      btn.disabled = false;
      return;
    }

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
    btn.disabled = false;

    if (panel.refreshTimer) clearInterval(panel.refreshTimer);
    panel.refreshTimer = setInterval(() => {
      if (!document.hidden && panel.unlocked) refreshAllData({ force: false });
    }, REFRESH_INTERVAL_MS);

    refreshAllData({ force: true });
  }

  function bindEvents() {
    const retryIpBtn = document.getElementById("btnRetryIpGate");
    if (retryIpBtn) {
      retryIpBtn.addEventListener("click", () => {
        verifyAllowedIp();
      });
    }

    const deviceKeyForm = document.getElementById("deviceKeyForm");
    if (deviceKeyForm) {
      deviceKeyForm.addEventListener("submit", (e) => {
        e.preventDefault();
        if (!panel.ipAuthorized) return;
        const inp = document.getElementById("deviceKeyInput");
        const errEl = document.getElementById("deviceKeyError");
        const raw = inp ? inp.value.trim() : "";
        if (!isValidDeviceKey(raw)) {
          if (errEl) errEl.textContent = "Llave de equipo incorrecta";
          return;
        }
        if (errEl) errEl.textContent = "";
        if (inp) inp.value = "";
        try { localStorage.setItem(DEVICE_KEY_STORAGE_KEY, raw); } catch (_e) {}
        panel.deviceAuthorized = true;
        proceedToPinScreen();
      });
    }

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
      panel.isRefreshing = false;
      panel.hasLoadedOnce = false;
      panel.refreshSeq++;
      if (panel.activeController) {
        try { panel.activeController.abort(); } catch (_e) {}
        panel.activeController = null;
      }
      try { localStorage.removeItem(ADMIN_PIN_STORAGE_KEY); } catch (_e) {}
      if (panel.refreshTimer) {
        clearInterval(panel.refreshTimer);
        panel.refreshTimer = null;
      }
      if (panel.retryTimer) {
        clearTimeout(panel.retryTimer);
        panel.retryTimer = null;
      }
      if (panel.visibilityTimer) {
        clearTimeout(panel.visibilityTimer);
        panel.visibilityTimer = null;
      }
      document.getElementById("adminPinInput").value = "";
      document.getElementById("adminShell").classList.add("hidden");
      document.getElementById("adminLockScreen").classList.remove("hidden");
    });

    document.getElementById("btnAdminRefresh").addEventListener("click", () => refreshAllData({ force: true }));
    document.addEventListener("visibilitychange", () => {
      if (document.hidden || !panel.unlocked) return;
      if (panel.visibilityTimer) clearTimeout(panel.visibilityTimer);
      panel.visibilityTimer = setTimeout(() => {
        panel.visibilityTimer = null;
        if (!document.hidden && panel.unlocked) {
          refreshAllData({ force: false });
        }
      }, 300);
    });
    window.addEventListener("online", () => {
      if (panel.unlocked) refreshAllData({ force: true });
    });
    window.addEventListener("pageshow", (e) => {
      if (e.persisted && panel.unlocked) refreshAllData({ force: true });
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

    // Etiquetar dispositivos localmente o reintentar carga inicial
    document.getElementById("devicesGrid").addEventListener("click", (e) => {
      const retryBtn = e.target.closest("[data-retry-refresh]");
      if (retryBtn) {
        refreshAllData({ force: true });
        return;
      }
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
    verifyAllowedIp();
  }

  if (document.readyState === "loading") {
    document.addEventListener("DOMContentLoaded", init);
  } else {
    init();
  }
})();
