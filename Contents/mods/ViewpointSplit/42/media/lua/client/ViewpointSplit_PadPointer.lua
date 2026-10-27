-- A controller-driven mouse pointer for windows that only take the mouse (a mod's cassette player, settings windows,
-- anything built without controller support). Instead of giving each window its own controller code, the pointer
-- feeds the game ordinary mouse input (ViewpointSplit.Pointer, applied in Mouse.update), so every window works.
--
-- It comes up on its own when a window opens that no controller has focus on: a standard window
-- (ISCollapsableWindow) or a modal, opened right after a controller player pressed a button, and still without that
-- player's focus a moment later (windows with controller support take the focus themselves and are left alone).
-- It can also be brought up from the Back-button wheel ("Pointer") while such a window is open.
--
-- While it is up: left stick moves the pointer, A is the left mouse button (hold to drag), X the right one,
-- D-pad up/down scrolls, B closes the window, Back puts the pointer away and leaves the window open. The character stands still.

ViewpointSplitPadPointer = ViewpointSplitPadPointer or {}
local M = ViewpointSplitPadPointer

local GRACE_MS = 200          -- a window gets this long to take the controller focus itself
local PRESS_MS = 1500         -- the press that opened a window comes at most this long before it shows
local DEADZONE = 0.18
local SPEED = 1.1             -- screen heights a second at full tilt

local active = nil            -- { playerNum, joypadId, window, x, y, lastMs, ui }
local seen = {}               -- window -> first time it was seen visible (ms), while visible
local opener = {}             -- window -> the controller player whose press came just before it showed, or false
local lastPress = { player = nil, at = 0 }
local cursor = nil

local function api()
    return ViewpointSplit and ViewpointSplit.Pointer
end

local function derives(t, a, b, c)
    local mt = getmetatable(t)
    local depth = 0
    while mt ~= nil and depth < 32 do
        if mt == a or mt == b or mt == c then return true end
        mt = getmetatable(mt)
        depth = depth + 1
    end
    return false
end

local function windowLike(t)
    return derives(t, ISCollapsableWindow, ISModalDialog, ISModalRichText)
end

-- Could this window be player p's? A window that names its player (playerNum, or player as a number or a character)
-- must name p. One that names nobody counts as p's when its middle is on p's part of the screen (always, alone).
local function belongsTo(window, p)
    local named = window.playerNum
    if type(named) ~= "number" then named = window.player end
    if type(named) == "number" then return named == p end
    if named ~= nil and type(named) ~= "table" then
        local ok, num = pcall(function() return named:getPlayerNum() end)
        if ok and type(num) == "number" then return num == p end
    end
    local ok, mine = pcall(function()
        local cx = window:getAbsoluteX() + window:getWidth() / 2
        local cy = window:getAbsoluteY() + window:getHeight() / 2
        local left, top = getPlayerScreenLeft(p), getPlayerScreenTop(p)
        return cx >= left and cx < left + getPlayerScreenWidth(p) and cy >= top and cy < top + getPlayerScreenHeight(p)
    end)
    return ok and mine == true
end

local function shown(t)
    local ok, visible = pcall(function() return t:getIsVisible() and t.javaObject ~= nil and t.javaObject:isVisible() end)
    return ok and visible == true
end

-- Does some controller player have the focus on this window (or inside it)?
local function focusedByPad(window)
    for p = 0, 3 do
        if JoypadState.players[p + 1] then
            local focus = getFocusForPlayer(p)
            local depth = 0
            while focus ~= nil and depth < 32 do
                if focus == window then return true end
                focus = focus.parent
                depth = depth + 1
            end
        end
    end
    return false
end

-- Mouse-only windows showing now, topmost last.
local function mouseOnlyWindows()
    local list = {}
    local ui = UIManager.getUI()
    for i = 0, ui:size() - 1 do
        local ok, t = pcall(function() return ui:get(i):getTable() end)
        if ok and type(t) == "table" and t ~= (active and active.ui) and windowLike(t) and shown(t) and not focusedByPad(t) then
            table.insert(list, t)
        end
    end
    return list
end

-- The pointer's own element: the controller focus while it is up (so the pad's buttons come here and the character
-- does not move), and the pointer's picture. It must never be under the pointer's tip: a top-level element's
-- isPointOver (and so every button's isMouseOver, which hover and clicks rely on) answers false whenever a higher
-- top-level element covers the point, whether or not that element takes mouse events. So it is 1x1, kept just past
-- the tip, and draws the picture back at the tip (top-level elements are not clipped).
local PointerUI = ISUIElement:derive("ViewpointSplitPointerUI")
local PAST_TIP = 4

function PointerUI:new()
    local o = ISUIElement.new(self, 0, 0, 1, 1)
    o.disableJoypadNavigation = true
    return o
end

function PointerUI:prerender()
    self:bringToTop()
    M.step()
    if active then
        self:setX(active.x + PAST_TIP)
        self:setY(active.y + PAST_TIP)
    end
end

function PointerUI:render()
    if not active then return end
    if cursor == nil then cursor = getTexture("media/ui/cursor_white.png") end
    if cursor then self:drawTexture(cursor, -PAST_TIP - 1, -PAST_TIP - 1, 1, 1, 1, 1) end
end

function PointerUI:onJoypadDown(button, joypadData)
    if button == Joypad.BButton then
        M.stop(true)
    elseif button == Joypad.Back then
        M.stop(false)
    end
end

function PointerUI:onJoypadDirUp() local p = api(); if p then pcall(p.scroll, 1) end end
function PointerUI:onJoypadDirDown() local p = api(); if p then pcall(p.scroll, -1) end end
function PointerUI:onJoypadDirLeft() end
function PointerUI:onJoypadDirRight() end

local function closeWindow(window)
    -- A modal's close is ISPanel's, which only hides it: unanswered, left in the UI, its focus and game speed never
    -- restored. Answer it the way its No (else OK, else Yes) button would; onClick destroys it and calls back.
    if derives(window, ISModalDialog, ISModalRichText) and type(window.onClick) == "function" then
        local button = window.no or window.ok or window.yes
        if button and pcall(window.onClick, window, button) then return end
        if type(window.destroy) == "function" and pcall(window.destroy, window) then return end
    end
    if type(window.close) == "function" and pcall(window.close, window) then return end
    if type(window.destroy) == "function" and pcall(window.destroy, window) then return end
    pcall(function()
        window:setVisible(false)
        window:removeFromUIManager()
    end)
end

function M.start(playerNum, window)
    local p = api()
    local joypadData = JoypadState.players[playerNum + 1]
    if not p or not joypadData or active then return false end
    local ui = PointerUI:new()
    ui:initialise()
    ui:instantiate()
    ui:setWantMouseEvents(false)
    ui:addToUIManager()
    ui:setAlwaysOnTop(true)
    local x, y = getCore():getScreenWidth() / 2, getCore():getScreenHeight() / 2
    if window then
        x = window:getAbsoluteX() + window:getWidth() / 2
        y = window:getAbsoluteY() + window:getHeight() / 2
    end
    active = { playerNum = playerNum, joypadId = joypadData.id, window = window, x = x, y = y,
               lastMs = getTimestampMs(), startedMs = getTimestampMs(), ui = ui, holding = false, rightHolding = false }
    print("[ViewpointSplit] controller pointer up for player " .. (playerNum + 1) .. " on "
        .. tostring(window and (window.Type or window.title) or "no window"))
    setJoypadFocus(playerNum, ui)
    local playerObj = getSpecificPlayer(playerNum)
    if playerObj then playerObj:setIgnoreMovement(true) end
    pcall(p.holdFreeCursor, true)
    pcall(p.set, x, y, false, false)
    return true
end

function M.stop(closing)
    if not active then return end
    local a = active
    active = nil
    local p = api()
    if p then
        pcall(p.off)
        pcall(p.holdFreeCursor, false)
    end
    if closing and a.window then closeWindow(a.window) end
    if getFocusForPlayer(a.playerNum) == a.ui then setJoypadFocus(a.playerNum, nil) end
    a.ui:removeFromUIManager()
    local playerObj = getSpecificPlayer(a.playerNum)
    if playerObj then playerObj:setIgnoreMovement(false) end
end

-- Each frame while up: follow the stick, hold the left button while A is held, and put the pointer away when its
-- window has gone or the player has left the controller.
function M.step()
    local a = active
    if not a then return end
    local joypadData = JoypadState.players[a.playerNum + 1]
    local now = getTimestampMs()
    -- The Back-button wheel clears the focus as it closes, after its slice ran: take it back for a moment.
    if getFocusForPlayer(a.playerNum) == nil and now - a.startedMs < 500 then setJoypadFocus(a.playerNum, a.ui) end
    if not joypadData or joypadData.id ~= a.joypadId or not getSpecificPlayer(a.playerNum)
            or (a.window and not shown(a.window)) or getFocusForPlayer(a.playerNum) ~= a.ui then
        M.stop(false)
        return
    end
    local dt = math.min(0.1, math.max(0, (now - a.lastMs) / 1000))
    a.lastMs = now
    local ax, ay = getJoypadMovementAxisX(a.joypadId), getJoypadMovementAxisY(a.joypadId)
    local length = math.sqrt(ax * ax + ay * ay)
    if length > DEADZONE then
        local scale = ((length - DEADZONE) / (1 - DEADZONE)) ^ 2 / length
        local speed = SPEED * getCore():getScreenHeight() * dt
        a.x = math.max(0, math.min(getCore():getScreenWidth() - 1, a.x + ax * scale * speed))
        a.y = math.max(0, math.min(getCore():getScreenHeight() - 1, a.y + ay * scale * speed))
    end
    -- A click no window takes goes on to the game world as player 1's click on whatever is under it, so a button only
    -- goes down over a window; a drag started on one keeps holding wherever it goes. A = left, X = right.
    a.holding = M.held(a.holding, JoypadButton.A:isDown(a.joypadId), a)
    a.rightHolding = M.held(a.rightHolding, JoypadButton.X:isDown(a.joypadId), a)
    local p = api()
    if p then pcall(p.set, a.x, a.y, a.holding == true, a.rightHolding == true) end
end

function M.held(was, down, a)
    if not down then return false end
    if was then return true end
    return M.overUI(a.x, a.y, a.ui)
end

function M.overUI(x, y, own)
    local ui = UIManager.getUI()
    for i = ui:size() - 1, 0, -1 do
        local ok, over = pcall(function()
            local element = ui:get(i)
            local t = element.getTable and element:getTable() or nil
            return t ~= own and element:isVisible() and element:isPointOver(x, y)
        end)
        if ok and over then return true end
    end
    return false
end

-- Which controller player opens a window: the one who pressed a button just before it showed.
local function wrapPresses()
    local press = JoypadControllerData.onPressButton
    function JoypadControllerData:onPressButton(button)
        local joypadData = self.joypad
        if joypadData and joypadData.player ~= nil then
            lastPress.player = joypadData.player
            lastPress.at = getTimestampMs()
        end
        return press(self, button)
    end
end

local function scan()
    if active then return end
    local now = getTimestampMs()
    local visible = {}
    for _, window in ipairs(mouseOnlyWindows()) do
        visible[window] = true
        local first = seen[window]
        if first == nil then
            seen[window] = now
            first = now
            -- Decided once, as it shows: a press after it (the other player playing on) must not claim it.
            local p, since = lastPress.player, now - lastPress.at
            opener[window] = p ~= nil and since >= 0 and since <= PRESS_MS and belongsTo(window, p) and p or false
        end
        local p = opener[window]
        if first ~= false and now - first >= GRACE_MS and p ~= false and p ~= nil and JoypadState.players[p + 1]
                and getFocusForPlayer(p) == nil then
            seen[window] = false   -- offered once; the wheel's "Pointer" brings it back
            M.start(p, window)
            return
        elseif first ~= false and now - first >= GRACE_MS then
            seen[window] = false
        end
    end
    for window in pairs(seen) do
        if not visible[window] then seen[window] = nil; opener[window] = nil end
    end
end

-- Back-button wheel: "Pointer" while a mouse-only window is open.
local function wrapWheel()
    local add = ISBackButtonWheel.addCommands
    function ISBackButtonWheel:addCommands()
        add(self)
        if active or not api() then return end
        local playerNum = self.playerNum
        local windows = mouseOnlyWindows()
        local top = nil
        for i = #windows, 1, -1 do
            if belongsTo(windows[i], playerNum) then top = windows[i]; break end
        end
        if not top then return end
        self:addSlice("Pointer", getTexture("media/ui/cursor_white.png"), function()
            M.start(playerNum, top)
        end)
    end
end

local function install()
    if M.installed or not JoypadControllerData or not ISBackButtonWheel then return end
    M.installed = true
    wrapPresses()
    wrapWheel()
    Events.OnTick.Add(scan)
end

Events.OnGameStart.Add(install)

-- Lua starts over (quit to the menu, a new save) without M.stop having run: the Java side keeps its pointer. Let go.
do
    local p = api()
    if p then
        pcall(p.off)
        pcall(p.holdFreeCursor, false)
    end
end
