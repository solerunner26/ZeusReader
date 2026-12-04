// usage: node render.js <jobs.json> ; jobs: [{mode,palette,acc,blink,degs:[...],out:"dir/prefix"}]
const {chromium}=require('playwright');const fs=require('fs');const http=require('http');const path=require('path');
const jobs=JSON.parse(fs.readFileSync(process.argv[2]));const size=process.argv[3]||512;const root=path.join(__dirname,'web');
const srv=http.createServer((q,s)=>{const p=path.join(root,decodeURIComponent(q.url.split('?')[0]));fs.readFile(p,(e,d)=>{if(e){s.writeHead(404);return s.end();}s.writeHead(200,{'Content-Type':p.endsWith('.js')?'text/javascript':p.endsWith('.html')?'text/html':'application/octet-stream'});s.end(d);});}).listen(8766,async()=>{
 const b=await chromium.launch({args:['--use-gl=angle','--use-angle=swiftshader','--enable-unsafe-swiftshader']});const pg=await b.newPage();
 pg.on('pageerror',e=>console.log('err',e.message));
 await pg.goto(`http://localhost:8766/index.html?s=${size}`);await pg.waitForFunction('window.ready',null,{timeout:120000});
 for(const j of jobs){await pg.evaluate(([m,p,a,bl])=>setup(m,p,a,bl),[j.mode,j.palette,j.acc,!!j.blink]);fs.mkdirSync(path.dirname(j.out),{recursive:true});
  for(const d of j.degs){const u=await pg.evaluate(`frame(${d})`);fs.writeFileSync(`${j.out}${d}.png`,Buffer.from(u.split(',')[1],'base64'));}}
 await b.close();srv.close();});
