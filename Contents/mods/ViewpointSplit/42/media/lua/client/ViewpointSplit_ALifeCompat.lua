-- Project A-Life compatibility: its talk prompt ("Answer Stranger", "Talk to ...") is a button above the stranger
-- that only a mouse can reach (it even turns its mouse events off and is clicked through A-Life's own path), so a
-- controller player, and anyone in Viewpoint's first person, can see it but never answer. While a controller player's
-- prompt is showing, X answers it (Prompt.click, what the prompt itself does); A-Life's conversation window then takes
-- that controller's focus on its own. With no prompt showing, X does what it always does.

local took = {}

local function promptFor(playerNum)
    local Prompt = ProjectALife and ProjectALife.TalkPrompt
    local slot = Prompt and Prompt.slots and Prompt.slots[playerNum]
    if not slot or slot.target ~= 1 or slot.candidate == nil or slot.passive == true then return nil end
    if type(Prompt.click) ~= "function" then return nil end
    return Prompt, slot
end

local function answers(controller, button)
    if button ~= Joypad.XButton then return false end
    local joypadData = controller.joypad
    if not joypadData or joypadData.focus or joypadData.player == nil then return false end
    local playerNum = joypadData.player
    if getCell() and getCell():getDrag(playerNum) then return false end
    local Prompt, slot = promptFor(playerNum)
    if not Prompt then return false end
    local ok, err = pcall(Prompt.click, slot, slot.button)
    if not ok then print("[ViewpointSplit] A-Life prompt answer failed: " .. tostring(err)) end
    return true
end

local function install()
    if ViewpointSplitALifeCompat or not JoypadControllerData or not ProjectALife or not ProjectALife.TalkPrompt then return end
    ViewpointSplitALifeCompat = true
    local C = JoypadControllerData
    local press, hold, release = C.onPressButton, C.onHoldButton, C.onReleaseButton
    -- Installed at game start, after Viewpoint's controller wrappers, so this runs before Viewpoint's X (interact).
    function C:onPressButton(button)
        if answers(self, button) then
            took[self] = button
            return
        end
        return press(self, button)
    end
    function C:onHoldButton(button, time)
        if took[self] == button then return end
        return hold(self, button, time)
    end
    function C:onReleaseButton(button)
        if took[self] == button then
            took[self] = nil
            return
        end
        return release(self, button)
    end
    print("[ViewpointSplit] A-Life talk prompt: X answers it on a controller")
end

Events.OnGameStart.Add(install)

-- Talk windows (classic and cinematic) are sized and centred on the whole window, so in split-screen one covered both
-- views. While one opens for a player in split-screen, A-Life's size functions are given that player's part of the
-- screen (the layout is built at that size), and the window is then centred in it.
local fitting = nil -- the player whose talk window is being built

local function area(playerNum)
    return getPlayerScreenLeft(playerNum), getPlayerScreenTop(playerNum), getPlayerScreenWidth(playerNum), getPlayerScreenHeight(playerNum)
end

local function fitSize(size)
    return function(screenWidth, screenHeight, fontHeight)
        if fitting ~= nil then
            local _, _, w, h = area(fitting)
            screenWidth, screenHeight = w, h
        end
        return size(screenWidth, screenHeight, fontHeight)
    end
end

local function fitOpen(open)
    return function(playerNum, ...)
        local p = tonumber(playerNum)
        if p == nil or getNumActivePlayers() < 2 then return open(playerNum, ...) end
        fitting = p
        local ok, result = pcall(open, playerNum, ...)
        fitting = nil
        if not ok then error(result) end -- the cinematic window's caller falls back to the classic one on an error
        local panel = ProjectALife.TalkMenu.instance
        if panel and tonumber(panel.playerNum) == p then
            local left, top, w, h = area(p)
            panel:setX(math.floor(left + (w - panel:getWidth()) / 2))
            panel:setY(math.floor(top + (h - panel:getHeight()) / 2))
        end
        return result
    end
end

local function installTalkWindows()
    local Menu = ProjectALife and ProjectALife.TalkMenu
    if ViewpointSplitALifeTalkFit or not Menu or type(Menu.size) ~= "function" or type(Menu.open) ~= "function" then return end
    ViewpointSplitALifeTalkFit = true
    Menu.size = fitSize(Menu.size)
    -- With the cinematic window, Menu.open picks it or Menu.openClassic; both are looked up when called.
    if type(Menu.openClassic) == "function" then Menu.openClassic = fitOpen(Menu.openClassic) else Menu.open = fitOpen(Menu.open) end
    local Cinema = ProjectALife.TalkCinema
    if Cinema and type(Cinema.size) == "function" and type(Cinema.open) == "function" then
        Cinema.size = fitSize(Cinema.size)
        Cinema.open = fitOpen(Cinema.open)
    end
    print("[ViewpointSplit] A-Life talk windows: in split-screen, each opens in the talking player's view")
end

Events.OnGameStart.Add(installTalkWindows)
