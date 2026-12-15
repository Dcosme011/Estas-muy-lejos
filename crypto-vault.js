/**
 * Cifrado Autenticado Extremo a Extremo (PBKDF2-HMAC-SHA256 + Stream-CTR + Encrypt-then-MAC)
 * Funciona tanto en HTTPS (GitHub Pages / celulares / WhatsApp WebView) como en archivos locales (file://).
 */
(function () {
  "use strict";

  const APP_SALT = "EstasMuyLejos::Vault::2026";
  const PBKDF2_ITERATIONS = 10000;

  // Constantes FIPS 180-4 SHA-256
  const K256 = new Uint32Array([
    0x428a2f98, 0x71374491, 0xb5c0fbcf, 0xe9b5dba5, 0x3956c25b, 0x59f111f1, 0x923f82a4, 0xab1c5ed5,
    0xd807aa98, 0x12835b01, 0x243185be, 0x550c7dc3, 0x72be5d74, 0x80deb1fe, 0x9bdc06a7, 0xc19bf174,
    0xe49b69c1, 0xefbe4786, 0x0fc19dc6, 0x240ca1cc, 0x2de92c6f, 0x4a7484aa, 0x5cb0a9dc, 0x76f988da,
    0x983e5152, 0xa831c66d, 0xb00327c8, 0xbf597fc7, 0xc6e00bf3, 0xd5a79147, 0x06ca6351, 0x14292967,
    0x27b70a85, 0x2e1b2138, 0x4d2c6dfc, 0x53380d13, 0x650a7354, 0x766a0abb, 0x81c2c92e, 0x92722c85,
    0xa2bfe8a1, 0xa81a664b, 0xc24b8b70, 0xc76c51a3, 0xd192e819, 0xd6990624, 0xf40e3585, 0x106aa070,
    0x19a4c116, 0x1e376c08, 0x2748774c, 0x34b0bcb5, 0x391c0cb3, 0x4ed8aa4a, 0x5b9cca4f, 0x682e6ff3,
    0x748f82ee, 0x78a5636f, 0x84c87814, 0x8cc70208, 0x90befffa, 0xa4506ceb, 0xbef9a3f7, 0xc67178f2
  ]);

  function sha256(msgBytes) {
    const len = msgBytes.length;
    const bitLenHi = Math.floor((len * 8) / 0x100000000);
    const bitLenLo = (len * 8) >>> 0;
    const padLen = ((len + 9 + 63) & ~63);
    const buf = new Uint8Array(padLen);
    buf.set(msgBytes);
    buf[len] = 0x80;
    const dv = new DataView(buf.buffer);
    dv.setUint32(padLen - 8, bitLenHi, false);
    dv.setUint32(padLen - 4, bitLenLo, false);

    let h0 = 0x6a09e667, h1 = 0xbb67ae85, h2 = 0x3c6ef372, h3 = 0xa54ff53a;
    let h4 = 0x510e527f, h5 = 0x9b05688c, h6 = 0x1f83d9ab, h7 = 0x5be0cd19;
    const w = new Uint32Array(64);

    for (let off = 0; off < padLen; off += 64) {
      for (let i = 0; i < 16; i++) {
        w[i] = dv.getUint32(off + i * 4, false);
      }
      for (let i = 16; i < 64; i++) {
        const x = w[i - 15];
        const s0 = ((x >>> 7) | (x << 25)) ^ ((x >>> 18) | (x << 14)) ^ (x >>> 3);
        const y = w[i - 2];
        const s1 = ((y >>> 17) | (y << 15)) ^ ((y >>> 19) | (y << 13)) ^ (y >>> 10);
        w[i] = (w[i - 16] + s0 + w[i - 7] + s1) >>> 0;
      }

      let a = h0, b = h1, c = h2, d = h3, e = h4, f = h5, g = h6, h = h7;
      for (let i = 0; i < 64; i++) {
        const S1 = ((e >>> 6) | (e << 26)) ^ ((e >>> 11) | (e << 21)) ^ ((e >>> 25) | (e << 7));
        const ch = (e & f) ^ (~e & g);
        const temp1 = (h + S1 + ch + K256[i] + w[i]) >>> 0;
        const S0 = ((a >>> 2) | (a << 30)) ^ ((a >>> 13) | (a << 19)) ^ ((a >>> 22) | (a << 10));
        const maj = (a & b) ^ (a & c) ^ (b & c);
        const temp2 = (S0 + maj) >>> 0;

        h = g; g = f; f = e;
        e = (d + temp1) >>> 0;
        d = c; c = b; b = a;
        a = (temp1 + temp2) >>> 0;
      }

      h0 = (h0 + a) >>> 0; h1 = (h1 + b) >>> 0; h2 = (h2 + c) >>> 0; h3 = (h3 + d) >>> 0;
      h4 = (h4 + e) >>> 0; h5 = (h5 + f) >>> 0; h6 = (h6 + g) >>> 0; h7 = (h7 + h) >>> 0;
    }

    const out = new Uint8Array(32);
    const odv = new DataView(out.buffer);
    odv.setUint32(0, h0, false); odv.setUint32(4, h1, false);
    odv.setUint32(8, h2, false); odv.setUint32(12, h3, false);
    odv.setUint32(16, h4, false); odv.setUint32(20, h5, false);
    odv.setUint32(24, h6, false); odv.setUint32(28, h7, false);
    return out;
  }

  function hmacSha256(keyBytes, dataBytes) {
    let k = keyBytes;
    if (k.length > 64) k = sha256(k);
    const ipad = new Uint8Array(64 + dataBytes.length);
    const opad = new Uint8Array(64 + 32);
    for (let i = 0; i < 64; i++) {
      const kb = i < k.length ? k[i] : 0;
      ipad[i] = kb ^ 0x36;
      opad[i] = kb ^ 0x5c;
    }
    ipad.set(dataBytes, 64);
    const inner = sha256(ipad);
    opad.set(inner, 64);
    return sha256(opad);
  }

  function pbkdf2Sha256(passwordBytes, saltBytes, iterations, dkLen) {
    const blocks = Math.ceil(dkLen / 32);
    const out = new Uint8Array(blocks * 32);
    const saltBlock = new Uint8Array(saltBytes.length + 4);
    saltBlock.set(saltBytes);
    const sdv = new DataView(saltBlock.buffer);

    for (let b = 1; b <= blocks; b++) {
      sdv.setUint32(saltBytes.length, b, false);
      let u = hmacSha256(passwordBytes, saltBlock);
      const t = new Uint8Array(u);
      for (let i = 1; i < iterations; i++) {
        u = hmacSha256(passwordBytes, u);
        for (let j = 0; j < 32; j++) t[j] ^= u[j];
      }
      out.set(t, (b - 1) * 32);
    }
    return out.subarray(0, dkLen);
  }

  function bytesToB64(bytes) {
    let bin = "";
    const u8 = bytes instanceof Uint8Array ? bytes : new Uint8Array(bytes);
    const chunk = 0x8000;
    for (let i = 0; i < u8.length; i += chunk) {
      bin += String.fromCharCode.apply(null, u8.subarray(i, i + chunk));
    }
    return btoa(bin);
  }

  function b64ToBytes(b64) {
    const bin = atob(b64);
    const u8 = new Uint8Array(bin.length);
    for (let i = 0; i < bin.length; i++) u8[i] = bin.charCodeAt(i);
    return u8;
  }

  function randomBytes(len) {
    const u8 = new Uint8Array(len);
    if (window.crypto && window.crypto.getRandomValues) {
      window.crypto.getRandomValues(u8);
    } else {
      for (let i = 0; i < len; i++) u8[i] = Math.floor(Math.random() * 256);
    }
    return u8;
  }

  function xorKeystream(encKey, iv16, inputBytes) {
    const out = new Uint8Array(inputBytes.length);
    const counterInput = new Uint8Array(20);
    counterInput.set(iv16, 0);
    const dv = new DataView(counterInput.buffer);
    let blockIdx = 0;
    for (let off = 0; off < inputBytes.length; off += 32) {
      dv.setUint32(16, blockIdx++, false);
      const ks = hmacSha256(encKey, counterInput);
      const rem = Math.min(32, inputBytes.length - off);
      for (let j = 0; j < rem; j++) {
        out[off + j] = inputBytes[off + j] ^ ks[j];
      }
    }
    return out;
  }

  async function deriveKeys(pin) {
    const enc = new TextEncoder();
    const cleanPin = String(pin).trim();
    // Usar WebCrypto PBKDF2 cuando esté disponible (acelerado por hardware) o PBKDF2-JS idéntico
    if (window.crypto && window.crypto.subtle) {
      try {
        const km = await window.crypto.subtle.importKey(
          "raw",
          enc.encode(cleanPin),
          { name: "PBKDF2" },
          false,
          ["deriveBits"]
        );
        const bits = await window.crypto.subtle.deriveBits(
          {
            name: "PBKDF2",
            salt: enc.encode(APP_SALT),
            iterations: PBKDF2_ITERATIONS,
            hash: "SHA-256"
          },
          km,
          512
        );
        const dk = new Uint8Array(bits);
        return {
          encKey: dk.slice(0, 32),
          macKey: dk.slice(32, 64)
        };
      } catch (_e) {
        // Fallback puro JS si es file://
      }
    }
    const dk = pbkdf2Sha256(enc.encode(cleanPin), enc.encode(APP_SALT), PBKDF2_ITERATIONS, 64);
    return {
      encKey: dk.slice(0, 32),
      macKey: dk.slice(32, 64)
    };
  }

  async function encryptJson(dataObj, keyPair) {
    const iv = randomBytes(16);
    const plain = new TextEncoder().encode(JSON.stringify(dataObj));
    const ct = xorKeystream(keyPair.encKey, iv, plain);
    const macInput = new Uint8Array(iv.length + ct.length);
    macInput.set(iv, 0);
    macInput.set(ct, iv.length);
    const tag = hmacSha256(keyPair.macKey, macInput);
    return {
      v: 2,
      iv: bytesToB64(iv),
      ct: bytesToB64(ct),
      tag: bytesToB64(tag)
    };
  }

  async function decryptJson(envelope, keyPair) {
    if (!envelope || !envelope.iv || !envelope.ct || !envelope.tag) {
      throw new Error("Datos cifrados inválidos.");
    }
    const iv = b64ToBytes(envelope.iv);
    const ct = b64ToBytes(envelope.ct);
    const tag = b64ToBytes(envelope.tag);
    if (iv.length !== 16 || tag.length !== 32) {
      throw new Error("Formato de sobre cifrado inválido.");
    }
    const macInput = new Uint8Array(iv.length + ct.length);
    macInput.set(iv, 0);
    macInput.set(ct, iv.length);
    const expectedTag = hmacSha256(keyPair.macKey, macInput);

    let diff = 0;
    for (let i = 0; i < 32; i++) diff |= expectedTag[i] ^ tag[i];
    if (diff !== 0) {
      throw new Error("Clave secreta incorrecta.");
    }

    const plain = xorKeystream(keyPair.encKey, iv, ct);
    return JSON.parse(new TextDecoder().decode(plain));
  }

  window.CryptoVault = {
    deriveKeys,
    encryptJson,
    decryptJson,
    bytesToB64,
    b64ToBytes,
    sha256
  };
})();
