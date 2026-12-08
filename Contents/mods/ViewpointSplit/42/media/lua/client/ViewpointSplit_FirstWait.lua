-- Player 2's "Preparing first person" box, in the middle of her part of the screen.
--
-- When player 2 asks for first person before her copy of Viewpoint has its renderer ready, the switch waits
-- (Java: jp.viewpointsplit.view.FirstWait) and she stays in the isometric view; before 1.3.2 the renderer was started
-- in one blocking call instead, and the whole game froze, for minutes on some machines. This box tells her it is
-- coming. ViewpointSplit.View.wait2() answers the text to show, or nil when she isn't waiting, so with one player
-- (or no wait) nothing is drawn.
--
-- The element itself is 1x1 in the corner of her part and takes no mouse events: a top-level element covers the
-- points under it for every other element's hover and clicks (see ViewpointSplit_PadPointer.lua), so the box is drawn
-- from it without being its size (top-level elements are not clipped).

local PAD = 12
local LINE_GAP = 4

local function waitText()
    local v = ViewpointSplit and ViewpointSplit.View
    if not v or not v.wait2 or not getSpecificPlayer(1) then return nil end
    local ok, text = pcall(v.wait2)
    if ok then return text end
    return nil
end

local function lines(text)
    local out = {}
    for line in string.gmatch(text, "[^\n]+") do out[#out + 1] = line end
    return out
end

local WaitUI = ISUIElement:derive("ViewpointSplitFirstWaitUI")

function WaitUI:new()
    local o = ISUIElement.new(self, 0, 0, 1, 1)
    o.disableJoypadNavigation = true
    return o
end

function WaitUI:prerender()
    self.text = waitText()
    if not self.text then return end
    self:bringToTop()
    self:setX(getPlayerScreenLeft(1))
    self:setY(getPlayerScreenTop(1))
end

function WaitUI:render()
    if not self.text then return end
    local font = UIFont.Medium
    local tm = getTextManager()
    local rows = lines(self.text)
    local w, lineH = 0, tm:getFontHeight(font)
    for i = 1, #rows do w = math.max(w, tm:MeasureStringX(font, rows[i])) end
    local h = #rows * lineH + (#rows - 1) * LINE_GAP
    local boxW, boxH = w + PAD * 2, h + PAD * 2
    local x = math.floor((getPlayerScreenWidth(1) - boxW) / 2)
    local y = math.floor((getPlayerScreenHeight(1) - boxH) / 2)
    self:drawRect(x, y, boxW, boxH, 0.75, 0, 0, 0)
    self:drawRectBorder(x, y, boxW, boxH, 0.6, 1, 1, 1)
    for i = 1, #rows do
        local a = i == 1 and 1 or 0.7
        self:drawTextCentre(rows[i], x + boxW / 2, y + PAD + (i - 1) * (lineH + LINE_GAP), 1, 1, 1, a, font)
    end
end

local ui = nil

local function install()
    if ui then
        pcall(function() ui:removeFromUIManager() end)
        ui = nil
    end
    ui = WaitUI:new()
    ui:initialise()
    ui:instantiate()
    ui:setWantMouseEvents(false)
    ui:addToUIManager()
    ui:setAlwaysOnTop(true)
end

Events.OnGameStart.Add(install)
