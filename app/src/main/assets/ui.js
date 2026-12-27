// Shared by the library (index.html) and the in-game menu (menu.html).
const $=id=>document.getElementById(id);
function el(tag,props,...kids){const e=Object.assign(document.createElement(tag),props);e.append(...kids);return e}
const btn=(text,onclick,cls='')=>el('button',{textContent:text,onclick,className:cls});

/** Moves the highlight to the nearest control in that direction. Returns false when there is none. */
function step(dx,dy,root,first){
 const a=document.activeElement,f=[...root.querySelectorAll('button,input,textarea')].filter(x=>x.offsetParent);
 if(!f.includes(a)){const t=first||f[0];if(t){t.focus();sfx('down')}return !!t}
 const mid=e=>{const r=e.getBoundingClientRect();return[r.x+r.width/2,r.y+r.height/2]},[x,y]=mid(a);
 let best,score=1e9;
 for(const e of f){const[p,q]=mid(e),along=(p-x)*dx+(q-y)*dy,off=Math.abs((p-x)*dy)+Math.abs((q-y)*dx);if(e!=a&&along>4&&along+off*2<score){best=e;score=along+off*2}}
 if(best){best.focus({preventScroll:true});best.scrollIntoView({block:'center',inline:'center',behavior:'smooth'})}
 sfx(best?dx>0?'right':dx<0?'left':dy<0?'up':'down':'edge');
 return !!best;
}
const ARROWS={ArrowLeft:[-1,0],ArrowRight:[1,0],ArrowUp:[0,-1],ArrowDown:[0,1]};

const INPUTS={A:'A',B:'B',X:'X',Y:'Y',L1:'L1',R1:'R1',L2:'L2',R2:'R2',THUMBL:'L3',THUMBR:'R3',START:'Start',SELECT:'Select',MODE:'Home button',
 UP:'D-pad up',DOWN:'D-pad down',LEFT:'D-pad left',RIGHT:'D-pad right',LS_UP:'Left stick up',LS_DOWN:'Left stick down',LS_LEFT:'Left stick left',LS_RIGHT:'Left stick right',
 RS_UP:'Right stick up',RS_DOWN:'Right stick down',RS_LEFT:'Right stick left',RS_RIGHT:'Right stick right'};
const GROUPS={Mouse:['Left click','Right click','Scroll up','Scroll down'],Tundra:['Menu','Home','None'],Common:['Up','Down','Left','Right','Space','Enter','Escape','Shift','Ctrl','Alt','Tab','Backspace'],
 Letters:[...'QWERTYUIOPASDFGHJKLZXCVBNM'],Numbers:[...'1234567890'],Symbols:[...",./;'-=[]\\`"],Function:Array.from({length:12},(_,i)=>'F'+(i+1))};
const nice=k=>k=='Home'?'Leave game':k=='Menu'?'Pause menu':k=='None'?'Nothing':k;

/** Button editor. save(map) runs after each change; done() closes it; forAll(map) makes it the default. Returns {back}. */
function editor(box,map,{title,save,done,forAll,said}){
 let picking=null;
 const set=changes=>{Object.assign(map,changes);save(map)};
 const dirs=(p,[u,d,l,r])=>({[p+'UP']:u,[p+'DOWN']:d,[p+'LEFT']:l,[p+'RIGHT']:r}),WASD=['W','S','A','D'],ARR=['Up','Down','Left','Right'];
 function list(focus){
  picking=null;
  const mouse=map._mouse||'off',next={off:'right',right:'left',left:'off'}[mouse],hide=mouse=='right'?'RS_':mouse=='left'?'LS_':'-';
  const top=el('div',{className:'row'},
   btn('Mouse: '+{off:'Off',right:'Right stick',left:'Left stick'}[mouse],()=>{set({_mouse:next,...(next=='right'&&map.R2!='Left click'?{R2:'Left click',L2:'Right click'}:{})});list('Mouse')}),
   ...(mouse=='off'?[]:[btn('Mouse speed: '+(map._speed||5),()=>{set({_speed:(map._speed||5)%10+1});list('Mouse speed')})]),
   btn('Move with WASD',()=>{set({...dirs('',WASD),...dirs('LS_',WASD)});list('Move with WASD');said('D-pad and left stick now press W, A, S and D')}),
   btn('Move with arrows',()=>{set({...dirs('',ARR),...dirs('LS_',ARR)});list('Move with arrows');said('D-pad and left stick now press the arrow keys')}),
   btn('Use for all games',()=>{forAll(map);said('New games will start with these buttons')}));
  const grid=el('div',{id:'keys'});
  for(const i in INPUTS){if(i.startsWith(hide))continue;const b=el('button',{onclick:()=>pick(i)},INPUTS[i],el('b',{textContent:nice(map[i]||'None')}));b.dataset.i=i;grid.append(b)}
  box.replaceChildren(el('h2',{textContent:title}),top,grid,el('div',{className:'row end'},btn('Done',done,'go')));
  const f=focus&&(box.querySelector(`[data-i="${focus}"]`)||[...top.children].find(b=>b.textContent.startsWith(focus)));
  (f||grid.firstChild).focus({preventScroll:true});(f||top).scrollIntoView({block:'center'});
 }
 function pick(i){
  picking=i;
  const now=map[i]||'None',all=el('div',{id:'pick'});
  for(const g in GROUPS)all.append(el('h2',{textContent:g}),el('div',{className:'row'},...GROUPS[g].map(k=>{const b=btn(nice(k),()=>{set({[i]:k});list(i)},k==now?'go now':'');return b})));
  box.replaceChildren(el('h2',{textContent:INPUTS[i]+' should press...'}),all,el('div',{className:'row end'},btn('Back',()=>list(i))));
  const f=box.querySelector('.now')||box.querySelector('#pick button');f.focus({preventScroll:true});f.scrollIntoView({block:'center'});
 }
 list();scrollTo(0,0);
 return{back(){if(!picking)return false;list(picking);return true}};
}

const BOOST={'':'Off',balanced:'Balanced',fast:'Fast'},nextBoost=b=>({'':'balanced',balanced:'fast',fast:''})[b||''];

// ---- Menu sounds: made here from ice-bell notes and snow, so there are no sound files ----
// Each note: [pitch, start, length, loudness, end pitch]. A pitch of 0 is a puff of snow; its end pitch is how bright it is.
const SOUNDS={
 left:[[1175,0,.07,.05]],right:[[1319,0,.07,.05]],up:[[1568,0,.07,.05]],down:[[988,0,.07,.05]],edge:[[150,0,.09,.13,95]],
 select:[[1047,0,.09,.07],[1568,.04,.16,.06]],back:[[1047,0,.08,.06],[698,.05,.16,.06]],open:[[0,0,.16,.05,2600],[784,.02,.12,.05],[1175,.08,.22,.05]],
 play:[[0,0,.45,.06,3800],[523,0,.16,.07],[784,.08,.16,.07],[1047,.16,.18,.07],[1568,.24,.5,.07]],
 tab:[[880,0,.06,.06,1320],[0,0,.08,.03,3000]],view:[[659,0,.08,.05],[880,.05,.08,.05],[659,.1,.12,.05]],sort:[[1319,0,.05,.05],[1175,.05,.05,.05],[1047,.1,.05,.05],[880,.15,.1,.05]],
 search:[[1760,0,.06,.05],[2093,.09,.14,.05]],add:[[392,0,.09,.1,784],[1175,.08,.2,.06]],added:[[784,0,.12,.06],[988,.09,.12,.06],[1319,.18,.3,.06]],
 love:[[1568,0,.12,.05],[1976,.06,.12,.05],[2349,.12,.12,.05],[3136,.18,.35,.04]],unlove:[[1568,0,.1,.05],[1175,.07,.2,.05]],
 on:[[698,0,.07,.06],[1397,.06,.18,.06]],off:[[1397,0,.07,.06],[698,.06,.18,.06]],
 calm:[[440,0,.2,.08,330]],boost:[[330,0,.22,.08,660],[1319,.16,.2,.05]],turbo:[[330,0,.3,.09,1320],[1568,.2,.12,.05],[2093,.27,.3,.05]],
 warn:[[523,0,.12,.08],[494,.13,.22,.08]],gone:[[0,0,.22,.12,900],[440,0,.3,.08,110]],error:[[311,0,.12,.1],[233,.12,.28,.1]],
 scan:[[0,0,.7,.07,1400],[587,.1,.5,.03,1175]],pause:[[1047,0,.1,.06],[784,.08,.1,.06],[523,.16,.3,.06]],resume:[[523,0,.1,.06],[784,.08,.1,.06],[1047,.16,.25,.06]],
 news:[[1047,0,.12,.06],[1319,.1,.12,.06],[1047,.2,.12,.06],[1760,.3,.45,.06]],hello:[[587,0,.12,.07,784],[988,.12,.25,.06]],talk:[[430,0,.05,.045,520]]
};
let soundOn=()=>false,audio,snow,rest,voiced=false,last=-99;
function sfx(name){
 voiced=true;
 const at=performance.now();
 if(!soundOn()||!SOUNDS[name]||at-last<30)return; // one press, one sound: the first wins
 last=at;
 try{
  audio=audio||new AudioContext();
  const go=()=>SOUNDS[name].forEach(n=>note(...n));
  if(audio.state=='running')go();else audio.resume().then(()=>{if(performance.now()-at<200)go()}).catch(()=>{}); // too late: better silent
  clearTimeout(rest);rest=setTimeout(()=>audio.suspend(),20000); // nobody is pressing anything: let the speaker sleep
 }catch(e){}
}
function note(pitch,start,length,loud,end){
 const t=audio.currentTime+.005+start,out=audio.createGain();
 out.gain.setValueAtTime(0,t);out.gain.linearRampToValueAtTime(loud,t+.004);out.gain.exponentialRampToValueAtTime(.0001,t+length);out.connect(audio.destination);
 if(!pitch){
  if(!snow){snow=audio.createBuffer(1,audio.sampleRate,audio.sampleRate);const d=snow.getChannelData(0);for(let i=0;i<d.length;i++)d[i]=Math.random()*2-1}
  const s=audio.createBufferSource(),f=audio.createBiquadFilter();s.buffer=snow;f.type='bandpass';f.Q.value=.8;f.frequency.setValueAtTime(end/3,t);f.frequency.exponentialRampToValueAtTime(end,t+length*.6);
  s.connect(f).connect(out);s.start(t);s.stop(t+length);return;
 }
 for(const [k,v] of pitch>500?[[1,1],[2.76,.22]]:[[1,1]]){ // the second, higher tone makes it ring like ice
  const o=audio.createOscillator(),g=audio.createGain();o.type=pitch>500?'sine':'triangle';g.gain.value=v;
  o.frequency.setValueAtTime(pitch*k,t);if(end)o.frequency.exponentialRampToValueAtTime(end*k,t+length);
  o.connect(g).connect(out);o.start(t);o.stop(t+length);
 }
}
// A button with no sound of its own gets the plain one.
document.addEventListener('click',()=>voiced=false,true);
document.addEventListener('click',e=>{if(!voiced&&e.target.closest&&e.target.closest('button'))sfx('select')});
