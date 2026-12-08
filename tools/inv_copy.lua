-- Builds player 2's copy of Viewpoint's inventory screen offline, with the same code the game runs
-- (ViewpointSplitInv.build in media/lua/client/ViewpointSplit_Inventory.lua), and writes it out for tools/lua_audit.py.
--   lua5.4 tools/inv_copy.lua <Viewpoint's media/lua/client> <ViewpointSplit_Inventory.lua> <out dir>
-- Fails when the copy can't be built or compiled, or when it still has a PLAYER = 0 (or fewer PLAYER = 1 than the
-- originals had PLAYER = 0), a getSpecificPlayer(0), a require of a copied file, a read or write of a player 1 global,
-- or a read of any Viewpoint* global other than its own (…2) ones and our ViewpointSplitInv; or when a function player
-- 2's Java copy calls is missing.
local VP, OUR, OUT = arg[1], arg[2], arg[3]
Events = setmetatable({}, { __index = function() return { Add = function() end } end })

local function read(name)
    local f = io.open(VP .. "/" .. name .. ".lua")
    if not f then return nil end
    local lines = {}
    for l in f:lines() do lines[#lines + 1] = l end
    f:close()
    return lines
end

dofile(OUR)
local copy = ViewpointSplitInv.build(read)
if not copy then
    print("FAIL  no copy: Viewpoint_Inventory.lua or a screen file it requires is missing")
    os.exit(1)
end
local bad = 0
local function fail(text)
    print("FAIL  " .. text)
    bad = bad + 1
end

local zeros = 0
for _, name in ipairs(copy.order) do
    for _, line in ipairs(read(name)) do
        if line:match("^%s*local%s+PLAYER%s*=%s*0") then zeros = zeros + 1 end
    end
end
if zeros ~= copy.player then fail(zeros .. " files have local PLAYER = 0 but " .. copy.player .. " were set to 1") end

local renamed = {}
for old, new in pairs(copy.renames) do
    if old ~= "Viewpoint" then renamed[#renamed + 1] = old .. " -> " .. new end
end
table.sort(renamed)
print(#copy.order .. " files in require order: " .. table.concat(copy.order, " "))
print("PLAYER = 1 in " .. copy.player .. " files")
print("renamed: " .. table.concat(renamed, ", "))
if #copy.others > 0 then print("shared (not renamed): " .. table.concat(copy.others, ", ")) end
if not copy.renames.ViewpointInventory then fail("ViewpointInventory is not renamed: player 2's Java copy calls ViewpointInventory2") end

for _, name in ipairs(copy.order) do
    local text = copy.text[name]
    local path = OUT .. "/" .. name .. ".lua"
    local f = assert(io.open(path, "w"))
    f:write(text, "\n")
    f:close()
    local ok, err = load(text, name)
    if not ok then fail(name .. ": does not compile: " .. err) end
    for line in (text .. "\n"):gmatch("([^\n]*)\n") do
        if line:match("^%s*local%s+PLAYER%s*=%s*0") then fail(name .. ": still has " .. line) end
        local module = line:match("require%s*%(?%s*[\"'](Viewpoint_[%w_]*)")
        if module and copy.text[module] then fail(name .. ": still requires " .. module) end
        for _, getter in ipairs(ViewpointSplitInv.PER_PLAYER or { "getSpecificPlayer" }) do
            if line:match(getter .. "%s*%(%s*0%s*%)") then fail(name .. ": " .. line) end
        end
    end
    local listing = io.popen("luac5.4 -l -p '" .. path .. "'"):read("a")
    for op, global in listing:gmatch("(%u+TABUP)[^\n]-; _ENV \"([%w_]+)\"") do
        if copy.renames[global] then
            fail(name .. ": " .. op .. " of player 1's " .. global)
        elseif global:match("^Viewpoint") and global ~= "ViewpointSplitInv" and not global:match("2$") then
            fail(name .. ": " .. op .. " of " .. global .. ", which player 2's copy would share with player 1")
        end
    end
    -- The copy finds the screen's globals by their top-level definitions; one set anywhere else would be shared.
    local original = io.popen("luac5.4 -l -p '" .. VP .. "/" .. name .. ".lua'"):read("a")
    for global in original:gmatch("SETTABUP[^\n]-; _ENV \"([%w_]+)\"") do
        if not copy.renames[global] then fail(name .. ": sets global " .. global .. ", which the copy does not rename") end
    end
end

-- The functions player 2's Java copy calls by name.
local calls = {
    Viewpoint_Inventory = { "ViewpointInventory2", "open", "close", "up", "tab", "release" },
    Viewpoint_Loot = { "ViewpointLoot2", "explore", "take", "place", "takeAll", "select" },
}
for file, want in pairs(calls) do
    local text = copy.text[file] or ""
    for i = 2, #want do
        if not text:match("function " .. want[1] .. "%." .. want[i] .. "%(") then fail(want[1] .. "." .. want[i] .. " missing") end
    end
end
print(bad == 0 and "inventory copy: ok" or ("inventory copy: " .. bad .. " problems"))
os.exit(bad == 0 and 0 or 1)
