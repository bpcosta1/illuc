const $=s=>document.querySelector(s)
const bases=['Porcelain','Coast','Parchment','Lagoon','Midnight','Graphite']
const pairings=[1,1,2,3,4,1]
const packs=['Ink','Pop','Stamps','Outline','Glow']
const swatches=['#e3e3df,#bfd0d9','#ffe2a4,#89cde3','#ebd6bb,#97b5b1','#b9daca,#67ada9','#344460,#0c1628','#95866c,#242423']
const groups=['Sights','Food','Nature','Transit','Shops','Hotels']
const colors=['#8755c7','#db591e','#168566','#256ad7','#c13978','#4765a0']
const dark=['#cda5ff','#ffb17a','#66e4b2','#77caff','#ff93c2','#a5baff']
const muted=['#76444e','#a33f1c','#3e6844','#305c78','#873d66','#574f75']
const symbols={
  museum:[0,'M2 9 12 3 22 9Z M5 12v6m4.7-6v6m4.6-6v6m4.7-6v6M2 21h20'],
  tower:[0,'M6 3v4h4V3h4v4h4V3h2v7l-3 2 1 9H6l1-9-3-2V3Z M12 21v-4'],
  church:[0,'M12 2v6m-2.5-4h5M7 21V12l5-4 5 4v9M7 14l-4 2v5h18v-5l-4-2M12 21v-4'],
  camera:[0,'M3 7h4l2-3h6l2 3h4q1 0 1 2v9q0 2-2 2H4q-2 0-2-2V9q0-2 1-2Z M16 13a4 4 0 1 1-8 0 4 4 0 1 1 8 0'],
  coffee:[1,'M3 8h14v5a7 7 0 0 1-14 0Z M17 9h2a3 3 0 0 1 0 6h-2M6 3v1m4-1v1m4-1v1M3 21h15'],
  food:[1,'M4 3v6a4 4 0 0 0 8 0V3M8 3v18M20 21V3q-5 3-4 11h4'],
  tree:[2,'M12 2 5 11h3l-5 6h18l-5-6h3Z M12 17v5'],
  rail:[3,'M8 3h8q4 0 4 4v8q0 3-3 3H7q-3 0-3-3V7q0-4 4-4Z M4 11h16M8 14.5h.2m7.6 0h.2M8 18l-3 4m11-4 3 4'],
  books:[4,'M12 6Q8 3 2 4v15q6-1 10 2 4-3 10-2V4q-6-1-10 2v15'],
  shop:[4,'M5 8h14l2 13H3Z M9 10V6a3 3 0 0 1 6 0v4'],
  bed:[5,'M2 5v15m20 0v-7q0-4-4-4h-6v6M2 15h20M9 10a2 2 0 1 1-4 0 2 2 0 1 1 4 0']
}
// Fixed Porto sample, in viewport pixels. Tier 0 is always visible.
const points=[
 [348,64,'books','Livraria Lello',0],
 [360,147,'tower','Torre dos Clérigos',0,'b'],
 [576,159,'rail','São Bento',0],
 [540,347,'church','Sé do Porto',0,'b'],
 [287,451,'museum','Palácio da Bolsa',0,'l'],
 [122,179,'tree','Parque das|Virtudes',0,'b'],
 [781,41,'coffee','Café Majestic',0],
 [639,568,'camera','Ponte Luís I',0],
 [495,511,'shop','Mercado da Ribeira',0,'b'],
 [300,324,'camera','Miradouro|da Vitória',1,'b'],
 [50,71,'coffee','Viriato',1],
 [785,108,'church','Santo Ildefonso',1],
 [724,303,'food','Shiko',1],
 [734,224,'museum','Teatro São João',1],
 [461,238,'coffee','Mercador Café',1,'l'],
 [678,369,'tree','Jardim Arnaldo Gama',1],
 [94,281,'bed','Hotel das Virtudes',1],
 [448,448,'food','Taberna dos|Mercadores',1],
 [97,339,'museum','Museu de|Arte Sacra',1,'b'],
 [589,46,'food','Costume Bistrô',1,'b'],
 [727,649,'church','Serra do Pilar',1,'t'],
 [188,108,'coffee','Jardim 31',2],
 [272,75,'rail','Carmo',2,'l'],
 [657,250,'bed','Cats Hostel Porto',2],
 [416,277,'tower','Palácio Corrêa de Mello',2,'b'],
 [195,366,'tower','São João Novo',2,'b'],
 [768,161,'books','Biblioteca Batalha',2],
 [551,245,'tree','Vandoma',2],
 [873,300,'bed','Porto Jardim',2,'b'],
 [673,430,'food','A Tasquinha dos Guindais',2],
 [345,407,'shop','Urban Market',2],
 [419,110,'food','Encaixados',2,'t'],
 [256,243,'food','The Door',2],
 [301,526,'tower','Torre da Reboleira',2,'b']
]
let base=0,pack=1,density=1,labels=true
const shown=new Set(groups)
function badge(k,p,night){
 const [g,path]=symbols[k],c=colors[g],neon=dark[g],ink=night?'#fff':'#1f2528',paper=night?'#172130':'white'
 const shape=[
  `<circle r="14" fill="${paper}" stroke="${ink}" stroke-width="1.6"/>`,
  `<circle r="16" fill="${c}" stroke="white" stroke-width="2.2"/>`,
  `<rect x="-15" y="-15" width="30" height="30" rx="6" fill="#fff6e2" stroke="${muted[g]}" stroke-width="2"/><rect x="-12" y="-12" width="24" height="24" rx="3" fill="none" stroke="${muted[g]}" stroke-opacity=".5"/>`,
  '',
  `<circle r="15" fill="#172135" stroke="${neon}" stroke-width="2"/>`
 ][p]
 const line=[ink,'white',muted[g],night?neon:colors[g],neon][p]
 const scale=[.82,.86,.78,1.08,.87][p]
 return `${shape}<g transform="scale(${scale}) translate(-12 -12)" fill="none" stroke-linejoin="round" stroke-linecap="round">${p===3?`<path d="${path}" stroke="${paper}" stroke-width="6"/>`:''}<path d="${path}" stroke="${line}" stroke-width="${p===3?2.7:2.1}"/></g>`
}
function draw(){
 const night=base>=4
 document.querySelectorAll('#scene img').forEach((el,i)=>el.hidden=i!==base)
 for(const [id,value] of Object.entries({presets:pairings[base]===pack?base:-1,base,icons:pack,density}))
  document.querySelectorAll('#'+id+' button').forEach((el,i)=>el.setAttribute('aria-pressed',i===value))
 const halo=['#fafaf9','#fffefa','#fff5e3','#f3fff9','#152032','#1c1c1a'][base]
 const layer=$('#places')
 layer.innerHTML=`<text x="314" y="630" fill="${['#596d77','#206d91','#426763','#174f50','#709bbf','#98aaa9'][base]}" font-family="Georgia,serif" font-style="italic" font-size="21" letter-spacing="5" transform="rotate(-5 314 630)">Rio Douro</text>`
 for(const [x,y,k,name,t,pos='r'] of points){
  const g=symbols[k][0]
  if(t>density||!shown.has(groups[g]))continue
  const lines=name.split('|')
  const tx=pos==='r'?22:pos==='l'?-22:0,ty=pos==='b'?32:pos==='t'?-31:-(lines.length-1)*8
  const color=night?(pack===0?'#fff':dark[g]):pack===0?'#1f2528':pack===2?muted[g]:['#623995','#993708','#116248','#154fa5','#982257','#344f82'][g]
  const text=labels&&t<2?lines.map((l,i)=>`<text x="${tx}" y="${ty+i*17}" text-anchor="${tx>0?'start':tx<0?'end':'middle'}" dominant-baseline="central" fill="${color}" stroke="${halo}" stroke-width="4.5" stroke-linejoin="round" paint-order="stroke" font-family="${pack===2?'Georgia,serif':'Inter,Arial,sans-serif'}" font-size="${(t?15:16)+(pack===2?1:0)}" font-weight="650">${l}</text>`).join(''):''
  layer.insertAdjacentHTML('beforeend',`<g transform="translate(${x} ${y})"><title>${lines.join(' ')}</title><g transform="scale(${[1,.9,.72][t]})" style="filter:drop-shadow(0 1px 2px #12203233)">${badge(k,pack,night)}</g>${text}</g>`)
 }
}
function choices(id,items,select){
 items.forEach((v,i)=>{
  const button=document.createElement('button')
  button.innerHTML=v
  button.onclick=()=>{select(i);draw()}
  $('#'+id).append(button)
 })
}
