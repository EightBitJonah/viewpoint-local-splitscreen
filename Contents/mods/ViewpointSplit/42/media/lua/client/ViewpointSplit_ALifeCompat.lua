-- Project A-Life compatibility: its talk prompt ("Answer Stranger", "Talk to ...") is a button above the stranger
-- that only a mouse can reach (it even turns its mouse events off and is clicked through A-Life's own path), so a
-- controller player, and anyone in Viewpoint's first person, can see it but never answer. While a controller player's
-- prompt is showing, X answers it (Prompt.click, what the prompt itself does); A-Life's conversation window then takes
-- that controller's focus on its own. With no prompt showing, X does what it always does.

local took = {}

local function promptFor(playerNum)
    local Prompt = ProjectALife and ProjectALife.TalkPrompt
    local slot = Prompt and Prompt.slots and Prompt.slots[playerNum]
    if not slot or slot.target ~= 1 or slot.candidate == nil or slot.passive == true then return nil end
    if type(Prompt.click) ~= "function" then return nil end
    return Prompt, slot
end

local function answers(controller, button)
    if button ~= Joypad.XButton then return false end
    local joypadData = controller.joypad
    if not joypadData or joypadData.focus or joypadData.player == nil then return false end
    local playerNum = joypadData.player
    if getCell() and getCell():getDrag(playerNum) then return false end
    local Prompt, slot = promptFor(playerNum)
    if not Prompt then return false end
    local ok, err = pcall(Prompt.click, slot, slot.button)
    if not ok then print("[ViewpointSplit] A-Life prompt answer failed: " .. tostring(err)) end
    return true
end

local function install()
    if ViewpointSplitALifeCompat or not JoypadControllerData or not ProjectALife or not ProjectALife.TalkPrompt then return end
    ViewpointSplitALifeCompat = true
    local C = JoypadControllerData
    local press, hold, release = C.onPressButton, C.onHoldButton, C.onReleaseButton
    -- Installed at game start, after Viewpoint's controller wrappers, so this runs before Viewpoint's X (interact).
    function C:onPressButton(button)
        if answers(self, button) then
            took[self] = button
            return
        end
        return press(self, button)
    end
    function C:onHoldButton(button, time)
        if took[self] == button then return end
        return hold(self, button, time)
    end
    function C:onReleaseButton(button)
        if took[self] == button then
            took[self] = nil
            return
        end
        return release(self, button)
    end
    print("[ViewpointSplit] A-Life talk prompt: X answers it on a controller")
end

Events.OnGameStart.Add(install)

-- Talk windows (classic and cinematic) are sized and centred on the whole window, so in split-screen one covered both
-- views. While one opens for a player in split-screen, A-Life's size functions are given that player's part of the
-- screen (the layout is built at that size), and the window is then centred in it.
local fitting = nil -- the player whose talk window is being built

local function area(playerNum)
    return getPlayerScreenLeft(playerNum), getPlayerScreenTop(playerNum), getPlayerScreenWidth(playerNum), getPlayerScreenHeight(playerNum)
end

local function fitSize(size)
    return function(screenWidth, screenHeight, fontHeight)
        if fitting ~= nil then
            local _, _, w, h = area(fitting)
            screenWidth, screenHeight = w, h
        end
        return size(screenWidth, screenHeight, fontHeight)
    end
end

local function fitOpen(open)
    return function(playerNum, ...)
        local p = tonumber(playerNum)
        if p == nil or getNumActivePlayers() < 2 then return open(playerNum, ...) end
        fitting = p
        local ok, result = pcall(open, playerNum, ...)
        fitting = nil
        if not ok then error(result) end -- the cinematic window's caller falls back to the classic one on an error
        local panel = ProjectALife.TalkMenu.instance
        if panel and tonumber(panel.playerNum) == p then
            local left, top, w, h = area(p)
            panel:setX(math.floor(left + (w - panel:getWidth()) / 2))
            panel:setY(math.floor(top + (h - panel:getHeight()) / 2))
        end
        return result
    end
end

local function installTalkWindows()
    local Menu = ProjectALife and ProjectALife.TalkMenu
    if ViewpointSplitALifeTalkFit or not Menu or type(Menu.size) ~= "function" or type(Menu.open) ~= "function" then return end
    ViewpointSplitALifeTalkFit = true
    Menu.size = fitSize(Menu.size)
    -- With the cinematic window, Menu.open picks it or Menu.openClassic; both are looked up when called.
    if type(Menu.openClassic) == "function" then Menu.openClassic = fitOpen(Menu.openClassic) else Menu.open = fitOpen(Menu.open) end
    local Cinema = ProjectALife.TalkCinema
    if Cinema and type(Cinema.size) == "function" and type(Cinema.open) == "function" then
        Cinema.size = fitSize(Cinema.size)
        Cinema.open = fitOpen(Cinema.open)
    end
    print("[ViewpointSplit] A-Life talk windows: in split-screen, each opens in the talking player's view")
end

Events.OnGameStart.Add(installTalkWindows)

-- A-Life's current talk screen ("UI2" Talk2, ALifeUI2Talk.lua) in the talking player's part of the screen
-- (2026-11-18; user screenshot 20261118224648: player 1's conversation drawn across the divider).
--
-- Talk2 replaces TalkMenu.open (it keeps the classic window above only as a fallback, Talk2.previousOpen), so the wrap
-- above never reached it. Everything it does is sized for the whole window, all read from A-Life's 0.42.20 source:
--   - ProjectALife.UI2Hud.screen() is getCore()'s whole width and height; Talk2.fonts / metrics / width / keepPoints /
--     place size and place the window from it.
--   - ProjectALife.UI2Hud.project(x, y, z) is hard-wired to player 0's camera (isoToScreenX(0, ...) minus player 0's
--     screen corner); Talk2.place keeps the window clear of the NPC's and the player's projected body.
--   - ProjectALife.UI2TalkPlace.vanilla(sw, sh) lists the game panels to keep clear of: player 0's hotbar, the chat,
--     player 1's sidebar, in whole-window coordinates, cached 0.5 s by screen size.
--   - Talk2's painters on UI2Hud's one full-window layer: talkCaption (subtitle centred at sw / 2, 92% down; its
--     rectangle win.capRect is kept clear by Talk2.place), talkEdges and talkFocus (vignettes over sw x sh), talkPlate
--     (the backing plate, drawn at the window's own position; sh only scales it).
-- So, while Talk2 lays out or paints for a player in split-screen ("the talk context"): UI2Hud.screen answers that
-- player's part, UI2Hud.project uses that player's camera relative to that part (isoToScreenX(p, ...) is whole-window:
-- IsoCamera.getScreenLeft(p) + ..., checked in the game's bytecode), UI2TalkPlace.vanilla answers that player's hotbar
-- and the panels overlapping that part, relative to it, uncached. The window is then moved by the part's corner after
-- Talk2.place, and talkCaption / talkEdges / talkFocus paint with the shared layer moved to the part's corner for their
-- call (every A-Life draw helper draws through the element, and the game reads the element's position at each draw).
-- talkPlate is not moved: it already draws at the window's (moved) position.
-- Not in the context, on purpose: Talk2.open, which calls UI2Hud.ensure(); that rebuilds the shared layer from
-- UI2Hud.screen() and would shrink it for every other A-Life overlay. Talk2.place fixes the window's place on its first
-- frame anyway. Other A-Life overlays (subtitles, overhead, missions, notify ...) are untouched: the context is only
-- set during Talk2's own calls. One player: no context, A-Life as it is.
-- Not covered: the speaker-direction cell next to the caption (UI2BubbleArrow.shellCell, outside isometric only)
-- aims from getSpecificPlayer(0).
local talk = nil -- { p, left, top, w, h } while Talk2 lays out or paints for a player in split-screen

local function talkArea(win)
    if win == nil or getNumActivePlayers() < 2 then return nil end
    local p = tonumber(win.playerNum)
    if p == nil or p < 0 or p > 3 or getSpecificPlayer(p) == nil then return nil end
    local left, top, w, h = area(p)
    local core = getCore()
    if w >= core:getScreenWidth() and h >= core:getScreenHeight() then return nil end
    return { p = p, left = left, top = top, w = w, h = h }
end

local function inTalk(c, f, ...)
    local outer = talk
    talk = c
    local ok, a, b = pcall(f, ...)
    talk = outer
    if not ok then error(a, 0) end
    return a, b
end

local function installTalk2()
    local Talk2, Hud, Place = ProjectALife and ProjectALife.UI2Talk, ProjectALife and ProjectALife.UI2Hud,
        ProjectALife and ProjectALife.UI2TalkPlace
    if ViewpointSplitALifeTalk2 or not (Talk2 and Hud and Place) then return end
    if type(Talk2.draw) ~= "function" or type(Talk2.place) ~= "function" or type(Hud.screen) ~= "function"
            or type(Hud.project) ~= "function" or type(Hud.register) ~= "function" or type(Hud.painters) ~= "table"
            or type(Place.vanilla) ~= "function" or type(Place.rectOf) ~= "function" then
        print("[ViewpointSplit] A-Life talk screen: not the shape this was written for, left as it is")
        return
    end
    ViewpointSplitALifeTalk2 = true

    local screen, project, vanilla = Hud.screen, Hud.project, Place.vanilla
    Hud.screen = function()
        if talk then return talk.w, talk.h end
        return screen()
    end
    Hud.project = function(x, y, z)
        if talk and type(isoToScreenX) == "function" and type(isoToScreenY) == "function" then
            return isoToScreenX(talk.p, x, y, z) - talk.left, isoToScreenY(talk.p, x, y, z) - talk.top
        end
        return project(x, y, z)
    end
    -- Same panels and fallback as A-Life's Place.vanilla, for this player, relative to their part, only those in it.
    Place.vanilla = function(sw, sh, now)
        if not talk then return vanilla(sw, sh, now) end
        local c = talk
        local function rel(r)
            if r == nil or r.x + r.w <= c.left or r.x >= c.left + c.w or r.y + r.h <= c.top or r.y >= c.top + c.h then return nil end
            return { x = r.x - c.left, y = r.y - c.top, w = r.w, h = r.h }
        end
        local hotbar = type(getPlayerHotbar) == "function" and getPlayerHotbar(c.p) or nil
        local rects = { hotbar = rel(Place.rectOf(hotbar)), chat = rel(Place.rectOf(ISChat ~= nil and ISChat.instance or nil)),
            sidebar = rel(Place.rectOf(ISEquippedItem ~= nil and ISEquippedItem.instance or nil)) }
        if hotbar ~= nil and rects.hotbar == nil and type(hotbar.isVisible) == "function" and hotbar:isVisible() then
            rects.hotbar = { x = math.floor(sw / 2) - 300, y = sh - 120, w = 600, h = 120 }
        end
        local list = {}
        for _, name in ipairs({ "hotbar", "chat", "sidebar" }) do
            if rects[name] ~= nil then list[#list + 1] = rects[name] end
        end
        return rects, list
    end

    -- Layout: the whole draw in the context; the window moved onto the part after Talk2.place (which works in the
    -- part's coordinates, as does what it remembers, win.placed).
    local draw, place = Talk2.draw, Talk2.place
    Talk2.draw = function(win)
        local c = talkArea(win)
        if not c then return draw(win) end
        return inTalk(c, draw, win)
    end
    Talk2.place = function(win, height, rowsH)
        place(win, height, rowsH)
        local c = talk
        if c ~= nil and (c.left ~= 0 or c.top ~= 0) then
            win:setX(win:getX() + c.left)
            win:setY(win:getY() + c.top)
        end
    end

    -- Painters (re-registered with their own order numbers).
    local function wrapPainter(id, moveLayer)
        local entry = Hud.painters[id]
        if entry == nil or type(entry.fn) ~= "function" then return end
        local fn = entry.fn
        Hud.register(id, entry.order, function(layer, sw, sh, dt, now)
            local c = talkArea(Talk2.active)
            if not c then return fn(layer, sw, sh, dt, now) end
            if not moveLayer then return inTalk(c, fn, layer, c.w, c.h, dt, now) end
            local x0, y0 = layer:getX(), layer:getY()
            layer:setX(x0 + c.left)
            layer:setY(y0 + c.top)
            local ok, err = pcall(inTalk, c, fn, layer, c.w, c.h, dt, now)
            layer:setX(x0)
            layer:setY(y0)
            if not ok then error(err, 0) end
        end)
    end
    wrapPainter("talkCaption", true)
    wrapPainter("talkEdges", true)
    wrapPainter("talkFocus", true)
    wrapPainter("talkPlate", false)
    print("[ViewpointSplit] A-Life talk screen: in split-screen, laid out and painted in the talking player's view")
end

Events.OnGameStart.Add(installTalk2)

