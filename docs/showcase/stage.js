(() => {
'use strict';
const {t,icon}=S, $=q=>document.querySelector(q);
const space=$('#space'),phone=$('#browsePhone'),pick=$('#pickZone'),hero=$('#hero'),explore=$('.explore');
const track=S.track($('#voyage'),2,.18);
const chosen=ids=>ids.split(' ').map(id=>photos.find(p=>p.id===id));
const main=chosen('day forest sunset street macro portrait cherry coffee2 meadow');
const library=[...main,...photos.filter(p=>!main.includes(p))];
const buttons=main.map((p,i)=>{
  const button=document.createElement('button');
  const img=new Image();img.src=p.src;img.alt=S.title(p);img.draggable=false;
  img.fetchPriority=[0,3,4,5,6].includes(i)?'high':'auto';
  button.append(img);
  button.onclick=()=>S.open(p,main,button);
  button.onpointerenter=e=>{if(e.pointerType==='mouse')aim(i)};
  button.onpointerleave=()=>aim(-1);
  button.onfocus=()=>aim(i);
  button.onblur=()=>aim(-1);
  space.append(button);return button;
});
S.shell=(n=12)=>'<div class="shell" aria-hidden="true">'+Array.from({length:n},(_,i)=>'<b style="--d:'+(i+1)+'"></b>').join('')+'</div>';
S.stat=()=>'<div class="statbar"><span>9:41</span><svg width="15%" viewBox="0 0 40 12" fill="currentColor"><path d="M0 9v-2h2v2zm3 0V5h2v4zm3 0V3h2v6zm3 0V1h2v8zm4-5a8 8 0 0 1 11 0l-5.5 6zM27 3h11v6H27z"/></svg></div>';
let cols=3,pan=0;
function gallery(){
  const scroll=$('.library')?.scrollTop||0;
  const label=t('每行照片数','Columns','列数');
  phone.innerHTML=`<div class="description"><div class="kicker">01 / 07　${t('照片浏览','Library','写真一覧')}</div>
    <h2>${t('拉近一点看。','A closer look.','もっと近くで。')}</h2>
    <p>${t('滑动相册，点开一张。两指缩放，或选每行想看的张数。','Scroll the library and open a photo. Pinch or choose how many fit in a row.','スクロールして、気になる一枚を開こう。ピンチか数字で列数を変更。')}</p>
    <div class="densities" role="group" aria-label="${label}">${icon('grid')}${[2,3,5,8,12].map(n=>'<button aria-pressed="'+(n===cols)+'" aria-label="'+label+' '+n+'">'+n+'</button>').join('')}</div></div>
    <div class="device phone">${S.shell()}<div class="glass">${S.stat()}
    <div class="phone-header"><strong>${t('照片','Photos','写真')}</strong><span>${library.length}</span>
    <button aria-label="${label}">${icon('grid',16)}</button><button aria-label="${t('切换外观','Theme','外観')}">${icon('aperture',18)}</button></div>
    <div class="library" style="--cols:${cols}">${library.map(p=>'<button>'+S.image(p)+'</button>').join('')}</div>
    <div class="phone-tabs">${[['image','gallery',t('照片','Photos','写真')],['calendar','journal',t('日历','Journal','日記')],['heart','pick',t('挑片','Pick','選別')],['album','albums',t('相册','Albums','アルバム')]].map(([i,k,l])=>'<a href="#'+S.lang+'/'+k+'" data-go="'+k+'">'+icon(i)+l+'</a>').join('')}</div></div></div>`;
  const lib=$('.library'),density=[...phone.querySelectorAll('.densities button')];
  const change=n=>{
    const first=Math.floor(lib.scrollTop/(lib.firstElementChild.offsetHeight+3))*cols;
    cols=n;lib.style.setProperty('--cols',cols);
    density.forEach(b=>b.setAttribute('aria-pressed',+b.textContent===n));
    lib.scrollTop=lib.children[first]?.offsetTop-lib.offsetTop||0;
    measure();
  };
  density.forEach(b=>b.onclick=()=>change(+b.textContent));
  $('.phone-header button').onclick=()=>change(+density[(density.findIndex(b=>+b.textContent===cols)+1)%density.length].textContent);
  $('.phone-header button:last-child').onclick=S.theme;
  [...lib.children].forEach((b,i)=>b.onclick=()=>S.open(library[i],library,b));
  lib.scrollTop=scroll;
  lib.onscroll=()=>{pan=lib.scrollTop;refresh()};
  let distance;
  const gap=e=>Math.hypot(e.touches[0].clientX-e.touches[1].clientX,e.touches[0].clientY-e.touches[1].clientY);
  lib.ontouchstart=e=>{if(e.touches.length===2)distance=gap(e)};
  lib.ontouchmove=e=>{
    if(e.touches.length!==2||!distance)return;
    if(e.cancelable)e.preventDefault();
    const d=gap(e),idx=density.findIndex(b=>+b.textContent===cols);
    if(Math.abs(d-distance)>36){density[idx+(d>distance?-1:1)]?.click();distance=d}
  };
}

// The top print is the only live drag target. Pending deletions are just demo decisions.
const stack=chosen('day peak dawn path garden cherry');
let history=[],results=false,drag;
const versus=document.createElement('dialog');
versus.id='versus';document.body.append(versus);
versus.onclick=e=>{if(e.target===versus)versus.close()};
function compare(){
  const a=stack[history.length%stack.length],b=stack[(history.length+1)%stack.length];
  versus.innerHTML='<button class="disc exit" aria-label="'+t('关闭','Close','閉じる')+'">'+icon('close')+'</button><section>'+S.image(a)+S.image(b)+'</section><p>'+S.title(a)+'　 /　'+S.title(b)+'</p>';
  versus.querySelector('button').onclick=()=>versus.close();
  [...versus.querySelectorAll('img')].forEach((img,i)=>img.onclick=()=>S.open([a,b][i],[a,b],img));
  versus.showModal();
}
function action(key){
  if(key==='compare')return compare();
  if(key==='undo')history.pop();
  if(key==='reset')history=[];
  results=key==='results'&&!results;
  renderPick();
}
function renderPick(){
  drag=null;
  const n=history.length,show=results||n===stack.length;
  const keep=stack.filter((_,i)=>history[i]===true);
  const control=(id,s,label,disable=false)=>'<button data-act="'+id+'" '+(disable?'disabled':'')+'>'+icon(s,17)+label+'</button>';
  pick.innerHTML=`<div><div class="kicker">02 / 07　${t('挑片','Culling','写真選び')}　·　${n} / ${stack.length}</div>
    <h2 aria-live="polite">${show?t('保留了 '+keep.length+' 张。',keep.length+' kept.',keep.length+' 枚を選択。'):t('左滑保留，右滑待删。','Left to keep. Right to flag.','左で残す、右で削除候補。')}</h2></div>
    <div class="deck"></div>
    <div class="pick-actions">${show?'<button class="btn" data-act="'+(n===stack.length?'reset':'results')+'">'+(n===stack.length?t('再挑一次','Start again','もう一度'):t('继续挑片','Continue','続ける'))+'</button>':
    '<button class="btn" data-act="keep">'+icon('left')+t('保留','Keep','残す')+'</button><button class="soft reject" data-act="flag">'+t('待删除','Flag','削除候補')+icon('right')+'</button>'}</div>
    <div class="deck-tools">${control('undo','undo',t('撤销','Undo','戻す'),!n)}
    ${show?'':control('compare','compare',t('对比','Compare','比較'))+control('results','album',t('结果','Results','結果'))+control('reset','reset',t('重来','Reset','リセット'))}</div>`;
  const deck=$('.deck');
  if(show){
    deck.innerHTML='<div class="result">'+(keep.length?keep.map(p=>'<button>'+S.image(p)+'</button>').join(''):'<p>'+t('还没有保留照片','No photos kept yet','残した写真はありません')+'</p>')+'</div>';
    [...deck.querySelectorAll('button')].forEach((b,i)=>{
      b.onclick=()=>S.open(keep[i],keep,b);
      if(S.motion)b.animate([{transform:'translateY(70%) rotate(14deg)',opacity:0},{transform:'none',opacity:1}],{duration:420,delay:55*i,fill:'backwards'});
    });
  }else{
    for(let i=Math.min(2,stack.length-1-n);i>=0;i--){
      const b=document.createElement('button');b.className='deck-card';b.inert=!!i;
      b.style.transform=under(i,0);b.innerHTML=S.image(stack[n+i])+'<span></span>';deck.append(b);
    }
    const card=deck.lastChild;
    card.onpointerdown=e=>{
      if(!e.isPrimary||e.button!==0)return;
      card.getAnimations().forEach(a=>a.cancel());
      drag={x:e.clientX,t:e.timeStamp,dx:0,speed:0};
      card.setPointerCapture(e.pointerId);
    };
    card.onpointermove=e=>{
      if(!drag||!e.isPrimary)return;
      const x=e.clientX-drag.x;
      drag.speed=(x-drag.dx)/Math.max(1,e.timeStamp-drag.t);
      drag.t=e.timeStamp;drag.dx=x;
      const k=Math.min(1,Math.abs(x)/(.32*deck.clientWidth));
      card.style.transform=move(x);
      const badge=card.lastChild;badge.classList.toggle('no',x>0);
      badge.textContent=x<0?t('保留','Keep','残す'):t('待删除','Flag','削除候補');badge.style.opacity=k;
      if(card.previousSibling)card.previousSibling.style.transform=under(1,k);
    };
    card.onpointerup=e=>{
      if(!drag||!e.isPrimary)return;
      const {dx,speed,t:stamp}=drag;drag=null;
      if(Math.abs(dx)>deck.clientWidth*.24||Math.abs(dx)>26&&Math.abs(speed)>.55&&e.timeStamp-stamp<95)choose(dx<0,speed);
      else{
        rebound(card);
        if(Math.abs(dx)<5)S.open(stack[n],stack,card);
      }
    };
    card.onpointercancel=()=>{drag=null;rebound(card)};
    card.onclick=e=>{if(!e.detail)S.open(stack[n],stack,card)};
  }
  pick.querySelectorAll('[data-act]').forEach(b=>b.onclick=()=>{
    const k=b.dataset.act;
    if(['keep','flag'].includes(k))choose(k==='keep');
    else action(k);
  });
}
function move(x){return 'translateX('+x+'px) rotate('+x*.045+'deg)'}
function under(i,k){return 'translateY('+i*-5+'px) rotate('+([0,-4,5][i]*(1-k))+'deg) scale('+(1-i*.024*(1-k))+')'}
function rebound(card){
  if(S.motion)card.animate([{transform:card.style.transform},{transform:'none'}],{duration:400,easing:'cubic-bezier(.18,.96,.28,1.24)'});
  card.style.transform='none';card.lastChild.style.opacity=0;
  if(card.previousSibling)card.previousSibling.style.transform=under(1,0);
}
function choose(keep,speed=0){
  const card=$('.deck-card:not(.gone):last-of-type');
  if(!card)return;
  const focused=pick.contains(document.activeElement);
  const from=card.style.transform;
  history.push(keep);renderPick();
  if(focused)$('.pick-actions button').focus({preventScroll:true});
  if(!S.motion)return;
  card.inert=true;card.classList.add('gone');
  $('.deck').prepend(card);card.style.zIndex='4';
  card.animate([{transform:from},{transform:move((keep?-1:1)*innerWidth),opacity:0}],{duration:Math.max(260,480-Math.abs(speed)*100),easing:'cubic-bezier(.25,.65,.45,1)'}).onfinish=()=>card.remove();
  const next=$('.deck').lastChild;
  if(next?.classList.contains('deck-card'))next.animate([{transform:under(1,.1)},{transform:'none'}],{duration:290,easing:'ease-out'});
}
window.addEventListener('keydown',e=>{
  if(pick.inert||$('dialog[open]')||e.target.closest('input,textarea,select')||e.repeat)return;
  if(e.key==='ArrowLeft'||e.key==='ArrowRight'){e.preventDefault();choose(e.key==='ArrowLeft')}
  if(e.key.toLowerCase()==='z'&&history.length)action('undo');
});

// Positions are composed in screen space, then projected back onto different depth planes.
const wide=[
 [10,34,24,.69,-12,13,6, .087],[30,21,10,1.15,9,-9,-9,-.08],[57,19,14,.65,-7,8,5,-.14],
 [81,25,14,1.12,12,-12,8,.025],[96,56,20,.81,9,-15,-4,.09],
 [74,79,21,.76,-10,14,5,.06],[22,79,21,.8,10,-11,4,.106],
 [40,81,10,.84,-11,9,-12,-.12],[3,66,12,.85,-7,-10,9,-.055]
];
const narrow=[
 [12,25,41,.74,-12,10,6,.07],[40,16,18,1.1,9,-8,0,-.08],[67,20,26,.76,-7,8,3,-.12],
 [96,29,27,1.2,12,-9,8,0],[98,58,24,1,9,-12,0,.07],
 [76,77,39,.83,-10,13,4,.06],[15,75,40,.87,11,-11,5,.085],
 [48,68,18,.86,-8,8,-6,-.08],[1,53,15,1,-8,-9,6,-.05]
];
let w,h,focal,targets=[],request=0,lastTime=0,hover=-1,mx=0,my=0,x=0,y=0,drawGL;
const lift=main.map(()=>0);
const clamp=x=>Math.min(1,Math.max(0,x)),ease=x=>(x=clamp(x),x*x*(3-2*x)),mix=(a,b,k)=>a+(b-a)*k;
function aim(i){hover=i;refresh()}
function refresh(){if(!request&&!document.hidden)request=requestAnimationFrame(render)}
function measure(){
  track.resize();
  const root=$('#voyage .sticky'),model=$('#browsePhone .device');
  w=root.clientWidth;h=root.clientHeight;focal=Math.max(890,w*.96);
  space.style.setProperty('--lens',focal+'px');
  model.style.transform='none';
  const rect=root.getBoundingClientRect();
  pan=$('.library').scrollTop;
  targets=main.map((p,i)=>{
    const b=$('.library').children[i].getBoundingClientRect();
    return {x:b.left+b.width/2-w/2,y:b.top-rect.top+b.height/2-h/2+pan,w:b.width,h:b.height};
  });
  refresh();
}
function render(now){
  request=0;
  const progress=track.progress();
  if(progress>3.25){phone.inert=pick.inert=space.inert=explore.inert=true;return}
  const p=S.motion?ease((progress-.03)/.88):+(progress>=.5);
  const q=S.motion?ease((progress-1.12)/.8):+(progress>1.5);
  const mobile=w<=760,coords=mobile?narrow:wide;
  const alpha=S.motion?1-Math.exp(-Math.min(40,now-lastTime)*.012):1;
  lastTime=now;
  x+=(mx-x)*alpha;y+=(my-y)*alpha;
  let animate=Math.abs(mx-x)+Math.abs(my-y)>.002;
  const visible=progress<.46;
  const viewing=$('#reader').open;
  space.inert=!visible;hero.inert=!visible;explore.inert=!visible;
  phone.inert=progress<.72||progress>1.47;pick.inert=progress<1.58||progress>2.72;
  hero.style.opacity=explore.style.opacity=1-ease(p*2.4);
  hero.style.transform='translate(-50%,-50%) scale('+(1-p*.36)+')';
  const model=phone.querySelector('.device');
  phone.style.opacity=clamp((p-.22)*2.5)*(1-ease(q*1.4));
  phone.style.visibility=p===0||q===1?'hidden':'visible';
  model.style.transform=p===1&&q===0?'none':'translate3d('+((1-p)*95)+'px,'+((1-p)*h*.5)+'px,'+(-350*(1-p+q))+'px) rotateY('+((p-1)*54+q*34)+'deg) rotateX('+((1-p)*21)+'deg)';
  $('.description').style.transform='translateY('+((1-p+q)*80)+'px)';
  pick.style.opacity=clamp((q-.2)*2);pick.style.visibility=q===0?'hidden':'visible';
  pick.style.transform='translateZ('+(-420*(1-q))+'px) rotateX('+((1-q)*32)+'deg)';
  $('.deck').style.transform='translate3d('+((1-q)*(mobile?0:w*.22))+'px,0,'+(-240*(1-q))+'px) rotate('+((1-q)*-20)+'deg) scale('+(1-.75*(1-q))+')';
  space.hidden=p===1;
  if(p===1)return;
  const objects=coords.map(([u,v,sw,ar,rz,ry,rx,depth],i)=>{
    const c=targets[i],b=buttons[i];
    const active=(hover===i||viewing&&listPhoto(i))&&visible;
    const goal=active?1:0;
    lift[i]+=alpha*(goal-lift[i]);
    if(Math.abs(goal-lift[i])>.002)animate=true;
    const f=lift[i]*(1-p),k=1-p,away=viewing&&!active?.14:0;
    const bias=hover>=0&&visible?Math.max(0,1-Math.hypot(u-coords[hover][0],v-coords[hover][1])/45)*lift[hover]:0;
    const z=focal*(depth*k+f*.08-away);
    const ref=Math.min(w,h*(mobile?.81:1.68));
    const scale=1-z/focal;
    const base=sw*.01*ref*(1+f*.15-away);
    const width=mix(base*scale,c.w,p),height=mix(base*ar*scale,c.h,p);
    const shift=(depth+.2)*ref*.055;
    const repel=hover>=0?bias*.1:0;
    const X=(u-50)*.01*ref+x*shift+((u-(coords[hover]?.[0]??u))*repel)*ref/100;
    const Y=(v-50)*.01*h+y*shift+((v-(coords[hover]?.[1]??v))*repel)*h/100;
    const arc=Math.sin(p*Math.PI);
    const matrix=new DOMMatrix().translate(mix(X*scale,c.x,p),mix(Y*scale,c.y-pan,p)-f*14-arc*(i%3)*24,z+arc*80)
      .rotate((rx-y*3)*k*(1-f),((ry+x*4)*k*(1-f))+arc*(i%2?32:-32),rz*k*(1-f*.87));
    const edge=mix(Math.max(4,Math.min(width,height)*.041),0,p);
    const opacity=1-ease((p-.87)/.13);
    b.style.cssText='width:'+width+'px;height:'+height+'px;transform:translate(-50%,-50%) '+matrix.toString()+';--edge:'+edge+'px;z-index:'+Math.round(z+1000)+';opacity:'+opacity;
    return {i,matrix,w:width,h:height,edge,opacity,lift:k*(10+depth*42+f*11),aspect:main[i].w/main[i].h,blur:Math.max(0,-depth*10-.52)*(1-f)*k};
  });
  drawGL?.(objects,w,h,focal,+document.documentElement.classList.contains('dark'));
  if(animate)refresh();
}
function listPhoto(i){return $('#reader img').alt===S.title(main[i])}
$('#voyage').addEventListener('pointermove',e=>{
  if(e.pointerType!=='mouse'||space.inert||!S.motion)return;
  mx=e.clientX/w*2-1;my=e.clientY/h*2-1;refresh();
});
$('#voyage').onpointerleave=()=>{mx=my=0;aim(-1)};
function setup(){gallery();renderPick();buttons.forEach((b,i)=>{b.firstChild.alt=S.title(main[i]);b.setAttribute('aria-label',S.title(main[i]))});measure()}
setup();
drawGL=S.paper($('#space canvas'),buttons,refresh);
new ResizeObserver(measure).observe($('#voyage .sticky'));
new MutationObserver(refresh).observe($('#reader'),{attributes:true});
window.addEventListener('sprigtheme',refresh);
window.addEventListener('spriglang',setup);
document.addEventListener('visibilitychange',refresh);
window.addEventListener('scroll',refresh,{passive:true});
window.addEventListener('resize',refresh);
window.addEventListener('pageshow',refresh);
})();
