/*
 * Quelea Remote v2: the web remote served by Quelea on the v2 port.
 * Plain JavaScript, no build step. Talks only to /api/v2 on the same server.
 * Text from Quelea (titles, lyrics) is always set with textContent, never as HTML.
 */
'use strict';

const API = '/api/v2';
const TOKEN_KEY = 'quelea.v2.token';

// ---- Texts -------------------------------------------------------------

const TEXTS = {
  en: {
    'pair.title': 'Pair this browser',
    'pair.cancelFailed': 'Could not remove the pairing in Quelea. Ask the operator to check storage and revoke it in Server Settings.',
    'pair.storageError': 'Quelea could not save the pairing. Ask the operator to check storage, then try again.',
    'pair.storageCodeError': 'Quelea could not save the pairing. Ask the operator to check storage and open a new pairing code.',
    'pair.help': 'Ask for access and allow it in Quelea, or enter the code from Settings → Server → “Pair new device”.',
    'pair.ask': 'Ask Quelea for access',
    'pair.waiting': 'Waiting for someone to allow this browser in Quelea… ($1 s)',
    'pair.cancel': 'Cancel',
    'pair.orCode': 'or enter the code',
    'pair.denied': 'The request was denied in Quelea.',
    'pair.expired': 'Nobody answered in Quelea in time. Ask again, or use the code.',
    'pair.busy': 'Another device is waiting for an answer in Quelea. Try again in a moment.',
    'pair.locked': 'The request was denied a moment ago. Wait a few minutes, or use the code.',
    'pair.code': 'Pairing code',
    'pair.name': 'Name of this device',
    'pair.button': 'Pair',
    'pair.defaultName': 'Web browser',
    'pair.needSecret': 'Enter the code, or ask Quelea for access.',
    'app.title': 'Quelea Remote',
    'menu.open': 'Schedule',
    'menu.back': 'Back',
    'drawer.schedule': 'Schedule',
    'page.add': 'Add',
    'page.add-song': 'Song',
    'page.add-new-song': 'New song',
    'page.add-bible': 'Bible passage',
    'page.add-web': 'Web page',
    'add.song': 'Song',
    'add.song.sub': 'Search Quelea\'s songs',
    'add.newsong.sub': 'Write a song that is not there yet',
    'add.bibleItem': 'Bible passage',
    'add.bible.sub': 'Choose a translation and a passage',
    'add.image': 'Image',
    'add.video': 'Video',
    'add.media.sub': 'From Quelea\'s library or this device',
    'add.document': 'PDF or PowerPoint',
    'add.document.sub': 'Uploaded files or a new one from this device',
    'add.web.sub': 'Show a page from the internet',
    'page.notices': 'Notices',
    'page.media': 'Images, videos and files',
    'page.themes': 'Themes',
    'media.images': 'Images',
    'media.videos': 'Videos',
    'media.uploadImages': 'Upload images from this device',
    'media.uploadVideos': 'Upload videos from this device',
    'media.documents': 'PDF/PowerPoint',
    'media.uploadDocuments': 'Upload PDF or PowerPoint from this device',
    'media.opening': 'Opening %s in Quelea…',
    'web.title': 'Web page',
    'web.placeholder': 'Web address, for example quelea.org',
    'web.invalid': 'Only web addresses (http or https) can be added.',
    'media.empty': 'Nothing here yet. Files in Quelea\'s library show up here.',
    'media.add': 'Add',
    'media.added': 'Added to the schedule',
    'media.uploading': 'Uploading %s…',
    'media.uploaded': 'Uploaded %s',
    'media.uploadFailed': 'Could not upload %s',
    'app.remote': 'Remote',
    'live.prev': 'Previous section',
    'live.next': 'Next section',
    'live.prevItem': 'Previous item',
    'live.nextItem': 'Next item',
    'live.logo': 'Logo',
    'live.black': 'Black screen',
    'live.clear': 'Clear text',
    'live.nothing': 'Nothing is live.',
    'live.slide': 'Slide',
    'media.play': '▶ Play', 'media.pause': '❚❚ Pause', 'media.stop': '■ Stop', 'media.loop': 'Loop',
    'media.position': 'Position',
    'schedule.empty': 'The schedule is empty.',
    'schedule.up': 'Move up',
    'schedule.down': 'Move down',
    'schedule.remove': 'Remove',
    'schedule.removeConfirm': 'Remove “%s” from the schedule?',
    'add.songs': 'Songs',
    'add.songSearch': 'Title, author or lyrics',
    'add.search': 'Search',
    'add.noSongs': 'No songs found.',
    'add.bible': 'Bible',
    'add.bibleRef': 'For example John 3:16-18',
    'add.show': 'Show',
    'add.add': 'Add to schedule',
    'add.added': 'Added to the schedule',
    'song.new': 'New song',
    'song.title': 'Title',
    'song.author': 'Author',
    'song.lyrics': 'Verse 1\nFirst line\nSecond line\n\nChorus\n…',
    'song.help': 'Leave a blank line between sections. A first line such as “Verse 1”, “Chorus” or “Bridge” names the section.',
    'song.save': 'Save',
    'song.saveAdd': 'Save and add',
    'song.saved': 'Song saved',
    'notice.title': 'Notices',
    'notice.text': 'Text that scrolls across the screen',
    'notice.once': 'Once', 'notice.twice': 'Twice', 'notice.three': '3 times', 'notice.five': '5 times',
    'notice.always': 'Until removed',
    'notice.color': 'Text colour',
    'notice.show': 'Show',
    'notice.shown': 'Notice shown',
    'notice.remove': 'Remove',
    'notice.left': '%s more times',
    'notice.leftOne': 'Once more',
    'notice.untilRemoved': 'Until removed',
    'more.unpair': 'Unpair this browser',
    'more.unpairConfirm': 'Unpair this browser? You will need a new code to use it again.',
    'theme.set': 'Theme changed',
    'conn.online': 'Connected',
    'conn.connecting': 'Connecting…',
    'conn.offline': 'Not connected',
    'error.changed': 'Someone else changed the schedule first. Showing the latest version.',
    'error.liveChanged': 'The live item changed. Showing the latest version.',
    'error.sectionsChanged': 'The live sections changed. Showing the latest version.',
    'error.unavailable': 'Quelea is not responding.',
    'error.uncertain': 'The action may still complete. Check the current state before trying again.',
    'error.pending': 'The previous action is still running. Check the current state before trying again.',
    'error.revokeFailed': 'Could not unpair: Quelea could not save its device list. The browser is still paired; check storage and try again.',
    'error.network': 'Could not reach Quelea.',
    'error.revoked': 'This browser was unpaired in Quelea.',
    'type.song': 'Song', 'type.bible': 'Bible', 'type.presentation': 'Presentation', 'type.pdf': 'PDF',
    'type.images': 'Images', 'type.image': 'Image', 'type.video': 'Video', 'type.audio': 'Audio',
    'type.timer': 'Timer', 'type.web': 'Web page', 'type.other': 'Other'
  },
  sv: {
    'pair.title': 'Para den här webbläsaren',
    'pair.cancelFailed': 'Kunde inte ta bort parkopplingen i Quelea. Be operatören kontrollera lagringen och återkalla den i serverinställningarna.',
    'pair.storageError': 'Quelea kunde inte spara parkopplingen. Be operatören kontrollera lagringen och försök sedan igen.',
    'pair.storageCodeError': 'Quelea kunde inte spara parkopplingen. Be operatören kontrollera lagringen och öppna en ny parkopplingskod.',
    'pair.help': 'Be om åtkomst och tillåt den i Quelea, eller skriv in koden från Inställningar → Server → ”Para ny enhet”.',
    'pair.ask': 'Be Quelea om åtkomst',
    'pair.waiting': 'Väntar på att någon tillåter webbläsaren i Quelea… ($1 s)',
    'pair.cancel': 'Avbryt',
    'pair.orCode': 'eller skriv in koden',
    'pair.denied': 'Förfrågan nekades i Quelea.',
    'pair.expired': 'Ingen svarade i Quelea i tid. Fråga igen, eller använd koden.',
    'pair.busy': 'En annan enhet väntar på svar i Quelea. Försök igen om en stund.',
    'pair.locked': 'Förfrågan nekades nyss. Vänta några minuter, eller använd koden.',
    'pair.code': 'Parningskod',
    'pair.name': 'Namn på den här enheten',
    'pair.button': 'Para',
    'pair.defaultName': 'Webbläsare',
    'pair.needSecret': 'Skriv in koden, eller be Quelea om åtkomst.',
    'app.title': 'Quelea Fjärrstyrning',
    'menu.open': 'Gudstjänstordning',
    'menu.back': 'Tillbaka',
    'drawer.schedule': 'Gudstjänstordning',
    'page.add': 'Lägg till',
    'page.add-song': 'Sång',
    'page.add-new-song': 'Ny sång',
    'page.add-bible': 'Bibeltext',
    'page.add-web': 'Webbsida',
    'add.song': 'Sång',
    'add.song.sub': 'Sök bland Queleas sånger',
    'add.newsong.sub': 'Skriv in en sång som inte finns än',
    'add.bibleItem': 'Bibeltext',
    'add.bible.sub': 'Välj översättning och bibelställe',
    'add.image': 'Bild',
    'add.video': 'Video',
    'add.media.sub': 'Från Queleas bibliotek eller enheten',
    'add.document': 'PDF eller PowerPoint',
    'add.document.sub': 'Uppladdade filer eller en ny från enheten',
    'add.web.sub': 'Visa en sida från internet',
    'page.notices': 'Meddelanden',
    'page.media': 'Bilder, videor och filer',
    'page.themes': 'Teman',
    'media.images': 'Bilder',
    'media.videos': 'Videor',
    'media.uploadImages': 'Ladda upp bilder från enheten',
    'media.uploadVideos': 'Ladda upp videor från enheten',
    'media.documents': 'PDF/PowerPoint',
    'media.uploadDocuments': 'Ladda upp PDF eller PowerPoint från enheten',
    'media.opening': 'Öppnar %s i Quelea…',
    'web.title': 'Webbsida',
    'web.placeholder': 'Webbadress, till exempel quelea.org',
    'web.invalid': 'Bara webbadresser (http eller https) kan läggas till.',
    'media.empty': 'Här finns inget än. Filer i Queleas bibliotek visas här.',
    'media.add': 'Lägg till',
    'media.added': 'Tillagd i schemat',
    'media.uploading': 'Laddar upp %s…',
    'media.uploaded': '%s är uppladdad',
    'media.uploadFailed': 'Kunde inte ladda upp %s',
    'app.remote': 'Fjärrstyrning',
    'live.prev': 'Föregående del',
    'live.next': 'Nästa del',
    'live.prevItem': 'Föregående post',
    'live.nextItem': 'Nästa post',
    'live.logo': 'Logga',
    'live.black': 'Svart skärm',
    'live.clear': 'Blank skärm',
    'live.nothing': 'Inget är live.',
    'live.slide': 'Bild',
    'media.play': '▶ Spela', 'media.pause': '❚❚ Pausa', 'media.stop': '■ Stopp', 'media.loop': 'Upprepa',
    'media.position': 'Position',
    'schedule.empty': 'Schemat är tomt.',
    'schedule.up': 'Flytta upp',
    'schedule.down': 'Flytta ned',
    'schedule.remove': 'Ta bort',
    'schedule.removeConfirm': 'Ta bort ”%s” ur schemat?',
    'add.songs': 'Sånger',
    'add.songSearch': 'Titel, författare eller text',
    'add.search': 'Sök',
    'add.noSongs': 'Inga sånger hittades.',
    'add.bible': 'Bibel',
    'add.bibleRef': 'Till exempel Joh 3:16-18',
    'add.show': 'Visa',
    'add.add': 'Lägg till i schemat',
    'add.added': 'Tillagd i schemat',
    'song.new': 'Ny sång',
    'song.title': 'Titel',
    'song.author': 'Författare',
    'song.lyrics': 'Verse 1\nFörsta raden\nAndra raden\n\nChorus\n…',
    'song.help': 'Lämna en tom rad mellan delarna. En första rad som ”Verse 1”, ”Chorus” eller ”Bridge” blir delens namn (Quelea känner igen de engelska namnen).',
    'song.save': 'Spara',
    'song.saveAdd': 'Spara och lägg till',
    'song.saved': 'Sången är sparad',
    'notice.title': 'Meddelanden',
    'notice.text': 'Text som rullar över skärmen',
    'notice.once': 'En gång', 'notice.twice': 'Två gånger', 'notice.three': '3 gånger', 'notice.five': '5 gånger',
    'notice.always': 'Tills det tas bort',
    'notice.color': 'Textfärg',
    'notice.show': 'Visa',
    'notice.shown': 'Meddelandet visas',
    'notice.remove': 'Ta bort',
    'notice.left': '%s gånger till',
    'notice.leftOne': '1 gång till',
    'notice.untilRemoved': 'Tills det tas bort',
    'more.unpair': 'Avpara den här webbläsaren',
    'more.unpairConfirm': 'Avpara den här webbläsaren? Du behöver en ny kod för att använda den igen.',
    'theme.set': 'Temat är bytt',
    'conn.online': 'Ansluten',
    'conn.connecting': 'Ansluter…',
    'conn.offline': 'Inte ansluten',
    'error.changed': 'Någon annan hann ändra schemat först. Visar den senaste versionen.',
    'error.liveChanged': 'Det aktiva objektet har ändrats. Visar den senaste versionen.',
    'error.sectionsChanged': 'De aktiva delarna har ändrats. Visar den senaste versionen.',
    'error.unavailable': 'Quelea svarar inte.',
    'error.uncertain': 'Åtgärden kan fortfarande slutföras. Kontrollera läget innan du försöker igen.',
    'error.pending': 'Den föregående åtgärden pågår fortfarande. Kontrollera läget innan du försöker igen.',
    'error.revokeFailed': 'Kunde inte avpara: Quelea kunde inte spara enhetslistan. Webbläsaren är fortfarande parad; kontrollera lagringen och försök igen.',
    'error.network': 'Kunde inte nå Quelea.',
    'error.revoked': 'Den här webbläsaren avparades i Quelea.',
    'type.song': 'Sång', 'type.bible': 'Bibel', 'type.presentation': 'Presentation', 'type.pdf': 'PDF',
    'type.images': 'Bilder', 'type.image': 'Bild', 'type.video': 'Video', 'type.audio': 'Ljud',
    'type.timer': 'Timer', 'type.web': 'Webbsida', 'type.other': 'Övrigt'
  }
};

const LANG = (navigator.language || 'en').toLowerCase().startsWith('sv') ? 'sv' : 'en';

function t(key, arg) {
  const text = TEXTS[LANG][key] || TEXTS.en[key] || key;
  return arg === undefined ? text : text.replace('%s', arg);
}

function applyTexts() {
  document.documentElement.lang = LANG;
  document.querySelectorAll('[data-t]').forEach(node => { node.textContent = t(node.dataset.t); });
  document.querySelectorAll('[data-t-placeholder]').forEach(node => { node.placeholder = t(node.dataset.tPlaceholder); });
  document.querySelectorAll('[data-t-title]').forEach(node => { node.title = t(node.dataset.tTitle); });
  // Icon-only buttons: the label is for screen readers and the tooltip.
  document.querySelectorAll('[data-t-label]').forEach(node => {
    node.title = t(node.dataset.tLabel);
    node.setAttribute('aria-label', t(node.dataset.tLabel));
  });
}

// ---- Small helpers -----------------------------------------------------

const $ = id => document.getElementById(id);

/** Create an element; strings become text nodes, so nothing is parsed as HTML. */
function el(tag, props, ...children) {
  const node = document.createElement(tag);
  Object.entries(props || {}).forEach(([key, value]) => {
    if (key === 'class') node.className = value;
    else if (key.startsWith('on')) node.addEventListener(key.slice(2), value);
    else if (value !== undefined && value !== null && value !== false) node.setAttribute(key, value === true ? '' : value);
  });
  children.flat().forEach(child => {
    if (child !== null && child !== undefined) node.append(child instanceof Node ? child : String(child));
  });
  return node;
}

let toastTimer;
function toast(message) {
  const box = $('toast');
  box.textContent = message;
  box.hidden = false;
  clearTimeout(toastTimer);
  toastTimer = setTimeout(() => { box.hidden = true; }, 3000);
}

// ---- API ---------------------------------------------------------------

class ApiError extends Error {
  constructor(status, code, message) {
    super(message);
    this.status = status;
    this.code = code;
  }
}

let token = null;
try { token = localStorage.getItem(TOKEN_KEY); } catch (e) { /* storage blocked */ }

function saveToken(value) {
  const previous = token;
  token = value;
  try {
    if (value) localStorage.setItem(TOKEN_KEY, value);
    else if (localStorage.getItem(TOKEN_KEY) === previous) localStorage.removeItem(TOKEN_KEY);
  } catch (e) { /* storage blocked: the token lives until the page is closed */ }
}

async function request(method, path, body, raw, tokenOverride) {
  const headers = {};
  const requestToken = tokenOverride || token;
  if (requestToken) headers.Authorization = 'Bearer ' + requestToken;
  if (body !== undefined) headers['Content-Type'] = 'application/json';
  const command = token && method !== 'GET' && !path.startsWith('/pair') && path !== '/devices/me';
  if (command && globalThis.crypto && globalThis.crypto.getRandomValues) {
    try {
      const bytes = new Uint8Array(16);
      globalThis.crypto.getRandomValues(bytes);
      headers['Idempotency-Key'] = Array.from(bytes, b => b.toString(16).padStart(2, '0')).join('');
    } catch (e) { /* The command can still be sent without a retry key. */ }
  }
  let response;
  try {
    response = await fetch(API + path, { method, headers, body: body === undefined ? undefined : JSON.stringify(body) });
  } catch (e) {
    throw command ? new ApiError(0, 'outcome_unknown', t('error.uncertain'))
      : new ApiError(0, 'network', t('error.network'));
  }
  if (response.status === 401 && token && token === requestToken && !tokenOverride && !path.startsWith('/pair')) {
    // The token is no longer valid: revoked in Quelea.
    signedOut(t('error.revoked'));
    throw new ApiError(401, 'unauthorized', t('error.revoked'));
  }
  if (!response.ok) {
    let code = 'error';
    let message = response.statusText;
    try {
      const error = (await response.json()).error;
      code = error.code;
      message = error.message;
    } catch (e) { /* not JSON */ }
    if (command && response.status >= 500 && code !== 'idempotency_full') code = 'outcome_unknown';
    throw new ApiError(response.status, code, message);
  }
  try {
    return raw ? await response.blob() : await response.json();
  } catch (e) {
    throw command ? new ApiError(0, 'outcome_unknown', t('error.uncertain'))
      : new ApiError(0, 'network', t('error.network'));
  }
}

const api = {
  get: path => request('GET', path),
  post: (path, body) => request('POST', path, body === undefined ? {} : body),
  put: (path, body) => request('PUT', path, body),
  del: path => request('DELETE', path),
  blob: path => request('GET', path, undefined, true)
};

/** Run an action from a button and report what went wrong. */
async function run(action) {
  try {
    return await action();
  } catch (e) {
    if (e.code === 'conflict') {
      toast(t('error.changed'));
      loadSchedule();
    } else if (e.code === 'live_item_changed') {
      toast(t('error.liveChanged'));
      clearSections();
      refreshState().then(() => {
        if (!sections) loadSections();
      }).catch(() => {});
    } else if (e.code === 'live_sections_changed') {
      toast(t('error.sectionsChanged'));
      expectedSectionsVersion = null;
      clearSections();
      loadSections();
    } else if (e.code === 'unavailable') {
      toast(t('error.unavailable'));
    } else if (e.code === 'outcome_unknown' || e.code === 'command_in_progress') {
      toast(t(e.code === 'outcome_unknown' ? 'error.uncertain' : 'error.pending'));
      // The action may finish later; WebSocket updates will also refresh it.
      refreshState().catch(() => {});
      refreshSchedule().catch(() => {});
    } else if (e.code === 'revocation_not_saved') {
      toast(t('error.revokeFailed'));
    } else if (e.status !== 401) {
      toast(e.message || t('error.network'));
    }
    return null;
  }
}

// ---- State -------------------------------------------------------------

let live = null;          // the latest LiveState
let sections = null;      // the latest LiveSections
let sectionsRequest = 0;
let expectedSectionsVersion = null;
let liveVersion = 0;
let liveEventVersion = 0;
let stateRequest = 0;
let appliedStateRequest = 0;
let scheduleSession = newScheduleSession();
let socket = null;
let lastSeq = 0;
let retryDelay = 500;
let pingTimer = null;
let pongTimer = null;
let reconnectTimer = null;

// Responses have no server sequence number. Do not let one overwrite a live
// event received since it started, or a response to a later state request.
async function updateState(action, refreshOnDiscard = false) {
  const version = liveEventVersion;
  const request = ++stateRequest;
  const state = await action();
  if (version === liveEventVersion && request > appliedStateRequest) {
    appliedStateRequest = request;
    applyState(state);
  } else if (refreshOnDiscard && live) {
    // A command may have taken effect after a newer read was captured.
    refreshState().catch(() => {});
  }
  return state;
}

function refreshState() {
  return updateState(() => api.get('/state'));
}

function commandState(action) {
  return updateState(action, true);
}

// ---- Live tab ----------------------------------------------------------

function renderLive() {
  $('live-title').textContent = live && live.title ? live.title : '';
  $('live-heading').hidden = !(live && live.title);
  ['logo', 'black', 'clear'].forEach(name => {
    $('toggle-' + name).setAttribute('aria-pressed', live && live[name] ? 'true' : 'false');
  });
  // As in Quelea: presentations, images, videos and web pages have no text to clear.
  $('toggle-clear').disabled = !!live && live.canClear === false;
  const nothing = !live || !live.itemId;
  $('nothing-live').hidden = !nothing;
  ['prev', 'next'].forEach(id => { $(id).disabled = nothing; });
  renderMedia();
}

// The live video, audio file or timer. Positions are not sent as events,
// so the state is fetched every second while something plays.
let mediaPoll = null;
let seeking = false;
let seekingItemId = null;

function renderMedia() {
  const media = live && live.media;
  $('media-tools').hidden = !media;
  clearInterval(mediaPoll);
  mediaPoll = null;
  if (!media) return;
  $('media-play').textContent = t(media.playing ? 'media.pause' : 'media.play');
  const timer = media.kind === 'timer';
  $('media-loop').hidden = timer;
  $('media-position').hidden = timer;
  $('media-position').disabled = !media.seekable;
  $('media-loop').setAttribute('aria-pressed', media.loop ? 'true' : 'false');
  if (!seeking && typeof media.position === 'number') $('media-position').value = media.position;
  if (media.playing && !timer) {
    mediaPoll = setInterval(() => {
      if (document.hidden || $('tab-live').hidden) return;
      refreshState().catch(() => { /* the WebSocket reports connection problems */ });
    }, 1000);
  }
}

function renderSections() {
  const list = $('sections');
  list.replaceChildren();
  if (!sections || !live || !sections.itemId || sections.itemId !== live.itemId) return;
  const itemId = sections.itemId;
  const sectionsVersion = sections.sectionsVersion;
  sections.sections.forEach((section, index) => {
    const hasText = section.lines.length > 0;
    const item = el('li', {
      class: (hasText ? '' : 'slide ') + (index === sections.sectionIndex ? 'current' : ''),
      onclick: () => run(() => commandState(() => api.post('/live/section', { itemId, sectionsVersion, index })))
    },
    section.title ? el('span', { class: 'stitle ' + sectionKind(section.title) }, section.title) : null,
    hasText ? section.lines.join('\n') : t('live.slide') + ' ' + (index + 1));
    list.append(item);
  });
  scrollToCurrent();
}

// Section headings take Quelea's colours: verses, choruses and the rest.
function sectionKind(title) {
  const lower = title.toLowerCase();
  if (lower.startsWith('verse')) return 'verse';
  if (lower.startsWith('chorus') || lower.startsWith('pre-chorus') || lower.startsWith('pre chorus')) return 'chorus';
  return 'other';
}

function markSection(index) {
  if (sections) sections.sectionIndex = index;
  Array.from($('sections').children).forEach((item, i) => item.classList.toggle('current', i === index));
  scrollToCurrent();
}

function scrollToCurrent() {
  const current = $('sections').querySelector('.current');
  if (current && !$('tab-live').hidden) current.scrollIntoView({ block: 'nearest', behavior: 'smooth' });
}

function clearSections() {
  sectionsRequest++;
  sections = null;
  renderSections();
}

async function loadSections() {
  const request = ++sectionsRequest;
  const itemId = live && live.itemId;
  if (!sections || sections.itemId !== itemId) {
    sections = null;
    renderSections();
  }
  if (!itemId) return;
  const version = liveVersion;
  const result = await run(() => api.get('/live/sections'));
  if (request !== sectionsRequest || !result || !live || live.itemId !== itemId || result.itemId !== itemId
      || !result.sectionsVersion || (expectedSectionsVersion && result.sectionsVersion !== expectedSectionsVersion)) return;
  if (version !== liveVersion) result.sectionIndex = live.sectionIndex;
  sections = result;
  expectedSectionsVersion = null;
  renderSections();
}

function applyState(state) {
  if (!state) return;
  const itemChanged = !live || live.itemId !== state.itemId;
  liveVersion++;
  live = state;
  renderLive();
  if (itemChanged) {
    expectedSectionsVersion = null;
    clearSections();
    loadSections();
  }
  else markSection(state.sectionIndex);
}

function setupLiveTab() {
  $('next').onclick = () => run(() => commandState(() => api.post('/live/next')));
  $('prev').onclick = () => run(() => commandState(() => api.post('/live/prev')));
  $('next-item').onclick = () => run(() => commandState(() => api.post('/live/item/next')));
  $('prev-item').onclick = () => run(() => commandState(() => api.post('/live/item/prev')));
  ['logo', 'black', 'clear'].forEach(name => {
    $('toggle-' + name).onclick = () => run(() => commandState(() => api.put('/live/screen', { [name]: !(live && live[name]) })));
  });
  $('media-play').onclick = () => run(() => commandState(() => api.post(live.media.playing ? '/live/media/pause' : '/live/media/play', { itemId: live.itemId })));
  $('media-stop').onclick = () => run(() => commandState(() => api.post('/live/media/stop', { itemId: live.itemId })));
  $('media-loop').onclick = () => run(() => commandState(() => api.put('/live/media', { itemId: live.itemId, loop: !live.media.loop })));
  const position = $('media-position');
  position.oninput = () => { if (!seeking) seekingItemId = live && live.itemId; seeking = true; };
  position.onchange = () => {
    const itemId = seekingItemId;
    const value = Number(position.value);
    seeking = false;
    seekingItemId = null;
    if (!itemId || !live || itemId !== live.itemId) { renderMedia(); return; }
    run(() => commandState(() => api.put('/live/media', { itemId, position: value })));
  };
}

// ---- Schedule tab ------------------------------------------------------

function newScheduleSession(minRevision = 0) {
  return { snapshot: null, minRevision, requested: 0, appliedRequest: 0, minRequest: 0 };
}

function resetSchedule(revision) {
  scheduleSession = newScheduleSession(revision);
  renderSchedule();
}

async function updateSchedule(response) {
  const session = scheduleSession;
  const requestId = ++session.requested;
  const result = await response;
  if (session !== scheduleSession) return null;
  // Edits return the snapshot inside a ScheduleChange. Live and preview markers
  // can change at the same revision, so break ties by request order.
  const snapshot = result.schedule ?? result;
  if (requestId >= session.minRequest && snapshot.revision >= session.minRevision
      && (snapshot.revision !== session.snapshot?.revision || requestId > session.appliedRequest)) {
    session.snapshot = snapshot;
    session.minRevision = snapshot.revision;
    session.appliedRequest = requestId;
    renderSchedule();
  }
  return result;
}

function refreshSchedule() {
  return updateSchedule(api.get('/schedule'));
}

function loadSchedule() {
  return run(refreshSchedule);
}

function renderSchedule() {
  const list = $('schedule');
  list.replaceChildren();
  const schedule = scheduleSession.snapshot;
  const items = schedule ? schedule.items : [];
  $('schedule-empty').hidden = items.length > 0;
  items.forEach((item, index) => {
    const change = (method, path, body) => run(() =>
      updateSchedule(request(method, path + '?ifRevision=' + schedule.revision, body)));
    list.append(el('li', { class: item.live ? 'live' : item.preview ? 'preview' : '' },
      el('span', { class: 'live-dot', 'aria-hidden': 'true' }),
      el('span', { class: 'item-title', onclick: () => { closeDrawer(); run(() => commandState(() => api.post('/schedule/items/' + item.id + '/live'))); } },
        item.title, el('span', { class: 'item-type' }, t('type.' + item.type))),
      el('button', { title: t('schedule.up'), 'aria-label': t('schedule.up'), disabled: index === 0,
        onclick: () => change('POST', '/schedule/items/' + item.id + '/move', { to: index - 1 }) }, '↑'),
      el('button', { title: t('schedule.down'), 'aria-label': t('schedule.down'), disabled: index === items.length - 1,
        onclick: () => change('POST', '/schedule/items/' + item.id + '/move', { to: index + 1 }) }, '↓'),
      el('button', { title: t('schedule.remove'), 'aria-label': t('schedule.remove'),
        onclick: () => { if (confirm(t('schedule.removeConfirm', item.title))) change('DELETE', '/schedule/items/' + item.id); } }, '✕')));
  });
}

// ---- Add tab -----------------------------------------------------------

let biblePassage = null;

async function addToSchedule(body) {
  const result = await run(() => updateSchedule(api.post('/schedule/items', body)));
  if (result) {
    toast(t('add.added'));
  }
}

function setupAddTab() {
  $('song-search').onsubmit = async event => {
    event.preventDefault();
    const query = $('song-query').value.trim();
    if (!query) return;
    const songs = await run(() => api.get('/songs?limit=30&q=' + encodeURIComponent(query)));
    const list = $('song-results');
    list.replaceChildren();
    if (!songs) return;
    if (songs.length === 0) list.append(el('li', {}, el('span', { class: 'muted' }, t('add.noSongs'))));
    songs.forEach(song => list.append(el('li', {},
      el('span', {}, song.title, song.author ? el('small', {}, song.author) : null),
      el('button', { type: 'button', onclick: () => addToSchedule({ songId: song.id }) }, t('add.add')))));
  };

  $('bible-form').onsubmit = async event => {
    event.preventDefault();
    const translation = $('bible-translation').value;
    const reference = $('bible-ref').value.trim();
    if (!reference) return;
    biblePassage = await run(() => api.get('/bible/passage?translation=' + encodeURIComponent(translation)
      + '&ref=' + encodeURIComponent(reference)));
    const preview = $('bible-preview');
    preview.replaceChildren();
    $('bible-add').hidden = !biblePassage;
    if (!biblePassage) return;
    preview.append(el('strong', {}, biblePassage.location), '\n',
      biblePassage.verses.map(verse => verse.verse + ' ' + verse.text).join('\n'));
  };

  $('bible-add').onclick = event => {
    event.preventDefault();
    if (biblePassage) addToSchedule({ bible: { translation: biblePassage.translation, reference: biblePassage.location } });
  };
}

// ---- Notices (in the add tab) ------------------------------------------

let notices = [];
let noticeSession = { version: 0, loading: false, pending: false };

function resetNotices() {
  noticeSession = { version: 0, loading: false, pending: false };
  notices = [];
  renderNotices();
}

function renderNotices() {
  // The header icon shows how many notices are on screen.
  $('notice-count').textContent = String(notices.length);
  $('notice-count').hidden = notices.length === 0;
  const list = $('notices');
  list.replaceChildren();
  notices.forEach(notice => list.append(el('li', {},
    el('span', {}, notice.text,
      el('small', {}, notice.timesLeft == null ? t('notice.untilRemoved')
        : notice.timesLeft === 1 ? t('notice.leftOne') : t('notice.left', notice.timesLeft))),
    el('button', { type: 'button', onclick: () => removeNotice(notice) }, t('notice.remove')))));
}

async function loadNotices() {
  const session = noticeSession;
  session.pending = true;
  if (session.loading) return;
  session.loading = true;
  try {
    while (session.pending && session === noticeSession) {
      session.pending = false;
      const version = session.version;
      const result = await run(() => api.get('/notices'));
      if (session !== noticeSession) return;
      if (!result || version !== session.version) continue;
      notices = result.notices;
      renderNotices();
      const saved = $('notice-saved');
      saved.replaceChildren();
      result.saved.forEach(notice => saved.append(el('button', {
        type: 'button',
        onclick: () => {
          $('notice-text').value = notice.text;
          $('notice-times').value = [1, 2, 3, 5, 0].includes(notice.times) ? String(notice.times) : '1';
          $('notice-color').value = notice.color;
          $('notice-text').focus();
        }
      }, notice.text)));
    }
  } finally {
    session.loading = false;
  }
}

async function removeNotice(notice) {
  const session = noticeSession;
  const result = await run(() => api.del('/notices/' + encodeURIComponent(notice.id)));
  if (result && session === noticeSession) {
    session.version++;
    loadNotices();
  }
}

function setupNotices() {
  $('notice-form').onsubmit = async event => {
    event.preventDefault();
    const text = $('notice-text').value.trim();
    if (!text) return;
    const session = noticeSession;
    const result = await run(() => api.post('/notices',
      { text, times: Number($('notice-times').value), color: $('notice-color').value }));
    if (result && session === noticeSession) {
      session.version++;
      loadNotices();
      $('notice-text').value = '';
      toast(t('notice.shown'));
    }
  };
}

// ---- New song (in the add tab) -----------------------------------------

function setupNewSong() {
  $('new-song-form').onsubmit = async event => {
    event.preventDefault();
    const andAdd = event.submitter && event.submitter.id === 'new-song-add';
    const song = await run(() => api.post('/songs', {
      title: $('new-song-title').value,
      author: $('new-song-author').value,
      lyrics: $('new-song-lyrics').value
    }));
    if (!song) return;
    $('new-song-form').reset();
    if (andAdd) {
      await addToSchedule({ songId: song.id });
      showTab('live');
    } else {
      toast(t('song.saved'));
    }
  };
}

async function loadTranslations() {
  const translations = await run(() => api.get('/bible/translations'));
  const select = $('bible-translation');
  select.replaceChildren();
  (translations || []).forEach(translation => select.append(
    el('option', { value: translation.name, selected: translation.isDefault }, translation.name)));
}

// ---- Images and videos (Quelea's library) --------------------------------

let mediaKind = 'images';
const mediaThumbs = [];

async function loadMedia() {
  const kind = mediaKind;
  const files = await run(() => api.get('/library/' + kind));
  if (kind !== mediaKind) return;
  mediaThumbs.splice(0).forEach(url => URL.revokeObjectURL(url));
  const list = $('media-list');
  list.replaceChildren();
  $('media-empty').hidden = !files || files.length > 0;
  (files || []).forEach(file => {
    const image = el('img', { alt: '' });
    const field = { images: 'image', videos: 'video', documents: 'document' }[kind];
    list.append(el('li', { class: kind === 'images' ? '' : kind.slice(0, -1) },
      image,
      el('span', {}, file.name),
      el('button', { onclick: () => {
        // Quelea reads a whole presentation before adding it: say so.
        if (kind === 'documents') toast(t('media.opening', file.name));
        addToSchedule({ [field]: file.name });
      } }, t('media.add'))));
    // Thumbnails need the token, so they are fetched rather than linked.
    // Documents have none.
    if (kind === 'documents') return;
    api.blob('/library/' + kind + '/thumb.png?name=' + encodeURIComponent(file.name))
      .then(blob => { const url = URL.createObjectURL(blob); mediaThumbs.push(url); image.src = url; })
      .catch(() => { /* no thumbnail (yet) */ });
  });
}

function setMediaKind(kind) {
  mediaKind = kind;
  ['images', 'videos', 'documents'].forEach(name =>
    $('media-' + name).setAttribute('aria-selected', String(kind === name)));
  $('upload-input').accept = {
    images: 'image/*',
    videos: 'video/*',
    documents: '.pdf,.ppt,.pptx,application/pdf,application/vnd.ms-powerpoint,'
      + 'application/vnd.openxmlformats-officedocument.presentationml.presentation'
  }[kind];
  $('upload-label').textContent = t({ images: 'media.uploadImages', videos: 'media.uploadVideos',
    documents: 'media.uploadDocuments' }[kind]);
  loadMedia();
}

/** Upload one file with progress: fetch cannot report upload progress. */
function uploadFile(kind, file, onProgress) {
  return new Promise((resolve, reject) => {
    const xhr = new XMLHttpRequest();
    xhr.open('PUT', API + '/library/' + kind + '?name=' + encodeURIComponent(file.name));
    if (token) xhr.setRequestHeader('Authorization', 'Bearer ' + token);
    xhr.setRequestHeader('Content-Type', file.type || 'application/octet-stream');
    xhr.upload.onprogress = event => { if (event.lengthComputable) onProgress(event.loaded / event.total); };
    xhr.onload = () => {
      let body = null;
      try { body = JSON.parse(xhr.responseText); } catch (e) { /* not JSON */ }
      if (xhr.status === 200) resolve(body);
      else if (xhr.status >= 500) reject(new Error(t('error.uncertain')));
      else reject(new Error(body && body.error ? body.error.message : 'HTTP ' + xhr.status));
    };
    xhr.onerror = () => reject(new Error(t('error.uncertain')));
    xhr.send(file);
  });
}

function setupMedia() {
  $('media-images').onclick = () => setMediaKind('images');
  $('media-videos').onclick = () => setMediaKind('videos');
  $('media-documents').onclick = () => setMediaKind('documents');
  $('web-form').onsubmit = async event => {
    event.preventDefault();
    const url = $('web-url').value.trim();
    if (!url) return;
    // Quelea refuses file: and the like too; say why in the page's language.
    const scheme = /^([a-z][a-z0-9+.-]*):/i.exec(url);
    if (scheme && !/^https?$/i.test(scheme[1]) && !/^[^:]+:\d/.test(url)) {
      toast(t('web.invalid'));
      return;
    }
    await addToSchedule({ url });
    $('web-url').value = '';
  };
  $('upload-input').onchange = async () => {
    const files = Array.from($('upload-input').files);
    $('upload-input').value = '';
    const kind = mediaKind;
    const bar = $('upload-progress');
    for (const file of files) {
      bar.hidden = false;
      bar.querySelector('span').textContent = t('media.uploading', file.name);
      bar.querySelector('div').style.width = '0%';
      try {
        const saved = await uploadFile(kind, file, fraction => {
          bar.querySelector('div').style.width = Math.round(fraction * 100) + '%';
        });
        toast(t('media.uploaded', saved ? saved.name : file.name));
      } catch (e) {
        toast(t('media.uploadFailed', file.name) + ': ' + e.message);
      }
    }
    bar.hidden = true;
    if (kind === mediaKind) loadMedia();
  };
}

// ---- Themes tab --------------------------------------------------------

const thumbUrls = [];

async function loadThemes() {
  const themes = await run(() => api.get('/themes'));
  thumbUrls.splice(0).forEach(url => URL.revokeObjectURL(url));
  const list = $('themes');
  list.replaceChildren();
  (themes || []).forEach(theme => {
    const image = el('img', { alt: '' });
    list.append(el('li', { onclick: () => run(() => commandState(() => api.put('/live/theme', { name: theme.name }))
      .then(() => toast(t('theme.set')))) }, image, el('span', {}, theme.name)));
    // Images need the token, so they are fetched rather than linked.
    api.blob('/themes/thumb.png?name=' + encodeURIComponent(theme.name))
      .then(blob => { const url = URL.createObjectURL(blob); thumbUrls.push(url); image.src = url; })
      .catch(() => { /* no thumbnail */ });
  });
}

// ---- Pages and the drawer ----------------------------------------------
// Like the mobile app: the live view, the schedule in a drawer, and pages
// for adding, notices, images and videos, and themes with a back button.

const TAB_LOADERS = { 'add-bible': loadTranslations, notices: loadNotices, media: loadMedia, themes: loadThemes };
// Pages opened from the add menu go back to it; the others to the live view.
const PARENT_PAGE = { 'add-song': 'add', 'add-new-song': 'add', 'add-bible': 'add', 'add-web': 'add', media: 'add' };
const loadedTabs = new Set();
let currentPage = 'live';

function showTab(name) {
  currentPage = name;
  document.querySelectorAll('.tab').forEach(tab => { tab.hidden = tab.id !== 'tab-' + name; });
  const isLive = name === 'live';
  $('menu-button').hidden = !isLive;
  $('back-button').hidden = isLive;
  $('page-title').textContent = isLive ? t('app.title') : t('page.' + name);
  if (TAB_LOADERS[name] && !loadedTabs.has(name)) {
    loadedTabs.add(name);
    TAB_LOADERS[name]();
  }
  window.scrollTo(0, 0);
  if (isLive) scrollToCurrent();
}

function openDrawer() {
  $('drawer').classList.add('open');
  $('drawer').setAttribute('aria-hidden', 'false');
  $('scrim').hidden = false;
}

function closeDrawer() {
  $('drawer').classList.remove('open');
  $('drawer').setAttribute('aria-hidden', 'true');
  $('scrim').hidden = true;
}

function setupPages() {
  $('menu-button').onclick = openDrawer;
  $('scrim').onclick = closeDrawer;
  $('back-button').onclick = () => showTab(PARENT_PAGE[currentPage] || 'live');
  document.querySelectorAll('[data-page]').forEach(button => {
    button.onclick = () => {
      closeDrawer();
      showTab(button.dataset.page);
      if (button.dataset.kind) setMediaKind(button.dataset.kind);
    };
  });
  document.addEventListener('keydown', event => {
    if (event.key === 'Escape') { closeDrawer(); if (currentPage !== 'live') showTab(PARENT_PAGE[currentPage] || 'live'); }
  });
}

// ---- WebSocket ---------------------------------------------------------

function setConnection(state) {
  const dot = $('conn');
  dot.dataset.state = state;
  dot.title = t('conn.' + state);
  $('app-view').inert = state !== 'online';
  $('drawer').inert = state !== 'online';
}

function connect() {
  clearTimeout(reconnectTimer);
  if (!token) return;
  setConnection('connecting');
  const url = (location.protocol === 'https:' ? 'wss://' : 'ws://') + location.host + API + '/ws';
  const ws = new WebSocket(url);
  socket = ws;
  ws.onopen = () => {
    if (socket !== ws) return;
    ws.send(JSON.stringify({ type: 'auth', token }));
    // Browsers cannot send WebSocket pings, so the protocol has its own.
    pingTimer = setInterval(() => {
      ws.send(JSON.stringify({ type: 'ping' }));
      pongTimer = setTimeout(() => ws.close(), 10000);
    }, 20000);
  };
  ws.onmessage = event => {
    if (socket === ws) handleMessage(JSON.parse(event.data));
  };
  ws.onclose = event => {
    if (socket !== ws) return;
    clearInterval(pingTimer);
    clearTimeout(pongTimer);
    socket = null;
    setConnection('offline');
    if (event.code === 4401) {
      signedOut(t('error.revoked'));
      return;
    }
    reconnectTimer = setTimeout(connect, retryDelay);
    retryDelay = Math.min(retryDelay * 2, 8000);
  };
}

function handleMessage(message) {
  if (message.type === 'pong') {
    clearTimeout(pongTimer);
    return;
  }
  if (message.type === 'device.revoked') {
    signedOut(t('error.revoked'));
    return;
  }
  if (message.type === 'snapshot') {
    retryDelay = 500;
    setConnection('online');
    lastSeq = message.seq;
    liveEventVersion++;
    live = null;
    resetSchedule(message.data.scheduleRevision);
    resetNotices();
    applyState(message.data);
    loadSchedule();
    loadNotices();
    loadedTabs.forEach(name => TAB_LOADERS[name]());
    return;
  }
  if (typeof message.seq === 'number') {
    if (message.seq <= lastSeq) return;
    lastSeq = message.seq;
  }
  const data = message.data || {};
  switch (message.type) {
    case 'live.item':
      liveEventVersion++;
      if (live) {
        liveVersion++;
        live.itemId = data.itemId;
        live.title = data.title;
        live.itemType = data.itemType;
        live.sectionIndex = -1;
        live.canClear = data.canClear !== false;
        // live.media follows for an item that plays.
        live.media = null;
      }
      renderLive();
      expectedSectionsVersion = null;
      clearSections();
      loadSections();
      loadSchedule();
      break;
    case 'live.section':
      if (!live || live.itemId !== data.itemId) break;
      liveEventVersion++;
      liveVersion++;
      live.sectionIndex = data.index;
      if (sections && sections.itemId === data.itemId) markSection(data.index);
      else loadSections();
      break;
    case 'live.sections':
      if (!live || live.itemId !== data.itemId) break;
      liveEventVersion++;
      liveVersion++;
      expectedSectionsVersion = data.sectionsVersion;
      clearSections();
      loadSections();
      break;
    case 'live.media':
      if (live && live.itemId === data.itemId) {
        liveEventVersion++;
        live.media = data.media;
        renderLive();
        // Events carry no position, and a stopped or finished video has
        // jumped back to the start: read it.
        if (data.media && data.media.kind !== 'timer') refreshState().catch(() => {});
      }
      break;
    case 'live.screen':
      if (live) {
        liveEventVersion++;
        Object.assign(live, data);
      }
      renderLive();
      break;
    case 'recording':
      if (live) {
        liveEventVersion++;
        live.recording = data.recording;
      }
      break;
    case 'notices.changed':
      noticeSession.version++;
      notices = data.notices;
      renderNotices();
      loadNotices();
      break;
    case 'schedule.changed':
      scheduleSession.minRevision = Math.max(scheduleSession.minRevision, data.revision);
      scheduleSession.minRequest = scheduleSession.requested + 1;
      loadSchedule();
      break;
    default:
      // Unknown events from newer Quelea versions are ignored.
      break;
  }
}

// ---- Pairing -----------------------------------------------------------

function showPairing(message) {
  $('app-view').hidden = true;
  closeDrawer();
  ['menu-button', 'back-button', 'search-button', 'notices-button'].forEach(id => { $(id).hidden = true; });
  $('page-title').textContent = 'Quelea';
  $('pair-view').hidden = false;
  $('pair-error').textContent = message || '';
  $('live-title').textContent = '';
  setConnection('offline');
}

function showApp() {
  $('pair-view').hidden = true;
  $('app-view').hidden = false;
  $('search-button').hidden = false;
  $('notices-button').hidden = false;
  showTab('live');
  connect();
}

function signedOut(message) {
  saveToken(null);
  clearInterval(pingTimer);
  clearTimeout(pongTimer);
  clearTimeout(reconnectTimer);
  clearInterval(mediaPoll);
  pingTimer = pongTimer = reconnectTimer = mediaPoll = null;
  const ws = socket;
  socket = null;
  if (ws) ws.close();
  live = sections = null;
  resetSchedule();
  resetNotices();
  expectedSectionsVersion = null;
  sectionsRequest++;
  liveVersion++;
  liveEventVersion++;
  loadedTabs.clear();
  showPairing(message);
}

function setupPairing() {
  $('pair-name').value = t('pair.defaultName');
  $('pair-form').onsubmit = async event => {
    event.preventDefault();
    if (pairingBusy || pairRequest) return;
    const code = $('pair-code').value.trim();
    if (!code) {
      $('pair-error').textContent = t('pair.needSecret');
      return;
    }
    const body = { name: $('pair-name').value.trim() || t('pair.defaultName'), platform: 'web', code };
    pairingBusy = true;
    updatePairingControls();
    try {
      const paired = await request('POST', '/pair', body);
      saveToken(paired.token);
      $('pair-code').value = '';
      showApp();
    } catch (e) {
      $('pair-error').textContent = e.code === 'pairing_not_saved' ? t('pair.storageCodeError') : e.message;
    } finally {
      pairingBusy = false;
      updatePairingControls();
    }
  };
  setupPairRequest();
  $('unpair').onclick = async () => {
    closeDrawer();
    if (!confirm(t('more.unpairConfirm'))) return;
    const unpairedToken = token;
    const result = await run(() => api.del('/devices/me'));
    if (result && token === unpairedToken) signedOut('');
  };
}

// Ask to pair; someone allows it in Quelea.
let pairRequest = null;
let pairingBusy = false;

function updatePairingControls() {
  $('pair-ask').disabled = pairingBusy || !!pairRequest;
  $('pair-code').disabled = pairingBusy || !!pairRequest;
  $('pair-submit').disabled = pairingBusy || !!pairRequest;
  $('pair-ask-cancel').disabled = !!pairRequest && !!(pairRequest.checking || pairRequest.cancelling);
}

function setupPairRequest() {
  const waiting = $('pair-waiting');
  const stop = async (message, cancel, leaving = false) => {
    if (!pairRequest) return;
    const current = pairRequest;
    if (current.cancelling || (cancel && current.checking && !leaving)) return;
    if (cancel) {
      current.cancelRequested = true;
      current.cancelling = true;
      updatePairingControls();
      try {
        if (current.pollDone) await current.pollDone;
        if (current.claimedToken) {
          await request('DELETE', '/devices/me', undefined, false, current.claimedToken);
        } else {
          await request('DELETE', '/pair/requests/' + encodeURIComponent(current.id));
        }
      } catch (e) {
        current.cancelling = false;
        updatePairingControls();
        $('pair-error').textContent = e.code === 'revocation_not_saved' ? t('pair.cancelFailed') : e.message;
        return;
      }
    }
    if (pairRequest !== current) return;
    clearInterval(current.timer);
    pairRequest = null;
    waiting.hidden = true;
    $('pair-ask').hidden = false;
    updatePairingControls();
    if (message !== undefined) $('pair-error').textContent = message;
  };
  const show = () => { $('pair-waiting-text').textContent = t('pair.waiting').replace('$1', pairRequest.left); };
  $('pair-ask-cancel').onclick = () => stop('', true);
  $('pair-ask').onclick = async () => {
    if (pairingBusy || pairRequest) return;
    pairingBusy = true;
    updatePairingControls();
    $('pair-error').textContent = '';
    const body = { name: $('pair-name').value.trim() || t('pair.defaultName'), platform: 'web' };
    let created;
    try {
      created = await request('POST', '/pair/requests', body);
    } catch (e) {
      $('pair-error').textContent = e.code === 'busy' ? t('pair.busy') : e.code === 'locked' ? t('pair.locked') : e.message;
      pairingBusy = false;
      updatePairingControls();
      return;
    }
    pairRequest = { id: created.id, left: created.expiresIn, ticks: 0, checking: false };
    pairingBusy = false;
    updatePairingControls();
    $('pair-ask').hidden = true;
    waiting.hidden = false;
    show();
    pairRequest.timer = setInterval(async () => {
      const current = pairRequest;
      if (!current || current.cancelRequested) return;
      current.left = Math.max(0, current.left - 1);
      show();
      // Ask every other second.
      if (++current.ticks % 2 || current.checking) return;
      current.checking = true;
      current.pollDone = new Promise(resolve => { current.finishPoll = resolve; });
      updatePairingControls();
      try {
        const answer = await request('GET', '/pair/requests/' + encodeURIComponent(current.id));
        if (pairRequest !== current) return;
        if (current.cancelRequested) {
          if (answer.status === 'approved' && answer.device) current.claimedToken = answer.device.token;
          return;
        }
        if (answer.status === 'approved' && answer.device) {
          stop('');
          saveToken(answer.device.token);
          showApp();
        } else if (answer.status === 'denied') {
          stop(t('pair.denied'));
        } else if (answer.status === 'expired') {
          stop(t('pair.expired'));
        } else if (answer.status === 'storage_error') {
          stop(t('pair.storageError'));
        } else if (answer.status === 'cancel_failed') {
          current.cancelRequested = true;
          $('pair-error').textContent = t('pair.cancelFailed');
        }
      } catch (e) {
        // A dropped answer: ask again in a moment.
      } finally {
        current.checking = false;
        current.finishPoll();
        current.pollDone = null;
        updatePairingControls();
      }
    }, 1000);
  };
  window.addEventListener('pagehide', () => stop(undefined, true, true));
}

// ---- Start -------------------------------------------------------------

document.addEventListener('DOMContentLoaded', () => {
  applyTexts();
  setupPairing();
  setupLiveTab();
  setupAddTab();
  setupNotices();
  setupNewSong();
  setupMedia();
  setupPages();
  // Reconnect at once when a phone wakes up or the tab comes back.
  document.addEventListener('visibilitychange', () => {
    if (!document.hidden && token && !socket) connect();
  });
  if (token) showApp(); else showPairing();
});
