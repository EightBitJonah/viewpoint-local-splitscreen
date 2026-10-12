-- Game bug, splitscreen medical checks: the patient is asked "X wants to perform a medical check. Accept?" in a
-- dialog centred on the whole window with no player and no controller focus, so only a free mouse cursor can answer
-- it. A controller player cannot, and in first person (Viewpoint holds the mouse for looking) nobody can.
-- Between two players on this machine there is nothing to ask: accept straight away. Anyone else (online) still
-- gets asked, on their own part of the screen and with their controller focused on the dialog.

local function bothLocal(target, requester)
    return not isClient() and target and requester and target:isLocalPlayer() and requester:isLocalPlayer()
end

local function receive(target, requester)
    if bothLocal(target, requester) then
        acceptMedicalCheck(target, requester)
        return
    end
    local playerNum = target:getPlayerNum()
    local w, h = 350, 150
    local x = getPlayerScreenLeft(playerNum) + (getPlayerScreenWidth(playerNum) - w) / 2
    local y = getPlayerScreenTop(playerNum) + (getPlayerScreenHeight(playerNum) - h) / 2
    local modal = ISModalDialog:new(x, y, w, h, getText("ContextMenu_Medical_Check_Request", requester:getDisplayName()),
        true, nil, ISHealthPanel.onAnswerMedicalCheckRequest, playerNum)
    modal:initialise()
    modal:addToUIManager()
    modal.target = target
    modal.requester = requester
    modal.moveWithMouse = true
    modal:bringToTop()
    if JoypadState.players[playerNum + 1] then
        setJoypadFocus(playerNum, modal)
    end
end

local function install()
    if not ISHealthPanel or not ISHealthPanel.ReceiveMedicalCheckRequest or ISHealthPanel.splitMedicalCheck then return end
    ISHealthPanel.splitMedicalCheck = true
    Events.RequestMedicalCheck.Remove(ISHealthPanel.ReceiveMedicalCheckRequest)
    ISHealthPanel.ReceiveMedicalCheckRequest = receive
    Events.RequestMedicalCheck.Add(receive)
end

install()
Events.OnGameBoot.Add(install)
