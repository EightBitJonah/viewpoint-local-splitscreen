-- Less on-screen clutter in split-screen (2026-11-04, asked for after the first two-player test on Viewpoint 0.1.7):
--
-- 1. The sidebar icons. Viewpoint_Sidebar.lua hides sidebar parts by Viewpoint's own settings (Viewpoint settings,
--    Sidebar), but only for player 1: it checks getPlayerNum() ~= 0 and getPlayerData(0). Like the inventory screen
--    (ViewpointSplit_Inventory.lua), player 2 gets a copy of that file with those two spots set to player 2, so her
--    sidebar follows the same settings. The copy's ISEquippedItem wraps chain onto player 1's and each acts only for its
--    own player. If Viewpoint's file changes so the two spots aren't found, the copy is skipped and logged.
--

local MOD, FILE = "Viewpoint", "media/lua/client/Viewpoint_Sidebar.lua"

local function log(text)
    print("[ViewpointSplit] clutter: " .. text)
end

-- 1. Sidebar copy for player 2 ------------------------------------------------------------------------------------

local SPOTS = {
    { from = "getPlayerNum() ~= 0", to = "getPlayerNum() ~= 1" },
    { from = "getPlayerData(0)", to = "getPlayerData(1)" },
}

local function plain(text)
    return (text:gsub("[%^%$%(%)%%%.%[%]%*%+%-%?]", "%%%0"))
end

local function readFile()
    local reader = getModFileReader(MOD, FILE, false)
    if not reader then return nil end
    local lines = {}
    local line = reader:readLine()
    while line ~= nil do
        lines[#lines + 1] = line
        line = reader:readLine()
    end
    reader:close()
    return table.concat(lines, "\n")
end

local sidebarDone = false

local function sidebarCopy()
    if sidebarDone then return end
    sidebarDone = true
    local text = readFile()
    if not text then return log("sidebar copy off: " .. FILE .. " not found") end
    for _, spot in ipairs(SPOTS) do
        local n
        text, n = text:gsub(plain(spot.from), spot.to)
        if n ~= 1 then return log("sidebar copy off: '" .. spot.from .. "' found " .. n .. " times, expected 1") end
    end
    local chunk, err = loadstring(text, "Viewpoint_Sidebar.lua (player 2's copy)")
    if not chunk then return log("sidebar copy off: does not compile: " .. tostring(err)) end
    local ok, runErr = pcall(chunk)
    if not ok then return log("sidebar copy off: " .. tostring(runErr)) end
    log("player 2's sidebar follows Viewpoint's sidebar settings")
end

-- The sidebar copy registers its own OnGameStart, so it must run before the game starts.
sidebarCopy()
