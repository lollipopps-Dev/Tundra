// Shared by the library (index.html) and the in-game menu (menu.html).
const $=id=>document.getElementById(id);
function el(tag,props,...kids){const e=Object.assign(document.createElement(tag),props);e.append(...kids);return e}
const btn=(text,onclick,cls='')=>el('button',{textContent:text,onclick,className:cls});

/** Moves the highlight to the nearest control in that direction. Returns false when there is none. */
function step(dx,dy,root,first){
 const a=document.activeElement,f=[...root.querySelectorAll('button,input,textarea')].filter(x=>x.offsetParent);
 if(!f.includes(a)){const t=first||f[0];if(t)t.focus();return !!t}
 const mid=e=>{const r=e.getBoundingClientRect();return[r.x+r.width/2,r.y+r.height/2]},[x,y]=mid(a);
 let best,score=1e9;
 for(const e of f){const[p,q]=mid(e),along=(p-x)*dx+(q-y)*dy,off=Math.abs((p-x)*dy)+Math.abs((q-y)*dx);if(e!=a&&along>4&&along+off*2<score){best=e;score=along+off*2}}
 if(best){best.focus({preventScroll:true});best.scrollIntoView({block:'center',behavior:'smooth'})}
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
