'use strict';
(() => {
const $=q=>document.querySelector(q), all=q=>[...document.querySelectorAll(q)];
const symbols={
 arrow:'M3 12h18m-7-7 7 7-7 7',left:'m15 5-7 7 7 7',right:'m9 5 7 7-7 7',up:'M12 21V3m-7 7 7-7 7 7',down:'m6 9 6 6 6-6',
 close:'M5 5l14 14M5 19 19 5',plus:'M4 12h16M12 4v16',minus:'M4 12h16',external:'M6 18 18 6M7 6h11v11',
 grid:'M3 3h7v7H3zM14 3h7v7h-7zM3 14h7v7H3zM14 14h7v7h-7z',
 image:'M3 4h18v16H3zM3 17l6-6 4 4 3-3 5 5M15 8h.2',
 album:'M4 7h16v14H4zM7 3h10M4 19l6-6 4 4 2-2 4 4',
 calendar:'M4 5h16v16H4zM8 3v4m8-4v4M4 10h16M8 14h1m3 0h1',
 search:'M17 10a7 7 0 1 1-14 0 7 7 0 1 1 14 0m-2 5 6 6',
 check:'M4 12l5 5L20 6',download:'M12 3v12m-5-5 5 5 5-5M4 16v4h16v-4',
 trash:'M3 6h18M9 6V3h6v3M6 6l1 15h10l1-15M10 10v7m4-7v7',reset:'M4 10a8 8 0 1 1 1 7M4 4v6h6',undo:'M4 10h10a6 6 0 0 1 6 6v3M9 5l-5 5 5 5',
 sync:'M4 8a9 9 0 0 1 16 0m0-5v5h-5m5 8a9 9 0 0 1-16 0m0 5v-5h5',
 monitor:'M2 4h20v13H2zM12 17v4m-5 0h10',phone:'M6 2h12v20H6zM11 19h2',
 heart:'M12 21C0 13 1 7 5 5q4-2 7 2 3-4 7-2c4 2 5 8-7 16Z',
 compare:'M3 5h18v14H3zM12 2v20M8 10l-2 2 2 2m8-4 2 2-2 2',
 menu:'M3 8h18M3 16h18',globe:'M22 12a10 10 0 1 1-20 0 10 10 0 1 1 20 0M2 12h20M12 2q-9 10 0 20 9-10 0-20',
 play:'M6 4v16l13-8z',aperture:'M22 12a10 10 0 1 1-20 0 10 10 0 1 1 20 0M3 8h10l6 10M7 20l6-12M10 2l6 10M5 17h12l4-8',
 sun:'M17 12a5 5 0 1 1-10 0 5 5 0 1 1 10 0M12 1v3m0 16v3M1 12h3m16 0h3M4 4l2 2m12 12 2 2M4 20l2-2M18 6l2-2'
};
const codes=['zh','en','ja'];
const S=window.S={
 lang:'zh',received:[],get motion(){return !matchMedia('(prefers-reduced-motion:reduce)').matches},
 t:(...values)=>values[codes.indexOf(S.lang)]??values[0],
 icon:(name,size=20)=>`<svg aria-hidden="true" width="${size}" height="${size}" viewBox="0 0 24 24" stroke="currentColor" stroke-width="1.8" fill="none" stroke-linejoin="round" stroke-linecap="round"><path d="${symbols[name]||symbols.image}"/></svg>`,
 title:p=>S.t(...p.title),
 image:(p,cls='')=>`<img class="${cls}" src="${p.src}" alt="${S.title(p)}" draggable="false" loading="lazy">`,
};
// On a short screen, let the visitor scroll through the entire panel before
// the next camera move. Each transition brings the following panel back to top.
const tracks = new Map();
S.track = (root, transitions, tail) => {
  const panel = root.querySelector('.sticky');
  let height, overflow;
  const track = {
    resize() {
      height = panel.offsetHeight;
      overflow = Math.max(0, height - document.documentElement.clientHeight);
      track.step = height + overflow;
      root.style.height = overflow ? (transitions + 1 + tail) * height + transitions * overflow + 'px' : '';
      if (!overflow) panel.style.top = '';
    },
    progress() {
      const distance = -root.getBoundingClientRect().top;
      if (!overflow) return distance / height;
      const scene = Math.max(0, Math.min(transitions, Math.floor(distance / track.step)));
      const local = distance - scene * track.step;
      const phase = Math.max(0, (local - overflow) / height);
      const offset = local < overflow ? Math.max(0, local) : overflow * (1 - Math.min(1, phase));
      panel.style.top = -offset + 'px';
      return distance < 0 ? distance / height : scene + phase;
    }
  };
  track.resize();
  tracks.set(root.id, track);
  window.addEventListener('resize', track.resize);
  return track;
};
const {t}=S;
const labels={
 home:['首页','Home','ホーム'],gallery:['照片浏览','Photo library','写真一覧'],pick:['挑片','Culling','写真選び'],albums:['智能相册','Smart albums','スマートアルバム'],search:['智能查找','Find a photo','スマート検索'],journal:['照片日历','Photo journal','写真日記'],sync:['设备同步','Sync','デバイス同期'],windows:['Windows','Windows','Windows'],download:['获取应用','Get the app','アプリを入手']
};
const header=$('#head'),theme=$('#theme');
all('[data-icon]').forEach(i=>i.innerHTML=S.icon(i.dataset.icon));
for(let i=0;i<8;i++){
  $('.rays').insertAdjacentHTML('beforeend','<path d="M16 1v3" transform="rotate('+i*45+' 16 16)"/>');
  $('.blades').insertAdjacentHTML('beforeend','<path d="M16 6.8A9.2 9.2 0 0 1 22 9L17 14.3 12.6 13Z" transform="rotate('+i*45+' 16 16)"/>');
}
let iris;
function labelTheme(){
  const dark=document.documentElement.classList.contains('dark');
  theme.setAttribute('aria-label',dark?t('切换浅色','Light mode','ライトモード'):t('切换深色','Dark mode','ダークモード'));
  $('meta[name=theme-color]').content=dark?'#191e1b':'#f8f7f1';
}
S.theme=theme.onclick=()=>{
  const toggle=()=>{
    document.documentElement.classList.toggle('dark');
    labelTheme();window.dispatchEvent(new Event('sprigtheme'));
  };
  iris?.skipTransition();
  if(!S.motion)return toggle();
  theme.classList.add('switching');
  if(document.startViewTransition){
    const r=theme.getBoundingClientRect();
    iris=document.startViewTransition(toggle);
    iris.ready.then(()=>document.documentElement.animate({clipPath:['circle(0 at '+r.x+'px '+r.y+'px)','circle(150vmax at '+r.x+'px '+r.y+'px)']},{duration:650,easing:'cubic-bezier(.3,.6,.2,1)',pseudoElement:'::view-transition-new(root)'})).catch(()=>{});
  }else toggle();
};
theme.addEventListener('animationend',()=>theme.classList.remove('switching'));
const reader=$('#reader'),photo=reader.querySelector('img'),caption=reader.querySelector('figcaption');
let list=[],current=0,zoom=1,dx=0,dy=0,drag,lastTap=-1000;
const media=$('#film video');
document.addEventListener('visibilitychange',()=>{
  if(document.hidden)media.pause();
});
function paint(){
  photo.style.transform='translate('+dx+'px,'+dy+'px) scale('+zoom+')';
  photo.style.cursor=zoom===1?'zoom-in':'grab';
}
function show(n,source){
  const backwards=n<current;
  current=(n+list.length)%list.length;
  const p=list[current];
  zoom=1;dx=dy=0;paint();
  photo.alt=S.title(p);photo.src=p.full||p.src;
  caption.textContent=S.title(p)+'　·　'+(current+1)+' / '+list.length;
  if(!S.motion)return;
  photo.getAnimations().forEach(a=>a.cancel());
  const r=source?.isConnected?source.getBoundingClientRect():null;
  const from=r?`translate(${r.x+r.width/2-innerWidth/2}px,${r.y+r.height/2-innerHeight/2}px) scale(.25) rotateY(18deg) rotate(-6deg)`:'translateX('+(backwards?-10:10)+'%) scale(.93)';
  photo.animate([{transform:from,opacity:.4},{transform:'none',opacity:1}],{duration:r?490:270,easing:'cubic-bezier(.16,.78,.21,1)'});
}
S.open=(p,items=photos,el)=>{
  list=items.includes(p)?items:[p];
  if(!reader.open)reader.showModal();
  show(list.indexOf(p),el||document.activeElement.closest('button'));
};
reader.querySelector('.prev').onclick=()=>show(current-1);
reader.querySelector('.next').onclick=()=>show(current+1);
reader.onkeydown=e=>{
  if(e.key==='ArrowLeft'||e.key==='ArrowRight')show(current+(e.key==='ArrowLeft'?-1:1));
  if(e.key==='+'||e.key==='-'){zoom=e.key==='+'?2:1;dx=dy=0;paint();}
};
photo.onpointerdown=e=>{
  if(!e.isPrimary)return;
  photo.setPointerCapture(e.pointerId);
  drag={x:e.clientX,y:e.clientY,dx,dy};
};
photo.onpointermove=e=>{
  if(!drag||!e.isPrimary)return;
  dx=drag.dx+e.clientX-drag.x;dy=zoom===1?0:drag.dy+e.clientY-drag.y;
  if(zoom>1){
    dx=Math.max(-photo.width/2,Math.min(photo.width/2,dx));
    dy=Math.max(-photo.height/2,Math.min(photo.height/2,dy));
  }
  paint();
};
photo.onpointerup=e=>{
  if(!drag||!e.isPrimary)return;
  const distance=e.clientX-drag.x;
  if(zoom===1&&Math.abs(distance)>44)show(current-Math.sign(distance));
  else if(Math.abs(distance)<8&&Math.abs(e.clientY-drag.y)<8){
    if(performance.now()-lastTap<320){zoom=zoom===1?2:1;dx=dy=0;paint();lastTap=0}
    else lastTap=performance.now();
  }
  drag=null;if(zoom===1){dx=0;paint()}
};
photo.onpointercancel=()=>{drag=null;dx=dy=0;paint()};
$('#privacy').onclick=()=>$('#details').showModal();
for(const d of all('dialog')){
  const exit=d.querySelector('.exit');
  if(!exit)continue;
  exit.onclick=()=>d.close();
  d.addEventListener('click',e=>{if(e.target===d)d.close()});
}
const film=$('#film'),video=$('#film video');
function movie(time){
  if(!film.open)film.showModal();
  if(!video.src){
    video.src='media/TagSprig-revisit.mp4';
    video.preload='auto';
    if(window.VTTCue&&typeof captions!=='undefined')for(const [i,lang] of codes.entries()){
      const track=video.addTextTrack('subtitles',['中文','English','日本語'][i],lang);
      captions.forEach(c=>track.addCue(new VTTCue(c[0],c[1]-.01,c[[2,4,3][i]])));
    }
  }
  Array.from(video.textTracks).forEach((track,i)=>track.mode=codes[i]===S.lang&&i!==0?'showing':'disabled');
  video.currentTime=Number.isFinite(time)?Math.min(39,Math.max(0,time)):0;
  video.play().catch(()=>{});
}
film.onclose=()=>{video.pause();if(location.hash.startsWith('#demo'))history.replaceState(null,'',hash('download'))};
function menus(id=''){
  for(const [name,trigger] of [['toc','.browse'],['locales','#language']]){
    const menu=$('#'+name);
    menu.hidden=name!==id||!menu.hidden;
    all(trigger).forEach(button=>button.setAttribute('aria-expanded',String(!menu.hidden)));
  }
}
all('.browse').forEach(el=>el.onclick=()=>menus('toc'));
$('#language').onclick=()=>menus('locales');
document.addEventListener('click',e=>{if(!e.target.closest('#language,.browse'))menus()});
document.addEventListener('keydown',e=>{if(e.key==='Escape')menus()});
let last=0;
function bar(){
  header.classList.toggle('scrolled',scrollY>20);
  if(Math.abs(scrollY-last)<5)return;
  header.classList.toggle('fold',scrollY>innerHeight*.55&&scrollY>last);
  last=scrollY;
}
window.addEventListener('scroll',bar,{passive:true});
window.addEventListener('pointermove',e=>{if(e.clientY<60)header.classList.remove('fold')},{passive:true});
function hash(id){return '#'+S.lang+(id==='home'?'':'/'+id)}
function translate(lang){
  S.lang=lang;
  document.documentElement.lang=lang==='zh'?'zh-CN':lang;
  document.title='tagsprig · '+t('让照片，回到生活里。','A place for your photos','写真を、暮らしのなかへ。');
  $('#language span').textContent=t('中文','EN','日本語');
  $('#toc').innerHTML=Object.entries(labels).map(([id,label])=>'<a data-go="'+id+'" href="'+hash(id)+'">'+t(...label)+'</a>').join('');
  $('#archive').href='#demo/'+lang+'/0';
  all('a[data-go]').forEach(a=>a.href=hash(a.dataset.go));
  all('#locales a').forEach(a=>a.toggleAttribute('aria-current',a.hash==='#'+lang));
  all('[data-tr]').forEach(e=>e.textContent=t(...e.dataset.tr.split('|')));
  all('.exit').forEach(e=>e.setAttribute('aria-label',t('关闭','Close','閉じる')));
  $('.prev').setAttribute('aria-label',t('上一张','Previous','前へ'));
  $('.next').setAttribute('aria-label',t('下一张','Next','次へ'));
  labelTheme();
  reader.setAttribute('aria-label',t('大图查看','Photo viewer','写真表示'));
  film.setAttribute('aria-label',t('历史短片','Archive film','旧版映像'));
  $('#details').setAttribute('aria-label',t('隐私说明','Privacy','プライバシー'));
  window.dispatchEvent(new Event('spriglang'));
}
const topOf=id=>document.getElementById(id).getBoundingClientRect().top+scrollY;
function anchors(){
  const vh=tracks.get('voyage').step;
  return {home:0,gallery:vh,pick:2*vh,albums:topOf('albums'),search:topOf('search'),journal:topOf('journal'),sync:topOf('pairing'),windows:topOf('pairing')+tracks.get('pairing').step,download:topOf('download')};
}
function locate(){
  const map=anchors(),id=Object.keys(map).reverse().find(k=>map[k]<=scrollY+innerHeight*.32)||'home';
  return {id,delta:scrollY-map[id]};
}
S.go=(id,push=true)=>{
  const pos=anchors()[id]||0;
  if(push&&hash(id)!==location.hash)history.pushState(null,'',hash(id));
  scrollTo({top:pos,behavior:push&&S.motion?'smooth':'instant'});
};
document.addEventListener('click',e=>{
  const a=e.target.closest('a[data-go]');
  if(!a||e.ctrlKey||e.metaKey||e.shiftKey)return;
  e.preventDefault();S.go(a.dataset.go);
});
all('#locales a').forEach(link=>link.onclick=e=>{
  e.preventDefault();const {id,delta}=locate();
  translate(link.hash.slice(1));history.replaceState(null,'',hash(id));
  scrollTo(0,anchors()[id]+delta);$('#language').focus({preventScroll:true});
});
function route(){
  const [page,arg,chapter]=location.hash.slice(1).split('/');
  const lang=page==='demo'?arg:page;
  if(film.open&&page!=='demo')film.close();
  if(codes.includes(lang)&&lang!==S.lang)translate(lang);
  if(page==='demo'){movie(Number(chapter));return}
  if(['edit','compare','overlay'].includes(arg)){movie(arg==='edit'?28:arg==='compare'?23:18);return}
  S.go(Object.hasOwn(labels,arg)?arg:'home',false);
}
const lang=location.hash.slice(1).split('/')[0];
translate(codes.includes(lang)?lang:'zh');
window.addEventListener('hashchange',route);
document.addEventListener('DOMContentLoaded',()=>{if(location.hash)route();bar()});
document.addEventListener('error',e=>{
  const img=e.target;
  if(!(img instanceof HTMLImageElement)||img.dataset.retry)return;
  img.dataset.retry='true';
  const item=photos.find(p=>img.src.endsWith(p.src)||img.src.endsWith(p.full));
  img.src=item?(img.src.endsWith(item.src)?item.full:item.src):'showcase/day.webp';
},true);
})();
