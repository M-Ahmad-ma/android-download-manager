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
