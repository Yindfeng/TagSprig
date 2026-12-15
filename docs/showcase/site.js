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
    first: 'すぐに見つけて、',
    second: '見比べながら編集。',
    summary: 'スマホの写真を一覧で確認。\n編集アプリにお手本の写真を重ねて表示。',
    download: 'Android™ 版を入手',
    watch: 'デモを見る',
    requirements: 'Android 11 以上 · 動画は開発版（中国語）',
    alt: 'TagSprig の写真一覧に並ぶ花畑、滝、湖畔の紅葉、氷河湖',
    chapters: 'デモのチャプター',
    searchTitle: '写真一覧',
    search: '縦も横も構図をそのままに。',
    editTitle: '写真を見比べる',
    edit: '小窓を好きな位置へ。',
    privateTitle: 'サイドパネル',
    private: 'お手本を残して次の写真へ。',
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
    first: 'Find it faster.',
    second: 'Edit side by side.',
    summary: 'Browse your photos.\nKeep a reference in view as you edit.',
    download: 'Get for Android™',
    watch: 'Watch demo',
    requirements: 'Android 11+ · Video shows a development build in Chinese',
    alt: 'TagSprig gallery with a wildflower meadow, waterfall, autumn trees and glacial lake',
    chapters: 'Demo chapters',
    searchTitle: 'Browse photos',
    search: 'Keep each photo’s proportions.',
    editTitle: 'Pin a reference',
    edit: 'Move the floating window.',
    privateTitle: 'Side drawer',
    private: 'Pick the next shot, keep the reference.',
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
  languages.forEach((link, i) => {
    if (link === selected) link.setAttribute('aria-current', 'true');
    else link.removeAttribute('aria-current');
    if (tracks[i]) tracks[i].mode = link === selected && i !== 0 ? 'showing' : 'disabled';
  });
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
    video.poster = 'media/demo-cover.jpg?v=4';
    video.preload = 'auto';
    video.src = 'media/TagSprig-demo.mp4?v=4';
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
