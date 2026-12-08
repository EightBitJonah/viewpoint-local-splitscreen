-- The row of bag icons in the header of Viewpoint's inventory panel ("put into": main inventory, worn bags, holsters,
-- bandoliers, key rings, and the mannequin for "equipped") fits its header in split-screen (2026-11-18, user: "the
-- player inventory icons ... spill over if there's too many").
--
-- Why: ViewpointInvGrid:switcher (Viewpoint_InvGrid.lua) draws one icon per container at a fixed size
-- (m.title - 4), right to left from the panel's right edge, with no limit. The panel's title ("Inventory", Medium font)
-- sits at the left. A split-screen side panel is about a third of half the window (InvLook SIDE = 0.32), so a character
-- with several holsters, a bandolier and key rings runs the row over the title and past the panel's left edge.
--
-- Fix: in split-screen, before Viewpoint's switcher runs, count its icons (same rule as Viewpoint: every section that
-- is not a bag-in-a-bag or the equipped list, key rings last, plus the mannequin) and, if they would not fit between the
-- title and the right edge, run it with a smaller icon size: a stand-in metrics table whose `title` is the fitting
-- size + 4 (switcher reads only m.title and m.pad), and self.y moved down by half the difference so the smaller icons
-- stay centred in the header. The switcher records the click and controller targets (self.switch, self.equippedRect)
-- from those same numbers, so they match what is drawn. Both are put back right after, also on an error.
-- One player: Viewpoint's own row. Player 2's screen uses her Lua copy's ViewpointInvGrid2 (renamed by
-- ViewpointSplit_Inventory.lua).

local GRIDS = { "ViewpointInvGrid", "ViewpointInvGrid2" }
local GAP = 2          -- Viewpoint's space between icons
local SMALLEST = 12    -- never smaller than this; past it the row may still reach the title

local function log(text)
    print("[ViewpointSplit] inventory bag row: " .. text)
end

local function split()
    return getNumActivePlayers() > 1
end

-- How many icons Viewpoint's switcher will draw, by its own two passes (sections that are not a key ring, a bag in a
-- bag or the equipped list; then every key ring, wherever it sits), plus the mannequin.
local function iconCount(grid)
    local n = 1
    for _, s in ipairs(grid.sections or {}) do
        if s.keyRing or (not s.bag and not s.equipped) then n = n + 1 end
    end
    return n
end

-- The icon size that fits the room left of the right edge and right of the title, or nil if Viewpoint's fits.
local function fittingSize(grid)
    local m = grid.m
    if not m or not m.title or not m.pad then return nil end
    local size = m.title - 4
    local titleW = getTextManager():MeasureStringX(UIFont.Medium, tostring(grid.title or ""))
    local room = grid.w - m.pad * 3 - titleW
    local n = iconCount(grid)
    if n * (size + GAP) <= room then return nil end
    return math.max(SMALLEST, math.floor(room / n) - GAP)
end

local function patch(G)
    if not (G and G.switcher) or G.splitBagRow then return false end
    G.splitBagRow = true
    local switcher = G.switcher
    function G:switcher(ui, view)
        local size = split() and fittingSize(self)
        if not size then return switcher(self, ui, view) end
        local m, y = self.m, self.y
        self.m = setmetatable({ title = size + 4 }, { __index = m })
        self.y = y + math.floor((m.title - (size + 4)) / 2)
        local ok, err = pcall(switcher, self, ui, view)
        self.m, self.y = m, y
        if not ok then error(err, 0) end
    end
    return true
end

local function install()
    local g = getfenv(log)
    for _, name in ipairs(GRIDS) do
        if patch(g[name]) then log(name .. ": icons shrink to fit in split-screen") end
    end
end

-- Player 1's grid exists at load; player 2's copy (ViewpointSplit_Inventory.lua) is in place by OnGameStart.
install()
Events.OnGameStart.Add(install)
