'use strict';

const dialog = document.querySelector('dialog');
const video = dialog.querySelector('video');
const closeButton = dialog.querySelector('button');
const screenshot = document.querySelector('.phone img');
const chapters = document.querySelector('.chapters');
const messages = document.querySelectorAll('[data-text]');
const languages = Array.from(document.querySelectorAll('nav a'));
const translations = {
  zh: {
    ...Object.fromEntries(Array.from(messages, node => [node.dataset.text, node.textContent])),
    title: document.title,
    alt: screenshot.alt,
    chapters: '演示片段',
    close: '关闭',
    play: '播放演示',
  },
  ja: {
    title: 'TagSprig · Android™ の写真整理アプリ',
    first: 'あの頃の写真と、',
    second: '今の景色。',
    summary: '写真をカレンダーに貼って、同じ構図でもう一度。\n編集するときは参考写真を小窓に。',
    download: 'Android™ 版を入手',
    watch: 'デモを見る',
    requirements: 'Android 11 以上 · 写真カレンダーと再撮影は開発版限定',
    alt: 'TagSprig の写真カレンダーに並ぶ河口湖の写真',
    chapters: 'デモのチャプター',
    journalTitle: '写真カレンダー',
    journal: '写真を貼って、撮影の通知を設定。',
    pastTitle: '過去のこの日',
    past: '同じ日の写真を見比べる。',
    overlayTitle: '重ねて撮影',
    overlay: '昔の写真の透明度を調整。',
    compareTitle: '新旧を比較',
    compare: '境界線を動かして比較。',
    editTitle: '編集アシスト',
    edit: 'お手本を残して次の写真へ。',
    guide: '使い方（中国語）',
    license: 'コードは MIT',
    credits: 'クレジット',
    demo: 'TagSprig · 開発版デモ',
    close: '閉じる',
    play: 'デモを再生',
    fallback: '再生をやり直す',
  },
  en: {
    title: 'TagSprig · Photo organizer for Android™',
    first: 'Same place.',
    second: 'A year later.',
    summary: 'Save a day, line up a new shot,\nand keep a reference in view as you edit.',
    download: 'Get for Android™',
    watch: 'Watch demo',
    requirements: 'Android 11+ · Calendar and Retake are in the demo build only',
    alt: 'Lake Kawaguchi on December 25 in the TagSprig photo calendar',
    chapters: 'Demo chapters',
    journalTitle: 'Photo calendar',
    journal: 'Add a photo and a reminder.',
    pastTitle: 'On this day',
    past: 'Look back at the same day.',
    overlayTitle: 'Overlay',
    overlay: 'Fade the old photo in or out.',
    compareTitle: 'Compare',
    compare: 'Slide to see what changed.',
    editTitle: 'Edit',
    edit: 'Switch shots, keep the reference.',
    guide: 'Guide (Chinese)',
    license: 'Code under MIT',
    credits: 'Credits',
    demo: 'TagSprig · Development preview',
    close: 'Close',
    play: 'Play demo',
    fallback: 'Retry playback',
  },
};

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
  const [page, language, chapter] = location.hash.slice(1).split('/');
  const name = page === 'demo' ? language : page;
  const selected = languages.find(link => link.hash === '#' + name) || languages[0];
  const text = translations[selected.hash.slice(1)];
  document.documentElement.lang = selected.lang;
  document.title = text.title;
  document.querySelector('meta[name="description"]').content = text.summary.replace('\n', selected.lang === 'en' ? ' ' : '');
  messages.forEach(node => { node.textContent = text[node.dataset.text]; });
  screenshot.alt = text.alt;
  chapters.setAttribute('aria-label', text.chapters);
  closeButton.setAttribute('aria-label', text.close);
  chapters.querySelectorAll('a').forEach(link => {
    link.title = text.play;
    link.setAttribute('aria-label', [text.play, link.querySelector('strong').textContent,
      link.querySelector('strong + span').textContent].join(' · '));
  });
  languages.forEach(link => {
    if (link === selected) link.setAttribute('aria-current', 'true');
    else link.removeAttribute('aria-current');
  });
  syncSubtitles();
  const locale = selected.hash.slice(1);
  document.querySelectorAll('[data-start]').forEach(link => {
    const start = link.dataset.start;
    link.hash = start === '0' && locale === 'zh' ? 'demo' : 'demo/' + locale + '/' + start;
  });

  if (page === 'demo') {
    const entry = Array.from(document.querySelectorAll('[data-start]'))
      .find(link => link.dataset.start === chapter);
    openPlayer(entry ? Number(entry.dataset.start) : 0);
  } else if (dialog.open) {
    dialog.close();
  }
}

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
    history.pushState(null, '', link.hash);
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
    history.replaceState(null, '', document.querySelector('nav [aria-current]').hash);
  }
});

localize();
window.addEventListener('hashchange', localize);
