// Run from this directory. Dependencies are isolated from the web app.
import { readFileSync as read, writeFileSync as write } from 'node:fs'
import { execFileSync } from 'node:child_process'
import { mkdtempSync, rmSync } from 'node:fs'
import { tmpdir } from 'node:os'
import { join, resolve } from 'node:path'
import { createHash } from 'node:crypto'
import { createRequire } from 'node:module'
import { SceneGraph } from '@open-pencil/scene-graph'
import { exportFigFile, parseFigFile } from '@open-pencil/core/io/formats/fig'
import { createSVGNodes } from '@open-pencil/core/io/formats/svg'
import { screens } from './design.mjs'
const { chromium } = createRequire(new URL('../../web/package.json', import.meta.url))('playwright')
const icons = {}
const source = read('../../web/src/components/Icons.tsx', 'utf8')
for (const match of source.matchAll(
  /export function (\w+)Icon\([\s\S]*?<BaseIcon [^>]+>([\s\S]*?)<\/BaseIcon>/g,
)) {
  icons[match[1]] = match[2].trim()
}
icons.Minus = '<path d="M5 12h14"/>'
const logo = read('../../assets/icon.svg', 'utf8')
function svg({ name, w, h, fill }) {
  if (name === 'Logo') return logo.replace('<svg ', '<svg width="36" height="36" ')
  if (name === 'Signal')
    return (
      '<svg xmlns="http://www.w3.org/2000/svg" width="52" height="16" viewBox="0 0 52 16" fill="' +
      fill +
      '"><path d="M0 13 13 2v11z M17 5Q24 0 31 5l-7 9z"/><rect x="36" y="3" width="14" height="10" rx="2"/></svg>'
    )
  if (name === 'RouteLine')
    return '<svg xmlns="http://www.w3.org/2000/svg" width="760" height="800" viewBox="0 0 760 800" fill="none" stroke-linejoin="round"><path stroke="white" stroke-width="8" d="M290 290l30 36 42-11 34 45 44 10-18 50-30 20-12 70"/><path stroke="#252525" stroke-width="4" d="M290 290l30 36 42-11 34 45 44 10-18 50-30 20-12 70"/></svg>'
  if (!icons[name]) throw Error(name)
  return (
    '<svg xmlns="http://www.w3.org/2000/svg" width="' +
    w +
    '" height="' +
    h +
    '" viewBox="0 0 24 24" fill="none" stroke="' +
    fill +
    '" stroke-width="1.85" stroke-linecap="round" stroke-linejoin="round">' +
    icons[name].replaceAll('currentColor', fill) +
    '</svg>'
  )
}
const browser = await chromium.launch()
const page = await browser.newPage({ viewport: { width: 760, height: 800 }, deviceScaleFactor: 2 })
await page.setContent('<style>body{margin:0}</style>' + read('map.svg', 'utf8'))
await page.evaluate(() => document.fonts.ready)
const images = { map: await page.screenshot() }
for (const id of ['porto', 'kyoto', 'dolomites', 'beach']) {
  images[id] = execFileSync('magick', [
    '../../assets/photos/drawable-nodpi/travel_' + id + '.webp',
    '-quality',
    '90',
    'jpg:-',
  ])
}
const graph = new SceneGraph()
const hashes = {}
for (const [id, data] of Object.entries(images)) {
  hashes[id] = createHash('sha1').update(data).digest('hex')
  graph.images.set(hashes[id], new Uint8Array(data))
}
const color = (v) => ({
  r: parseInt(v.slice(1, 3), 16) / 255,
  g: parseInt(v.slice(3, 5), 16) / 255,
  b: parseInt(v.slice(5, 7), 16) / 255,
  a: 1,
})
const paint = (v) => ({ type: 'SOLID', color: color(v), visible: true, opacity: 1 })
const start = graph.getPages()[0]
graph.updateNode(start.id, { name: '00  Cover' })
const pages = new Map([...new Set(screens.map((s) => s.flow))].map((f) => [f, graph.addPage(f)]))
const library = graph.addPage('09  Components')
const masters = new Map()
function render(n, p, master = false) {
  const { name, x = 0, y = 0, w, h, type, fill, r = 0, opacity = 1 } = n
  const attrs = {
    name,
    x,
    y,
    width: w,
    height: h,
    fills: fill ? [paint(fill)] : [],
    cornerRadius: r,
    opacity,
  }
  if (n.component && !master) {
    const key = JSON.stringify({ ...n, x: 0, y: 0 })
    if (!masters.has(key)) {
      const i = masters.size
      masters.set(key, render({ ...n, x: (i % 4) * 490, y: Math.floor(i / 4) * 144 }, library, true))
    }
    return graph.createInstance(masters.get(key).id, p.id, { name, x, y })
  }
  if (type === 'icon') {
    const node = createSVGNodes(graph, p.id, svg(n), { transparentFrame: true })
    if (!node) throw Error('Missing icon ' + name)
    graph.updateNode(node.id, { name, x, y })
    return node
  }
  if (type === 'text')
    return graph.createNode('TEXT', p.id, {
      ...attrs,
      text: name,
      fontSize: n.size,
      fontWeight: n.weight,
      fontFamily: 'Inter',
      textAlignHorizontal: n.align.toUpperCase(),
      textAlignVertical: 'CENTER',
    })
  if (type === 'photo')
    attrs.fills = [{ ...paint('#ffffff'), type: 'IMAGE', imageHash: hashes[name], imageScaleMode: 'FILL' }]
  if (!n.children) return graph.createNode('RECTANGLE', p.id, attrs)
  const frame = graph.createNode(master ? 'COMPONENT' : 'FRAME', p.id, { ...attrs, clipsContent: true })
  n.children.forEach((c) => render(c, frame))
  return frame
}
const cover = graph.createNode('FRAME', start.id, {
  width: 1360,
  height: 900,
  name: 'Illuc / Product design',
  fills: [paint('#ffffff')],
  clipsContent: true,
})
render({ type: 'photo', name: 'porto', x: 708, y: 0, w: 652, h: 900 }, cover)
function title(name, x, y, w, size, weight = 600, fill = '#111111') {
  render({ type: 'text', name, x, y, w, h: size * 1.5, size, weight, fill, align: 'left' }, cover)
}
title('Illuc', 64, 46, 600, 62, 700)
title('Web and Android', 64, 166, 600, 34)
title(screens.length + ' editable screens  /  Porto, May 2027', 64, 226, 600, 20, 500, '#626262')
;[...pages.keys(), library.name].forEach((v, i) => title(v, 64, 324 + i * 46, 576, 20))
title('Edit shared controls on page 09 or override individual instances.', 64, 802, 620, 16, 500, '#626262')
for (const [flow, p] of pages) {
  const subset = screens.filter((s) => s.flow === flow)
  const names = [...new Set(subset.map((s) => s.name))]
  subset.forEach((s) => {
    const i = names.indexOf(s.name)
    const col = { Web: 0, Android: 1450, 'Mobile web': 1930 }[s.platform]
    render(
      {
        ...s,
        name: String(i + 1).padStart(2, '0') + ' / ' + s.name + ' / ' + s.platform,
        x: col + (i % 2) * 2530,
        y: Math.floor(i / 2) * 1080,
      },
      p,
    )
  })
}
const bytes = await exportFigFile(graph, { renderHeadlessThumbnail: true })
write('Illuc.fig', bytes)
const reopened = await parseFigFile(bytes.slice().buffer, { populate: 'all' })
const counts = {}
function count(n) {
  if (n.type === 'FRAME' && ['RouteLine', 'Plus', 'Users'].includes(n.name) && n.fills.length) throw Error('Opaque SVG frame '+n.name)
  counts[n.type] = (counts[n.type] || 0) + 1
  reopened.getChildren(n.id).forEach(count)
}
reopened.getPages().forEach(count)
console.log(counts, 'images', reopened.images.size, 'screens', screens.length)
if (
  reopened.getPages().length !== 10 ||
  reopened.images.size !== 5 ||
  counts.COMPONENT !== masters.size ||
  !counts.INSTANCE ||
  !counts.TEXT
)
  throw Error('Incomplete file')
for (const s of screens) {
  const p = reopened.getPages().find((p) => p.name === s.flow)
  if (
    !reopened
      .getChildren(p.id)
      .some(
        (f) => f.name.endsWith(' / ' + s.name + ' / ' + s.platform) && f.width === s.w && f.height === s.h,
      )
  )
    throw Error(s.name)
}
const vector = {}
function collect(n) {
  for (const child of n.children || []) {
    if (['map', 'RouteLine'].includes(child.name)) continue
    if (child.x < 0 || child.y < 0 || child.x + child.w > n.w + 1 || child.y + child.h > n.h + 1)
      throw Error('Outside ' + n.name + ' / ' + child.name)
  }
  if (n.type === 'icon') vector[n.name + n.w + n.fill] = svg(n)
  n.children?.forEach(collect)
}
screens.forEach(collect)
const data = Object.fromEntries(
  Object.entries(images).map(([id, buf]) => [
    id,
    'data:image/' + (id === 'map' ? 'png' : 'jpeg') + ';base64,' + buf.toString('base64'),
  ]),
)
const dir = mkdtempSync(join(tmpdir(), 'illuc-'))
try {
  const manifest = {
    name: 'Illuc design suite',
    id: '1576480539726310594',
    api: '1.0.0',
    editorType: ['figma'],
    main: 'code.js',
    documentAccess: 'dynamic-page',
    networkAccess: { allowedDomains: ['none'] },
  }
  write(join(dir, 'manifest.json'), JSON.stringify(manifest, null, 2))
  const script =
    'const images=' +
    JSON.stringify(data) +
    ', vectors=' +
    JSON.stringify(vector) +
    ', screens=' +
    JSON.stringify(screens) +
    ';\n' +
    read('native.js', 'utf8')
  write(join(dir, 'code.js'), script)
  execFileSync(process.execPath, ['--check', 'code.js'], { cwd: dir })
  execFileSync('zip', ['-q', resolve('Illuc-plugin.zip'), 'manifest.json', 'code.js'], { cwd: dir })
} finally {
  rmSync(dir, { recursive: true })
}
const html = read('gallery.html', 'utf8')
  .replace('/*DESIGN*/', () => read('design.mjs', 'utf8').replace('export const screens', 'const screens'))
  .replace('/*ASSETS*/', () => 'const images=' + JSON.stringify(data) + ',vectors=' + JSON.stringify(vector))
write('index.html', html)
await page.setViewportSize({ width: 1550, height: 1020 })
await page.goto(new URL('index.html', import.meta.url).href)
await page.evaluate(() => document.fonts.ready)
const errors = await page.evaluate(() => window.checkAll())
console.log('Text overflows', errors)
await browser.close()
if (errors.length) process.exitCode = 1
