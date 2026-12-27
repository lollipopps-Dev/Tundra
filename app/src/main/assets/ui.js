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
  for(const i in INPUTS){if(i.startsWith(hide))continue;const b=el('button',{onclick:()=>{sfx('key');pick(i)}},INPUTS[i],el('b',{textContent:nice(map[i]||'None')}));b.dataset.i=i;grid.append(b)}
  box.replaceChildren(el('h2',{textContent:title}),top,grid,el('div',{className:'row end'},btn('Done',done,'go')));
  const f=focus&&(box.querySelector(`[data-i="${focus}"]`)||[...top.children].find(b=>b.textContent.startsWith(focus)));
  (f||grid.firstChild).focus({preventScroll:true});(f||top).scrollIntoView({block:'center'});
 }
 function pick(i){
  picking=i;
  const now=map[i]||'None',all=el('div',{id:'pick'});
  for(const g in GROUPS)all.append(el('h2',{textContent:g}),el('div',{className:'row'},...GROUPS[g].map(k=>{const b=btn(nice(k),()=>{sfx('bound');set({[i]:k});list(i)},k==now?'go now':'');return b})));
  box.replaceChildren(el('h2',{textContent:INPUTS[i]+' should press...'}),all,el('div',{className:'row end'},btn('Back',()=>list(i))));
  const f=box.querySelector('.now')||box.querySelector('#pick button');f.focus({preventScroll:true});f.scrollIntoView({block:'center'});
 }
 list();scrollTo(0,0);
 return{back(){if(!picking)return false;list(picking);return true}};
}

const BOOST={'':'Off',auto:'Auto',balanced:'Balanced',fast:'Fast'},nextBoost=b=>({'':'auto',auto:'balanced',balanced:'fast',fast:''})[b||''];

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
// More kinds, added in 0.0.12.
Object.assign(SOUNDS,{
 smart:[[523,0,.08,.05],[784,.06,.08,.05],[659,.12,.08,.05],[1319,.18,.25,.05]],
 yes:[[784,0,.08,.06],[1175,.05,.18,.06]],no:[[784,0,.08,.05],[587,.05,.16,.05]],copy:[[1760,0,.04,.05],[1760,.07,.1,.05]],keep:[[988,0,.07,.05],[1319,.05,.07,.05],[1976,.1,.22,.05]],
 type:[[1976,0,.035,.03]],erase:[[740,0,.05,.035,600]],cover:[[0,0,.12,.05,4200],[880,.05,.1,.05],[1480,.12,.25,.05]],get:[[1175,0,.1,.06,392],[587,.12,.2,.06,784]],
 key:[[659,0,.05,.05],[0,0,.04,.03,1800]],bound:[[659,0,.06,.05],[988,.05,.06,.05],[1319,.1,.18,.05]]
});
// Moving plays along a scale that fits the lobby music, so browsing sounds like a little tune.
const SCALE=[587,659,740,880,988,1175,1319,1480,1760,1976],STEPS={right:1,left:-1,up:2,down:-2};
// The other sounds have five faces each: another pitch from the same scale, another ring, a little echo.
const FACES=[[1,2.76],[1.122,2.76],[.891,3.9],[1.335,2],[1,3.9,.09]];
let place=4,lastFace={},ringing=2.76;
function faceOf(name){let f;do f=Math.floor(Math.random()*FACES.length);while(f==lastFace[name]);lastFace[name]=f;return FACES[f]}
/** The notes for this time: never the same face twice in a row. */
function notesFor(name){
 if(STEPS[name]){
  place+=STEPS[name];if(place<0||place>=SCALE.length)place=place<0?1:SCALE.length-2;
  ringing=[2.76,3.9,2][Math.floor(Math.random()*3)];
  const n=[[SCALE[place],0,.07,.05]];if(Math.random()<.2)n.push([SCALE[(place+2)%SCALE.length],.045,.09,.025]);return n;
 }
 if(name=='talk'){ringing=2;const f=360+Math.random()*170;return[[f,0,.05,.045,f*(.85+Math.random()*.4)]]}
 const [up,r,echo]=faceOf(name);ringing=r;
 const n=SOUNDS[name].map(([p,s,l,v,e])=>[p*up,s,l,v,e&&(p?e*up:e)]);
 if(echo){const t=n[n.length-1];n.push([t[0],t[1]+echo,t[2],t[3]*.35,t[4]])}
 return n;
}
let soundOn=()=>false,audio,snow,rest,voiced=false,last=-99;
function sfx(name){
 voiced=true;
 const at=performance.now();
 if(!soundOn()||!SOUNDS[name]&&!STEPS[name]||at-last<30)return; // one press, one sound: the first wins
 last=at;
 try{
  audio=audio||new AudioContext();
  const go=()=>notesFor(name).forEach(n=>note(...n));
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
 for(const [k,v] of pitch>500?[[1,1],[ringing,.22]]:[[1,1]]){ // the second, higher tone makes it ring like ice
  const o=audio.createOscillator(),g=audio.createGain();o.type=pitch>500?'sine':'triangle';g.gain.value=v;
  o.frequency.setValueAtTime(pitch*k,t);if(end)o.frequency.exponentialRampToValueAtTime(end*k,t+length);
  o.connect(g).connect(out);o.start(t);o.stop(t+length);
 }
}
// A button with no sound of its own gets a plain one: yes, no or select.
document.addEventListener('click',()=>voiced=false,true);
document.addEventListener('click',e=>{
 const b=!voiced&&e.target.closest&&e.target.closest('button');
 if(b)sfx(/^(Back|Cancel|Skip|Later|Close|Hide|None|Keep it)$/.test(b.textContent)?'no':/^(Done|Save|Finish|OK|Next|Resume|Let's do it|Update now)$/.test(b.textContent)?'yes':'select');
});
document.addEventListener('input',e=>{if(e.target.type!='file')sfx(/^delete/.test(e.inputType||'')?'erase':'type')});

// ---- Lobby music: a slow 53 second loop, played once into memory and then repeated ----
let tune,tuneOut,tuneOn=false,tuneMaking=null;
const playing=()=>tuneOn&&tune&&tune.state=='running';
function playMusic(){
 try{tune=tune||new AudioContext()}catch(e){return}
 tuneOn=true;tune.resume().catch(()=>{});
 (tuneMaking=tuneMaking||compose(tune.sampleRate>44100?32000:tune.sampleRate)).then(loop=>{
  if(!tuneOn)return;
  if(!tuneOut){tuneOut=tune.createGain();tuneOut.gain.value=0;tuneOut.connect(tune.destination);const s=tune.createBufferSource();s.buffer=loop;s.loop=true;s.connect(tuneOut);s.start()}
  fade(1,3);
 }).catch(()=>{});
}
function fade(to,seconds){const g=tuneOut.gain,t=tune.currentTime;g.cancelScheduledValues(t);g.setValueAtTime(g.value,t);g.linearRampToValueAtTime(to,t+seconds)}
function hush(){tuneOn=false;if(tune){if(tuneOut)fade(0,.05);setTimeout(()=>{if(!tuneOn)tune.suspend()},80)}}
/** Writes the loop. Notes that ring past the end are folded back to the start, so the seam cannot be heard. */
async function compose(rate){
 const beat=60/72,bar=4*beat,long=16*bar,tail=6,c=new OfflineAudioContext(2,Math.ceil((long+tail)*rate),rate);
 const all=c.createGain(),soft=c.createBiquadFilter();all.gain.value=.35;soft.type='lowpass';soft.frequency.value=2600;all.connect(soft).connect(c.destination);
 // a cave of ice: two slow echoes, left and right
 const send=c.createGain();send.gain.value=.34;
 for(const [time,side] of [[beat*.75,-.7],[beat*1.25,.7]]){const d=c.createDelay(3),f=c.createGain(),p=c.createStereoPanner();d.delayTime.value=time;f.gain.value=.38;p.pan.value=side;send.connect(d);d.connect(f).connect(d);d.connect(p).connect(all)}
 const hz=n=>440*2**((n-69)/12);
 const voice=(type,n,at,len,loud,rise,pan,wet,bend=0)=>{
  const o=c.createOscillator(),g=c.createGain(),p=c.createStereoPanner();o.type=type;o.frequency.value=hz(n);o.detune.value=bend;p.pan.value=pan;
  g.gain.setValueAtTime(0,at);g.gain.linearRampToValueAtTime(loud,at+rise);if(rise>.1)g.gain.setValueAtTime(loud,at+len-1.2);g.gain[rise>.1?'linearRampToValueAtTime':'exponentialRampToValueAtTime'](rise>.1?0:.0001,at+len);
  o.connect(g).connect(p).connect(all);if(wet)p.connect(send);o.start(at);o.stop(at+len+.02);
 };
 // Dadd9, Bm7, Gmaj7, A, D/F#, Em7, Gmaj7, Asus4: two bars each
 const chords=[[38,57,62,64,66],[35,57,62,66,69],[31,59,62,66,67],[33,57,61,64,69],[30,57,62,66,69],[28,55,59,62,67],[31,59,62,66,71],[33,57,62,64,69]];
 chords.forEach((h,i)=>{
  const at=i*2*bar,len=2*bar+1.4;
  voice('sine',h[0]+12,at,len,.11,.9,0,false);
  h.slice(1).forEach((n,k)=>{const side=(k-1.5)*.35;voice('triangle',n,at+k*.05,len,.034,1.4,side,false,-5);voice('sine',n+12,at+k*.05,len,.011,1.8,-side,true,5)});
 });
 // bells: [bar, beat, note]. The gaps matter as much as the notes.
 for(const [b,q,n] of [[0,1,78],[0,2.5,81],[1,0,76],[1,3,74],[2,1.5,78],[3,0,74],[3,2,69],[4,1,74],[4,2.5,78],[5,.5,83],[5,3,81],[6,1,76],[7,0,73],[7,2.5,76],[8,1,81],[8,3,86],[9,1.5,81],[10,.5,79],[10,2,83],[11,1,78],[12,1,74],[12,2,78],[12,3.5,81],[13,2,86],[14,1,81],[14,3,76],[15,1.5,74]]){
  const at=b*bar+q*beat,pan=Math.sin(b*7+q)*.5;voice('sine',n,at,2.6,.05,.006,pan,true);voice('sine',n+19,at,.9,.009,.004,pan,true);
 }
 const dry=await c.startRendering(),size=Math.round(long*rate),loop=c.createBuffer(2,size,rate);
 for(let k=0;k<2;k++){const from=dry.getChannelData(k),to=loop.getChannelData(k);to.set(from.subarray(0,size));for(let i=size;i<from.length;i++)to[i-size]+=from[i]}
 return loop;
}
