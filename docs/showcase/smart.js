// Demo rules match public photo metadata only. No model or personal library is loaded.
(() => {
  'use strict';
  const { S, photos } = window;
  const t = (...args) => S.t(...args);
  const icon = name => S.icon(name, 19);
  const title = p => t(...p.title);
  const albums = document.getElementById('albums');
  const search = document.getElementById('search');
  const el = (tag, cls, text) => {
    const node = document.createElement(tag);
    if (cls) node.className = cls;
    if (text != null) node.textContent = text;
    return node;
  };
  function picture(p) {
    const image = el('img');
    image.src = p.src;
    image.alt = title(p);
    image.draggable = false;
    image.loading = 'lazy';
    image.decoding = 'async';
    return image;
  }
  function action(caption, cls, fn, glyph) {
    const button = el('button', cls);
    button.type = 'button';
    if (glyph) button.innerHTML = icon(glyph);
    if (caption) button.append(caption);
    button.onclick = fn;
    return button;
  }
  function glyphButton(glyph, caption, fn) {
    const button = action('', 'sm-glyph', fn, glyph);
    button.setAttribute('aria-label', caption);
    button.title = caption;
    return button;
  }
  function choices(label, items, value, choose) {
    const select = el('select');
    select.setAttribute('aria-label', label);
    for (const [id, name] of Object.entries(items)) select.add(new Option(name, id));
    select.value = value;
    select.onchange = () => choose(select.value);
    return select;
  }
  function input(label, value, change, type = 'text') {
    const field = el('input');
    field.type = type;
    field.autocomplete = 'off';
    field.maxLength = 80;
    field.setAttribute('aria-label', label);
    field.value = value;
    field.oninput = () => change(field.value);
    return field;
  }
  const count = n => t(n + ' 张', n + (n === 1 ? ' photo' : ' photos'), n + ' 枚');
  const clean = v => String(v).normalize('NFKC').trim().toLowerCase();
  const dates = photos.map(p => p.date).sort();
  const extension = p => p.name.split('.').pop().toLowerCase().replace(/^jpeg$/, 'jpg');
  const formats = [...new Set(photos.map(extension))];
  const fields = () => ({
    kind:t('画面内容','Subject','被写体'), name:t('文件名','File name','ファイル名'),
    path:t('文件夹路径','Folder path','フォルダーのパス'), text:t('图片文字','Text in photo','画像内の文字'),
    shot:t('屏幕截图','Screenshot','スクリーンショット'), date:t('拍摄日期','Date taken','撮影日'),
    format:t('图片格式','Format','形式'), shape:t('画幅','Orientation','向き'),
  });
  const options = () => ({
    kind:{landscape:t('风景','Scenery','風景'),animal:t('动物','Animals','動物'),people:t('人物','People','人物'),food:t('美食','Food','食べ物')},
    shape:{wide:t('横向','Horizontal','横長'),tall:t('竖向','Vertical','縦長'),square:t('方形','Square','正方形')},
    shot:{yes:t('是','Yes','はい'),no:t('否','No','いいえ')},
    format:Object.fromEntries(formats.map(fmt => [fmt,fmt.toUpperCase()])),
  });
  const rule = (field, value) => ({
    field, value:value ?? Object.keys(options()[field] || {})[0] ?? (field === 'date' ? dates[0] : ''),
    until:dates[dates.length-1], exclude:false,
  });
  function test(photo, {field,value,until}) {
    if (field === 'date') return value <= photo.date && photo.date <= until;
    if (field === 'shape') return value === (photo.w === photo.h ? 'square' : photo.w > photo.h ? 'wide' : 'tall');
    if (field === 'format') return value === extension(photo);
    if (field === 'shot') return (value === 'yes') === (photo.kind === 'screenshot');
    if (field === 'kind') return photo.kind === value;
    const normalize = term => field === 'text' ? clean(term).replace(/\s/g,'') : clean(term);
    const haystack = normalize(photo[field] || '');
    return value.split(/[,，、|｜;；]/).some(word => normalize(word) && haystack.includes(normalize(word)));
  }
  const records = [];
  const blank = () => ({name:'', any:false, rules:[rule('kind')]});
  let editing = -1, draft = blank(), results = [], saved = false;
  function matches({rules,any}) {
    const include = rules.filter(r => !r.exclude);
    return photos.filter(p => rules.length && !rules.some(r => r.exclude && test(p,r)) &&
      (!include.length || (any ? include.some(r => test(p,r)) : include.every(r => test(p,r)))));
  }
  function publish() {
    S.albums = records.map(rec => ({name:rec.name, photos:matches(rec)}));
    window.dispatchEvent(new Event('sprigalbums'));
  }

  let sleeve, wall, status, form, rows, save, tabs;
  let flights = [];
  // Original tiles stay in place. Only temporary paper prints fly into the sleeve.
  function fillSleeve(animate) {
    flights.forEach(node => node.remove());
    flights = [];
    const layer = sleeve.querySelector('.sm-prints');
    layer.replaceChildren(...results.slice(0,3).map(picture));
    sleeve.querySelector('strong').textContent = draft.name.trim() || t('新相册','New album','新規アルバム');
    sleeve.querySelector('small').textContent = count(results.length);
    sleeve.querySelector('.sm-robin').hidden = !saved;
    sleeve.disabled = !results.length;
    sleeve.setAttribute('aria-label', t('查看匹配照片','View matches','一致した写真を見る') + ' · ' + count(results.length));
    if (!animate || !S.motion || !results.length) return;
    const target = layer.getBoundingClientRect();
    for (const [i,item] of [...wall.querySelectorAll('.sm-match')].slice(0,6).entries()) {
      const bounds = item.getBoundingClientRect();
      const print = item.cloneNode(true);
      print.tabIndex = -1;
      print.setAttribute('aria-hidden','true');
      print.className = 'sm-flying';
      print.style.cssText = `left:${item.offsetLeft}px;top:${item.offsetTop}px;width:${item.offsetWidth}px;height:${item.offsetHeight}px`;
      wall.append(print);
      flights.push(print);
      const dx = target.left + target.width/2 - bounds.left - bounds.width/2;
      const dy = target.top + target.height/2 - bounds.top - bounds.height/2;
      const flight = print.animate([
        {opacity:0, transform:'translate(0,0) scale(.95)'},
        {offset:.18,opacity:1},
        {offset:.52,opacity:1,transform:`translate(${dx*.6 + 28}px,${dy*.32-16}px) scale(1.16) rotate(${(i%3-1)*11}deg)`},
        {opacity:0,transform:`translate(${dx}px,${dy}px) scale(.64)`},
      ],{duration:780,delay:i*54,easing:'cubic-bezier(.34,.08,.21,1)',fill:'both'});
      flight.onfinish = () => print.remove();
    }
  }
  function refresh(animate = false) {
    const invalid = !draft.rules.length || draft.rules.some(r => !r.value.trim() ||
      (r.field === 'date' && (!r.until || r.value > r.until)));
    results = invalid ? [] : matches(draft);
    const matched = new Set(results);
    // Keep a varied wall. Ensure at least one matching sample is always represented.
    const tiles = [...wall.querySelectorAll('.sm-tile')];
    const subset = photos.slice(0,tiles.length);
    if (results.length && !subset.some(p => matched.has(p))) subset[0] = results[0];
    tiles.forEach((button,i) => {
      const p = subset[i];
      if (button.dataset.id !== p.id) {
        button.dataset.id = p.id;
        button.replaceChildren(picture(p));
        button.onclick = () => S.open(p, photos);
      }
      button.classList.toggle('sm-match',matched.has(p));
    });
    status.textContent = invalid ? t('请补全条件','Complete the rules','条件を入力してください') :
      t('匹配 ','Matched · ','一致 · ') + count(results.length);
    save.disabled = invalid;
    fillSleeve(animate);
  }
  function change() {
    saved = false;
    refresh(true);
  }
  function renderRules() {
    rows.replaceChildren();
    draft.rules.forEach((r,index) => {
      const line = el('div','sm-rule');
      const toggle = action(r.exclude ? t('排除','Exclude','除外') : t('包含','Include','含む'), 'sm-polarity', () => {
        r.exclude = !r.exclude;
        renderRules();
        rows.children[index].firstChild.focus({preventScroll:true});
        change();
      });
      toggle.setAttribute('aria-pressed',r.exclude);
      const field = choices(t('条件','Rule','条件')+' '+(index+1),fields(),r.field,value => {
        draft.rules[index] = {...rule(value),exclude:r.exclude};
        renderRules();
        rows.children[index].querySelector('.sm-value').focus({preventScroll:true});
        change();
      });
      const remove = glyphButton('close',t('删除条件','Remove rule','条件を削除')+' '+(index+1), () => {
        draft.rules.splice(index,1);
        renderRules();
        change();
        (rows.children[index]?.lastChild || form.querySelector('.sm-add')).focus({preventScroll:true});
      });
      line.append(toggle,field);
      const set = val => { r.value = val; change(); };
      const label = fields()[r.field];
      if (r.field === 'date') {
        const from = input(t('开始日期','From','開始日'),r.value,set,'date');
        const to = input(t('结束日期','To','終了日'),r.until,val => {r.until=val;change();},'date');
        from.className = 'sm-value';
        const range = el('div','sm-range');
        range.append(from,to);
        line.append(range);
      } else {
        const items = options()[r.field];
        const value = items ? choices(label,items,r.value,set) : input(label,r.value,set);
        if (!items) {
          const sample = photos.find(p => p[r.field]);
          value.placeholder = r.field === 'name' ? sample.name.split('.')[0] : sample?.[r.field] || label;
          value.title = t('用逗号分隔多个词','Separate terms with commas','複数の語はカンマ区切り');
          value.setAttribute('list','sm-' + r.field);
        }
        value.className = 'sm-value';
        line.append(value);
      }
      line.append(remove);
      rows.append(line);
    });
  }
  function selectAlbum(i, jump = false) {
    editing = i;
    draft = records[i] ? JSON.parse(JSON.stringify(records[i])) : blank();
    saved = editing >= 0;
    renderAlbum();
    if (jump) S.go('albums');
    if (editing < 0) form.elements.albumName.focus({preventScroll:true});
    else fillSleeve(true);
  }
  S.newAlbum = () => selectAlbum(-1,true);
  S.editAlbum = i => selectAlbum(i,true);
  function renderTabs() {
    tabs.replaceChildren();
    records.forEach(({name},i) => {
      const tab = action(name,'',() => selectAlbum(i), 'album');
      tab.setAttribute('aria-pressed',i===editing);
      tabs.append(tab);
    });
    if (records.length) tabs.append(action(t('新建相册','New album','新規作成'),'',() => selectAlbum(-1),'plus'));
  }
  function renderAlbum() {
    albums.innerHTML = `
      <div class="sm-layout">
        <div class="sm-intro">
          <p class="kicker">03 / 07　${t('智能相册','Smart albums','スマートアルバム')}</p>
          <h2>${t('一张照片，<br>不止一本相册。','One photo.<br>Many albums.','一枚の写真を、<br>いくつもの場所へ。')}</h2>
          <p class="sm-note">${t('只保存规则。照片留在原处，也可以出现在多个相册里。','Only rules are saved. The same original can belong to many albums without moving or copying it.','保存するのはルールだけ。元の写真を移動も複製もせず、複数のアルバムに表示できます。')}</p>
        </div>
        <div class="sm-art">
          <div class="sm-wall"></div>
          <button type="button" class="sm-sleeve"><span class="sm-prints"></span>
            <span class="sm-cover">${icon('album')}<strong></strong><small></small></span>
            <img class="sm-robin" src="showcase/bird.webp" alt="" loading="lazy">
          </button>
        </div>
        <div class="sm-controls">
          <div class="sm-tabs"></div>
          <form autocomplete="off" novalidate>
            <div class="sm-name"></div>
            <div class="sm-rules"></div>
            <div class="sm-tools"></div>
            <div class="sm-save"><span role="status"></span></div>
          </form>
          <p class="sm-foot">${t('网页按样片资料预览。客户端识别旧图需手动开启。','Preview uses sample metadata. Start recognition manually for existing photos in the app.','サンプル情報によるプレビューです。アプリで既存写真の認識を始めるには手動操作が必要です。')}</p>
        </div>
      </div>`;
    wall = albums.querySelector('.sm-wall');
    for (let i=0; i<Math.min(10,photos.length); i++) wall.append(action('','sm-tile'));
    sleeve = albums.querySelector('.sm-sleeve');
    sleeve.onclick = () => {if (results.length) S.open(results[0],results);};
    form = albums.querySelector('form');
    for (const field of ['name','path','text']) {
      const list = el('datalist');
      list.id = 'sm-' + field;
      const values = new Set(photos.map(p => p[field]).filter(Boolean));
      for (const val of values) list.append(new Option(val,val));
      form.append(list);
    }
    tabs = albums.querySelector('.sm-tabs');
    rows = form.querySelector('.sm-rules');
    status = form.querySelector('[role=status]');
    const label = t('相册名称','Album name','アルバム名');
    const name = input(label,draft.name,value => {
      draft.name = value;
      saved = false;
      if (name.hasAttribute('aria-invalid')) {
        name.removeAttribute('aria-invalid');
        refresh();
      } else {
        sleeve.querySelector('strong').textContent = value.trim() || t('新相册','New album','新規アルバム');
        sleeve.querySelector('.sm-robin').hidden = true;
      }
    });
    name.name = 'albumName';
    name.placeholder = label;
    name.maxLength = 40;
    name.required = true;
    const mode = choices(t('组合条件','Match rules','条件の組み合わせ'),
      {all:t('全部满足','Match all','すべて一致'),any:t('任一满足','Match any','いずれか一致')},
      draft.any ? 'any' : 'all', value => {draft.any = value === 'any'; change();});
    form.querySelector('.sm-name').append(name, mode);
    const add = action(t('添加条件','Add rule','条件を追加'),'sm-add',() => {
      const set = new Set(draft.rules.map(r => r.field));
      draft.rules.push(rule(['shape','kind','format','date'].find(f => !set.has(f)) || 'name'));
      renderRules();
      rows.lastChild.querySelector('select').focus({preventScroll:true});
      change();
    },'plus');
    const tools = form.querySelector('.sm-tools');
    tools.append(add);
    if (editing >= 0) tools.append(action(t('删除相册','Delete album','アルバムを削除'),'sm-delete',() => {
      records.splice(editing,1);
      publish();
      selectAlbum(-1);
    },'trash'));
    save = action(editing < 0 ? t('创建相册','Create album','作成') : t('保存修改','Save changes','保存'),'btn');
    save.type = 'submit';
    form.querySelector('.sm-save').append(save);
    form.onsubmit = e => {
      e.preventDefault();
      if (!draft.name.trim()) {
        name.value = draft.name = '';
        name.setAttribute('aria-invalid','true');
        status.textContent = t('请输入相册名称','Name your album','アルバム名を入力');
        name.focus();
        return;
      }
      if (editing < 0) editing = records.length;
      records[editing] = JSON.parse(JSON.stringify(draft));
      publish();
      selectAlbum(editing);
      save.focus({preventScroll:true});
    };
    renderTabs();
    renderRules();
    refresh();
  }


  // Search uses curated keywords for text, intersecting tags for photo similarity.
  const examples = [
    ['海边的日落','Sunset by the sea','海辺の夕日'],
    ['一只猫','A cat','猫'],
    ['春天的樱花','Spring blossoms','春の桜'],
    ['雪山','Snowy peaks','雪山'],
    ['咖啡','Coffee','コーヒー'],
  ];
  const hints = ['海边 日落','猫','樱花','雪山','咖啡'];
  const terms = p => clean(p.tags).split(/[\s,、]+/).filter(Boolean);
  const keywords = new Set(photos.flatMap(terms));
  const searchable = photos.map(p => ({
    p, words:new Set(terms(p)), haystack:clean([...p.title,p.tags,p.text,p.name].join(' ')),
  }));
  function scoreQuery(value, reference) {
    if (reference) {
      const referenceTags = terms(reference);
      return searchable.filter(item => item.p !== reference).map(({words,p}) => ({
        p, score:referenceTags.filter(word => words.has(word)).length / Math.sqrt(words.size * referenceTags.length),
      }));
    }
    const preset = examples.findIndex(row => row.some(term => clean(term) === clean(value)));
    const q = preset < 0 ? clean(value) : hints[preset];
    const tokens = q.split(/[\s,，。]+/).filter(Boolean);
    const parts = preset >= 0 || keywords.has(q) ? [] :
      [...keywords].filter(word => !/^[a-z0-9]+$/.test(word) && q.includes(word));
    const words = [...new Set([...tokens,...parts])].filter(word => !['a','the','on','of','by','and','at','in'].includes(word));
    return searchable.map(({words:tags,haystack,p}) => ({
      p, score:words.reduce((n,word) => n + (tags.has(word) ? 3 : haystack.includes(word) ? 1 : 0),0),
    }));
  }
  S.scoreQuery = scoreQuery;
  let query = '', source = null, center = 0;
  let wallTiles, field, hint, thumb, clear, prev, next, picker;
  function updateWall() {
    const filtered = !!(source || query.trim());
    const ranked = filtered
      ? scoreQuery(query,source).filter(item => item.score > 0).sort((a,b) => b.score - a.score).map(item => item.p)
      : photos.slice();
    if (center >= ranked.length) center = 0;
    const focus = ranked[center];
    const others = ranked.slice(center).concat(ranked.slice(0,center));
    const order = others.concat(photos.filter(p => !ranked.includes(p)));
    // The same DOM prints travel around the curve, so CSS can reverse an in-flight search.
    wallTiles.forEach((button,i) => {
      const index = order.indexOf(photos[i]);
      const distance = Math.ceil(index/2);
      const side = index % 2 ? -1 : 1;
      const dim = index >= ranked.length;
      button.classList.toggle('sm-dim',dim);
      button.classList.toggle('sm-lead',!dim && !distance);
      button.tabIndex = distance === 0 && !dim ? 0 : -1;
      button.disabled = dim || distance > 4;
      button.setAttribute('aria-hidden',distance > 4);
      button.style.setProperty('--place',side * distance);
      button.style.setProperty('--distance',distance);
      button.style.zIndex = 12 - Math.min(distance,11);
      button.onclick = () => S.open(photos[i], ranked);
    });
    prev.disabled = next.disabled = ranked.length < 2;
    const turn = delta => {
      center = (center + delta + ranked.length) % ranked.length;
      updateWall();
    };
    prev.onclick = () => turn(-1);
    next.onclick = () => turn(1);
    thumb.replaceChildren();
    if (source) thumb.append(picture(source));
    clear.hidden = !filtered;
    for (const [i,button] of [...search.querySelectorAll('.sm-examples button')].entries())
      button.setAttribute('aria-pressed',examples[i].includes(query));
    hint.textContent = focus ? title(focus) + '　' + (center+1) + ' / ' + ranked.length :
      t('没有匹配的样片，试试「雪山」','No sample matches. Try “Snowy peaks”.','該当する写真がありません。「雪山」をお試しください。');
  }
  function renderSearch() {
    search.innerHTML = `
      <div class="sm-center">
        <p class="kicker">04 / 07　${t('智能查找','Smart search','スマート検索')}</p>
        <h2>${t('记得画面，就能找到。','Find it by what you remember.','覚えている景色から探す。')}</h2>
        <div role="search" class="sm-query"></div>
        <div class="sm-examples"></div>
      </div>
      <div class="sm-arc"></div>
      <div class="sm-caption"></div>
      <div class="sm-explain">
        <p>${t('网页仅匹配样片标签，不运行识别模型。','Web demo uses sample tags only. No model runs here.','ウェブ版はサンプルのタグのみで検索します。認識モデルは使いません。')}</p>
        <details>
          <summary>${t('客户端如何查找？','How does the app search?','アプリの検索方法')}</summary>
          <p>${t('基础筛选可在本机识别画面类别和图片文字。另装约 191 MB 的增强包后，可用中文描述或参考图在本机查找相似照片。','Basic filters recognize subjects and text on your device. The optional 191 MB model finds similar photos locally from a Chinese description or reference image.','基本フィルターは端末内で被写体や画像内の文字を認識します。約 191 MB の追加モデルを入れると、中国語の説明や参考写真から端末内で類似写真を探せます。')}</p>
        </details>
      </div>
      <dialog class="sm-picker" aria-labelledby="sm-pick-label"><div><strong id="sm-pick-label">${t('选一张参考照片','Pick a reference photo','参考写真を選択')}</strong></div><div></div></dialog>`;
    const bar = search.querySelector('.sm-query');
    bar.innerHTML = icon('search');
    thumb = el('span');
    const placeholder = t('搜索照片','Search photos','写真を検索');
    field = input(placeholder,query,value => {
      source = null;
      field.placeholder = placeholder;
      query = value;
      center = 0;
      updateWall();
    },'search');
    field.placeholder = source ? t('查找相似照片','Similar photos','似た写真を探す') : placeholder;
    field.onkeydown = e => {
      if (e.key === 'Enter' && !e.isComposing) {e.preventDefault();field.blur();}
    };
    clear = glyphButton('close',t('清除搜索','Clear search','検索をクリア'),() => {
      source = null;
      query = field.value = '';
      field.placeholder = placeholder;
      center = 0;
      updateWall();
      field.focus({preventScroll:true});
    });
    picker = search.querySelector('dialog');
    const pick = action(t('以图查找','By photo','画像検索'),'sm-pick',() => picker.showModal(),'image');
    bar.append(thumb,field,clear,pick);
    picker.firstChild.append(glyphButton('close',t('关闭','Close','閉じる'),() => picker.close()));
    picker.onclick = e => { if (e.target === picker) picker.close(); };
    photos.forEach(p => {
      const option = action('','',() => {
        source = p;
        center = 0;
        query = field.value = '';
        field.placeholder = t('查找相似照片','Similar photos','似た写真を探す');
        picker.close();
        updateWall();
      });
      option.append(picture(p));
      picker.lastChild.append(option);
    });
    for (const row of examples) {
      const sample = action(t(...row),'',() => {
        source = null;
        center = 0;
        field.placeholder = placeholder;
        query = field.value = t(...row);
        updateWall();
      });
      search.querySelector('.sm-examples').append(sample);
    }
    const arc = search.querySelector('.sm-arc');
    wallTiles = photos.map(p => {
      const item = action('','sm-print');
      item.append(picture(p));
      arc.append(item);
      return item;
    });
    hint = el('span');
    hint.setAttribute('role','status');
    prev = glyphButton('left',t('上一张','Previous photo','前の写真'));
    next = glyphButton('right',t('下一张','Next photo','次の写真'));
    search.querySelector('.sm-caption').append(prev,hint,next);
    updateWall();
  }
  function translate() {
    const detailsOpen = search.querySelector('details')?.open;
    const preset = examples.find(row => row.includes(query));
    if (preset) query = t(...preset);
    renderAlbum();
    renderSearch();
    if (detailsOpen) search.querySelector('details').open = true;
  }
  window.addEventListener('spriglang',translate);
  S.albums = [];
  translate();
})();
