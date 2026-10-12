-- Game quirk, splitscreen minimap: the minimap remembers its position as a "user position", and the game then only
-- keeps it inside the player's part of the screen. A position saved while the screen was split (right edge of the
-- left half, i.e. the middle of the window) therefore stays in the middle once the player has the whole screen.
-- When a player's part of the screen changes, or a remembered position is plainly a leftover split one, drop it so
-- the game places the minimap in its usual corner again.

local function install()
    if not ISMiniMapOuter or ISMiniMapOuter.splitPositionFix then return end
    ISMiniMapOuter.splitPositionFix = true
    local setPosition = ISMiniMapOuter.setPosition

    function ISMiniMapOuter:setPosition()
        local num = self.playerNum
        local sx, sy = getPlayerScreenLeft(num), getPlayerScreenTop(num)
        local sw, sh = getPlayerScreenWidth(num), getPlayerScreenHeight(num)
        local area = sx .. "," .. sy .. "," .. sw .. "," .. sh
        if self.userPosition then
            if self.splitArea and self.splitArea ~= area then
                self.userPosition = false -- the split started or ended: back to the default spot for the new area
            elseif not self.splitArea then
                local screenW = getCore():getScreenWidth()
                if sw >= screenW - 1 and math.abs(self:getRight() - screenW / 2) < 24 then
                    self.userPosition = false -- remembered from a split layout, now alone: middle of the window
                end
            end
        end
        self.splitArea = area
        return setPosition(self)
    end
end

install()
Events.OnGameBoot.Add(install)
Events.OnGameStart.Add(install)
