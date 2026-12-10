// "Will Vulkan help my PC?" — shared by the main page and the wiki. No network: everything runs in the browser.
//
// Vulkan in luka cuts the work the CPU and the graphics driver do for every frame. It does not make the graphics
// card itself faster. So it helps most when the card is fast enough that the CPU is the limit (most of 1.8.9 PvP),
// and little when the card itself is slow. The renderer needs a Vulkan 1.2 driver with descriptor indexing.

const TIERS = {
  great: { label: 'Big FPS gain', tone: 'great',
    text: 'Your graphics card is fast enough that your CPU is what holds the FPS back, which is exactly what the Vulkan renderer fixes. Expect a clear jump, usually biggest in crowded fights.',
    pick: 'Vulkan' },
  good: { label: 'Good FPS gain', tone: 'good',
    text: 'Vulkan should give you noticeably more FPS, most in fights with many players. At high render distance or with shaders your card becomes the limit and the gain gets smaller.',
    pick: 'Vulkan' },
  weak: { label: 'Small gain', tone: 'weak',
    text: 'Vulkan works on your graphics, but the graphics chip itself is usually the limit, and Vulkan cannot make it draw faster. Expect a small gain or about the same FPS. Lower render distance and resolution help you more.',
    pick: 'Try both: Vulkan first, Normal if it is not smoother' },
  none: { label: 'No Vulkan on Windows', tone: 'none',
    text: 'This graphics chip has no Vulkan driver on Windows, so luka uses the Normal renderer by itself. Normal is still fast, and luka\'s other optimisations work on it.',
    pick: 'Normal' },
  nodriver: { label: 'No graphics driver found', tone: 'none',
    text: 'Your browser is drawing without a real graphics driver. Install the driver for your graphics card first: then check again, and luka will be much faster too.',
    pick: 'Install the driver first' },
  mac: { label: 'macOS is not supported', tone: 'none',
    text: 'luka runs on Windows and Linux.', pick: '' },
  unknown: { label: 'Not sure about this one', tone: 'unknown',
    text: 'We do not know this graphics card yet. If it is from 2016 or newer and has a current driver, Vulkan most likely works: try it in the launcher. If the game does not start on Vulkan, luka switches back to Normal by itself.',
    pick: 'Try Vulkan' },
};

// first match wins; `t` = tier, `n` = extra note
const RULES = [
  [/swiftshader|llvmpipe|softpipe|basic render|microsoft basic|software (?:adapter|renderer)/, 'nodriver'],
  [/\bapple\b|\bm[1-5]\s*(?:pro|max|ultra)?\b(?!\s*\d)/, 'mac'],

  // NVIDIA
  [/\brtx\b|\bquadro\s*rtx\b|\brtx\s*a\d{3,4}\b/, 'great'],
  [/\bgtx\s*16[56]0\s*(?:super|ti)\b|\bgtx\s*1660\b/, 'great'],
  [/\bgtx\s*1650\b/, 'good'],
  [/\bgtx\s*10[6-8]0\b|\btitan\s*(?:x|xp|v)\b/, 'great'],
  [/\bgtx\s*1050\b/, 'good'],
  [/\bgtx\s*9[7-8]0\b/, 'great'],
  [/\bgtx\s*9[0-6]0m?\b/, 'good'],
  [/\bgtx\s*(?:6[5-9]0|7[5-9]0|titan)\b/, 'good', 'Use the newest driver NVIDIA still offers for it (the 470 series for GTX 600 and 700 cards).'],
  [/\bmx\s*\d{3}\b|\bgt\s*(?:1030|7[1-4]0)\b|\bgeforce\s*9[2-4]0mx?\b|\bgtx?\s*(?:8[1-6]0)m\b/, 'weak'],
  [/\b(?:gtx|gts|gt)\s*[2-5]\d\d\b|\bgeforce\s*[89]\d{3}\b|\bgeforce\s*[67]\d{3}\b|\bgt\s*6[1-4]0\b/, 'none'],

  // AMD
  [/\brx\s*(?:[5-9]\d{3})\b/, 'great'],
  [/\brx\s*(?:4[7-8]0|5[7-9]0|vega\s*(?:56|64))\b|\bradeon\s*vii\b/, 'great'],
  [/\brx\s*(?:4[0-6]0|5[0-6]0|6[34]0)\b/, 'good'],
  [/\br9\s*(?:2[7-9]0|3[7-9]0|fury|nano)x?\b/, 'good', 'Use the newest driver AMD still offers for it.'],
  [/\b(?:r7\s*(?:2[4-6]0|3[4-7]0)x?|hd\s*7[7-9]\d\d)\b/, 'weak', 'This is an older card: use the newest driver AMD still offers for it.'],
  [/\b(?:[6-9][0-9]0m|8[0-9]0s|8060s)\b/, 'good'],            // Radeon 680M, 780M, 890M, 8060S
  [/\bradeon\s*(?:\(tm\)\s*)?(?:vega\s*\d+|r[2-7]\b|graphics\b|610m)/, 'weak'],
  [/\bvega\s*\d+\b/, 'weak'],
  [/\bhd\s*(?:[2-6]\d{3}|7[0-6]\d\d)\b|\bradeon\s*x\d{3,4}\b/, 'none'],

  // Intel
  [/\barc\s*(?:a|b)\s*\d{3}\b/, 'great'],
  [/\barc\b/, 'good'],
  [/\biris\s*(?:\(r\)\s*)?xe\b/, 'good'],
  [/\b(?:hd|iris(?:\s*pro)?)\s*(?:graphics\s*)?(?:2000|2500|3000|4000|4200|4400|4600|5000|5100|5200|p[34]\d{3})\b|\bgma\b|\bhd\s*graphics\s*family\b/, 'none',
    'On Linux this chip does get Vulkan from the open-source driver, but the gain there is small too.'],
  [/\buhd\b|\bhd\s*(?:graphics\s*)?(?:5\d\d|6\d\d)\b|\biris\s*(?:plus|pro)?\s*(?:graphics\s*)?(?:5[4-8]\d|6[45]\d)?\b/, 'weak'],
  [/\bintel\b.*\bhd\s*graphics\b/, 'unknown', 'Older Intel chips (before the 6th generation, around 2015) have no Vulkan on Windows.'],
];

// a few CPUs that are clearly the limit: Vulkan helps them most (when the graphics card is decent)
const SLOW_CPU = /\b(?:celeron|pentium|atom|athlon|a[4-9]-\d{4}|a1[02]-\d{4}|fx-\d{4}|i[357]-[2-4]\d{3}|core\s*2|phenom|e[12]-\d{4})\b/;

function clean(text) {
  return String(text || '')
    .toLowerCase()
    .replace(/angle\s*\(|direct3d.*$|\bd3d1[12]\b.*$|vs_\d_\d.*$|opengl.*$|\(0x[0-9a-f]+\)|\((?:tm|r)\)|™|®/g, ' ')
    .replace(/nvidia|geforce|amd|ati|radeon(?=\s*(?:rx|r[579]\b))|corporation|series|laptop gpu|graphics card/g, (m) => (m === 'geforce' || m === 'amd' ? m : ' '))
    .replace(/[,;]/g, ' ')
    .replace(/\s+/g, ' ')
    .trim();
}

export function checkPc({ gpu = '', cpu = '', os = 'windows' } = {}) {
  const g = clean(gpu);
  if (!g) return null;
  let tier = 'unknown', note = '';
  for (const [re, t, n] of RULES) {
    if (re.test(g)) { tier = t; note = n || ''; break; }
  }
  if (tier === 'none' && os === 'linux' && /intel/.test(g + ' ' + String(gpu).toLowerCase())) {
    tier = 'weak';
    note = 'On Linux the open-source Intel driver gives this chip Vulkan, but the chip itself is the limit.';
  }
  const result = { tier, ...TIERS[tier], note, cpuNote: '', gpuName: gpuName(gpu) };
  const c = String(cpu || '').toLowerCase();
  if (c && SLOW_CPU.test(c) && (tier === 'great' || tier === 'good')) {
    result.cpuNote = 'Your processor is on the slower side, so it is the limit in most fights. That is where Vulkan helps the most.';
  }
  return result;
}

// "ANGLE (NVIDIA, NVIDIA GeForce RTX 3070 (0x00002484) Direct3D11 vs_5_0 ps_5_0, D3D11)" -> "NVIDIA GeForce RTX 3070"
export function gpuName(raw) {
  let s = String(raw || '').trim();
  const angle = /^ANGLE \((.*)\)$/i.exec(s);
  if (angle) {
    const parts = angle[1].split(',').map((p) => p.trim());
    s = parts.length >= 2 ? parts[1] : parts[0];
  }
  return s.replace(/\(0x[0-9a-f]+\)/ig, '').replace(/\s*Direct3D.*$/i, '').replace(/\s*(?:vs|ps)_\d_\d.*$/i, '').replace(/\s+/g, ' ').trim();
}

// the graphics card the browser draws with (WebGL); laptops often report the built-in chip
export function detectGpu() {
  try {
    const canvas = document.createElement('canvas');
    const gl = canvas.getContext('webgl') || canvas.getContext('experimental-webgl');
    if (!gl) return '';
    const ext = gl.getExtension('WEBGL_debug_renderer_info');
    const raw = ext ? gl.getParameter(ext.UNMASKED_RENDERER_WEBGL) : gl.getParameter(gl.RENDERER);
    return gpuName(raw);
  } catch (e) {
    return '';
  }
}

export function detectOs() {
  const ua = (navigator.userAgentData && navigator.userAgentData.platform) || navigator.platform || navigator.userAgent || '';
  if (/mac/i.test(ua)) return 'mac';
  if (/linux|x11/i.test(ua) && !/android/i.test(navigator.userAgent)) return 'linux';
  return 'windows';
}

const DRIVERS = {
  nvidia: ['NVIDIA drivers', 'https://www.nvidia.com/en-us/drivers/'],
  amd: ['AMD drivers', 'https://www.amd.com/en/support/download/drivers.html'],
  intel: ['Intel driver assistant', 'https://www.intel.com/content/www/us/en/support/detect.html'],
};

function vendor(gpu) {
  const g = String(gpu).toLowerCase();
  if (/nvidia|geforce|gtx|rtx|quadro|\bmx\s*\d/.test(g)) return 'nvidia';
  if (/amd|radeon|\brx\s*\d|vega|\bati\b/.test(g)) return 'amd';
  if (/intel|uhd|iris|\barc\b|\bhd\s*\d/.test(g)) return 'intel';
  return '';
}

function el(tag, attrs, ...children) {
  const node = document.createElement(tag);
  for (const [k, v] of Object.entries(attrs || {})) {
    if (k === 'class') node.className = v; else node.setAttribute(k, v);
  }
  for (const child of children) if (child != null && child !== '') node.append(child);
  return node;
}

// Builds the checker inside `root` (an empty element). Plain DOM, no framework, so the main page and the wiki share it.
export function mountVulkanCheck(root) {
  if (!root || root.dataset.mounted) return;
  root.dataset.mounted = '1';
  const gpuInput = el('input', { id: 'vc-gpu', type: 'text', autocomplete: 'off', spellcheck: 'false',
    placeholder: 'e.g. RTX 3060, GTX 1050 Ti, RX 580, Intel UHD 620' });
  const cpuInput = el('input', { id: 'vc-cpu', type: 'text', autocomplete: 'off', spellcheck: 'false',
    placeholder: 'optional, e.g. Ryzen 5 5600, i5-8400' });
  const osSelect = el('select', { id: 'vc-os' },
    el('option', { value: 'windows' }, 'Windows'), el('option', { value: 'linux' }, 'Linux'), el('option', { value: 'mac' }, 'macOS'));
  const detect = el('button', { type: 'button', class: 'vc-detect' }, 'Detect my graphics card');
  const check = el('button', { type: 'submit', class: 'vc-go' }, 'Check');
  const out = el('div', { class: 'vc-result', 'aria-live': 'polite' });
  const form = el('form', { class: 'vc-form' },
    el('label', { for: 'vc-gpu' }, 'Graphics card'), el('div', { class: 'vc-row' }, gpuInput, detect),
    el('label', { for: 'vc-cpu' }, 'Processor'), cpuInput,
    el('label', { for: 'vc-os' }, 'System'), osSelect,
    el('div', { class: 'vc-actions' }, check));
  root.append(form, out);
  osSelect.value = detectOs();

  let detected = '';
  detect.addEventListener('click', () => {
    detected = detectGpu();
    if (detected) {
      gpuInput.value = detected;
      show(true);
    } else {
      out.replaceChildren(el('p', { class: 'vc-note' }, 'Your browser does not tell us. Type your graphics card instead (Windows: Start, type "Device Manager", open "Display adapters").'));
    }
  });
  form.addEventListener('submit', (event) => { event.preventDefault(); show(false); });

  function show(fromDetect) {
    const r = checkPc({ gpu: gpuInput.value, cpu: cpuInput.value, os: osSelect.value });
    if (!r) {
      out.replaceChildren(el('p', { class: 'vc-note' }, 'Type your graphics card first.'));
      return;
    }
    const card = el('div', { class: 'vc-card vc-' + r.tone },
      el('p', { class: 'vc-label' }, r.label),
      el('p', { class: 'vc-gpu-name' }, r.gpuName || gpuInput.value),
      el('p', {}, r.text));
    if (r.note) card.append(el('p', { class: 'vc-extra' }, r.note));
    if (r.cpuNote) card.append(el('p', { class: 'vc-extra' }, r.cpuNote));
    if (r.pick) card.append(el('p', { class: 'vc-pick' }, el('b', {}, 'Renderer to pick: '), r.pick));
    const v = vendor(gpuInput.value);
    if (v && r.tier !== 'mac') {
      const [name, url] = DRIVERS[v];
      card.append(el('p', { class: 'vc-extra' }, 'Keep your driver up to date: ', el('a', { href: url, rel: 'noopener' }, name), '.'));
    }
    if (fromDetect && /intel|uhd|iris|vega|radeon\s*graphics|radeon\(tm\)\s*graphics/i.test(gpuInput.value)) {
      card.append(el('p', { class: 'vc-extra' }, 'Laptop with an NVIDIA or AMD card as well? Browsers often report the built-in chip. Type the other card instead, and make sure Minecraft runs on it (Windows: Settings, System, Display, Graphics).'));
    }
    out.replaceChildren(card);
  }
}

// main page: <div id="vulkan-check"></div> + <script type="module" src="/vulkan-check.js">
if (typeof document !== 'undefined') {
  const spot = document.getElementById('vulkan-check');
  if (spot) mountVulkanCheck(spot);
}
