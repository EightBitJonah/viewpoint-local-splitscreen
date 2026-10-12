-- Viewpoint keeps the aimed-at object's actions in one global, ViewpointInteract.actions, rebuilt by harvest()
-- and read back by run(player, index). With two first-person views both copies write it, so player 2's interact
-- press ran whatever player 1 last looked at (or nothing). Keep one list per player instead.

local byPlayer = {}

local function install()
    if not ViewpointInteract or ViewpointInteract.splitWrapped then return end
    ViewpointInteract.splitWrapped = true

    local function own(fn)
        return function(player, ...)
            local num = player and player:getPlayerNum() or 0
            ViewpointInteract.actions = byPlayer[num] or {}
            local result = fn(player, ...)
            byPlayer[num] = ViewpointInteract.actions
            return result
        end
    end

    ViewpointInteract.harvest = own(ViewpointInteract.harvest)
    ViewpointInteract.harvestVehicle = own(ViewpointInteract.harvestVehicle)
    ViewpointInteract.run = own(ViewpointInteract.run)
end

install()
Events.OnGameBoot.Add(install)
Events.OnGameStart.Add(install)
