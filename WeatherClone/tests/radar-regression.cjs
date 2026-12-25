// Run: node WeatherClone/tests/radar-regression.cjs
const assert=require('node:assert/strict'),fs=require('node:fs'),vm=require('node:vm');
const src=fs.readFileSync(process.argv[2]||'WeatherClone/app/src/main/assets/radar.html','utf8').split('<script>')[1].split('</script>')[0];
const exposed=src.replace('  setBase(0);start();','  globalThis.test={seed:(id,times)=>{capsCache[id]={at:Date.now(),promise:Promise.resolve({times,styles:[]})};},setTicks,nearest,position,setModeForTest:v=>{mode=v;},parseTimes,mapRequest,clearImages,render,makeFrames,start,advance,captureView,covers,rawBounds,preload,resetView,switchImages,regionKey,getState:()=>({active,pending,frames,index,shown,view,frameCache}),setFrames:(f)=>{frames=f;},setPlaying:v=>{playing=v;},nextGeneration:()=>{generation++;},setLayer:v=>{layer=v;}};');
function el(){return {style:{},dataset:{},children:[],childElementCount:0,replaceChildren(){this.children=[];this.childElementCount=0;},appendChild(x){this.children.push(x);this.childElementCount++;},classList:{toggle(){}},setAttribute(){},textContent:'',addEventListener(){}};}
const els={};const document={hidden:false,getElementById(k){return els[k]??=el();},createElement:el,querySelectorAll(){return[];},addEventListener(){}};
const overlays=new Set(), all=[], handlers={};
let bounds={s:42,n:44,w:-81,e:-79},zoom=10;
const map={attributionControl:{setPrefix(){}},createPane(){},getPane(){return {style:{}}},setView(){},on(names,cb){names.split(' ').forEach(n=>handlers[n]=cb);},hasLayer(i){return overlays.has(i);},removeLayer(i){overlays.delete(i);},getCenter(){return {lat:43.14,lng:-80.26};},getZoom:()=>zoom,getSize:()=>({x:384,y:700}),getBounds(){return {getSouth:()=>bounds.s,getNorth:()=>bounds.n,getWest:()=>bounds.w,getEast:()=>bounds.e};},latLngToContainerPoint(p){return {x:p[1]*1000,y:p[0]*-1000};},options:{crs:{project:p=>({x:p[1],y:p[0]}),unproject:p=>({lat:p.y,lng:p.x})}}};
function overlay(url,bounds){return {url,bounds,opacity:0,events:{},once(k,cb){this.events[k]=cb;},off(){this.events={};},setOpacity(x){this.opacity=x;},addTo(){overlays.add(this);all.push(this);return this;},fire(k){const cb=this.events[k];delete this.events[k];if(cb)cb();}};}
const L={map:()=>map,control:{zoom:()=>({addTo(){}})},circleMarker:()=>({addTo(){}}),latLng:(a,b)=>[a,b],point:(x,y)=>({x,y}),imageOverlay:overlay};
let timerId=0;
const context={L,document,URLSearchParams,Date,AbortController,DOMParser:class{},location:{search:''},window:{addEventListener(){}},setTimeout:()=>++timerId,clearTimeout(){},console};
vm.createContext(context);vm.runInContext(exposed,context);const t=context.test;
const epochs=t.parseTimes('2026-12-21T20:00:00Z/2026-12-21T20:18:00Z/PT6M,2026-12-21T20:18:00Z');
assert.equal(epochs.length,4);assert.equal(epochs[1]-epochs[0],360000);
const f={time:epochs[0],specs:[{id:'RADAR_1KM_RRAI',style:'Radar-Rain_14colors',title:'Rain'},{id:'RADAR_1KM_RSNO',style:'Radar-Snow_14colors',title:'Snow'}],kind:'radar',source:'EC radar',opacity:.92};
const fs1=epochs.map(time=>({...f,time}));t.setFrames(fs1);t.render(0);
assert.equal(overlays.size,2);assert.equal(new URL(all[0].url).searchParams.get('layers'),'RADAR_1KM_RRAI');assert.equal(new URL(all[1].url).searchParams.get('layers'),'RADAR_1KM_RSNO');
assert(Math.max(t.getState().view.width,t.getState().view.height)<=1000);
assert(t.getState().view.s<bounds.s&&t.getState().view.n>bounds.n&&t.getState().view.w<bounds.w&&t.getState().view.e>bounds.e);
all[0].fire('load');assert.equal(all[0].opacity,0);all[1].fire('load');assert.equal(all[0].opacity,.92);assert.equal(all[1].opacity,.92);
assert.match(els.status.textContent,/Radar/);
assert.equal(els.legend.children[1].children.length,0); // no legend network requests by default
els.legend.children[0].onclick();assert.equal(els.legend.children[1].children.length,2);
els.legend.children[0].onclick();
t.setPlaying(true);t.preload();
assert.equal(overlays.size,8); // active plus three complete rain/snow frame groups
all[2].fire('load');all[3].fire('load');
assert.equal(all[2].opacity,0);assert.equal(all[3].opacity,0); // preloaded, not yet shown
t.render(1);assert.equal(t.getState().shown,1);assert.equal(all[0].opacity,0);assert.equal(all[2].opacity,.92);assert.equal(all[3].opacity,.92);
assert(t.getState().frameCache.size<=26);
let before=t.getState().view.version;bounds={s:42.2,n:44.2,w:-80.8,e:-78.8};t.render(1);assert.equal(t.getState().view.version,before);
bounds={s:37,n:49,w:-87,e:-73};zoom=7;handlers.move();assert.equal(all[2].opacity,0);assert.equal(all[3].opacity,0); // no stale clipped rectangle
t.render(1);assert.notEqual(t.getState().view.version,before);let requested=t.getState().pending;assert(requested&&requested.length===2);
const stale=requested[0].events.load;t.clearImages();stale();assert.equal(overlays.size,0);
t.setPlaying(false);t.setFrames(fs1);t.render(0);let first=t.getState().pending;first.forEach(x=>x.fire('load'));assert.equal(t.getState().shown,0);
t.render(1);let failed=t.getState().pending;failed[0].fire('error');assert.equal(t.getState().shown,0);assert.equal(first[0].opacity,.92);assert.match(els.status.textContent,/last loaded frame/);
t.clearImages();const one={...f,time:Date.now()+3600000,specs:[{id:'GDPS_15km_WindSpeed_10m',style:'WINDSPEEDKMH-LINEAR',title:'Wind'}],kind:'forecast'};
t.setFrames([one]);t.render(0);t.getState().pending[0].fire('load');assert.equal(overlays.size,1);assert.match(els.status.textContent,/Forecast/);
// Switching tabs hides the previous image but returning reuses its already decoded pixels.
t.setPlaying(false);let old=t.getState().active[0],count=all.length;t.nextGeneration();t.switchImages();
assert.equal(old.opacity,0);assert.equal(t.getState().active,null);
t.setFrames([one]);t.render(0);assert.equal(all.length,count);assert.equal(old.opacity,.92);
assert.match(els.status.textContent,/Forecast/);
// A full observed animation cycle is kept instead of refetching a five-entry cache.
t.clearImages();t.setFrames(Array.from({length:21},(_,i)=>({...f,time:epochs[0]+i*360000})));
for(let i=0;i<21;i++){t.render(i);t.getState().pending.forEach(x=>x.fire('load'));}
assert.equal(t.getState().frameCache.size,21);count=all.length;t.render(0);assert.equal(all.length,count);
// Seeking past uncompleted images cancels those obsolete requests.
t.clearImages();t.setFrames(fs1);t.render(0);let abandoned=t.getState().pending;t.render(3);
assert(!overlays.has(abandoned[0]));assert(!overlays.has(abandoned[1]));
// Slow provider: play waits for the whole loop, then runs without ever stopping.
t.clearImages();t.setFrames(Array.from({length:13},(_,i)=>({...one,time:one.time+i*3600000})));t.setPlaying(true);
const loading=()=>[...t.getState().frameCache.values()].filter(e=>e.state==='loading');
t.render(0);assert.equal(loading().length,6); // several at once, never more
loading()[0].group[0].fire('load');assert.equal(t.getState().shown,0);assert.equal(loading().length,6);
t.advance();assert.equal(t.getState().shown,0);assert.match(els.status.textContent,/Loading animation · 1 of 13/);
const bad=t.getState().frames[5].time;let guard=0;
while(loading().length&&guard++<60){const e=loading()[0];e.group[0].fire(e.frame.time===bad?'error':'load');}
const fetched=all.length,played=[];
for(let i=0;i<24;i++){t.advance();played.push(t.getState().shown);assert.doesNotMatch(els.status.textContent,/Loading|Buffering/);}
assert.deepEqual(played.slice(0,12),[1,2,3,4,6,7,8,9,10,11,12,0]); // the failed hour is skipped
assert.equal(all.length,fetched); // the second lap downloads nothing
// One stuck frame does not leave the map empty while others are ready.
t.clearImages();t.render(0);loading()[2].group[0].fire('load');assert.equal(t.getState().shown,2);
t.setPlaying(false);
t.setLayer('wind');assert.equal(t.regionKey({obs:true,hr:true}),t.regionKey({obs:false,hr:false}));
console.log('PASS: real timestamp parsing, independent WMS layers, atomic rain/snow, buffered viewport, cached frame switch, bounded parallel loading, whole loop loaded before playing, failed hour skipped, zoom clipping, stale callbacks, retained valid frame on failure, reduced request size, lazy legends, layer cache reuse, full-cycle cache, abandoned seek cancellation, region-specific reload');

(async()=>{
 t.setLayer('precip');const now=Date.now(),times=[-120,-1,6,12,60,66,720,726].map(m=>now+m*60000);
 t.seed('example',times);
 for(const [mode,expected] of [['1h',[6,12,60]],['12h',[6,12,60,66,720]]]){
   t.setModeForTest(mode);
   const future=await t.makeFrames([{id:'example'}],'forecast','EC',.76);
   t.setFrames(future);t.setTicks();
   assert.equal(els.time.max,mode==='1h'?60:720);
   assert.equal(t.nearest(now),0);
   assert.equal(t.nearest(now+els.time.max*60000),future.length-1);
   assert.equal(els.ticks.children.length,3);
   assert.deepEqual(Array.from(future,x=>(x.time-now)/60000),expected);
 }
 // The 1h radar view plays the last hour of real radar into the next hour of forecast.
 t.setLayer('precip');t.setModeForTest('1h');
 const past=await t.makeFrames([{id:'example'}],'radar','EC radar',.76);
 assert.deepEqual(Array.from(past,x=>(x.time-now)/60000),[-1]);
 const next=await t.makeFrames([{id:'example'}],'forecast','EC',.76);
 t.setFrames(past.concat(next));t.setTicks();
 assert.equal(els.time.max,120);assert.match(els.ticks.children[1].textContent,/^Now/);
 assert.equal(t.position(0),59);
 // Hourly layers use the 12h window even when 1h is selected.
 t.setLayer('wind');
 const wind=await t.makeFrames([{id:'example'}],'forecast','EC',.58);
 assert.equal(wind.length,5);
 console.log('PASS: observed radar joins the forecast; hourly layers always get a playable window');
 console.log('PASS: phone-relative 60-minute and 12-hour forecast windows exclude past frames');
})().catch(e=>{console.error(e);process.exitCode=1;});
