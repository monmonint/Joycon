#pragma once
// Page web de secours servie par le pont (http://192.168.4.1)
static const char WEB_PAGE[] PROGMEM = R"HTML(<!doctype html>
<html lang="fr"><head><meta charset="utf-8">
<meta name="viewport" content="width=device-width,initial-scale=1,user-scalable=no">
<title>Joycon - Pont USB</title>
<style>
html,body{margin:0;height:100%;background:#0e1116;color:#fff;font-family:sans-serif;overflow:hidden;touch-action:none;user-select:none;-webkit-user-select:none}
#top{display:flex;align-items:center;gap:8px;padding:4px 8px;background:#1a1e24;font-size:13px}
#dot{width:10px;height:10px;border-radius:5px;background:#888}
#pad{position:relative;width:100vw;height:calc(100vh - 30px)}
.b{position:absolute;display:flex;align-items:center;justify-content:center;background:#2c313a;border-radius:50%;font-weight:bold;font-size:18px}
.b.on{background:#5a6472}
.w{border-radius:10px}
.st{position:absolute;border-radius:50%;background:#262b33}
.kn{position:absolute;border-radius:50%;background:#15181d;border:3px solid #6b7480;box-sizing:border-box}
small{color:#9aa3ae}
</style></head><body>
<div id="top"><span id="dot"></span><span id="st">Connexion…</span><span style="flex:1"></span><small>Pont USB Joycon</small></div>
<div id="pad"></div>
<script>
const BT={Y:0,X:1,B:2,A:3,L:4,ZL:5,R:6,ZR:7,MINUS:8,PLUS:9,L3:10,R3:11,HOME:12,CAPTURE:13,UP:14,DOWN:15,LEFT:16,RIGHT:17,SL:18,SR:19};
let buttons=0, lx=0, ly=0, rx=0, ry=0, seq=0;
const pad=document.getElementById('pad');
const els=[];
function mk(cls,label,x,y,w,h){const e=document.createElement('div');e.className='b '+cls;e.textContent=label;
 e.style.left=x+'%';e.style.top=y+'%';e.style.width=w+'%';e.style.height=h+'%';pad.appendChild(e);return e;}
// definition : [classe, label, x%, y%, w%, h%, bit ou role]
const defs=[
 ['w','ZL',1,1,13,12,'ZL'],['w','L',15,1,13,12,'L'],
 ['w','R',72,1,13,12,'R'],['w','ZR',86,1,13,12,'ZR'],
 ['w','−',36,2,8,10,'MINUS'],['','▣',46,2,7,10,'CAPTURE'],['','⌂',53,2,7,10,'HOME'],['w','+',62,2,8,10,'PLUS'],
 ['','X',86,20,10,18,'X'],['','Y',77,38,10,18,'Y'],['','A',95,38,10,18,'A'],['','B',86,56,10,18,'B'],
 ['','▲',9,50,8,15,'UP'],['','▼',9,80,8,15,'DOWN'],['','◀',1,65,8,15,'LEFT'],['','▶',17,65,8,15,'RIGHT'],
 ['','L3',30,80,7,13,'L3'],['','R3',63,80,7,13,'R3']
];
for(const d of defs){const e=mk(d[0],d[1],d[2],d[3],d[4],d[5]);els.push({e,bit:BT[d[6]],kind:'btn'});}
function stick(x,y,w,h,which){const s=document.createElement('div');s.className='st';s.style.left=x+'%';s.style.top=y+'%';s.style.width=w+'%';s.style.height=h+'%';
 const k=document.createElement('div');k.className='kn';k.style.width='45%';k.style.height='45%';k.style.left='27.5%';k.style.top='27.5%';s.appendChild(k);pad.appendChild(s);
 els.push({e:s,kind:which,knob:k});}
stick(24,18,20,55,'ls');stick(43,18,20,55,'rs');
// A est a droite : corrige debordement
const touches={};
function hit(t){for(const o of els){const r=o.e.getBoundingClientRect();if(t.clientX>=r.left&&t.clientX<=r.right&&t.clientY>=r.top&&t.clientY<=r.bottom)return o;}return null;}
function setBtn(o,on){if(on){buttons|=(1<<o.bit);o.e.classList.add('on');}else{buttons&=~(1<<o.bit);o.e.classList.remove('on');}}
function moveStick(o,t){const r=o.e.getBoundingClientRect();const cx=r.left+r.width/2, cy=r.top+r.height/2;const rad=Math.min(r.width,r.height)/2*0.6;
 let dx=t.clientX-cx, dy=t.clientY-cy;const d=Math.hypot(dx,dy);if(d>rad){dx*=rad/d;dy*=rad/d;}
 o.knob.style.transform='translate('+(dx)+'px,'+(dy)+'px)';
 let nx=dx/rad, ny=-dy/rad; if(Math.hypot(nx,ny)<0.08){nx=0;ny=0;}
 if(o.kind==='ls'){lx=nx;ly=ny;}else{rx=nx;ry=ny;}}
function resetStick(o){o.knob.style.transform='';if(o.kind==='ls'){lx=0;ly=0;}else{rx=0;ry=0;}}
pad.addEventListener('touchstart',e=>{e.preventDefault();for(const t of e.changedTouches){const o=hit(t);if(!o)continue;touches[t.identifier]=o;if(o.kind==='btn')setBtn(o,true);else moveStick(o,t);}},{passive:false});
pad.addEventListener('touchmove',e=>{e.preventDefault();for(const t of e.changedTouches){const o=touches[t.identifier];if(o&&o.kind!=='btn')moveStick(o,t);}},{passive:false});
function end(e){for(const t of e.changedTouches){const o=touches[t.identifier];if(!o)continue;delete touches[t.identifier];if(o.kind==='btn')setBtn(o,false);else resetStick(o);}}
pad.addEventListener('touchend',end);pad.addEventListener('touchcancel',end);
// souris (PC) : test simple
pad.addEventListener('mousedown',e=>{const o=hit(e);if(!o)return;touches.m=o;if(o.kind==='btn')setBtn(o,true);else moveStick(o,e);});
pad.addEventListener('mousemove',e=>{const o=touches.m;if(o&&o.kind!=='btn')moveStick(o,e);});
window.addEventListener('mouseup',e=>{const o=touches.m;if(!o)return;delete touches.m;if(o.kind==='btn')setBtn(o,false);else resetStick(o);});
let busy=false, okOnce=false;
function setSt(t,c){document.getElementById('st').textContent=t;document.getElementById('dot').style.background=c;}
setInterval(()=>{if(busy)return;busy=true;const b=new ArrayBuffer(16);const d=new DataView(b);
 d.setUint8(0,0x4A);d.setUint8(1,0x43);d.setUint8(2,1);d.setUint8(3,0);d.setUint32(4,buttons,true);
 d.setUint16(8,i16(lx),true);d.setUint16(10,i16(ly),true);d.setUint16(12,i16(rx),true);d.setUint16(14,i16(ry),true);
 fetch('/in',{method:'POST',body:b}).then(r=>{if(!okOnce){okOnce=true;setSt('Connecté au pont','#4cd964');}}).catch(()=>{okOnce=false;setSt('Déconnecté, nouvel essai…','#ff453a');}).finally(()=>{busy=false;});seq++;},25);
</script></body></html>)HTML";
