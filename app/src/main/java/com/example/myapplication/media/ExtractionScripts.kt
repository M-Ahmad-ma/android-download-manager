package com.example.myapplication.media

internal const val PAGE_DIAGNOSTICS_JS = """
(function() {
  try {
    const body = document.body;
    const text = body ? (body.innerText || '') : '';
    return JSON.stringify({
      url: location.href,
      title: document.title || '',
      readyState: document.readyState,
      bodyChildren: body ? body.children.length : -1,
      bodyTextLength: text.length,
      bodyText: text.replace(/\s+/g, ' ').trim().slice(0, 160),
      inputsFormsButtons: document.querySelectorAll('input, form, button').length,
      htmlLength: document.documentElement ? document.documentElement.outerHTML.length : 0
    });
  } catch (e) {
    return JSON.stringify({ error: String(e) });
  }
})()
"""

internal const val IMAGE_EXTRACTION_JS = """
(function() {
  const host = location.hostname.toLowerCase();
  const isInstagram = host === 'instagram.com' || host.endsWith('.instagram.com');
  if (isInstagram && /^\/(reel|reels|tv)\//.test(location.pathname)) {
    return JSON.stringify([]);
  }
  const out = [];
  const seen = {};
  const imageExts = ['.jpg', '.jpeg', '.png', '.webp', '.gif', '.heic', '.bmp', '.avif'];
  const badExact = ['.svg', '.js', '.css', '.json', '.html', '.htm', '.xml', '.woff', '.woff2', '.ttf', '.ico', '.pdf',
    '.mp4', '.m4v', '.webm', '.mov', '.mkv', '.m3u8', '.mpd'];
  const queryHints = ['format=jpg', 'format=jpeg', 'format=png', 'format=webp', 'format=gif', 'format=avif',
    'fm=jpg', 'fm=jpeg', 'fm=png', 'fm=webp', 'name=orig', 'name=large'];

  const decodeUrl = (u) => {
    if (!u || typeof u !== 'string') return '';
    u = u.trim().replace(/&amp;/g, '&');
    u = u.split('\\/').join('/').replace(/\\u0026/gi, '&');
    if (u.startsWith('//')) u = 'https:' + u;
    return u;
  };
  const looksLikeImageUrl = (u) => {
    const clean = u.split('#')[0].split('?')[0].toLowerCase();
    if (imageExts.some((ext) => clean.endsWith(ext))) return true;
    const query = (u.split('?')[1] || '').toLowerCase();
    return queryHints.some((hint) => query.indexOf(hint) !== -1);
  };
  const isBadUrl = (u) => {
    const lower = u.toLowerCase();
    const clean = lower.split('#')[0].split('?')[0];
    if (badExact.some((ext) => clean.endsWith(ext))) return true;
    if (lower.indexOf('rsrc.php') !== -1 || lower.indexOf('favicon') !== -1 ||
        lower.indexOf('/sprite') !== -1 || lower.indexOf('emoji') !== -1 ||
        lower.indexOf('profile_pic') !== -1 || lower.indexOf('profilepic') !== -1 ||
        lower.indexOf('avatar') !== -1) {
      return true;
    }
    return false;
  };
  const addImage = (u) => {
    u = decodeUrl(String(u || ''));
    if (!u || u.startsWith('data:') || u.startsWith('blob:')) return;
    if (!/^https?:\/\//i.test(u)) return;
    if (isBadUrl(u)) return;
    const key = u.split('#')[0].split('?')[0];
    if (seen[key]) return;
    seen[key] = true;
    out.push(u);
  };
  const pickFromSrcset = (srcset) => {
    if (!srcset) return null;
    let best = null;
    let bestScore = -1;
    srcset.split(',').forEach((part) => {
      const bits = part.trim().split(/\s+/);
      const u = bits[0];
      if (!u) return;
      const descriptor = bits[1] || '';
      let score = 1;
      if (descriptor.endsWith('w')) score = parseInt(descriptor, 10) || 1;
      else if (descriptor.endsWith('x')) score = (parseFloat(descriptor) || 1) * 1000;
      if (score > bestScore) { bestScore = score; best = u; }
    });
    return best;
  };
  const isProfileThumbnail = (img) => {
    const marker = ((img.getAttribute('alt') || '') + ' ' + (img.getAttribute('aria-label') || '')).toLowerCase();
    if (marker.indexOf('profile picture') !== -1 ||
        marker.indexOf('profile photo') !== -1 ||
        marker.indexOf('profile image') !== -1 ||
        marker.indexOf('profilbild') !== -1) {
      return true;
    }
    const link = img.closest('a[href]');
    if (!link) return false;
    try {
      const path = new URL(link.getAttribute('href'), location.href).pathname.toLowerCase();
      if (/^\/(p|reel|reels|tv|explore|stories)\//.test(path)) return false;
      return path.split('/').filter(Boolean).length === 1;
    } catch (e) {
      return false;
    }
  };
  const selectRoot = () => {
    let candidates = Array.from(document.querySelectorAll('article'));
    if (!candidates.length) candidates = Array.from(document.querySelectorAll('main'));
    if (!candidates.length) return document;
    let bestRoot = candidates[0];
    let bestArea = -1;
    candidates.forEach((root) => {
      let area = 0;
      root.querySelectorAll('img').forEach((img) => {
        const w = img.naturalWidth || img.clientWidth || 0;
        const h = img.naturalHeight || img.clientHeight || 0;
        area = Math.max(area, w * h);
      });
      if (area > bestArea) { bestArea = area; bestRoot = root; }
    });
    if (!isInstagram && bestArea < 40000) return document;
    return bestRoot;
  };
  const root = selectRoot();
  const minW = isInstagram ? 360 : 120;
  const minH = isInstagram ? 200 : 120;

  root.querySelectorAll('img').forEach((img) => {
    if (img.closest('header, nav, footer')) return;
    if (isInstagram && (img.closest('aside') || isProfileThumbnail(img))) return;
    const w = img.naturalWidth || img.width || 0;
    const h = img.naturalHeight || img.height || 0;
    if (w > 0 && h > 0 && (w < minW || h < minH)) return;
    const srcset = img.getAttribute('srcset') || img.getAttribute('data-srcset');
    const best = pickFromSrcset(srcset);
    if (best) {
      addImage(best);
    } else {
      addImage(img.currentSrc || img.src || img.getAttribute('data-src') ||
        img.getAttribute('data-original') || img.getAttribute('data-lazy-src'));
    }
  });
  root.querySelectorAll('source[srcset], source[data-srcset]').forEach((source) => {
    const best = pickFromSrcset(source.getAttribute('srcset') || source.getAttribute('data-srcset'));
    if (best) addImage(best);
  });
  root.querySelectorAll('video[poster]').forEach((video) => {
    if (!isInstagram && video.poster) addImage(video.poster);
  });

  // Inline/background-image URLs (limited to avoid heavy scans on huge pages).
  let bgChecked = 0;
  root.querySelectorAll('[style*="background"], figure, [role="img"]').forEach((el) => {
    if (bgChecked >= 500) return;
    bgChecked++;
    try {
      const bg = getComputedStyle(el).backgroundImage;
      if (!bg || bg === 'none') return;
      const re = /url\(["']?(.*?)["']?\)/g;
      let m;
      while ((m = re.exec(bg)) !== null) {
        const u = m[1];
        if (u && !u.startsWith('data:')) addImage(u);
      }
    } catch (e) {}
  });

  const hasVideo = root.querySelectorAll('video').length > 0;
  if (!isInstagram && !hasVideo) {
    document.querySelectorAll('meta[property="og:image"], meta[name="twitter:image"], meta[itemprop="image"], link[rel="image_src"]').forEach((m) => {
      const content = m.content || m.href;
      if (content) addImage(content);
    });
  }

  root.querySelectorAll('a[href]').forEach((a) => {
    if (a.closest('header, nav, footer')) return;
    try {
      const u = new URL(a.getAttribute('href'), location.href).href;
      if (looksLikeImageUrl(u)) addImage(u);
    } catch (e) {}
  });

  // JSON-LD structured data.
  document.querySelectorAll('script[type="application/ld+json"]').forEach((script) => {
    try {
      const data = JSON.parse(script.textContent || 'null');
      const walk = (node) => {
        if (!node) return;
        if (typeof node === 'string') {
          if (looksLikeImageUrl(node)) addImage(node);
          return;
        }
        if (Array.isArray(node)) {
          node.forEach(walk);
          return;
        }
        if (typeof node === 'object') {
          Object.keys(node).forEach((key) => {
            const val = node[key];
            if (typeof val === 'string') {
              if (looksLikeImageUrl(val) || (typeof key === 'string' && key.toLowerCase().indexOf('image') !== -1)) {
                addImage(val);
              }
            } else {
              walk(val);
            }
          });
        }
      };
      walk(data);
    } catch (e) {}
  });

  // Embedded JSON/script state (X, TikTok, Facebook, Pinterest, Reddit, generic apps).
  const scanScriptText = (text) => {
    if (!text || text.length > 800000) return;
    const decoded = text.split('\\/').join('/').replace(/\\u0026/gi, '&').replace(/&amp;/g, '&');
    const re = /https?:\/\/[^"'\s<>\\)]+?\.(?:jpe?g|png|webp|gif|avif)(?:\?[^"'\s<>\\)]*)?|https?:\/\/[^"'\s<>\\)]+?[?&](?:format|fm)=(?:jpe?g|png|webp|gif|avif)[^"'\s<>\\)]*/gi;
    let m;
    let count = 0;
    while ((m = re.exec(decoded)) !== null && count < 80) {
      count++;
      const candidate = m[0];
      if (looksLikeImageUrl(candidate)) addImage(candidate);
    }
  };
  document.querySelectorAll('script').forEach((script) => {
    const text = script.textContent || '';
    if (!text) return;
    const type = (script.getAttribute('type') || '').toLowerCase();
    if (type === 'application/ld+json') return;
    if (/(image|photo|thumbnail|display_url|image_url|contentUrl|og:image|picture)/i.test(text)) {
      scanScriptText(text);
    }
  });

  return JSON.stringify(out);
})()
"""

internal const val FACEBOOK_TARGET_EXTRACTION_JS = """
(function() {
  try {
    const out = { images: [], videos: [] };
    const seenImages = {};
    const seenVideos = {};
    const decode = (u) => String(u || '').trim()
      .replace(/&amp;/g, '&')
      .split('\\/').join('/')
      .replace(/\\u0026/gi, '&')
      .replace(/\\u003d/gi, '=');
    const isFbCdn = (u) => /fbcdn\.net|fbsbx\.com|cdninstagram\.com/i.test(u);
    const addImage = (raw) => {
      let u = decode(raw);
      if (!u || !/^https?:\/\//i.test(u)) return;
      if (/rsrc\.php|emoji|sprite|profile_pic|profilepic/i.test(u)) return;
      if (!isFbCdn(u)) return;
      const key = u.split('#')[0].split('?')[0];
      if (seenImages[key]) return;
      seenImages[key] = true;
      out.images.push(u);
    };
    const addVideo = (raw) => {
      let u = decode(raw);
      if (!u || !/^https?:\/\//i.test(u)) return;
      if (/\.(?:jpg|jpeg|png|webp|gif|svg)(?:$|\?)/i.test(u)) return;
      if (out.videos.indexOf(u) !== -1) return;
      const key = u.split('#')[0].split('?')[0];
      if (seenVideos[key]) return;
      seenVideos[key] = true;
      out.videos.push(u);
    };

    document.querySelectorAll('meta[property="og:image"],meta[property="og:image:secure_url"],meta[name="twitter:image"]').forEach((m) => {
      if (m.content) addImage(m.content);
    });
    document.querySelectorAll('meta[property="og:video"],meta[property="og:video:secure_url"],meta[property="og:video:url"]').forEach((m) => {
      if (m.content) addVideo(m.content);
    });

    const root = document.querySelector('div[role="article"]')
      || document.querySelector('article')
      || document.querySelector('div[role="main"]')
      || document.querySelector('main')
      || document.body;
    if (root) {
      const imageCandidates = [];
      root.querySelectorAll('img').forEach((img) => {
        const w = img.naturalWidth || img.width || 0;
        const h = img.naturalHeight || img.height || 0;
        if (w < 200 || h < 200) return;
        const marker = ((img.getAttribute('alt') || '') + ' ' + (img.getAttribute('aria-label') || '')).toLowerCase();
        if (marker.indexOf('profile') !== -1 || marker.indexOf('avatar') !== -1) return;
        const u = img.currentSrc || img.src || img.getAttribute('data-src') || '';
        if (!u || !isFbCdn(u)) return;
        imageCandidates.push({ u: u, area: w * h });
      });
      imageCandidates.sort((a, b) => b.area - a.area);
      for (const c of imageCandidates) {
        if (out.images.length >= 4) break;
        addImage(c.u);
      }
      root.querySelectorAll('video').forEach((v) => {
        addVideo(v.currentSrc || v.src || '');
        v.querySelectorAll('source[src], source[data-src]').forEach((s) => {
          addVideo(s.src || s.getAttribute('data-src') || '');
        });
      });
    }

    if (out.videos.length < 4) {
      const keyRe = /"(?:playable_url_quality_hd|browser_native_hd_url|hd_src|playable_url|browser_native_sd_url|sd_src|video_url|videoUrl|playback_url)"\s*:\s*"((?:\\.|[^"\\])+)"/g;
      const scripts = document.querySelectorAll('script');
      let count = 0;
      for (const script of scripts) {
        if (out.videos.length >= 4 || count >= 16) break;
        const text = script.textContent || '';
        if (!text || text.length > 1500000) continue;
        if (!/(playable_url|browser_native|video_url|hd_src|sd_src)/.test(text)) continue;
        const decoded = decode(text);
        keyRe.lastIndex = 0;
        let m;
        while ((m = keyRe.exec(decoded)) !== null && count < 16) {
          count++;
          addVideo(m[1]);
          if (out.videos.length >= 4) break;
        }
      }
    }

    return JSON.stringify({
      images: out.videos.length > 0 ? [] : out.images,
      videos: out.videos
    });
  } catch (e) {
    return JSON.stringify({ images: [], videos: [], error: String(e) });
  }
})()
"""

internal const val VIDEO_EXTRACTION_JS = """
(function() {
  const host = location.hostname.toLowerCase();
  const isInstagram = host === 'instagram.com' || host.endsWith('.instagram.com');
  const out = [];
  const seen = {};
  const videoExts = ['.mp4', '.m4v', '.webm', '.mov', '.mkv'];
  const streamExts = ['.m3u8', '.mpd'];
  const imageExts = ['.jpg', '.jpeg', '.png', '.webp', '.gif', '.heic', '.bmp', '.avif', '.svg'];
  const badExact = ['.js', '.css', '.json', '.html', '.htm', '.xml', '.woff', '.woff2', '.ttf', '.ico', '.pdf'];

  const decodeUrl = (u) => {
    if (!u || typeof u !== 'string') return '';
    u = u.trim().replace(/&amp;/g, '&');
    u = u.split('\\/').join('/').replace(/\\u0026/gi, '&');
    if (u.startsWith('//')) u = 'https:' + u;
    return u;
  };
  const isDirectVideoUrl = (u) => {
    const clean = u.split('#')[0].split('?')[0].toLowerCase();
    return videoExts.some((ext) => clean.endsWith(ext));
  };
  const isStreamUrl = (u) => {
    const clean = u.split('#')[0].split('?')[0].toLowerCase();
    return streamExts.some((ext) => clean.endsWith(ext));
  };
  const addVideo = (raw, trusted) => {
    const u = decodeUrl(String(raw || ''));
    if (!u || u.startsWith('data:') || u.startsWith('blob:')) return;
    if (!/^https?:\/\//i.test(u)) return;
    const clean = u.split('#')[0].split('?')[0].toLowerCase();
    const query = (u.split('?')[1] || '').toLowerCase();
    if (badExact.some((ext) => clean.endsWith(ext))) return;
    if (imageExts.some((ext) => clean.endsWith(ext))) return;
    if (clean.indexOf('favicon') !== -1 || clean.indexOf('/sprite') !== -1 || clean.indexOf('emoji') !== -1) return;

    const direct = isDirectVideoUrl(u) || query.indexOf('mime=video') !== -1 || query.indexOf('format=mp4') !== -1;
    const stream = isStreamUrl(u);
    if (!direct && !stream && !trusted) return;
    const key = u.split('#')[0].split('?')[0];
    if (seen[key]) return;
    seen[key] = true;
    out.push(u);
  };

  const selectRoot = () => {
    let candidates = Array.from(document.querySelectorAll('article'));
    if (!candidates.length) candidates = Array.from(document.querySelectorAll('main'));
    if (!candidates.length) return document;
    let bestRoot = candidates[0];
    let bestArea = -1;
    candidates.forEach((root) => {
      let area = 0;
      root.querySelectorAll('video').forEach((v) => {
        const r = v.getBoundingClientRect();
        const w = r.width || v.clientWidth || 0;
        const h = r.height || v.clientHeight || 0;
        area = Math.max(area, w * h);
      });
      if (area > bestArea) { bestArea = area; bestRoot = root; }
    });
    if (!isInstagram && bestArea <= 0) return document;
    return bestRoot;
  };
  const root = selectRoot();

  root.querySelectorAll('video').forEach((v) => {
    addVideo(v.currentSrc, true);
    addVideo(v.src, true);
    addVideo(v.getAttribute('src'), true);
    addVideo(v.getAttribute('data-src'), true);
    v.querySelectorAll('source[src], source[data-src]').forEach((source) => {
      addVideo(source.src || source.getAttribute('src') || source.getAttribute('data-src'), true);
    });
  });

  document.querySelectorAll('meta').forEach((m) => {
    const key = (m.getAttribute('property') || m.getAttribute('name') || '').toLowerCase();
    if (key === 'og:video' || key === 'og:video:secure_url' || key === 'og:video:url' ||
        key === 'twitter:player:stream') {
      if (m.content) addVideo(m.content, true);
    }
  });

  root.querySelectorAll('a[href]').forEach((a) => {
    try {
      const u = new URL(a.getAttribute('href'), location.href).href;
      if (isDirectVideoUrl(u) || isStreamUrl(u)) addVideo(u, false);
    } catch (e) {}
  });

  const scanText = (text) => {
    if (!text || text.length > 800000) return;
    const decoded = text.split('\\/').join('/').replace(/\\u0026/gi, '&').replace(/&amp;/g, '&');
    const urlRe = /https?:\/\/[^"'\s<>]+?\.(?:mp4|m4v|webm|mov|mkv|m3u8|mpd)(?:\?[^"'\s<>]*)?/gi;
    let m;
    let count = 0;
    while ((m = urlRe.exec(decoded)) !== null && count < 60) {
      count++;
      addVideo(m[0], false);
    }
    const keyRe = /"(?:playAddr|play_addr|downloadAddr|download_addr|video_url|videoUrl|playbackUrl|playable_url|playable_url_quality_hd|browser_native_hd_url|browser_native_sd_url|hd_src|sd_src|masterUrl|master_url|contentUrl)"\s*:\s*"([^"]+)"/g;
    let k;
    let kCount = 0;
    while ((k = keyRe.exec(decoded)) !== null && kCount < 40) {
      kCount++;
      addVideo(k[1], true);
    }
  };
  document.querySelectorAll('script').forEach((script) => {
    const text = script.textContent || '';
    if (!text) return;
    const type = (script.getAttribute('type') || '').toLowerCase();
    if (type === 'application/ld+json') {
      scanText(text);
      return;
    }
    if (/(video|playAddr|downloadAddr|playable_url|mp4|m3u8|mpd|stream)/i.test(text)) {
      scanText(text);
    }
  });

  return JSON.stringify({
    hasVideo: document.querySelectorAll('video').length > 0,
    videos: out
  });
})()
"""

internal const val POST_OVERLAY_JS = """
(function() {
  try {
    if (window.__grabbitOverlayInstalled) {
      if (typeof window.__grabbitScanOverlay === 'function') window.__grabbitScanOverlay();
      return 'already';
    }
    window.__grabbitOverlayInstalled = true;
    const state = { scheduled: false, positioned: false };
    const entries = [];
    let layer = null;
    const attachedTargets = new WeakMap();
    const postOverlayContainers = new WeakMap();
    const postSelectors = [
      'article',
      '[role="article"]',
      'div[data-testid="tweet"]',
      'div[data-testid="cellInnerDiv"]',
      'div[data-pagelet^="FeedUnit"]',
      'div[data-e2e="recommend-list-item-container"]',
      'div[data-e2e="user-post-item"]',
      'shreddit-post',
      'div[data-testid="post-container"]',
      'div[data-testid="pin"]',
      'div[data-testid="pinWrapper"]',
      'div[data-testid="masonry-item"]',
      'ytd-rich-item-renderer',
      'ytd-video-renderer',
      'ytd-grid-video-renderer',
      'ytd-compact-video-renderer',
      'ytd-playlist-video-renderer',
      'ytd-reel-item-renderer',
      'ytd-rich-grid-media',
      'yt-lockup-view-model',
      'ytm-shorts-lockup-view-model',
      'ytm-video-with-context-renderer',
      'ytm-rich-item-renderer',
      'ytm-compact-video-renderer'
    ];
    const postSelector = postSelectors.join(',');
    const skipMarkers = /(avatar|profile[ _-]?(pic|photo|image)|logo|favicon|emoji|sprite|badge|icon)/i;
    const isYouTube = /(^|\.)youtube\.com$/i.test(location.hostname) || location.hostname.toLowerCase() === 'youtu.be';
    const isXHost = /(^|\.)(x|twitter)\.com$/i.test(location.hostname);
    const isRedditHost = /(^|\.)(reddit|redd)\.(com|it)$/i.test(location.hostname);
    const shadowHostSelector = 'ytd-thumbnail, yt-image, ytd-rich-item-renderer, ytd-video-renderer, ytd-compact-video-renderer, ytd-grid-video-renderer, ytd-playlist-video-renderer, ytd-reel-item-renderer, ytd-rich-grid-media, yt-lockup-view-model, ytm-shorts-lockup-view-model, ytm-video-with-context-renderer, ytm-rich-item-renderer, ytm-compact-video-renderer';

    const decode = (u) => {
      if (!u || typeof u !== 'string') return '';
      let s = u.trim().replace(/&amp;/g, '&').split('\\/').join('/').replace(/\\u0026/gi, '&');
      if (s.startsWith('//')) s = 'https:' + s;
      return s;
    };
    const isHttp = (u) => /^https?:\/\//i.test(u);
    const endsWithAny = (value, exts) => exts.some((ext) => value.endsWith(ext));

    const deepQueryAll = (root, selector) => {
      const out = [];
      const visited = new Set();
      const visit = (node, depth) => {
        if (!node || depth > 6 || visited.has(node) || !node.querySelectorAll) return;
        visited.add(node);
        try { node.querySelectorAll(selector).forEach((el) => out.push(el)); } catch (e) {}
        try {
          node.querySelectorAll(shadowHostSelector).forEach((host) => {
            if (host.shadowRoot && !visited.has(host.shadowRoot)) visit(host.shadowRoot, depth + 1);
          });
        } catch (e) {}
      };
      if (root && root.shadowRoot && !visited.has(root.shadowRoot)) visit(root.shadowRoot, 1);
      visit(root, 0);
      return out;
    };

    const parentAcrossShadow = (el) => {
      if (!el) return null;
      if (el.parentElement) return el.parentElement;
      try {
        const root = el.getRootNode && el.getRootNode();
        if (root && root.host) return root.host;
      } catch (e) {}
      return null;
    };

    const closestAnywhere = (el, selector) => {
      let current = el;
      while (current) {
        try {
          if (current.nodeType === 1 && current.matches && current.matches(selector)) return current;
        } catch (e) {}
        current = parentAcrossShadow(current);
      }
      return null;
    };

    const ensureLayer = () => {
      if (layer && layer.isConnected) return layer;
      const existing = document.getElementById('grabbit-overlay-layer');
      if (existing) existing.remove();
      layer = document.createElement('div');
      layer.id = 'grabbit-overlay-layer';
      layer.style.cssText = 'position:fixed!important;inset:0!important;width:100vw!important;height:100vh!important;pointer-events:none!important;z-index:2147483647!important;overflow:visible!important;';
      (document.documentElement || document.body).appendChild(layer);
      return layer;
    };

    const isVisibleElement = (el) => {
      if (!el || !el.isConnected) return false;
      const rect = el.getBoundingClientRect();
      if (rect.width < 40 || rect.height < 40) return false;
      try {
        const style = window.getComputedStyle(el);
        if (style.display === 'none' || style.visibility === 'hidden' || parseFloat(style.opacity || '1') === 0) return false;
      } catch (e) {}
      return true;
    };

    const isBadImage = (u, img) => {
      const lower = (u || '').toLowerCase();
      const clean = lower.split('#')[0].split('?')[0];
      if (endsWithAny(clean, ['.svg', '.js', '.css', '.json', '.html'])) return true;
      if (lower.indexOf('rsrc.php') !== -1 || lower.indexOf('favicon') !== -1 ||
          lower.indexOf('emoji') !== -1 || lower.indexOf('/sprite') !== -1 ||
          lower.indexOf('profile_pic') !== -1 || lower.indexOf('profilepic') !== -1 ||
          lower.indexOf('2885-19') !== -1) return true;
      if (img) {
        const marker = ((img.getAttribute('alt') || '') + ' ' + (img.getAttribute('aria-label') || '') + ' ' +
          (typeof img.className === 'string' ? img.className : '')).toLowerCase();
        if (skipMarkers.test(marker)) return true;
        const w = img.naturalWidth || img.width || 0;
        const h = img.naturalHeight || img.height || 0;
        if (w > 0 && h > 0 && (w < 100 || h < 100)) return true;
      }
      return false;
    };

    const pickSrc = (img) => {
      const srcset = img.getAttribute('srcset') || img.getAttribute('data-srcset');
      if (srcset) {
        let best = '';
        let bestScore = -1;
        srcset.split(',').forEach((part) => {
          const bits = part.trim().split(/\s+/);
          const u = bits[0];
          if (!u) return;
          const descriptor = bits[1] || '';
          let score = 1;
          if (descriptor.endsWith('w')) score = parseInt(descriptor, 10) || 1;
          else if (descriptor.endsWith('x')) score = (parseFloat(descriptor) || 1) * 1000;
          if (score > bestScore) { bestScore = score; best = u; }
        });
        if (best) return best;
      }
      return img.currentSrc || img.src || img.getAttribute('data-src') ||
        img.getAttribute('data-original') || img.getAttribute('data-lazy-src') ||
        img.getAttribute('data-url') || '';
    };

    const findPostUrl = (container) => {
      if (isYouTube && /^\/(watch|shorts|live)\b/i.test(location.pathname)) {
        return location.href;
      }
      if (isXHost && /\/status(?:es)?\/\d+/i.test(location.pathname)) {
        return location.href;
      }
      if (isRedditHost && /\/comments\/[A-Za-z0-9]+/i.test(location.pathname)) {
        return location.href;
      }
      const patterns = [
        /\/(?:share\/)?(?:p|reel|reels|tv)\/[A-Za-z0-9_-]+/i,
        /\/status(?:es)?\/\d+/i,
        /\/video\/\d+/i,
        /\/pin\/\d+/i,
        /\/comments\/[A-Za-z0-9_-]+/i,
        /\/watch\?v=[A-Za-z0-9_-]+/i,
        /\/shorts\/[A-Za-z0-9_-]+/i,
        /\/(?:posts|permalink|photos|media|post)\/[^/?#]+/i,
        /\/share\/(?:p|r|v)\/[A-Za-z0-9_-]+/i
      ];
      if (!container) return '';
      const anchors = [];
      try {
        if (container.nodeType === 1 && container.matches && container.matches('a[href]')) anchors.push(container);
        if (container.nodeType === 1 && container.getAttribute) {
          const attrs = ['permalink', 'data-permalink', 'content-href', 'data-url'];
          for (const attr of attrs) {
            const raw = container.getAttribute(attr);
            if (raw) {
              try {
                const abs = new URL(raw, location.href).href;
                const p = new URL(abs).pathname + new URL(abs).search;
                if (patterns.some((re) => re.test(p))) return abs;
              } catch (e) {}
            }
          }
        }
      } catch (e) {}
      const ancestorAnchor = closestAnywhere(container, 'a[href]');
      if (ancestorAnchor && anchors.indexOf(ancestorAnchor) === -1) anchors.push(ancestorAnchor);
      deepQueryAll(container, 'a[href]').forEach((a) => {
        if (anchors.indexOf(a) === -1) anchors.push(a);
      });
      for (const a of anchors) {
        try {
          const raw = a.getAttribute('href') || '';
          if (!raw || raw.startsWith('#') || raw.startsWith('javascript:')) continue;
          const abs = new URL(raw, location.href);
          if (!/^https?:/i.test(abs.protocol)) continue;
          const pathAndQuery = abs.pathname + abs.search;
          if (patterns.some((re) => re.test(pathAndQuery))) return abs.href;
        } catch (e) {}
      }
      return '';
    };

    const collectMedia = (container) => {
      const images = [];
      const videos = [];
      const seen = {};
      const add = (list, raw) => {
        let u = decode(raw);
        if (!u || !isHttp(u)) return;
        if (u.startsWith('data:') || u.startsWith('blob:')) return;
        const key = u.split('#')[0].split('?')[0].toLowerCase();
        if (seen[key]) return;
        if (list === images && isBadImage(u, null)) return;
        seen[key] = true;
        if (list.length < 16) list.push(u);
      };
      const root = container || document;
      deepQueryAll(root, 'img').forEach((img) => {
        if (!isVisibleElement(img)) return;
        const rect = img.getBoundingClientRect();
        if (rect.width < 80 || rect.height < 80) return;
        if (closestAnywhere(img, 'header, nav, footer, aside, [role="banner"], [role="navigation"]')) return;
        const src = pickSrc(img);
        if (isBadImage(decode(src), img)) return;
        add(images, src);
      });
      deepQueryAll(root, 'video').forEach((video) => {
        if (!isVisibleElement(video)) return;
        const direct = video.currentSrc || video.src || video.getAttribute('src') || '';
        if (direct && !direct.startsWith('blob:')) add(videos, direct);
        video.querySelectorAll('source[src], source[data-src]').forEach((source) => {
          const u = source.src || source.getAttribute('src') || source.getAttribute('data-src') || '';
          if (u && !u.startsWith('blob:')) add(videos, u);
        });
        if (videos.length === 0 && images.length === 0) {
          const poster = video.getAttribute('poster') || '';
          if (poster) add(images, poster);
        }
      });
      deepQueryAll(root, 'a[href]').forEach((a) => {
        try {
          const u = new URL(a.getAttribute('href'), location.href).href;
          const clean = u.split('#')[0].split('?')[0].toLowerCase();
          if (endsWithAny(clean, ['.jpg', '.jpeg', '.png', '.webp', '.gif', '.avif', '.bmp', '.mp4', '.m4v', '.webm', '.mov'])) {
            if (a.getBoundingClientRect().width < 40 || a.getBoundingClientRect().height < 40) return;
            if (endsWithAny(clean, ['.mp4', '.m4v', '.webm', '.mov'])) add(videos, u);
            else add(images, u);
          }
        } catch (e) {}
      });
      root.querySelectorAll('[style*="background-image"]').forEach((el) => {
        if (!isVisibleElement(el)) return;
        const rect = el.getBoundingClientRect();
        if (rect.width < 100 || rect.height < 100) return;
        try {
          const bg = window.getComputedStyle(el).backgroundImage;
          const re = /url\(["']?(.*?)["']?\)/g;
          let m;
          let count = 0;
          while ((m = re.exec(bg)) !== null && count < 4) {
            count++;
            const u = m[1];
            if (u && !u.startsWith('data:')) add(images, u);
          }
        } catch (e) {}
      });
      return { images: images, videos: videos };
    };

    const openPostPanel = (container) => {
      const media = collectMedia(container);
      const postUrl = findPostUrl(container);
      if (!postUrl && media.images.length === 0 && media.videos.length === 0) return;
      try {
        if (window.GrabbitBridge && typeof window.GrabbitBridge.onPostMedia === 'function') {
          window.GrabbitBridge.onPostMedia(JSON.stringify({
            postUrl: postUrl,
            pageUrl: location.href,
            images: media.images,
            videos: media.videos
          }));
        }
      } catch (e) {}
    };

    const createButton = (target, container) => {
      const btn = document.createElement('button');
      btn.type = 'button';
      btn.setAttribute('data-grabbit-btn', '1');
      btn.setAttribute('aria-label', 'Save media from this post');
      btn.title = 'Save media from this post';
      btn.style.cssText = 'position:fixed!important;display:flex!important;top:0!important;left:0!important;width:38px!important;height:38px!important;border-radius:999px!important;border:0!important;background:rgba(102,84,232,0.96)!important;color:#fff!important;align-items:center!important;justify-content:center!important;box-shadow:0 4px 14px rgba(0,0,0,0.35)!important;cursor:pointer!important;pointer-events:auto!important;padding:0!important;margin:0!important;line-height:1!important;z-index:2147483647!important;';
      btn.innerHTML = '<svg xmlns="http://www.w3.org/2000/svg" width="20" height="20" viewBox="0 0 24 24" fill="none" stroke="white" stroke-width="2.4" stroke-linecap="round" stroke-linejoin="round"><path d="M12 3v12"/><path d="M7 11l5 5 5-5"/><path d="M5 21h14"/></svg>';
      btn.addEventListener('click', (event) => {
        event.preventDefault();
        event.stopPropagation();
        event.stopImmediatePropagation();
        openPostPanel(container);
      }, true);
      ensureLayer().appendChild(btn);
      const entry = { target: target, button: btn, dead: false };
      entries.push(entry);
      attachedTargets.set(target, btn);
      return entry;
    };

    const findPrimaryMedia = (container) => {
      if (!container) return container;
      let best = container;
      let bestArea = 0;
      const nodes = deepQueryAll(container, 'img, video');
      nodes.forEach((el) => {
        if (!isVisibleElement(el)) return;
        const r = el.getBoundingClientRect();
        const area = r.width * r.height;
        if (r.width >= 100 && r.height >= 100 && area > bestArea) {
          bestArea = area;
          best = el;
        }
      });
      if (best !== container) return best;
      const thumbNodes = deepQueryAll(container, 'a#thumbnail, a[href*="/watch"], ytd-thumbnail, yt-image, a[href*="/shorts/"]');
      thumbNodes.forEach((el) => {
        if (!isVisibleElement(el)) return;
        const r = el.getBoundingClientRect();
        const area = r.width * r.height;
        if (r.width >= 100 && r.height >= 80 && area > bestArea) {
          bestArea = area;
          best = el;
        }
      });
      return best;
    };

    const findVisualContainer = (mediaEl) => {
      let node = parentAcrossShadow(mediaEl);
      if (!node || node === document.body || node === document.documentElement) return null;
      let chosen = node;
      for (let depth = 0; depth < 4 && node && node !== document.body && node !== document.documentElement; depth++) {
        const tag = node.tagName;
        if (tag === 'PICTURE') {
          node = parentAcrossShadow(node);
          continue;
        }
        const rect = node.getBoundingClientRect();
        const mr = mediaEl.getBoundingClientRect();
        const nestedMedia = deepQueryAll(node, 'img, video').length;
        if (rect.width >= 80 && rect.height >= 80 &&
            rect.width >= mr.width * 0.75 && rect.height >= mr.height * 0.75) {
          if (nestedMedia > 8) break;
          chosen = node;
          if (rect.width <= mr.width * 1.7 && rect.height <= mr.height * 2.4) break;
        }
        node = parentAcrossShadow(node);
      }
      return chosen;
    };

    const hideOverlayFor = (target) => {
      const existing = attachedTargets.get(target);
      if (existing) {
        existing.remove();
        attachedTargets.delete(target);
      }
    };

    const scan = () => {
      state.scheduled = false;
      try {
        ensureLayer();
        const found = new Set();
        deepQueryAll(document, postSelector).forEach((el) => found.add(el));
        const topLevel = Array.from(found).filter((el) => {
          if (!isVisibleElement(el)) return false;
          const rect = el.getBoundingClientRect();
          if (rect.width < 130 || rect.height < 100) return false;
          for (const other of found) {
            if (other !== el && other.contains(el)) return false;
          }
          return true;
        });

        topLevel.forEach((container) => {
          const target = findPrimaryMedia(container);
          if (!target || target === document.body || target === document.documentElement) return;
          const existingEntry = postOverlayContainers.get(container);
          if (existingEntry && existingEntry.button && existingEntry.button.isConnected) {
            if (existingEntry.target !== target && !attachedTargets.has(target)) {
              const tr = target.getBoundingClientRect();
              if (tr.width >= 80 && tr.height >= 80) {
                attachedTargets.delete(existingEntry.target);
                existingEntry.target = target;
                attachedTargets.set(target, existingEntry.button);
              }
            }
            return;
          }
          if (attachedTargets.has(target)) return;
          const entry = createButton(target, container);
          postOverlayContainers.set(container, entry);
        });

        const mediaNodes = deepQueryAll(document, 'img, video');
        let added = 0;
        mediaNodes.forEach((mediaEl) => {
          if (added >= 100) return;
          if (!isVisibleElement(mediaEl)) return;
          if (closestAnywhere(mediaEl, 'header, nav, footer, aside, [role="banner"], [role="navigation"]')) return;
          const rect = mediaEl.getBoundingClientRect();
          if (rect.width < 70 || rect.height < 70) return;
          if (mediaEl.tagName === 'IMG') {
            const src = decode(pickSrc(mediaEl));
            if (!src || isBadImage(src, mediaEl)) return;
            const marker = ((mediaEl.getAttribute('alt') || '') + ' ' + (mediaEl.getAttribute('aria-label') || '') + ' ' +
              (typeof mediaEl.className === 'string' ? mediaEl.className : '')).toLowerCase();
            if (skipMarkers.test(marker)) return;
          }
          if (attachedTargets.has(mediaEl)) return;
          // Skip media already covered by a post-level overlay.
          let parent = parentAcrossShadow(mediaEl);
          let covered = false;
          while (parent && parent !== document.body && parent !== document.documentElement) {
            if (postOverlayContainers.has(parent)) { covered = true; break; }
            parent = parentAcrossShadow(parent);
          }
          if (covered) return;
          const container = findVisualContainer(mediaEl);
          if (!container || container === document.body || container === document.documentElement) return;
          const cr = container.getBoundingClientRect();
          if (cr.width < 70 || cr.height < 70) return;
          createButton(mediaEl, container);
          added++;
        });
      } catch (e) {}
    };

    const updatePositions = () => {
      state.positioned = false;
      const vw = window.innerWidth || document.documentElement.clientWidth || 0;
      const vh = window.innerHeight || document.documentElement.clientHeight || 0;
      for (let i = entries.length - 1; i >= 0; i--) {
        const entry = entries[i];
        const target = entry.target;
        if (!target || !target.isConnected) {
          entry.button.remove();
          entries.splice(i, 1);
          continue;
        }
        const r = target.getBoundingClientRect();
        if (r.width < 40 || r.height < 40 ||
            r.bottom <= 44 || r.top >= vh - 44 ||
            r.right <= 44 || r.left >= vw - 44) {
          entry.button.style.setProperty('display', 'none', 'important');
          continue;
        }
        const top = Math.max(6, Math.min(vh - 44, r.top + 8));
        const left = Math.max(6, Math.min(vw - 44, r.right - 46));
        entry.button.style.setProperty('display', 'flex', 'important');
        entry.button.style.setProperty('top', top + 'px', 'important');
        entry.button.style.setProperty('left', left + 'px', 'important');
      }
    };

    const schedulePositions = () => {
      if (state.positioned) return;
      state.positioned = true;
      requestAnimationFrame(updatePositions);
    };

    const scheduleScan = () => {
      if (state.scheduled) return;
      state.scheduled = true;
      setTimeout(scan, 220);
      schedulePositions();
    };

    window.__grabbitScanOverlay = scheduleScan;
    try {
      const observer = new MutationObserver(scheduleScan);
      const observeBody = () => {
        if (document.body) observer.observe(document.body, { childList: true, subtree: true });
        else setTimeout(observeBody, 500);
      };
      observeBody();
    } catch (e) {}
    window.addEventListener('scroll', scheduleScan, { passive: true, capture: true });
    window.addEventListener('resize', scheduleScan);
    setInterval(() => { scheduleScan(); schedulePositions(); }, 1400);
    scheduleScan();
    schedulePositions();
    return 'installed';
  } catch (e) {
    return 'error';
  }
})()
"""
