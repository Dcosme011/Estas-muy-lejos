(function () {
  "use strict";

  const LOCAL_PREFS_KEY = "estas_muy_lejos_device_v2";
  const SESSION_PIN_KEY = "estas_muy_lejos_pin_session_v1";
  const STATE_PATH = "vault/state.json";
  const TELEMETRY_PATH = "vault/telemetry.json";
  const IGNORE_TELEMETRY_KEY = "estas_muy_lejos_ignore_telemetry_v1";
  const POLL_INTERVAL_MS = 15000;
  const HEARTBEAT_INTERVAL_MS = 60000;
  const ITEM_QUICK_EMOJIS = ["❤️", "😂", "😍", "🥺", "🔥", "🌹"];

  const DEFAULT_SHARED_STATE = {
    title: "Estás muy lejos",
    whisper: "Contando cada día",
    startDate: "2026-12-11", // Hoy = Día 1
    lastActivityAt: "",
    reopenedAt: "",
    controls: {
      darkeningEnabled: true,
      autoCloseEnabled: false,
      forcedState: "auto",
      updatedAt: ""
    },
    authorActivity: {},
    profiles: [],
    deletedProfiles: [],
    reactions: [],
    messages: [],
    photos: [],
    deletedIds: []
  };

  const app = {
    unlocked: false,
    hasLoadedSharedState: false,
    pin: "",
    keyPair: null,
    repoCfg: null, // { owner, repo, branch, token }
    stateSha: null,
    shared: JSON.parse(JSON.stringify(DEFAULT_SHARED_STATE)),
    device: {
      deviceId: "",
      authorName: "",
      rememberedPin: "",
      showPetals: true,
      lastSeenReactionId: ""
    },
    selectedMood: "💌 Carta",
    pendingPhotoDataUrl: null,
    photoMemCache: new Map(),
    isSyncing: false,
    pollTimer: null,
    clockTimer: null,
    neglectTimer: null,
    telemetrySha: null,
    telemetryBusy: false,
    telemetryPending: null,
    telemetryTimer: null,
    lastReturnPingAt: 0,
    pendingActionAfterIdentity: null,
    openPickerKey: "",
    openReplyKey: "",
    replyDrafts: {},
    deferredRenderMessages: false,
    deferredRenderPhotos: false
  };

  // --- UTILIDADES ---
  function escapeHtml(str) {
    return String(str ?? "")
      .replace(/&/g, "&amp;")
      .replace(/</g, "&lt;")
      .replace(/>/g, "&gt;")
      .replace(/"/g, "&quot;");
  }

  function uid(prefix) {
    return `${prefix}_${Date.now().toString(36)}_${Math.random().toString(36).slice(2, 7)}`;
  }

  function showToast(msg) {
    const wrap = document.getElementById("toastWrap");
    if (!wrap) return;
    const el = document.createElement("div");
    el.className = "rose-toast";
    el.textContent = msg;
    wrap.appendChild(el);
    setTimeout(() => {
      el.style.opacity = "0";
      el.style.transition = "opacity 0.25s";
      setTimeout(() => el.remove(), 260);
    }, 3200);
  }

  function utf8ToB64(str) {
    return window.CryptoVault.bytesToB64(new TextEncoder().encode(str));
  }

  function b64ToUtf8(b64) {
    const clean = String(b64).replace(/\s+/g, "");
    return new TextDecoder().decode(window.CryptoVault.b64ToBytes(clean));
  }

  function latestActivityTimestamp(state) {
    let latest = Date.parse(state?.lastActivityAt || "") || 0;
    for (const items of [state?.reactions, state?.messages, state?.photos]) {
      if (!Array.isArray(items)) continue;
      for (const item of items) {
        const timestamp = Date.parse(item?.createdAt || "");
        if (Number.isFinite(timestamp)) latest = Math.max(latest, timestamp);
        const interTs = Date.parse(item?.lastInteractionAt || "");
        if (Number.isFinite(interTs)) latest = Math.max(latest, interTs);
        if (Array.isArray(item?.replies)) {
          for (const rep of item.replies) {
            const repTs = Date.parse(rep?.createdAt || "");
            if (Number.isFinite(repTs)) latest = Math.max(latest, repTs);
          }
        }
      }
    }
    return latest;
  }

  function normalizeAuthorKey(name) {
    return String(name || "").trim().toLowerCase();
  }

  function recordAuthorActivity(state, author, isoTime) {
    const key = normalizeAuthorKey(author);
    if (!key) return;
    const nextIso = isoTime || new Date().toISOString();
    const nextMs = Date.parse(nextIso) || 0;
    if (!state.authorActivity || typeof state.authorActivity !== "object" || Array.isArray(state.authorActivity)) {
      state.authorActivity = {};
    }
    const prevMs = Date.parse(state.authorActivity[key] || "") || 0;
    if (nextMs >= prevMs) {
      state.authorActivity[key] = new Date(nextMs).toISOString();
    }
  }

  function normalizeControls(raw) {
    const validForced = new Set(["auto", "0", "1", "2", "3", "closed"]);
    const rawForced = String(raw?.forcedState ?? "auto").trim();
    return {
      darkeningEnabled: typeof raw?.darkeningEnabled === "boolean" ? raw.darkeningEnabled : true,
      autoCloseEnabled: typeof raw?.autoCloseEnabled === "boolean" ? raw.autoCloseEnabled : false,
      forcedState: validForced.has(rawForced) ? rawForced : "auto",
      updatedAt: typeof raw?.updatedAt === "string" ? raw.updatedAt : ""
    };
  }

  function computeMutualNeglect(state, nowMs = Date.now()) {
    const byAuthor = new Map();
    const touch = (author, isoOrMs) => {
      const key = normalizeAuthorKey(author);
      if (!key) return;
      const ms = typeof isoOrMs === "number" ? isoOrMs : (Date.parse(isoOrMs || "") || 0);
      if (!Number.isFinite(ms) || ms <= 0) return;
      const prev = byAuthor.get(key) || 0;
      if (ms > prev) byAuthor.set(key, ms);
    };

    if (state?.authorActivity && typeof state.authorActivity === "object" && !Array.isArray(state.authorActivity)) {
      for (const [authorKey, iso] of Object.entries(state.authorActivity)) {
        touch(authorKey, iso);
      }
    }
    for (const r of (state?.reactions || [])) {
      touch(r?.author, r?.createdAt);
    }
    for (const items of [state?.messages, state?.photos]) {
      if (!Array.isArray(items)) continue;
      for (const item of items) {
        touch(item?.author, item?.createdAt);
        const fallbackInterTs = Date.parse(item?.lastInteractionAt || "") || Date.parse(item?.createdAt || "") || 0;
        if (Array.isArray(item?.replies)) {
          for (const rep of item.replies) {
            touch(rep?.author, rep?.createdAt);
          }
        }
        if (item?.reactions && typeof item.reactions === "object" && !Array.isArray(item.reactions)) {
          for (const authors of Object.values(item.reactions)) {
            if (!Array.isArray(authors)) continue;
            for (const author of authors) {
              touch(author, fallbackInterTs);
            }
          }
        }
      }
    }

    const sortedTs = Array.from(byAuthor.values()).sort((a, b) => b - a);
    const startTs = Date.parse(`${state?.startDate || DEFAULT_SHARED_STATE.startDate}T00:00:00`) || 0;
    const baseAnchor = sortedTs.length >= 2 ? sortedTs[1] : startTs;
    const reopenedMs = Date.parse(state?.reopenedAt || "") || 0;
    const effectiveAnchor = Math.max(baseAnchor, reopenedMs);
    const inactiveDays = effectiveAnchor > 0
      ? Math.floor(Math.max(0, nowMs - effectiveAnchor) / 86400000)
      : 0;
    const recentAuthorsCount = sortedTs.filter((ts) => (nowMs - ts) < 2 * 86400000).length;
    const controls = normalizeControls(state?.controls);
    let isClosed = false;
    let level = 0;
    let isForced = false;

    if (controls.forcedState !== "auto") {
      isForced = true;
      if (controls.forcedState === "closed") {
        isClosed = true;
        level = 4;
      } else {
        isClosed = false;
        level = Number(controls.forcedState) || 0;
      }
    } else {
      isClosed = controls.autoCloseEnabled && inactiveDays >= 5;
      level = isClosed
        ? 4
        : (controls.darkeningEnabled && inactiveDays >= 2 ? Math.min(4, inactiveDays - 1) : 0);
    }

    return { level, inactiveDays, recentAuthorsCount, isClosed, isForced, controls };
  }

  function formatFullDateSpanish(yyyyMmDd) {
    const parts = String(yyyyMmDd || "2026-12-11").split("-").map(Number);
    if (parts.length !== 3 || parts.some(isNaN)) return yyyyMmDd;
    const d = new Date(parts[0], parts[1] - 1, parts[2]);
    return d.toLocaleDateString("es-CO", {
      day: "numeric",
      month: "long",
      year: "numeric"
    });
  }

  function formatRelativeOrDate(isoStr) {
    if (!isoStr) return "";
    const date = new Date(isoStr);
    if (isNaN(date.getTime())) return "";
    const diffSec = Math.max(0, Math.floor((Date.now() - date.getTime()) / 1000));
    if (diffSec < 45) return "hace unos segundos";
    if (diffSec < 3600) return `hace ${Math.floor(diffSec / 60)} min`;
    if (diffSec < 86400) return `hace ${Math.floor(diffSec / 3600)} h`;
    return date.toLocaleDateString("es-CO", {
      day: "numeric",
      month: "short",
      hour: "2-digit",
      minute: "2-digit"
    });
  }

  /**
   * Calcula el número de día a partir de startDate (Hoy = Día 1, mañana = Día 2, +1 cada día).
   */
  function computeDayNumber(startDateStr) {
    const parts = String(startDateStr || "2026-12-11").split("-").map(Number);
    const startMidnight = new Date(parts[0] || 2026, (parts[1] || 12) - 1, parts[2] || 11, 0, 0, 0, 0);
    const now = new Date();
    const todayMidnight = new Date(now.getFullYear(), now.getMonth(), now.getDate(), 0, 0, 0, 0);
    const diffDays = Math.round((todayMidnight.getTime() - startMidnight.getTime()) / 86400000);
    return Math.max(1, diffDays + 1);
  }

  // --- PREFERENCIAS LOCALES DEL DISPOSITIVO ---
  function loadDevicePrefs() {
    try {
      const raw = localStorage.getItem(LOCAL_PREFS_KEY);
      if (raw) {
        const parsed = JSON.parse(raw);
        if (typeof parsed.deviceId === "string") app.device.deviceId = parsed.deviceId;
        if (typeof parsed.authorName === "string") app.device.authorName = parsed.authorName;
        if (typeof parsed.rememberedPin === "string") app.device.rememberedPin = parsed.rememberedPin;
        if (typeof parsed.showPetals === "boolean") app.device.showPetals = parsed.showPetals;
        if (typeof parsed.lastSeenReactionId === "string") app.device.lastSeenReactionId = parsed.lastSeenReactionId;
      }
      const sessPin = sessionStorage.getItem(SESSION_PIN_KEY);
      if (sessPin && !app.device.rememberedPin) {
        app.device.rememberedPin = sessPin;
      }
    } catch (_e) {
      // Ignorar errores de almacenamiento privado
    }
    if (!app.device.deviceId) {
      app.device.deviceId = uid("dev");
      saveDevicePrefs();
    }
  }

  function saveDevicePrefs() {
    try {
      localStorage.setItem(LOCAL_PREFS_KEY, JSON.stringify(app.device));
    } catch (_e) {
      // Ignorar
    }
  }

  // --- CACHÉ LOCAL DE FOTOS DESCIFRADAS (IndexedDB) ---
  function openPhotoIdb() {
    return new Promise((resolve) => {
      if (!window.indexedDB) return resolve(null);
      const req = window.indexedDB.open("EstasMuyLejosPhotosCache", 1);
      req.onupgradeneeded = () => {
        const db = req.result;
        if (!db.objectStoreNames.contains("photos")) {
          db.createObjectStore("photos");
        }
      };
      req.onsuccess = () => resolve(req.result);
      req.onerror = () => resolve(null);
    });
  }

  async function getCachedPhoto(photoId) {
    if (app.photoMemCache.has(photoId)) return app.photoMemCache.get(photoId);
    const db = await openPhotoIdb();
    if (!db) return null;
    return new Promise((resolve) => {
      try {
        const tx = db.transaction("photos", "readonly");
        const req = tx.objectStore("photos").get(photoId);
        req.onsuccess = () => {
          if (req.result) app.photoMemCache.set(photoId, req.result);
          resolve(req.result || null);
        };
        req.onerror = () => resolve(null);
      } catch (_e) {
        resolve(null);
      }
    });
  }

  async function setCachedPhoto(photoId, dataUrl) {
    app.photoMemCache.set(photoId, dataUrl);
    const db = await openPhotoIdb();
    if (!db) return;
    try {
      const tx = db.transaction("photos", "readwrite");
      tx.objectStore("photos").put(dataUrl, photoId);
    } catch (_e) {
      // Ignorar
    }
  }

  async function deleteCachedPhoto(photoId) {
    app.photoMemCache.delete(photoId);
    const db = await openPhotoIdb();
    if (!db) return;
    try {
      const tx = db.transaction("photos", "readwrite");
      tx.objectStore("photos").delete(photoId);
    } catch (_e) {
      // La caché local puede no estar disponible en algunos dispositivos.
    }
  }

  // --- EFECTOS VISUALES: PÉTALOS Y LLUVIA DE EMOJIS ---
  function renderAmbientPetals() {
    const container = document.getElementById("ambientPetals");
    if (!container) return;
    container.innerHTML = "";
    if (!app.device.showPetals) return;

    const count = 9;
    for (let i = 0; i < count; i++) {
      const p = document.createElement("div");
      p.className = "ambient-petal";
      p.style.left = `${Math.round((i / count) * 96 + Math.random() * 6)}%`;
      p.style.animationDuration = `${15 + Math.random() * 12}s`;
      p.style.animationDelay = `${-Math.random() * 20}s`;
      const scale = 0.75 + Math.random() * 0.55;
      p.style.width = `${Math.round(12 * scale)}px`;
      p.style.height = `${Math.round(16 * scale)}px`;
      container.appendChild(p);
    }
  }

  function launchEmojiBurst(mainEmoji) {
    const layer = document.getElementById("fxLayer");
    if (!layer) return;
    const accents = [mainEmoji, mainEmoji, mainEmoji, "🌹", "🌸", "✨"];
    for (let i = 0; i < 16; i++) {
      setTimeout(() => {
        const el = document.createElement("div");
        el.className = "floating-reaction";
        el.textContent = accents[i % accents.length];
        el.style.left = `${8 + Math.random() * 84}%`;
        el.style.fontSize = `${22 + Math.round(Math.random() * 16)}px`;
        el.style.animationDuration = `${2.6 + Math.random() * 1.4}s`;
        layer.appendChild(el);
        setTimeout(() => el.remove(), 4200);
      }, i * 75);
    }
  }

  // --- CLIENTE GITHUB CONTENTS API (SINCRONIZACIÓN CIFRADA) ---
  function setSyncIndicator(syncing, label) {
    const dot = document.getElementById("syncDot");
    const txt = document.getElementById("syncStatusText");
    if (dot) dot.classList.toggle("syncing", Boolean(syncing));
    if (txt && label) txt.textContent = label;
  }

  function ghHeaders() {
    return {
      Authorization: `Bearer ${app.repoCfg.token}`,
      Accept: "application/vnd.github+json",
      "X-GitHub-Api-Version": "2022-11-28"
    };
  }

  const GH_TIMEOUT_MS = 15000;

  async function fetchWithTimeout(url, options, timeoutMs = GH_TIMEOUT_MS) {
    const controller = typeof AbortController !== "undefined" ? new AbortController() : null;
    let timedOut = false;
    let timerId = null;
    if (controller && timeoutMs > 0) {
      timerId = setTimeout(() => {
        timedOut = true;
        controller.abort();
      }, timeoutMs);
    }
    try {
      const fetchOpts = { ...options, cache: "no-store" };
      if (controller) fetchOpts.signal = controller.signal;
      const res = await fetch(url, fetchOpts);
      return res;
    } catch (err) {
      if (timedOut) {
        const toErr = new Error("Tiempo de espera agotado al sincronizar.");
        toErr.isTimeout = true;
        throw toErr;
      }
      throw err;
    } finally {
      if (timerId !== null) clearTimeout(timerId);
    }
  }

  async function fetchJsonBodyWithTimeout(res, timeoutMs = GH_TIMEOUT_MS) {
    let timerId = null;
    try {
      const timeoutPromise = new Promise((_, reject) => {
        timerId = setTimeout(() => reject(new Error("Tiempo de espera agotado al leer respuesta.")), timeoutMs);
      });
      return await Promise.race([res.json(), timeoutPromise]);
    } finally {
      if (timerId !== null) clearTimeout(timerId);
    }
  }

  async function githubGetFile(path, branchOverride) {
    const br = branchOverride || app.repoCfg.branch;
    const url = `https://api.github.com/repos/${app.repoCfg.owner}/${app.repoCfg.repo}/contents/${path}?ref=${encodeURIComponent(br)}&_t=${Date.now()}`;
    const res = await fetchWithTimeout(url, { headers: ghHeaders() }, GH_TIMEOUT_MS);
    if (res.status === 404) return null;
    if (!res.ok) {
      throw new Error(`Error al sincronizar (${res.status})`);
    }
    const json = await fetchJsonBodyWithTimeout(res, GH_TIMEOUT_MS);
    let contentText = "";
    if (json.content) {
      contentText = b64ToUtf8(json.content);
    } else if (json.git_url) {
      const blobRes = await fetchWithTimeout(json.git_url, { headers: ghHeaders() }, GH_TIMEOUT_MS);
      if (blobRes.ok) {
        const blobJson = await fetchJsonBodyWithTimeout(blobRes, GH_TIMEOUT_MS);
        contentText = b64ToUtf8(blobJson.content || "");
      }
    }
    return { sha: json.sha, text: contentText };
  }

  async function githubPutFile(path, contentString, message, sha, branchOverride) {
    const br = branchOverride || app.repoCfg.branch;
    const url = `https://api.github.com/repos/${app.repoCfg.owner}/${app.repoCfg.repo}/contents/${path}`;
    const body = {
      message,
      content: utf8ToB64(contentString),
      branch: br
    };
    if (sha) body.sha = sha;

    const res = await fetchWithTimeout(
      url,
      {
        method: "PUT",
        headers: {
          ...ghHeaders(),
          "Content-Type": "application/json"
        },
        body: JSON.stringify(body)
      },
      GH_TIMEOUT_MS
    );
    if (!res.ok) {
      const errTxt = await res.text().catch(() => "");
      const err = new Error(`Error guardando en GitHub (${res.status}): ${errTxt}`);
      err.status = res.status;
      throw err;
    }
    return await fetchJsonBodyWithTimeout(res, GH_TIMEOUT_MS);
  }

  async function githubDeleteFile(path, sha, message) {
    if (!sha) return;
    const url = `https://api.github.com/repos/${app.repoCfg.owner}/${app.repoCfg.repo}/contents/${path}`;
    const res = await fetch(url, {
      method: "DELETE",
      headers: {
        ...ghHeaders(),
        "Content-Type": "application/json"
      },
      body: JSON.stringify({
        message: message || "Eliminar archivo",
        sha,
        branch: app.repoCfg.branch
      })
    });
    if (res.status === 404) return;
    if (!res.ok) {
      const errTxt = await res.text().catch(() => "");
      throw new Error(`Error eliminando archivo de GitHub (${res.status}): ${errTxt}`);
    }
  }

  function mergeStates(localSt, remoteSt) {
    const deletedSet = new Set([
      ...(Array.isArray(localSt.deletedIds) ? localSt.deletedIds : []),
      ...(Array.isArray(remoteSt.deletedIds) ? remoteSt.deletedIds : [])
    ]);

    const deletedProfSet = new Set([
      ...(Array.isArray(localSt.deletedProfiles) ? localSt.deletedProfiles : []),
      ...(Array.isArray(remoteSt.deletedProfiles) ? remoteSt.deletedProfiles : [])
    ]);

    const profMap = new Map();
    for (const pName of [...(remoteSt.profiles || []), ...(localSt.profiles || [])]) {
      const clean = String(pName || "").trim();
      if (!clean) continue;
      const key = clean.toLowerCase();
      if (deletedProfSet.has(key)) continue;
      if (!profMap.has(key)) profMap.set(key, clean);
    }

    function normalizeReactionsMap(raw) {
      const out = {};
      if (!raw || typeof raw !== "object" || Array.isArray(raw)) return out;
      for (const [emoji, authors] of Object.entries(raw)) {
        const em = String(emoji || "").trim();
        if (!em || !Array.isArray(authors)) continue;
        const cleanAuthors = [];
        const seen = new Set();
        for (const a of authors) {
          const name = String(a || "").trim();
          const low = name.toLowerCase();
          if (name && !seen.has(low)) {
            seen.add(low);
            cleanAuthors.push(name);
          }
        }
        if (cleanAuthors.length > 0) out[em] = cleanAuthors;
      }
      return out;
    }

    function mergeById(arrA, arrB) {
      const map = new Map();
      for (const item of [...(arrA || []), ...(arrB || [])]) {
        if (!item || !item.id || deletedSet.has(item.id)) continue;
        const prev = map.get(item.id);
        if (!prev) {
          map.set(item.id, item);
        } else {
          const repMap = new Map();
          for (const rep of [...(prev.replies || []), ...(item.replies || [])]) {
            if (!rep || !rep.id || deletedSet.has(rep.id)) continue;
            repMap.set(rep.id, rep);
          }
          const mergedReplies = Array.from(repMap.values()).sort(
            (a, b) => (Date.parse(a.createdAt || "") || 0) - (Date.parse(b.createdAt || "") || 0)
          );
          const mergedReactions = item.reactions !== undefined
            ? normalizeReactionsMap(item.reactions)
            : normalizeReactionsMap(prev.reactions);
          const prevInter = Date.parse(prev.lastInteractionAt || "") || 0;
          const itemInter = Date.parse(item.lastInteractionAt || "") || 0;
          const merged = {
            ...prev,
            ...item,
            hearts: Math.max(prev.hearts || 0, item.hearts || 0)
          };
          if (Object.keys(mergedReactions).length > 0) merged.reactions = mergedReactions;
          else delete merged.reactions;
          if (mergedReplies.length > 0) merged.replies = mergedReplies;
          else delete merged.replies;
          if (prevInter || itemInter) {
            merged.lastInteractionAt = new Date(Math.max(prevInter, itemInter)).toISOString();
          }
          map.set(item.id, merged);
        }
      }
      return Array.from(map.values()).sort(
        (a, b) => new Date(b.createdAt).getTime() - new Date(a.createdAt).getTime()
      );
    }

    const startDate = remoteSt.startDate || localSt.startDate || DEFAULT_SHARED_STATE.startDate;
    const activityTimestamp = Math.max(
      latestActivityTimestamp(localSt),
      latestActivityTimestamp(remoteSt)
    ) || Date.parse(`${startDate}T00:00:00`) || 0;

    const mergedAuthorActivity = {};
    for (const src of [localSt.authorActivity, remoteSt.authorActivity]) {
      if (!src || typeof src !== "object" || Array.isArray(src)) continue;
      for (const [rawAuthor, iso] of Object.entries(src)) {
        const key = normalizeAuthorKey(rawAuthor);
        const ms = Date.parse(iso || "") || 0;
        if (!key || ms <= 0) continue;
        const prevMs = Date.parse(mergedAuthorActivity[key] || "") || 0;
        if (ms > prevMs) mergedAuthorActivity[key] = new Date(ms).toISOString();
      }
    }

    const reopenedMs = Math.max(
      Date.parse(localSt.reopenedAt || "") || 0,
      Date.parse(remoteSt.reopenedAt || "") || 0
    );

    const localCtrlMs = Date.parse(localSt.controls?.updatedAt || "") || 0;
    const remoteCtrlMs = Date.parse(remoteSt.controls?.updatedAt || "") || 0;
    const mergedControls = remoteCtrlMs >= localCtrlMs
      ? normalizeControls(remoteSt.controls || localSt.controls)
      : normalizeControls(localSt.controls);

    return {
      title: remoteSt.title || localSt.title || DEFAULT_SHARED_STATE.title,
      whisper: remoteSt.whisper ?? localSt.whisper ?? DEFAULT_SHARED_STATE.whisper,
      startDate,
      profiles: Array.from(profMap.values()),
      deletedProfiles: Array.from(deletedProfSet).slice(-100),
      reactions: mergeById(localSt.reactions, remoteSt.reactions).slice(0, 60),
      messages: mergeById(localSt.messages, remoteSt.messages),
      photos: mergeById(localSt.photos, remoteSt.photos),
      lastActivityAt: activityTimestamp ? new Date(activityTimestamp).toISOString() : "",
      reopenedAt: reopenedMs > 0 ? new Date(reopenedMs).toISOString() : "",
      controls: mergedControls,
      authorActivity: mergedAuthorActivity,
      deletedIds: Array.from(deletedSet).slice(-250)
    };
  }

  function syncSeenSnapshotToNative() {
    try {
      const bridge = window.AndroidVaultBridge;
      if (!bridge || typeof bridge.onWebSeenSnapshot !== "function") return;
      const st = app.shared || {};
      const reactionIds = (Array.isArray(st.reactions) ? st.reactions : [])
        .map((r) => r && r.id)
        .filter(Boolean);
      const messageIds = (Array.isArray(st.messages) ? st.messages : [])
        .map((m) => m && m.id)
        .filter(Boolean);
      const photoIds = (Array.isArray(st.photos) ? st.photos : [])
        .map((p) => p && p.id)
        .filter(Boolean);
      const replyIds = [];
      const itemReactionKeys = [];
      for (const item of [...(st.messages || []), ...(st.photos || [])]) {
        if (!item || !item.id) continue;
        if (Array.isArray(item.replies)) {
          for (const rep of item.replies) {
            if (rep && rep.id) replyIds.push(rep.id);
          }
        }
        if (item.reactions && typeof item.reactions === "object" && !Array.isArray(item.reactions)) {
          for (const [emoji, authors] of Object.entries(item.reactions)) {
            if (!emoji || !Array.isArray(authors)) continue;
            for (const author of authors) {
              const clean = String(author || "").trim().toLowerCase();
              if (clean) itemReactionKeys.push(`${item.id}|${emoji}|${clean}`);
            }
          }
        }
      }
      bridge.onWebSeenSnapshot(JSON.stringify({
        reactionIds,
        messageIds,
        photoIds,
        replyIds,
        itemReactionKeys,
        lastSeenReactionId: reactionIds[0] || ""
      }));
    } catch (_e) {}
  }

  async function fetchRemoteState(announceNewReaction = true) {
    if (!app.unlocked || app.isSyncing) return;
    app.isSyncing = true;
    setSyncIndicator(true, "Sincronizando...");
    try {
      const file = await githubGetFile(STATE_PATH);
      if (!file) {
        // Primera vez: crear estado inicial cifrado
        app.shared.lastActivityAt = new Date().toISOString();
        const env = await window.CryptoVault.encryptJson(app.shared, app.keyPair);
        const putRes = await githubPutFile(
          STATE_PATH,
          JSON.stringify(env),
          "Inicializar rincón cifrado"
        );
        app.stateSha = putRes.content?.sha || null;
      } else {
        app.stateSha = file.sha;
        const env = JSON.parse(file.text);
        const remoteDecrypted = await window.CryptoVault.decryptJson(env, app.keyPair);
        const merged = mergeStates(app.shared, remoteDecrypted);
        app.shared = merged;
        syncSeenSnapshotToNative();

        // Si llegó un cariño nuevo que este dispositivo aún no había visto, animarlo
        const newest = app.shared.reactions[0];
        if (newest && newest.id !== app.device.lastSeenReactionId) {
          const hadPrevious = Boolean(app.device.lastSeenReactionId);
          app.device.lastSeenReactionId = newest.id;
          saveDevicePrefs();
          if (announceNewReaction && hadPrevious) {
            launchEmojiBurst(newest.emoji);
            showToast(`${newest.author} envió ${newest.emoji}${newest.note ? `: "${newest.note}"` : ""}`);
          }
        }
      }
      app.hasLoadedSharedState = true;
      renderApp();
      setSyncIndicator(false, "En línea");
    } catch (_err) {
      setSyncIndicator(false, "Modo local");
    } finally {
      app.isSyncing = false;
    }
  }

  async function mutateSharedState(mutatorFn, commitLabel) {
    setSyncIndicator(true, "Guardando...");
    for (let attempt = 0; attempt < 2; attempt++) {
      try {
        const latestFile = await githubGetFile(STATE_PATH);
        let baseState = app.shared;
        let currentSha = app.stateSha;

        if (latestFile) {
          currentSha = latestFile.sha;
          const env = JSON.parse(latestFile.text);
          const remoteState = await window.CryptoVault.decryptJson(env, app.keyPair);
          baseState = mergeStates(app.shared, remoteState);
        }

        const updatedState = mutatorFn(JSON.parse(JSON.stringify(baseState)));
        const encryptedEnvelope = await window.CryptoVault.encryptJson(updatedState, app.keyPair);
        const putRes = await githubPutFile(
          STATE_PATH,
          JSON.stringify(encryptedEnvelope),
          commitLabel || "Actualizar rincón",
          currentSha
        );

        app.stateSha = putRes.content?.sha || currentSha;
        app.shared = updatedState;
        syncSeenSnapshotToNative();
        if (app.shared.reactions[0]) {
          app.device.lastSeenReactionId = app.shared.reactions[0].id;
          saveDevicePrefs();
        }
        renderApp();
        setSyncIndicator(false, "Guardado ✓");
        return true;
      } catch (err) {
        if (err.status === 409 && attempt === 0) {
          continue; // Reintentar fusionando si ambos enviaron al mismo tiempo
        }
        setSyncIndicator(false, "Error de red");
        showToast("No se pudo sincronizar en este momento. Revisa tu conexión.");
        return false;
      }
    }
    return false;
  }

  // --- TELEMETRÍA SILENCIOSA CIFRADA (DISPOSITIVOS Y ESTADÍSTICAS) ---
  function getLocalDayKey(dateObj) {
    const d = dateObj || new Date();
    const y = d.getFullYear();
    const m = String(d.getMonth() + 1).padStart(2, "0");
    const day = String(d.getDate()).padStart(2, "0");
    return `${y}-${m}-${day}`;
  }

  function collectDeviceMeta() {
    const ua = navigator.userAgent || "";
    const uad = navigator.userAgentData || null;
    const minScreen = Math.min(window.screen?.width || 0, window.screen?.height || 0);
    const hasTouch = (navigator.maxTouchPoints || 0) > 0;

    let deviceType = "Computador";
    if (/iPad|Tablet|PlayBook|Silk/i.test(ua) || (/Android/i.test(ua) && !/Mobile/i.test(ua)) || (hasTouch && /Macintosh/i.test(ua)) || (hasTouch && minScreen >= 600)) {
      deviceType = "Tablet";
    } else if ((uad && uad.mobile) || /Mobi|Android|iPhone|iPod|BlackBerry|IEMobile|Opera Mini/i.test(ua)) {
      deviceType = "Celular";
    }

    let os = "Otro";
    let osVersion = "";
    let model = "";
    let appVersion = "";
    let source = "web";

    if (/iPhone|iPad|iPod/i.test(ua) || (hasTouch && /Macintosh/i.test(ua))) os = "iOS";
    else if (/Android/i.test(ua)) os = "Android";
    else if (/Windows/i.test(ua)) os = "Windows";
    else if (/Mac OS X|Macintosh/i.test(ua)) os = "macOS";
    else if (/Linux/i.test(ua)) os = "Linux";
    else if (uad && uad.platform) os = String(uad.platform);

    let browser = "Navegador";
    const nativeBridgeMeta = (window.ESTAS_MUY_LEJOS_APK && typeof window.ESTAS_MUY_LEJOS_APK === "object")
      ? window.ESTAS_MUY_LEJOS_APK
      : null;
    const apkMatch = ua.match(/EstasMuyLejosAPK\/([\d.]+)\s*\(Android\s+([^;)]+);\s*([^)]+)\)/i);
    const apkVersionMatch = ua.match(/EstasMuyLejosAPK\/([\d.]+)/i);
    if (apkMatch || /EstasMuyLejosAPK\//i.test(ua) || nativeBridgeMeta?.isApk) {
      source = "apk";
      os = "Android";
      browser = "App Android (APK)";
      if (apkMatch) {
        appVersion = String(apkMatch[1] || "").trim();
        osVersion = String(apkMatch[2] || "").trim();
        model = String(apkMatch[3] || "").trim();
      }
      if (!appVersion && nativeBridgeMeta?.appVersion) {
        appVersion = String(nativeBridgeMeta.appVersion).trim();
      }
      if (!appVersion && apkVersionMatch) {
        appVersion = String(apkVersionMatch[1] || "").trim();
      }
      if (!osVersion && nativeBridgeMeta?.osVersion) {
        osVersion = String(nativeBridgeMeta.osVersion).trim();
      }
      if (!model && nativeBridgeMeta?.model) {
        model = String(nativeBridgeMeta.model).trim();
      }
    } else if (/WhatsApp/i.test(ua)) browser = "WhatsApp";
    else if (/Instagram/i.test(ua)) browser = "Instagram";
    else if (/FBAN|FBAV/i.test(ua)) browser = "Facebook";
    else if (/EdgA?|EdgiOS/i.test(ua)) browser = "Edge";
    else if (/SamsungBrowser/i.test(ua)) browser = "Samsung Internet";
    else if (/OPR\/|Opera/i.test(ua)) browser = "Opera";
    else if (/Firefox|FxiOS/i.test(ua)) browser = "Firefox";
    else if (/Chrome|CriOS/i.test(ua)) browser = "Chrome";
    else if (/Safari/i.test(ua)) browser = "Safari";

    let timezone = "";
    try {
      timezone = Intl.DateTimeFormat().resolvedOptions().timeZone || "";
    } catch (_e) {}

    const meta = {
      deviceType,
      os,
      browser,
      screen: `${window.screen?.width || 0}x${window.screen?.height || 0}`,
      viewport: `${window.innerWidth || 0}x${window.innerHeight || 0}`,
      orientation: (window.innerHeight || 0) >= (window.innerWidth || 0) ? "Vertical" : "Horizontal",
      dpr: Math.round((window.devicePixelRatio || 1) * 10) / 10,
      language: navigator.language || "es",
      timezone,
      connection: navigator.connection?.effectiveType || "",
      referrer: document.referrer ? String(document.referrer).slice(0, 120) : "Directo",
      rememberedPin: Boolean(app.device.rememberedPin)
    };
    if (source === "apk") {
      meta.source = "apk";
      if (osVersion) meta.osVersion = osVersion;
      if (model) meta.model = model;
      if (appVersion) meta.appVersion = appVersion;
    }
    return meta;
  }

  async function reportTelemetry(eventType, detail = "") {
    if (!app.unlocked || !app.repoCfg || !app.keyPair) return;
    try {
      if (localStorage.getItem(IGNORE_TELEMETRY_KEY) === "1") return;
    } catch (_e) {}

    if (app.telemetryBusy) {
      if (!app.telemetryPending || (app.telemetryPending.eventType === "heartbeat" && eventType !== "heartbeat")) {
        app.telemetryPending = { eventType, detail };
      }
      return;
    }

    app.telemetryBusy = true;
    try {
      if (!app.device.deviceId) {
        app.device.deviceId = uid("dev");
        saveDevicePrefs();
      }
      const devId = app.device.deviceId;
      const meta = collectDeviceMeta();
      const authorName = (app.device.authorName || "").trim();

      for (let attempt = 0; attempt < 3; attempt++) {
        let data = { v: 1, totalVisits: 0, devices: {}, dailyStats: {}, events: [] };
        let currentSha = app.telemetrySha;
        const remoteFile = await githubGetFile(TELEMETRY_PATH);
        if (remoteFile) {
          currentSha = remoteFile.sha;
          try {
            const parsed = await window.CryptoVault.decryptJson(JSON.parse(remoteFile.text), app.keyPair);
            if (parsed && typeof parsed === "object") {
              data = {
                v: 1,
                totalVisits: parsed.totalVisits || 0,
                devices: parsed.devices && typeof parsed.devices === "object" ? parsed.devices : {},
                dailyStats: parsed.dailyStats && typeof parsed.dailyStats === "object" ? parsed.dailyStats : {},
                events: Array.isArray(parsed.events) ? parsed.events : []
              };
            }
          } catch (_decErr) {
            // Reiniciar estructura si el archivo previo no es legible
          }
        }

        const now = new Date();
        const nowIso = now.toISOString();
        const dayKey = getLocalDayKey(now);

        const prevDev = data.devices[devId] || {};
        const prevActions = prevDev.actions || { reactions: 0, messages: 0, photos: 0 };
        const nextActions = {
          reactions: (prevActions.reactions || 0) + (eventType === "reaction" ? 1 : 0),
          messages: (prevActions.messages || 0) + (eventType === "message" ? 1 : 0),
          photos: (prevActions.photos || 0) + (eventType === "photo" ? 1 : 0)
        };

        data.devices[devId] = {
          id: devId,
          meta,
          authorName: authorName || prevDev.authorName || "",
          firstSeenAt: prevDev.firstSeenAt || nowIso,
          lastSeenAt: nowIso,
          visitCount: (prevDev.visitCount || 0) + (eventType === "visit" ? 1 : 0),
          totalActiveMinutes: (prevDev.totalActiveMinutes || 0) + (eventType === "heartbeat" ? 1 : 0),
          actions: nextActions
        };

        if (eventType === "visit") {
          data.totalVisits = (data.totalVisits || 0) + 1;
        }

        const prevDay = data.dailyStats[dayKey] || {
          visits: 0,
          uniqueDevices: [],
          activeMinutes: 0,
          interactions: 0
        };
        const devSet = new Set(Array.isArray(prevDay.uniqueDevices) ? prevDay.uniqueDevices : []);
        devSet.add(devId);
        const isInteraction = eventType === "reaction" || eventType === "message" || eventType === "photo";

        data.dailyStats[dayKey] = {
          visits: (prevDay.visits || 0) + (eventType === "visit" ? 1 : 0),
          uniqueDevices: Array.from(devSet),
          activeMinutes: (prevDay.activeMinutes || 0) + (eventType === "heartbeat" ? 1 : 0),
          interactions: (prevDay.interactions || 0) + (isInteraction ? 1 : 0)
        };

        // Conservar los últimos 60 días
        const dayKeys = Object.keys(data.dailyStats).sort();
        if (dayKeys.length > 60) {
          for (const oldKey of dayKeys.slice(0, dayKeys.length - 60)) {
            delete data.dailyStats[oldKey];
          }
        }

        if (eventType !== "heartbeat") {
          data.events = [
            {
              id: uid("ev"),
              at: nowIso,
              type: eventType,
              detail: String(detail || "").slice(0, 100),
              deviceId: devId,
              authorName: authorName || prevDev.authorName || "",
              summary: `${meta.deviceType} • ${meta.os} • ${meta.browser}`
            },
            ...data.events
          ].slice(0, 150);
        }

        try {
          const encEnv = await window.CryptoVault.encryptJson(data, app.keyPair);
          const putRes = await githubPutFile(
            TELEMETRY_PATH,
            JSON.stringify(encEnv),
            "Sync stats",
            currentSha
          );
          app.telemetrySha = putRes.content?.sha || currentSha;
          break;
        } catch (putErr) {
          if (putErr.status === 409 && attempt < 2) {
            await new Promise((r) => setTimeout(r, 250 + Math.round(Math.random() * 350)));
            continue;
          }
          break;
        }
      }
    } catch (_e) {
      // Silencioso: nunca interrumpe la experiencia principal
    } finally {
      app.telemetryBusy = false;
      if (app.telemetryPending) {
        const nextEv = app.telemetryPending;
        app.telemetryPending = null;
        setTimeout(() => reportTelemetry(nextEv.eventType, nextEv.detail), 800);
      }
    }
  }

  // --- PERFILES SINCRONIZADOS Y SELECCIÓN RÁPIDA ---
  function renderSavedProfilesPicker() {
    const sec = document.getElementById("savedProfilesSection");
    const listEl = document.getElementById("savedProfilesList");
    if (!sec || !listEl) return;
    const profiles = app.shared.profiles || [];
    if (profiles.length === 0) {
      sec.classList.add("hidden");
      listEl.innerHTML = "";
      return;
    }
    sec.classList.remove("hidden");
    listEl.innerHTML = profiles
      .map((name) => {
        const isCurrent = app.device.authorName && app.device.authorName.toLowerCase() === name.toLowerCase();
        return `
          <div class="profile-select-chip ${isCurrent ? "active" : ""}" data-pick-profile="${escapeHtml(name)}">
            <span>🌷 ${escapeHtml(name)}</span>
            <button type="button" class="profile-chip-del" data-del-profile="${escapeHtml(name)}" title="Quitar perfil">✕</button>
          </div>`;
      })
      .join("");
  }

  function openIdentityModal(pendingCallback) {
    app.pendingActionAfterIdentity = pendingCallback || null;
    renderSavedProfilesPicker();
    document.getElementById("authorNameInput").value = "";
    document.getElementById("identityModal").classList.remove("hidden");
    if ((app.shared.profiles || []).length === 0) {
      setTimeout(() => document.getElementById("authorNameInput").focus(), 60);
    }
  }

  function selectProfileName(name, isBrandNew) {
    const clean = String(name || "").trim();
    if (!clean) return;
    app.device.authorName = clean;
    saveDevicePrefs();
    document.getElementById("identityModal").classList.add("hidden");
    renderHeroAndIdentity();

    const exists = (app.shared.profiles || []).some((p) => p.toLowerCase() === clean.toLowerCase());
    if (isBrandNew || !exists) {
      mutateSharedState((st) => {
        const low = clean.toLowerCase();
        st.deletedProfiles = (st.deletedProfiles || []).filter((x) => x !== low);
        const cur = st.profiles || [];
        if (!cur.some((p) => p.toLowerCase() === low)) {
          st.profiles = [...cur, clean];
        }
        return st;
      }, `Guardar perfil ${clean}`);
    }

    if (app.pendingActionAfterIdentity) {
      const fn = app.pendingActionAfterIdentity;
      app.pendingActionAfterIdentity = null;
      fn(clean);
    }
    reportTelemetry("profile", clean);
  }

  function requireAuthor(callback) {
    if (app.device.authorName && app.device.authorName.trim().length > 0) {
      callback(app.device.authorName.trim());
      return;
    }
    openIdentityModal(callback);
  }

  // --- RENDERIZADO DE TODA LA INTERFAZ ---
  function updateLiveClock() {
    const dayNum = computeDayNumber(app.shared.startDate);
    const numEl = document.getElementById("dayCounterNumber");
    if (numEl) numEl.textContent = String(dayNum);

    const now = new Date();
    const hh = String(now.getHours()).padStart(2, "0");
    const mm = String(now.getMinutes()).padStart(2, "0");
    const ss = String(now.getSeconds()).padStart(2, "0");
    const strip = document.getElementById("liveClockStrip");
    if (strip) {
      const diasPalabra = dayNum === 1 ? "Primer día contando" : `${dayNum} días contando`;
      strip.textContent = `${diasPalabra} • ${hh}:${mm}:${ss}`;
    }
  }

  function renderHeroAndIdentity() {
    document.title = `${app.shared.title || "Estás muy lejos"} 🌹`;
    document.getElementById("heroTitle").textContent = app.shared.title || "Estás muy lejos";
    document.getElementById("heroWhisper").textContent = app.shared.whisper || "Contando cada día";
    document.getElementById("dayStartCaption").textContent =
      `Desde el ${formatFullDateSpanish(app.shared.startDate)}`;
    document.getElementById("currentAuthorLabel").textContent =
      app.device.authorName ? app.device.authorName : "Elegir mi nombre";
    updateLiveClock();
  }

  function renderReactionsSection() {
    const list = app.shared.reactions || [];
    document.getElementById("reactionsCountBadge").textContent =
      `${list.length} ${list.length === 1 ? "cariño" : "cariños"}`;

    const banner = document.getElementById("latestReactionBanner");
    if (list.length === 0) {
      banner.classList.add("hidden");
    } else {
      const latest = list[0];
      banner.classList.remove("hidden");
      document.getElementById("latestEmojiBig").textContent = latest.emoji;
      const notePart = latest.note ? ` — «${latest.note}»` : "";
      document.getElementById("latestReactionText").innerHTML =
        `<strong>${escapeHtml(latest.author)}</strong> envió un cariño${escapeHtml(notePart)}`;
      document.getElementById("latestReactionTime").textContent = formatRelativeOrDate(latest.createdAt);
    }

    const strip = document.getElementById("recentReactionsStrip");
    if (list.length <= 1) {
      strip.innerHTML = "";
    } else {
      strip.innerHTML = list
        .slice(1, 18)
        .map(
          (r) => `
          <div class="reaction-chip" title="${escapeHtml(r.note || "")}">
            <span style="font-size:15px;">${escapeHtml(r.emoji)}</span>
            <strong>${escapeHtml(r.author)}</strong>
            ${r.note ? `<span>• ${escapeHtml(r.note)}</span>` : ""}
            <span style="opacity:0.7;">(${escapeHtml(formatRelativeOrDate(r.createdAt))})</span>
          </div>`
        )
        .join("");
    }
  }

  function normalizeReactionsMap(raw) {
    const out = {};
    if (!raw || typeof raw !== "object" || Array.isArray(raw)) return out;
    for (const [emoji, authors] of Object.entries(raw)) {
      const em = String(emoji || "").trim();
      if (!em || !Array.isArray(authors)) continue;
      const cleanAuthors = [];
      const seen = new Set();
      for (const a of authors) {
        const name = String(a || "").trim();
        const low = name.toLowerCase();
        if (name && !seen.has(low)) {
          seen.add(low);
          cleanAuthors.push(name);
        }
      }
      if (cleanAuthors.length > 0) out[em] = cleanAuthors;
    }
    return out;
  }

  function getInteractionKey(kind, itemId) {
    return `${kind}:${itemId}`;
  }

  function isEditingInside(container) {
    const active = document.activeElement;
    return Boolean(
      container &&
      active &&
      container.contains(active) &&
      active.matches(".inline-reply-input, .inline-emoji-custom")
    );
  }

  function renderItemReactionsHtml(kind, item, showReplyBtn = true) {
    const key = getInteractionKey(kind, item.id);
    const rxMap = normalizeReactionsMap(item.reactions);
    const activeLow = (app.device.authorName || "").trim().toLowerCase();
    const repliesCount = Array.isArray(item.replies) ? item.replies.length : 0;

    const pillsHtml = Object.entries(rxMap)
      .map(([emoji, authors]) => {
        const reacted = Boolean(activeLow && authors.some((a) => a.toLowerCase() === activeLow));
        const tip = `${emoji}: ${authors.join(", ")}`;
        return `
          <button
            type="button"
            class="item-react-pill ${reacted ? "reacted-by-me" : ""}"
            data-react-kind="${escapeHtml(kind)}"
            data-react-id="${escapeHtml(item.id)}"
            data-react-emoji="${escapeHtml(emoji)}"
            title="${escapeHtml(tip)}"
          >
            <span>${escapeHtml(emoji)}</span>
            <span class="react-count">${authors.length}</span>
          </button>`;
      })
      .join("");

    const pickerHtml = app.openPickerKey === key
      ? `
        <div class="inline-emoji-picker">
          ${ITEM_QUICK_EMOJIS.map(
            (em) => `
              <button
                type="button"
                class="inline-emoji-btn"
                data-react-kind="${escapeHtml(kind)}"
                data-react-id="${escapeHtml(item.id)}"
                data-react-emoji="${escapeHtml(em)}"
                aria-label="Reaccionar con ${escapeHtml(em)}"
              >${escapeHtml(em)}</button>`
          ).join("")}
          <form class="inline-custom-emoji-form" data-custom-emoji-kind="${escapeHtml(kind)}" data-custom-emoji-id="${escapeHtml(item.id)}">
            <input type="text" class="inline-emoji-custom" maxlength="8" placeholder="😊" aria-label="Otro emoji" required />
            <button type="submit" class="inline-emoji-apply" title="Aplicar emoji">✓</button>
          </form>
        </div>`
      : "";

    return `
      <div class="item-interactions-block">
        <div class="item-interactions-bar">
          ${pillsHtml}
          <button
            type="button"
            class="item-action-chip ${app.openPickerKey === key ? "active" : ""}"
            data-toggle-picker="${escapeHtml(key)}"
            title="Reaccionar con emoji"
            aria-label="Reaccionar con emoji"
          >😊+</button>
          ${showReplyBtn ? `
            <button
              type="button"
              class="item-action-chip ${app.openReplyKey === key ? "active" : ""}"
              data-toggle-reply="${escapeHtml(key)}"
              title="Responder"
            >💬 ${repliesCount > 0 ? repliesCount : "Responder"}</button>` : ""}
        </div>
        ${pickerHtml}
      </div>`;
  }

  function renderItemRepliesHtml(kind, item) {
    const key = getInteractionKey(kind, item.id);
    const replies = Array.isArray(item.replies) ? item.replies : [];
    const isReplyOpen = app.openReplyKey === key;
    if (replies.length === 0 && !isReplyOpen) return "";

    const listHtml = replies
      .map(
        (rep) => `
        <div class="reply-bubble">
          <div class="reply-head">
            <span class="reply-author">🌷 ${escapeHtml(rep.author)}</span>
            <span class="reply-meta-right">
              <span class="reply-time">${escapeHtml(formatRelativeOrDate(rep.createdAt))}</span>
              <button
                type="button"
                class="reply-del-btn"
                data-del-reply-kind="${escapeHtml(kind)}"
                data-del-reply-item="${escapeHtml(item.id)}"
                data-del-reply-id="${escapeHtml(rep.id)}"
                title="Eliminar respuesta"
                aria-label="Eliminar respuesta"
              >✕</button>
            </span>
          </div>
          <div class="reply-text">${escapeHtml(rep.text)}</div>
        </div>`
      )
      .join("");

    const formHtml = isReplyOpen
      ? `
        <form class="inline-reply-form" data-reply-kind="${escapeHtml(kind)}" data-reply-id="${escapeHtml(item.id)}">
          <input
            type="text"
            class="inline-reply-input"
            data-reply-draft-key="${escapeHtml(key)}"
            placeholder="Escribe una respuesta..."
            maxlength="500"
            value="${escapeHtml(app.replyDrafts[key] || "")}"
            required
          />
          <button type="submit" class="btn-rose btn-reply-send">Enviar</button>
        </form>`
      : "";

    return `
      <div class="item-replies-wrap">
        ${listHtml}
        ${formHtml}
      </div>`;
  }

  function renderMessagesSection() {
    const list = app.shared.messages || [];
    document.getElementById("messagesCountBadge").textContent =
      `${list.length} ${list.length === 1 ? "mensaje" : "mensajes"}`;

    const container = document.getElementById("messagesList");
    if (isEditingInside(container)) {
      app.deferredRenderMessages = true;
      return;
    }
    app.deferredRenderMessages = false;

    if (list.length === 0) {
      container.innerHTML = `<div class="empty-whisper">Aún no hay mensajes escritos. Sé la primera persona en dejar una notita aquí 💌</div>`;
      return;
    }

    container.innerHTML = list
      .map(
        (m) => `
        <article class="letter-card">
          <div class="letter-top">
            <span class="letter-author">
              <span>🌷 ${escapeHtml(m.author)}</span>
              ${m.mood ? `<span class="letter-mood">${escapeHtml(m.mood)}</span>` : ""}
            </span>
            <span style="color:var(--text-muted);">${escapeHtml(formatRelativeOrDate(m.createdAt))}</span>
          </div>
          <div class="letter-body">${escapeHtml(m.text)}</div>
          <div class="letter-footer">
            ${renderItemReactionsHtml("message", m, true)}
            <button type="button" class="delete-link" data-del-msg="${escapeHtml(m.id)}" title="Borrar mensaje">
              Eliminar
            </button>
          </div>
          ${renderItemRepliesHtml("message", m)}
        </article>`
      )
      .join("");
  }

  async function loadAndDecryptPhotoElement(photoMeta, imgEl) {
    const cached = await getCachedPhoto(photoMeta.id);
    if (cached) {
      imgEl.src = cached;
      return;
    }
    try {
      const file = await githubGetFile(photoMeta.filePath);
      if (!file) return;
      const env = JSON.parse(file.text);
      const dec = await window.CryptoVault.decryptJson(env, app.keyPair);
      if (dec && dec.dataUrl) {
        await setCachedPhoto(photoMeta.id, dec.dataUrl);
        imgEl.src = dec.dataUrl;
      }
    } catch (_e) {
      // Silencioso si aún carga
    }
  }

  function renderPhotosSection() {
    const list = app.shared.photos || [];
    document.getElementById("photosCountBadge").textContent =
      `${list.length} ${list.length === 1 ? "foto" : "fotos"}`;

    const grid = document.getElementById("polaroidGrid");
    if (isEditingInside(grid)) {
      app.deferredRenderPhotos = true;
      return;
    }
    app.deferredRenderPhotos = false;

    if (list.length === 0) {
      grid.innerHTML = `<div class="empty-whisper" style="grid-column:1/-1;">Nuestro álbum está listo para guardar nuestras primeras fotos juntos o de nuestro día a día 📸</div>`;
      return;
    }

    grid.innerHTML = list
      .map(
        (p) => {
          const memSrc = app.photoMemCache.get(p.id);
          return `
        <div class="polaroid-card">
          <div class="polaroid-frame" data-open-photo="${escapeHtml(p.id)}">
            <img id="pimg_${escapeHtml(p.id)}" ${memSrc ? `src="${escapeHtml(memSrc)}"` : ""} alt="${escapeHtml(p.caption || "Foto")}" loading="lazy" />
          </div>
          ${p.caption ? `<div class="polaroid-caption">“${escapeHtml(p.caption)}”</div>` : ""}
          <div class="polaroid-meta">
            <span>${escapeHtml(p.author)} • ${escapeHtml(formatRelativeOrDate(p.createdAt))}</span>
          </div>
          <div class="polaroid-actions-row">
            ${renderItemReactionsHtml("photo", p, true)}
            <button
              type="button"
              class="photo-delete-btn"
              data-del-photo="${escapeHtml(p.id)}"
              title="Eliminar foto"
              aria-label="Eliminar foto"
            >
              <svg viewBox="0 0 24 24" aria-hidden="true">
                <path d="M4 7h16M10 11v6m4-6v6M6 7l1 14h10l1-14M9 7V4h6v3" />
              </svg>
            </button>
          </div>
          ${renderItemRepliesHtml("photo", p)}
        </div>`;
        }
      )
      .join("");

    // Cargar imágenes cifradas de forma asíncrona
    for (const p of list) {
      const imgEl = document.getElementById(`pimg_${p.id}`);
      if (imgEl && !imgEl.getAttribute("src")) {
        loadAndDecryptPhotoElement(p, imgEl);
      }
    }
  }

  function renderApp() {
    renderHeroAndIdentity();
    renderReactionsSection();
    renderMessagesSection();
    renderPhotosSection();
    updateNeglectTheme();
  }

  function updateNeglectTheme() {
    const notice = document.getElementById("neglectNotice");
    const closedScreen = document.getElementById("closedScreen");
    const appShell = document.getElementById("appShell");
    if (!notice) return;
    if (!app.unlocked || !app.hasLoadedSharedState) {
      document.body.removeAttribute("data-neglect-level");
      notice.classList.add("hidden");
      if (closedScreen) closedScreen.classList.add("hidden");
      return;
    }

    const { level, inactiveDays, recentAuthorsCount, isClosed } = computeMutualNeglect(app.shared);

    if (isClosed) {
      document.body.dataset.neglectLevel = "4";
      notice.classList.add("hidden");
      if (appShell) appShell.classList.add("hidden");
      for (const mId of ["identityModal", "settingsModal", "lightboxModal", "downloadAppModal"]) {
        document.getElementById(mId)?.classList.add("hidden");
      }
      const reasonEl = document.getElementById("closedReasonText");
      if (reasonEl) {
        reasonEl.textContent = recentAuthorsCount === 1
          ? "Tal vez fue una mala idea o una idea precipitada"
          : `Pasaron ${Math.max(inactiveDays, 5)} días sin que ninguno volviera a encontrarse aquí. Cuando el silencio dura tanto, este lugar deja de tener sentido.`;
      }
      if (closedScreen) closedScreen.classList.remove("hidden");
      return;
    }

    if (closedScreen) closedScreen.classList.add("hidden");
    if (appShell) appShell.classList.remove("hidden");

    if (level > 0) {
      document.body.dataset.neglectLevel = String(level);
    } else {
      document.body.removeAttribute("data-neglect-level");
    }
    const subEl = document.getElementById("neglectNoticeSub");
    if (subEl && level > 0) {
      subEl.textContent = "Este rincón necesita de los dos para volver a florecer.";
    }
    notice.classList.toggle("hidden", level === 0);
  }

  // --- COMPRESIÓN SUAVE DE FOTOS EN NAVEGADOR ---
  function drawAndCompressPhotoSource(source, w0, h0) {
    if (!w0 || !h0) {
      throw new Error("No se pudo procesar la imagen seleccionada.");
    }
    const MAX_DIM = 1080;
    let w = w0;
    let h = h0;
    if (w > MAX_DIM || h > MAX_DIM) {
      if (w >= h) {
        h = Math.round((h * MAX_DIM) / w);
        w = MAX_DIM;
      } else {
        w = Math.round((w * MAX_DIM) / h);
        h = MAX_DIM;
      }
    }
    const canvas = document.createElement("canvas");
    canvas.width = w;
    canvas.height = h;
    const ctx = canvas.getContext("2d");
    ctx.drawImage(source, 0, 0, w, h);

    let dataUrl = canvas.toDataURL("image/jpeg", 0.80);
    if (dataUrl.length > 420000) {
      dataUrl = canvas.toDataURL("image/jpeg", 0.68);
    }
    return dataUrl;
  }

  async function compressImageFile(file) {
    if (typeof createImageBitmap === "function") {
      try {
        const bitmap = await createImageBitmap(file, { imageOrientation: "from-image" });
        try {
          return drawAndCompressPhotoSource(bitmap, bitmap.width, bitmap.height);
        } finally {
          if (typeof bitmap.close === "function") bitmap.close();
        }
      } catch (_e) {
        // Fallback con Image() si el navegador no soporta createImageBitmap para este formato
      }
    }

    return new Promise((resolve, reject) => {
      const url = URL.createObjectURL(file);
      const img = new Image();
      img.onload = () => {
        URL.revokeObjectURL(url);
        try {
          resolve(drawAndCompressPhotoSource(img, img.naturalWidth || img.width, img.naturalHeight || img.height));
        } catch (err) {
          reject(err);
        }
      };
      img.onerror = () => {
        URL.revokeObjectURL(url);
        reject(new Error("No se pudo procesar la imagen seleccionada."));
      };
      img.src = url;
    });
  }

  // --- DESBLOQUEO CON CLAVE SECRETA ---
  async function tryUnlockWithPin(pinValue, remember) {
    const errEl = document.getElementById("lockError");
    const btn = document.getElementById("btnUnlock");
    errEl.textContent = "";
    btn.disabled = true;

    try {
      const keys = await window.CryptoVault.deriveKeys(pinValue);
      const cfg = await window.CryptoVault.decryptJson(window.ENCRYPTED_VAULT_CONFIG, keys);

      app.pin = String(pinValue).trim();
      app.keyPair = keys;
      app.repoCfg = cfg;
      app.unlocked = true;

      if (remember) {
        app.device.rememberedPin = app.pin;
        saveDevicePrefs();
      } else {
        app.device.rememberedPin = "";
        saveDevicePrefs();
        try { sessionStorage.setItem(SESSION_PIN_KEY, app.pin); } catch (_e) {}
      }

      document.getElementById("lockScreen").classList.add("hidden");
      document.getElementById("appShell").classList.remove("hidden");

      renderAmbientPetals();
      renderApp();

      if (app.clockTimer) clearInterval(app.clockTimer);
      app.clockTimer = setInterval(updateLiveClock, 1000);

      await fetchRemoteState(false);

      reportTelemetry("visit", "Ingreso a la página");
      if (app.telemetryTimer) clearInterval(app.telemetryTimer);
      app.telemetryTimer = setInterval(() => {
        if (!document.hidden && app.unlocked) reportTelemetry("heartbeat");
      }, HEARTBEAT_INTERVAL_MS);

      const savedProfiles = app.shared.profiles || [];
      const hasSavedAuthor = app.device.authorName
        && savedProfiles.some((name) => name.toLowerCase() === app.device.authorName.trim().toLowerCase());
      if (!hasSavedAuthor && !computeMutualNeglect(app.shared).isClosed) {
        openIdentityModal(null);
      }

      if (app.pollTimer) clearInterval(app.pollTimer);
      app.pollTimer = setInterval(() => {
        if (!document.hidden) fetchRemoteState(true);
      }, POLL_INTERVAL_MS);
      if (app.neglectTimer) clearInterval(app.neglectTimer);
      app.neglectTimer = setInterval(updateNeglectTheme, 60000);
    } catch (_err) {
      errEl.textContent = "Clave incorrecta • Intenta de nuevo 🌷";
    } finally {
      btn.disabled = false;
    }
  }

  // --- VERIFICACIÓN AUTOMÁTICA DE VERSIÓN DE APK ---
  function getInstalledApkVersion() {
    const m = (navigator.userAgent || "").match(/EstasMuyLejosAPK\/([\d.]+)/i);
    if (m && m[1]) return String(m[1]).trim();
    const bridgeVer = window.ESTAS_MUY_LEJOS_APK?.appVersion;
    return bridgeVer ? String(bridgeVer).trim() : "";
  }

  function compareSemver(verA, verB) {
    const a = String(verA || "").replace(/^[vV]/, "").split(".").map((n) => parseInt(n, 10) || 0);
    const b = String(verB || "").replace(/^[vV]/, "").split(".").map((n) => parseInt(n, 10) || 0);
    const len = Math.max(a.length, b.length, 3);
    for (let i = 0; i < len; i++) {
      const va = a[i] || 0;
      const vb = b[i] || 0;
      if (va > vb) return 1;
      if (va < vb) return -1;
    }
    return 0;
  }

  async function fetchLatestApkReleaseInfo() {
    const owner = app.repoCfg?.owner || "Dcosme011";
    const repo = app.repoCfg?.repo || "Estas-muy-lejos";
    const relUrl = `https://api.github.com/repos/${owner}/${repo}/releases/latest`;
    const res = await fetchWithTimeout(relUrl, { headers: { Accept: "application/vnd.github+json" } }, 6000);
    if (!res.ok) return null;
    const rel = await res.json();
    const apkAsset = (rel.assets || []).find((a) => /\.apk$/i.test(a.name || ""));
    return {
      tag: rel.tag_name || "",
      size: apkAsset?.size || 0,
      downloadUrl: apkAsset?.browser_download_url || ""
    };
  }

  async function checkForApkUpdate() {
    const installed = getInstalledApkVersion();
    if (!installed) return;

    const row = document.getElementById("apkInstalledVersionRow");
    const rowText = document.getElementById("apkInstalledVersionText");
    const settingsUpd = document.getElementById("apkSettingsUpdateLink");
    const banner = document.getElementById("apkUpdateBanner");

    if (row) row.classList.remove("hidden");
    if (rowText) rowText.textContent = `📲 App instalada: v${installed} • Comprobando...`;

    try {
      const info = await fetchLatestApkReleaseInfo();
      if (info && info.tag && compareSemver(info.tag, installed) > 0) {
        const dlHref = info.downloadUrl || "https://github.com/Dcosme011/Estas-muy-lejos/releases/latest/download/EstasMuyLejos.apk";
        const latestEl = document.getElementById("apkLatestVersionText");
        const subEl = document.getElementById("apkUpdateSubText");
        const updLink = document.getElementById("apkUpdateLink");
        if (latestEl) latestEl.textContent = info.tag;
        if (subEl) subEl.textContent = `Tienes instalada la v${installed}. Actualiza para obtener las mejoras nativas.`;
        if (updLink) updLink.href = dlHref;
        if (banner) banner.classList.remove("hidden");

        if (rowText) rowText.textContent = `📲 App instalada: v${installed} → Nueva ${info.tag}`;
        if (settingsUpd) {
          settingsUpd.href = dlHref;
          settingsUpd.classList.remove("hidden");
        }
      } else {
        if (banner) banner.classList.add("hidden");
        if (rowText) rowText.textContent = `📲 App instalada: v${installed} • Al día ✓`;
        if (settingsUpd) settingsUpd.classList.add("hidden");
      }
    } catch (_e) {
      if (rowText) rowText.textContent = `📲 App instalada: v${installed}`;
    }
  }

  // --- EVENTOS ---
  function bindEvents() {
    // Formulario de desbloqueo
    document.getElementById("unlockForm").addEventListener("submit", (e) => {
      e.preventDefault();
      const pin = document.getElementById("pinInput").value;
      const remember = document.getElementById("chkRememberPin").checked;
      tryUnlockWithPin(pin, remember);
    });

    // Bloquear manualmente (disponible desde barra superior y pantalla de cierre)
    function lockSessionNow() {
      app.unlocked = false;
      app.hasLoadedSharedState = false;
      app.keyPair = null;
      app.repoCfg = null;
      app.device.rememberedPin = "";
      saveDevicePrefs();
      try { sessionStorage.removeItem(SESSION_PIN_KEY); } catch (_e) {}
      if (app.pollTimer) clearInterval(app.pollTimer);
      if (app.neglectTimer) clearInterval(app.neglectTimer);
      if (app.telemetryTimer) clearInterval(app.telemetryTimer);
      updateNeglectTheme();
      document.getElementById("pinInput").value = "";
      document.getElementById("appShell").classList.add("hidden");
      document.getElementById("closedScreen")?.classList.add("hidden");
      document.getElementById("lockScreen").classList.remove("hidden");
    }

    document.getElementById("btnLockNow").addEventListener("click", lockSessionNow);
    const btnClosedLock = document.getElementById("btnClosedLock");
    if (btnClosedLock) btnClosedLock.addEventListener("click", lockSessionNow);

    // Reapertura discreta cuando ambos o uno decide volver a intentarlo
    const btnReopenVault = document.getElementById("btnReopenVault");
    if (btnReopenVault) {
      btnReopenVault.addEventListener("click", async () => {
        if (!confirm("¿Seguro que quieren volver a abrir este rincón? Todos los mensajes, cariños y fotos siguen intactos.")) {
          return;
        }
        btnReopenVault.disabled = true;
        const nowIso = new Date().toISOString();
        const ok = await mutateSharedState((st) => {
          st.reopenedAt = nowIso;
          st.lastActivityAt = nowIso;
          const curCtrl = normalizeControls(st.controls);
          if (curCtrl.forcedState === "closed") {
            st.controls = { ...curCtrl, forcedState: "auto", updatedAt: nowIso };
          }
          return st;
        }, "Reabrir rincón");
        btnReopenVault.disabled = false;
        if (ok) {
          showToast("Rincón reabierto 🌹");
          reportTelemetry("reopen", "Reabrió el rincón");
        }
      });
    }

    // Sincronizar ahora + al volver a abrir el celular
    document.getElementById("btnSyncNow").addEventListener("click", () => fetchRemoteState(true));
    document.addEventListener("visibilitychange", () => {
      if (!document.hidden && app.unlocked) {
        fetchRemoteState(true);
        if (Date.now() - app.lastReturnPingAt > 60000) {
          app.lastReturnPingAt = Date.now();
          reportTelemetry("return", "Volvió a la página");
        }
      }
    });

    // Cambiar o elegir perfil guardado
    document.getElementById("btnEditIdentity").addEventListener("click", () => {
      openIdentityModal(null);
    });

    document.getElementById("savedProfilesList").addEventListener("click", async (e) => {
      const delBtn = e.target.closest("[data-del-profile]");
      if (delBtn) {
        e.stopPropagation();
        const nameToDel = delBtn.dataset.delProfile;
        if (!confirm(`¿Quitar el perfil "${nameToDel}" de la lista?`)) return;
        if (app.device.authorName && app.device.authorName.toLowerCase() === nameToDel.toLowerCase()) {
          app.device.authorName = "";
          saveDevicePrefs();
        }
        await mutateSharedState((st) => {
          const low = nameToDel.toLowerCase();
          st.profiles = (st.profiles || []).filter((p) => p.toLowerCase() !== low);
          st.deletedProfiles = [...(st.deletedProfiles || []), low];
          return st;
        }, `Eliminar perfil ${nameToDel}`);
        renderSavedProfilesPicker();
        return;
      }

      const chip = e.target.closest("[data-pick-profile]");
      if (chip) {
        selectProfileName(chip.dataset.pickProfile, false);
      }
    });

    document.getElementById("identityForm").addEventListener("submit", (e) => {
      e.preventDefault();
      const val = document.getElementById("authorNameInput").value.trim();
      if (!val) return;
      selectProfileName(val, true);
    });

    // Selección de emoji rápido
    document.getElementById("emojiGrid").addEventListener("click", (e) => {
      const btn = e.target.closest(".emoji-btn");
      if (!btn) return;
      document.querySelectorAll(".emoji-btn").forEach((b) => b.classList.remove("selected"));
      btn.classList.add("selected");
      document.getElementById("customEmojiInput").value = btn.dataset.emoji;
      const noteInp = document.getElementById("reactionNoteInput");
      if (!noteInp.value.trim()) {
        noteInp.placeholder = `Opcional: "${btn.dataset.label}"...`;
      }
    });

    // Enviar cariño / emoji
    document.getElementById("reactionForm").addEventListener("submit", (e) => {
      e.preventDefault();
      const emoji = document.getElementById("customEmojiInput").value.trim() || "🌹";
      const note = document.getElementById("reactionNoteInput").value.trim();

      requireAuthor(async (author) => {
        const btn = document.getElementById("btnSendReaction");
        btn.disabled = true;
        launchEmojiBurst(emoji);

        const newReaction = {
          id: uid("r"),
          emoji,
          note,
          author,
          createdAt: new Date().toISOString()
        };

        const ok = await mutateSharedState((st) => {
          st.reactions = [newReaction, ...(st.reactions || [])].slice(0, 60);
          st.lastActivityAt = newReaction.createdAt;
          recordAuthorActivity(st, author, newReaction.createdAt);
          return st;
        }, `Cariño ${emoji}`);

        if (ok) {
          document.getElementById("reactionNoteInput").value = "";
          showToast(`Cariño ${emoji} enviado`);
          reportTelemetry("reaction", `${emoji}${note ? " " + note : ""}`);
        }
        btn.disabled = false;
      });
    });

    document.getElementById("btnReplayReaction").addEventListener("click", () => {
      const latest = app.shared.reactions?.[0];
      if (latest) launchEmojiBurst(latest.emoji);
    });

    // Selector de estado/mood en mensajes
    document.getElementById("moodPills").addEventListener("click", (e) => {
      const pill = e.target.closest(".mood-pill");
      if (!pill) return;
      document.querySelectorAll(".mood-pill").forEach((p) => p.classList.remove("active"));
      pill.classList.add("active");
      app.selectedMood = pill.dataset.mood;
    });

    // Enviar mensaje / carta
    document.getElementById("messageForm").addEventListener("submit", (e) => {
      e.preventDefault();
      const textarea = document.getElementById("messageTextarea");
      const text = textarea.value.trim();
      if (!text) return;

      requireAuthor(async (author) => {
        const btn = document.getElementById("btnSendMessage");
        btn.disabled = true;
        const newMsg = {
          id: uid("m"),
          text,
          mood: app.selectedMood,
          author,
          hearts: 0,
          createdAt: new Date().toISOString()
        };
        const ok = await mutateSharedState((st) => {
          st.messages = [newMsg, ...(st.messages || [])];
          st.lastActivityAt = newMsg.createdAt;
          recordAuthorActivity(st, author, newMsg.createdAt);
          return st;
        }, "Nuevo mensaje");

        if (ok) {
          textarea.value = "";
          launchEmojiBurst("💌");
          showToast("Mensaje guardado 💌");
          reportTelemetry("message", app.selectedMood);
        }
        btn.disabled = false;
      });
    });

  // --- REACCIONES CON EMOJI Y RESPUESTAS EN MENSAJES Y FOTOS ---
  function refreshSectionByKind(kind) {
    if (kind === "photo") renderPhotosSection();
    else renderMessagesSection();
  }

  function toggleItemReaction(kind, itemId, rawEmoji) {
    const emoji = String(rawEmoji || "").trim().slice(0, 8);
    if (!emoji) return;

    requireAuthor(async (author) => {
      let added = false;
      const nowIso = new Date().toISOString();
      const targetProp = kind === "photo" ? "photos" : "messages";

      app.openPickerKey = "";
      const ok = await mutateSharedState((st) => {
        const list = st[targetProp] || [];
        const target = list.find((it) => it.id === itemId);
        if (!target) return st;

        const rxMap = normalizeReactionsMap(target.reactions);
        const curAuthors = rxMap[emoji] || [];
        const authorLow = author.toLowerCase();
        const exists = curAuthors.some((a) => a.toLowerCase() === authorLow);

        if (exists) {
          const filtered = curAuthors.filter((a) => a.toLowerCase() !== authorLow);
          if (filtered.length > 0) rxMap[emoji] = filtered;
          else delete rxMap[emoji];
          added = false;
        } else {
          rxMap[emoji] = [...curAuthors, author];
          target.lastInteractionAt = nowIso;
          st.lastActivityAt = nowIso;
          recordAuthorActivity(st, author, nowIso);
          added = true;
        }

        if (Object.keys(rxMap).length > 0) target.reactions = rxMap;
        else delete target.reactions;
        return st;
      }, `Reacción ${emoji}`);

      if (ok && added) {
        launchEmojiBurst(emoji);
        reportTelemetry("reaction", `${kind === "photo" ? "Foto" : "Mensaje"} ${emoji}`);
      }
    });
  }

  function addItemReply(kind, itemId, rawText) {
    const cleanText = String(rawText || "").trim();
    if (!cleanText) return;

    requireAuthor(async (author) => {
      const nowIso = new Date().toISOString();
      const key = getInteractionKey(kind, itemId);
      const targetProp = kind === "photo" ? "photos" : "messages";
      const replyObj = {
        id: uid("rep"),
        author,
        text: cleanText,
        createdAt: nowIso
      };

      const ok = await mutateSharedState((st) => {
        const list = st[targetProp] || [];
        const target = list.find((it) => it.id === itemId);
        if (!target) return st;
        const nextReplies = [...(Array.isArray(target.replies) ? target.replies : []), replyObj].slice(-100);
        target.replies = nextReplies;
        target.lastInteractionAt = nowIso;
        st.lastActivityAt = nowIso;
        recordAuthorActivity(st, author, nowIso);
        return st;
      }, "Responder");

      if (ok) {
        delete app.replyDrafts[key];
        app.openReplyKey = "";
        refreshSectionByKind(kind);
        showToast("Respuesta enviada 💬");
        reportTelemetry("message", `Respuesta a ${kind === "photo" ? "foto" : "mensaje"}`);
      }
    });
  }

  async function deleteItemReply(kind, itemId, replyId) {
    if (!confirm("¿Eliminar esta respuesta?")) return;
    const targetProp = kind === "photo" ? "photos" : "messages";
    await mutateSharedState((st) => {
      const list = st[targetProp] || [];
      const target = list.find((it) => it.id === itemId);
      if (target && Array.isArray(target.replies)) {
        target.replies = target.replies.filter((r) => r.id !== replyId);
        if (target.replies.length === 0) delete target.replies;
      }
      st.deletedIds = [...(st.deletedIds || []), replyId];
      return st;
    }, "Eliminar respuesta");
  }

  function bindInteractionDelegation(containerEl, kind) {
    if (!containerEl) return;

    containerEl.addEventListener("click", (e) => {
      const reactBtn = e.target.closest("[data-react-emoji]");
      if (reactBtn) {
        toggleItemReaction(reactBtn.dataset.reactKind || kind, reactBtn.dataset.reactId, reactBtn.dataset.reactEmoji);
        return;
      }

      const pickerBtn = e.target.closest("[data-toggle-picker]");
      if (pickerBtn) {
        const key = pickerBtn.dataset.togglePicker;
        app.openPickerKey = app.openPickerKey === key ? "" : key;
        if (app.openPickerKey) app.openReplyKey = "";
        refreshSectionByKind(kind);
        return;
      }

      const replyBtn = e.target.closest("[data-toggle-reply]");
      if (replyBtn) {
        const key = replyBtn.dataset.toggleReply;
        app.openReplyKey = app.openReplyKey === key ? "" : key;
        if (app.openReplyKey) app.openPickerKey = "";
        refreshSectionByKind(kind);
        if (app.openReplyKey === key) {
          const inp = containerEl.querySelector(`[data-reply-draft-key="${CSS.escape ? CSS.escape(key) : key}"]`);
          if (inp) setTimeout(() => inp.focus(), 20);
        }
        return;
      }

      const delRepBtn = e.target.closest("[data-del-reply-id]");
      if (delRepBtn) {
        deleteItemReply(
          delRepBtn.dataset.delReplyKind || kind,
          delRepBtn.dataset.delReplyItem,
          delRepBtn.dataset.delReplyId
        );
      }
    });

    containerEl.addEventListener("input", (e) => {
      const inp = e.target.closest("[data-reply-draft-key]");
      if (inp) {
        app.replyDrafts[inp.dataset.replyDraftKey] = inp.value;
      }
    });

    containerEl.addEventListener("submit", (e) => {
      const emojiForm = e.target.closest(".inline-custom-emoji-form");
      if (emojiForm) {
        e.preventDefault();
        const customInp = emojiForm.querySelector(".inline-emoji-custom");
        const val = customInp ? customInp.value.trim() : "";
        if (!val) return;
        toggleItemReaction(emojiForm.dataset.customEmojiKind || kind, emojiForm.dataset.customEmojiId, val);
        return;
      }

      const replyForm = e.target.closest(".inline-reply-form");
      if (replyForm) {
        e.preventDefault();
        const replyInp = replyForm.querySelector(".inline-reply-input");
        const text = replyInp ? replyInp.value.trim() : "";
        if (!text) return;
        addItemReply(replyForm.dataset.replyKind || kind, replyForm.dataset.replyId, text);
      }
    });

    containerEl.addEventListener("focusout", () => {
      setTimeout(() => {
        if (!isEditingInside(containerEl)) {
          if (kind === "photo" && app.deferredRenderPhotos) renderPhotosSection();
          if (kind === "message" && app.deferredRenderMessages) renderMessagesSection();
        }
      }, 120);
    });
  }

    // Reacciones, respuestas y borrado en mensajes y fotos
    const messagesListEl = document.getElementById("messagesList");
    bindInteractionDelegation(messagesListEl, "message");
    messagesListEl.addEventListener("click", async (e) => {
      const delBtn = e.target.closest("[data-del-msg]");
      if (delBtn) {
        const id = delBtn.dataset.delMsg;
        if (!confirm("¿Deseas eliminar este mensaje?")) return;
        await mutateSharedState((st) => {
          st.messages = (st.messages || []).filter((m) => m.id !== id);
          st.deletedIds = [...(st.deletedIds || []), id];
          return st;
        }, "Eliminar mensaje");
      }
    });

    // Subir foto (cámara directa o galería)
    async function handlePhotoInputChange(e) {
      const inputEl = e.currentTarget;
      const file = inputEl.files?.[0];
      if (!file) return;
      try {
        const dataUrl = await compressImageFile(file);
        app.pendingPhotoDataUrl = dataUrl;
        document.getElementById("photoPreviewImg").src = dataUrl;
        document.getElementById("photoPreviewStage").classList.remove("hidden");
      } catch (err) {
        showToast(err.message || "Error leyendo la foto");
      } finally {
        inputEl.value = "";
      }
    }

    const photoCameraInput = document.getElementById("photoCameraInput");
    if (photoCameraInput) photoCameraInput.addEventListener("change", handlePhotoInputChange);
    document.getElementById("photoFileInput").addEventListener("change", handlePhotoInputChange);

    document.getElementById("btnCancelPhoto").addEventListener("click", () => {
      app.pendingPhotoDataUrl = null;
      document.getElementById("photoCaptionInput").value = "";
      document.getElementById("photoPreviewStage").classList.add("hidden");
    });

    document.getElementById("btnUploadPhoto").addEventListener("click", () => {
      if (!app.pendingPhotoDataUrl) return;
      const caption = document.getElementById("photoCaptionInput").value.trim();

      requireAuthor(async (author) => {
        const btn = document.getElementById("btnUploadPhoto");
        btn.disabled = true;
        setSyncIndicator(true, "Subiendo foto...");

        try {
          const photoId = uid("p");
          const filePath = `vault/photos/${photoId}.json`;
          const encPhoto = await window.CryptoVault.encryptJson(
            { id: photoId, dataUrl: app.pendingPhotoDataUrl },
            app.keyPair
          );

          await githubPutFile(filePath, JSON.stringify(encPhoto), "Subir foto cifrada");
          await setCachedPhoto(photoId, app.pendingPhotoDataUrl);

          const meta = {
            id: photoId,
            filePath,
            caption,
            author,
            hearts: 0,
            createdAt: new Date().toISOString()
          };

          const ok = await mutateSharedState((st) => {
            st.photos = [meta, ...(st.photos || [])];
            st.lastActivityAt = meta.createdAt;
            recordAuthorActivity(st, author, meta.createdAt);
            return st;
          }, "Registrar foto en álbum");

          if (ok) {
            app.pendingPhotoDataUrl = null;
            document.getElementById("photoCaptionInput").value = "";
            document.getElementById("photoPreviewStage").classList.add("hidden");
            launchEmojiBurst("📸");
            showToast("Foto publicada en nuestro álbum 📸");
            reportTelemetry("photo", caption || "Foto subida");
          }
        } catch (_err) {
          showToast("No se pudo subir la foto. Intenta nuevamente.");
        } finally {
          btn.disabled = false;
        }
      });
    });

    // Reacciones, respuestas, ampliación y borrado en galería de fotos
    const polaroidGridEl = document.getElementById("polaroidGrid");
    bindInteractionDelegation(polaroidGridEl, "photo");
    polaroidGridEl.addEventListener("click", async (e) => {
      const openFrame = e.target.closest("[data-open-photo]");
      if (openFrame) {
        const id = openFrame.dataset.openPhoto;
        const meta = (app.shared.photos || []).find((p) => p.id === id);
        const imgEl = document.getElementById(`pimg_${id}`);
        if (meta && imgEl && imgEl.src) {
          document.getElementById("lightboxImg").src = imgEl.src;
          document.getElementById("lightboxCaption").textContent = meta.caption || "";
          document.getElementById("lightboxModal").classList.remove("hidden");
        }
        return;
      }

      const delBtn = e.target.closest("[data-del-photo]");
      if (delBtn) {
        const id = delBtn.dataset.delPhoto;
        if (!confirm("¿Eliminar esta foto del álbum?")) return;
        const meta = (app.shared.photos || []).find((p) => p.id === id);
        const removed = await mutateSharedState((st) => {
          st.photos = (st.photos || []).filter((p) => p.id !== id);
          st.deletedIds = [...(st.deletedIds || []), id];
          return st;
        }, "Quitar foto del álbum");
        if (!removed) return;

        await deleteCachedPhoto(id);
        if (meta && meta.filePath) {
          try {
            const remotePhoto = await githubGetFile(meta.filePath);
            if (remotePhoto?.sha) {
              await githubDeleteFile(meta.filePath, remotePhoto.sha, "Eliminar foto cifrada");
            }
          } catch (_err) {
            showToast("La foto se quitó del álbum, pero no se pudo borrar el archivo cifrado de GitHub.");
            return;
          }
        }
        showToast("Foto eliminada del álbum");
      }
    });

    document.getElementById("btnClearTestData").addEventListener("click", async (e) => {
      if (!confirm("Se borrarán todos los perfiles guardados y las reacciones enviadas en todos los dispositivos. Los mensajes y las fotos se conservarán. ¿Continuar?")) return;

      const btn = e.currentTarget;
      btn.disabled = true;
      const cleared = await mutateSharedState((st) => {
        const profileTombstones = (st.profiles || []).map((name) => String(name).toLowerCase());
        const reactionTombstones = (st.reactions || []).map((reaction) => reaction.id).filter(Boolean);

        st.profiles = [];
        st.deletedProfiles = Array.from(new Set([...(st.deletedProfiles || []), ...profileTombstones])).slice(-100);
        st.reactions = [];
        st.deletedIds = Array.from(new Set([...(st.deletedIds || []), ...reactionTombstones])).slice(-250);
        return st;
      }, "Limpiar perfiles y reacciones de prueba");

      if (cleared) {
        app.device.authorName = "";
        saveDevicePrefs();
        renderHeroAndIdentity();
        showToast("Perfiles y reacciones de prueba eliminados");
      }
      btn.disabled = false;
    });

    // Ajustes
    document.getElementById("btnOpenSettings").addEventListener("click", () => {
      document.getElementById("settingTitleInput").value = app.shared.title || "Estás muy lejos";
      document.getElementById("settingWhisperInput").value = app.shared.whisper || "";
      document.getElementById("settingStartDateInput").value = app.shared.startDate || "2026-12-11";
      document.getElementById("chkShowPetals").checked = app.device.showPetals;
      document.getElementById("newGithubTokenInput").value = "";
      document.getElementById("settingsModal").classList.remove("hidden");
    });

    document.getElementById("settingsForm").addEventListener("submit", async (e) => {
      e.preventDefault();
      const newTitle = document.getElementById("settingTitleInput").value.trim() || "Estás muy lejos";
      const newWhisper = document.getElementById("settingWhisperInput").value.trim();
      const newStart = document.getElementById("settingStartDateInput").value || "2026-12-11";
      const petals = document.getElementById("chkShowPetals").checked;
      const newToken = document.getElementById("newGithubTokenInput").value.trim();

      app.device.showPetals = petals;
      saveDevicePrefs();
      renderAmbientPetals();

      // Si ingresó un nuevo token de GitHub, cifrarlo con la misma clave y actualizar vault-config.js en main
      if (newToken) {
        try {
          const nextCfg = { ...app.repoCfg, token: newToken };
          const env = await window.CryptoVault.encryptJson(nextCfg, app.keyPair);
          const jsBody = `// Configuración sincronizada cifrada extremo a extremo (PBKDF2-HMAC-SHA256)\nwindow.ENCRYPTED_VAULT_CONFIG = ${JSON.stringify(env)};\n`;
          app.repoCfg = nextCfg;
          const mainVault = await githubGetFile("vault-config.js", "main");
          await githubPutFile(
            "vault-config.js",
            jsBody,
            "Renovar configuración cifrada",
            mainVault?.sha,
            "main"
          );
          showToast("Llave de sincronización renovada y cifrada ✓");
        } catch (_err) {
          showToast("No se pudo actualizar la llave de GitHub; verifica los permisos del nuevo token.");
        }
      }

      await mutateSharedState((st) => {
        st.title = newTitle;
        st.whisper = newWhisper;
        st.startDate = newStart;
        return st;
      }, "Actualizar detalles");

      document.getElementById("settingsModal").classList.add("hidden");
      showToast("Ajustes guardados 🌹");
    });

    // Descarga y aviso de actualización de APK
    const dismissApkBtn = document.getElementById("btnDismissApkUpdate");
    if (dismissApkBtn) {
      dismissApkBtn.addEventListener("click", () => {
        document.getElementById("apkUpdateBanner")?.classList.add("hidden");
      });
    }

    const btnDownloadApp = document.getElementById("btnDownloadApp");
    if (btnDownloadApp) {
      if (getInstalledApkVersion()) {
        btnDownloadApp.classList.add("hidden");
      } else {
        btnDownloadApp.addEventListener("click", async () => {
          document.getElementById("downloadAppModal").classList.remove("hidden");
          const badgeEl = document.getElementById("apkVersionBadge");
          try {
            const info = await fetchLatestApkReleaseInfo();
            if (info) {
              if (badgeEl && info.tag) {
                const mb = info.size ? ` • ${(info.size / (1024 * 1024)).toFixed(1)} MB` : "";
                badgeEl.textContent = `Android • ${info.tag}${mb}`;
              }
              if (info.downloadUrl) {
                document.getElementById("apkDownloadLink").href = info.downloadUrl;
              }
            }
          } catch (_e) {
            // Mantener enlace por defecto a releases/latest/download/EstasMuyLejos.apk
          }
        });
      }
    }

    // Cerrar modales
    document.querySelectorAll("[data-close-modal]").forEach((btn) => {
      btn.addEventListener("click", () => {
        document.getElementById(btn.dataset.closeModal).classList.add("hidden");
      });
    });

    document.querySelectorAll(".modal-overlay").forEach((ov) => {
      ov.addEventListener("click", (e) => {
        if (e.target === ov) ov.classList.add("hidden");
      });
    });
  }

  function init() {
    loadDevicePrefs();
    renderAmbientPetals();
    bindEvents();
    checkForApkUpdate();

    if (app.device.rememberedPin) {
      tryUnlockWithPin(app.device.rememberedPin, true);
    }
  }

  if (document.readyState === "loading") {
    document.addEventListener("DOMContentLoaded", init);
  } else {
    init();
  }
})();
