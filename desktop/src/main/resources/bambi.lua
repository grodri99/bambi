-- Reproductor de Bambi para Windows: lo que la tele dibuja encima del vídeo, calcado de feature/player (PlayerScreen,
-- PlayerTracks, PauseInfo, SeekThumbnails…). Las medidas van en los mismos «dp» que allí (la tele son 960×540) y `u`
-- los pasa a píxeles. Es un script de mpv que Bambi escribe junto a cada reproducción; no se descarga nada.
local mp = require 'mp'
local options = require 'mp.options'
local utils = require 'mp.utils'
local o = { intro = "", recap = "", outro = "", next = "no", slate = "no", accent = "E50914", lang = "es", autosubs = "no", substyle = "", badges = "",
  info = "", pauseinfo = "no", thumbs = "no", nearby = "no", eq = "OFF", credits = "", from = "", skin = "6:8:12:20:15161E:8", bars = "yes" }
options.read_options(o, "bambi")

local EN = o.lang == "en"
local function tr(es, en) if EN then return en end return es end

local function range(s)
  local a, b = s:match("^([%d%.]+)%-(%-?[%d%.]+)$")
  if not a then return nil end
  return { tonumber(a), tonumber(b) }
end
local skips = {}
for _, k in ipairs({ "recap", "intro" }) do
  local r = range(o[k])
  if r then table.insert(skips, { name = k, s = r[1], e = r[2] }) end
end
local outro = range(o.outro)

local function bgr(hex)
  if not hex:match("^%x%x%x%x%x%x$") then hex = "E50914" end
  return hex:sub(5, 6) .. hex:sub(3, 4) .. hex:sub(1, 2)
end
local ACCENT, WHITE, BLACK = bgr(o.accent), "FFFFFF", "000000"
-- Lo que cambia con el tema: esquinas de imágenes, piezas pequeñas, filas y ventanas, su color y el borde.
local SKIN = {}
do
  local v = {}
  for part in o.skin:gmatch("[^:]+") do v[#v + 1] = part end
  SKIN = { image = tonumber(v[1]) or 6, small = tonumber(v[2]) or 8, row = tonumber(v[3]) or 12, dialog = tonumber(v[4]) or 20, color = bgr(v[5] or "15161E"), outline = (tonumber(v[6]) or 8) / 100 }
end

local PATHS = {
  play = "m 8 5 l 8 19 l 19 12",
  pause = "m 6 19 l 10 19 l 10 5 l 6 5 l 6 19 m 14 5 l 14 19 l 18 19 l 18 5 l 14 5",
  nextep = "m 6 18 l 14.5 12 l 6 6 l 6 18 m 16 6 l 16 18 l 18 18 l 18 6 l 16 6",
  fwd = "m 4 18 l 12.5 12 l 4 6 l 4 18 m 13 6 l 13 18 l 21.5 12 l 13 6",
  movie = "m 18 4 l 20 8 l 17 8 l 15 4 l 13 4 l 15 8 l 12 8 l 10 4 l 8 4 l 10 8 l 7 8 l 5 4 l 4 4 b 2.9 4 2.01 4.9 2.01 6 l 2 18 b 2 19.1 2.9 20 4 20 l 20 20 b 21.1 20 22 19.1 22 18 l 22 4 l 18 4",
  mem = "m 15 9 l 9 9 l 9 15 l 15 15 l 15 9 m 19 11 l 21 11 l 21 13 l 19 13 l 19 15 l 17 15 l 17 17 l 15 17 l 15 19 l 13 19 l 13 17 l 11 17 l 11 19 l 9 19 l 9 17 l 7 17 l 7 15 l 5 15 l 5 13 l 7 13 l 7 11 l 5 11 l 5 9 l 7 9 l 7 9 l 5 9 l 5 7 l 7 7 l 7 5 l 9 5 l 9 3 l 11 3 l 11 5 l 13 5 l 13 3 l 15 3 l 15 5 l 17 5 l 17 7 l 19 7 l 19 9 l 17 9 l 17 11 m 17 7 l 7 7 l 7 17 l 17 17 l 17 7",
  star = "m 12 17.27 l 18.18 21 l 16.54 13.97 l 22 9.24 l 14.81 8.63 l 12 2 l 9.19 8.63 l 2 9.24 l 7.46 13.97 l 5.82 21",
  hdr = "m 19 4 l 5 4 b 3.89 4 3 4.9 3 6 l 3 18 b 3 19.1 3.89 20 5 20 l 19 20 b 20.1 20 21 19.1 21 18 l 21 6 b 21 4.9 20.1 4 19 4 m 11 15 l 9.5 15 l 9.5 13 l 7.5 13 l 7.5 15 l 6 15 l 6 9 l 7.5 9 l 7.5 11.5 l 9.5 11.5 l 9.5 9 l 11 9 l 11 15 m 18 14 b 18 14.55 17.55 15 17 15 l 13 15 l 13 9 l 17 9 b 17.55 9 18 9.45 18 10 l 18 14 m 16.5 10.5 l 14.5 10.5 l 14.5 13.5 l 16.5 13.5 l 16.5 10.5",
  tv = "m 21 3 l 3 3 b 1.9 3 1 3.9 1 5 l 1 17 b 1 18.1 1.9 19 3 19 l 8 19 l 8 21 l 16 21 l 16 19 l 21 19 b 22.1 19 22.99 18.1 22.99 17 l 23 5 b 23 3.9 22.1 3 21 3 m 21 17 l 3 17 l 3 5 l 21 5 l 21 17",
  back = "m 20 11 l 7.83 11 l 13.42 5.41 l 12 4 l 4 12 l 12 20 l 13.41 18.59 l 7.83 13 l 20 13 l 20 11",
}
-- 400
local W400 = "248 258 320 616 562 732 622 175 342 348 431 567 197 276 264 413 562 562 562 562 562 562 562 562 562 562 242 211 508 549 523 473 898 652 623 651 656 568 553 681 713 272 552 627 539 873 713 688 631 688 616 594 597 648 637 887 627 601 599 265 411 265 418 451 309 544 562 523 564 530 348 562 551 243 239 507 243 877 552 570 562 568 339 516 327 551 484 751 496 473 496 338 244 338 680 0 0 0 0 0 0 0 0 0 0 0 0 0 0 0 0 0 0 0 0 0 0 0 0 0 0 0 0 0 0 0 0 0 248 244 547 582 713 525 240 613 418 786 447 469 554 276 786 458 374 535 367 367 313 567 489 261 248 367 455 469 732 776 778 474 652 652 652 652 652 652 935 651 568 568 568 568 272 272 272 272 671 713 688 688 688 688 688 534 688 648 648 648 648 601 591 595 544 544 544 544 544 544 845 523 530 530 530 530 248 248 248 248 586 552 570 570 570 570 570 571 567 551 551 551 551 473 576 473"
-- 500
local W500 = "249 265 319 603 568 736 641 167 346 350 443 555 224 340 278 390 568 568 568 568 568 568 568 568 568 568 264 240 509 562 520 486 897 663 631 653 653 565 551 681 709 283 556 632 540 875 709 689 638 689 629 605 609 654 646 880 631 611 603 271 417 271 429 448 320 539 562 522 563 536 353 567 556 255 251 521 255 871 557 567 562 566 354 515 333 556 496 742 503 490 503 333 249 333 663 0 0 0 0 0 0 0 0 0 0 0 0 0 0 0 0 0 0 0 0 0 0 0 0 0 0 0 0 0 0 0 0 0 249 265 563 588 702 531 246 622 446 786 445 486 552 340 786 481 382 536 370 370 322 594 489 283 259 370 457 486 724 767 795 487 663 663 663 663 663 663 937 653 565 565 565 565 283 283 283 283 667 709 689 689 689 689 689 532 688 654 654 654 654 611 601 615 539 539 539 539 539 539 845 522 536 536 536 536 261 261 261 261 580 557 567 567 567 567 567 571 565 556 556 556 556 490 571 490"
-- 700
local W700 = "249 271 318 592 574 739 658 161 350 351 454 545 246 394 290 371 574 574 574 574 574 574 574 574 574 574 282 263 510 574 516 498 896 672 638 654 650 562 549 682 706 292 559 636 541 875 706 689 645 689 641 616 620 659 653 875 635 619 607 277 421 277 438 445 330 535 562 521 563 540 358 571 560 265 260 534 265 866 561 564 562 564 366 514 338 560 506 734 509 503 509 330 252 330 648 0 0 0 0 0 0 0 0 0 0 0 0 0 0 0 0 0 0 0 0 0 0 0 0 0 0 0 0 0 0 0 0 0 249 283 577 594 692 536 251 628 470 786 444 500 551 394 786 500 390 537 373 373 330 618 489 302 269 373 458 500 716 759 810 498 672 672 672 672 672 672 938 654 562 562 562 562 292 292 292 292 665 706 689 689 689 689 689 531 688 659 659 659 659 619 609 632 535 535 535 535 535 535 845 521 540 540 540 540 273 273 273 273 575 561 564 564 564 564 564 570 564 560 560 560 560 503 566 503"
local WIDTHS = {}
for weight, raw in pairs({ [400] = W400, [500] = W500, [700] = W700 }) do
  local t, cp = {}, 32
  for n in raw:gmatch("%d+") do t[cp] = tonumber(n) / 1000; cp = cp + 1 end
  t[0x2026], t[0x2039], t[0x203A], t[0x2212] = 0.67, 0.3, 0.3, 0.57
  -- Las flechas se dibujan (Roboto no las trae).
  t[0x25C0], t[0x25B6], t[0x25B2], t[0x25BC] = 0.95, 0.95, 0.95, 0.95
  WIDTHS[weight] = t
end

-- Texto ------------------------------------------------------------------------------------------------------------
local function chars(s)
  local list, i = {}, 1
  while i <= #s do
    local b = s:byte(i)
    local n = b < 0x80 and 1 or b < 0xE0 and 2 or b < 0xF0 and 3 or 4
    list[#list + 1] = s:sub(i, i + n - 1)
    i = i + n
  end
  return list
end
local function codepoint(c)
  local a, b, d, e = c:byte(1, 4)
  if not b then return a end
  if not d then return (a % 0x20) * 0x40 + b % 0x40 end
  if not e then return (a % 0x10) * 0x1000 + (b % 0x40) * 0x40 + d % 0x40 end
  return 0x1F600
end
-- Ancho en dp de un texto en Roboto.
local function measure(s, size, weight, spacing)
  local t, w = WIDTHS[weight] or WIDTHS[400], 0
  for _, c in ipairs(chars(s)) do w = w + (t[codepoint(c)] or 0.62) * size + (spacing or 0) end
  return w
end
local function ellipsis(s, max, size, weight, spacing)
  s = tostring(s or ""):gsub("[\r\n]", " ")
  if measure(s, size, weight, spacing) <= max then return s end
  local t, w, out = WIDTHS[weight] or WIDTHS[400], 0.67 * size, {}
  for _, c in ipairs(chars(s)) do
    w = w + (t[codepoint(c)] or 0.62) * size + (spacing or 0)
    if w > max then break end
    out[#out + 1] = c
  end
  return (table.concat(out):gsub("%s+$", "")) .. "…"
end
local function wrap(s, max, lines, size, weight, spacing)
  local out, line = {}, ""
  for word in tostring(s or ""):gmatch("%S+") do
    local try = line == "" and word or (line .. " " .. word)
    if line ~= "" and measure(try, size, weight, spacing) > max then
      out[#out + 1] = line
      line = word
      if #out == lines then
        out[lines] = ellipsis(out[lines] .. " " .. word .. "                                        x", max, size, weight, spacing)
        return out
      end
    else line = try end
  end
  if line ~= "" then out[#out + 1] = line end
  return out
end
local function esc(s)
  s = tostring(s or "")
  s = s:gsub("\\", "\\\239\187\191")
  s = s:gsub("{", "\\{")
  s = s:gsub("}", "\\}")
  s = s:gsub("[\r\n]", " ")
  -- libass se come los espacios del principio y del final: van duros.
  s = s:gsub("^ +", function(e) return ("\\h"):rep(#e) end)
  s = s:gsub(" +$", function(e) return ("\\h"):rep(#e) end)
  return s
end
local function clock(t)
  t = math.max(0, math.floor(t or 0))
  local h, m, s = math.floor(t / 3600), math.floor(t / 60) % 60, t % 60
  if h > 0 then return string.format("%d:%02d:%02d", h, m, s) end
  return string.format("%d:%02d", m, s)
end
local function number(v, decimals)
  local s = string.format("%." .. decimals .. "f", v)
  if decimals > 0 then s = s:gsub("0+$", ""):gsub("%.$", "") end
  return EN and s or (s:gsub("%.", ","))
end

-- Dibujo (ASS) -----------------------------------------------------------------------------------------------------
local W, H, u, Wd, Hd = 0, 0, 2, 960, 540
local fade = 1
local out = {}
local function r(v) return math.floor(v + 0.5) end
local function alpha(a) return r(255 * (1 - math.max(0, math.min(1, a * fade)))) end
local clip = nil -- lo que se sale de una lista se corta en su borde
local function put(s) out[#out + 1] = clip and ("{" .. clip .. s:sub(2)) or s end
-- Trazado en dp, con precisión de octavos de píxel.
local function px8(v) return r(v * u * 8) end
local function shape(path, color, a, extra)
  put(string.format("{\\an7\\pos(0,0)\\bord0\\shad0\\1c&H%s&\\1a&H%02X&%s\\p4}%s{\\p0}", color, alpha(a), extra or "", path))
end
local function rect(x, y, w, h, color, a, extra)
  local x1, y1, x2, y2 = px8(x), px8(y), px8(x + w), px8(y + h)
  shape(string.format("m %d %d l %d %d l %d %d l %d %d", x1, y1, x2, y1, x2, y2, x1, y2), color, a, extra)
end
local function rrectPath(x, y, w, h, rad)
  rad = math.min(rad, w / 2, h / 2)
  local c = rad * 0.448
  local function p(...) local t = {} for i, v in ipairs({ ... }) do t[i] = px8(v) end return table.concat(t, " ") end
  return "m " .. p(x + rad, y) ..
    " l " .. p(x + w - rad, y) .. " b " .. p(x + w - c, y, x + w, y + c, x + w, y + rad) ..
    " l " .. p(x + w, y + h - rad) .. " b " .. p(x + w, y + h - c, x + w - c, y + h, x + w - rad, y + h) ..
    " l " .. p(x + rad, y + h) .. " b " .. p(x + c, y + h, x, y + h - c, x, y + h - rad) ..
    " l " .. p(x, y + rad) .. " b " .. p(x, y + c, x + c, y, x + rad, y)
end
-- Con [border], como en Compose: el borde queda dentro de la medida.
local function rrect(x, y, w, h, rad, color, a, border, bcolor, ba)
  if border then
    shape(rrectPath(x + border, y + border, w - border * 2, h - border * 2, math.max(0, rad - border)), color, a,
      string.format("\\bord%.2f\\3c&H%s&\\3a&H%02X&", border * u, bcolor or WHITE, alpha(ba or 1)))
  else shape(rrectPath(x, y, w, h, rad), color, a) end
end
local function circle(cx, cy, rad, color, a) shape(rrectPath(cx - rad, cy - rad, rad * 2, rad * 2, rad), color, a) end
local iconCache = {}
-- Un icono de Bambi (24×24) centrado en ese punto.
local function icon(name, cx, cy, size, color, a)
  local key = name .. size .. ":" .. u
  local path = iconCache[key]
  if not path then
    local k = size / 24 * u * 8
    path = PATHS[name]:gsub("%-?[%d%.]+", function(n) return tostring(r(tonumber(n) * k)) end)
    iconCache[key] = path
  end
  put(string.format("{\\an7\\pos(%d,%d)\\bord0\\shad0\\1c&H%s&\\1a&H%02X&\\p4}%s{\\p0}", r((cx - size / 2) * u), r((cy - size / 2) * u), color, alpha(a), path))
end
local function gradientDown(y, h, a1, a2)
  local bands = 60
  -- Cada franja, en píxeles enteros: si no, se notan las juntas.
  local last = r(y * u)
  for i = 1, bands do
    local edge = r((y + h * i / bands) * u)
    if edge > last then rect(0, last / u, Wd, (edge - last) / u, BLACK, a1 + (a2 - a1) * (i - 0.5) / bands) end
    last = edge
  end
end
-- De izquierda a derecha, por tramos: { {0, a}, {0.6, a}, {1, a} }.
local function gradientAcross(x, w, stops)
  local bands = 80
  local last = r(x * u)
  for i = 0, bands - 1 do
    local f, a = (i + 0.5) / bands, stops[#stops][2]
    for k = 1, #stops - 1 do
      local s1, s2 = stops[k], stops[k + 1]
      if f >= s1[1] and f <= s2[1] then a = s1[2] + (s2[2] - s1[2]) * (f - s1[1]) / (s2[1] - s1[1]); break end
    end
    local edge = r((x + w * (i + 1) / bands) * u)
    if edge > last then rect(last / u, 0, (edge - last) / u, Hd, BLACK, a) end
    last = edge
  end
end

local ARROWS = { ["◀"] = { 0.72, -0.31, 0.72, 0.31, 0.2, 0 }, ["▶"] = { 0.24, -0.31, 0.76, 0, 0.24, 0.31 }, ["▼"] = { 0.14, -0.24, 0.8, -0.24, 0.47, 0.3 }, ["▲"] = { 0.14, 0.24, 0.8, 0.24, 0.47, -0.3 } }
local function plain(x, cy, an, size, weight, s, color, a, spacing)
  -- libass mide la letra por su caja (1946 + 512 de 2048), no por el cuerpo.
  put(string.format("{\\an%d\\pos(%.1f,%.1f)\\fnRoboto\\fs%.2f\\b%d\\fsp%.2f\\bord0\\shad0\\1c&H%s&\\1a&H%02X&\\q2}%s",
    an, x * u, cy * u, size * u * 1.2, weight, (spacing or 0) * u, color, alpha(a), esc(s)))
end
-- Una línea centrada en [cy]; an: 4 izquierda, 5 centro, 6 derecha. Devuelve dónde acaba.
local function text(x, cy, an, size, weight, s, color, a, spacing)
  color, a = color or WHITE, a or 1
  local w = measure(s, size, weight, spacing)
  if an == 5 then x = x - w / 2 elseif an == 6 then x = x - w end
  if not s:find("[◀▶▲▼]") or not (s:find("◀") or s:find("▶") or s:find("▲") or s:find("▼")) then
    plain(x, cy, 4, size, weight, s, color, a, spacing)
    return x + w
  end
  local run = ""
  local function flush()
    if run ~= "" then plain(x, cy, 4, size, weight, run, color, a, spacing); x = x + measure(run, size, weight, spacing); run = "" end
  end
  for _, c in ipairs(chars(s)) do
    local arrow = ARROWS[c]
    if arrow then
      flush()
      local p = {}
      for i = 1, 5, 2 do p[#p + 1] = px8(x + arrow[i] * size); p[#p + 1] = px8(cy + arrow[i + 1] * size + 0.04 * size) end
      shape(string.format("m %d %d l %d %d l %d %d", unpack(p)), color, a)
      x = x + 0.95 * size + (spacing or 0)
    else run = run .. c end
  end
  flush()
  return x
end

-- Imágenes encima del vídeo (el logo y las miniaturas): solo se tocan las que cambian. Van en píxeles BGRA.
local shownImages, wantedImages = {}, {}
local function image(id, path, w, h, x, y, tw, th)
  wantedImages[id] = { path = path, w = w, h = h, x = r(x * u), y = r(y * u), tw = r(tw * u), th = r(th * u) }
end
local function syncImages()
  for id, i in pairs(shownImages) do
    if not wantedImages[id] then mp.commandv("overlay-remove", tostring(id)); shownImages[id] = nil end
  end
  for id, i in pairs(wantedImages) do
    local s = shownImages[id]
    if not s or s.path ~= i.path or s.x ~= i.x or s.y ~= i.y or s.tw ~= i.tw or s.th ~= i.th then
      local args = { "overlay-add", tostring(id), tostring(i.x), tostring(i.y), i.path, "0", "bgra", tostring(i.w), tostring(i.h), tostring(i.w * 4) }
      -- mpv las escala a partir de la 0.39 (la que lleva Bambi).
      if not (mp.get_property("mpv-version") or ""):match("0%.3[0-8]") then args[#args + 1] = tostring(i.tw); args[#args + 1] = tostring(i.th) end
      local _, err = mp.command_native(args)
      shownImages[id] = err == nil and i or nil
    end
  end
  wantedImages = {}
end

-- Estado -----------------------------------------------------------------------------------------------------------
local ov = mp.create_osd_overlay("ass-events")
local st = {
  visible = false, hideAt = 0, alpha = 0, -- los controles y cuánto se ven (se encienden y apagan poco a poco)
  ui = nil, -- «tracks», «external», «chapters», «editor», «sync» o «tvs»
  col = 1, row = 1, keepRow = false, scroll = {}, grid = {},
  scrub = nil, -- buscando con ◀ ▶ o arrastrando: { t, resume, drag }
  thumbs = {}, asked = nil,
  pausedAt = nil, pauseAlpha = 0, arrived = false, info = nil,
  toast = nil, toastUntil = 0, feedback = nil, feedbackUntil = 0, seekFrom = 0, seekAt = 0, seekTo = nil, repeats = 0, lastArrow = 0,
  current = nil, currentAt = 0, counting = false, nextAt = nil, dismissed = false,
  creditsUntil = 0, creditsDone = false, atEnd = false, sleep = 1, sleepUntil = 0,
  loading = nil, last = 0, data = nil, reqn = 0, thumbn = 0, lastUi = 0, subMargin = 46, baseMargin = 46, extLang = tr("es", "en"), extAsked = nil,
}
local mouse = { x = -1, y = -1, inside = false, used = false }
local buttons = {}
local bar = { x1 = 48, x2 = 912, y = 453 }
local pendingClick, fastTimer = nil, nil
local function now() return mp.get_time() end
local function num(name) return mp.get_property_number(name) end

local function show(seconds)
  st.visible = true
  st.hideAt = math.max(st.hideAt, now() + (seconds or 4))
end
local function say(s) st.toast, st.toastUntil = s, now() + 3.5 end

-- Peticiones a Bambi (pantalla completa, Escape): Bambi escucha esta propiedad por la tubería de control.
local function request(what)
  mp.msg.info("bambi-request " .. what .. " raton=" .. math.floor(mouse.x) .. "," .. math.floor(mouse.y) .. " osd=" .. W .. "x" .. H)
  st.reqn = st.reqn + 1
  mp.set_property("user-data/bambi/request", what .. "#" .. st.reqn)
end
local function listening() return mp.get_property_native("user-data/bambi/fs") ~= nil end

local function inside(x1, y1, x2, y2)
  local x, y = mouse.x / u, mouse.y / u
  return mouse.inside and mouse.used and x >= x1 and x <= x2 and y >= y1 and y <= y2
end
local function button(x1, y1, x2, y2, fn, extra)
  local b = extra or {}
  b[1], b[2], b[3], b[4], b.fn = x1, y1, x2, y2, fn
  buttons[#buttons + 1] = b
end
local function hit()
  local x, y = mouse.x / u, mouse.y / u
  for i = #buttons, 1, -1 do
    local b = buttons[i]
    if x >= b[1] and x <= b[3] and y >= b[2] and y <= b[4] then return b end
  end
  return nil
end

-- Acciones ---------------------------------------------------------------------------------------------------------
local function togglePause() mp.command("cycle pause"); show() end
local function changeVolume(d)
  local v = math.max(0, math.min(100, (num("volume") or 100) + d))
  mp.set_property_number("volume", v)
  mp.set_property_bool("mute", false)
  say(tr("Volumen ", "Volume ") .. math.floor(v + 0.5) .. " %")
end
local function toggleMute()
  mp.command("cycle mute")
  say(mp.get_property_native("mute") and tr("Sin sonido", "Muted") or (tr("Volumen ", "Volume ") .. math.floor((num("volume") or 100) + 0.5) .. " %"))
end
-- Hacia delante se queda unos segundos antes del final: llegar al final exacto daba el vídeo por visto sin querer.
local function seekTarget(from, step)
  local dur = num("duration") or 0
  if dur <= 0 then return math.max(0, from + step) end
  local last = math.max(math.min(from, dur), dur - 5)
  return math.max(0, math.min(last, from + step))
end
local function jump(t) mp.commandv("seek", tostring(t), "absolute") end
local function skip()
  if st.current then
    local e = st.current.e
    if e < 0 then e = (num("duration") or 0) - 1 end
    jump(e)
    st.current = nil
  end
end
local function goNext()
  print("bambi-next-now")
  mp.command("quit")
end
local SLOT = 10 -- la barra se mueve de 10 en 10 segundos
local function scrubBy(step)
  local s = st.scrub
  if not s then
    s = { t = num("time-pos") or 0, resume = not mp.get_property_native("pause") }
    st.scrub = s
    mp.set_property_bool("pause", true)
  end
  local snapped = math.floor((s.t + step) / SLOT + 0.5) * SLOT
  s.t = seekTarget(s.t, snapped - s.t)
  show()
end
local function scrubEnd(go)
  local s = st.scrub
  if not s then return end
  st.scrub = nil
  if go then jump(s.t); if not s.drag or s.resume then mp.set_property_bool("pause", false) end
  elseif s.resume then mp.set_property_bool("pause", false) end
  show()
end
local function seekDirectly(step)
  local from = st.seekTo
  if not from then from = num("time-pos") or 0; st.seekFrom = from end
  st.seekTo = seekTarget(from, step)
  st.seekAt = now() + 0.3
  local moved = math.floor(st.seekTo - st.seekFrom + 0.5)
  st.feedback, st.feedbackUntil = moved < 0 and ("« " .. -moved .. " s") or (moved .. " s »"), now() + 0.9
  show()
end
local function arrow(dir)
  local t = now()
  st.repeats = (t - st.lastArrow < 0.14) and st.repeats + 1 or 0
  st.lastArrow = t
  local step = dir * (st.repeats > 20 and 60 or st.repeats > 5 and 30 or 10)
  if o.thumbs == "yes" then scrubBy(step) else seekDirectly(step) end
end

-- Pistas -----------------------------------------------------------------------------------------------------------
local LANG = {
  spa = "Español", es = "Español", esp = "Español", eng = "Inglés", en = "Inglés", fre = "Francés", fra = "Francés",
  fr = "Francés", ger = "Alemán", deu = "Alemán", de = "Alemán", ita = "Italiano", it = "Italiano", por = "Portugués",
  pt = "Portugués", jpn = "Japonés", ja = "Japonés", rus = "Ruso", ru = "Ruso", kor = "Coreano", ko = "Coreano",
  chi = "Chino", zho = "Chino", zh = "Chino", cat = "Catalán", ca = "Catalán", pol = "Polaco", pl = "Polaco",
  dut = "Neerlandés", nld = "Neerlandés", nl = "Neerlandés", tur = "Turco", tr = "Turco", ara = "Árabe", ar = "Árabe",
  hin = "Hindi", hi = "Hindi", swe = "Sueco", sv = "Sueco",
  cze = "Checo", ces = "Checo", cs = "Checo", dan = "Danés", da = "Danés", fin = "Finés", fi = "Finés",
  nor = "Noruego", nob = "Noruego", no = "Noruego", gre = "Griego", ell = "Griego", el = "Griego",
  heb = "Hebreo", he = "Hebreo", hun = "Húngaro", hu = "Húngaro", rum = "Rumano", ron = "Rumano", ro = "Rumano",
  ukr = "Ucraniano", uk = "Ucraniano", tha = "Tailandés", th = "Tailandés", vie = "Vietnamita", vi = "Vietnamita",
  ind = "Indonesio", id = "Indonesio", may = "Malayo", msa = "Malayo", ms = "Malayo", bul = "Búlgaro", bg = "Búlgaro",
  hrv = "Croata", hr = "Croata", slv = "Esloveno", sl = "Esloveno", srp = "Serbio", sr = "Serbio",
  ["es-es"] = "Español (España)", ["es-419"] = "Español (Latino)", ["es-la"] = "Español (Latino)",
  ["es-mx"] = "Español (Latino)", ["pt-br"] = "Portugués (Brasil)", ["pt-pt"] = "Portugués", ["en-us"] = "Inglés",
  ["en-gb"] = "Inglés", spl = "Español (Latino)",
}
local LANG_EN = { spa = "Spanish", es = "Spanish", esp = "Spanish", eng = "English", en = "English", fr = "French", de = "German", it = "Italian", pt = "Portuguese", ca = "Catalan" }
local function language(code)
  code = (code or ""):lower()
  if code == "" or code == "und" then return nil end
  return (EN and LANG_EN[code]) or LANG[code]
end
local function isSpanish(lang)
  lang = (lang or ""):lower()
  return lang == "spa" or lang == "es" or lang == "esp" or lang == "spl" or lang:sub(1, 3) == "es-"
end
local AUDIO = { truehd = "Dolby TrueHD", eac3 = "Dolby Digital+", ac3 = "Dolby Digital", dts = "DTS", aac = "AAC", opus = "Opus", flac = "FLAC", mp3 = "MP3" }
local SUBS = { hdmv_pgs_subtitle = tr("PGS (imagen)", "PGS (image)"), subrip = "SRT", ass = "ASS/SSA", ssa = "ASS/SSA", webvtt = "WebVTT", dvd_subtitle = tr("VobSub (imagen)", "VobSub (image)") }
local function audioTech(t)
  local profile = t["codec-profile"] or ""
  local codec = AUDIO[t.codec or ""]
  if t.codec == "eac3" and profile:find("Atmos") then codec = "Dolby Digital+ Atmos"
  elseif t.codec == "truehd" and profile:find("Atmos") then codec = "Dolby TrueHD Atmos"
  elseif t.codec == "dts" and profile:find("HD") then codec = "DTS-HD" end
  local n = t["demux-channel-count"] or t["audio-channels"]
  local ch = n == 1 and "mono" or n == 2 and tr("estéreo", "stereo") or n == 6 and "5.1" or n == 8 and "7.1" or n and (n .. tr(" canales", " channels"))
  return codec and ch and (codec .. " " .. ch) or codec or ch
end
local function trackTitle(t, fallback)
  local title = (t.title or ""):gsub("%c", "")
  local name = language(t.lang)
  local detail = {}
  if title ~= "" and title ~= name then
    if name then detail[1] = title else name = title end
  end
  return name or fallback, detail
end
local function tracks(kind)
  local list = {}
  for _, t in ipairs(mp.get_property_native("track-list") or {}) do
    if t.type == kind and not (kind == "video") then list[#list + 1] = t end
  end
  return list
end

-- Estilo de los subtítulos -----------------------------------------------------------------------------------------
local FONTS = {
  { tr("Normal", "Normal"), "Segoe UI Semibold" }, { tr("Con serifa", "Serif"), "Georgia" }, { tr("Monoespaciada", "Monospace"), "Consolas" },
  { tr("Estrecha", "Condensed"), "Bahnschrift SemiCondensed" }, { tr("Negrita", "Bold"), "Segoe UI Black" },
}
local COLORS = {
  { tr("Blanco", "White"), "#FFFFFF" }, { tr("Amarillo", "Yellow"), "#FFF200" }, { tr("Verde", "Green"), "#46D369" },
  { tr("Cian", "Cyan"), "#75DFFF" }, { tr("Rojo", "Red"), "#FF5A5F" },
}
local BACKS = { { tr("Ninguno", "None"), nil }, { tr("Negro translúcido", "Translucent black"), "#A6000000" }, { tr("Negro", "Black"), "#FF000000" } }
local EDGES = { tr("Contorno", "Outline"), tr("Sombra", "Shadow"), tr("Ninguno", "None") }
local DEFAULT_STYLE = { size = 100, pos = 6, font = 1, color = 1, back = 1, edge = 1, original = true }
local function copyStyle(t) local c = {} for k, v in pairs(t) do c[k] = v end return c end
local function parseStyle(s)
  local v = {}
  for n in (s or ""):gmatch("[^:]+") do v[#v + 1] = tonumber(n) end
  if #v < 7 then return nil end
  local function idx(i, n) return math.max(1, math.min(n, (v[i] or 0) + 1)) end
  return { size = v[1], pos = v[2], font = idx(3, 5), color = idx(4, 5), back = idx(5, 3), edge = idx(6, 3), original = v[7] == 1 }
end
local style = parseStyle(o.substyle) or copyStyle(DEFAULT_STYLE)
local function encodeStyle()
  return table.concat({ style.size, style.pos, style.font - 1, style.color - 1, style.back - 1, style.edge - 1, style.original and 1 or 0 }, ":")
end
local function applyStyle()
  mp.set_property_number("sub-scale", style.size / 100)
  st.baseMargin = math.floor(720 * style.pos / 100 + 0.5)
  st.subMargin = nil
  mp.set_property("sub-font", FONTS[style.font][2])
  mp.set_property("sub-color", COLORS[style.color][2])
  local back = BACKS[style.back][2]
  if back then
    mp.set_property("sub-border-style", "background-box")
    mp.set_property("sub-back-color", back)
  else
    mp.set_property("sub-border-style", "outline-and-shadow")
  end
  local outline, shadow = 2.2, 1.2
  if style.edge == 2 then outline, shadow = 0, 2.5 elseif style.edge == 3 then outline, shadow = 0, 0 end
  if back then outline = 4 end
  mp.set_property_number("sub-outline-size", outline)
  mp.set_property_number("sub-shadow-offset", shadow)
  mp.set_property("sub-ass-override", style.original and "scale" or "force")
end
-- Cada cambio se guarda en Bambi para los próximos vídeos.
local function styleChanged()
  applyStyle()
  if listening() then request("st:" .. encodeStyle()) end
end
local function cycleIndex(i, n, d) return ((i - 1 + d) % n) + 1 end
local function clamp(v, min, max) return math.max(min, math.min(max, v)) end

local editor = { paused = false, sid = nil, sample = nil }
local function openEditor(direct)
  if st.ui == "editor" then return end
  editor.direct = direct == true
  st.ui, st.col, st.row = "editor", 1, 1
  editor.paused = mp.get_property_native("pause")
  mp.set_property_bool("pause", true)
  editor.sid = mp.get_property("sid") or "no"
  -- Una frase de muestra con el estilo elegido, sobre la imagen en pausa.
  local path = (os.getenv("TEMP") or os.getenv("TMPDIR") or "/tmp") .. "/bambi-muestra-subs.srt"
  local f = io.open(path, "w")
  if f then
    f:write("1\n00:00:00,000 --> 99:59:59,000\n" .. tr("Subtítulo de ejemplo", "Sample subtitle") .. "\n")
    f:close()
    mp.commandv("sub-add", path, "select", tr("Muestra", "Sample"))
    editor.sample = num("sid")
  end
end
local function closeEditor()
  if st.ui ~= "editor" then return end
  st.ui, st.col, st.row = "tracks", 2, 1
  if editor.direct then st.ui = nil end
  if editor.sample then mp.commandv("sub-remove", tostring(editor.sample)); editor.sample = nil end
  mp.set_property("sid", editor.sid or "no")
  mp.set_property_bool("pause", editor.paused == true)
end
local function setBars(yes)
  o.bars = yes and "yes" or "no"
  mp.set_property("sub-use-margins", o.bars)
  mp.set_property("sub-ass-force-margins", o.bars)
  if listening() then request("sa:" .. (yes and 1 or 0)) end
end
local EDITOR = {
  { title = tr("Tamaño", "Size"), value = function() return style.size .. "%" end, shift = function(d) style.size = clamp(style.size + d * 5, 50, 200); styleChanged() end },
  { title = tr("Margen inferior", "Bottom margin"), value = function() return style.pos .. "%" end, shift = function(d) style.pos = clamp(style.pos + d, 0, 40); styleChanged() end },
  { title = tr("Zona de subtítulos", "Subtitle area"), value = function() return o.bars == "yes" and tr("Toda la pantalla", "Whole screen") or tr("Dentro de la imagen", "Inside the picture") end, shift = function() setBars(o.bars ~= "yes") end },
  { title = tr("Fuente", "Font"), value = function() return FONTS[style.font][1] end, shift = function(d) style.font = cycleIndex(style.font, #FONTS, d); styleChanged() end },
  { title = tr("Color del texto", "Text color"), value = function() return COLORS[style.color][1] end, shift = function(d) style.color = cycleIndex(style.color, #COLORS, d); styleChanged() end },
  { title = tr("Color del fondo", "Background color"), value = function() return BACKS[style.back][1] end, shift = function(d) style.back = cycleIndex(style.back, #BACKS, d); styleChanged() end },
  { title = tr("Tipo de borde", "Edge type"), value = function() return EDGES[style.edge] end, shift = function(d) style.edge = cycleIndex(style.edge, #EDGES, d); styleChanged() end },
  { title = tr("Estilo incrustado", "Embedded style"), value = function() return style.original and tr("Original", "Original") or tr("Personalizado", "Custom") end, shift = function() style.original = not style.original; styleChanged() end },
  { title = tr("Restablecer", "Reset"), value = function() return "" end, shift = function() style = copyStyle(DEFAULT_STYLE); styleChanged() end },
}

-- Velocidad, temporizador, formato, retardo y capítulos ------------------------------------------------------------
local EQ = {}
--@EQ@
local function applyEq()
  mp.commandv("af", "remove", "@bambieq")
  local f = EQ[o.eq]
  if f and f ~= "" then mp.commandv("af", "add", "@bambieq:lavfi=[" .. f .. "]") end
end
local SPEEDS = { 1, 1.25, 1.5, 1.75, 2, 0.75 }
local FORMATS = { tr("Original (con bandas negras)", "Original (with black bars)"), tr("Ampliar · sin bandas, recorta los lados", "Zoom · no bars, crops the sides"), tr("Estirar · sin bandas, deforma la imagen", "Stretch · no bars, distorts the picture") }
local format = 1
local function applyFormat()
  mp.set_property_number("panscan", format == 2 and 1 or 0)
  mp.set_property_bool("keepaspect", format ~= 3)
end
local function chapters() return mp.get_property_native("chapter-list") or {} end
local function chapterAt(list, t)
  local at = 0
  for i, c in ipairs(list) do if (c.time or 0) <= t + 0.01 then at = i end end
  return at
end
-- Su nombre, o «Capítulo 3» si no tiene (o el archivo solo repite la hora).
local function chapterName(list, i)
  local c = list[i]
  if not c then return "" end
  local title = c.title or ""
  if title:match("^[%d:%.,%s]*$") or title:match("^Chapter %d+$") then return tr("Capítulo ", "Chapter ") .. i end
  return title
end
local SLEEP = { 0, 15, 30, 45, 60, 90, -1 }
local sleepTimer = nil
local function setSleep(i)
  st.sleep = i
  local v = SLEEP[i]
  if sleepTimer then sleepTimer:kill(); sleepTimer = nil end
  st.atEnd = (v == -1)
  if v > 0 then
    st.sleepUntil = now() + v * 60
    sleepTimer = mp.add_timeout(v * 60, function()
      mp.set_property_bool("pause", true)
      print("bambi-sleep-now")
      mp.command("quit")
    end)
  end
end
local function sleepText()
  local v = SLEEP[st.sleep]
  if v == 0 then return tr("Desactivado", "Off") elseif v == -1 then return tr("Al terminar el episodio", "At the end of the episode") end
  return tr("Pausa en ", "Pauses in ") .. math.max(1, math.ceil((st.sleepUntil - now()) / 60)) .. " min"
end
local function audioDelay() return math.floor((num("audio-delay") or 0) * 1000 + 0.5) end
local function closeTvs() if st.ui == "tvs" then st.ui = nil; request("tvs0") end end

local function openTracks()
  st.ui, st.scroll, st.keepRow = "tracks", {}, false
  st.visible, st.hideAt = false, 0
  st.col, st.row = 1, 1
  for i, t in ipairs(tracks("audio")) do if t.selected then st.row = i end end
end
local function searchSubs(lang)
  st.extLang, st.extAsked = lang, lang
  if listening() then request("subs:" .. lang) end
end
local function openExternal()
  st.ui, st.col, st.row, st.scroll = "external", 1, 1, {}
  if st.extAsked ~= st.extLang then searchSubs(st.extLang) end
end

-- Las tres columnas de «Audio y subtítulos».
local function trackColumns()
  local audio, subs, play = {}, {}, {}
  for i, t in ipairs(tracks("audio")) do
    local title, detail = trackTitle(t, tr("Pista ", "Track ") .. i)
    detail[#detail + 1] = audioTech(t)
    audio[#audio + 1] = { title = title, detail = table.concat(detail, " · "), selected = t.selected, fn = function() mp.set_property_number("aid", t.id) end }
  end
  local list, any, spanish = tracks("sub"), false, false
  for _, t in ipairs(list) do
    if t.selected then any = true end
    if not t.external and (EN and (t.lang or ""):sub(1, 2):lower() == "en" or not EN and isSpanish(t.lang)) then spanish = true end
  end
  if listening() then
    subs[#subs + 1] = { title = tr("Subtítulos externos ›", "External subtitles ›"), fn = openExternal,
      detail = spanish and tr("Buscar en OpenSubtitles y Podnapisi", "Search OpenSubtitles and Podnapisi") or tr("Este archivo no trae subtítulos en español: búscalos aquí", "This file has no English subtitles: search for them here") }
  end
  if any then
    local d = num("sub-delay") or 0
    subs[#subs + 1] = { title = tr("Sincronizar subtítulos ›", "Sync subtitles ›"), detail = st.delayText(d), fn = function() st.ui = "sync" end }
  end
  subs[#subs + 1] = { title = tr("Desactivados", "Off"), detail = "", selected = not any, fn = function() mp.set_property("sid", "no") end }
  for i, t in ipairs(list) do
    local title, detail = trackTitle(t, tr("Subtítulo ", "Subtitle ") .. i)
    if t.forced then title = title .. tr(" (forzados)", " (forced)") end
    if t.external then title = title .. tr(" · externo", " · external") end
    detail[#detail + 1] = SUBS[t.codec or ""]
    subs[#subs + 1] = { title = title, detail = table.concat(detail, " · "), selected = t.selected, fn = function() mp.set_property_number("sid", t.id) end }
  end
  subs[#subs + 1] = { title = tr("Apariencia ›", "Appearance ›"), detail = style.size .. "% · " .. style.pos .. "%", fn = function() openEditor() end }

  if o.nearby == "yes" and listening() then
    play[#play + 1] = { title = tr("Pasar a otra tele ›", "Move to another TV ›"), detail = tr("Sigue en el mismo segundo", "Picks up at the same second"), fn = function()
      st.ui, st.col, st.row = "tvs", 1, 1
      mp.set_property_bool("pause", true)
      request("tvs1")
    end }
  end
  local chs = chapters()
  if #chs > 1 then
    play[#play + 1] = { title = tr("Capítulos ›", "Chapters ›"), detail = chapterName(chs, chapterAt(chs, num("time-pos") or 0)), fn = function()
      st.ui, st.col, st.scroll = "chapters", 1, {}
      st.row = math.max(1, chapterAt(chs, num("time-pos") or 0))
    end }
  end
  local speed = num("speed") or 1
  play[#play + 1] = { title = tr("Velocidad", "Speed"), detail = number(speed, 2) .. "x", selected = math.abs(speed - 1) > 0.01, fn = function()
    local at = 1
    for i, v in ipairs(SPEEDS) do if math.abs(v - speed) < 0.01 then at = i end end
    mp.set_property_number("speed", SPEEDS[cycleIndex(at, #SPEEDS, 1)])
  end }
  play[#play + 1] = { title = tr("Temporizador", "Sleep timer"), detail = sleepText(), selected = SLEEP[st.sleep] ~= 0, fn = function() setSleep(cycleIndex(st.sleep, #SLEEP, 1)) end }
  play[#play + 1] = { title = tr("Formato de imagen", "Picture format"), detail = FORMATS[format], selected = format ~= 1, fn = function() format = cycleIndex(format, #FORMATS, 1); applyFormat() end }
  local ms = audioDelay()
  play[#play + 1] = { title = tr("Retardo del audio", "Audio delay"), detail = (ms > 0 and "+" or "") .. ms .. " ms · " .. tr("◀ ▶ ajustar · Intro a cero", "◀ ▶ adjust · Enter to reset"), selected = ms ~= 0,
    fn = function() mp.set_property_number("audio-delay", 0) end,
    shift = function(d) mp.set_property_number("audio-delay", clamp(audioDelay() + d * 25, -1000, 1000) / 1000) end }
  return audio, subs, play
end

-- «+0,3 s (más tarde)»
function st.delayText(d)
  if math.abs(d) < 0.005 then return EN and "0.0 s" or "0,0 s" end
  return (d > 0 and "+" or "−") .. number(math.abs(d), 2) .. " s " .. (d > 0 and tr("(más tarde)", "(later)") or tr("(antes)", "(earlier)"))
end

-- Dibujo de los paneles --------------------------------------------------------------------------------------------
local function rowLines(row, w) return row.detail and row.detail ~= "" and wrap(row.detail, w - 48, 2, 12, 400, 0.4) or {} end
local function drawRow(c, i, row, x, y, w, lines, h)
  local focused = st.col == c and st.row == i
  local ink = focused and BLACK or WHITE
  if focused then rrect(x, y, w, h, SKIN.image, WHITE, 1) end
  if row.selected then
    put(string.format("{\\an5\\pos(%.1f,%.1f)\\fnSegoe UI Symbol\\fs%.2f\\b700\\bord0\\shad0\\1c&H%s&\\1a&H%02X&}✓", (x + 20) * u, (y + h / 2) * u, 21 * u, focused and BLACK or ACCENT, alpha(1)))
  end
  local ty = y + (h - 24 - #lines * 16) / 2
  text(x + 36, ty + 12, 4, 16, row.selected and 700 or 400, ellipsis(row.title, w - 48, 16, row.selected and 700 or 400, 0.15), ink, 1, 0.15)
  for k, line in ipairs(lines) do text(x + 36, ty + 24 + k * 16 - 8, 4, 12, 400, line, ink, focused and 0.65 or 0.55, 0.4) end
  button(x, y, x + w, y + h, function() if row.shift and inside(x + w / 2, y, x + w, y + h) then row.shift(1) elseif row.shift then row.shift(-1) else row.fn() end end, { c = c, i = i })
end
-- Una columna de opciones entre [y] y [bottom]; la elegida siempre queda a la vista.
local function drawColumn(c, x, y, w, bottom, rows, gap)
  st.grid[c] = rows
  local heights, lines = {}, {}
  for i, row in ipairs(rows) do lines[i] = rowLines(row, w); heights[i] = 40 + #lines[i] * 16 end
  local first = st.scroll[c] or 1
  local function fits(from, to)
    local sum = 0
    for i = from, to do sum = sum + heights[i] + gap end
    return y + sum - gap <= bottom
  end
  if st.col == c and not st.free then
    if st.row < first then first = st.row end
    while first < st.row and not fits(first, st.row) do first = first + 1 end
  end
  first = clamp(first, 1, math.max(1, #rows))
  while first > 1 and fits(first - 1, #rows) do first = first - 1 end
  st.scroll[c] = first
  -- La zona de la rueda, debajo de las filas: encima se tragaba los clics.
  button(x, y, x + w, bottom, nil, { wheel = c })
  for i = first, #rows do
    if y > bottom - 12 then break end
    if y + heights[i] > bottom + 0.5 then clip = string.format("\\clip(0,0,%d,%d)", W, r(bottom * u)) end
    drawRow(c, i, rows[i], x, y, w, lines[i], heights[i])
    clip = nil
    y = y + heights[i] + gap
  end
end
local function bottomHint(s) text(Wd / 2, Hd - 32, 5, 12, 400, s, WHITE, 0.5, 0.4) end
local BACK_TO_MOVIE = tr("Esc para volver a la película", "Esc to return to the movie")
local BACK_TO_TRACKS = tr("Esc para volver a Audio y subtítulos", "Esc to return to Audio & subtitles")

local function drawTracks()
  local audio, subs, play = trackColumns()
  st.grid = {}
  local top = (Hd - 32 - 420) / 2
  local x0 = (Wd - 784) / 2 + 20
  local x = x0
  for c, col in ipairs({ { "Audio", audio, 236 }, { tr("Subtítulos", "Subtitles"), subs, 236 }, { tr("Reproducción", "Playback"), play, 214 } }) do
    if c > 1 then rect(x - 15, top + 26, 1, 368, WHITE, 0.1) end
    text(x + 14, top + 36, 4, 22, 700, col[1], WHITE, 1)
    if #col[2] == 0 then
      st.grid[c] = {}
      text(x, top + 72, 4, 16, 400, tr("Sin pistas de audio", "No audio tracks"), WHITE, 0.6, 0.5)
    else drawColumn(c, x, top + 60, col[3], top + 398, col[2], 2) end
    x = x + col[3] + 29
  end
  bottomHint(BACK_TO_MOVIE)
end

local function drawChapters()
  local list = chapters()
  local rows, here = {}, chapterAt(list, num("time-pos") or 0)
  for i, c in ipairs(list) do
    rows[i] = { title = chapterName(list, i), detail = clock((c.time or 0) + 0.05), selected = i == here, fn = function() jump(c.time or 0); st.ui = nil; show() end }
  end
  st.grid = {}
  local top, x = (Hd - 32 - 420) / 2, (Wd - 520) / 2
  text(x + 14, top + 14, 4, 22, 700, tr("Capítulos", "Chapters"), WHITE, 1)
  drawColumn(1, x, top + 38, 520, top + 420, rows, 2)
  bottomHint(BACK_TO_TRACKS)
end

local LANGS = { { "es", tr("Español", "Spanish") }, { "en", tr("Inglés", "English") }, { "ca", tr("Catalán", "Catalan") }, { "fr", tr("Francés", "French") }, { "it", tr("Italiano", "Italian") }, { "pt", tr("Portugués", "Portuguese") }, { "de", tr("Alemán", "German") } }
local function drawExternal()
  st.grid = {}
  local w = Wd - 192 - 64
  local w1, w2 = w * 0.3, w * 0.7
  text(96 + 14, 62, 4, 22, 700, tr("Idioma", "Language"), WHITE, 1)
  local langs, name = {}, ""
  for i, l in ipairs(LANGS) do
    if l[1] == st.extLang then name = EN and l[2] or (l[2]:sub(1, 1):lower() .. l[2]:sub(2)) end
    langs[i] = { title = l[2], selected = l[1] == st.extLang, fn = function() searchSubs(l[1]) end }
  end
  drawColumn(1, 96, 86, w1, Hd - 48, langs, 2)
  local x = 96 + w1 + 64
  text(x, 64, 4, 24, 700, tr("Subtítulos externos", "External subtitles"), WHITE, 1)
  text(x, 88, 4, 12, 400, "OpenSubtitles · Podnapisi", WHITE, 0.5, 0.4)
  local state = mp.get_property_native("user-data/bambi/subs-state") or ""
  local found = mp.get_property_native("user-data/bambi/subs") or {}
  local status = nil
  if state == "searching" then status = tr("Buscando subtítulos en ", "Searching ") .. name .. tr("…", " subtitles…")
  elseif state == "downloading" then status = tr("Descargando y cargando en el vídeo…", "Downloading and loading into the video…")
  elseif state == "error" then status = tr("No se pudieron buscar subtítulos externos", "Couldn't search for external subtitles")
  elseif #found == 0 then status = tr("No se han encontrado subtítulos en ", "No ") .. name .. (EN and " subtitles found" or "") end
  st.grid[2] = {}
  if status then text(x, 124, 4, 16, 400, status, WHITE, 0.7, 0.5)
  else
    local rows = {}
    for i, f in ipairs(found) do rows[i] = { title = f.title or f.label or "?", detail = f.detail or "", fn = function() request("sub" .. i) end } end
    drawColumn(2, x, 112, w2, Hd - 48, rows, 4)
  end
  bottomHint(BACK_TO_TRACKS)
end

local function drawEditor()
  gradientAcross(0, 400, { { 0, 0.92 }, { 0.85, 0.75 }, { 1, 0 } })
  text(54, 54, 4, 22, 700, tr("Editar subtítulos", "Edit subtitles"), WHITE, 1)
  local y = 72
  for _, line in ipairs(wrap(tr("◀ ▶ cambia el valor. El vídeo queda en pausa mientras editas.", "◀ ▶ changes the value. The video stays paused while you edit."), 314, 2, 12, 400, 0.4)) do
    text(54, y + 8, 4, 12, 400, line, WHITE, 0.55, 0.4)
    y = y + 16
  end
  y = y + 12
  st.grid = { EDITOR }
  for i, row in ipairs(EDITOR) do
    local focused = st.row == i
    local ink = focused and BLACK or WHITE
    local x, w, h = 40, 328, 36
    if focused then rrect(x, y, w, h, SKIN.image, WHITE, 1) end
    local cy = y + h / 2
    text(x + 14, cy, 4, 16, 400, row.title, ink, 1, 0.5)
    local value = row.value()
    local vw = measure(value, 16, 700, 0.5)
    text(x + w - 14, cy, 6, 16, 500, "›", ink, 0.65, 0.15)
    text(x + w - 14 - 13, cy, 6, 16, 700, value, ink, 1, 0.5)
    local left = x + w - 14 - 13 - vw - 8
    text(left, cy, 6, 16, 500, "‹", ink, 0.65, 0.15)
    button(x, y, x + w, y + h, function() if inside(left - 12, y, left + 12, y + h) then row.shift(-1) else row.shift(1) end end, { c = 1, i = i })
    y = y + h
  end
  -- A la izquierda, y no en el centro como en los otros: ahí va el subtítulo de ejemplo.
  text(54, Hd - 32, 4, 12, 400, BACK_TO_TRACKS, WHITE, 0.5, 0.4)
end

local function drawSync()
  gradientDown(0, 60, 0.92, 0.7)
  gradientDown(60, 72, 0.7, 0)
  local x = text(48, 42, 4, 22, 700, tr("Sincronizar subtítulos", "Sync subtitles"), WHITE, 1)
  text(x + 24, 42, 4, 22, 700, st.delayText(num("sub-delay") or 0), ACCENT, 1)
  text(48, 74, 4, 12, 400, tr("◀ ▶  ±50 ms     ▼ ▲  ±1 s     Intro  a cero     Esc  cerrar", "◀ ▶  ±50 ms     ▼ ▲  ±1 s     Enter  reset     Esc  close"), WHITE, 0.55, 0.4)
end
local function shiftSubs(d) mp.set_property_number("sub-delay", math.floor(((num("sub-delay") or 0) + d) * 100 + 0.5) / 100) end

-- El círculo de carga de la tele (el indeterminado de Material): gira mientras el arco crece y se encoge.
local function spinner(cx, cy, size, th, color, a)
  local t = now() * 1000
  local function ease(x) return x < 0 and 0 or x > 1 and 1 or x * x * (3 - 2 * x) end
  local cycle = t % 1332
  local sweepEnd, sweepStart = 290 * ease(cycle / 666), 290 * ease((cycle - 666) / 666)
  local from = -90 + (math.floor(t / 1332) % 5) * 216 + 286 * cycle / 1332 + sweepStart
  local sweep = math.max(3, sweepEnd - sweepStart)
  local ro, ri, n = size / 2, size / 2 - th, math.max(4, math.ceil(sweep / 6))
  local p = {}
  for i = 0, n do local g = math.rad(from + sweep * i / n); p[#p + 1] = (i == 0 and "m " or "l ") .. px8(cx + ro * math.cos(g)) .. " " .. px8(cy + ro * math.sin(g)) end
  for i = n, 0, -1 do local g = math.rad(from + sweep * i / n); p[#p + 1] = "l " .. px8(cx + ri * math.cos(g)) .. " " .. px8(cy + ri * math.sin(g)) end
  shape(table.concat(p, " "), color, a)
end

-- «Pasar a otra tele», en su panel de la derecha.
local function drawTvs()
  gradientAcross(0, Wd, { { 0, 0.45 }, { 1, 0.86 } })
  button(0, 0, Wd, Hd, closeTvs)
  local w = 440
  local x = Wd - w
  rrect(x, 0, w, Hd, 0, SKIN.color, 1, 1, WHITE, SKIN.outline)
  button(x, 0, Wd, Hd, function() end)
  text(x + 28, 54, 4, 22, 700, tr("Pasar a otra tele", "Move to another TV"), WHITE, 1)
  local y = 74
  for _, line in ipairs(wrap(tr("Se queda en pausa en la otra, en el mismo segundo y con la misma fuente. Al llegar, pulsa OK.", "It waits paused on the other one, at the same second and with the same source. Press OK when you get there."), w - 56, 3, 13, 400, 0)) do
    text(x + 28, y + 9, 4, 13, 400, line, WHITE, 0.6)
    y = y + 18
  end
  y = y + 18
  local list = mp.get_property_native("user-data/bambi/tvs") or {}
  if #list == 0 then
    spinner(x + 28 + 18 + 10, y + 24, 20, 2.5, WHITE, 0.8)
    local lines = wrap(st.tvsSince and now() - st.tvsSince > 6 and tr("No sale ninguna. Abre Bambi en la otra tele y aparecerá aquí.", "None found. Open Bambi on the other TV and it will show up here.") or tr("Buscando teles con Bambi abierta…", "Looking for TVs with Bambi open…"), w - 56 - 72, 2, 14, 400, 0.5)
    for i, line in ipairs(lines) do text(x + 28 + 54, y + 24 + (i - (#lines + 1) / 2) * 19, 4, 14, 400, line, WHITE, 0.78, 0.5) end
    y = y + 54
  end
  st.tvsSince = st.tvsSince or now()
  local rows = {}
  local function send(index, name)
    request(string.format("tv:%d:%.1f:%.1f", index, num("time-pos") or 0, num("duration") or 0))
    if index > 0 then say(tr("Pasando a ", "Moving to ") .. name .. "…") end
  end
  for i, tv in ipairs(list) do rows[i] = { icon = "tv", title = tv.name or "?", detail = tv.state or "", ready = tv.ready == true, fn = function() if tv.ready == true then send(i, tv.name or "") end end } end
  rows[#rows + 1] = { icon = "pause", title = tr("Dejarla esperando", "Leave it waiting"), detail = tr("Al abrir Bambi en otra tele te preguntará si sigues allí", "When you open Bambi on another TV it will ask if you want to continue there"), ready = true, gap = 10, fn = function() send(0) end }
  st.grid = { rows }
  for i, row in ipairs(rows) do
    y = y + (row.gap or 0)
    local lines = wrap(row.detail, w - 56 - 74, 2, 13, 400, 0.4)
    local focused, h = st.row == i, 47 + 17 * math.max(1, #lines)
    local ink, dim = focused and BLACK or WHITE, row.ready and 1 or 0.55
    rrect(x + 28, y, w - 56, h, SKIN.small, WHITE, focused and 1 or 0.05)
    icon(row.icon, x + 28 + 18 + 11, y + h / 2, 22, ink, dim)
    text(x + 28 + 56, y + 13 + 10.5, 4, 16, 700, ellipsis(row.title, w - 56 - 74, 16, 700, 0.5), ink, dim, 0.4)
    for k, line in ipairs(lines) do text(x + 28 + 56, y + 34 + 17 * k - 8.5, 4, 13, 400, line, ink, dim * 0.66, 0.4) end
    button(x + 28, y, Wd - 28, y + h, row.fn, { c = 1, i = i })
    y = y + h + 6
  end
end

-- Lo que hay encima del vídeo --------------------------------------------------------------------------------------
local BADGE = { neutral = "C8BBB8", hdr = "FFB566", dv = "FF9AC4", codec = "D0D865", hw = "8AD965", cpu = "3DB8F5" }
local function badges()
  local list = {}
  local w, h = num("video-params/w") or 0, num("video-params/h") or 0
  local label = (w >= 3800 or h >= 2000) and "4K" or (w >= 2500 or h >= 1440) and "1440p" or (w >= 1900 or h >= 1080) and "1080p" or (w >= 1200 or h >= 720) and "720p" or h > 0 and (h .. "p") or nil
  if label then list[1] = { label, "movie", BADGE.neutral } end
  local gamma = mp.get_property("video-params/gamma") or ""
  if o.badges:find("Dolby Vision", 1, true) or mp.get_property("video-params/colormatrix") == "dolbyvision" then list[#list + 1] = { "DV", "star", BADGE.dv }
  elseif gamma == "pq" then list[#list + 1] = { o.badges:find("HDR10+", 1, true) and "HDR10+" or "HDR10", "hdr", BADGE.hdr }
  elseif gamma == "hlg" then list[#list + 1] = { "HLG", "hdr", BADGE.hdr } end
  local codec = ({ h264 = "H.264", hevc = "HEVC", vp9 = "VP9", av1 = "AV1" })[mp.get_property("video-format") or ""]
  if codec then list[#list + 1] = { codec, "mem", BADGE.codec } end
  local hw = mp.get_property("hwdec-current")
  if label then list[#list + 1] = (hw and hw ~= "" and hw ~= "no") and { "HW", "mem", BADGE.hw } or { "CPU", "mem", BADGE.cpu } end
  return list
end

local function loadInfo()
  if st.info or o.info == "" then return st.info end
  local f = io.open(o.info, "r")
  if not f then return nil end
  st.info = utils.parse_json(f:read("*a"))
  f:close()
  return st.info
end

-- En pausa: qué se está viendo y de qué va, justo encima de la barra ([bottom]). Se dibuja de abajo arriba.
local function drawPauseInfo(bottom)
  local info = st.info
  local y = bottom - 20
  local lines = wrap(info.overview or "", 560, 3, 13.5, 400, 0)
  for i = #lines, 1, -1 do
    text(48, y - 9, 4, 13.5, 400, lines[i], WHITE, 0.86)
    y = y - 18
  end
  if #lines > 0 then y = y - (info.episode and 4 or 10) end
  if info.episode then
    text(48, y - 10, 4, 15, 700, ellipsis(info.episode, 620, 15, 700, 0), WHITE, 1)
    y = y - 20 - 10
  end
  if info.logo then
    local k = math.min(300 / info.w, 76 / info.h)
    local w, h = info.w * k, info.h * k
    if fade > 0.5 then image(1, info.logo, r(info.w), r(info.h), 48, y - h, w, h) end
    y = y - h
  else
    put(string.format("{\\an1\\pos(%.1f,%.1f)\\fnBebas Neue\\fs%.2f\\b400\\bord0\\shad0\\1c&HFFFFFF&\\1a&H%02X&\\q2}%s", 48 * u, (y + 5) * u, 42 * 1.3 * u, alpha(1), esc(ellipsis(info.upper or info.title or "", 560, 42, 400, -4))))
    y = y - 42
  end
  text(48, y - 8 - 10, 4, 14, 400, tr("Estás viendo", "You're watching"), WHITE, 0.66)
end

-- Miniaturas: la del momento en el centro y dos a cada lado. Bambi las va dejando en archivos.
local function thumbs(what)
  st.thumbn = st.thumbn + 1
  mp.set_property("user-data/bambi/thumb", what .. "#" .. st.thumbn)
end
local function hdrKind()
  local gamma = mp.get_property("video-params/gamma")
  return gamma == "pq" and 1 or gamma == "hlg" and 2 or 0
end
local function askThumbs(center)
  if o.thumbs ~= "yes" or not listening() or st.asked == center then return end
  st.asked = center
  thumbs(string.format("th:%d:%.1f:%d", center * SLOT, num("duration") or 0, hdrKind()))
end
-- Por dónde va y si va sobrada: entonces Bambi va preparando las que faltan, sin estorbar a la película.
local function tellThumbs()
  if o.thumbs ~= "yes" or st.asked or not listening() or not num("time-pos") then return end
  if now() - (st.told or 0) < 2 then return end
  st.told = now()
  local spare = mp.get_property_native("demuxer-cache-idle") == true or (num("demuxer-cache-duration") or 0) >= 8
  thumbs(string.format("tp:%.1f:%.1f:%d:%d", num("time-pos"), num("duration") or 0, spare and not mp.get_property_native("paused-for-cache") and 1 or 0, hdrKind()))
end
mp.register_script_message("bambi-thumb", function(t, path, w, h)
  st.thumbs[math.floor(tonumber(t) / SLOT + 0.5)] = { path = path, w = tonumber(w), h = tonumber(h) }
end)
mp.register_script_message("bambi-thumb-gone", function(t) st.thumbs[math.floor(tonumber(t) / SLOT + 0.5)] = nil end)
local function drawStrip(t, dur, bottom, clickable)
  local last = math.max(0, math.floor(dur / SLOT))
  local center = clamp(math.floor(t / SLOT), 0, last)
  st.strip = true
  askThumbs(center)
  local cy = bottom - 72
  local x = Wd / 2 - 128 - 2 * (216 + 14)
  for k = -2, 2 do
    local slot, main = center + k, k == 0
    local w = main and 256 or 216
    local h = w * 9 / 16
    if slot >= 0 and slot <= last then
      local b = main and 2 or 1
      rrect(x, cy - h / 2, w, h, SKIN.image, SKIN.color, 1, b, WHITE, main and 1 or 0.15)
      local pic, exact = st.thumbs[slot], true
      if not pic and main then
        -- Mientras llega la suya, apagada, la más cercana (hasta dos minutos y medio).
        for d = 1, 15 do pic = st.thumbs[slot - d] or st.thumbs[slot + d]; if pic then exact = false; break end end
      end
      if pic then image(10 + k, exact and pic.path or (pic.path:gsub("%.bgra$", "-dim.bgra")), pic.w, pic.h, x + b, cy - h / 2 + b, w - 2 * b, h - 2 * b)
      elseif not main then text(x + w / 2, cy, 5, 14, 400, clock(slot * SLOT), WHITE, 0.5, 0.25) end
      if clickable then button(x, cy - h / 2, x + w, cy + h / 2, function() st.scrub.t = slot * SLOT; scrubEnd(true) end) end
    end
    x = x + w + 14
  end
  local label = clock(t)
  local lw = measure(label, 16, 700, 0.15) + 28
  rrect(Wd / 2 - lw / 2, bottom - 144 - 8 - 32, lw, 32, 16, BLACK, 0.65)
  text(Wd / 2, bottom - 144 - 8 - 16, 5, 16, 700, label, WHITE, 1, 0.15)
end

local function hint(right, limit, list)
  -- [list]: trozos { texto, acción }. Se quitan los primeros si no caben junto al capítulo.
  local sep = " · "
  local first = 1
  local function width()
    local w = 0
    for i = first, #list do w = w + measure(list[i][1], 12, 400, 0.4) + (i > first and measure(sep, 12, 400, 0.4) or 0) end
    return w
  end
  while first < #list and right - width() < limit do first = first + 1 end
  local x, cy = right - width(), Hd - 49
  for i = first, #list do
    if i > first then x = text(x, cy, 4, 12, 400, sep, WHITE, 0.5, 0.4) end
    local w = measure(list[i][1], 12, 400, 0.4)
    local hot = list[i][2] and inside(x - 4, cy - 14, x + w + 4, cy + 14)
    if list[i][2] then button(x - 4, cy - 14, x + w + 4, cy + 14, list[i][2]) end
    x = text(x, cy, 4, 12, 400, list[i][1], WHITE, hot and 1 or 0.5, 0.4)
  end
end

local function drawControls(pos, dur, paused)
  local barTop = Hd - 94
  bar = { x1 = 48, x2 = Wd - 48, y = barTop + 7 }
  local hover = not st.scrub and mouse.inside and mouse.used and inside(bar.x1 - 8, barTop - 8, bar.x2 + 8, barTop + 22)
  local hoverT = hover and dur > 0 and clamp((mouse.x / u - bar.x1) / (bar.x2 - bar.x1), 0, 1) * dur or nil
  local searching = st.scrub and st.scrub.t or hoverT
  local strip = searching and o.thumbs == "yes" and dur > 0
  local describing = st.pauseAlpha > 0 and st.info ~= nil and not searching
  local shown = st.scrub and st.scrub.t or st.seekTo or pos

  if describing then
    local base = fade
    fade = base * st.pauseAlpha
    gradientAcross(0, Wd, { { 0, 0.78 }, { 0.6, 0.5 }, { 1, 0.3 } })
    fade = base
  end
  gradientDown(0, 150, 0.85, 0)
  local content = strip and 184 + 18 or describing and 190 or 0
  gradientDown(barTop - content - 60, Hd - barTop + content + 60, 0, 0.9)

  -- Con el ratón hace falta un sitio donde pulsar para salir: en el margen, junto al título.
  if mouse.used and mouse.inside then
    local hot = inside(6, 24, 44, 60)
    if hot then circle(25, 42, 15, WHITE, 1) end
    icon("back", 25, 42, 20, hot and BLACK or WHITE, hot and 1 or 0.8)
    button(6, 24, 44, 60, function() mp.command("quit") end)
  end
  if not describing then
    text(48, 42, 4, 22, 700, ellipsis(mp.get_property("media-title") or "", Wd - 96, 22, 700, 0), WHITE, 1)
    local x = 48
    for _, b in ipairs(badges()) do
      local w = 6 + 12 + 4 + measure(b[1], 11, 700, 0.5) + 6
      rrect(x, 64, w, 22, 5, b[3], 0.2, 1, b[3], 0.58)
      icon(b[2], x + 12, 75, 12, b[3], 1)
      text(x + 22, 75, 4, 11, 600, b[1], WHITE, 1, 0.5)
      x = x + w + 6
    end
  else
    local base = fade
    fade = base * st.pauseAlpha
    drawPauseInfo(barTop)
    fade = base
  end
  if strip then drawStrip(searching, dur, barTop - 18, st.scrub and not st.scrub.drag) end

  -- Barra de tiempo.
  local list = chapters()
  local w, y = bar.x2 - bar.x1, bar.y - 2
  rrect(bar.x1, y, w, 4, 2, WHITE, 0.25)
  if dur > 0 then
    local played = clamp(shown / dur, 0, 1)
    local buffered = clamp((num("demuxer-cache-time") or 0) / dur, 0, 1)
    if buffered > 0 then rrect(bar.x1, y, math.max(4, w * buffered), 4, 2, WHITE, 0.45) end
    if played > 0 then rrect(bar.x1, y, math.max(4, w * played), 4, 2, ACCENT, 1) end
    for i, c in ipairs(list) do if i > 1 and c.time and c.time < dur then rect(bar.x1 + w * c.time / dur - 1, y, 2, 4, BLACK, 0.75) end end
    if hoverT then rect(bar.x1 + w * hoverT / dur - 1, y - 3, 2, 10, WHITE, 0.9) end
    circle(bar.x1 + w * played, bar.y, 7, ACCENT, 1)
    button(bar.x1 - 8, barTop - 8, bar.x2 + 8, barTop + 22, nil, { kind = "seek" })
    if hoverT and not strip then
      local label = clock(hoverT)
      local lw = measure(label, 16, 700, 0.15) + 28
      local lx = clamp(mouse.x / u, bar.x1 + lw / 2, bar.x2 - lw / 2)
      rrect(lx - lw / 2, barTop - 44, lw, 32, 16, BLACK, 0.65)
      text(lx, barTop - 28, 5, 16, 700, label, WHITE, 1, 0.15)
    end
  end

  -- Debajo: pausa, por dónde va, el capítulo, las teclas y lo que queda.
  local cy = Hd - 49
  local hotPlay = inside(44, cy - 20, 86, cy + 20)
  icon(paused and "play" or "pause", 65, cy, hotPlay and 38 or 34, WHITE, 1)
  button(44, cy - 20, 86, cy + 20, togglePause)
  local left = text(98, cy, 4, 16, 500, clock(shown), WHITE, 1, 0.15)
  if #list > 1 then
    left = text(left, cy, 4, 14, 400, ellipsis("  ·  " .. chapterName(list, chapterAt(list, shown)), 220, 14, 400, 0.25), WHITE, 0.7, 0.25)
  end
  local right = Wd - 48
  if dur > 0 then
    local ends = "  ·  " .. tr("Termina a las ", "Ends at ") .. os.date("%H:%M", os.time() + math.floor((dur - shown) / math.max(0.1, num("speed") or 1))):gsub("^0", "")
    text(right, cy, 6, 14, 400, ends, WHITE, 0.7, 0.25)
    right = right - measure(ends, 14, 400, 0.25)
    local rest = "-" .. clock(dur - shown)
    text(right, cy, 6, 16, 500, rest, WHITE, 1, 0.15)
    right = right - measure(rest, 16, 500, 0.15)
  end
  if st.scrub and not st.scrub.drag then
    hint(right - 24, left + 16, { { tr("Intro ir aquí", "Enter jump here"), function() scrubEnd(true) end }, { tr("Esc volver", "Esc return"), function() scrubEnd(false) end } })
  elseif searching then
    hint(right - 24, left + 16, { { st.scrub and tr("Suelta para ir aquí", "Release to jump here") or tr("Clic ir aquí", "Click to jump here") } })
  else
    local keys = { { tr("Espacio pausa", "Space pause") }, { o.thumbs == "yes" and tr("◀ ▶ buscar", "◀ ▶ seek") or "◀ ▶ 10 s" }, { tr("▼ Audio y subtítulos", "▼ Audio & subtitles"), openTracks } }
    if listening() then keys[#keys + 1] = { mp.get_property_native("user-data/bambi/fs") == true and tr("F salir de pantalla completa", "F exit full screen") or tr("F pantalla completa", "F full screen"), function() request("fs") end } end
    hint(right - 24, left + 16, keys)
  end
end

-- La píldora de «Omitir intro» y «Siguiente episodio», que se va llenando.
local function pill(label, name, fill, bottom, fn)
  local w = 14 + 20 + 8 + measure(label, 14, 700, 0.1) + 18
  local x, y, h = Wd - 48 - w, Hd - bottom - 36, 36
  local hot = inside(x, y, x + w, y + h)
  rrect(x, y, w, h, 18, hot and WHITE or BLACK, hot and 1 or 0.62, 1.5, WHITE, 0.9)
  if fill and fill > 0 and not hot then
    shape(rrectPath(x + 1.5, y + 1.5, w - 3, h - 3, 17), WHITE, 0.28, string.format("\\clip(%d,%d,%d,%d)", r(x * u), r(y * u), r((x + w * math.min(1, fill)) * u), r((y + h) * u)))
  end
  icon(name, x + 24, y + 18, 20, hot and BLACK or WHITE, 1)
  text(x + 42, y + 18, 4, 14, 700, label, hot and BLACK or WHITE, 1, 0.1)
  button(x, y, x + w, y + h, fn)
end

local function creditsStart(dur)
  local list = chapters()
  local last = list[#list]
  if last and (last.title or ""):lower():find("cr[eé]dit") and last.time and dur - last.time < 1200 then return last.time end
  return dur - math.max(240, math.min(600, dur * 0.055))
end

local function skipVisible() return st.current and (now() - st.currentAt < 10 or st.visible) and not st.counting end
local function drawNotices(pos, dur, paused)
  local lift = 48 + 68 * st.alpha
  if st.counting and not st.dismissed then
    local left = (st.nextAt or dur) - pos
    pill(tr("Siguiente episodio", "Next episode"), "nextep", left <= 10 and 1 - left / 10 or 0, lift, goNext)
  elseif skipVisible() then
    pill(st.current.name == "intro" and tr("Omitir intro", "Skip intro") or tr("Omitir resumen", "Skip recap"), "fwd", nil, lift, skip)
  end
  -- «No te vayas»: al empezar los créditos de una película con escena extra.
  if o.credits ~= "" and dur > 1800 then
    if not st.creditsDone and pos >= creditsStart(dur) then st.creditsDone, st.creditsUntil = true, now() + 15 end
    if now() < st.creditsUntil and not st.scrub and st.pauseAlpha == 0 then
      local title = tr("No te vayas todavía", "Don't leave yet")
      local body = o.credits == "after" and tr("Hay una escena cuando acaben los créditos", "There's a scene after the credits") or tr("Hay una escena en mitad de los créditos", "There's a scene during the credits")
      local w = 18 + 26 + 14 + math.max(measure(title, 15, 700, 0.5), measure(body, 13, 400, 0.5)) + 18
      local y = Hd - (48 + 82 * st.alpha) - 60
      rrect(48, y, w, 60, SKIN.row, BLACK, 0.72, 1, WHITE, 0.3)
      icon("movie", 48 + 31, y + 30, 26, ACCENT, 1)
      text(106, y + 21.5, 4, 15, 700, title, WHITE, 1, 0.5)
      text(106, y + 39.5, 4, 13, 400, body, WHITE, 0.78, 0.5)
    end
  end
  -- Recién llegado de otra tele: espera en pausa.
  if o.from ~= "" and paused and not st.arrived and st.pauseAlpha == 0 and not st.scrub then
    local label = tr("Viene de ", "From ") .. o.from .. tr("  ·  Pulsa Espacio para seguir", "  ·  Press Space to continue")
    local w = measure(label, 16, 700, 0.15) + 48
    rrect(Wd / 2 - w / 2, Hd / 2 - 24, w, 48, SKIN.dialog, BLACK, 0.7)
    text(Wd / 2, Hd / 2, 5, 16, 700, label, WHITE, 1, 0.15)
  end
  if st.feedback and now() < st.feedbackUntil then
    local w = measure(st.feedback, 28, 700, 0) + 40
    rrect(Wd / 2 - w / 2, Hd / 2 - 28, w, 56, SKIN.small, BLACK, 0.55)
    text(Wd / 2, Hd / 2, 5, 28, 700, st.feedback, WHITE, 1)
  end
end

local function approach(v, target, dt, up, down)
  if v < target then return math.min(target, v + dt / up) end
  return math.max(target, v - dt / down)
end

local function render()
  buttons, out = {}, {}
  st.strip = false
  if W <= 0 or H <= 0 then return end
  local t = now()
  local dt = math.min(0.1, t - st.last)
  st.last = t
  local pos, dur, paused = num("time-pos") or 0, num("duration") or 0, mp.get_property_native("pause")
  if st.seekTo and t > st.seekAt then
    if not st.seekSent then jump(st.seekTo); st.seekSent = true; st.seekAt = t + 0.45 else st.seekTo, st.seekSent = nil, nil end
  end

  -- En pausa, a los 0,6 s: el logo y la sinopsis. Pausar y seguir no tiene que enseñar nada.
  local describe = paused and o.pauseinfo == "yes" and st.pausedAt and t - st.pausedAt > 0.6 and not st.scrub and not st.ui and st.visible and loadInfo() ~= nil
  st.pauseAlpha = approach(st.pauseAlpha, describe and 1 or 0, dt, 0.26, 0.12)
  st.alpha = approach(st.alpha, (st.visible and not st.ui) and 1 or 0, dt, 0.18, 0.25)
  if st.alpha > 0 then
    fade = st.alpha
    drawControls(pos, dur, paused)
    fade = 1
  end
  if not st.ui then drawNotices(pos, dur, paused) end

  if st.ui then
    if st.ui ~= "editor" and st.ui ~= "sync" and st.ui ~= "tvs" then
      rect(0, 0, Wd, Hd, BLACK, 0.85)
      button(0, 0, Wd, Hd, function() st.back() end)
    end
    if st.ui == "tracks" then drawTracks() elseif st.ui == "external" then drawExternal() elseif st.ui == "chapters" then drawChapters()
    elseif st.ui == "editor" then drawEditor() elseif st.ui == "sync" then drawSync() elseif st.ui == "tvs" then drawTvs() end
  end
  if st.ui ~= "tvs" then st.tvsSince = nil end
  if st.asked and not st.strip then st.asked = nil; thumbs("te") end

  -- Cargando (solo si tarda más de 0,3 s, para que no parpadee en cada salto corto).
  local loading = mp.get_property_native("paused-for-cache") or (mp.get_property_native("seeking") and not paused)
  if loading then
    st.loading = st.loading or t
    if t - st.loading > 0.3 then spinner(Wd / 2, Hd / 2, 40, 4, ACCENT, 1) end
  else st.loading = nil end

  if st.toast and t < st.toastUntil and st.ui ~= "sync" then
    local label = ellipsis(st.toast, Wd - 200, 16, 700, 0.15)
    local w = measure(label, 16, 700, 0.15) + 40
    rrect(Wd / 2 - w / 2, 40, w, 40, SKIN.dialog, BLACK, 0.7)
    text(Wd / 2, 60, 5, 16, 700, label, WHITE, 1, 0.15)
  end

  -- Mientras algo se mueve se pinta a 60 por segundo; el resto del tiempo basta con 10.
  local moving = loading or st.ui == "tvs" or (st.pauseAlpha > 0 and st.pauseAlpha < 1) or (st.alpha > 0 and st.alpha < 1) or (describe and st.pauseAlpha == 0) or (st.visible and not st.ui and st.alpha == 0)
  if fastTimer then
    if moving and not fastTimer:is_enabled() then fastTimer:resume() elseif not moving and fastTimer:is_enabled() then fastTimer:kill() end
  end

  syncImages()
  local data = table.concat(out, "\n")
  if data ~= st.data or ov.res_x ~= W or ov.res_y ~= H then
    ov.res_x, ov.res_y, ov.data = W, H, data
    ov:update()
    st.data = data
  end
end
fastTimer = mp.add_periodic_timer(1 / 60, render)
fastTimer:kill()

-- Bambi necesita saber si Escape es para el script (cerrar algo) o para salir del vídeo.
local function tellUi()
  local ui = (st.ui or st.scrub or (st.counting and not st.dismissed)) and 1 or 0
  if ui ~= st.lastUi and listening() then
    st.lastUi = ui
    request("ui" .. ui)
  end
end

-- Un paso atrás. Devuelve false si no había nada que cerrar.
function st.back()
  if st.scrub then scrubEnd(false)
  elseif st.ui == "editor" then closeEditor()
  elseif st.ui == "external" or st.ui == "chapters" then st.ui, st.scroll, st.col, st.row = "tracks", {}, st.ui == "external" and 2 or 3, 1
  elseif st.ui == "tvs" then closeTvs()
  elseif st.ui then st.ui = nil
  elseif st.counting and not st.dismissed then st.dismissed = true
  else return false end
  return true
end

-- Ratón ------------------------------------------------------------------------------------------------------------
local isDown = false
local function onDown()
  if not st.ui then show() end
  local b = hit()
  if b and b.kind == "seek" and (num("duration") or 0) > 0 then
    if st.scrub then scrubEnd(false) end
    st.scrub = { t = 0, drag = true, resume = not mp.get_property_native("pause") }
    st.scrub.t = clamp((mouse.x / u - bar.x1) / (bar.x2 - bar.x1), 0, 1) * num("duration")
  end
  render()
end
local function onUp()
  if st.scrub and st.scrub.drag then
    local t = st.scrub.t
    st.scrub = nil
    jump(t)
    render()
    return
  end
  local b = hit()
  if b and not b.kind then
    if b.fn then b.fn() end
    tellUi()
    render()
    return
  end
  if st.scrub then scrubEnd(true); render(); return end
  -- Clic en el vídeo: pausa; doble clic: pantalla completa (se espera un poco por si llega el segundo clic).
  if pendingClick then
    pendingClick:kill()
    pendingClick = nil
    if listening() then request("fs") end
    return
  end
  pendingClick = mp.add_timeout(0.3, function() pendingClick = nil; togglePause() end)
end
mp.add_forced_key_binding("MBTN_LEFT", "bambi-mouse", function(e)
  if e.event == "down" then isDown = true; onDown()
  elseif e.event == "up" then if isDown then isDown = false; onUp() end
  elseif e.event == "press" and not isDown then onDown(); onUp() end
end, { complex = true })
-- El doble clic lo cuenta el propio script (arriba); el de mpv no hace nada.
mp.add_forced_key_binding("MBTN_LEFT_DBL", "bambi-dbl", function() end)
mp.register_script_message("bambi-mouse-leave", function() mouse.inside = false end)
local function wheel(d)
  local b = st.ui and hit()
  local c = b and (b.wheel or b.c)
  if st.ui then
    if c and st.scroll[c] then st.free = true; st.scroll[c] = math.max(1, st.scroll[c] - d); render() end
  else changeVolume(d * 5) end
end
mp.add_forced_key_binding("WHEEL_UP", "bambi-wheel-up", function() wheel(1) end)
mp.add_forced_key_binding("WHEEL_DOWN", "bambi-wheel-down", function() wheel(-1) end)

mp.observe_property("mouse-pos", "native", function(_, p)
  if not p then return end
  local moved = p.x ~= mouse.x or p.y ~= mouse.y
  local first = mouse.x == -1
  mouse.x, mouse.y, mouse.inside = p.x, p.y, true
  if st.scrub and st.scrub.drag then st.scrub.t = clamp((mouse.x / u - bar.x1) / (bar.x2 - bar.x1), 0, 1) * (num("duration") or 0) end
  if not moved or first then return end
  mouse.used = true
  if st.ui then
    local b = hit()
    if b and b.i and st.grid[b.c] and st.grid[b.c][b.i] then st.col, st.row, st.free = b.c, b.i, true end
  else show() end
  render()
end)

mp.observe_property("osd-dimensions", "native", function(_, d)
  if not d then return end
  W, H = d.w or 0, d.h or 0
  u = clamp(math.min(W / 960, H / 540), 0.9, 6)
  Wd, Hd = W / u, H / u
end)

-- Teclado: las mismas teclas que el mando ---------------------------------------------------------------------------
local function moveRow(d)
  local rows = st.grid[st.col] or {}
  if st.ui == "editor" then st.row = cycleIndex(st.row, #rows, d) else st.row = clamp(st.row + d, 1, math.max(1, #rows)) end
end
local function moveCol(d)
  local c = st.col + d
  if not st.grid[c] or #st.grid[c] == 0 then return end
  st.col, st.row = c, clamp(st.row, 1, #st.grid[c])
end
local function onKey(k)
  mouse.used, st.free = false, false
  local row = st.ui and st.grid[st.col] and st.grid[st.col][st.row]
  if k == "ESC" then
    if not st.back() then if listening() then request("esc") else mp.command("quit") end end
  elseif st.ui == "sync" then
    if k == "LEFT" then shiftSubs(-0.05) elseif k == "RIGHT" then shiftSubs(0.05) elseif k == "DOWN" then shiftSubs(-1) elseif k == "UP" then shiftSubs(1)
    elseif k == "ENTER" then mp.set_property_number("sub-delay", 0) elseif k == "SPACE" then mp.command("cycle pause") end
  elseif st.ui then
    if k == "UP" then moveRow(-1) elseif k == "DOWN" then moveRow(1)
    elseif k == "LEFT" or k == "RIGHT" then
      local d = k == "LEFT" and -1 or 1
      if row and row.shift then row.shift(d) else moveCol(d) end
    elseif k == "ENTER" then if row then if row.fn then row.fn() elseif row.shift then row.shift(1) end end
    elseif k == "SPACE" and st.ui ~= "editor" then mp.command("cycle pause") end
  elseif k == "LEFT" then arrow(-1)
  elseif k == "RIGHT" then arrow(1)
  elseif k == "ENTER" or k == "SPACE" then
    if st.scrub then scrubEnd(true)
    elseif k == "ENTER" and st.counting and not st.dismissed then goNext()
    elseif k == "ENTER" and skipVisible() then skip()
    else togglePause() end
  elseif st.scrub then return
  elseif k == "UP" then show()
  elseif k == "DOWN" then if st.visible then openTracks() else show() end end
  tellUi()
  render()
end
for name, k in pairs({ SPACE = "SPACE", ENTER = "ENTER", KP_ENTER = "ENTER", ESC = "ESC" }) do mp.add_forced_key_binding(name, "bambi-" .. name:lower(), function() onKey(k) end) end
for _, k in ipairs({ "LEFT", "RIGHT", "UP", "DOWN" }) do mp.add_forced_key_binding(k, "bambi-" .. k:lower(), function() onKey(k) end, { repeatable = true }) end
local function bindKey(key, name, fn) mp.add_forced_key_binding(key, name, function() fn(); tellUi(); render() end, { repeatable = key == "+" or key == "-" }) end
local function toggleTracks() if st.scrub then return end if st.ui then while st.ui do st.back() end else openTracks() end end
bindKey("c", "bambi-tracks", toggleTracks)
bindKey("o", "bambi-options", function() toggleTracks(); if st.ui == "tracks" then st.col, st.row = 3, 1 end end)
bindKey("e", "bambi-edit-subs", function() if st.ui == "editor" then editor.direct = true; closeEditor() elseif not st.ui then openEditor(true) end end)
bindKey("m", "bambi-mute", toggleMute)
bindKey("+", "bambi-louder", function() changeVolume(5) end)
bindKey("-", "bambi-quieter", function() changeVolume(-5) end)
bindKey("f", "bambi-fs", function() if listening() then request("fs") end end)
bindKey("F11", "bambi-f11", function() if listening() then request("fs") end end)
bindKey("s", "bambi-skip", skip)
bindKey("t", "bambi-sleep", function() setSleep(cycleIndex(st.sleep, #SLEEP, 1)); say(tr("Temporizador: ", "Sleep timer: ") .. sleepText()) end)
bindKey("n", "bambi-next", function() if o.next == "yes" and not st.atEnd then goNext() end end)

mp.register_script_message("bambi-say", function(s) say(s) end)
mp.observe_property("user-data/bambi/subs-state", "native", function(_, v)
  if type(v) ~= "string" then return end
  if v:sub(1, 6) == "added:" then
    if st.ui == "external" then st.ui = nil end
    say(tr("Subtítulos añadidos: ", "Subtitles added: ") .. v:sub(7))
  elseif v == "none" and st.ui ~= "external" then say(tr("No se han encontrado subtítulos", "No subtitles found"))
  elseif v == "error" and st.ui ~= "external" then say(tr("No se pudieron buscar subtítulos externos", "Couldn't search for external subtitles")) end
end)

-- Intro, resumen y créditos -----------------------------------------------------------------------------------------
mp.observe_property("time-pos", "number", function(_, t)
  if not t then return end
  local was = st.current
  st.current = nil
  for _, rg in ipairs(skips) do
    local e = rg.e
    if e < 0 then e = math.huge end
    if t >= rg.s and t < e - 1 then st.current = rg end
  end
  if st.current and st.current ~= was then st.currentAt = now() end
  if o.next ~= "yes" or st.atEnd or st.scrub then if st.atEnd then st.counting = false end return end
  -- Con los créditos marcados se pasa a los 10 s; si no se sabe dónde empiezan, el aviso sale al final y se pasa al acabar.
  local dur = num("duration") or 0
  if dur <= 0 then return end
  local from = outro and outro[1] or dur - math.max(dur / 100, 20)
  if t >= from then
    if not st.counting then st.counting = true; st.nextAt = outro and math.min(t + 10, dur) or dur end
    if outro and st.nextAt < dur and t >= st.nextAt and not st.dismissed and not st.ui then goNext() end
  elseif st.counting then st.counting, st.nextAt, st.dismissed = false, nil, false end
end)

mp.observe_property("pause", "bool", function(_, p)
  if p then st.pausedAt = now(); if not st.ui then show() end
  else st.pausedAt = nil; st.hideAt = now() + 4; if o.from ~= "" and num("time-pos") then st.arrived = true end end
end)

local readyAt = nil -- el arranque del vídeo, sin competencia
mp.add_periodic_timer(0.1, function()
  if st.visible and now() > st.hideAt then
    local over = mouse.inside and mouse.used and hit()
    if not mp.get_property_native("pause") and not st.scrub and not (over and not over.wheel) then st.visible = false end
  end
  -- Con la barra a la vista, los subtítulos suben para no quedar debajo.
  local margin = (st.visible and not st.ui) and math.max(st.baseMargin, 140) or st.baseMargin
  if margin ~= st.subMargin then
    st.subMargin = margin
    mp.set_property_number("sub-margin-y", margin)
  end
  tellUi()
  render()
  if readyAt and now() - readyAt > 4 then tellThumbs() end
end)

mp.register_event("file-loaded", function()
  show(4)
  applyStyle()
  if o.eq ~= "OFF" then applyEq() end
  -- Audio que no es español y sin subtítulos en español: Bambi los busca solo (si está activado en Ajustes).
  if o.autosubs == "yes" then
    mp.add_timeout(2, function()
      if isSpanish(mp.get_property("current-tracks/audio/lang")) then return end
      for _, t in ipairs(tracks("sub")) do if isSpanish(t.lang) then return end end
      if listening() then request("subsauto") end
    end)
  end
  if o.slate ~= "yes" then return end
  local d = num("duration")
  if d and d > 0 and d < 240 then
    print("bambi-slate-now")
    mp.command("quit")
  end
end)

-- Primer fotograma: Bambi quita la pantalla de carga.
local readySent = false
mp.register_event("playback-restart", function()
  if readySent then return end
  readySent = true
  readyAt = now()
  show(4)
  st.hideAt = now() + 4
  -- Bambi puede no estar escuchando aún (se conecta justo después de abrir mpv): se reintenta un rato.
  local tries = 0
  local function send()
    if listening() then request("ready")
    elseif tries < 50 then tries = tries + 1; mp.add_timeout(0.2, send) end
  end
  send()
end)

mp.register_event("end-file", function()
  if st.atEnd then print("bambi-sleep-episode") end
end)

mp.add_hook("on_unload", 50, function()
  local alang = mp.get_property("current-tracks/audio/lang") or ""
  local sid = mp.get_property("sid") or "no"
  local slang = "no"
  if sid ~= "no" then slang = mp.get_property("current-tracks/sub/lang") or "" end
  print("bambi-alang=" .. alang)
  print("bambi-slang=" .. slang)
  print("bambi-adelay=" .. audioDelay())
end)
