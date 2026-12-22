'use strict';

const find = selector => document.querySelector(selector);
const all = selector => Array.from(document.querySelectorAll(selector));
const stage = find('.stage');
const dialog = find('.film');
const video = dialog.querySelector('video');
const closeButton = dialog.querySelector('button');
const app = find('.app');
const languages = all('nav a');
const messages = all('[data-text]');
const choices = all('.choices button');
const menu = find('#languages');
const locale = find('#locale');
const translations = {
  zh: {
    ...Object.fromEntries(messages.map(node => [node.dataset.text, node.textContent])),
    title: document.title, description: find('meta[name="description"]').content,
    features: '试用功能', close: '关闭', next: '下一项', prev: '上一项', capture: '模拟拍照并对比',
    drag: '拖动参考图，或用方向键移动', week: '一 二 三 四 五 六 日', back: '回到今年',
    photo: '照片', empty: '选一张照片贴在这天', pin: '贴上', unpin: '取下',
    compareCopy: ['同一座山，\n两种天色。','拖动分界线，对照上一次的风景。'],
    overlayCopy: ['对准山顶，\n再拍一次。','调节旧照透明度，按下快门看对比。'],
    journalCopy: ['这一天，\n留一张。','选一天，贴上照片。点「往年今天」回看去年的同一天。'],
    editCopy: ['换张照片，\n参考图留着。','拖动参考小窗，从队列选下一张照片。'],
  },
  ja: {
    title: 'TagSprig · Android™ の写真整理アプリ', description: '河口湖での再撮影、写真カレンダー、編集用の小窓を体験。',
    get:'アプリを入手', preview:'Android 開発版デモ', watch:'映像を見る', before:'前回', after:'今回',
    place:'日本・河口湖', compare:'新旧を比較', overlay:'重ねて撮影', journal:'カレンダー', edit:'編集アシスト',
    opacity:'前の写真の不透明度', capture:'撮影をシミュレートして比較', stick:'写真を貼る', past:'過去のこの日',
    reference:'参考写真', queue:'編集待ち', drag:'参考写真をドラッグ、または矢印キーで移動',
    features:'機能を試す', prev:'前へ', next:'次へ', close:'閉じる', week:'月 火 水 木 金 土 日', back:'今年に戻る',
    photo:'写真', empty:'この日に写真を貼ってみよう', pin:'貼る', unpin:'外す',
    compareCopy:['同じ山、\n違う空。','境界線を動かして、前回の景色と見比べてみよう。'],
    overlayCopy:['山頂を重ねて\nもう一枚。','前の写真の濃さを調整し、シャッターを押して比較。'],
    journalCopy:['一日に、\n一枚を。','日付を選んで写真を貼ろう。「過去のこの日」で昨年の写真も。'],
    editCopy:['次の一枚も、\nお手本と。','小窓を動かして、次に編集する写真を選んでみよう。'],
    guide:'使い方（中国語）', license:'コードは MIT', credits:'クレジット', demo:'TagSprig · 開発版デモ', fallback:'再生をやり直す',
    version:'サンプル写真を使った開発版の操作体験です。写真カレンダーはソースからビルドすると使えます。再撮影と重ね撮りは Android の Debug 版限定です。',
    build:'開発版の導入方法（中国語）', requirements:'公開版 0.8.1 は編集用の小窓に対応しています。カレンダーと再撮影は未収録です。Android 11 以上が必要です。',
    download:'Android™ 版を入手 · 0.8.1',
  },
  en: {
    title:'TagSprig · Photo organizer for Android™', description:'Try a retake at Lake Kawaguchi, pin a photo to the calendar and edit with a floating reference.',
    get:'Get the app', preview:'Android development preview', watch:'Watch film', before:'Then', after:'Now',
    place:'Lake Kawaguchi, Japan', compare:'Compare', overlay:'Overlay', journal:'Calendar', edit:'Edit',
    opacity:'Original photo opacity', capture:'Simulate a shot and compare', stick:'Pin a photo', past:'On this day',
    reference:'Reference', queue:'Edit queue', drag:'Drag the reference photo or use the arrow keys',
    features:'Try a feature', prev:'Previous', next:'Next', close:'Close', week:'M T W T F S S', back:'This year',
    photo:'Photo', empty:'Pin a photo to this date', pin:'Pin', unpin:'Remove',
    compareCopy:['One peak.\nTwo skies.','Drag the line to see how the view has changed.'],
    overlayCopy:['Line it up.\nShoot again.','Fade the old photo in or out. Tap the shutter to compare.'],
    journalCopy:['One day.\nOne photo.','Pick a date and pin a photo. Try “On this day” to look back a year.'],
    editCopy:['Next shot.\nSame guide.','Drag the reference photo. Pick another shot from the queue.'],
    guide:'Guide (Chinese)', license:'Code under MIT', credits:'Credits', demo:'TagSprig · Development preview', fallback:'Retry playback',
    version:'This demo simulates the development build with sample photos. Build from source for the photo calendar. Retake and Overlay require the Android Debug build.',
    build:'Build instructions (Chinese)', requirements:'Version 0.8.1 includes the floating reference. Calendar and Retake are still in development. Requires Android 11 or later.',
    download:'Get for Android™ · 0.8.1',
  },
};

let text = translations.zh;
let language = 'zh';
const reduceMotion = matchMedia('(prefers-reduced-motion: reduce)');
const narrow = matchMedia('(max-width:760px)');
const split = find('.comparison input');
const opacity = find('#opacity');
const backdrop = find('.paper');
let frame;
function position(value, manual = false) {
  split.value = value;
  stage.style.setProperty('--split', split.value + '%');
  stage.classList.toggle('reverse', manual && value < 50);
  stage.classList.toggle('tight', Math.abs(value - 50) < 8);
  split.setAttribute('aria-valuetext', Math.round(split.value) + '%');
}
// A single sweep teaches the gesture. Stop as soon as the visitor takes over.
function reveal() {
  cancelAnimationFrame(frame);
  const end = narrow.matches ? 50 : 62;
  if (reduceMotion.matches || navigator.connection?.saveData) return position(end);
  const start = performance.now();
  function tick(now) {
    const t = Math.min(1, (now - start) / 2250);
    position(end + (narrow.matches ? 18 : 14) * Math.cos(t * 2.6 * Math.PI) * (1 - t) ** 1.3);
    if (t < 1) frame = requestAnimationFrame(tick);
  }
  frame = requestAnimationFrame(tick);
}
split.addEventListener('input', () => {
  cancelAnimationFrame(frame);
  position(split.value,true);
});
narrow.addEventListener('change', () => {
  cancelAnimationFrame(frame);
  position(narrow.matches ? 50 : 62);
  reference.style.removeProperty('left');
  reference.style.removeProperty('top');
});
split.addEventListener('pointerdown', e => {
  cancelAnimationFrame(frame);
  stage.classList.add('dragging');
  split.setPointerCapture(e.pointerId);
});
split.addEventListener('lostpointercapture', () => stage.classList.remove('dragging'));
opacity.addEventListener('input', () => {
  stage.style.setProperty('--alpha', opacity.value / 100);
  find('output').value = opacity.value + '%';
});
find('.shutter').onclick = () => {
  switchScene('compare');
  split.focus({preventScroll:true});
  if (!reduceMotion.matches) find('.landscape').animate([{opacity:0},{opacity:1}],240);
};

const urlFor = photo => 'showcase/' + photo + '.webp';
const photos = ['day','garden','river','path'];
const queue = ['garden','path','river'];
let activePhoto = queue[0];
function picture(name) {
  const img = new Image();
  img.src = urlFor(name);
  img.alt = '';
  return img;
}
function photoButtons(selector, names, choose) {
  return names.map(name => {
    const button = document.createElement('button');
    button.append(picture(name));
    button.onclick = () => choose(name);
    find(selector).append(button);
    return button;
  });
}
const queueButtons = photoButtons('.queue', queue, photo => {
  activePhoto = photo;
  updateQueue();
});
function updateQueue() {
  queueButtons.forEach((button,i) => {
    button.setAttribute('aria-label', text.photo + ' ' + (i + 1));
    button.setAttribute('aria-pressed', queue[i] === activePhoto);
  });
  if (stage.dataset.scene === 'edit') backdrop.src = urlFor(activePhoto);
}

// Local sample calendar. Dates refer to the same December shown in the film.
const entries = {2:'path',4:'lake',7:'cherry',11:'river',16:'garden',21:'dawn',25:'day'};
const previous = {2:'garden',4:'day',7:'path',11:'lake',16:'cherry',21:'river',25:'dawn'};
let day = 25;
let past = false;
const dates = Array.from({length:31}, (_,i) => {
  const button = document.createElement('button');
  button.onclick = () => { day = i+1; past = false; calendar(); };
  find('.dates').append(button);
  return button;
});
const stickers = photoButtons('.stickers', photos, photo => {
  if (entries[day] === photo) delete entries[day];
  else entries[day] = photo;
  past = false;
  calendar();
});
find('.past').onclick = () => { past = !past; calendar(); };
function calendar() {
  const date = (d, options) => new Date(2026,11,d).toLocaleDateString(document.documentElement.lang, options);
  const selected = (past ? previous : entries)[day];
  find('.month strong').textContent = date(day,{year:'numeric',month:'long'});
  find('.past').textContent = past ? text.back : text.past;
  find('.past').hidden = !previous[day];
  find('.memory img').hidden = !selected;
  if (selected) find('.memory img').src = urlFor(selected);
  find('.memory span').textContent = selected ?
    new Date(past ? 2025 : 2026,11,day).toLocaleDateString(document.documentElement.lang,{dateStyle:'long'}) : text.empty;
  find('.week').replaceChildren(...text.week.split(' ').map(label => {
    const span = document.createElement('span');
    span.textContent = label;
    return span;
  }));
  dates.forEach((button,i) => {
    const n = i+1;
    button.setAttribute('aria-pressed', day === n);
    button.setAttribute('aria-label', date(n,{month:'short', day:'numeric'}) + (entries[n] ? ' · ' + text.photo : ''));
    const number = document.createElement('span');
    number.textContent = n;
    button.replaceChildren(number);
    if (entries[n]) button.prepend(picture(entries[n]));
  });
  stickers.forEach((button,i) => {
    const pinned = photos[i] === entries[day];
    button.setAttribute('aria-pressed', pinned);
    button.setAttribute('aria-label', (pinned ? text.unpin : text.pin) + ' ' + (i+1));
  });
  if (stage.dataset.scene === 'journal') backdrop.src = urlFor(selected || 'path');
}

const reference = find('.reference');
let drag;
function moveReference(x,y) {
  const top = find('header').offsetHeight;
  const bottom = find('.queue').getBoundingClientRect().top - stage.getBoundingClientRect().top;
  const left = Math.max(6, Math.min(x,stage.clientWidth - reference.offsetWidth - 6));
  const yPos = Math.max(top, Math.min(y,bottom - reference.offsetHeight - 10));
  reference.style.left = left / stage.clientWidth * 100 + '%';
  reference.style.top = yPos / stage.clientHeight * 100 + '%';
}
reference.onpointerdown = e => {
  drag = {x:e.clientX-reference.offsetLeft, y:e.clientY-reference.offsetTop};
  reference.setPointerCapture(e.pointerId);
};
reference.onpointermove = e => {
  if (drag) moveReference(e.clientX-drag.x,e.clientY-drag.y);
};
reference.onlostpointercapture = () => { drag = null; };
reference.onkeydown = e => {
  const delta = {ArrowLeft:[-16,0],ArrowRight:[16,0],ArrowUp:[0,-16],ArrowDown:[0,16]}[e.key];
  if (!delta) return;
  e.preventDefault();
  moveReference(reference.offsetLeft+delta[0],reference.offsetTop+delta[1]);
};
window.addEventListener('resize', () => {
  if (stage.dataset.scene === 'edit') moveReference(reference.offsetLeft,reference.offsetTop);
});

const panels = {compare:'.comparison',overlay:'.camera',journal:'.calendar',edit:'.studio'};
function renderScene(name) {
  stage.dataset.scene = name;
  for (const [scene,selector] of Object.entries(panels)) find(selector).hidden = scene !== name;
  choices.forEach(button => button.setAttribute('aria-pressed', button.dataset.scene === name));
  const [heading,summary] = text[name+'Copy'];
  find('h1').textContent = heading;
  find('.summary').textContent = summary;
  find('.location').style.visibility = ['compare','overlay'].includes(name) ? '' : 'hidden';
  if (name === 'edit') {
    updateQueue();
    moveReference(reference.offsetLeft,reference.offsetTop);
  }
  if (name === 'journal') calendar();
  find('.brand').href = '#' + language;
}
function switchScene(name) {
  const previousScene = stage.dataset.scene;
  cancelAnimationFrame(frame);
  renderScene(name);
  if (name === 'compare') reveal();
  if (!reduceMotion.matches && previousScene !== name) {
    for (const el of [find('.intro'),find(panels[name])]) {
      const offset = el.matches('.intro') ? 'translateY(12px)' : 'none';
      el.animate([{opacity:0, transform:offset},{opacity:1,transform:'none'}],{duration:360,easing:'ease-out'});
    }
  }
  history.replaceState(null,'',pageHash());
}
function pageHash() {
  return '#' + language + (stage.dataset.scene === 'compare' ? '' : '/' + stage.dataset.scene);
}
choices.forEach(button => button.onclick = () => switchScene(button.dataset.scene));
all('.arrows button').forEach((arrow,i) => arrow.onclick = () => {
  const current = choices.findIndex(button => button.dataset.scene === stage.dataset.scene);
  choices[(current + (i ? 1 : -1) + choices.length) % choices.length].click();
});
function toggleMenu(open) {
  menu.hidden = !open;
  locale.setAttribute('aria-expanded',open);
}
locale.onclick = () => toggleMenu(menu.hidden);
document.addEventListener('click', e => { if (!e.target.closest('.language')) toggleMenu(false); });
document.addEventListener('keydown', e => {
  if (e.key === 'Escape' && !menu.hidden) { toggleMenu(false); locale.focus(); }
});
languages.forEach(link => link.onclick = e => {
  e.preventDefault();
  toggleMenu(false);
  language = link.hash.slice(1);
  history.replaceState(null,'',pageHash());
  localize();
  locale.focus({preventScroll:true});
});
find('.get').onclick = () => app.showModal();
app.querySelector('button').onclick = () => app.close();
app.onclick = e => { if (e.target === app && !app.matches(':hover')) app.close(); };
// In-memory cues also work when the page is opened directly from disk.
function createTracks() {
  if (typeof captions === 'undefined' || !video.addTextTrack || !window.VTTCue) return [];
  return languages.map((link, i) => {
    const track = video.addTextTrack('subtitles', link.textContent, link.lang);
    for (const row of captions) {
      // Leave a frame between captions so seeking to a chapter never shows two.
      track.addCue(new VTTCue(row[0], row[1] - 1 / 30, row[i + 2]));
    }
    return track;
  });
}
const tracks = createTracks();
const subtitle = dialog.querySelector('.subtitle');

// Leave the on-screen slider unobstructed. Fullscreen uses the native captions.
function showCaption() {
  const track = tracks.find(item => item.mode === 'hidden');
  subtitle.hidden = !track;
  subtitle.textContent = track?.activeCues?.[0]?.text ?? '';
}
function syncSubtitles() {
  const fullscreen = document.fullscreenElement === video || video.webkitDisplayingFullscreen;
  tracks.forEach((track, i) => {
    const active = i !== 0 && languages[i].lang === document.documentElement.lang;
    track.mode = active ? (fullscreen ? 'showing' : 'hidden') : 'disabled';
  });
  showCaption();
}
tracks.forEach(track => track.addEventListener('cuechange', showCaption));
document.addEventListener('fullscreenchange', syncSubtitles);
video.addEventListener('webkitbeginfullscreen', syncSubtitles);
video.addEventListener('webkitendfullscreen', syncSubtitles);

function localize() {
  const [page, arg, chapter] = location.hash.slice(1).split('/');
  const selected = languages.find(link => link.hash === '#' + (page === 'demo' ? arg : page)) || languages[0];
  language = selected.hash.slice(1);
  text = translations[language];
  document.documentElement.lang = selected.lang;
  document.title = text.title;
  find('meta[name="description"]').content = text.description;
  messages.forEach(node => { node.textContent = text[node.dataset.text]; });
  all('[data-label]').forEach(node => node.setAttribute('aria-label', text[node.dataset.label]));
  locale.querySelector('span').textContent = selected.textContent;
  languages.forEach(link => {
    if (link === selected) link.setAttribute('aria-current','true');
    else link.removeAttribute('aria-current');
  });
  all('[data-start]').forEach(link => {
    const start = link.dataset.start;
    link.hash = start === '0' && language === 'zh' ? 'demo' : 'demo/' + language + '/' + start;
  });
  syncSubtitles();
  if (page === 'demo') {
    renderScene(stage.dataset.scene);
    const entry = all('[data-start]').find(link => link.dataset.start === chapter);
    openPlayer(entry ? Number(entry.dataset.start) : 0);
  } else {
    if (dialog.open) dialog.close();
    renderScene(Object.hasOwn(panels,arg) ? arg : 'compare');
  }
}

const chapters = all('.chapters a');
video.addEventListener('timeupdate', () => {
  const current = chapters.filter(link => video.currentTime >= Number(link.dataset.start)-.5).pop();
  for (const link of chapters) {
    if (link === current && video.currentTime < 35) link.setAttribute('aria-current','true');
    else link.removeAttribute('aria-current');
  }
});

const retry = dialog.querySelector('.fallback');

async function openPlayer(start) {
  retry.hidden = true;
  if (!dialog.open) dialog.showModal();
  if (!video.src) {
    video.poster = 'media/revisit.jpg?v=6';
    video.preload = 'auto';
    video.src = 'media/TagSprig-revisit.mp4?v=6';
  }
  video.currentTime = start;
  try {
    await video.play();
  } catch (error) {
    if (error.name === 'AbortError' || !dialog.open) return;
    // A link from another site may not carry a gesture for playback with sound.
    if (error.name === 'NotAllowedError' && !video.muted) {
      video.muted = true;
      try {
        await video.play();
      } catch {
        // The native play button remains available if autoplay is disabled.
      }
    } else {
      retry.hidden = false;
    }
  }
}

document.querySelectorAll('[data-start]').forEach(link => {
  link.addEventListener('click', event => {
    if (event.ctrlKey || event.metaKey || event.shiftKey || event.altKey) return;
    event.preventDefault();
    // Preserve the click gesture for playback, and make the URL shareable.
    history[dialog.open ? 'replaceState' : 'pushState'](null, '', link.hash);
    openPlayer(Number(link.dataset.start));
  });
});
video.addEventListener('error', () => { retry.hidden = false; });
retry.addEventListener('click', () => {
  video.load();
  localize();
});
closeButton.addEventListener('click', () => dialog.close());
dialog.addEventListener('click', event => {
  if (event.target === dialog) dialog.close();
});
dialog.addEventListener('close', () => {
  video.pause();
  if (location.hash.startsWith('#demo')) {
    history.replaceState(null, '', pageHash());
  }
});

localize();
window.addEventListener('hashchange', localize);

if (stage.dataset.scene === 'compare' && !dialog.open) reveal();
