// The build appends this renderer to the offline scene and image dictionaries.
async function installSuite() {
  if (figma.currentPage.children.length) throw Error('Choose a blank page before running Illuc.')
  const fonts = { 400: 'Regular', 500: 'Medium', 600: 'Semi Bold', 700: 'Bold' }
  await Promise.all(Object.keys(fonts).map((k) => figma.loadFontAsync({ family: 'Inter', style: fonts[k] })))
  const assets = {}
  for (const key of Object.keys(images)) {
    assets[key] = figma.createImage(figma.base64Decode(images[key].split(',')[1])).hash
  }
  const masters = new Map()
  const page = figma.currentPage
  const rgb = (hex) => ({
    r: parseInt(hex.slice(1, 3), 16) / 255,
    g: parseInt(hex.slice(3, 5), 16) / 255,
    b: parseInt(hex.slice(5, 7), 16) / 255,
  })
  function put(n, parent, x, y, master) {
    let el
    if (n.component && !master) {
      const key = JSON.stringify(Object.assign({}, n, { x: 0, y: 0 }))
      if (!masters.has(key)) {
        const i = masters.size
        masters.set(key, put(n, page, (i % 4) * 490, -4300 + Math.floor(i / 4) * 144, true))
      }
      el = masters.get(key).createInstance()
    } else if (n.type === 'icon') {
      el = figma.createNodeFromSvg(vectors[n.name + n.w + n.fill])
      el.fills = []
    } else {
      el = master
        ? figma.createComponent()
        : n.children
          ? figma.createFrame()
          : n.type === 'text'
            ? figma.createText()
            : figma.createRectangle()
      if (n.type === 'text') {
        el.fontName = { family: 'Inter', style: fonts[n.weight] }
        el.fontSize = n.size
        el.characters = n.name
        el.textAutoResize = 'NONE'
        el.textAlignHorizontal = n.align.toUpperCase()
        el.textAlignVertical = 'CENTER'
      }
      el.resize(n.w, n.h)
      if (n.r) el.cornerRadius = n.r
      el.fills =
        n.type === 'photo'
          ? [{ type: 'IMAGE', imageHash: assets[n.name], scaleMode: 'FILL' }]
          : n.fill
            ? [{ type: 'SOLID', color: rgb(n.fill) }]
            : []
      if (n.opacity !== undefined) el.opacity = n.opacity
      if (n.children) for (const child of n.children) put(child, el, child.x, child.y, false)
    }
    parent.appendChild(el)
    el.x = x
    el.y = y
    el.name = n.name
    return el
  }
  let first
  const rows = []
  for (const s of screens) {
    const key = s.flow + ' / ' + s.name
    if (rows.indexOf(key) < 0) rows.push(key)
    const i = rows.indexOf(key)
    const x = (i % 4) * 2540 + { Web: 0, Android: 1450, 'Mobile web': 1930 }[s.platform]
    const frame = put(s, page, x, Math.floor(i / 4) * 1080, false)
    frame.name = key + ' / ' + s.platform
    if (s.name === 'Plan' && s.platform === 'Web' && !first) first = frame
  }
  figma.viewport.scrollAndZoomIntoView([first])
  figma.closePlugin('Illuc created ' + screens.length + ' screens on this page.')
}
installSuite().catch((error) => figma.closePlugin(String(error)))
