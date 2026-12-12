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
    summary: '中国語でスマホの写真を検索。\n編集アプリにお手本の写真を重ねて表示。',
    download: 'Android™ 版を入手',
    watch: 'デモを見る',
    requirements: 'Android 11 以上 · アプリは中国語表示',
    alt: 'TagSprig の写真一覧に並ぶ花畑、滝、湖畔の紅葉、氷河湖',
    chapters: 'デモのチャプター',
    searchTitle: '中国語で検索',
    search: '「瀑布」（滝）で写真を検索。',
    editTitle: '写真を見比べる',
    edit: 'お手本を残して次の写真へ。',
    privateTitle: '端末内で処理',
    private: 'オフラインでも検索可能。',
    guide: '使い方（中国語）',
    license: 'コードは MIT',
    credits: 'クレジット',
    demo: 'TagSprig のデモ',
    close: '閉じる',
    play: 'デモを再生',
    fallback: '再生をやり直す',
  },
  en: {
    title: 'TagSprig · Photo organizer for Android™',
    first: 'Find it faster.',
    second: 'Edit side by side.',
    summary: 'Search your photos in Chinese.\nKeep a reference in view as you edit.',
    download: 'Get for Android™',
    watch: 'Watch demo',
    requirements: 'Android 11+ · App interface in Chinese',
    alt: 'TagSprig gallery with a wildflower meadow, waterfall, autumn trees and glacial lake',
    chapters: 'Demo chapters',
    searchTitle: 'Search in Chinese',
    search: 'Try “瀑布” for waterfalls.',
    editTitle: 'Pin a reference',
    edit: 'Switch shots, keep the reference.',
    privateTitle: 'On-device search',
    private: 'Works offline. No uploads.',
    guide: 'Guide (Chinese)',
    license: 'Code under MIT',
    credits: 'Credits',
    demo: 'TagSprig demo',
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
    if (tracks[i]) tracks[i].mode = link === selected ? 'showing' : 'disabled';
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
    video.poster = 'media/demo-cover.jpg';
    video.preload = 'auto';
    video.src = 'media/TagSprig-demo.mp4';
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
