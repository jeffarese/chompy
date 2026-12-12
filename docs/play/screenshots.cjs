// Run from the repository root with playwright-core and Chrome installed.
// Render each complete Android capture under a short headline, offline.
const fs = require('node:fs')
const { chromium } = require('playwright-core')
const assert = require('node:assert/strict')
const listing = 'fastlane/metadata/android/en-US/images'
const source = 'docs/play/gallery'
const {app, client, colors, shots} = require('./gallery.json')
const png = path => 'data:image/png;base64,' + fs.readFileSync(path).toString('base64')
const logo = png(listing+'/icon.png')

async function render() {
  const browser = await chromium.launch({channel:'chrome', args:['--disable-background-networking']})
  try {
    const page = await browser.newPage({viewport:{width:1080,height:1920},offline:true})
    for (const [i, {id, lines, alt}] of shots.entries()) {
      const [ink,top,glow,base] = colors[i % colors.length]
      const capture = png(source+'/'+id+'.png')
      assert.ok(alt.length <= 140 && lines.length === 2)
      await page.setContent(`<!doctype html><meta charset="utf-8">
      <style>
        body { margin:0; color:${ink}; overflow:hidden; font-family:"Helvetica Neue",Arial,sans-serif;
          background:radial-gradient(85% 58% at 92% 38%,${glow},transparent 98%),linear-gradient(140deg,${top} 12%,${base} 94%); }
        main { width:1080px; height:1920px; position:relative; isolation:isolate; }
        header { padding:42px 100px 0; display:flex; align-items:center; gap:18px; font-size:32px; letter-spacing:-.9px; font-weight:500; }
        header img {width:58px; border-radius:17px}
        header span {font-weight:750}
        nav {margin-left:auto; display:flex; gap:11px}
        nav i {width:12px; height:12px; border-radius:12px; background:currentColor; opacity:.23}
        nav i.active {width:44px; opacity:.94}
        h1 {margin:25px 0 0 96px; font-size:83px; line-height: .99; font-weight:750; letter-spacing:-3.7px; }
        h1 span {display:block; width:max-content}
        .capture {position:absolute; top:324px; left:99px; width:882px; height:1568px; border-radius:42px;
          box-shadow:0 40px 86px -26px #0f123580,0 6px 14px -6px #10122b52; }
        svg {position:absolute; z-index:-1; right:-130px; top:50px; opacity:.21}
      </style>
      <main>
        <svg width="560" height="1700" viewBox="0 0 560 1700" fill="none" stroke="white" stroke-width="4">
          ${Array.from({length:16},(_,n)=>`<path transform="translate(${n*21} ${n*17})" d="M75 -150 L320 244 Q376 342 239 530 L32 812 Q-88 970 96 1140 L460 1520"/>`).join('')}
        </svg>
        <header><img src="${logo}"><div><span>${app}</span> for ${client}</div>
        <nav>${shots.map((_,j)=>`<i class="${i===j?'active':''}"></i>`).join('')}</nav></header>
        <h1>${lines.map(line=>`<span>${line}</span>`).join('')}</h1>
        <img class="capture" src="${capture}"></main>`)
      await page.evaluate(async () => {
        await Promise.all([...document.images].map(img=>img.decode()))
        const image = document.querySelector('.capture')
        if (image.naturalWidth!==1080 || image.naturalHeight!==1920) throw Error('Expected 1080 x 1920')
        for (const line of document.querySelectorAll('h1 span')) {
          if (line.offsetWidth>895) throw Error('Long headline: '+line.innerText)
        }
      })
      const data = await page.screenshot({path:listing+'/phoneScreenshots/'+(i+1)+'_'+id+'.png'})
      assert.equal(data[24],8)
      assert.equal(data[25],2,'Play requires RGB PNG without alpha')
    }
  } finally { await browser.close() }
}
render().catch(e=>{ console.error(e); process.exitCode=1 })
