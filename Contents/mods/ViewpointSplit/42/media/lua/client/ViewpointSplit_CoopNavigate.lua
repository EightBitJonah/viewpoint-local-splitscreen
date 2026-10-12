-- Game bug, co-op character creation: the occupation/traits and appearance screens draw their controller
-- navigation overlay (hold RB, then the D-pad highlights the areas) with a hardcoded "local playerNum = 0", so the
-- overlay reads player 1's controller. A second player navigating sees nothing highlighted while player 1 does.
-- On the co-op versions of those screens, draw it for the player who is actually creating.

local function coopPlayer()
    local coop = CoopCharacterCreation and CoopCharacterCreation.instance
    return coop and coop.playerIndex
end

local function fix(cls)
    if not cls or cls.splitNavigateFix then return end
    cls.splitNavigateFix = true
    local draw = cls.renderJoypadNavigateOverlay
    function cls:renderJoypadNavigateOverlay(playerNum)
        return draw(self, coopPlayer() or playerNum)
    end
end

local function install()
    fix(CoopCharacterCreationProfession)
    fix(CoopCharacterCreationMain)
end

install()
Events.OnGameBoot.Add(install)
Events.OnGameStart.Add(install)
