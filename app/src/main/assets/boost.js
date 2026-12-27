/* Tundra Boost. Runs before the game, in every frame, only when Boost is on. LEVEL is filled in by GameActivity.
   Games ask how dense the screen is and draw that many pixels. A smaller answer means less work; the picture is stretched to fit. */
(()=>{
 // Auto: counts pictures per second in four rounds of ten seconds, once the game has had time to load, and reports the middle one.
 if('WATCH'&&window.top===window){
  const rounds=[];let from=0,n=0,last=0;
  const tick=t=>{
   if(t-last>1000){from=t;n=0}else n++; // paused or loading: start the round again
   last=t;
   if(t-from>=1e4){rounds.push(n*1000/(t-from));from=t;n=0}
   if(rounds.length<4)requestAnimationFrame(tick);else console.debug('__speed:'+Math.round(rounds.sort((a,b)=>a-b)[1]));
  };
  setTimeout(()=>requestAnimationFrame(tick),2e4);
 }
 if(!'LEVEL')return;
 const fast='LEVEL'=='fast',real=Object.getOwnPropertyDescriptor(window,'devicePixelRatio');
 if(window.__tundraBoost||!real||!real.get)return;
 Object.defineProperty(window,'__tundraBoost',{value:'LEVEL'});
 Object.defineProperty(window,'devicePixelRatio',{configurable:true,enumerable:true,set(){},get(){
  const d=real.get.call(window);return Math.min(d,fast?Math.max(.6,d*.5):Math.max(.8,d*.7));
 }});
 // 3D pictures: ask for the strong graphics chip, and in Fast leave out edge smoothing, which costs a lot.
 for(const C of [window.HTMLCanvasElement,window.OffscreenCanvas]){
  if(!C)continue;
  const get=C.prototype.getContext;
  C.prototype.getContext=function(kind,o,...more){
   if(!/^(experimental-)?webgl2?$/.test(kind))return get.call(this,kind,o,...more);
   return get.call(this,kind,{...o,powerPreference:'high-performance',...(fast?{antialias:false}:{})},...more);
  };
 }
})();
