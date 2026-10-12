-- Player 2's slice on the back-button wheel. Viewpoint adds its own slice for player 1 only,
-- and its Viewpoint.View switches player 1's view; ViewpointSplit.View switches player 2's.

local ICONS = {
    first = "media/ui/viewpoint/view_first.png",
    third = "media/ui/viewpoint/view_third.png",
    isometric = "media/ui/viewpoint/view_isometric.png",
}
local LABELS = { first = "First person", third = "Third person", isometric = "Isometric view" }

local installed = false

local function view()
    return ViewpointSplit and ViewpointSplit.View
end

local function install()
    if installed or not ISBackButtonWheel then return end
    installed = true
    local add = ISBackButtonWheel.addCommands

    function ISBackButtonWheel:addCommands()
        add(self)
        local v = view()
        if not v or self.playerNum ~= 1 then return end
        local to = v.next()
        if not to then return end
        self:addSlice(LABELS[to] or to, getTexture(ICONS[to]), function() v.cycle() end)
    end
end

install()
Events.OnGameBoot.Add(install)
