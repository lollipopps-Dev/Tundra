/* Runs inside every game page and frame, before the game. Turns Tundra's stick and buttons into mouse events,
   including the "locked" mouse that 3D games use for looking around. Off until a stick is set to Mouse. */
(()=>{
 if(window.__tundra)return;
 const top=window.parent===window,VERSION=1;
 let on=false,x=innerWidth/2,y=innerHeight/2,buttons=0,over=null,downOn=null,locked=null,lockFrame=null,arrow,hide;
 const bit=b=>b==0?1:b==2?2:4;
 function fire(type,target,button=0,extra={}){
  const kind=type.startsWith('pointer')?PointerEvent:type=='wheel'?WheelEvent:MouseEvent,quiet=/enter$|leave$/.test(type);
  return target.dispatchEvent(new kind(type,{bubbles:!quiet,cancelable:!quiet,composed:true,view:window,clientX:x,clientY:y,screenX:x,screenY:y,
   button:/move|over|out|enter|leave/.test(type)&&type!='wheel'?(type[0]=='p'?-1:0):button,buttons,pointerId:1,pointerType:'mouse',isPrimary:true,...extra}));
 }
 function both(name,target,button,extra){fire('pointer'+name,target,button,extra);return fire('mouse'+name,target,button,extra)}
 const deep=()=>{let e=document.elementFromPoint(x,y),n;while(e&&e.shadowRoot&&(n=e.shadowRoot.elementFromPoint(x,y))&&n!=e)e=n;return e||document.documentElement};
 const isFrame=e=>e&&/^(IFRAME|FRAME)$/.test(e.tagName);
 function pass(frame,m){
  const r=frame.getBoundingClientRect();
  frame.contentWindow.postMessage({__tundra:{...m,x:x-r.left-frame.clientLeft,y:y-r.top-frame.clientTop}},'*');
 }
 function act(m){
  if(m.k=='on'){on=m.v;if(!on){unlock();if(arrow)arrow.remove()}for(const f of document.querySelectorAll('iframe,frame'))f.contentWindow&&f.contentWindow.postMessage({__tundra:m},'*');return}
  on=true;
  const held=locked||lockFrame;
  if(m.x!=null){x=m.x;y=m.y}
  else if(m.k=='move'&&!held){x=Math.max(0,Math.min(innerWidth-1,x+m.dx));y=Math.max(0,Math.min(innerHeight-1,y+m.dy))}
  if(top)draw(!held);
  if(lockFrame&&lockFrame.isConnected)return pass(lockFrame,m);
  lockFrame=null;
  if(locked&&!locked.isConnected)unlock();
  const t=locked||deep();
  if(isFrame(t))return pass(t,m);
  if(m.k=='move'){
   if(t!=over&&!locked){
    if(over&&over.isConnected){both('out',over,0,{relatedTarget:t});for(let e=over;e&&!e.contains(t);e=e.parentElement)both('leave',e)}
    both('over',t,0,{relatedTarget:over});const path=[];for(let e=t;e&&!(over&&e.contains(over));e=e.parentElement)path.unshift(e);path.forEach(e=>both('enter',e));
    over=t;
   }
   both('move',t,0,{movementX:m.dx,movementY:m.dy});
  }else if(m.k=='down'){
   buttons|=bit(m.b);downOn=t;
   if(both('down',t,m.b,{detail:1})){const f=t.closest&&t.closest('a[href],button,input,textarea,select,[tabindex],[contenteditable]');window.focus();if(f)f.focus();else if(document.activeElement&&document.activeElement!=document.body)document.activeElement.blur()}
  }else if(m.k=='up'){
   buttons&=~bit(m.b);both('up',t,m.b,{detail:1});
   if(downOn){let c=downOn;while(c&&!c.contains(t))c=c.parentElement;if(c)fire(m.b==2?'contextmenu':m.b?'auxclick':'click',c,m.b,{detail:1})}
   downOn=null;
  }else if(m.k=='wheel'){
   if(fire('wheel',t,0,{deltaY:m.d,deltaMode:0})){let e=t;while(e&&!(e.scrollHeight>e.clientHeight+1&&/auto|scroll/.test(getComputedStyle(e).overflowY)))e=e.parentElement;(e||window).scrollBy(0,m.d)}
  }
 }
 function draw(show){
  if(!arrow){
   arrow=document.createElement('div');arrow.setAttribute('aria-hidden','true');
   arrow.style.cssText='all:initial;position:fixed;left:0;top:0;width:24px;height:28px;z-index:2147483647;pointer-events:none;transition:opacity .25s;filter:drop-shadow(0 1px 2px #000a)';
   const ns='http://www.w3.org/2000/svg',s=document.createElementNS(ns,'svg'),p=document.createElementNS(ns,'path'),q=document.createElementNS(ns,'path');
   s.setAttribute('viewBox','0 0 24 28');s.setAttribute('width','24');s.setAttribute('height','28');
   p.setAttribute('d','M2 2V23L8 18 12 26 16 24 12 16H20Z');p.setAttribute('fill','#eaf6ff');p.setAttribute('stroke','#0b1622');p.setAttribute('stroke-width','1.6');p.setAttribute('stroke-linejoin','round');
   q.setAttribute('d','M2 2L20 16H12Z');q.setAttribute('fill','#7fd4ff');s.append(p,q);arrow.append(s);
  }
  if(!arrow.isConnected)(document.body||document.documentElement).append(arrow);
  arrow.style.transform=`translate(${x-2}px,${y-2}px)`;arrow.style.opacity=show?1:0;
  clearTimeout(hide);if(show)hide=setTimeout(()=>arrow.style.opacity=0,4000);
 }
 // ---- Locked mouse: Android's web engine for apps has none, so games get this one ----
 const tell=v=>{if(!top)parent.postMessage({__tundraLock:v},'*')};
 function unlock(){if(!locked)return;locked=null;tell(false);queueMicrotask(()=>document.dispatchEvent(new Event('pointerlockchange',{bubbles:true})))}
 const real=Element.prototype.requestPointerLock,realExit=Document.prototype.exitPointerLock,was=Object.getOwnPropertyDescriptor(Document.prototype,'pointerLockElement');
 Element.prototype.requestPointerLock=function(...a){
  if(!on)return real?real.apply(this,a):Promise.reject(new DOMException('Not supported','NotSupportedError'));
  locked=this;tell(true);if(top)draw(false);
  return new Promise(r=>setTimeout(()=>{document.dispatchEvent(new Event('pointerlockchange',{bubbles:true}));r()},0));
 };
 Document.prototype.exitPointerLock=function(){if(locked)unlock();else if(realExit&&!on)realExit.call(this)};
 Object.defineProperty(Document.prototype,'pointerLockElement',{configurable:true,enumerable:true,get(){return locked||(was&&was.get?was.get.call(this):null)}});
 addEventListener('keydown',e=>{if(e.key=='Escape'&&locked)unlock()});
 addEventListener('message',e=>{
  const d=e.data;if(!d||typeof d!='object')return;
  if(d.__tundra&&!top&&e.source===parent){e.stopImmediatePropagation();act(d.__tundra)}
  else if('__tundraLock' in d){
   e.stopImmediatePropagation();
   for(const f of document.querySelectorAll('iframe,frame'))if(f.contentWindow===e.source){lockFrame=d.__tundraLock?f:null;tell(d.__tundraLock);if(top)draw(!lockFrame)}
  }
 },true);
 // ---- Tell Tundra about live connections (multiplayer), and about servers that never answer ----
 const report=s=>console.debug('__tundra:'+s),where=u=>{try{return new URL(u,location.href).host}catch(e){return'?'}};
 if(window.WebSocket)window.WebSocket=new Proxy(window.WebSocket,{construct(T,a,N){
  report('live');const s=Reflect.construct(T,a,N),h=where(a[0]);let up=false;
  s.addEventListener('open',()=>{up=true;report('open '+h)});s.addEventListener('close',()=>{if(!up)report('fail '+h)});
  return s;
 }});
 if(window.RTCPeerConnection)window.RTCPeerConnection=new Proxy(window.RTCPeerConnection,{construct(T,a,N){report('live');return Reflect.construct(T,a,N)}});
 // ---- Older Unity games stop on a "not supported on mobiles" box. Skip it when 3D graphics work. ----
 let unity;
 try{Object.defineProperty(window,'UnityLoader',{configurable:true,enumerable:true,get:()=>unity,set(v){
  unity=v;
  if(v&&typeof v.compatibilityCheck=='function'&&!v.compatibilityCheck.tundra){
   const was=v.compatibilityCheck;
   v.compatibilityCheck=function(game,go,stop){return v.SystemInfo&&v.SystemInfo.hasWebGL&&typeof go=='function'?go():was.apply(this,arguments)};
   v.compatibilityCheck.tundra=true;
  }
 }})}catch(e){}
 Object.defineProperty(window,'__tundra',{value:{act,VERSION}});
})();
