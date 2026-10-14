-- Viewpoint's controller hot-swap (Viewpoint_PadSwap.lua): while player 1 is alone on the keyboard and mouse, the
-- first button, stick, trigger or D-pad from any other controller moves player 1 onto that controller and swallows
-- the press. That press is the one the game needs to offer "Add new player", so a lone controller could never join
-- as player 2 (it always took player 1 over), and with two controllers the first one was eaten.
-- Leave unassigned controllers to the game instead: A opens its own menu, which already offers both "Take over
-- player 1" and "Add new player". Taking over player 1 from there hands the controller to Viewpoint, as its
-- hot-swap did. A key or the mouse still gives player 1 back to the keyboard and mouse while alone.

local function never()
    return false
end

local function installSwap()
    local pads = Viewpoint and Viewpoint.Pads
    if not pads or pads.usable == never then return end
    pads.usable = never -- only Viewpoint_PadSwap's takes() asks this
    if pads.usable ~= never then
        print("[ViewpointSplit] could not turn off Viewpoint's controller hot-swap; a lone controller may take player 1 over")
    end
end

-- Game bug: taking over rebuilds the player's whole UI (createPlayerData), and the new minimap restores its spot from
-- layout.ini as it was when the game loaded, so it jumps to wherever it sat last session. Keep where it is now.
local function keepMiniMap(playerNum)
    local data = getPlayerData(playerNum)
    local old = data and data.miniMap
    if not old or not ISLayoutManager then return function() end end
    local layout = {}
    old:SaveLayout(nil, layout)
    if old.hideInventoryX then layout.x = old.hideInventoryX end -- parked off-screen behind a controller inventory
    return function()
        local now = getPlayerData(playerNum)
        local new = now and now.miniMap
        if new and new ~= old then
            new:RestoreLayout(nil, layout)
            new:setPosition()
        end
    end
end

local function installTakeOver()
    if not ISJoypadListBox or ISJoypadListBox.splitTakeOver then return end
    ISJoypadListBox.splitTakeOver = true
    local takeOver = ISJoypadListBox.cmdTakeOver

    function ISJoypadListBox:cmdTakeOver(playerNum)
        local controller = self.joypadData and self.joypadData.controller
        local restoreMiniMap = keepMiniMap(playerNum)
        takeOver(self, playerNum)
        restoreMiniMap()
        local pads = Viewpoint and Viewpoint.Pads
        local joypad = JoypadState.players[1]
        if playerNum == 0 and pads and controller and joypad and joypad.controller == controller then
            pads.activate(controller.id)
            pads.mouseUsed() -- drop mouse movement from before, or it gives player 1 straight back to the mouse
            print("[ViewpointSplit] player 1 took over pad " .. tostring(controller.id))
        end
    end
end

local function install()
    installSwap()
    installTakeOver()
end

install()
Events.OnGameBoot.Add(install)
Events.OnGameStart.Add(install)
