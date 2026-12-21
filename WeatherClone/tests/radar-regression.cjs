// Run with: node radar-regression.cjs path/to/radar.html
const assert=require('node:assert/strict'),fs=require('node:fs'),vm=require('node:vm');
const src=fs.readFileSync(process.argv[2]||'WeatherClone/app/src/main/assets/radar.html','utf8').split('<script>')[1].split('</script>')[0];
const exposed=src.replace('  setBase(0);start();','  globalThis.test={parseTimes,mapRequest,clearImages,render,makeFrames,start,getState:()=>({active,pending,frames,index}),setFrames:(f)=>{frames=f;}};');
function el(){return {style:{},dataset:{},children:[],childElementCount:0,replaceChildren(){this.children=[];this.childElementCount=0;},appendChild(x){this.children.push(x);this.childElementCount++;},classList:{toggle(){}},textContent:'',addEventListener(){}};}
const els={};const document={hidden:false,getElementById(k){return els[k]??=el();},createElement:el,querySelectorAll(){return[];},addEventListener(){}};
const overlays=new Set(), all=[];
const map={createPane(){},getPane(){return {style:{}}},setView(){},on(){},hasLayer(i){return overlays.has(i);},removeLayer(i){overlays.delete(i);},getCenter(){return {lat:43.14,lng:-80.26};},getBounds(){return {getSouth:()=>42,getNorth:()=>44,getWest:()=>-81,getEast:()=>-79};},latLngToContainerPoint(p){return {x:p[1]*100,y:p[0]*-100};},options:{crs:{project:p=>({x:p[1],y:p[0]})}}};
function overlay(url){return {url,opacity:0,events:{},once(k,cb){this.events[k]=cb;},off(){this.events={};},setOpacity(x){this.opacity=x;},addTo(){overlays.add(this);all.push(this);return this;},fire(k){const cb=this.events[k];delete this.events[k];if(cb)cb();}};}
const L={map:()=>map,circleMarker:()=>({addTo(){}}),latLng:(a,b)=>[a,b],imageOverlay:overlay};
const context={L,document,URLSearchParams,Date,AbortController,DOMParser:class{},location:{search:''},window:{addEventListener(){}},setTimeout:()=>1,clearTimeout(){},console};
vm.createContext(context);vm.runInContext(exposed,context);const t=context.test;
const epochs=t.parseTimes('2026-12-21T20:00:00Z/2026-12-21T20:18:00Z/PT6M,2026-12-21T20:18:00Z');
assert.equal(epochs.length,4);assert.equal(epochs[1]-epochs[0],360000);
const f={time:epochs[0],specs:[{id:'RADAR_1KM_RRAI',style:'Radar-Rain_14colors',title:'Rain'},{id:'RADAR_1KM_RSNO',style:'Radar-Snow_14colors',title:'Snow'}],kind:'observed',source:'EC radar',opacity:.92};
t.setFrames([f,{...f,time:epochs[1]}]);t.render(0);
assert.equal(overlays.size,2);assert.equal(new URL(all[0].url).searchParams.get('layers'),'RADAR_1KM_RRAI');assert.equal(new URL(all[1].url).searchParams.get('layers'),'RADAR_1KM_RSNO');
all[0].fire('load');assert.equal(all[0].opacity,0);all[1].fire('load');assert.equal(all[0].opacity,.92);assert.equal(all[1].opacity,.92);
t.render(1);const oldCallback=all[2].events.load;t.clearImages();oldCallback();assert.equal(overlays.size,0);
t.render(0);all[4].fire('error');assert.equal(overlays.size,0);assert.equal(els.stamp.textContent,'Unavailable');
const one={...f,specs:[{id:'GDPS_15km_WindSpeed_10m',style:'WINDSPEEDKMH-LINEAR',title:'Wind'}],kind:'forecast'};
t.setFrames([one]);t.render(0);all[6].fire('load');assert.equal(overlays.size,1);assert.match(els.stamp.textContent,/Forecast/);
console.log('PASS: provider timestamp parsing, single-layer WMS requests, atomic rain/snow, stale callbacks, request failure, independent forecast layer');
