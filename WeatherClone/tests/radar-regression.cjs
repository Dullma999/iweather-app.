// Run: node WeatherClone/tests/radar-regression.cjs
const assert=require('node:assert/strict'),fs=require('node:fs'),vm=require('node:vm');
const src=fs.readFileSync(process.argv[2]||'WeatherClone/app/src/main/assets/radar.html','utf8').split('<script>')[1].split('</script>')[0];
const exposed=src.replace('  setBase(0);start();','  globalThis.test={parseTimes,mapRequest,clearImages,render,makeFrames,start,captureView,covers,rawBounds,preload,resetView,getState:()=>({active,pending,frames,index,shown,view,frameCache}),setFrames:(f)=>{frames=f;},setPlaying:v=>{playing=v;}};');
function el(){return {style:{},dataset:{},children:[],childElementCount:0,replaceChildren(){this.children=[];this.childElementCount=0;},appendChild(x){this.children.push(x);this.childElementCount++;},classList:{toggle(){}},setAttribute(){},textContent:'',addEventListener(){}};}
const els={};const document={hidden:false,getElementById(k){return els[k]??=el();},createElement:el,querySelectorAll(){return[];},addEventListener(){}};
const overlays=new Set(), all=[], handlers={};
let bounds={s:42,n:44,w:-81,e:-79},zoom=10;
const map={createPane(){},getPane(){return {style:{}}},setView(){},on(names,cb){names.split(' ').forEach(n=>handlers[n]=cb);},hasLayer(i){return overlays.has(i);},removeLayer(i){overlays.delete(i);},getCenter(){return {lat:43.14,lng:-80.26};},getZoom:()=>zoom,getBounds(){return {getSouth:()=>bounds.s,getNorth:()=>bounds.n,getWest:()=>bounds.w,getEast:()=>bounds.e};},latLngToContainerPoint(p){return {x:p[1]*100,y:p[0]*-100};},options:{crs:{project:p=>({x:p[1],y:p[0]})}}};
function overlay(url,bounds){return {url,bounds,opacity:0,events:{},once(k,cb){this.events[k]=cb;},off(){this.events={};},setOpacity(x){this.opacity=x;},addTo(){overlays.add(this);all.push(this);return this;},fire(k){const cb=this.events[k];delete this.events[k];if(cb)cb();}};}
const L={map:()=>map,control:{zoom:()=>({addTo(){}})},circleMarker:()=>({addTo(){}}),latLng:(a,b)=>[a,b],imageOverlay:overlay};
let timerId=0;
const context={L,document,URLSearchParams,Date,AbortController,DOMParser:class{},location:{search:''},window:{addEventListener(){}},setTimeout:()=>++timerId,clearTimeout(){},console};
vm.createContext(context);vm.runInContext(exposed,context);const t=context.test;
const epochs=t.parseTimes('2026-12-21T20:00:00Z/2026-12-21T20:18:00Z/PT6M,2026-12-21T20:18:00Z');
assert.equal(epochs.length,4);assert.equal(epochs[1]-epochs[0],360000);
const f={time:epochs[0],specs:[{id:'RADAR_1KM_RRAI',style:'Radar-Rain_14colors',title:'Rain'},{id:'RADAR_1KM_RSNO',style:'Radar-Snow_14colors',title:'Snow'}],kind:'observed',source:'EC radar',opacity:.92};
const fs1=epochs.map(time=>({...f,time}));t.setFrames(fs1);t.render(0);
assert.equal(overlays.size,2);assert.equal(new URL(all[0].url).searchParams.get('layers'),'RADAR_1KM_RRAI');assert.equal(new URL(all[1].url).searchParams.get('layers'),'RADAR_1KM_RSNO');
assert(t.getState().view.s<bounds.s&&t.getState().view.n>bounds.n&&t.getState().view.w<bounds.w&&t.getState().view.e>bounds.e);
all[0].fire('load');assert.equal(all[0].opacity,0);all[1].fire('load');assert.equal(all[0].opacity,.92);assert.equal(all[1].opacity,.92);
assert.match(els.stamp.textContent,/Observed/);
t.setPlaying(true);t.preload();
assert.equal(overlays.size,6); // active plus two complete rain/snow frame groups
all[2].fire('load');all[3].fire('load');
assert.equal(all[2].opacity,0);assert.equal(all[3].opacity,0); // preloaded, not yet shown
t.render(1);assert.equal(t.getState().shown,1);assert.equal(all[0].opacity,0);assert.equal(all[2].opacity,.92);assert.equal(all[3].opacity,.92);
assert(t.getState().frameCache.size<=5);
let before=t.getState().view.version;bounds={s:42.2,n:44.2,w:-80.8,e:-78.8};t.render(1);assert.equal(t.getState().view.version,before);
bounds={s:37,n:49,w:-87,e:-73};zoom=7;handlers.move();assert.equal(all[2].opacity,0);assert.equal(all[3].opacity,0); // no stale clipped rectangle
t.render(1);assert.notEqual(t.getState().view.version,before);let requested=t.getState().pending;assert(requested&&requested.length===2);
const stale=requested[0].events.load;t.clearImages();stale();assert.equal(overlays.size,0);
t.setPlaying(false);t.setFrames(fs1);t.render(0);let first=t.getState().pending;first.forEach(x=>x.fire('load'));assert.equal(t.getState().shown,0);
t.render(1);let failed=t.getState().pending;failed[0].fire('error');assert.equal(t.getState().shown,0);assert.equal(first[0].opacity,.92);assert.match(els.status.textContent,/last loaded frame/);
t.clearImages();const one={...f,specs:[{id:'GDPS_15km_WindSpeed_10m',style:'WINDSPEEDKMH-LINEAR',title:'Wind'}],kind:'forecast'};
t.setFrames([one]);t.render(0);t.getState().pending[0].fire('load');assert.equal(overlays.size,1);assert.match(els.stamp.textContent,/Forecast/);
console.log('PASS: real timestamp parsing, independent WMS layers, atomic rain/snow, buffered viewport, cached frame switch, bounded lookahead, zoom clipping, stale callbacks, retained valid frame on failure');
