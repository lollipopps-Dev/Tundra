/* Sharper covers on the graphics chip: the same network as Sharp.java, a hundred small steps with a pause after each, so the menus stay smooth.
   Every layer lives in one texture, as 4 x 4 squares that hold 4 of its 64 channels each. */
const Sharp=(()=>{
 const TILE=160,PAD=10,VS=`#version 300 es
void main(){gl_Position=vec4(gl_VertexID==1?3.:-1.,gl_VertexID==2?3.:-1.,0,1);}`,
 HEAD=`#version 300 es
precision highp float;precision highp int;precision highp sampler2D;
uniform sampler2D a;uniform ivec2 size,from;out vec4 color;`,
 LAYER=HEAD+`layout(std140) uniform K{mat4 k[144];vec4 bias,slope;};uniform int groups;
void main(){
 ivec2 p=ivec2(gl_FragCoord.xy)-from;vec4 v=bias;
 for(int t=0;t<9;t++){
  ivec2 q=p+ivec2(t%3-1,t/3-1);
  if(q.x<0||q.y<0||q.x>=size.x||q.y>=size.y)continue;
  for(int g=0;g<groups;g++)v+=k[g*9+t]*texelFetch(a,q+ivec2(g%4,g/4)*size,0);
 }
 color=mix(v,v*slope,lessThan(v,vec4(0)));
}`,
 LAST=HEAD+`uniform sampler2D pic;
void main(){
 ivec2 f=ivec2(gl_FragCoord.xy),p=f/4,s=f%4;int n=s.y*4+s.x;vec3 c=texelFetch(pic,p,0).rgb;
 for(int i=0;i<3;i++){int ch=i*16+n,g=ch/4;c[i]+=texelFetch(a,p+ivec2(g%4,g/4)*size,0)[ch%4];}
 color=vec4(c,1);
}`;
 let gl,layer,last,tex=[],pic,fbo,small,smallFbo,blocks=[],where;
 function program(fs){
  const p=gl.createProgram();
  for(const [t,s] of [[gl.VERTEX_SHADER,VS],[gl.FRAGMENT_SHADER,fs]]){const o=gl.createShader(t);gl.shaderSource(o,s);gl.compileShader(o);if(!gl.getShaderParameter(o,gl.COMPILE_STATUS))throw Error(gl.getShaderInfoLog(o));gl.attachShader(p,o)}
  gl.linkProgram(p);if(!gl.getProgramParameter(p,gl.LINK_STATUS))throw Error(gl.getProgramInfoLog(p));
  return p;
 }
 function texture(format,w,h){const t=gl.createTexture();gl.bindTexture(gl.TEXTURE_2D,t);gl.texStorage2D(gl.TEXTURE_2D,1,format,w,h);for(const k of [gl.TEXTURE_MIN_FILTER,gl.TEXTURE_MAG_FILTER])gl.texParameteri(gl.TEXTURE_2D,k,gl.NEAREST);return t}
 function target(t){const f=gl.createFramebuffer();gl.bindFramebuffer(gl.FRAMEBUFFER,f);gl.framebufferTexture2D(gl.FRAMEBUFFER,gl.COLOR_ATTACHMENT0,gl.TEXTURE_2D,t,0);if(gl.checkFramebufferStatus(gl.FRAMEBUFFER)!=gl.FRAMEBUFFER_COMPLETE)throw Error('no float pictures');return f}
 /** bytes: sharp.bin */
 function start(bytes){
  gl=document.createElement('canvas').getContext('webgl2',{antialias:false,powerPreference:'high-performance'});
  if(!gl||!gl.getExtension('EXT_color_buffer_float'))throw Error('no WebGL 2');
  const d=new DataView(bytes.buffer,bytes.byteOffset),n=d.getInt32(0);let at=4;
  const next=()=>{const h=d.getUint16(at),e=h>>10&31,m=h&1023,v=e?(1+m/1024)*2**(e-15):m/16777216;at+=2;return h>>15?-v:v},take=k=>Float32Array.from({length:k},next);
  const step=Math.ceil(9248/gl.getParameter(gl.UNIFORM_BUFFER_OFFSET_ALIGNMENT))*gl.getParameter(gl.UNIFORM_BUFFER_OFFSET_ALIGNMENT);
  blocks=[];
  for(let i=0;i<=n;i++){
   const outs=i==n?48:64,ins=i?64:3,w=take(outs*ins*9),b=take(outs),s=i<n?take(64):new Float32Array(64).fill(1),all=new Float32Array(step/4*outs/4);
   for(let o=0;o<outs;o++){
    const base=step/4*(o>>2);
    for(let c=0;c<ins;c++)for(let t=0;t<9;t++)all[base+((c>>2)*9+t)*16+(c&3)*4+(o&3)]=w[(o*ins+c)*9+t]; // a column for each channel that comes in
    all[base+2304+(o&3)]=b[o];all[base+2308+(o&3)]=s[o];
   }
   const buf=gl.createBuffer();gl.bindBuffer(gl.UNIFORM_BUFFER,buf);gl.bufferData(gl.UNIFORM_BUFFER,all,gl.STATIC_DRAW);blocks.push({buf,step,outs:outs/4,ins:i?16:1});
  }
  layer=program(LAYER);last=program(LAST);gl.uniformBlockBinding(layer,gl.getUniformBlockIndex(layer,'K'),0);
  const side=TILE+2*PAD;tex=[0,1].map(()=>texture(gl.RGBA16F,side*4,side*4));fbo=tex.map(target);small=texture(gl.RGBA8,side*4,side*4);smallFbo=target(small);
  where=(p,n)=>gl.getUniformLocation(p,n);
 }
 /** img: anything a canvas can draw. rest(): a promise to wait for between steps. Returns a canvas 4 times as large. */
 async function grow(img,w,h,rest){
  const src=document.createElement('canvas'),out=document.createElement('canvas');src.width=w;src.height=h;out.width=w*4;out.height=h*4;
  const read=src.getContext('2d',{willReadFrequently:true}),draw=out.getContext('2d');read.drawImage(img,0,0,w,h);
  for(let y=0;y<h;y+=TILE)for(let x=0;x<w;x+=TILE){
   const l=Math.max(0,x-PAD),t=Math.max(0,y-PAD),tw=Math.min(w,x+TILE+PAD)-l,th=Math.min(h,y+TILE+PAD)-t,cut=read.getImageData(l,t,tw,th);
   for(let i=3;i<cut.data.length;i+=4)cut.data[i]=0; // only red, green and blue go in
   pic=pic||gl.createTexture();gl.bindTexture(gl.TEXTURE_2D,pic);gl.texImage2D(gl.TEXTURE_2D,0,gl.RGBA8,tw,th,0,gl.RGBA,gl.UNSIGNED_BYTE,cut.data);
   for(const k of [gl.TEXTURE_MIN_FILTER,gl.TEXTURE_MAG_FILTER])gl.texParameteri(gl.TEXTURE_2D,k,gl.NEAREST);
   let from=pic,to=0;
   for(const b of blocks){
    gl.useProgram(layer);gl.bindFramebuffer(gl.FRAMEBUFFER,fbo[to]);gl.activeTexture(gl.TEXTURE0);gl.bindTexture(gl.TEXTURE_2D,from);
    gl.uniform1i(where(layer,'a'),0);gl.uniform2i(where(layer,'size'),tw,th);gl.uniform1i(where(layer,'groups'),b.ins);
    for(let g=0;g<b.outs;g++){gl.viewport(g%4*tw,(g>>2)*th,tw,th);gl.uniform2i(where(layer,'from'),g%4*tw,(g>>2)*th);gl.bindBufferRange(gl.UNIFORM_BUFFER,0,b.buf,g*b.step,9248);gl.drawArrays(gl.TRIANGLES,0,3)}
    gl.flush();from=tex[to];to=1-to;await rest();
    if(gl.isContextLost())throw Error('the graphics chip stopped');
   }
   gl.useProgram(last);gl.bindFramebuffer(gl.FRAMEBUFFER,smallFbo);gl.viewport(0,0,tw*4,th*4);gl.activeTexture(gl.TEXTURE1);gl.bindTexture(gl.TEXTURE_2D,pic);gl.activeTexture(gl.TEXTURE0);gl.bindTexture(gl.TEXTURE_2D,from);
   gl.uniform1i(where(last,'a'),0);gl.uniform1i(where(last,'pic'),1);gl.uniform2i(where(last,'size'),tw,th);gl.drawArrays(gl.TRIANGLES,0,3);
   const px=new ImageData(tw*4,th*4);gl.readPixels(0,0,tw*4,th*4,gl.RGBA,gl.UNSIGNED_BYTE,px.data);
   if(gl.getError())throw Error('the graphics chip said no');
   draw.putImageData(px,(l)*4,(t)*4,(x-l)*4,(y-t)*4,Math.min(TILE,w-x)*4,Math.min(TILE,h-y)*4);
   await rest();
  }
  // A chip that gets the sums wrong gives a picture that no longer looks like the old one.
  const a=look(src),b=look(out);let off=0;for(let i=0;i<a.length;i++)off+=Math.abs(a[i]-b[i]);
  if(off/a.length>12)throw Error('the graphics chip got it wrong');
  return out;
 }
 function look(c){const s=document.createElement('canvas');s.width=s.height=16;const g=s.getContext('2d');g.imageSmoothingQuality='high';g.drawImage(c,0,0,16,16);return g.getImageData(0,0,16,16).data}
 return{start,grow,stop(){if(gl){const e=gl.getExtension('WEBGL_lose_context');if(e)e.loseContext()}gl=pic=null}};
})();
