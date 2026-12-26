(() => {
'use strict';
const $=q=>document.querySelector(q),{t,icon}=S;
const section=$('#sync'),pc=$('#windows'),box=$('#pairing'),desktop=$('#desktop');
let paired=false,offline=false,source=0,busy=false,flight,queue=[],serial=0;
const sample=key=>photos.find(p=>p.id===key);
const exports=[['portrait','sunset','garden','coffee2'],['street','forest','macro','lily']];
const srcs=()=>[t('应用及目录 · 相机','App + camera folder','アプリとカメラのフォルダ'),t('专用文件夹 · 成片','Exports folder','書き出しフォルダ')];
function setup(){
  section.innerHTML=`<div class="kicker">06 / 07　${t('成片同步 · 模拟','Export sync · Demo','写真同期・デモ')}</div>
  <h2>${t('手机存好，电脑收到。','Saved here. Ready there.','スマホから、パソコンへ。')}</h2>
  <div class="setup"><div class="phone device">${S.shell()}<div class="glass">${S.stat()}<img draggable="false"><span></span></div></div>
  <div class="wire"><b></b></div>
  <div class="screen device">${S.shell()}<div class="glass wall"></div></div></div>
  <p id="flow" aria-live="polite"></p>
  <div id="sync-controls">
  <select aria-label="${t('成片来源','Source','保存元')}">${srcs().map((s,i)=>'<option value="'+i+'">'+s+'</option>').join('')}</select>
  <button class="btn send"></button><button class="soft unplug"></button>
  <button class="disc restart" aria-label="${t('重来','Reset','リセット')}">${icon('reset')}</button></div>
  <p id="conditions">${t('两端在同一局域网主动配对，只发送选定来源的新成片。离线时请保留文件，重连后补传。日记留在本机，手机删除照片不影响电脑副本。','Pair on the same LAN. Only new exports from the selected source are sent. Keep files while offline for catch-up. Journals stay local. Deleting a phone photo leaves the PC copy intact.','同じ LAN でペアリングし、指定した保存元の新しい写真だけを送信。オフライン中は元の写真を残してください。再接続後に転送します。日記は端末内に残り、スマホで削除しても PC の写真は残ります。')}</p>`;
  const select=$('#sync-controls select');select.value=source;
  select.onchange=()=>{source=+select.value;update()};
  $('.send').onclick=()=>{
    if(!paired)paired=true;
    else if(queue.length&&!offline)return transmit();
    else queue.push(sample(exports[source][serial++%4]));
    update();
  };
  $('.restart').onclick=()=>{
    flight?.cancel();queue=[];serial=0;paired=offline=busy=false;
    S.received.length=0;update();window.dispatchEvent(new Event('sprigreceived'));
  };
  $('.unplug').onclick=()=>{
    offline=!offline;
    if(offline)flight?.cancel();
    busy=false;update();
    if(!offline&&queue.length)transmit();
  };
  update();measure();
}
function update(){
  const n=queue.length,m=S.received.length;
  const phone=$('#sync .phone img');
  const photo=queue[0]||S.received.at(-1)||sample('day');
  phone.src=photo.src;phone.alt=S.title(photo);
  $('#sync .phone .glass span').textContent=offline?t('离线','Offline','オフライン'):paired?t('已配对','Paired','接続済み'):'Android';
  const shots=[...['day','cherry','dawn','path','meadow','street','forest'].map(sample),...S.received].slice(-8);
  $('.wall').innerHTML=shots.map(p=>S.image(p)).join('')+(shots.length===7?'<span>'+icon('download')+'</span>':'');
  $('.setup').classList.toggle('connected',paired&&!offline&&busy);
  $('#flow').textContent=!paired?t('选择来源，在电脑上确认配对。','Choose a source and confirm on the PC.','保存元を選び、PC で接続を承認。'):
    offline?t('离线 · 待补传 '+n+' 张','Offline · '+n+' queued','オフライン・'+n+' 枚待機中'):
    busy?t('正在传输…','Sending…','転送中…'):n?t('已保存新成片','New export saved','新しい写真を保存しました'):
    m?t('电脑已接收 '+m+' 张',m+' received on Windows','PC で '+m+' 枚受信'):t('已配对 · 试着保存一张成片','Paired · Try saving an export','接続済み・写真を保存してみよう');
  $('.send').disabled=busy||n>=4&&offline;
  $('.send').textContent=!paired?t('确认配对','Confirm pairing','ペアリング'):n&&!offline?t('传输','Send','転送'):t('模拟新增照片','Save a new export','写真を追加');
  $('.unplug').disabled=!paired;$('.unplug').textContent=offline?t('恢复连接','Reconnect','再接続'):t('模拟离线','Go offline','オフライン');
  $('#sync-controls select').disabled=busy||n>0;
}
async function transmit(){
  if(!queue.length||offline||busy)return;
  busy=true;update();
  const card=new Image();card.src=queue[0].src;card.id='crossing';
  const dst=$('.wall').lastChild.getBoundingClientRect(),start=$('#sync .phone img').getBoundingClientRect();
  const origin=box.firstElementChild.getBoundingClientRect();
  card.style.cssText=`width:${start.width}px;height:${start.height}px;left:${start.left-origin.left}px;top:${start.top-origin.top}px`;
  box.firstElementChild.append(card);
  const x=dst.left-start.left+(dst.width-start.width)/2,y=dst.top-start.top+(dst.height-start.height)/2;
  const end='translate('+x+'px,'+y+'px) scale('+dst.width/start.width+','+dst.height/start.height+')';
  const run=flight=card.animate([
    {transform:'rotateY(24deg) rotateZ(-4deg)'},
    {transform:'translate3d('+x*.44+'px,-65px,300px) rotateY(-15deg) rotateZ(8deg)',offset:.45},
    {transform:end+' rotateY(-17deg)'}],{duration:S.motion?1260:0,easing:'cubic-bezier(.32,0,.21,1)'});
  try{await run.finished}catch{return}finally{card.remove()}
  if(run!==flight||offline)return;
  S.received.push(queue.shift());busy=false;update();
  window.dispatchEvent(new Event('sprigreceived'));transmit();
}
const prints=['sunset','cherry','day','portrait','meadow'].map(key=>{
  const image=new Image();image.loading='lazy';image.src=sample(key).src;image.alt='';
  $('.finish').append(image);return image;
});
const track=S.track(box,1,.17);
let from,frame;
function measure(){
  track.resize();
  const screen=$('.screen');
  const a=screen.getBoundingClientRect();
  desktop.style.transform='none';
  const b=desktop.getBoundingClientRect();
  from={dx:a.left-b.left+(a.width-b.width)/2,dy:a.top-b.top+(a.height-b.height)/2,k:a.width/b.width};
  render();
}
const clamp=n=>Math.max(0,Math.min(1,n));
function render(){
  frame=0;
  const progress=track.progress();
  const k=clamp((progress-.16)*1.25),s=S.motion?k*k*(3-2*k):+(k>.5);
  const intro=clamp(-progress*1.7);
  section.inert=s>.32||progress>1.65;pc.inert=s<.68;
  section.style.opacity=1-clamp((s-.07)*2.7);
  section.style.visibility=s===1?'hidden':'visible';
  if(S.motion){
    $('.setup').style.transform='translateY('+intro*145+'px) rotateX('+14*intro+'deg)';
    $('#sync .phone').style.translate=(-intro*190)+'px';
    $('.screen').style.translate=140*intro+'px';
  }
  pc.style.visibility=s===0?'hidden':'visible';pc.style.opacity=clamp(s*4);
  desktop.style.transform='translate('+from.dx*(1-s)+'px,'+from.dy*(1-s)+'px) rotateY('+(-17*(1-s))+'deg) scale('+(from.k+(1-from.k)*s)+')';
  pc.querySelector('h2').style.opacity=pc.querySelector('.kicker').style.opacity=clamp(s*2-1);
  const spread=S.motion?clamp(($('.finish').getBoundingClientRect().top/innerHeight-.25)*1.65):0;
  prints.forEach((img,i)=>img.style.transform='translate3d('+((i-2)*(21+54*spread))+'%,'+(-spread*70+(i%2?3:0))+'%,0) rotate('+(i-2)*(12+20*spread)+'deg)');
}
function schedule(){if(!frame)frame=requestAnimationFrame(render)}
setup();window.addEventListener('scroll',schedule,{passive:true});
// Observe the panel, not its parent whose scroll distance measure() changes.
new ResizeObserver(measure).observe(box.firstElementChild);
window.addEventListener('resize',schedule);
window.addEventListener('spriglang',setup);
})();
