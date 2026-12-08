-- The bag icons in the header of Viewpoint's inventory screen ("put into": main inventory, a worn duffle bag, the key
-- ring) for players on a controller (2026-11-17, user: "the button pushes on the actual icons, like the duffle bag,
-- don't seem to work"; both players, both on controllers).
--
-- Why they did nothing: Viewpoint's Screen:chooseInto (Viewpoint_InvInput.lua) selects the bag in the game's own,
-- hidden inventory page with page:selectContainer(button). That plays the container sound, sets the page's container,
-- and calls page:refreshBackpacks(). For a player on a controller, refreshBackpacks then puts the page back on
-- self.backpacks[self.backpackChoice], the controller's own index into the bag list (ISInventoryPage.lua, the
-- "backpackChoice ~= nil and playerObj:getJoypadBind() ~= -1" branch), which the press never moved. So the choice was
-- undone at once, and Viewpoint's screen, which reads the page's container back every refresh (Screen:refresh:
-- self.into = page.inventory), kept the old bag lit. A mouse player has no backpackChoice and was never affected.
--
-- Fix: before Viewpoint's chooseInto, set the page's backpackChoice to the chosen bag's index, as the game's own
-- controller selection does (ISInventoryPage.lua, "self.backpackChoice = index"). Then refreshBackpacks keeps it.
--
-- Split-screen only, by the rule that one player sees plain Viewpoint. The same bug is in plain Viewpoint for a single
-- player on a controller; dropping the split() check below would fix it there too.

local SCREENS = { { screen = "ViewpointInvScreen", player = 0 }, { screen = "ViewpointInvScreen2", player = 1 } }

local function log(text)
    print("[ViewpointSplit] inventory bags: " .. text)
end

local function split()
    return getNumActivePlayers() > 1
end

local function patch(Screen, playerNum)
    if not (Screen and Screen.chooseInto) or Screen.splitBags then return false end
    Screen.splitBags = true
    local chooseInto = Screen.chooseInto
    function Screen:chooseInto(container)
        local page = split() and getPlayerInventory(playerNum)
        if page and page.backpackChoice ~= nil then
            for i, button in ipairs(page.backpacks or {}) do
                if button.inventory == container then
                    page.backpackChoice = i
                    break
                end
            end
        end
        return chooseInto(self, container)
    end
    return true
end

local function install()
    local g = getfenv(log)
    for _, s in ipairs(SCREENS) do
        if patch(g[s.screen], s.player) then log(s.screen .. ": a controller's bag choice sticks") end
    end
end

-- Player 1's screen exists at load; player 2's copy (ViewpointSplit_Inventory.lua) is in place by OnGameStart.
install()
Events.OnGameStart.Add(install)
