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
    features: '试用功能', close: '关闭', expand: '展开整月', collapse: '收起为一周',
    drag: '拖动参考图，或用方向键移动', week: '一 二 三 四 五 六 日', back: '回到今年',
    photo: '照片', empty: '选一张照片贴在这天', pin: '贴上', unpin: '取下',
    journalCopy: ['这一天，\n留一张。','点日期贴照片，下滑展开整月。'],
    editCopy: ['换张照片，\n参考图留着。','拖动参考小窗，从队列选下一张照片。'],
  },
  ja: {
    title: 'TagSprig · Android™ の写真整理アプリ', description: 'カレンダーに写真を貼ったり、参考写真を見ながら編集したりできます。',
    get:'アプリを入手', preview:'Android 開発版デモ', archive:'過去の映像 · 6627f13',
    journal:'カレンダー', edit:'旧版の編集', stick:'写真を貼る', past:'過去のこの日',
    expand:'月表示に戻す', collapse:'週表示にする',
    reference:'参考写真', queue:'編集待ち', drag:'参考写真をドラッグ、または矢印キーで移動',
    features:'機能を試す', close:'閉じる', week:'月 火 水 木 金 土 日', back:'今年に戻る',
    photo:'写真', empty:'この日に写真を貼ってみよう', pin:'貼る', unpin:'外す',
    journalCopy:['一日に、\n一枚を。','日付を選んで写真を貼ろう。下にスワイプすると月表示に戻ります。'],
    editCopy:['次の一枚も、\nお手本と。','小窓を動かして、次に編集する写真を選んでみよう。'],
    guide:'使い方（中国語）', license:'コードは MIT', credits:'クレジット', demo:'旧版（6627f13）· 再撮影機能は終了しました', fallback:'再生をやり直す',
    version:'写真カレンダーと旧版の編集キューのデモです。選別と PC 同期はソースからビルドすると使えます。',
    build:'開発版の導入方法（中国語）', requirements:'公開版 0.8.1 は編集用の小窓に対応しています。カレンダーは未収録です。Android 11 以上が必要です。',
    download:'Android™ 版を入手 · 0.8.1',
  },
  en: {
    title:'TagSprig · Photo organizer for Android™', description:'Pin a photo to your calendar and edit with a floating reference.',
    get:'Get the app', preview:'Android development preview', archive:'Archive film · 6627f13',
    journal:'Calendar', edit:'Legacy edit', stick:'Pin a photo', past:'On this day',
    expand:'Show the full month', collapse:'Show one week',
    reference:'Reference', queue:'Edit queue', drag:'Drag the reference photo or use the arrow keys',
    features:'Try a feature', close:'Close', week:'M T W T F S S', back:'This year',
    photo:'Photo', empty:'Pin a photo to this date', pin:'Pin', unpin:'Remove',
    journalCopy:['One day.\nOne photo.','Pick a date and pin a photo. Swipe down on the week to see the full month.'],
    editCopy:['Next shot.\nSame guide.','Drag the reference photo. Pick another shot from the queue.'],
    guide:'Guide (Chinese)', license:'Code under MIT', credits:'Credits', demo:'Archive (6627f13) · Retake has been removed', fallback:'Retry playback',
    version:'This demo shows the calendar and an earlier editing workflow. Build from source for culling and PC sync.',
    build:'Build instructions (Chinese)', requirements:'Version 0.8.1 includes the floating reference. It does not include the calendar. Requires Android 11 or later.',
    download:'Get for Android™ · 0.8.1',
  },
};

let text = translations.zh;
let language = 'zh';
const reduceMotion = matchMedia('(prefers-reduced-motion: reduce)');
const narrow = matchMedia('(max-width:760px)');
const backdrop = find('.paper');
narrow.addEventListener('change', () => {
  reference.style.removeProperty('left');
  reference.style.removeProperty('top');
});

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
let compact = false;
const period = find('.period');
const fold = find('.fold');
fold.onclick = () => { compact = !compact; calendar(); };

// Only a vertical drag on the date grid changes views. Other touches scroll the page.
let swipe;
period.onpointerdown = e => {
  if (!e.isPrimary || e.button !== 0) { swipe = null; return; }
  swipe = {id:e.pointerId, x:e.clientX, y:e.clientY};
};
period.onpointermove = e => {
  if (swipe?.id === e.pointerId && Math.abs(e.clientY - swipe.y) > 10) {
    // Keep the drag when it leaves the grid, without activating the start date.
    period.setPointerCapture(e.pointerId);
  }
};
period.onpointercancel = () => { swipe = null; };
period.onpointerup = e => {
  if (swipe?.id !== e.pointerId) return;
  const dy = e.clientY - swipe.y;
  const dx = e.clientX - swipe.x;
  swipe = null;
  if (Math.abs(dy) < 24 || Math.abs(dy) < Math.abs(dx) * 1.4) return;
  if ((compact && dy > 0) || (!compact && dy < 0)) fold.click();
};

const dates = Array.from({length:31}, (_,i) => {
  const button = document.createElement('button');
  button.onclick = () => { day = i+1; compact = true; past = false; calendar(); };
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
  find('.calendar').classList.toggle('compact', compact);
  fold.setAttribute('aria-expanded', !compact);
  fold.setAttribute('aria-label', compact ? text.expand : text.collapse);
  // This example month starts on Tuesday. Keep the selected date in its weekday column.
  dates.forEach((button,i) => {
    const n = i+1;
    button.hidden = compact && Math.floor(n/7) !== Math.floor(day/7);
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

const panels = {journal:'.calendar',edit:'.studio'};
function renderScene(name) {
  stage.dataset.scene = name;
  for (const [scene,selector] of Object.entries(panels)) find(selector).hidden = scene !== name;
  choices.forEach(button => button.setAttribute('aria-pressed', button.dataset.scene === name));
  const [heading,summary] = text[name+'Copy'];
  find('h1').textContent = heading;
  find('.summary').textContent = summary;
  if (name === 'edit') {
    updateQueue();
    moveReference(reference.offsetLeft,reference.offsetTop);
  }
  if (name === 'journal') calendar();
  find('.brand').href = '#' + language;
}
function switchScene(name) {
  const previousScene = stage.dataset.scene;
  renderScene(name);
  if (!reduceMotion.matches && previousScene !== name) {
    for (const el of [find('.intro'),find(panels[name])]) {
      const offset = el.matches('.intro') ? 'translateY(12px)' : 'none';
      el.animate([{opacity:0, transform:offset},{opacity:1,transform:'none'}],{duration:360,easing:'ease-out'});
    }
  }
  history.replaceState(null,'',pageHash());
}
function pageHash() {
  return '#' + language + '/' + stage.dataset.scene;
}
choices.forEach(button => button.onclick = () => switchScene(button.dataset.scene));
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
    // Original chapter links remain valid for the archived cut.
    openPlayer([9,14,18,23,28].includes(Number(chapter)) ? Number(chapter) : 0);
  } else {
    if (dialog.open) dialog.close();
    renderScene(Object.hasOwn(panels,arg) ? arg : 'journal');
  }
}

const chapters = all('.chapters a');
video.addEventListener('timeupdate', () => {
  const current = chapters.filter(link => video.currentTime >= Number(link.dataset.start)-.5).pop();
  for (const link of chapters) {
    if (link === current && (video.currentTime < 18 || video.currentTime >= 27.5 && video.currentTime < 35)) link.setAttribute('aria-current','true');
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
