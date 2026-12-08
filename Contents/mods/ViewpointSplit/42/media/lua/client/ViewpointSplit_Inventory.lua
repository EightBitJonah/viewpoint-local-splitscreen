-- Viewpoint 0.1.7's inventory screen (Viewpoint_Inventory.lua and the Viewpoint_Inv*.lua files it requires) serves
-- player 1 only: each file has "local PLAYER = 0", its globals exist once, and the screen covers the whole window.
-- Viewpoint_Loot.lua, which Java calls by name to take, place and select, talks to that one screen too.
--
-- 1. Player 2 gets her own copy of those files. At boot they are read from Viewpoint's folder and run a second time with:
--      - PLAYER = 1, and getSpecificPlayer(0) / getPlayerContextMenu(0) / ... (PER_PLAYER) as (1);
--      - every global they define renamed with a "2" (ViewpointInventory -> ViewpointInventory2, which player 2's Java
--        copy of Viewpoint calls; ViewpointLoot -> ViewpointLoot2, likewise; ViewpointInvScreen -> ViewpointInvScreen2;
--        ...). The set comes from the files;
--      - the requires between them dropped (the copy runs in require order here instead);
--      - "Viewpoint" (the Java side) reached through ViewpointSplitInv.java: Loot goes to player 2's Java copy
--        (ViewpointSplit.Loot), the rest (settings, pad glyphs) to Viewpoint's.
--    Lines stay 1:1, so an error in the copy names the same line as in Viewpoint's file.
--    The copy's ISButtonPrompt and sidebar wraps check PLAYER like the originals, so each acts for its own player and
--    passes the other's presses on.
-- 2. In split-screen, both screens (player 1's too) fill their player's part of the window, not all of it, and give
--    up side-panel columns until the tab bar fits the centre. With one player nothing changes.

ViewpointSplitInv = ViewpointSplitInv or {}
local M = ViewpointSplitInv

local MOD = "Viewpoint"
local DIR = "media/lua/client/"
local ROOTS = { "Viewpoint_Inventory", "Viewpoint_Loot" } -- the copy: these and the screen files they require
local FILES = "Viewpoint_Inv" -- requires of the screen that belong to it (the rest are shared, as loaded)
local GLOBALS = "Viewpoint" -- globals of the screen that the copy renames (the bare "Viewpoint" is the Java side)
local COPY = 1 -- the copy's player
local SUFFIX = "2"

-- What the copy's "Viewpoint" means. Viewpoint.Loot only reaches player 1's Java copy (its openScreen asks player 1's
-- InventoryScreen), so player 2's goes to ViewpointSplit.Loot; if that is missing her Y press opens the vanilla windows.
M.java = setmetatable({}, { __index = function(_, key)
    if key == "Loot" then return ViewpointSplit and ViewpointSplit.Loot end
    return Viewpoint and Viewpoint[key]
end })

local function log(text)
    print("[ViewpointSplit] inventory: " .. text)
end

local function requireOf(line)
    return line:match("^%s*require%s*%(?%s*[\"']([^\"']+)[\"']%s*%)?%s*;?%s*$")
end

local function belongs(module)
    if module:sub(1, #FILES) == FILES then return true end
    for _, root in ipairs(ROOTS) do
        if module == root then return true end
    end
    return false
end

local function readLines(name)
    local reader = getModFileReader(MOD, DIR .. name .. ".lua", false)
    if not reader then return nil end
    local lines = {}
    local line = reader:readLine()
    while line ~= nil do
        lines[#lines + 1] = line
        line = reader:readLine()
    end
    reader:close()
    return lines
end

-- The copied files in require order (each after what it requires), from ROOTS. nil if one is missing.
local function gather(read)
    local files, order, seen = {}, {}, {}
    local function visit(name)
        if seen[name] then return true end
        seen[name] = true
        local lines = read(name)
        if not lines then
            log("copy off: " .. DIR .. name .. ".lua not found in " .. MOD)
            return false
        end
        files[name] = lines
        for _, line in ipairs(lines) do
            local module = requireOf(line)
            if module and belongs(module) and not visit(module) then return false end
        end
        order[#order + 1] = name
        return true
    end
    for _, root in ipairs(ROOTS) do
        if not visit(root) then return nil end
    end
    return files, order
end

-- Globals a file defines at the top level: "Name = ..." or "function Name(" at the start of a line.
local function defines(lines, into, others)
    for _, line in ipairs(lines) do
        local name = line:match("^([%a_][%w_]*)%s*=")
        if name and line:match("^[%a_][%w_]*%s*==") then name = nil end
        name = name or line:match("^function%s+([%a_][%w_]*)%s*%(")
        if name and name ~= GLOBALS and name:sub(1, #GLOBALS) == GLOBALS then
            into[name] = name .. SUFFIX
        elseif name then
            others[name] = true
        end
    end
end

-- The game's per-player getters that take a player number (also read by tools/inv_copy.lua's leftover check).
local PER_PLAYER = { "getSpecificPlayer", "getPlayerContextMenu", "getPlayerInventory", "getPlayerLoot", "getPlayerData",
    "getPlayerHotbar", "getPlayerRadialMenu" }
M.PER_PLAYER = PER_PLAYER

local function copyLine(line, renames, count)
    local module = requireOf(line)
    if module and belongs(module) then return "" end
    local head, rest = line:match("^(%s*local%s+PLAYER%s*=%s*)0(.*)$")
    if head and not rest:match("^[%w_%.]") then
        line = head .. COPY .. rest
        count.player = count.player + 1
    end
    -- A per-player getter asked for player 1 by number, outside PLAYER (0.1.7 final: Viewpoint_InvDetails reads the
    -- junk list with getSpecificPlayer(0); Viewpoint_InvGrid's header keeps the chosen section lit while
    -- getPlayerContextMenu(0) is up, which in her copy lit her header for player 1's menus, 2026-11-18).
    for _, getter in ipairs(PER_PLAYER) do
        line = line:gsub(getter .. "(%s*)%(%s*0%s*%)", getter .. "%1(" .. COPY .. ")")
    end
    return (line:gsub("[%a_][%w_]*", function(word) return renames[word] end))
end

-- The copy's source: { order = {names}, text = {name = source}, renames = {old = new}, others = {names}, player = n }.
-- read(name) returns a file's lines (or nil); in game it reads Viewpoint's folder. No game state is touched.
function M.build(read)
    local files, order = gather(read or readLines)
    if not files then return nil end
    local renames, others = {}, {}
    for _, name in ipairs(order) do defines(files[name], renames, others) end
    renames[GLOBALS] = "ViewpointSplitInv.java"
    local count = { player = 0 }
    local text = {}
    for _, name in ipairs(order) do
        local out = {}
        for i, line in ipairs(files[name]) do out[i] = copyLine(line, renames, count) end
        text[name] = table.concat(out, "\n")
    end
    local otherList = {}
    for name in pairs(others) do otherList[#otherList + 1] = name end
    return { order = order, text = text, renames = renames, others = otherList, player = count.player }
end

-- Screen area ------------------------------------------------------------------------------------------------------

local function area(player)
    if getNumActivePlayers() > 1 then
        return getPlayerScreenLeft(player), getPlayerScreenTop(player), getPlayerScreenWidth(player),
            getPlayerScreenHeight(player)
    end
    local core = getCore()
    return 0, 0, core:getScreenWidth(), core:getScreenHeight()
end

-- getCore() for a screen's own code: the "screen" is its player's part of the window. Other calls go to the real one.
local function coreFor(player)
    local core = {}
    function core.getScreenWidth()
        local _, _, w = area(player)
        return w
    end
    function core.getScreenHeight()
        local _, _, _, h = area(player)
        return h
    end
    setmetatable(core, { __index = function(_, key)
        return function(_, ...)
            local real = getCore()
            return real[key](real, ...)
        end
    end })
    return function() return core end
end

-- Viewpoint's Screen:new and Screen:prerender size the screen from getCore():getScreenWidth()/Height(). They get an
-- environment where getCore is coreFor(player); every other global still comes from their own environment.
local function sizeToPlayer(Screen, player)
    local getCoreFor = coreFor(player)
    for _, key in ipairs({ "new", "prerender" }) do
        local fn = Screen[key]
        local ok, err = pcall(function()
            local env = setmetatable({ getCore = getCoreFor }, { __index = getfenv(fn) })
            setfenv(fn, env)
        end)
        if not ok then log("screen " .. key .. " keeps the whole window: " .. tostring(err)) end
    end
end

-- Tooltips are top-level: Viewpoint places them at the pad pointer in the screen's own coordinates, which are the
-- window's only while the screen sits at 0,0.
local function shiftTip(screen, tip)
    local p = screen.pointer
    if not (tip and p) then return end
    local ax, ay = screen:getAbsoluteX(), screen:getAbsoluteY()
    if ax == 0 and ay == 0 then return end
    tip:setX(ax + p.x + 24)
    tip:setY(ay + p.y + 24)
end

-- Screen:arrange gives each side panel as many tile columns as fit in 31% of the width (math.min(12, ...)), and the
-- centre gets the rest. In a part of the window that is narrower than the window (half of it, side by side) the
-- centre is narrower than the tab bar, which then spills over the side panels (and is hit first). There, arrange
-- runs with that column count capped, one less each time, until the tab bar fits. On the full window it runs as is.
local function narrowLayout(Screen)
    local arrange = Screen.arrange
    local cap, cells = nil, nil
    local proxy = setmetatable({
        min = function(a, b, ...)
            local r = math.min(a, b, ...)
            if a == 12 then
                if cap and r > cap then r = cap end
                cells = r
            end
            return r
        end,
    }, { __index = math })
    local ok, err = pcall(function()
        setfenv(arrange, setmetatable({ math = proxy }, { __index = getfenv(arrange) }))
    end)
    if not ok then
        log("screen arrange keeps its column count: " .. tostring(err))
        return
    end
    local function spills(self)
        local b, c = self.tabs and self.tabs.buttons, self.centre
        if not (b and b[1] and c) then return false end
        local last = b[#b]
        return b[1].x < c.x or last.x + last.w > c.x + c.w
    end
    function Screen:arrange()
        cap, cells = nil, nil
        arrange(self)
        if self.width >= getCore():getScreenWidth() then return end
        while cells and cells > 1 and spills(self) do
            cap = cells - 1
            arrange(self)
        end
        cap = nil
    end
end

-- Fit one copy's screen into its player's part of the window.
local function fit(Screen, TabInfo, player)
    if not Screen or Screen.splitFitted then return end
    Screen.splitFitted = true
    sizeToPlayer(Screen, player)

    local prerender = Screen.prerender
    function Screen:prerender()
        local x, y = area(player)
        if self:getX() ~= x then self:setX(x) end
        if self:getY() ~= y then self:setY(y) end
        return prerender(self)
    end

    local tooltip = Screen.tooltip
    function Screen:tooltip(item, weight)
        tooltip(self, item, weight)
        if self.tipShown then shiftTip(self, self.tip) end
    end

    local noteTip = Screen.noteTip
    function Screen:noteTip(note)
        noteTip(self, note)
        if self.noteShown then shiftTip(self, self.note) end
    end

    -- Screen:refresh takes ISInventoryPage.renderDirty (one flag for everyone) and clears it, so the other player's
    -- screen would miss the change until its next timed restack. Every screen that sees it set marks it for all.
    local refresh = Screen.refresh
    function Screen:refresh(p)
        if ISInventoryPage.renderDirty or p:isInvPageDirty() then M.dirtyCount = (M.dirtyCount or 0) + 1 end
        if self.dirtySeen ~= M.dirtyCount then
            self.dirtySeen = M.dirtyCount
            self.dirty = true
        end
        return refresh(self, p)
    end

    narrowLayout(Screen)

    -- The keyboard is player 1's. A screen that wants key events consumes Escape (UIManager hands keys to the top
    -- visible one), so player 2's would close itself and keep player 1's pause menu shut.
    if player ~= 0 then
        local show = Screen.show
        Screen.show = function(...)
            local shown = show(...)
            if Screen.instance then Screen.instance:setWantKeyEvents(false) end
            return shown
        end
    end

    -- The hair and beard menus anchor at the row's rectangle, in the screen's coordinates; give them the window's.
    if TabInfo and type(TabInfo.click) == "function" then
        local click = TabInfo.click
        function TabInfo:click(h)
            local s = Screen.instance
            local r = h and h.rect
            if s and r then
                local ax, ay = s:getAbsoluteX(), s:getAbsoluteY()
                if ax ~= 0 or ay ~= 0 then
                    local moved = {}
                    for k, v in pairs(h) do moved[k] = v end
                    moved.rect = { x = r.x + ax, y = r.y + ay, w = r.w, h = r.h }
                    h = moved
                end
            end
            return click(self, h)
        end
    end
end

-- Install ----------------------------------------------------------------------------------------------------------

local function loadCopy()
    local copy = M.build()
    if not copy then return false end
    if #copy.others > 0 then
        log("copy shares these top-level globals with player 1's screen: " .. table.concat(copy.others, ", "))
    end
    local chunks = {}
    for _, name in ipairs(copy.order) do
        local chunk, err = loadstring(copy.text[name], name .. ".lua (player 2's copy)")
        if not chunk then
            log("copy off: " .. name .. ".lua does not compile: " .. tostring(err))
            return false
        end
        chunks[#chunks + 1] = { name = name, run = chunk }
    end
    for _, c in ipairs(chunks) do
        local ok, err = pcall(c.run)
        if not ok then
            log("copy off: " .. c.name .. ".lua failed: " .. tostring(err))
            return false
        end
    end
    log("player 2's copy loaded: " .. #copy.order .. " files, PLAYER set in " .. copy.player)
    return copy.renames
end

local install

-- A global of the copy by its player 1 name (the copy's names exist only once it has run).
local function copied(renames, name)
    local renamed = renames[name]
    return renamed and getfenv(install)[renamed]
end

function install()
    -- ViewpointInventory is defined last, after Viewpoint_Inventory.lua has required the rest of the screen.
    if not (ViewpointInventory and ViewpointInvScreen) or M.installed then return end
    M.installed = true
    fit(ViewpointInvScreen, ViewpointInvTabInfo, 0)
    local ok, renames = pcall(loadCopy)
    if not ok then log("copy off: " .. tostring(renames)) end
    if ok and renames then
        fit(copied(renames, "ViewpointInvScreen"), copied(renames, "ViewpointInvTabInfo"), COPY)
        M.ready = copied(renames, "ViewpointInventory") ~= nil and copied(renames, "ViewpointLoot") ~= nil
    end
end

install()
Events.OnGameBoot.Add(install)
Events.OnGameStart.Add(install)
