(() => {
  'use strict';
  const {S, photos} = window;
  const journal = document.getElementById('journal');
  const desktop = document.getElementById('desktop');
  const t = (...strings) => S.t(...strings);
  const ico = (symbol, size = 19) => S.icon(symbol, size);
  const esc = str => String(str).replace(/[&<>"']/g, c => '&#' + c.charCodeAt(0) + ';');
  const title = p => esc(p.title[['zh', 'en', 'ja'].indexOf(S.lang)]);
  const image = p => `<img draggable="false" loading="lazy" src="${esc(p.src)}" alt="${title(p)}">`;
  const bird = '<img class="bk-bird" src="showcase/bird.webp" alt="" draggable="false">';
  const photo = id => photos.find(p => p.id === id) || photos[0];
  const btn = (key, content, label = '', extra = '') =>
    `<button type="button" data-command="${key}" ${label ? `aria-label="${esc(label)}" title="${esc(label)}"` : ''} ${extra}>${content}</button>`;
  const pencil = '<svg width="19" height="19" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.7"><path d="M4 20l1-5L17 3q1-1 2 0l2 2q1 1 0 2L9 19zm10-14 4 4M5 15l4 4"/></svg>';
  const pad = n => String(n).padStart(2,'0');
  const keyOf = (y,m,d) => [y,pad(m+1),pad(d)].join('-');
  const dayKey = b => keyOf(b.year,b.month,b.day);
  const locale = () => ({zh:'zh-CN',en:'en-US',ja:'ja-JP'})[S.lang];
  const formatDate = (b,options,day=b.day) => new Date(b.year,b.month,day).toLocaleDateString(locale(), options);
  const monthTitle = b => formatDate(b,{month:'long',year:'numeric'});
  const dateTitle = b => formatDate(b,{day:'numeric',month:'long',weekday:'short'});
  const weekDays = () => t('一 二 三 四 五 六 日','Mo Tu We Th Fr Sa Su','月 火 水 木 金 土 日').split(' ');
  const daysIn = b => new Date(b.year,b.month+1,0).getDate();
  const monthOffset = b => (new Date(b.year,b.month,1).getDay()+6)%7;
  const labels = {
    calendar: () => t('照片日历','Photo calendar','写真カレンダー'),
    prev: () => t('上个月','Previous month','前の月'),
    next: () => t('下个月','Next month','次の月'),

    write: () => t('写日记','Write a note','日記を書く'),
    remove: () => t('取下照片','Remove photo','写真を外す'),
    saved: () => t('仅保留在本次浏览中','Only for this session','このタブを閉じるまで保存'),
    done: () => t('完成','Done','完了'),
    past: () => t('往年今天','On this day','過去のこの日'),
    pin: () => t('贴照片','Pin a photo','写真を貼る'),

    count: n => t(n+' 张照片', n+(n===1?' photo':' photos'), n+' 枚')
  };

  // Journal entries are deliberately scoped to the tab, separately for each client demo.
  function newBook(name,initial) {
    let notes = {};
    try { notes = JSON.parse(sessionStorage.getItem('tagsprig.notes.'+name) || '{}') || {}; } catch {}
    return {name,notes,year:2026,month:3,day:12,writing:false,past:false,pins:{...initial}};
  }
  const book = newBook('journal',{
    '2026-04-01':'garden','2026-04-07':'river','2026-04-12':'path','2026-04-17':'cherry',
    '2026-04-21':'day','2026-04-28':'dawn','2026-03-08':'dawn','2026-05-02':'garden',
    '2025-04-12':'river','2025-04-01':'path','2025-04-21':'dawn'
  });
  const pcBook = newBook('desktop',{'2026-04-12':'day','2026-04-23':'path','2026-04-01':'river','2025-04-12':'dawn'});
  function dayArrows(e,b) {
    const cell=e.target.closest('[data-date]');
    const delta={ArrowLeft:-1,ArrowRight:1,ArrowUp:-7,ArrowDown:7}[e.key];
    if (!cell || !delta) return;
    e.preventDefault();
    const next=new Date(b.year,b.month,Number(cell.dataset.date)+delta);
    b.year=next.getFullYear();
    b.month=next.getMonth();
    bookAction(b,'day:'+next.getDate());
    const root=b===book?journal:desktop;
    root.querySelector('.bk-days [aria-pressed=true]').scrollIntoView({block:'nearest'});
  }
  function writeNote(e,b) {
    if (!e.target.matches('.bk-note')) return;
    b.notes[dayKey(b)] = e.target.value;
    try { sessionStorage.setItem('tagsprig.notes.'+b.name, JSON.stringify(b.notes)); } catch {}
  }
  function tiles(b) {
    const offset = monthOffset(b);
    return `<div class="bk-month">
      ${btn('prev',ico('left'),labels.prev())}
      <strong>${monthTitle(b)}</strong>
      ${btn('next',ico('right'),labels.next())}
    </div>
    <div class="bk-weeks">${weekDays().map(d=>'<span>'+d+'</span>').join('')}</div>
    <div class="bk-days">${Array.from({length:daysIn(b)},(_,i) => {
      const day = i+1, key = keyOf(b.year,b.month,day), id = b.pins[key];
      const label = formatDate(b,{dateStyle:'long'},day) + (id ? ' '+photo(id).title[['zh','en','ja'].indexOf(S.lang)] : '');
      return btn('day:'+day,`${id?image(photo(id)):''}<span>${day}</span>`,label,
        `data-date="${day}" tabindex="${day===b.day?0:-1}" aria-pressed="${day===b.day}" class="${id?'has-print':''} ${b.notes[key]?'has-note':''}" ${i===0?'style="grid-column:'+(offset+1)+'"':''}`);
    }).join('')}</div>`;
  }
  function reel(b) {
    const ids = ['day','cherry','river','path','dawn',...photos.filter(p=>p.kind==='animal'||p.kind==='food').map(p=>p.id)];
    const stock = [...new Set(ids.concat(photos.map(p=>p.id)))].slice(0,b===book ? 7:5);
    return `<div class="bk-strip" role="group" aria-label="${labels.pin()}">${stock.map(id=>{
      const item=photo(id);
      return btn('pin:'+id,image(item),labels.pin()+' · '+item.title[['zh','en','ja'].indexOf(S.lang)],`data-sticker="${id}" aria-pressed="${b.pins[dayKey(b)]===id}"`);
    }).join('')}</div>`;
  }
  function detail(b) {
    const key = dayKey(b), current = b.pins[key], last = b.pins[keyOf(b.year-1,b.month,b.day)];
    const note = b.notes[key] || '';
    const print = id => btn('zoom',image(photo(id)), '', 'class="bk-print"');
    return `<div class="bk-heading"><strong>${dateTitle(b)}</strong>
        ${b===book?bird:''}</div>
      <div class="bk-photo">
        ${current?print(current):btn('select',ico('image',26)+labels.pin(),'','class="bk-empty"')}
        ${last && b.past ? `<div class="bk-memory">${print(last)}<span>${b.year-1}</span></div>` : ''}
      </div>
      <div class="bk-options">
        ${last ? btn('past',ico('undo',16)+(b.past?t('返回','Back','戻る'):labels.past()+' · '+(b.year-1)),'',`aria-pressed="${b.past}"`):''}
        ${current && !b.past ? btn('remove',ico('close',15)+labels.remove()):''}
      </div>
      <div class="bk-text">
        ${b.writing ? `<textarea class="bk-note" spellcheck="false" autocomplete="off" autocorrect="off" maxlength="160" rows="3" placeholder="${labels.write()}" aria-label="${labels.write()}">${esc(note)}</textarea>
          <div><small>${labels.saved()}</small>${btn('done',ico('check',15)+labels.done())}</div>` :
          `${note ? '<p>'+esc(note)+'</p>' : ''}${btn('write',pencil+labels.write())}`}
      </div>`;
  }
  function focusCommand(root, key) {
    root.querySelector('[data-command="'+key+'"]')?.focus({preventScroll:true});
  }
  function renderBook(focus) {
    journal.innerHTML = `<div class="bk-title"><p class="kicker">05 / 07　${labels.calendar()}</p>
      <h2>${t('把这一天，贴进日历。','A day worth keeping.','この日を、ひとつ。')}</h2></div>
      <div class="bk-desk">
        <div class="bk-cover">
          <div class="bk-left">${detail(book)}</div>
          <div class="bk-right">${tiles(book)}
            <div class="bk-tray"><p>${t('点选照片，或拖到日期上','Tap a print or drag it to a day','タップするか、日付にドラッグ')}</p>${reel(book)}</div>
          </div>
        </div>
        <div class="bk-pencil" aria-hidden="true"></div>
      </div>`;
    if (focus) focusCommand(journal, focus);
  }
  function animate(el, frames, duration=440) {
    if (!el || !S.motion || !el.animate) return;
    el.animate(frames,{duration,easing:'cubic-bezier(.24,.72,.19,1)'});
  }

  // Project a curling leaf one narrow strip at a time, with a changing normal
  // and perspective. Only the moving sheet is rasterised; the rest stays live.
  let turning;
  function turnLeaf(before,after,dir) {
    cancelAnimationFrame(turning);
    if (!S.motion) return;
    const cover=journal.querySelector('.bk-cover'), sheet=journal.querySelector('.bk-right');
    const width=sheet.offsetWidth, h=sheet.offsetHeight;
    const twoPages=sheet.offsetLeft>width/2;
    const board=document.createElement('canvas');
    board.setAttribute('aria-hidden','true');
    board.className='bk-leaf';
    const scale=Math.min(devicePixelRatio,1.6);
    const surface=board.getContext('2d');
    if (!surface || !width || !h) return;
    const center=twoPages ? width : dir===1?0:width;
    const w=width*(twoPages?2:1);
    board.width=w*scale;
    board.height=h*1.36*scale;
    surface.scale(scale,scale);
    board.style.cssText=`width:${w}px;height:${h*1.36}px;top:${sheet.offsetTop-h*.18}px;left:${twoPages ? sheet.offsetLeft-width:sheet.offsetLeft}px`;
    cover.append(board);
    const dark=document.documentElement.classList.contains('dark');
    function leafTexture(b,calendar) {
      const tex=document.createElement('canvas');
      tex.width=width*scale; tex.height=h*scale;
      const c=tex.getContext('2d');
      c.scale(scale,scale);
      c.fillStyle=dark?'#302f2b':'#fffdf5';
      c.fillRect(0,0,width,h);
      const ink=dark?'#e9e3ca':'#40392d';
      c.fillStyle=ink;
      c.font='bold '+Math.round(width*.054)+'px Georgia,serif';
      c.textAlign='center';
      c.fillText(calendar?monthTitle(b):dateTitle(b),width/2,h*.115);
      if (calendar) {
        c.font=Math.round(width*.035)+'px system-ui';
        for(let day=1;day<=daysIn(b);day++) {
          const i=day+monthOffset(b)-1;
          const x=width*(.14+.12*(i%7)), y=h*(.255+.093*Math.floor(i/7));
          const id=b.pins[keyOf(b.year,b.month,day)];
          const pic=id && journal.querySelector(`[data-sticker="${id}"] img`);
          if(pic?.naturalWidth) c.drawImage(pic,x-width*.048,y-h*.045,width*.096,h*.08);
          else c.fillText(day,x,y);
        }
      } else {
        const pic=journal.querySelector('.bk-print img');
        if (pic?.naturalWidth) c.drawImage(pic,width*.125,h*.165,width*.75,h*.44);
        c.fillStyle=ink+'25';
        for(let i=0;i<5;i++) c.fillRect(width*.12,h*(.68+i*.05),width*.76,1);
      }
      return tex;
    }
    const top=leafTexture(before,dir===1), bottom=leafTexture(after,dir!==1);
    const start=performance.now(), count=90;
    function render(time) {
      const travel=Math.min(1,(time-start)/640);
      if (travel>=1 || !board.isConnected || !S.motion || document.hidden) { board.remove(); return; }
      const angle=(.5-.5*Math.cos(Math.PI*travel))*Math.PI;
      surface.clearRect(0,0,w,h*1.36);
      let x=0,z=0;
      for(let i=0;i<count;i++) {
        const u=i/count, a=angle+Math.sin(angle)*(.92*u-.28);
        const normal=Math.cos(a);
        const from=center+dir*x/(1-z/(width*4.5));
        x+=normal*width/count;
        z+=Math.sin(a)*width/count;
        const ratio=1/(1-z/(width*4.5));
        const to=center+dir*x*ratio;
        const dx=Math.floor(Math.min(from,to)*scale)/scale, dy=h*(.68-ratio/2);
        const dw=Math.ceil(Math.max(from,to)*scale)/scale-dx, dh=h*ratio;
        const tex=normal>0?top:bottom;
        const sx=dir*normal>0 ? i : count-1-i;
        surface.drawImage(tex,sx*tex.width/count,0,tex.width/count,tex.height,dx,dy,dw,dh);
        surface.fillStyle='rgba(38,26,13,'+(.24*(1-Math.abs(normal))+.1*(1-u))+')';
        surface.fillRect(dx,dy,dw,dh);
      }
      turning=requestAnimationFrame(render);
    }
    turning=requestAnimationFrame(render);
  }
  function pinMotion(rect,root) {
    const target=root.querySelector('[data-date][aria-pressed=true]');
    const el=target?.querySelector('img');
    if (!el || !rect || !S.motion) return;
    const r=target.getBoundingClientRect();
    const fly=el.cloneNode();
    fly.alt=''; fly.className='bk-flight';
    fly.style.cssText=`left:${r.left}px;top:${r.top}px;width:${r.width}px;height:${r.height}px`;
    document.body.append(fly);
    const flight=fly.animate([
      {transform:`translate(${rect.x-r.x}px,${rect.y-r.y}px) rotate(-9deg) scale(${rect.width/r.width})`,boxShadow:'0 12px 20px #17160950'},
      {transform:'rotate(1deg) scale(1)',boxShadow:'0 2px 2px #17160920'}
    ],{duration:420,easing:'cubic-bezier(.24,.72,.19,1)'});
    flight.onfinish=flight.oncancel=()=>fly.remove();
    const print=root.querySelector('.bk-print');
    animate(print,[{opacity:.2,transform:'translateY(11%) rotate(-7deg) scale(1.12)'},{opacity:1,transform:'rotate(-2deg)'}],630);
    print?.classList.add('bk-taped');
  }
  function bookAction(b,command,rect) {
    const [action,arg]=command.split(':');
    const desktopMode=b===pcBook, root=desktopMode?desktop:journal;
    const before={...b};
    const from = root.querySelector('.bk-days [aria-pressed=true] span')?.getBoundingClientRect();
    let focus=command;
    if (action==='zoom') {
      const id=b.past?b.pins[keyOf(b.year-1,b.month,b.day)]:b.pins[dayKey(b)];
      if (id) S.open(photo(id),photos);
      return;
    }
    if (action==='select') {
      const strip=root.querySelector('.bk-strip');
      strip.querySelector('button').focus({preventScroll:true});
      animate(strip,[{transform:'translateY(0)'},{transform:'translateY(-9px)'},{transform:'translateY(0)'}]);
      return;
    }
    b.past=action==='past' && !b.past;
    b.writing=action==='write';
    if (action==='day') b.day=Number(arg);
    if (action==='prev'||action==='next') {
      const dt=new Date(b.year,b.month+(action==='prev'?-1:1),1);
      b.year=dt.getFullYear();b.month=dt.getMonth();b.day=Math.min(b.day,daysIn(b));
    }
    if (action==='remove') { delete b.pins[dayKey(b)]; focus='day:'+b.day; }
    if (action==='pin') b.pins[dayKey(b)]=arg;
    if (action==='done') focus='write';
    if (desktopMode) { renderDesktop(); focusCommand(root,focus); }
    else renderBook(focus);
    if (!desktopMode && (action==='prev'||action==='next')) turnLeaf(before,b,action==='next'?1:-1);
    if (action==='pin') pinMotion(rect,root);
    if (action==='day' && from) {
      const selected=root.querySelector('.bk-days [aria-pressed=true] span');
      const to=selected.getBoundingClientRect();
      animate(selected,[{transform:`translate(${from.left-to.left}px,${from.top-to.top}px)`},{transform:'none'}],260);
      animate(root.querySelector('.bk-photo'),[{opacity:.5,transform:'rotate(-2deg) translateY(5px)'},{opacity:1,transform:'none'}],270);
    }
    if (action==='past' && b.past) {
      animate(root.querySelector('.bk-memory'),[
        {transform:'translateX(-6%) rotate(-8deg)',opacity:0},
        {transform:'translateX(33%) rotate(9deg)',opacity:1,offset:.55},
        {transform:'translateX(0) rotate(3deg)'}
      ],730);
    }
    if (b.writing) {
      root.querySelector('textarea').focus({preventScroll:true});
      animate(root.querySelector('.bk-text'),[{transform:'perspective(600px) rotateX(-38deg)',opacity:.1},{transform:'none',opacity:1}]);
      if (!desktopMode) {
        animate(root.querySelector('.bk-cover'),[{transform:'perspective(1200px) rotateX(6deg)'},{transform:'none'}]);
        animate(root.querySelector('.bk-pencil'),[{transform:'translate(0) rotate(8deg)'},{transform:'translate(-45%,10%) rotate(17deg)'},{transform:'translate(-33%,9%) rotate(12deg)'},{transform:'rotate(8deg)'}],750);
      }
    }
  }

  // Only the narrow print strip captures a drag. The rest of the desk scrolls normally.
  let drag;
  const hitDay=e=>document.elementFromPoint(e.clientX,e.clientY)?.closest('#journal [data-date]');
  function dragEnd() {
    if (!drag) return;
    drag.fly?.remove();
    drag.over?.classList.remove('bk-drop');
    drag=null;
  }
  journal.addEventListener('pointerdown',e=>{
    const button=e.target.closest('[data-sticker]');
    if(!button || e.button!==0 || !e.isPrimary) return;
    dragEnd();
    drag={x:e.clientX,y:e.clientY,id:e.pointerId,button};
    button.setPointerCapture(e.pointerId);
  });
  journal.addEventListener('pointermove',e=>{
    if(!drag || drag.id!==e.pointerId) return;
    if(!drag.fly && Math.hypot(e.clientX-drag.x,e.clientY-drag.y)<6) return;
    if(!drag.fly) {
      drag.fly=drag.button.querySelector('img').cloneNode();
      drag.fly.className='bk-flight'; drag.fly.alt='';
      document.body.append(drag.fly);
    }
    drag.fly.style.transform=`translate(${e.clientX-34}px,${e.clientY-38}px) rotate(-8deg)`;
    drag.over?.classList.remove('bk-drop');
    drag.over=hitDay(e);
    drag.over?.classList.add('bk-drop');
  });
  journal.addEventListener('pointerup',e=>{
    if(!drag || drag.id!==e.pointerId) return;
    const {button,fly}=drag;
    const day=hitDay(e), rect=fly?.getBoundingClientRect();
    dragEnd();
    if (!fly) return;
    if(day) {
      book.day=Number(day.dataset.date);
      bookAction(book,button.dataset.command,rect);
    } else {
      button.addEventListener('click',block,{capture:true,once:true});
      function block(event){if(event.detail>0) event.stopPropagation();}
      setTimeout(()=>button.removeEventListener('click',block,true),0);
    }
  });
  journal.addEventListener('pointercancel',dragEnd);
  journal.addEventListener('lostpointercapture',dragEnd);
  journal.addEventListener('input',e=>writeNote(e,book));
  journal.addEventListener('keydown',e=>{
    dayArrows(e,book);
    if(e.key==='Escape' && book.writing) bookAction(book,'done');
  });
  journal.addEventListener('click',e=>{
    const target=e.target.closest('[data-command]');
    if(target) bookAction(book,target.dataset.command,target.getBoundingClientRect());
  });

  // In-page Windows preview. All folder actions affect only the sample index.
  const paths=[...new Set(photos.map(p=>p.path))];
  const connected=new Set(paths);
  const recent=[], hidden=new Set();
  const pc={page:'photos',folder:'',album:-1,overlay:'',dense:false,order:'date',nav:false};
  const search = {value:'',reference:null,picking:false};
  let draft;
  const resetFilters=()=>({kind:'',shape:'',month:'',type:'',path:'',text:''});
  let filter=resetFilters();
  const sections=()=>[
    ['photos','image',t('照片','Photos','写真')],
    ['calendar','calendar',t('日历','Calendar','カレンダー')],
    ['sync','phone',t('手机同步','Phone sync','スマホ同期')],
    ['recent','undo',t('最近访问','Recently opened','最近開いた項目')],
    ['trash','trash',t('最近回收','Recently deleted','最近削除した項目')]
  ];
  const words={
    folder:()=>t('文件夹','Folder','フォルダー'),
    add:()=>t('添加文件夹','Add folder','フォルダーを追加'),
    removeFolder:()=>t('移除文件夹','Disconnect folder','フォルダーを外す'),
    close:()=>t('关闭','Close','閉じる'),
    empty:()=>t('暂无照片','No photos here yet','写真はまだありません'),
    album:()=>t('智能相册','Smart albums','スマートアルバム'),
    search:()=>t('智能查找','Smart search','スマート検索'),
    filter:()=>t('筛选','Filter','絞り込み'),
    clear:()=>t('清除筛选','Reset filters','条件をクリア'),
    density:()=>t('缩略图密度','Grid density','表示密度'),
    restore:()=>t('还原照片','Restore photo','写真を復元'),
    trash:()=>t('移入最近回收','Move to Recently deleted','最近削除した項目に移動'),
    menu:()=>t('资料库','Library','ライブラリ'),
    nav:()=>t('显示或隐藏资料库','Toggle library','ライブラリを表示・非表示'),
    toggle:()=>t('切换外观','Change appearance','外観を切り替える'),

  };
  const pcLabel=(key)=>sections().find(([id])=>key===id)?.[2];
  const selectedFolder=()=>paths[Number(pc.folder)];
  const albums=()=>S.albums||[];
  const currentAlbum=()=>albums()[pc.album];
  function available() {
    const synced=S.received||[];
    return [...new Set([...synced,...photos.filter(p=>connected.has(p.path))])];
  }
  function pcSidebar() {
    function nav(id,icon,name,active,cmd) {
      return btn(cmd||'nav:'+id,ico(icon)+`<span>${esc(name)}</span>`,name,`class="pc-nav" aria-pressed="${active}"`);
    }
    return `<div class="pc-logo">${bird} tagsprig</div>
      <aside aria-label="${words.menu()}"><p>${words.menu()}</p>
      ${sections().map(([id,icon,name])=>nav(id,icon,name,pc.page===id)).join('')}
      <p>${words.album()}${btn('create',ico('plus',16),t('新建智能相册','Create a smart album','スマートアルバムを作成'))}</p>
      ${albums().map((a,i)=>nav('album','album',a.name,pc.page==='album' && pc.album===i,'album:'+i)).join('')}
      ${connected.size?`<p>${t('我的文件夹','My folders','マイフォルダー')}</p>`:''}
      ${paths.map((path,i)=>connected.has(path)?nav('folder','grid',path.split('/').pop(),pc.page==='folder'&&pc.folder===i,'folder:'+i):'').join('')}
      </aside>
      <div class="pc-footer">${btn('sources',ico('grid',15)+labels.count(available().length),words.folder())}</div>`;
  }
  function listPhotos() {
    if(pc.page==='trash') return [...hidden].reverse();
    const items=available().filter(p=>!hidden.has(p));
    if(pc.page==='recent') return recent.filter(p=>items.includes(p));
    const results=items.filter(p=>{
      if(pc.page==='folder' && p.path!==selectedFolder()) return false;
      if(pc.page==='album' && !currentAlbum()?.photos.some(other=>other.id===p.id)) return false;
      if(filter.kind && p.kind!==filter.kind) return false;
      if(filter.type && !p.name.toLowerCase().endsWith('.'+filter.type)) return false;
      if(filter.shape && (p.w>p.h?'landscape':p.w<p.h?'portrait':'square')!==filter.shape) return false;
      if(filter.month && !p.date.startsWith(filter.month)) return false;
      if(!p.path.toLowerCase().includes(filter.path.toLowerCase())) return false;
      return (p.text||'').toLowerCase().includes(filter.text.toLowerCase());
    });
    if(pc.overlay==='search' && !search.picking && (search.value.trim() || search.reference)) {
      return S.scoreQuery(search.value,search.reference).filter(({p,score})=>score>0 && results.includes(p))
        .sort((a,b)=>b.score-a.score).map(item=>item.p);
    }
    if(pc.order==='name') return results.sort((a,b)=>a.name.localeCompare(b.name,locale()));
    return results.sort((a,b)=>b.date.localeCompare(a.date));
  }
  function pcSearch() {
    const {value,reference,picking}=search;
    const hint = reference ? t('相似照片','Similar photos','似た写真') : t('描述画面','Describe a photo','写真を説明');
    return `<div class="pc-find">
      <div>
        ${reference?image(reference):ico('search')}
        <input type="search" aria-label="${words.search()}" value="${esc(value)}" maxlength="100" placeholder="${hint}">
        ${btn('similar',ico('image')+'<span>'+t('以图搜图','By photo','画像検索')+'</span>',t('选择参考图','Choose a reference','参考写真を選ぶ'),`aria-pressed="${picking}"`)}
        ${btn('search',ico('close'),words.close())}
      </div>
      <small>${picking?t('从下方选择一张参考图','Pick a reference below','下から参考写真を選択'):
        t('网页用样片标签匹配。客户端需要可选增强包。','Sample tags only. The app uses an optional model.','サンプルのタグを使用。アプリでは追加モデルが必要です。')}</small>
    </div>`;
  }
  function filterPanel() {
    function select(type,label,opts) {
      const option=(val,name)=>`<option value="${esc(val)}" ${draft[type]===val?'selected':''}>${esc(name)}</option>`;
      return `<label>${label}<select data-filter="${type}">${option('',t('全部','All','すべて'))}
        ${opts.map(opt=>Array.isArray(opt)?option(...opt):option(opt,opt)).join('')}</select></label>`;
    }
    return `<form class="pc-filters">
      ${select('month',t('时间','Month','年月'),[...new Set(photos.map(p=>p.date.slice(0,7)))].sort().reverse())}
      ${select('type',t('格式','Format','形式'),[...new Set(photos.map(p=>p.name.split('.').pop().toLowerCase()))])}
      ${select('shape',t('画幅','Orientation','縦横'),[['landscape',t('横向','Landscape','横長')],['portrait',t('竖向','Portrait','縦長')],['square',t('正方形','Square','正方形')]])}
      ${select('kind',t('画面内容','Subject','被写体'),[['people',t('人像','People','人物')],['animal',t('动物','Animals','動物')],['landscape',t('风景','Scenery','風景')],['food',t('美食','Food','食べ物')]])}
      <label>${words.folder()}<input data-filter="path" value="${esc(draft.path)}" maxlength="64"></label>
      <label>${t('图片文字','Text in image','写真内の文字')}<input data-filter="text" value="${esc(draft.text)}" maxlength="64"></label>
      <small>${t('演示使用样片标签与预置文字','Demo with sample tags and preset text','デモにはサンプルのタグと文字を使用')}</small>
      <div>${btn('clear',words.clear())}<button class="pc-primary" type="submit">${t('查看照片','Show photos','写真を表示')}</button></div>
    </form>`;
  }
  function foldersPanel() {
    return `<div class="pc-folders"><strong>${t('选择演示目录','Choose demo folders','デモ用フォルダーを選択')}</strong>
      <p>${t('断开连接会隐藏目录里的照片，原图仍在原处。','Disconnect a folder to hide its photos. Files stay in place.','接続を解除しても元の写真は残ります。')}</p>
      ${paths.map((path,i)=>btn('connect:'+i,`<span>${esc(path)}</span>${connected.has(path)?ico('check'):ico('plus')}`,(connected.has(path)?words.removeFolder():words.add())+' · '+path,`aria-pressed="${connected.has(path)}"`)).join('')}
      ${btn('folders',labels.done(),'','class="pc-primary"')}</div>`;
  }
  function pcTiles(list) {
    return `<div class="pc-tiles ${pc.dense?'pc-dense':''}">${list.map((p,i)=>`<div class="pc-entry">
      ${btn('photo:'+i,image(p),pc.page==='trash'?words.restore()+' · '+p.name:'','class="pc-tile"')}
      ${pc.page==='trash'?'<span>'+ico('undo',17)+'</span>':btn('trash:'+i,ico('trash',16),words.trash()+' · '+p.name,'class="pc-hide"')}
    </div>`).join('')}</div>`;
  }
  function receiverPanel() {
    return `<div class="pc-receiver">
      <p>${t('在同一局域网内配对，只接收你选定来源的新成片。','Pair on the same local network to receive new exports from your chosen source.','同じネットワークでペアリングし、選んだ保存元の新しい写真だけを受け取ります。')}</p>
      ${btn('pair',ico('sync')+t('体验配对与接收','Try pairing and receiving','ペアリングと受信を試す'),'','class="pc-primary"')}
      <p>${t('已接收','Received','受信済み')} · ${labels.count((S.received||[]).length)}</p>
      ${pcTiles((S.received||[]).filter(p=>!hidden.has(p)))}
      </div>`;
  }
  function renderDesktop() {
    if(pc.page==='album'&&!currentAlbum()) pc.page='photos';
    const page=pc.page;
    const grid=['photos','folder','album'].includes(page);
    const list=listPhotos();
    const heading=page==='album'?currentAlbum().name:page==='folder'?selectedFolder().split('/').pop():pcLabel(page);
    const selectedFilters=Object.values(filter).filter(Boolean).length;
    let tools='';
    if(grid) {
      tools=btn('search',ico('search',17)+`<span>${words.search()}</span>`,words.search())+
        btn('filter',`<span>${words.filter()}${selectedFilters?' · '+selectedFilters:''}</span>`,words.filter(),`aria-pressed="${pc.overlay==='filter'||!!selectedFilters}"`)+
        btn('sort',ico('down',16)+`<span>${pc.order==='date'?t('日期','Date','日付'):t('名称','Name','名前')}</span>`,t('切换排序','Change sort order','並べ替え'))+
        btn('density',ico('grid',18),words.density());
      if(page==='album') tools+=btn('edit',pencil,t('编辑规则','Edit rules','条件を編集'));
      if(page==='folder') tools+=btn('disconnect',ico('close'),words.removeFolder());
    }
    const y=desktop.querySelector('.pc-main')?.scrollTop||0;
    const navScroll=desktop.querySelector('aside')?.scrollTop||0;
    const body=page==='sync'?receiverPanel():page==='calendar'?
      `<div class="pc-calendar"><div class="pc-month">${tiles(pcBook)}</div><div class="pc-detail">${detail(pcBook)}${reel(pcBook)}</div></div>`:
      list.length?pcTiles(list):`<div class="pc-empty">${ico('image',38)}${words.empty()}
        ${selectedFilters?btn('clear',words.clear()):page==='photos'?btn('folders',words.add()):''}</div>`;
    desktop.innerHTML=`<div class="pc-window ${pc.nav?'pc-shown':''}">
      <div class="pc-side">${pcSidebar()}</div>
      <div class="pc-content">
        <div class="pc-bar">${btn('menu',ico(pc.nav?'close':'menu'),words.nav(),'class="pc-menu" aria-expanded="'+pc.nav+'"')}
          <strong>${esc(heading)}</strong>
          ${page!=='calendar'?btn('folders',ico('plus',17)+'<span>'+words.add()+'</span>',words.add(),`aria-pressed="${pc.overlay==='folders'}"`):''}
          ${btn('appearance',ico('aperture',21),words.toggle())}
        </div>
        ${grid?`<div class="pc-tools"><small aria-live="polite">${labels.count(list.length)}</small>${tools}</div>`:''}
        <div class="pc-main">
          ${pc.overlay==='folders'?foldersPanel():pc.overlay==='filter'?filterPanel():pc.overlay==='search'?pcSearch():''}
          <div class="pc-results">${body}</div>
        </div>
      </div>
    </div>`;
    desktop.querySelector('aside').scrollTop=navScroll;
    desktop.querySelector('.pc-main').scrollTop=y;
  }
  function navigate(page,arg) {
    const viaDrawer=pc.nav;
    pc.page=page;
    pc.album=page==='album'?Number(arg):-1;
    pc.folder=page==='folder'?Number(arg):'';
    pc.overlay='';
    pc.nav=false;
    filter=resetFilters();
    renderDesktop();
    const main=desktop.querySelector('.pc-main');
    if(viaDrawer) focusCommand(desktop,'menu');
    else desktop.querySelector('.pc-nav[aria-pressed=true]')?.focus({preventScroll:true});
    main.scrollTop=0;
    animate(main,[{opacity:.5,transform:'translateY(5px)'},{opacity:1,transform:'none'}],230);
  }
  function pcAction(target) {
    let command=target.dataset.command;
    if(command==='sources') { pc.nav=false; command='folders'; }
    if(target.closest('.pc-calendar')) {
      bookAction(pcBook,command,target.getBoundingClientRect());
      return;
    }
    const [action,arg]=command.split(':');
    let focus=command;
    if(action==='nav') return navigate(arg);
    if(action==='folder'||action==='album') return navigate(action,arg);
    if(action==='menu') pc.nav=!pc.nav;
    if(action==='appearance') return S.theme();
    if(action==='search' && !S.scoreQuery) return S.go('search');
    if(action==='search') {
      pc.overlay=pc.overlay==='search'?'':'search';
      Object.assign(search,{value:'',reference:null,picking:false});
    }
    if(action==='similar') {
      search.picking=!search.picking;
      search.reference=null;
      search.value='';
    }
    if(action==='pair') return S.go('sync');
    if(action==='create') return S.newAlbum ? S.newAlbum() : S.go('albums');
    if(action==='edit') return S.editAlbum ? S.editAlbum(pc.album) : S.go('albums');
    if(action==='disconnect') {
      connected.delete(selectedFolder());
      return navigate('photos');
    }
    if(action==='connect') {
      const path=paths[Number(arg)];
      if(connected.has(path)) connected.delete(path);
      else connected.add(path);
      if(pc.page==='folder' && !connected.has(selectedFolder())) pc.page='photos';
    }
    if(action==='sort') pc.order=pc.order==='date'?'name':'date';
    if(action==='density') pc.dense=!pc.dense;
    if(action==='filter'||action==='folders') {
      pc.overlay=pc.overlay===action?'':action;
      if (pc.overlay==='filter') draft={...filter};
    }
    if(action==='clear') {
      filter=resetFilters();
      draft={...filter};
      focus='filter';
    }
    if(action==='photo'||action==='trash') {
      const items=pc.page==='sync'?(S.received||[]).filter(p=>!hidden.has(p)):listPhotos();
      const item=items[Number(arg)];
      if(!item) return;
      if(action==='photo' && pc.overlay==='search' && search.picking) {
        search.reference=item;
        search.picking=false;
        renderDesktop();
        desktop.querySelector('.pc-main').scrollTop=0;
        focusCommand(desktop,'similar');
        return;
      }
      if(action==='trash') hidden.add(item);
      else if(pc.page==='trash') hidden.delete(item);
      else {
        const at=recent.indexOf(item);
        if(at!==-1) recent.splice(at,1);
        recent.unshift(item);
        if(recent.length>100) recent.pop();
        S.open(item,items);
        return;
      }
      focus='photo:'+arg;
    }
    renderDesktop();
    if(['folders','filter','search','similar'].includes(action)) desktop.querySelector('.pc-main').scrollTop=0;
    if(action==='search' && pc.overlay==='search') desktop.querySelector('.pc-find input').focus({preventScroll:true});
    else if(action==='menu' && pc.nav) desktop.querySelector('.pc-side button').focus({preventScroll:true});
    else if(action==='folders' && pc.overlay==='folders') desktop.querySelector('.pc-folders button')?.focus({preventScroll:true});
    else focusCommand(desktop,focus);
  }
  desktop.addEventListener('input',e=>{
    writeNote(e,pcBook);
    if(e.target.matches('[data-filter]')) draft[e.target.dataset.filter]=e.target.value;
    if(!e.target.matches('.pc-find input')) return;
    Object.assign(search,{value:e.target.value,picking:false,reference:null});
    const result=listPhotos();
    desktop.querySelector('.pc-tools small').textContent=labels.count(result.length);
    desktop.querySelector('.pc-results').innerHTML=result.length?pcTiles(result):`<div class="pc-empty">${words.empty()}</div>`;
    desktop.querySelector('.pc-find img')?.remove();
    desktop.querySelector('.pc-find [data-command=similar]').setAttribute('aria-pressed','false');
    desktop.querySelector('.pc-find small').textContent=t('网页用样片标签匹配。客户端需要可选增强包。','Sample tags only. The app uses an optional model.','サンプルのタグを使用。アプリでは追加モデルが必要です。');
  });
  desktop.addEventListener('submit',e=>{
    e.preventDefault();
    e.target.querySelectorAll('[data-filter]').forEach(el=>filter[el.dataset.filter]=el.value.trim());
    pc.overlay='';
    renderDesktop();
    desktop.querySelector('.pc-main').scrollTop=0;
    focusCommand(desktop,'filter');
  });
  desktop.addEventListener('click',e=>{
    const target=e.target.closest('[data-command]');
    if(target) pcAction(target);
    else if(pc.nav && e.target.closest('.pc-content')) { pc.nav=false;renderDesktop(); }
  });
  desktop.addEventListener('keydown',e=>{
    dayArrows(e,pcBook);
    if(e.key==='Escape' && pc.page==='calendar' && pcBook.writing && !pc.nav) return bookAction(pcBook,'done');
    if(e.key==='Escape' && (pc.nav || pc.overlay)) {
      const focus=pc.nav?'menu':pc.overlay;
      pc.nav=false; pc.overlay='';
      renderDesktop();
      focusCommand(desktop,focus);
    }
  });
  window.addEventListener('spriglang',()=>{
    dragEnd();
    renderBook();
    renderDesktop();
  });
  window.addEventListener('sprigalbums',renderDesktop);
  window.addEventListener('sprigreceived',renderDesktop);
  renderBook();
  renderDesktop();
})();
