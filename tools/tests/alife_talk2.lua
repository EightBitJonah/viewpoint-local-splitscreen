-- Offline test of ViewpointSplit_ALifeCompat.lua's Talk2 split-screen layout, run on A-Life's real ALifeUI2Hud.lua and
-- ALifeUI2TalkPlace.lua with stub game functions (2560x1440, player 1 left half, player 2 right half).
-- Usage: lua5.4 tools/tests/alife_talk2.lua <A-Life .../media/lua/client/ProjectALife/UI2> <ViewpointSplit_ALifeCompat.lua>
local A, C = arg[1], arg[2]
require = function() return {} end
-- stubs: a 2560x1440 window, player 1 left half, player 2 right half
local W, H = 2560, 1440
local parts = { [0] = { 0, 0, 1280, 1440 }, [1] = { 1280, 0, 1280, 1440 } }
function getCore() return { getScreenWidth = function() return W end, getScreenHeight = function() return H end } end
function getNumActivePlayers() return 2 end
function getSpecificPlayer(p) return parts[p] and {} or nil end
function getPlayerScreenLeft(p) return parts[p][1] end
function getPlayerScreenTop(p) return parts[p][2] end
function getPlayerScreenWidth(p) return parts[p][3] end
function getPlayerScreenHeight(p) return parts[p][4] end
function isoToScreenX(p, x, y, z) return parts[p][1] + x end   -- whole-window, like the game (screenLeft + ...)
function isoToScreenY(p, x, y, z) return parts[p][2] + y end
function getTimestampMs() return 1000 end
local function element(x, y, w, h)
  local e = { x = x, y = y, w = w, h = h }
  function e:getX() return self.x end function e:getY() return self.y end
  function e:setX(v) self.x = v end function e:setY(v) self.y = v end
  function e:getWidth() return self.w end function e:getHeight() return self.h end
  function e:isVisible() return true end
  return e
end
local hotbars = { [0] = element(400, 1300, 500, 80), [1] = element(1680, 1300, 500, 80) }
function getPlayerHotbar(p) return hotbars[p] end
ISChat = { instance = element(10, 900, 300, 200) }
ISEquippedItem = { instance = element(0, 100, 40, 500) }
local started = {}
Events = setmetatable({ OnGameStart = { Add = function(f) started[#started + 1] = f end } }, { __index = function() return { Add = function() end } end })
ProjectALife = { TalkUi = { guarded = function(f) return f end }, DeathGuard = { wrap = function(f) return f end } }
JoypadControllerData = nil
dofile(A .. "/ALifeUI2Hud.lua")
dofile(A .. "/ALifeUI2TalkPlace.lua")
local Hud, Place = ProjectALife.UI2Hud, ProjectALife.UI2TalkPlace
-- a stand-in Talk2 using A-Life's own screen/project/vanilla, like Talk2.place does
local Talk2 = { active = nil }
ProjectALife.UI2Talk = Talk2
local seen = {}
function Talk2.place(win, height)
  local sw, sh = ProjectALife.UI2Hud.screen()
  local hx = ProjectALife.UI2Hud.project(100, 50, 0)
  local _, list = ProjectALife.UI2TalkPlace.vanilla(sw, sh)
  seen.place = { sw = sw, sh = sh, hx = hx, panels = #list, hot = list[1] }
  local x, y = sw - 600, sh - 400
  if math.abs(win:getX() - x) > 1 then win:setX(x) end
  if math.abs(win:getY() - y) > 1 then win:setY(y) end
end
function Talk2.draw(win) Talk2.place(win, 300) end
Hud.register("talkCaption", 20, function(layer, sw, sh) seen.cap = { sw = sw, sh = sh, lx = layer:getX(), scr = { ProjectALife.UI2Hud.screen() } } end)
Hud.register("talkPlate", 12, function(layer, sw, sh) seen.plate = { sw = sw, lx = layer:getX() } end)
Hud.register("subtitles", 30, function(layer, sw, sh) seen.subs = { sw = sw, lx = layer:getX(), scr = { ProjectALife.UI2Hud.screen() } } end)
dofile(C)
for _, f in ipairs(started) do f() end
local fails = 0
local function check(name, ok) print((ok and "ok    " or "FAIL  ") .. name); if not ok then fails = fails + 1 end end
local layer = Hud.ensure and nil
local lay = element(0, 0, W, H)
-- player 2 talking
local win = element(500, 500, 420, 300); win.playerNum = 1
Talk2.active = win
Talk2.draw(win)
check("P2: screen is her part (1280x1440)", seen.place.sw == 1280 and seen.place.sh == 1440)
check("P2: projection uses her camera, relative to her part (100)", seen.place.hx == 100)
check("P2: only her hotbar counts, relative (400,1300)", seen.place.panels == 1 and seen.place.hot.x == 400 and seen.place.hot.y == 1300)
check("P2: window in her part (1280 + 680 = 1960, 1040)", win:getX() == 1960 and win:getY() == 1040)
Talk2.draw(win)
check("P2: stable on the next frame", win:getX() == 1960 and win:getY() == 1040)
check("context cleared after draw: screen is whole", select(1, Hud.screen()) == 2560)
for _, pt in ipairs(Hud.order) do pt.fn(lay, W, H, 0, 0) end
check("P2 caption: painted with her part's size", seen.cap.sw == 1280 and seen.cap.scr[1] == 1280)
check("P2 caption: layer moved to her part while painting (1280)", seen.cap.lx == 1280)
check("layer back at 0 after painting", lay:getX() == 0 and lay:getY() == 0)
check("P2 plate: her size, layer not moved", seen.plate.sw == 1280 and seen.plate.lx == 0)
check("other overlays untouched (subtitles: whole screen, layer at 0)", seen.subs.sw == 2560 and seen.subs.lx == 0 and seen.subs.scr[1] == 2560)
-- player 1 talking
local win1 = element(500, 500, 420, 300); win1.playerNum = 0
Talk2.active = win1
Talk2.draw(win1)
check("P1: window in his part (680, 1040)", win1:getX() == 680 and win1:getY() == 1040)
check("P1: his hotbar, the chat and his sidebar count (3)", seen.place.panels == 3)
-- one player: A-Life as it is
getNumActivePlayers = function() return 1 end
local win0 = element(500, 500, 420, 300); win0.playerNum = 0
Talk2.active = win0
Talk2.draw(win0)
check("alone: whole screen (2560), window at 1960", seen.place.sw == 2560 and win0:getX() == 1960)
for _, pt in ipairs(Hud.order) do pt.fn(lay, W, H, 0, 0) end
check("alone: caption whole screen, layer at 0", seen.cap.sw == 2560 and seen.cap.lx == 0)
-- an error inside a painter: layer back at 0, context cleared, error passed on to A-Life's painter loop
getNumActivePlayers = function() return 2 end
Talk2.active = win
local wrappedCaption = Hud.painters["talkCaption"].fn
local origCaptionHit = false
-- swap the inner painter by re-running the wrapper over a failing function
Hud.painters["talkEdges"] = nil
Hud.register("talkEdgesFail", 10, function() error("boom") end)
-- wrap it the way installTalk2 does: reuse the installed wrapper shape by temporarily naming it talkCaption
local failing = function(layer) seen.failLayerX = layer:getX(); error("boom") end
Hud.painters["talkCaption"] = { order = 20, fn = failing }
ViewpointSplitALifeTalk2 = nil
-- re-run only the painter part: simplest is to re-run the installer on a fresh Talk2/Hud state
local okRun, err = pcall(function()
  for _, f in ipairs(started) do f() end
end)
local okPaint = pcall(Hud.painters["talkCaption"].fn, lay, W, H, 0, 0)
check("failing caption painter: error passed on", okPaint == false)
check("failing caption painter: it ran with the layer moved (1280)", seen.failLayerX == 1280)
check("failing caption painter: layer back at 0", lay:getX() == 0 and lay:getY() == 0)
check("failing caption painter: context cleared (screen whole)", select(1, Hud.screen()) == 2560)
print(fails == 0 and "ALL OK" or (fails .. " FAILED"))
os.exit(fails == 0 and 0 or 1)
