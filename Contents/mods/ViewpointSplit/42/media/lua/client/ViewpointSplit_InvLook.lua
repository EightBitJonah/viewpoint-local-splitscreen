-- Look of Viewpoint's inventory screen for couch play (2026-11-04, after the first evenings with tight rows):
--
-- 2. In split-screen (a screen narrower than the window), its own layout: the tab bar on a row of its own across the
--    top, so the side panels can be wider (SIDE of the width each) and the centre no longer has to fit the tab bar.
--    On the full window Viewpoint's layout runs as is.
-- 3. A tooltip that shows stays inside the screen's part of the window.

local SIDE = 0.32
local SCREENS = { { screen = "ViewpointInvScreen", hands = "ViewpointInvHands", style = "ViewpointInvStyle" },
                  { screen = "ViewpointInvScreen2", hands = "ViewpointInvHands2", style = "ViewpointInvStyle2" } }
local PREFIX = "ViewpointInv"

local function log(text)
    print("[ViewpointSplit] inventory look: " .. text)
end

local function globals()
    return getfenv(log)
end

-- 2. Split-screen layout ------------------------------------------------------------------------------------------

-- Viewpoint's Screen:arrange (0.1.7-rc4) with the tab bar on a row of its own across the top and wider side panels.
local BOX_INSET = 2 -- Viewpoint_InvScreen.lua's inset of a search box inside its grid's search field

local function splitArrange(self, Hands, S)
    local m = S.metrics(self.config.tileScale)
    self.m = m
    local margin = m.pad * 3
    local barH = m.unit + m.pad * 2
    local top = margin + m.title + m.pad
    local bodyH = self.height - top - margin - barH - m.pad
    local sideW = math.floor(self.width * SIDE)
    local rightX = self.width - margin - sideW
    local cx = margin + sideW + m.pad
    local cw = rightX - m.pad - cx
    local footH = self.height - margin - top
    local nearX, mineX, nearH, mineH = margin, rightX, bodyH, footH
    if self.config.swap then nearX, mineX, nearH, mineH = rightX, margin, footH, bodyH end
    self.nearby:layout(nearX, top, sideW, nearH, m)
    local equipH = self.gear:layout(mineX, top, sideW, m)
    self.inventory:layout(mineX, top + equipH + m.pad, sideW, mineH - equipH - m.pad, m)
    self.centre = { x = cx, y = top, w = cw, h = bodyH }
    self.tabs:layout(margin, margin, self.width - margin * 2, self.centre, m)
    local handsH = Hands.height(m)
    self.hands:layout(cx, top + bodyH - handsH, cw, m)
    self.avatarRect = { x = cx, y = top, w = cw, h = bodyH - handsH - m.pad }
    self.bar:layout(margin, self.height - margin - barH, self.width - margin * 2, barH, m, sideW)
    self.detailsRect = self.centre
    local a = self.avatarRect
    self.avatar:setX(a.x)
    self.avatar:setY(a.y)
    self.avatar:setWidth(a.w)
    self.avatar:setHeight(a.h)
    local inX = m.pad - BOX_INSET
    for _, box in ipairs(self.searches) do
        local r = box.target.searchRect
        box:setX(r.x + inX)
        box:setY(r.y + math.floor((r.h - m.font) / 2) - BOX_INSET)
        box:setWidth(r.w - inX * 2)
        box:setHeight(m.font + BOX_INSET * 2)
    end
    self.arranged = true
end

-- 3. Tooltips -----------------------------------------------------------------------------------------------------

local function keepInside(self)
    local tip = self.tip
    if not (self.tipShown and tip and self.pointer) then return end
    local ax, ay = self:getAbsoluteX(), self:getAbsoluteY()
    local tw, th = tip:getWidth(), tip:getHeight()
    if tip:getX() + tw > ax + self.width then tip:setX(math.max(ax, ax + self.pointer.x - tw - 24)) end
    if tip:getY() + th > ay + self.height then tip:setY(math.max(ay, ay + self.height - th)) end
end

local function patchScreen(Screen, Hands, S)
    if not (Screen and Hands and S and Hands.height and Screen.arrange and Screen.tooltip) or Screen.splitLook then return false end
    Screen.splitLook = true

    local arrange = Screen.arrange
    function Screen:arrange()
        if self.width < getCore():getScreenWidth() then
            local ok, err = pcall(splitArrange, self, Hands, S)
            if ok then return end
            log("split layout failed, Viewpoint's own instead: " .. tostring(err))
        end
        return arrange(self)
    end

    local tooltip = Screen.tooltip
    function Screen:tooltip(item, weight)
        tooltip(self, item, weight)
        keepInside(self)
    end
    return true
end

-- Install ---------------------------------------------------------------------------------------------------------

local function install()
    for _, pair in ipairs(SCREENS) do
        local g = globals()
        if patchScreen(g[pair.screen], g[pair.hands], g[pair.style]) then log(pair.screen .. ": split layout") end
    end
end

-- Viewpoint's screen exists at load; player 2's copy
-- (ViewpointSplit_Inventory.lua) is in place by OnGameStart, which runs this again for what is new.
Events.OnGameStart.Add(install)
