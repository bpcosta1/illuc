import { chromium } from '../../web/node_modules/playwright/index.mjs'
const browser = await chromium.launch()
const page = await browser.newPage({ viewport: { width: 1440, height: 928 }, deviceScaleFactor: 2 })
page.on('pageerror', (e) => {
  throw e
})
for (const state of [
  'web-plan',
  'web-island',
  ...['maponly','compact','balanced','half','wide','peek','closed'].map(s=>'web-island-'+s),
  'web-pane',
  'web-stacked',
  'web-all',
  'web-settings',
  'web-appearance',
  'android-plan',
  'android-map',
  'android-all',
  'android-travel',
  'android-settings',
  'android-appearance',
  'android-loading',
  'android-tools',
]) {
  if (process.argv.includes('--resize') && !state.startsWith('web-island')) continue
  await page.goto(new URL('review.html?' + state, import.meta.url).href)
  await page.evaluate(() => document.fonts.ready)
  const overflow = await page.evaluate(() =>
    Array.from(document.querySelectorAll('main *'))
      .filter(
        (el) => el.clientWidth && el.scrollWidth > el.clientWidth + 2 && !el.matches('.map,svg,.geo,.panel'),
      )
      .map((el) => el.className),
  )
  if (overflow.length) throw Error(state + ' overflow in ' + overflow)
  await page.evaluate(() => {
    const rect = (sel) => document.querySelector(sel)?.getBoundingClientRect()
    if (
      rect('.provider') &&
      [...document.querySelectorAll('.provider img')].filter((i) => i.naturalWidth).length !== 4
    )
      throw Error('Missing directions app icon')
    if (rect('.island .panel')) {
      const card = rect('.panel')
      if (
        card.top - rect('.identity').bottom < 16 ||
        card.left !== rect('.identity').left ||
        card.bottom > (rect('.credit')?.top ?? rect('main').bottom) - 16 ||
        rect('.panel .stop:last-of-type')?.bottom > card.bottom ||
        Array.from(document.querySelectorAll('.stop')).some(el=>el.getBoundingClientRect().bottom > card.bottom - 8) ||
        (rect('.closed') && rect('.map')) ||
        (rect('.searchbar') && card.top !== rect('.searchbar').top) ||
        Array.from(document.querySelectorAll('.pin')).some(
          (pin) => pin.getBoundingClientRect().left < card.right,
        )
      )
        throw Error('Itinerary clearance')
    }
    if (rect('.shortcut')) {
      if (rect('.credit').bottom > rect('main').bottom) throw Error('Map credits outside view')
      if (!rect('.wide') && rect('.shortcut').left < rect('.search .grow').left + 150)
        throw Error('Search hint overlaps placeholder')
      if (
        Array.from(document.querySelectorAll('.pin')).some(
          (pin) => pin.getBoundingClientRect().top < rect('.searchbar').bottom,
        )
      )
        throw Error('Map pin behind search')
      if (document.querySelectorAll('.rail > div').length !== 6) throw Error('Map controls')
      if (
        rect('.tabs').bottom > rect('.dates')?.top ||
        (rect('.tabs').bottom > rect('.searchbar').top && !rect('.pane'))
      )
        throw Error('Header overlaps the workspace')
    }
    if (!rect('.phone .tabs')) return
    const dock = rect('.dock')
    if (
      rect('.tabs').bottom > rect('.map,.panel').top + 1 ||
      dock.top < innerHeight * 0.7 ||
      rect('.lens').right >= rect('.dock .add').left
    )
      throw Error('Navigation placement')
    for (const pin of document.querySelectorAll('.pin')) {
      if (pin.getBoundingClientRect().bottom >= dock.top) throw Error('Covered pin')
    }
    if (rect('.credit')?.top < dock.bottom) throw Error('Covered credits')
  })
  await page.locator('main').screenshot({ path: state + '.png' })
}
await browser.close()
