// Photographic paper: a thin closed mesh with rounded corners, cut edges,
// matte back and a reflective emulsion. World units are CSS pixels.
(() => {
'use strict';
const vertex=`#version 300 es
in vec3 point;
in float face;
uniform mat4 model;
uniform vec3 camera;
uniform vec2 size;
uniform float lift;
out vec2 uv;
out vec3 normal;
out vec3 world;
flat out float surface;
void main() {
  vec2 v=point.xy*size;
  surface=face;
  uv=point.xy+.5;
  if(face<0.) v*=1.8;
  float curl=lift*point.x*point.x;
  vec4 q=model*vec4(v,point.z+curl,1.);
  if(face<0.) q.xyz+=vec3(-lift*0.35,lift*1.05+6.,-4.);
  world=q.xyz;
  normal=mat3(model)*vec3(-2.*point.x*lift/size.x,0.,1.);
  float d=camera.z-q.z;
  gl_Position=vec4(q.xy*vec2(2.,-2.)*camera.z/camera.xy,d-100.,d);
}`;
const fragment=`#version 300 es
precision highp float;
in vec2 uv;
in vec3 normal;
in vec3 world;
flat in float surface;
uniform vec3 camera;
uniform vec2 size;
uniform float aspect,lift,night,fade,edge,defocus;
uniform sampler2D picture;
out vec4 color;
float grain(vec2 p) {return fract(52.982*fract(dot(p,vec2(.06711056,.00583715))))-.5;}
void main() {
  if(surface<0.){
    vec2 t=abs((uv-.5)*1.8)-.45;
    float d=max(0.,length(max(t,0.))-.05);
    float softness=.077+lift*.005;
    color=vec4(.075,.064,.035, (0.14+night*.2)*fade*exp(-d*d/(softness*softness)));return;
  }
  vec3 n=normalize(normal);
  vec3 l=normalize(vec3(-.45,-.72,1.));
  vec3 eye=normalize(vec3(0.,0.,camera.z)-world);
  float light=max(dot(n,l),0.);
  float sheen=pow(max(dot(reflect(-l,n),eye),0.),10.);
  vec3 paper=mix(vec3(1.,.993,.953),vec3(.89,.906,.89),night);
  vec3 base=paper*(.89+light*.14)+grain(gl_FragCoord.xy)*.024;
  if(surface==1.){
    vec2 margin=vec2(edge,edge)/size;
    vec2 coord=(uv-.5)/(1.-2.*margin);
    vec2 inner=size-2.*edge;
    float ratio=(inner.x/inner.y)/aspect;
    vec2 tex=coord*vec2(min(ratio,1.),min(1./ratio,1.))+.5;
    vec3 printColor=texture(picture,tex,defocus).rgb;
    vec2 w=(.5-abs(coord))*inner;
    float a=smoothstep(-.55,.55,min(w.x,w.y));
    base=mix(base,printColor*(.957+.057*light)+.055*sheen,a);
  }else if(surface==0.) base*=.67;
  color=vec4(base,fade);
}`;
function geometry(){
  const data=[],ring=[];
  for(let k=0;k<4;k++)for(let i=0;i<=5;i++){
    const a=(k+i/5)*Math.PI/2;
    ring.push([(k===0||k===3?.486:-.486)+Math.cos(a)*.014,(k<2?.486:-.486)+Math.sin(a)*.014]);
  }
  const add=(v,z,f)=>data.push(...v,z,f);
  for(let i=0;i<ring.length;i++){
    const a=ring[i],b=ring[(i+1)%ring.length];
    for(const f of [1,2]){
      const z=f===1?1:-1;
      add([0,0],z,f);add(a,z,f);add(b,z,f);
    }
    add(a,-1,0);add(b,-1,0);add(a,1,0);add(b,-1,0);add(b,1,0);add(a,1,0);
  }
  for(const p of [[0,0],[0,1],[1,0],[1,0],[0,1],[1,1]])add(p.map(x=>x-.5),0,-1);
  return new Float32Array(data);
}
S.paper=(canvas,nodes,refresh)=>{
  const weak=navigator.connection?.saveData||navigator.deviceMemory<=2||navigator.hardwareConcurrency<=2;
  if(weak||location.protocol==='file:'||!S.motion)return;
  const gl=canvas.getContext('webgl2',{antialias:true,alpha:true,premultipliedAlpha:false,failIfMajorPerformanceCaveat:true});
  if(!gl)return;
  const medium=matchMedia('(pointer:coarse)').matches||navigator.deviceMemory<=4||navigator.hardwareConcurrency<=6;
  let program,buffer,vertices,textures,uniforms={},valid=false,ratio;
  const parent=canvas.parentElement;
  const release=()=>{
    if(!valid)return;
    valid=false;gl.deleteBuffer(buffer);gl.deleteProgram(program);
    textures.forEach(t=>gl.deleteTexture(t));
    parent.classList.remove('lit');
  };
  function init(){
    program=gl.createProgram();
    for(const [type,code] of [[gl.VERTEX_SHADER,vertex],[gl.FRAGMENT_SHADER,fragment]]){
      const shader=gl.createShader(type);gl.shaderSource(shader,code);gl.compileShader(shader);
      if(!gl.getShaderParameter(shader,gl.COMPILE_STATUS)){console.warn(gl.getShaderInfoLog(shader));return}
      gl.attachShader(program,shader);gl.deleteShader(shader);
    }
    gl.linkProgram(program);
    if(!gl.getProgramParameter(program,gl.LINK_STATUS))return;
    gl.useProgram(program);
    vertices=geometry();
    buffer=gl.createBuffer();gl.bindBuffer(gl.ARRAY_BUFFER,buffer);gl.bufferData(gl.ARRAY_BUFFER,vertices,gl.STATIC_DRAW);
    for(const [name,count,offset] of [['point',3,0],['face',1,12]]){
      const i=gl.getAttribLocation(program,name);gl.enableVertexAttribArray(i);gl.vertexAttribPointer(i,count,gl.FLOAT,false,16,offset);
    }
    for(const key of ['model','camera','size','aspect','lift','night','fade','edge','defocus'])uniforms[key]=gl.getUniformLocation(program,key);
    textures=nodes.map(node=>{
      const image=node.firstChild;
      if(!image.naturalWidth)return null;
      const tex=gl.createTexture();gl.bindTexture(gl.TEXTURE_2D,tex);
      gl.texParameteri(gl.TEXTURE_2D,gl.TEXTURE_WRAP_S,gl.CLAMP_TO_EDGE);
      gl.texParameteri(gl.TEXTURE_2D,gl.TEXTURE_WRAP_T,gl.CLAMP_TO_EDGE);
      gl.texImage2D(gl.TEXTURE_2D,0,gl.RGBA,gl.RGBA,gl.UNSIGNED_BYTE,image);
      gl.generateMipmap(gl.TEXTURE_2D);return tex;
    });
    valid=true;
    if(textures.some(t=>!t)){release();return}
    gl.enable(gl.BLEND);gl.blendFuncSeparate(gl.SRC_ALPHA,gl.ONE_MINUS_SRC_ALPHA,gl.ONE,gl.ONE_MINUS_SRC_ALPHA);
    gl.enable(gl.DEPTH_TEST);gl.depthFunc(gl.LEQUAL);
    ratio=Math.min(devicePixelRatio,medium?1.15:1.75,Math.sqrt((medium?1300000:3300000)/(innerWidth*innerHeight)));
    refresh();
  }
  Promise.all(nodes.map(n=>n.firstChild.decode())).then(init).catch(release);
  canvas.addEventListener('webglcontextlost',e=>{e.preventDefault();valid=false;parent.classList.remove('lit')});
  canvas.addEventListener('webglcontextrestored',init);
  window.addEventListener('pagehide',e=>{if(!e.persisted)release()});
  return (arr,w,h,focal,night)=>{
    if(!valid)return;
    const W=Math.round(w*ratio),H=Math.round(h*ratio);
    if(canvas.width!==W||canvas.height!==H){canvas.width=W;canvas.height=H;gl.viewport(0,0,W,H)}
    gl.clear(gl.COLOR_BUFFER_BIT|gl.DEPTH_BUFFER_BIT);
    gl.uniform3f(uniforms.camera,w,h,focal);gl.uniform1f(uniforms.night,night);
    gl.bindTexture(gl.TEXTURE_2D,textures[0]);
    for(const shadows of [true,false]){
      gl.depthMask(!shadows);
      for(const c of arr){
        if(c.opacity<=0||c.w<=1||shadows&&c.lift<1)continue;
        gl.uniformMatrix4fv(uniforms.model,false,c.matrix.toFloat32Array());
        gl.uniform2f(uniforms.size,c.w,c.h);
        gl.uniform1f(uniforms.lift,c.lift);gl.uniform1f(uniforms.fade,c.opacity);
        if(shadows){gl.drawArrays(gl.TRIANGLES,vertices.length/4-6,6);continue}
        gl.activeTexture(gl.TEXTURE0);gl.bindTexture(gl.TEXTURE_2D,textures[c.i]);
        gl.uniform1f(uniforms.aspect,c.aspect);gl.uniform1f(uniforms.edge,c.edge);
        gl.uniform1f(uniforms.defocus,c.blur);
        gl.drawArrays(gl.TRIANGLES,0,vertices.length/4-6);
      }
    }
    parent.classList.add('lit');
  };
};
})();
