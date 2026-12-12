(function () {
  "use strict";

  const LOCAL_PREFS_KEY = "estas_muy_lejos_device_v2";
  const SESSION_PIN_KEY = "estas_muy_lejos_pin_session_v1";
  const STATE_PATH = "vault/state.json";
  const POLL_INTERVAL_MS = 15000;

  const DEFAULT_SHARED_STATE = {
    title: "Estás muy lejos",
    whisper: "Contando cada día",
    startDate: "2026-12-11", // Hoy = Día 1
    profiles: [],
    deletedProfiles: [],
    driveWebhookUrl: "",
    reactions: [],
    messages: [],
    photos: [],
    deletedIds: []
  };

  const app = {
    unlocked: false,
    pin: "",
    keyPair: null,
    repoCfg: null, // { owner, repo, branch, token }
    stateSha: null,
    shared: JSON.parse(JSON.stringify(DEFAULT_SHARED_STATE)),
    device: {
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
    pendingActionAfterIdentity: null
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

  async function githubGetFile(path, branchOverride) {
    const br = branchOverride || app.repoCfg.branch;
    const url = `https://api.github.com/repos/${app.repoCfg.owner}/${app.repoCfg.repo}/contents/${path}?ref=${encodeURIComponent(br)}&_t=${Date.now()}`;
    const res = await fetch(url, { headers: ghHeaders() });
    if (res.status === 404) return null;
    if (!res.ok) {
      throw new Error(`Error al sincronizar (${res.status})`);
    }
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

  async function githubPutFile(path, contentString, message, sha, branchOverride) {
    const br = branchOverride || app.repoCfg.branch;
    const url = `https://api.github.com/repos/${app.repoCfg.owner}/${app.repoCfg.repo}/contents/${path}`;
    const body = {
      message,
      content: utf8ToB64(contentString),
      branch: br
    };
    if (sha) body.sha = sha;

    const res = await fetch(url, {
      method: "PUT",
      headers: {
        ...ghHeaders(),
        "Content-Type": "application/json"
      },
      body: JSON.stringify(body)
    });
    if (!res.ok) {
      const errTxt = await res.text().catch(() => "");
      const err = new Error(`Error guardando en GitHub (${res.status}): ${errTxt}`);
      err.status = res.status;
      throw err;
    }
    return await res.json();
  }

  async function githubDeleteFile(path, sha, message) {
    if (!sha) return;
    const url = `https://api.github.com/repos/${app.repoCfg.owner}/${app.repoCfg.repo}/contents/${path}`;
    await fetch(url, {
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
    }).catch(() => {});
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

    function mergeById(arrA, arrB) {
      const map = new Map();
      for (const item of [...(arrA || []), ...(arrB || [])]) {
        if (!item || !item.id || deletedSet.has(item.id)) continue;
        const prev = map.get(item.id);
        if (!prev) {
          map.set(item.id, item);
        } else {
          // Conservar el mayor número de corazones y estado de respaldo en Drive
          map.set(item.id, {
            ...prev,
            ...item,
            hearts: Math.max(prev.hearts || 0, item.hearts || 0),
            driveBackedUp: Boolean(prev.driveBackedUp || item.driveBackedUp)
          });
        }
      }
      return Array.from(map.values()).sort(
        (a, b) => new Date(b.createdAt).getTime() - new Date(a.createdAt).getTime()
      );
    }

    return {
      title: remoteSt.title || localSt.title || DEFAULT_SHARED_STATE.title,
      whisper: remoteSt.whisper ?? localSt.whisper ?? DEFAULT_SHARED_STATE.whisper,
      startDate: remoteSt.startDate || localSt.startDate || DEFAULT_SHARED_STATE.startDate,
      profiles: Array.from(profMap.values()),
      deletedProfiles: Array.from(deletedProfSet).slice(-100),
      driveWebhookUrl: remoteSt.driveWebhookUrl ?? localSt.driveWebhookUrl ?? "",
      reactions: mergeById(localSt.reactions, remoteSt.reactions).slice(0, 60),
      messages: mergeById(localSt.messages, remoteSt.messages),
      photos: mergeById(localSt.photos, remoteSt.photos),
      deletedIds: Array.from(deletedSet).slice(-250)
    };
  }

  async function fetchRemoteState(announceNewReaction = true) {
    if (!app.unlocked || app.isSyncing) return;
    app.isSyncing = true;
    setSyncIndicator(true, "Sincronizando...");
    try {
      const file = await githubGetFile(STATE_PATH);
      if (!file) {
        // Primera vez: crear estado inicial cifrado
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
  }

  function requireAuthor(callback) {
    if (app.device.authorName && app.device.authorName.trim().length > 0) {
      callback(app.device.authorName.trim());
      return;
    }
    openIdentityModal(callback);
  }

  // --- COPIA DE SEGURIDAD EN GOOGLE DRIVE ---
  function buildDriveAppsScriptCode() {
    const secretPin = app.pin || "291126";
    return [
      'const FOLDER_NAME = "Estás muy lejos - Foticos";',
      `const SECRET_PIN = "${secretPin}";`,
      "",
      "// 1. Pulsa ▶ Ejecutar una vez en esta función para autorizar tu Google Drive",
      "function autorizarPermisosDrive() {",
      "  const it = DriveApp.getFoldersByName(FOLDER_NAME);",
      "  const folder = it.hasNext() ? it.next() : DriveApp.createFolder(FOLDER_NAME);",
      '  Logger.log("Carpeta lista: " + folder.getUrl());',
      "}",
      "",
      "function doPost(e) {",
      "  try {",
      "    const body = JSON.parse(e.postData.contents);",
      "    if (String(body.secret) !== SECRET_PIN) {",
      '      return jsonResponse({ ok: false, error: "Clave no autorizada" });',
      "    }",
      "    const it = DriveApp.getFoldersByName(FOLDER_NAME);",
      "    const folder = it.hasNext() ? it.next() : DriveApp.createFolder(FOLDER_NAME);",
      "    if (body.testOnly) return jsonResponse({ ok: true, folderName: FOLDER_NAME });",
      "    if (body.photoId) {",
      "      const ex = folder.searchFiles(\"title contains '\" + body.photoId + \"'\");",
      "      if (ex.hasNext()) return jsonResponse({ ok: true, alreadyExisted: true });",
      "    }",
      '    const rawB64 = String(body.dataUrl || "").replace(/^data:image\\/\\w+;base64,/, "");',
      "    const bytes = Utilities.base64Decode(rawB64);",
      "    const datePart = String(body.createdAt || new Date().toISOString()).slice(0, 10);",
      '    const cleanAuthor = String(body.author || "Foto").replace(/[^\\w\\sáéíóúñÁÉÍÓÚÑ-]/g, "").trim() || "Foto";',
      '    const fileName = datePart + "_" + cleanAuthor + "_" + (body.photoId || Date.now()) + ".jpg";',
      '    const blob = Utilities.newBlob(bytes, "image/jpeg", fileName);',
      "    const file = folder.createFile(blob);",
      '    if (body.caption) file.setDescription(body.caption + " — subida por " + (body.author || ""));',
      "    return jsonResponse({ ok: true, fileId: file.getId() });",
      "  } catch (err) {",
      "    return jsonResponse({ ok: false, error: String(err) });",
      "  }",
      "}",
      "",
      "function jsonResponse(obj) {",
      "  return ContentService.createTextOutput(JSON.stringify(obj))",
      "    .setMimeType(ContentService.MimeType.JSON);",
      "}"
    ].join("\n");
  }

  async function backupSinglePhotoToDrive(meta, dataUrl, webhookOverride) {
    const url = String(webhookOverride || app.shared.driveWebhookUrl || "").trim();
    if (!url || !dataUrl) return false;
    try {
      const res = await fetch(url, {
        method: "POST",
        headers: { "Content-Type": "text/plain;charset=utf-8" },
        body: JSON.stringify({
          secret: app.pin,
          photoId: meta.id,
          dataUrl,
          caption: meta.caption || "",
          author: meta.author || "",
          createdAt: meta.createdAt
        })
      });
      if (!res.ok) return false;
      const out = await res.json().catch(() => ({ ok: true }));
      return Boolean(out && out.ok !== false);
    } catch (_e) {
      return false;
    }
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

  function renderMessagesSection() {
    const list = app.shared.messages || [];
    document.getElementById("messagesCountBadge").textContent =
      `${list.length} ${list.length === 1 ? "mensaje" : "mensajes"}`;

    const container = document.getElementById("messagesList");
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
            <button type="button" class="delete-link" data-del-msg="${escapeHtml(m.id)}" title="Borrar mensaje">
              Eliminar
            </button>
          </div>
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
    if (list.length === 0) {
      grid.innerHTML = `<div class="empty-whisper" style="grid-column:1/-1;">Nuestro álbum está listo para guardar nuestras primeras fotos juntos o de nuestro día a día 📸</div>`;
      return;
    }

    grid.innerHTML = list
      .map(
        (p) => `
        <div class="polaroid-card">
          <div class="polaroid-frame" data-open-photo="${escapeHtml(p.id)}">
            <img id="pimg_${escapeHtml(p.id)}" alt="${escapeHtml(p.caption || "Foto")}" loading="lazy" />
          </div>
          ${p.caption ? `<div class="polaroid-caption">“${escapeHtml(p.caption)}”</div>` : ""}
          <div class="polaroid-meta">
            <span>${escapeHtml(p.author)} • ${escapeHtml(formatRelativeOrDate(p.createdAt))}</span>
            ${p.driveBackedUp ? `<span title="Copia guardada en Google Drive">☁️</span>` : ""}
          </div>
          <div style="display:flex;justify-content:flex-end;align-items:center;">
            <button type="button" class="delete-link" data-del-photo="${escapeHtml(p.id)}">Eliminar</button>
          </div>
        </div>`
      )
      .join("");

    // Cargar imágenes cifradas de forma asíncrona
    for (const p of list) {
      const imgEl = document.getElementById(`pimg_${p.id}`);
      if (imgEl) loadAndDecryptPhotoElement(p, imgEl);
    }
  }

  function renderApp() {
    renderHeroAndIdentity();
    renderReactionsSection();
    renderMessagesSection();
    renderPhotosSection();
  }

  // --- COMPRESIÓN SUAVE DE FOTOS EN NAVEGADOR ---
  function compressImageFile(file) {
    return new Promise((resolve, reject) => {
      const url = URL.createObjectURL(file);
      const img = new Image();
      img.onload = () => {
        URL.revokeObjectURL(url);
        const MAX_DIM = 1080;
        let w = img.width;
        let h = img.height;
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
        ctx.drawImage(img, 0, 0, w, h);

        let dataUrl = canvas.toDataURL("image/jpeg", 0.80);
        if (dataUrl.length > 420000) {
          dataUrl = canvas.toDataURL("image/jpeg", 0.68);
        }
        resolve(dataUrl);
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

      if (app.pollTimer) clearInterval(app.pollTimer);
      app.pollTimer = setInterval(() => {
        if (!document.hidden) fetchRemoteState(true);
      }, POLL_INTERVAL_MS);
    } catch (_err) {
      errEl.textContent = "Clave incorrecta • Intenta de nuevo 🌷";
    } finally {
      btn.disabled = false;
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

    // Bloquear manualmente
    document.getElementById("btnLockNow").addEventListener("click", () => {
      app.unlocked = false;
      app.keyPair = null;
      app.repoCfg = null;
      app.device.rememberedPin = "";
      saveDevicePrefs();
      try { sessionStorage.removeItem(SESSION_PIN_KEY); } catch (_e) {}
      if (app.pollTimer) clearInterval(app.pollTimer);
      document.getElementById("pinInput").value = "";
      document.getElementById("appShell").classList.add("hidden");
      document.getElementById("lockScreen").classList.remove("hidden");
    });

    // Sincronizar ahora + al volver a abrir el celular
    document.getElementById("btnSyncNow").addEventListener("click", () => fetchRemoteState(true));
    document.addEventListener("visibilitychange", () => {
      if (!document.hidden && app.unlocked) fetchRemoteState(true);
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
          return st;
        }, `Cariño ${emoji}`);

        if (ok) {
          document.getElementById("reactionNoteInput").value = "";
          showToast(`Cariño ${emoji} enviado`);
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
          return st;
        }, "Nuevo mensaje");

        if (ok) {
          textarea.value = "";
          launchEmojiBurst("💌");
          showToast("Mensaje guardado 💌");
        }
        btn.disabled = false;
      });
    });

    // Eliminar mensajes
    document.getElementById("messagesList").addEventListener("click", async (e) => {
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

    // Subir foto
    document.getElementById("photoFileInput").addEventListener("change", async (e) => {
      const file = e.target.files?.[0];
      if (!file) return;
      try {
        const dataUrl = await compressImageFile(file);
        app.pendingPhotoDataUrl = dataUrl;
        document.getElementById("photoPreviewImg").src = dataUrl;
        document.getElementById("photoPreviewStage").classList.remove("hidden");
      } catch (err) {
        showToast(err.message || "Error leyendo la foto");
      }
      e.target.value = "";
    });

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

          const rawPhotoForDrive = app.pendingPhotoDataUrl;
          const meta = {
            id: photoId,
            filePath,
            caption,
            author,
            hearts: 0,
            driveBackedUp: false,
            createdAt: new Date().toISOString()
          };

          // Si Google Drive está conectado, enviar copia automática en paralelo
          if (app.shared.driveWebhookUrl) {
            const backed = await backupSinglePhotoToDrive(meta, rawPhotoForDrive);
            if (backed) meta.driveBackedUp = true;
          }

          const ok = await mutateSharedState((st) => {
            st.photos = [meta, ...(st.photos || [])];
            return st;
          }, "Registrar foto en álbum");

          if (ok) {
            app.pendingPhotoDataUrl = null;
            document.getElementById("photoCaptionInput").value = "";
            document.getElementById("photoPreviewStage").classList.add("hidden");
            launchEmojiBurst("📸");
            showToast(
              meta.driveBackedUp
                ? "Foto publicada y respaldada en Google Drive ☁️"
                : "Foto publicada en nuestro álbum 📸"
            );
          }
        } catch (_err) {
          showToast("No se pudo subir la foto. Intenta nuevamente.");
        } finally {
          btn.disabled = false;
        }
      });
    });

    // Interacciones en galería de fotos (ampliar, corazón, eliminar)
    document.getElementById("polaroidGrid").addEventListener("click", async (e) => {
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
        if (meta && meta.filePath) {
          const remotePhoto = await githubGetFile(meta.filePath).catch(() => null);
          if (remotePhoto?.sha) {
            await githubDeleteFile(meta.filePath, remotePhoto.sha, "Eliminar foto cifrada");
          }
        }
        await mutateSharedState((st) => {
          st.photos = (st.photos || []).filter((p) => p.id !== id);
          st.deletedIds = [...(st.deletedIds || []), id];
          return st;
        }, "Quitar foto del álbum");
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

    function refreshDriveBadge(urlVal) {
      const badge = document.getElementById("driveStatusBadge");
      if (!badge) return;
      const hasUrl = Boolean(String(urlVal || "").trim());
      badge.textContent = hasUrl ? "☁️ Conectado" : "Sin conectar";
    }

    // Ajustes y Google Drive
    document.getElementById("btnOpenSettings").addEventListener("click", () => {
      document.getElementById("settingTitleInput").value = app.shared.title || "Estás muy lejos";
      document.getElementById("settingWhisperInput").value = app.shared.whisper || "";
      document.getElementById("settingStartDateInput").value = app.shared.startDate || "2026-12-11";
      document.getElementById("chkShowPetals").checked = app.device.showPetals;
      document.getElementById("driveWebhookInput").value = app.shared.driveWebhookUrl || "";
      refreshDriveBadge(app.shared.driveWebhookUrl);
      document.getElementById("newGithubTokenInput").value = "";
      document.getElementById("settingsModal").classList.remove("hidden");
    });

    document.getElementById("btnCopyDriveScript").addEventListener("click", async () => {
      const code = buildDriveAppsScriptCode();
      try {
        await navigator.clipboard.writeText(code);
        showToast("Código copiado ✓ Pégalo en script.google.com");
      } catch (_e) {
        prompt("Copia este código para Google Apps Script:", code);
      }
    });

    document.getElementById("btnSyncDriveNow").addEventListener("click", async () => {
      const url = document.getElementById("driveWebhookInput").value.trim();
      if (!url) {
        showToast("Pega primero el enlace /exec de tu Google Apps Script.");
        return;
      }
      const btn = document.getElementById("btnSyncDriveNow");
      btn.disabled = true;
      btn.textContent = "⏳ Conectando con Drive...";
      try {
        // Probar conexión
        const testRes = await fetch(url, {
          method: "POST",
          headers: { "Content-Type": "text/plain;charset=utf-8" },
          body: JSON.stringify({ secret: app.pin, testOnly: true })
        });
        const testJson = await testRes.json();
        if (!testJson || testJson.ok === false) {
          throw new Error(testJson?.error || "Respuesta inválida");
        }

        // Respaldar todas las fotos actuales que falten
        let backedCount = 0;
        const backedIds = new Set();
        for (const p of app.shared.photos || []) {
          let dataUrl = await getCachedPhoto(p.id);
          if (!dataUrl && p.filePath) {
            const remote = await githubGetFile(p.filePath).catch(() => null);
            if (remote) {
              const dec = await window.CryptoVault.decryptJson(JSON.parse(remote.text), app.keyPair);
              dataUrl = dec?.dataUrl || null;
              if (dataUrl) await setCachedPhoto(p.id, dataUrl);
            }
          }
          if (dataUrl) {
            const ok = await backupSinglePhotoToDrive(p, dataUrl, url);
            if (ok) {
              backedCount++;
              backedIds.add(p.id);
            }
          }
        }

        await mutateSharedState((st) => {
          st.driveWebhookUrl = url;
          for (const p of st.photos || []) {
            if (backedIds.has(p.id)) p.driveBackedUp = true;
          }
          return st;
        }, "Conectar y respaldar fotos en Google Drive");

        refreshDriveBadge(url);
        showToast(`Google Drive conectado ✓ (${backedCount} foto(s) respaldadas)`);
      } catch (_err) {
        showToast("No se pudo conectar con Drive. Verifica que el acceso sea 'Cualquier persona'.");
      } finally {
        btn.disabled = false;
        btn.textContent = "☁️ Respaldar fotos actuales";
      }
    });

    document.getElementById("settingsForm").addEventListener("submit", async (e) => {
      e.preventDefault();
      const newTitle = document.getElementById("settingTitleInput").value.trim() || "Estás muy lejos";
      const newWhisper = document.getElementById("settingWhisperInput").value.trim();
      const newStart = document.getElementById("settingStartDateInput").value || "2026-12-11";
      const petals = document.getElementById("chkShowPetals").checked;
      const newDriveUrl = document.getElementById("driveWebhookInput").value.trim();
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
        st.driveWebhookUrl = newDriveUrl;
        return st;
      }, "Actualizar detalles");

      refreshDriveBadge(newDriveUrl);
      document.getElementById("settingsModal").classList.add("hidden");
      showToast("Ajustes guardados 🌹");
    });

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
