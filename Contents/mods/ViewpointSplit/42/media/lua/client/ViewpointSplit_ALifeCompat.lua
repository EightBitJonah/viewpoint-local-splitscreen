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
