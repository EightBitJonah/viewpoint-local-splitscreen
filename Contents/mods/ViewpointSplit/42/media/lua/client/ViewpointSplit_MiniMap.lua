-- Game bug, splitscreen minimap: once dragged, the minimap keeps that spot (userPosition) whatever happens to the
-- player's part of the screen. Going from fullscreen to splitscreen or back left it in the middle or squashed into a
-- corner, and only a mouse could drag it back; layout.ini then carried that spot into the next session.
-- A dragged spot now belongs to the screen area it was dragged in: when the player's area changes (a player joins
-- or leaves), or a saved spot was made in a different area, the minimap docks to its corner again.

local function slice(playerNum)
    return getPlayerScreenLeft(playerNum) .. "," .. getPlayerScreenTop(playerNum) .. ","
        .. getPlayerScreenWidth(playerNum) .. "," .. getPlayerScreenHeight(playerNum)
end

local function install()
    if not ISMiniMapOuter or ISMiniMapOuter.splitDock then return end
    ISMiniMapOuter.splitDock = true
    local setPosition = ISMiniMapOuter.setPosition
    local save = ISMiniMapOuter.SaveLayout
    local restore = ISMiniMapOuter.RestoreLayout

    function ISMiniMapOuter:setPosition()
        local now = slice(self.playerNum)
        if self.splitSlice and self.splitSlice ~= now then
            self.userPosition = false
        end
        self.splitSlice = now
        return setPosition(self)
    end

    function ISMiniMapOuter:SaveLayout(name, layout)
        save(self, name, layout)
        layout.slice = self.userPosition and slice(self.playerNum) or nil
    end

    function ISMiniMapOuter:RestoreLayout(name, layout)
        restore(self, name, layout)
        if self.userPosition and layout.slice ~= slice(self.playerNum) then
            self.userPosition = false
        end
    end
end

install()
Events.OnGameBoot.Add(install)
