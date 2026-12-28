// Coordinates are local to the closest frame. The same scene drives both exports.
export const screens = []
let W, H, m, android, ink, muted, bg, paper, soft, line, red, root, parent
const light = ['#111111', '#626262', '#ffffff', '#ffffff', '#f3f3f3', '#e3e3e3', '#ad2727']
const dark = ['#fafafa', '#bbbbbb', '#101010', '#191919', '#292929', '#373737', '#ffaaaa']
function layer(type, name, x, y, w, h, props = {}) {
  const node = { type, name, x, y, w, h, ...props }
  parent.children.push(node)
  return node
}
function group(name, x, y, w, h, draw, fill = null, r = 0, component = false) {
  const prev = parent
  parent = layer('frame', name, x, y, w, h, { children: [], fill, r, component })
  draw()
  parent = prev
}
function box(x, y, w, h, fill = soft, r = 0, name = 'Surface', opacity = 1) {
  layer('box', name, x, y, w, h, { fill, r, opacity })
}
function rule(x, y, w) {
  box(x, y, w, 1, line, 0, 'Divider')
}
function txt(
  value,
  x,
  y,
  w,
  size = 15,
  weight = 500,
  fill = ink,
  align = 'left',
  h = Math.ceil(size * 1.42),
) {
  layer('text', value, x, y, w, h, { size, weight, fill, align })
}
function meta(v, x, y, w) {
  txt(v, x, y, w, 13, 500, muted)
}
function icon(name, x, y, size = 20, fill = ink) {
  layer('icon', name, x, y, size, size, { fill })
}
function photo(id, x, y, w, h, r = 0) {
  layer('photo', id, x, y, w, h, { r })
}
function btn(label, x, y, w, style = 'primary', glyph = '', h = 48) {
  const fg = style === 'primary' ? bg : style === 'danger' ? red : ink
  group(
    'Action / ' + label,
    x,
    y,
    w,
    h,
    () => {
      if (glyph) icon(glyph, 16, h / 2 - 9, 18, fg)
      txt(label, glyph ? 36 : 4, 0, w - (glyph ? 46 : 8), 14, 600, fg, 'center', h)
    },
    style === 'primary' ? ink : style === 'plain' ? null : soft,
    h / 2,
    true,
  )
}
function orb(glyph, x, y, fill = soft) {
  group('Control / ' + glyph, x, y, 48, 48, () => icon(glyph, 13, 13, 22), fill, 24, true)
}
function brand(x, y) {
  group(
    'Identity / Illuc',
    x,
    y,
    104,
    40,
    () => {
      icon('Logo', 0, 2, 36)
      txt('Illuc', 44, 0, 60, 24, 700, ink, 'left', 40)
    },
    null,
    0,
    true,
  )
}
function row(x, y, w, title, sub, glyph = 'MapPin', tail = 'ChevronRight', selected = false) {
  group(
    title,
    x,
    y,
    w,
    72,
    () => {
      if (glyph) icon(glyph, 12, 25, 22)
      const a = glyph ? 46 : 12
      txt(title, a, sub ? 13 : 0, w - a - 38, 15, 600, ink, 'left', sub ? 23 : 72)
      if (sub) meta(sub, a, 38, w - a - 38)
      if (tail) icon(tail, w - 32, 26, 20, muted)
    },
    selected ? soft : null,
    14,
  )
}
function field(label, value, x, y, w, glyph = '') {
  group('Field / ' + label, x, y, w, 80, () => {
    txt(label, 0, 0, w, 14, 600)
    box(0, 26, w, 50, soft, 12, 'Input')
    txt(value, 14, 26, w - (glyph ? 56 : 28), 15, 500, ink, 'left', 50)
    if (glyph) icon(glyph, w - 33, 41, 20, muted)
  })
}
function tabs(labels, selected, x, y, w) {
  const step = w / labels.length
  group(
    'Switch / ' + labels.join(' / ') + ' / ' + labels[selected],
    x,
    y,
    w,
    52,
    () => {
      box(step * selected + 3, 3, step - 6, 46, paper, 23, 'Selection')
      labels.forEach((v, i) =>
        txt(v, step * i, 0, step, 14, i === selected ? 600 : 500, i === selected ? ink : muted, 'center', 52),
      )
    },
    soft,
    26,
    true,
  )
}
function alert(title, sub, x, y, w, glyph = 'Info') {
  row(x, y, w, title, sub, glyph, '', true)
}
function top() {
  brand(m ? 16 : 56, android ? 36 : 20)
  if (!m) txt('Mia Costa', W - 248, 16, 124, 15, 600, ink, 'right', 48)
  orb(android ? 'Sliders' : 'More', W - (m ? 64 : 104), android ? 32 : 16)
  rule(0, android ? 90 : 80, W)
}
function header(active = 'Plan') {
  const y = android ? 28 : m ? 8 : 24
  orb('ArrowLeft', m ? 8 : 28, y, null)
  txt('Porto', m ? 58 : 88, y - 2, 96, m ? 19 : 22, 700)
  icon('ChevronDown', m ? 115 : 154, y + 3, 18)
  meta(
    ['Undated', 'Set dates'].includes(root.name) ? 'Dates to decide' : '14 - 18 May 2027',
    m ? 58 : 88,
    y + 26,
    162,
  )
  orb('Users', W - (m ? 108 : 144), y)
  orb('More', W - (m ? 56 : 88), y)
  const width = m ? W - 32 : 390
  const x = (W - width) / 2
  const ty = m ? y + 55 : y
  ;['Plan', 'Saved', 'Bookings'].forEach((v, i) => {
    const on = active === v,
      a = x + (i * width) / 3
    txt(v, a, ty, width / 3, 15, on ? 700 : 500, on ? ink : muted, 'center', 48)
    if (on) box(a + width / 6 - 21, ty + 46, 42, 3, ink, 2, 'Active tab')
  })
  rule(0, m ? ty + 49 : 99, W)
}
function lens(active) {
  group(
    'View / ' + active,
    94,
    H - 110,
    202,
    60,
    () => {
      box(active === 'List' ? 5 : 101, 5, 96, 50, ink, 25)
      ;['List', 'Map'].forEach((v, i) => {
        const c = active === v ? bg : ink
        icon(v, i * 96 + 21, 20, 20, c)
        txt(v, i * 96 + 48, 5, 48, 14, 600, c, 'left', 50)
      })
    },
    line,
    30,
    true,
  )
}
function map(mode = 'Plan') {
  const x = m ? 0 : 600,
    y = m ? (android ? 133 : 113) : 100,
    w = W - x,
    h = H - y
  group('Porcelain / ' + mode, x, y, w, h, () => {
    const dx = m ? -185 : 0,
      dy = m ? -54 : 0
    photo('map', dx, dy, 760, 800)
    if (mode !== 'Saved' && !['Journey day', 'Empty day', 'No route'].includes(root.name))
      layer('icon', 'RouteLine', dx, dy, 760, 800, { fill: '#252525' })
    const pins = ['Journey day', 'Empty day'].includes(root.name)
      ? []
      : mode === 'Saved'
        ? [
            [310, 330, 'Jardim da Cordoaria'],
            [435, 444, 'Sé do Porto'],
          ]
        : [
            [290, 290, 'Livraria Lello'],
            [440, 370, 'São Bento'],
            [380, 510, 'Ribeira'],
          ]
    pins.forEach(([a, b, label], i) => {
      const px = dx + a,
        py = dy + b,
        lw = label.length * 7 + 22
      box(px - 20, py - 20, 40, 40, '#ffffff', 20, 'Pin rim')
      box(px - 17, py - 17, 34, 34, '#111111', 17, 'Marker')
      if (mode === 'Saved') icon('Bookmark', px - 10, py - 10, 20, '#ffffff')
      else txt(String(i + 1), px - 17, py - 17, 34, 15, 700, '#ffffff', 'center', 34)
      const left = px + 24 + lw > w ? px - lw - 24 : px + 24
      box(left, py - 15, lw, 30, '#ffffff', 15, 'Map label')
      txt(label, left, py - 15, lw, 13, 600, '#111111', 'center', 30)
    })
    box(16, 16, w - 96, 54, paper, 27, 'Search bar')
    icon('Search', 34, 32, 22)
    txt(mode === 'Search' ? 'Livraria' : 'Search Porto', 66, 16, w - 176, 15, 500, muted, 'left', 54)
    if (!m) meta('Ctrl K', w - 144, 34, 58)
    orb('Sliders', w - 64, 19, paper)
    btn('Explore', 16, 82, 116, 'soft', 'Compass')
    btn('Map days', 140, 82, 132, 'soft', 'Calendar')
    orb('FitPins', w - 64, h - 156, paper)
    if (!m) {
      orb('Plus', w - 64, h - 280, paper)
      orb('Minus', w - 64, h - 224, paper)
    }
    const credits = android ? 44 : 24
    box(0, h - credits, w, credits, paper, 0, 'Credits')
    txt(
      'OpenFreeMap  ·  OpenMapTiles  ·  © OpenStreetMap',
      8,
      h - credits,
      w - 16,
      12,
      500,
      muted,
      'center',
      24,
    )
  })
}
function plan(mode = 'Plan') {
  const saved = mode === 'Saved' || mode === 'Undated'
  header(saved ? 'Saved' : 'Plan')
  if (!m || mode === 'Map' || mode === 'Saved map') map(saved || mode === 'Saved map' ? 'Saved' : 'Plan')
  if (m && ['Map', 'Saved map'].includes(mode)) {
    lens('Map')
    return
  }
  const x = m ? 16 : 36,
    w = m ? 358 : 528,
    y = m ? (android ? 152 : 132) : 130
  if (saved) {
    txt('Saved places', x, y, w - 148, 23, 700)
    btn('Save a place', x + w - 144, y - 6, 144, 'primary', 'Plus')
    let a = y + 62
    if (mode === 'Undated') {
      box(x, a, w, 76, soft, 16)
      txt('Planning ahead?', x + 14, a + 13, w - 135, 15, 600)
      meta('Add dates to schedule visits.', x + 14, a + 39, w - 132)
      btn('Set dates', x + w - 116, a + 14, 104)
      a += 94
    }
    tabs(['All places', 'Cafés', 'Sights'], 0, x, a, w)
    row(x, a + 66, w, 'Collections', '2 collections  ·  3 places', 'Folder')
    ;[
      ['Jardim da Cordoaria', 'Campo dos Mártires da Pátria'],
      ['Sé do Porto', 'Terreiro da Sé'],
      ['Café Guarany', 'Avenida dos Aliados'],
    ].forEach(([v, s], i) => {
      rule(x, a + 146 + i * 82, w)
      row(x, a + 150 + i * 82, w, v, s, 'Bookmark', 'More')
    })
  } else {
    txt('May 2027', x, y, 154, 21, 600)
    icon('ChevronDown', x + 108, y + 5, 20)
    txt('5 days', x + w - 94, y, 94, 14, 500, muted, 'right', 30)
    ;['Fri', 'Sat', 'Sun', 'Mon', 'Tue'].forEach((v, i) => {
      const a = x + (i * (w + 8)) / 5,
        d = (w + 8) / 5 - 8,
        selected = mode === 'Journey day' ? i === 0 : i === 1
      box(a, y + 44, d, 76, selected ? ink : soft, 18, 'Day ' + (14 + i))
      txt(v, a, y + 54, d, 13, 500, selected ? bg : muted, 'center')
      txt(String(14 + i), a, y + 76, d, 22, 600, selected ? bg : ink, 'center')
    })
    txt(
      mode === 'Journey day' ? 'Friday, 14 May' : 'Saturday, 15 May',
      x,
      y + 144,
      w - 138,
      m ? 19 : 23,
      700,
      ink,
      'left',
      48,
    )
    if (mode !== 'Viewer' && mode !== 'Empty day')
      btn('Add stop', x + w - 128, y + 144, 128, 'primary', 'Plus')
    if (mode === 'Viewer') btn('View only', x + w - 120, y + 144, 120, 'soft', 'Lock')
    if (mode === 'Journey day') {
      row(x, y + 224, w, 'From New York  ·  JFK', '13 May  ·  22:30 local  ·  Departure', 'Plane')
      row(x, y + 304, w, 'Porto  ·  OPO', '14 May  ·  10:20 local  ·  +1 day', 'Plane', 'ChevronRight', true)
      row(x, y + 386, w, 'Casa do Rio', 'Check-in  ·  15:00', 'Bed')
      rule(x, y + 478, w)
      meta('No visits planned for this day.', x, y + 500, w)
    } else if (mode === 'Empty day') {
      alert('No stops yet', 'Choose a place or add one manually.', x, y + 228, w, 'Calendar')
      btn('Add stop', x, y + 320, 132, 'primary', 'Plus')
    } else {
      const offline = mode === 'Offline'
      if (offline)
        alert('Offline  ·  Saved at 08:15', 'Viewing your last synced itinerary.', x, y + 206, w, 'WifiOff')
      else {
        icon('Bed', x, y + 209, 20, muted)
        meta('Start at Casa do Rio', x + 28, y + 209, w - 110)
        icon('More', x + w - 34, y + 208)
      }
      const start = y + (offline ? 292 : 248)
      const gap = m ? (offline ? 96 : 110) : 132
      ;[
        ['09:30', 'Livraria Lello', 'Rua das Carmelitas, 144', '9 min  ·  650 m'],
        ['11:00', 'São Bento', 'Praça de Almeida Garrett', '12 min  ·  850 m'],
        ['12:30', 'Ribeira', 'Praça da Ribeira', ''],
      ].forEach(([time, title, sub, walk], i) => {
        const yy = start + i * gap
        if (i < 2) box(x + 17, yy + 28, 2, gap, line)
        box(x, yy + 10, 36, 36, ink, 18, 'Stop ' + (i + 1))
        txt(String(i + 1), x, yy + 10, 36, 15, 600, bg, 'center', 36)
        const a = x + (m ? 110 : 144)
        txt(time, x + 48, yy + 14, 82, m ? 14 : 16, 600)
        txt(title, a, yy + 5, w - 158, m ? 17 : 19, 600)
        meta(sub, a, yy + 33, w - 154)
        if (mode !== 'Viewer') icon('More', x + w - 34, yy + 16)
        if (i < 2) {
          icon('Walk', x + 48, yy + gap - 36, 19, muted)
          meta(mode === 'No route' && i === 0 ? 'No route' : walk, x + 74, yy + gap - 36, w - 122)
          icon('ChevronDown', x + 174, yy + gap - 36, 18, muted)
        }
      })
      if (!m && mode !== 'No route') {
        rule(x, 790, w)
        row(x, 800, w, '21 min walking', '1.5 km  ·  2 routes', 'Route')
      }
    }
  }
  if (m) lens('List')
}
function trips(mode) {
  top()
  const x = m ? 16 : 158,
    w = W - 2 * x,
    y = m ? 114 : 134
  if (mode === 'Past trips') {
    txt('My trips', x, y, w - 144, 32, 700)
    btn('New trip', x + w - 134, y, 134, 'primary', 'Plus')
    tabs(['Upcoming', 'Past'], 1, x, y + 78, m ? w : 346)
    txt('2026', x, y + 168, w, 22, 600)
    photo('kyoto', x, y + 220, 88, 68, 14)
    row(x + 94, y + 218, w - 94, 'Kyoto', '8 - 15 Oct 2026', '')
    return
  }
  if (mode === 'Empty' || mode === 'Sync failed' || mode === 'Loading') {
    if (mode === 'Loading') {
      txt('My trips', x, y, w, 32, 700)
      meta('Loading trips…', x, y + 58, w)
      box(x, y + 110, w, 242, soft, 24)
      for (let i = 0; i < 3; i++) box(x, y + 390 + 86 * i, w, 64, soft, 14)
      return
    }
    const fail = mode === 'Sync failed'
    icon(fail ? 'WifiOff' : 'Logo', W / 2 - 28, 266, 56)
    txt(fail ? 'Trips unavailable' : 'Where to next?', x, 346, w, 30, 700, ink, 'center')
    txt(
      fail ? 'Could not reach your server.' : 'Start a trip, even without dates.',
      x,
      402,
      w,
      16,
      400,
      muted,
      'center',
    )
    btn(fail ? 'Try again' : 'New trip', W / 2 - 76, 460, 152, 'primary', fail ? 'Refresh' : 'Plus')
    return
  }
  txt('My trips', x, y, w - 145, 32, 700)
  btn('New trip', x + w - 134, y, 134, 'primary', 'Plus')
  const a = y + 82
  box(x, a, w, m ? 302 : 304, soft, 24, 'Featured trip')
  if (m) photo('porto', x, a, w, 162, 22)
  else photo('porto', x + w * 0.43, a, w * 0.57, 304, 24)
  const b = a + (m ? 180 : 40),
    c = x + (m ? 18 : 36)
  meta('NEXT TRIP', c, b, 140)
  txt('Porto', c, b + 24, 184, m ? 28 : 40, 700)
  meta('14 - 18 May 2027  ·  5 days', c, b + (m ? 72 : 94), 276)
  if (m) orb('ArrowRight', x + w - 66, b + 14, ink === light[0] ? paper : bg)
  else btn('Open trip', c, b + 162, 142, 'primary', 'ArrowRight')
  txt('Upcoming', x, a + 338, w, 21, 600)
  ;[
    ['Kyoto', '8 - 15 Oct 2027', 'kyoto'],
    ['Dolomites', 'Dates to decide', 'dolomites'],
  ].forEach(([v, s, id], i) => {
    const z = a + 386 + 92 * i
    photo(id, x, z, 88, 68, 14)
    txt(v, x + 108, z + 9, w - 160, 18, 600)
    meta(s, x + 108, z + 39, w - 154)
    icon('ChevronRight', x + w - 30, z + 22)
  })
  btn('Past trips', x, a + (m ? 548 : 584), 140, 'soft', 'Clock')
}

function access(mode) {
  const join = mode === 'Join trip',
    create = ['First administrator', 'Accept invite'].includes(mode)
  const x = m ? 24 : 816,
    w = m ? 342 : 396,
    y = m ? 242 : 152
  photo('beach', 0, android ? 26 : 0, m ? W : 676, m ? (android ? 196 : 222) : H)
  box(24, 36, 134, 56, '#ffffff', 28)
  brand(40, 44)
  txt(mode, x, y, w, 30, 700)
  meta(
    join
      ? 'Mia invited you to Porto as an editor.'
      : create
        ? 'Create your account on trips.example'
        : 'Welcome back to Illuc.',
    x,
    y + 52,
    w,
  )
  let a = y + 104
  if (join) {
    photo('porto', x, a, w, 180, 20)
    row(x, a + 188, w, 'Porto', '14 - 18 May 2027  ·  3 travelers', 'Calendar', '')
    btn('Join trip', x, a + 280, w)
    btn('Decline', x, a + 340, w, 'plain')
    return
  }
  if (android) {
    field('Server address', 'https://trips.example', x, a, w, 'Server')
    a += 94
  }
  field('Username', 'mia', x, a, w, 'User')
  field('Password', '••••••••••••', x, a + 94, w, 'Eye')
  if (create) field('Confirm password', '••••••••••••', x, a + 188, w, 'Eye')
  else if (mode === 'Connection failed')
    alert('Server unavailable', 'Check the address and your connection.', x, a + 188, w, 'WifiOff')
  else row(x, a + 176, w, 'Device label', 'Optional', 'Devices', 'ChevronDown')
  btn(create ? 'Create account' : mode === 'Connection failed' ? 'Try again' : 'Sign in', x, a + 284, w)
}
function bookings(mine = false) {
  header('Bookings')
  const x = m ? 16 : 230,
    y = m ? 136 : 144,
    w = W - x * 2
  txt('Bookings', x, y, w - 110, 28, 700)
  btn('Add', x + w - 100, y - 4, 100, 'primary', 'Plus')
  tabs(['All', 'Mine'], mine ? 1 : 0, x, y + 64, m ? w : 250)
  txt('Saturday, 15 May', x, y + 152, w, 18, 600)
  box(x, y + 196, w, 164, soft, 22)
  icon('Ticket', x + 20, y + 216, 24)
  txt('Livraria Lello', x + 58, y + 211, w - 98, 18, 600)
  meta('09:30  ·  Entry ticket  ·  1 person', x + 58, y + 240, w - 66)
  icon('ChevronRight', x + w - 37, y + 220)
  rule(x + 16, y + 274, w - 32)
  txt('Mia Costa', x + 20, y + 292, w - 164, 15, 600)
  meta(android ? 'Available offline' : 'PDF  ·  146 KB', x + 20, y + 316, w - 164)
  btn('Open pass', x + w - 144, y + 288, 128, 'primary', 'Ticket')
  txt('Tuesday, 18 May', x, y + 392, w, 18, 600)
  if (!mine) row(x, y + 430, w, 'Casa do Rio', 'Check-out  ·  11:00', 'Bed')
  row(x, y + (mine ? 430 : 508), w, 'Porto to London', '17:20  ·  IC 204  ·  2 passes', 'Plane')
  rule(x, y + 602, w)
  row(x, y + 610, w, 'Earlier this trip', 'Friday, 14 May', 'Clock', 'ChevronDown')
}
function settings(name) {
  const sections = android
    ? [
        'Account',
        'Appearance',
        'Map appearance',
        'Travel estimates',
        'Devices',
        'Offline maps',
        'Server',
        'Sign out',
      ]
    : ['Account', 'Devices', 'Appearance', 'Instance']
  const groups = {
    Settings: sections.map((s, i) => [
      s,
      android
        ? [
            'Mia Costa',
            'System theme',
            'Porcelain  ·  Pop  ·  Balanced',
            'Automatic',
            '2 active sessions',
            '1 saved area',
            'trips.example',
            'This device only',
          ][i]
        : ['Mia Costa', '2 active sessions', 'System theme', 'trips.example'][i],
      (android
        ? ['User', 'Contrast', 'Map', 'Walk', 'Devices', 'WifiOff', 'Server', 'LogOut']
        : ['User', 'Devices', 'Contrast', 'Server'])[i],
    ]),
    Account: [
      ['Mia Costa', 'Display name  ·  mia', 'User', 'Edit'],
      ['Change password', 'Current password required', 'Key'],
      ['Sign out', 'This device only', 'LogOut'],
    ],
    Devices: [
      ['Pixel 9', 'This device  ·  Active now', 'Smartphone', 'Check'],
      ['Firefox on Linux', 'Last active yesterday', 'Monitor', 'More'],
      ['Sign out other devices', 'Keep this session active', 'LogOut'],
    ],
    Appearance: [
      ['Reduce transparency', 'Use opaque controls', 'Contrast', 'Check'],
      ['Map appearance', 'Porcelain  ·  Pop  ·  Balanced', 'Map'],
      ['Map labels', 'Place names and categories', 'MapPin'],
    ],
    'Map appearance': [
      ['Base map', 'Porcelain', 'Map'],
      ['Icons', 'Pop', 'Compass'],
      ['Density', 'Balanced', 'Sliders'],
      ['Place names', 'Visible', 'MapPin', 'Check'],
      ['Categories', 'Landmarks, food and transport', 'Folder'],
    ],
    'Travel estimates': [
      ['Coordinates shared', 'With your routing provider', 'Info', ''],
      ['Route estimates', 'Automatic when online', 'Route', 'Check'],
      ['Provider', 'Configured by the server', 'Server', ''],
    ],
    'Offline maps': [
      ['Porto centre', '98 MB  ·  Updated 14 May', 'Map', 'More'],
      ['Download area', 'Choose a trip and coverage', 'Plus'],
    ],
    Server: [
      ['trips.example', 'Connected  ·  Member', 'Server', 'Check'],
      ['Map providers', 'Routing and place lookup', 'Map'],
      ['Device name', 'Pixel 9', 'Smartphone', ''],
    ],
    Instance: [
      ['trips.example', 'Connected  ·  Administrator', 'Server', 'Check'],
      ['Updates', 'Up to date', 'Refresh'],
      ['Users', '4 active accounts', 'Users'],
      ['Invitations', '1 pending invitation', 'Link'],
    ],
    Users: [
      ['Mia Costa', 'Administrator  ·  You', 'Shield', ''],
      ['Sam Lee', 'Member  ·  Active', 'User', 'More'],
      ['Ana Dias', 'Member  ·  Disabled', 'User', 'More'],
    ],
    Invitations: [
      ['Create invitation', 'Single use', 'UserPlus'],
      ['Pending invitation', 'Expires 21 May 2027', 'Link', 'More'],
    ],
  }
  if (android) {
    groups.Account = [
      ['Mia Costa', 'Display name', 'User', ''],
      ['mia', 'Username', 'User', ''],
      ['Member', 'Server role  ·  trips.example', 'Shield', ''],
    ]
    groups.Appearance = groups.Appearance.slice(0, 1)
  } else {
    groups.Appearance[2] = ['Directions', 'Choose navigation provider', 'Directions']
    groups.Users.unshift(['Provision account', 'Create an account on this server', 'UserPlus'])
  }
  if (!m) {
    top()
    txt('Settings', 104, 130, 320, 32, 700)
    sections.forEach((v, i) =>
      row(
        92,
        206 + i * 74,
        276,
        v,
        '',
        ['User', 'Devices', 'Contrast', 'Server'][i],
        '',
        v === name ||
          (name === 'Map appearance' && i === 2) ||
          (['Users', 'Invitations'].includes(name) && i === 3),
      ),
    )
    box(418, 136, 1, 648, line)
  } else orb('ArrowLeft', 8, android ? 32 : 12, null)
  const x = m ? 16 : 476,
    w = m ? 358 : 730,
    y = m ? (android ? 94 : 72) : 136
  txt(name, x, y, w, 28, 700)
  let a = y + 62
  if (name === 'Settings' && android) {
    box(x, a, w, 48, soft, 24)
    icon('Search', x + 16, a + 14, 20)
    meta('Search settings', x + 48, a + 14, w - 56)
    a += 54
  }
  if (name === 'Appearance') {
    meta('Theme on this device', x, a, w)
    tabs(['System', 'Light', 'Dark'], 0, x, a + 32, w)
    a += 110
  }
  if (['Appearance', 'Map appearance', 'Offline maps'].includes(name)) {
    photo('map', x, a, w, 144, 16)
    meta('Porto  ·  Local preview', x, a + 154, w)
    a += 192
  }
  groups[name].forEach(([v, s, g, t], i) => {
    const step = name === 'Settings' ? 74 : 78
    row(x, a + i * step, w, v, s, g, t)
    rule(x + 46, a + i * step + 72, w - 50)
  })
  if (name === 'Map appearance') btn('Reset map', x, a + 400, 144, 'soft', 'Refresh')
}
function sheet(title, height, body, save = '', side = false) {
  box(0, 0, W, H, '#000000', 0, 'Backdrop', 0.36)
  const w = m ? 390 : side ? 490 : 550,
    h = !m && side ? H : height
  const x = m ? 0 : side ? W - w : (W - w) / 2,
    y = m ? H - h : side ? 0 : (H - h) / 2
  group(
    'Surface / ' + title,
    x,
    y,
    w,
    h,
    () => {
      if (m) box(w / 2 - 20, 9, 40, 4, line, 2)
      if (save) {
        btn('Cancel', 6, 20, 78, 'plain')
        btn(save, w - 98, 20, 86)
        txt(title, 86, 20, w - 188, m ? 17 : 20, 600, ink, 'center', 48)
      } else {
        txt(title, 22, 20, w - 88, m ? 21 : 24, 600, ink, 'left', 48)
        orb('Close', w - 62, 20, soft)
      }
      rule(0, 86, w)
      body(20, 104, w - 40)
    },
    paper,
    !m && side ? 0 : 24,
  )
}
function menu(title, items, x, y) {
  const w = 260,
    h = items.length * 52 + 16
  box(0, 0, W, H, '#000000', 0, 'Dismiss menu', 0.16)
  group(
    'Menu / ' + title,
    Math.min(W - w - 12, x),
    Math.min(y, H - h - 22),
    w,
    h,
    () => {
      items.forEach(([s, g], i) => {
        const danger = /Delete|Remove|Sign out/.test(s)
        if (danger) rule(16, 8 + i * 52, w - 32)
        icon(g, 18, 24 + i * 52, 20, danger ? red : ink)
        txt(s, 54, 8 + i * 52, w - 64, 15, 500, danger ? red : ink, 'left', 52)
      })
    },
    paper,
    20,
  )
}
const menus = {
  'Trip options': [
    ['Trip details', 'Info'],
    ['Settings', 'Sliders'],
  ],
  'Account menu': [
    ['Settings', 'Sliders'],
    ['Sign out', 'LogOut'],
  ],
  'Add stop': [
    ['Activity', 'Compass'],
    ['Food & drink', 'Utensils'],
    ['Stay', 'Bed'],
    ['Transportation', 'Train'],
  ],
  'Stop actions': [
    ['Edit', 'Edit'],
    ['Link booking', 'Link'],
    ['Move to another day', 'SwapDays'],
    ['Move up', 'ChevronUp'],
    ['Move down', 'ChevronDown'],
    ['Delete stop', 'Trash'],
  ],
  'Add booking': [
    ['Reservation', 'Ticket'],
    ['Stay', 'Bed'],
    ['Transportation', 'Plane'],
    ['File or link', 'Link'],
  ],
  'Saved actions': [
    ['Schedule visit', 'Calendar'],
    ['Edit collections', 'Folder'],
    ['Remove from Saved', 'Trash'],
  ],
  'Booking actions': [
    ['Edit booking', 'Edit'],
    ['Add file or link', 'Plus'],
    ['Delete booking', 'Trash'],
  ],
  'Travel mode': [
    ['Walk  ·  9 min', 'Walk'],
    ['Cycle  ·  4 min', 'Bike'],
    ['Drive  ·  6 min', 'Car'],
    ['Directions', 'Directions'],
  ],
}
const forms = {
  'New trip': [
    ['Destination', 'Porto, Portugal', 'Search'],
    ['Trip name', 'Porto'],
    ['Dates  ·  Optional', '14 - 18 May 2027', 'Calendar'],
    ['Home time zone', 'Europe/Lisbon  ·  UTC+1', 'Globe'],
    ['Trip summary', 'Porto  ·  5 days  ·  Lisbon time', 'Check'],
  ],
  'Edit trip': [
    ['Trip name', 'Porto'],
    ['Dates', '14 - 18 May 2027', 'Calendar'],
    ['Home time zone', 'Europe/Lisbon', 'Globe'],
    ['Notes', 'Book an early visit to the library.', 'Note'],
  ],
  'Set dates': [
    ['Start date', '14 May 2027', 'Calendar'],
    ['End date', '18 May 2027', 'Calendar'],
    ['Time zone', 'Europe/Lisbon', 'Globe'],
  ],
  Activity: [
    ['Find a place', 'Livraria Lello', 'Search'],
    ['Title', 'Livraria Lello'],
    ['Date', 'Saturday, 15 May', 'Calendar'],
    ['Local time  ·  Lisbon', '09:30 - 10:30', 'Clock'],
    ['Booking', 'Entry ticket  ·  ILL-204', 'Ticket'],
    ['Notes', 'Arrive ten minutes early.', 'Note'],
  ],
  'Manual entry': [
    ['Place name', 'Picnic by the river'],
    ['Address', 'Cais da Ribeira'],
    ['Date', 'Saturday, 15 May', 'Calendar'],
    ['Local time', '12:30', 'Clock'],
  ],
  'Food & drink': [
    ['Find a place', 'Café Guarany', 'Search'],
    ['Title', 'Lunch with Ana'],
    ['Date', 'Saturday, 15 May', 'Calendar'],
    ['Local time', '12:30 - 14:00', 'Clock'],
    ['Booking', 'Link reservation', 'Ticket'],
  ],
  Stay: [
    ['Property', 'Casa do Rio', 'Search'],
    ['Check-in', '14 May  ·  15:00', 'Calendar'],
    ['Check-out', '18 May  ·  11:00', 'Calendar'],
    ['Time zone', 'Europe/Lisbon', 'Globe'],
    ['Booking', 'Link confirmation', 'Ticket'],
  ],
  Transportation: [
    ['Mode', 'Flight', 'Plane'],
    ['From', 'New York  ·  JFK', 'Search'],
    ['Departure  ·  New York', '13 May  ·  22:30', 'Clock'],
    ['To', 'Porto  ·  OPO', 'Search'],
    ['Arrival  ·  Porto  ·  +1 day', '14 May  ·  10:20', 'Clock'],
    ['Segments', 'Add connection', 'Plus'],
  ],
  'Move stop': [
    ['Visit', 'Livraria Lello'],
    ['Move to', 'Sunday, 16 May', 'Calendar'],
    ['Position', 'Before lunch', 'List'],
    ['Booking impact', 'Entry remains on 15 May', 'Alert'],
  ],
  'Day details': [
    ['Saturday, 15 May', 'Libraries and the river'],
    ['Start from', 'Casa do Rio  ·  Automatic', 'Bed'],
    ['Notes', 'Walk down to Ribeira.', 'Note'],
  ],
  'Schedule visit': [
    ['Saved place', 'Sé do Porto', 'Bookmark'],
    ['Day', 'Sunday, 16 May', 'Calendar'],
    ['Start time', '11:30', 'Clock'],
    ['Duration', '45 minutes', 'ChevronDown'],
  ],
  'Save place': [
    ['Find a place', 'Sé do Porto', 'Search'],
    ['Collections', 'Sights', 'Folder'],
    ['Notes', 'Visit the cloister.', 'Note'],
  ],
  Reservation: [
    ['Title', 'Library entry'],
    ['Provider', 'Livraria Lello'],
    ['Reference', 'ILL-204', 'Copy'],
    ['Linked event', '15 May  ·  Livraria Lello', 'Calendar'],
    ['Travelers', 'Mia Costa', 'Users'],
  ],
  'File or link': [
    ['Original', 'entry-ticket.pdf  ·  146 KB', 'Ticket'],
    ['Booking', 'Livraria Lello', 'ChevronDown'],
    ['Holder', 'Mia Costa', 'User'],
    ['Can open', 'Mia Costa and Ana Dias', 'Users'],
    ['Valid for', '15 May  ·  09:30', 'Clock'],
  ],
  'Invite traveler': [
    ['Role', 'Editor', 'ChevronDown'],
    ['Access', 'Can change plans and bookings'],
    ['Invitation', 'Create a private link', 'Link'],
  ],
  'Provision account': [
    ['Username', 'ana'],
    ['Display name', 'Ana Dias'],
    ['Role', 'Member', 'ChevronDown'],
    ['Temporary password', '••••••••••', 'Eye'],
  ],
  'Change password': [
    ['Current password', '••••••••••••', 'Eye'],
    ['New password', '••••••••••••', 'Eye'],
    ['Repeat password', '••••••••••••', 'Eye'],
  ],
}
function form(name) {
  const rows = forms[name]
  sheet(
    name,
    154 + rows.length * 94,
    (x, y, w) => {
      rows.forEach(([s, v, g], i) => field(s, v, x, y + i * 94, w, g))
    },
    name === 'New trip' ? 'Create' : name === 'Move stop' ? 'Move' : 'Save',
  )
}

const panels = {
  'Invite link': [
    ['Editor invitation', 'Expires 21 May 2027', 'Users', ''],
    ['Copy private link', 'Only share with invited travelers', 'Copy'],
    ['Revoke link', 'Prevent new joins', 'Trash'],
  ],
  'Shared trip': [
    ['Ana Dias', 'Owner', 'Shield', ''],
    ['Mia Costa', 'Editor  ·  You', 'User', ''],
    ['Leave trip', 'Lose access to Porto', 'LogOut'],
  ],
  'Trip details': [
    ['Porto, Portugal', '14 - 18 May 2027  ·  Lisbon time', 'Globe', ''],
    ['Trip notes', 'Book an early visit to the library.', 'Note', ''],
    ['Edit trip', 'Change dates, destination or notes', 'Edit'],
    ['Delete trip', 'Owner only', 'Trash'],
  ],
  Members: [
    ['Mia Costa', 'Owner  ·  You', 'Shield', ''],
    ['Ana Dias', 'Editor', 'User', 'More'],
    ['Sam Lee', 'Viewer', 'User', 'More'],
    ['Invite traveler', 'Choose a role and share a link', 'UserPlus'],
  ],
  'Member access': [
    ['Editor', 'Can add and edit plans', 'Edit', 'Check'],
    ['Viewer', 'Can view this trip', 'Eye', ''],
    ['Transfer ownership', 'Make Ana the owner', 'Shield'],
    ['Remove Ana', 'Revokes access to Porto', 'Trash'],
  ],
  'Start point': [
    ['Automatic', 'Use the current stay or arrival', 'Check', 'Check'],
    ['Choose a stay', 'Casa do Rio', 'Bed'],
    ['Custom location', 'Find a place', 'Search'],
    ['No start point', 'Begin with the first visit', 'MapPin'],
  ],
  'Schedule conflict': [
    ['Not enough travel time', 'Travel takes 9 min. You have 5 min.', 'Alert', ''],
    ['Leave earlier', 'End your first visit at 10:50', 'Clock'],
    ['Change next visit', 'Move São Bento to 11:05', 'Edit'],
    ['Keep current times', 'Confirmation times stay fixed', 'Check'],
  ],
  Collections: [
    ['Sights', '2 places', 'Folder', 'Check'],
    ['Cafés', '1 place', 'Folder', ''],
    ['New collection', 'Group places for later', 'Plus'],
  ],
  'Search places': [
    ['Livraria', 'Porto, Portugal', 'Search', 'Close'],
    ['Livraria Lello', 'Rua das Carmelitas, 144', 'MapPin'],
    ['Livraria Latina', 'Rua de Santa Catarina', 'MapPin'],
    ['Enter manually', 'Use a name and address', 'Edit'],
  ],
  'Livraria Lello': [
    ['Rua das Carmelitas, 144', 'Porto, Portugal', 'MapPin', ''],
    ['Add to Saturday', '15 May  ·  Choose a time', 'Plus'],
    ['Save for later', 'Choose a collection', 'Bookmark'],
    ['Directions', 'Open navigation app', 'Directions'],
  ],
  'Map days': [
    ['Follow selected day', 'Saturday, 15 May', 'Calendar', ''],
    ['Compare days', '2 selected', 'Map', 'Check'],
    ['Friday, 14 May', 'Day 1', 'Calendar', 'Check'],
    ['Saturday, 15 May', 'Day 2', 'Calendar', 'Check'],
    ['Sunday, 16 May', 'Day 3', 'Calendar', ''],
  ],
  Explore: [
    ['Food & drink', 'Nearby cafés and restaurants', 'Utensils'],
    ['Sights', 'Museums and landmarks', 'Compass'],
    ['Parks', 'Walks and gardens', 'TreePine'],
    ['Clear results', 'Keep saved and planned places', 'Close'],
  ],
  'Map controls': [
    ['Routes', 'Show walking paths', 'Route', 'Check'],
    ['3D buildings', 'Show relief when available', 'Map', 'Check'],
    ['Map appearance', 'Porcelain  ·  Pop  ·  Balanced', 'Sliders'],
  ],
  'Booking details': [
    ['Livraria Lello', 'Saturday, 15 May  ·  09:30', 'Ticket', 'More'],
    ['ILL-204', 'Copy booking reference', 'Copy', ''],
    ['Entry ticket', 'Mia Costa  ·  PDF', 'Ticket'],
    ['Can open', 'Mia Costa and Ana Dias', 'Users', ''],
    ['Linked visit', 'Livraria Lello  ·  Day 2', 'Calendar'],
    ['Add file or link', 'Choose who can open it', 'Plus'],
  ],
  'Ticket actions': [
    ['Replace file', 'Existing shares will be reviewed', 'Refresh'],
    ['Edit access', 'Choose who can open the original', 'Users'],
    ['Delete ticket', 'Removes the original for everyone', 'Trash'],
  ],
  'Pass offline': [
    ['Entry ticket', 'Mia Costa  ·  Internet required', 'WifiOff', ''],
    ['ILL-204', 'Copy booking reference', 'Copy', ''],
    ['Reconnect to open', 'The original is stored on the server.', 'Info', ''],
  ],
  Passes: [
    ['3 passes', '1 available offline', 'Ticket', ''],
    ['Mia Costa', 'Available offline  ·  Open pass', 'Check'],
    ['Ana Dias', 'Download pass  ·  148 KB', 'Ticket'],
    ['Unassigned', 'Issuer link  ·  Internet required', 'Link', ''],
  ],
  'Available offline': [
    ['Itinerary', 'Saved today at 08:15', 'Check', ''],
    ['Authorized passes', '1 of 2 files saved  ·  1 issuer link', 'Ticket'],
    ['Map coverage', '4 of 6 stops covered', 'Map'],
    ['Download map', 'Include the two missing stops', 'Plus'],
  ],
  'Download area': [
    ['Porto and nearby stops', 'Estimated size  ·  98 MB', 'Map', 'Check'],
    ['Downloading  ·  62%', 'Keep Illuc open to finish.', 'Refresh', ''],
    ['Cancel download', 'Existing areas will stay available', 'Close'],
  ],
  'Outside saved area': [
    ['Partial coverage', 'Some streets are unavailable offline.', 'WifiOff', ''],
    ['Return to saved area', 'Porto centre', 'Map'],
  ],
  'Save failed': [
    ['Draft kept', 'Could not reach the server.', 'WifiOff', ''],
    ['Try again', 'Save your changes to Livraria Lello', 'Refresh'],
    ['Continue editing', 'Return to the activity', 'Edit'],
  ],
  'Transfer ownership': [
    ['Make Ana the owner?', 'You will become an editor.', 'Shield', ''],
    ['Keep current roles', 'Mia remains the owner', 'Close'],
    ['Transfer to Ana', 'Applies only to Porto', 'Users'],
  ],
  'Review changes': [
    ['Ana edited this visit', 'The server has a newer version.', 'Alert', ''],
    ['Latest start time', '10:00  ·  Updated by Ana', 'Clock', ''],
    ['Your draft', '09:30  ·  Arrive ten minutes early', 'Note', ''],
    ['Reapply my note', 'Keep the new time of 10:00', 'Check'],
    ['Use latest version', 'Discard my draft', 'Refresh'],
  ],
  'No route': [
    ['Route unavailable', 'No estimate between these stops.', 'Alert', ''],
    ['Retry route', 'Livraria Lello to São Bento', 'Refresh'],
    ['Directions', 'Open a navigation app', 'Directions'],
  ],
}
const confirms = {
  'Delete stop': ['Delete Livraria Lello?', 'The booking stays in Bookings.', 'Delete stop'],
  'Delete trip': ['Delete Porto?', 'This removes the trip for all travelers.', 'Delete trip'],
  'Discard changes': [
    'Discard unsaved edits?',
    'Your last saved version will stay intact.',
    'Discard changes',
  ],
  'Sign out': ['Sign out of Illuc?', 'Private data will be cleared on this device.', 'Sign out'],
  'Revoke session': ['Sign out Firefox?', 'The session on Linux will end.', 'End session'],
  'Leave trip': ['Leave Porto?', 'You will lose access to this trip.', 'Leave trip'],
  'Remove traveler': ['Remove Ana from Porto?', 'Ana will lose access to this trip.', 'Remove Ana'],
}
function overlay(name) {
  if (name === 'Choose date') {
    sheet('May 2027', 542, (x, y, w) => {
      const step = w / 7
      ;['M', 'T', 'W', 'T', 'F', 'S', 'S'].forEach((v, i) =>
        txt(v, x + i * step, y, step, 14, 500, muted, 'center'),
      )
      for (let d = 1; d <= 31; d++) {
        const a = x + ((d + 4) % 7) * step,
          b = y + 30 + Math.floor((d + 4) / 7) * 50
        if (d === 15) box(a + step / 2 - 22, b, 44, 44, ink, 22)
        txt(String(d), a, b, step, 15, 600, d === 15 ? bg : ink, 'center', 44)
      }
      btn('Type date', x, y + 348, 140, 'soft', 'Edit')
      btn('Done', x + w - 102, y + 348, 102)
    })
  } else if (name === 'Local time') {
    sheet('Local time', 390, (x, y, w) => {
      meta('Saturday, 15 May  ·  Europe/Lisbon', x, y, w)
      field('Hours', '09', x, y + 48, w / 2 - 6)
      field('Minutes', '30', x + w / 2 + 6, y + 48, w / 2 - 6)
      btn('Time picker', x, y + 178, 152, 'soft', 'Clock')
      btn('Done', x + w - 102, y + 178, 102)
    })
  } else if (name in menus) {
    const choices = menus[name].slice()
    if (name === 'Trip options' && android)
      choices.splice(1, 0, ['Available offline', 'WifiOff'], ['Refresh trip', 'Refresh'])
    const [x, y] = {
      'Trip options': [W - 314, 82],
      'Account menu': [W - 316, 76],
      'Add booking': [W - 490, 192],
      'Add stop': [305, 330],
      'Stop actions': [312, 556],
      'Travel mode': [128, 464],
      'Saved actions': [312, 418],
      'Booking actions': [W - 308, 176],
    }[name]
    menu(
      name,
      choices,
      m ? 118 : x,
      m
        ? {
            'Trip options': 84,
            'Account menu': 76,
            'Add booking': 196,
            'Add stop': 348,
            'Stop actions': 536,
            'Travel mode': 488,
            'Saved actions': 402,
            'Booking actions': 394,
          }[name] || 370
        : y,
    )
  } else if (name in forms) form(name)
  else if (name in panels) {
    const rows = panels[name].slice()
    if (android && name === 'Trip details')
      rows.splice(1, 0, ['Available offline', '4 of 6 pinned stops covered', 'WifiOff'])
    if (android && name === 'Map controls')
      rows.push(['Available offline', 'Check downloads for Porto', 'WifiOff'])
    sheet(
      name,
      142 + rows.length * 78,
      (x, y, w) => {
        rows.forEach(([s, v, g, t], i) => {
          row(x, y + i * 78, w, s, v, g, t, i === 0)
          if (i > 0 && i !== rows.length - 1) rule(x + 46, y + i * 78 + 74, w - 50)
        })
      },
      '',
      name === 'Booking details',
    )
  } else if (name in confirms) {
    const [title, sub, action] = confirms[name]
    sheet(title, 304, (x, y, w) => {
      meta(sub, x, y, w)
      btn(name === 'Discard changes' ? 'Keep editing' : 'Cancel', x, y + 54, w)
      btn(action, x, y + 114, w, 'danger')
    })
  } else if (name === 'Pass viewer') {
    sheet('Entry ticket', 626, (x, y, w) => {
      box(x, y, w, 374, soft, 20)
      meta('SAMPLE  /  NOT VALID FOR ENTRY', x + 20, y + 26, w - 40)
      txt('Livraria Lello', x + 20, y + 68, w - 40, 26, 700)
      txt('15 May 2027  ·  09:30', x + 20, y + 118, w - 40, 16)
      rule(x + 20, y + 166, w - 40)
      meta('TICKET HOLDER', x + 20, y + 190, w - 40)
      txt('Mia Costa', x + 20, y + 214, w - 40, 20, 600)
      for (let i = 0; i < 78; i++)
        box(x + 22 + (i * (w - 44)) / 78, y + 276, (i % 3) + 1, 48, ink, 0, 'Sample stripe')
      txt('ILL-204', x, y + 332, w, 14, 600, ink, 'center')
      row(x, y + 390, w, 'entry-ticket.pdf', android ? 'Available offline' : 'PDF  ·  146 KB', 'Ticket', '')
    })
  }
}
function draw(name) {
  if (['Sign in', 'Connection failed', 'Accept invite', 'First administrator', 'Join trip'].includes(name))
    return access(name)
  if (
    [
      'Settings',
      'Account',
      'Devices',
      'Appearance',
      'Map appearance',
      'Instance',
      'Users',
      'Invitations',
      'Travel estimates',
      'Offline maps',
      'Server',
    ].includes(name)
  )
    return settings(name)
  if (
    ['My trips', 'Past trips', 'Empty', 'Loading', 'Sync failed', 'New trip', 'Account menu'].includes(name)
  )
    trips(name)
  else if (name === 'Provision account') settings('Users')
  else if (['Change password', 'Sign out', 'Revoke session'].includes(name))
    settings(name === 'Revoke session' ? 'Devices' : android && name === 'Sign out' ? 'Settings' : 'Account')
  else if (
    [
      'Bookings',
      'Mine',
      'Add booking',
      'Booking details',
      'Booking actions',
      'Reservation',
      'File or link',
      'Ticket actions',
      'Pass offline',
      'Passes',
      'Pass viewer',
    ].includes(name)
  ) {
    bookings(name === 'Mine')
    if (name === 'Booking actions' || name === 'Ticket actions') overlay('Booking details')
  } else if (
    ['Search places', 'Livraria Lello', 'Explore', 'Map controls', 'Map days', 'Outside saved area'].includes(
      name,
    )
  ) {
    if (m) {
      header()
      map(name === 'Search places' ? 'Search' : 'Plan')
    } else plan()
  } else if (['Save place', 'Saved actions', 'Collections', 'Schedule visit', 'Set dates'].includes(name))
    plan(name === 'Set dates' ? 'Undated' : 'Saved')
  else plan(name)
  if (['Save failed', 'Review changes', 'Discard changes', 'Choose date', 'Local time'].includes(name))
    form('Activity')
  overlay(name)
}
const flows = [
  [
    '01  Trips and access',
    'Sign in|Connection failed|First administrator|Accept invite|Join trip|My trips|Past trips|Account menu|Loading|Empty|Sync failed|New trip|Undated|Set dates',
  ],
  [
    '02  Daily plan',
    'Plan|Map|Day details|Start point|Add stop|Activity|Choose date|Local time|Manual entry|Food & drink|Stay|Transportation|Stop actions|Move stop|Travel mode|Schedule conflict|Journey day|Empty day|Viewer|Delete stop',
  ],
  [
    '03  Saved and discovery',
    'Saved|Saved map|Save place|Saved actions|Collections|Schedule visit|Search places|Livraria Lello|Explore|Map days|Map controls|No route',
  ],
  [
    '04  Bookings and passes',
    'Bookings|Mine|Add booking|Reservation|Booking details|Booking actions|File or link|Ticket actions|Passes|Pass offline|Pass viewer',
  ],
  [
    '05  Sharing and recovery',
    'Trip options|Trip details|Edit trip|Members|Shared trip|Invite traveler|Invite link|Member access|Transfer ownership|Remove traveler|Leave trip|Review changes|Save failed|Discard changes|Delete trip',
  ],
  [
    '06  Settings',
    'Settings|Account|Change password|Devices|Revoke session|Appearance|Map appearance|Travel estimates|Server|Instance|Users|Provision account|Invitations|Sign out',
  ],
  ['07  Offline', 'Offline|Available offline|Offline maps|Download area|Outside saved area'],
  ['08  Night', 'My trips|Plan|Map|Activity|Bookings|Appearance'],
]
for (const [flow, states] of flows) {
  for (const name of states.split('|')) {
    for (const platform of ['Web', 'Android', 'Mobile web']) {
      m = platform !== 'Web'
      android = platform === 'Android'
      if (
        !android &&
        [
          'Offline',
          'Available offline',
          'Offline maps',
          'Download area',
          'Outside saved area',
          'Travel estimates',
          'Server',
          'Passes',
        ].includes(name)
      )
        continue
      if (
        android &&
        [
          'Provision account',
          'Change password',
          'Account menu',
          'First administrator',
          'Accept invite',
          'Join trip',
          'Instance',
          'Users',
          'Invitations',
        ].includes(name)
      )
        continue
      if (!m && ['Settings', 'Map', 'Saved map'].includes(name)) continue

      W = m ? 390 : 1360
      H = m ? 844 : 900
      ;[ink, muted, bg, paper, soft, line, red] = flow.startsWith('08') ? dark : light
      root = parent = { name, platform, flow, w: W, h: H, fill: bg, children: [] }
      if (android) {
        txt('9:41', 22, 4, 70, 13, 600)
        icon('Signal', W - 78, 5, 52)
        parent.children.at(-1).h = 16
      }
      draw(name)
      if (android) box(132, H - 10, 126, 4, ink, 2, 'Gesture inset')
      screens.push(root)
    }
  }
}
