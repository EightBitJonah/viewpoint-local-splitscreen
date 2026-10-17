-- Bandits reads the right-clicked square (ISWorldObjectContextMenu.fetchVars.clickedSquare) at the top of its
-- world-menu hook and indexes it without a check. Viewpoint finds what the aimed-at object can do by building that
-- menu off screen for the object, where the game leaves that square empty, so Bandits threw
-- "attempted index: getZombie of non-table" every time either player looked at something. While the square is empty,
-- give Bandits the menu object's own square (what a click on it would have set), then put it back.

local installed = false

local function install()
    if installed or not BanditMenu or not BanditMenu.WorldContextMenuPre then return end
    installed = true
    local pre = BanditMenu.WorldContextMenuPre

    local function guarded(playerID, context, worldobjects, test)
        local fetch = ISWorldObjectContextMenu and ISWorldObjectContextMenu.fetchVars
        if not fetch or fetch.clickedSquare then return pre(playerID, context, worldobjects, test) end
        local first = worldobjects and worldobjects[1]
        local sq = first and instanceof(first, "IsoObject") and first:getSquare()
        if not sq then return end
        fetch.clickedSquare = sq
        local ok, err = pcall(pre, playerID, context, worldobjects, test)
        fetch.clickedSquare = nil
        if not ok then error(err) end
    end

    Events.OnPreFillWorldObjectContextMenu.Remove(pre)
    Events.OnPreFillWorldObjectContextMenu.Add(guarded)
end

Events.OnGameStart.Add(install)
