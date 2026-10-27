-- Placing with a controller in Viewpoint's 3D view. The game drives a controller player's placement cursor (items
-- on the ground, furniture, building) from inside the world render: FBORenderCell calls the cursor's
-- beforeWorldRender, fires RenderOpaqueObjectsInWorld and calls IsoCell.DoBuilding, whose controller branch fires
-- OnDoTileBuilding3 -> DoTileBuildingJoyPad -> DoTileBuilding. That last step works out canBeBuild and calls
-- tryBuild when the build button is released. Viewpoint skips that render for the player it draws (both copies, so
-- both players), so none of it runs: the cursor comes out, A never places, and only B (cancel) still works.
-- ViewpointPlacementFix replays these steps for player 1 on the keyboard and mouse only, never on a controller or
-- in splitscreen.
-- Here: after each player's world render (OnPostRender fires once per player, with that player current), if the
-- game did not run the cursor for that player this frame and the player is on a controller, run the same three
-- steps the way the game's controller branch does. The cursor's tile is the game's own xJoypad/yJoypad (starts on
-- the player's tile, Y puts it back); validity, rotation, tryBuild and the timed actions are all the game's.
--
-- Preview: the replay runs inside ViewpointPlacementFix's capture (Preview.beginReplay/endReplay), which turns the
-- ghost the cursor draws into a model in Viewpoint's 3D scene, and the target tile gets a green (valid) or red
-- outline. Player 1 uses the add-on's own Lua API; player 2 goes through ViewpointSplit.Placing, which runs the same
-- calls in player 2's copy of the add-on. Without the add-on the replay still runs, only without a preview.
--
-- D-pad: in the 3D view the game's D-pad steps (one tile along the map's axes) have no fixed relation to the camera,
-- so they are turned to the camera: Up moves the cursor one tile away from the camera, Down towards it, Left/Right
-- sideways (each snapped to the nearest map axis). Holding Y on a ground item (fine positioning) stays the game's.

local vanillaRan = {}
local lastReplay = {}
local shown = {}
local replaying = false
local failed = false
local previewBroken = false

local VALID = { 0.35, 0.90, 0.40 }
local INVALID = { 1.00, 0.25, 0.20 }

-- IsoCell.DoBuilding fires this for a controller player while the game renders that player's world.
local function onDoTileBuilding3(drag, isRender)
    if replaying or not isRender or not drag then return end
    vanillaRan[drag.player or 0] = true
end

-- The preview API for this player's Viewpoint copy, or nil.
local function previewFor(playerNum)
    if previewBroken then return nil end
    if playerNum == 0 then
        return ViewpointPlacementFix and ViewpointPlacementFix.Preview or nil
    end
    local placing = ViewpointSplit and ViewpointSplit.Placing
    if playerNum == 1 and placing and placing.available2() then return placing end
    return nil
end

local function previewCall(api, name, ...)
    if not api or previewBroken or type(api[name]) ~= "function" then return nil end
    local ok, result = pcall(api[name], ...)
    if not ok then
        previewBroken = true
        print("[ViewpointSplit] controller placing preview off: " .. tostring(result))
        return nil
    end
    return result
end

-- vanilla's invalid colour is pure red; everything else it draws the floor cursor with is "valid"
local function validityColour(r, g, b)
    if r ~= nil and g ~= nil and b ~= nil and r > 0.5 and g < 0.5 and b < 0.5 then return INVALID end
    return VALID
end

-- The cursors' isValid turns an idle character to face the target tile every frame (faceLocation, which only sets
-- the forward direction). In the isometric view that follows the mouse; in Viewpoint's 3D view it takes the
-- character, and the view with it, away from where the player looks. The facing is put back after each replay.
local replayCursor
-- While the build button is held, DoTileBuilding calls the cursor's rotateMouse, which turns the cursor towards the
-- mouse pointer (getMouseX/Y through screenToIso). A controller player's pointer is wherever it was left, so that set
-- a stray facing: furniture's cursorFacing, which overrides the bumper rotation, blocks RB while set, and made A see
-- "facing the original direction" and do nothing. Controllers rotate with the bumpers only, so during the replay
-- rotateMouse does nothing and a mouse facing left over from before is cleared.
local function noRotateMouse() end

local function replay(playerNum, drag, playerObj, api)
    local fx, fy = playerObj:getForwardDirectionX(), playerObj:getForwardDirectionY()
    local own = rawget(drag, "rotateMouse")
    rawset(drag, "rotateMouse", noRotateMouse)
    if drag.Type == "ISMoveableCursor" then drag.cursorFacing = nil end
    -- The ground-item cursor aims with the mouse pointer for player 1 whenever the game thinks the mouse moved more
    -- recently than the pad (ISPlace3DItemCursor:renderOpaqueObjectsInWorld). Viewpoint moves the pointer itself, so
    -- for a controller player that answer is no during the replay.
    local mouseRecent = wasMouseActiveMoreRecentlyThanJoypad
    wasMouseActiveMoreRecentlyThanJoypad = function() return false end
    local ok, err = pcall(replayCursor, playerNum, drag, playerObj, api)
    wasMouseActiveMoreRecentlyThanJoypad = mouseRecent
    rawset(drag, "rotateMouse", own)
    playerObj:setForwardDirection(fx, fy)
    if not ok then error(err) end
end

replayCursor = function(playerNum, drag, playerObj, api)
    local x, y, z = math.floor(playerObj:getX()), math.floor(playerObj:getY()), math.floor(playerObj:getZ())

    -- FBORenderCell.callBeforeWorldRender: Java reads the function with rawget, so only one on the cursor itself.
    local before = rawget(drag, "beforeWorldRender")
    if type(before) == "function" then
        if drag.xJoypad == nil then
            drag.xJoypad, drag.yJoypad = x, y
        end
        drag.zJoypad = z
        before(drag, math.floor(drag.xJoypad), math.floor(drag.yJoypad), z)
    end

    -- FBORenderCell.renderOpaqueObjectsEvent -> ISBuildingObject's RenderOpaqueObjectsInWorld handler, controller
    -- branch. Called on the cursor directly: the event's other listeners (the fishing bobber) draw world objects.
    if getWorld():isValidSquare(x, y, z) and drag.renderOpaqueObjectsInWorld then
        if drag.xJoypad == nil then
            drag.xJoypad, drag.yJoypad = x, y
        end
        drag.zJoypad = z
        drag:renderOpaqueObjectsInWorld(drag.xJoypad, drag.yJoypad, z, getCell():getGridSquare(drag.xJoypad, drag.yJoypad, z))
    end

    -- IsoCell.DoBuilding(player, true), controller branch: OnDoTileBuilding3's listener, called directly
    -- (Lua's triggerEvent passes at most four arguments, the event has five).
    DoTileBuildingJoyPad(drag, true, x, y, z)

    -- Rotate mode: hide the object being turned so only its turned ghost shows. ISMoveableCursor:beforeWorldRender
    -- means to do this, but the game looks it up with rawget on the cursor and never finds the class method. Only
    -- world objects (in Place mode the list holds inventory items); deactivate (cursor closed) shows it again.
    if drag.Type == "ISMoveableCursor" and drag.setObjectHiddenDuringRotate then
        local cache = drag.objectListCache
        local object = cache and cache.object
        if ISMoveableCursor.mode[playerNum] == "rotate" and object and instanceof(object, "IsoObject") then
            drag:setObjectHiddenDuringRotate(object)
        else
            drag:resetObjectHiddenDuringRotate()
        end
    end

    -- The target tile, coloured by the game's own verdict (A only acts when both are set for furniture).
    if api and drag.xJoypad then
        local valid = drag.canBeBuild and drag.canCreate ~= false
        local c = valid and VALID or INVALID
        previewCall(api, "outline", drag.xJoypad, drag.yJoypad, z, c[1], c[2], c[3])
    end
end

-- Stand-ins for the replay's isometric-only draws, swapped in only while the capture is open:
-- Render3DItem (a ground item's model) goes to the preview; the ground-item cursor's floor sprite becomes the
-- outline in the colour the game chose. Swapped on the class, not the cursor, so tryBuild's copyTable(self) never
-- copies them; always put back, also when the replay errors.
local function captured(api, fn, ...)
    local render3DItem = Render3DItem
    local floorSprite = ISPlace3DItemCursor and rawget(ISPlace3DItemCursor, "getFloorCursorSprite")
    Render3DItem = function(item, square, ix, iy, iz, rotation)
        previewCall(api, "add", item, square, ix, iy, iz, rotation)
    end
    if ISPlace3DItemCursor then
        local stand = {}
        function stand:RenderGhostTileColor(tx, ty, tz, r, g, b)
            local c = validityColour(r, g, b)
            previewCall(api, "outline", tx, ty, tz, c[1], c[2], c[3])
        end
        rawset(ISPlace3DItemCursor, "getFloorCursorSprite", function() return stand end)
    end
    -- Furniture in Place/Rotate mode shows its facing with an isometric ring and arrow; it becomes the add-on's 3D
    -- marker, coloured by the game's verdict (colorMod), as ViewpointPlacementFix does for the mouse.
    local rotateIndicator = ISMoveableCursor and rawget(ISMoveableCursor, "renderRotateIndicator")
    if rotateIndicator then
        rawset(ISMoveableCursor, "renderRotateIndicator", function(self, rx, ry, rz, dir)
            local dx, dy = 0, 0
            if dir then dx, dy = dir:dx(), dir:dy() end
            local c = self.colorMod == ISMoveableCursor.invalidColor and INVALID or VALID
            if not previewCall(api, "markerTinted", rx, ry, rz, dx, dy, c[1], c[2], c[3]) then
                return rotateIndicator(self, rx, ry, rz, dir)
            end
        end)
    end
    local ok, err = pcall(fn, ...)
    Render3DItem = render3DItem
    if ISPlace3DItemCursor then rawset(ISPlace3DItemCursor, "getFloorCursorSprite", floorSprite) end
    if rotateIndicator then rawset(ISMoveableCursor, "renderRotateIndicator", rotateIndicator) end
    if not ok then error(err) end
end

-- What the last capture turned each ghost into (native model, model-pack model, sprite, or none = not shown), one
-- line whenever it changes, so a missing preview can be traced from console.txt. Player 1's add-on API only.
local lastPreviewLog = {}
local function logPreview(playerNum, drag, api)
    if not api or type(api.describeParts) ~= "function" then return end
    local ok, parts = pcall(api.describeParts)
    if not ok then return end
    local mode = drag.Type == "ISMoveableCursor" and ISMoveableCursor.mode[playerNum] or "-"
    local line = tostring(drag.Type) .. " mode=" .. tostring(mode) .. " cursor=" .. tostring(drag.xJoypad) .. ","
        .. tostring(drag.yJoypad) .. " valid=" .. tostring(drag.canBeBuild) .. "/" .. tostring(drag.canCreate) .. " " .. tostring(parts)
    if line == lastPreviewLog[playerNum] then return end
    lastPreviewLog[playerNum] = line
    print("[ViewpointSplit] placing preview, player " .. (playerNum + 1) .. ": " .. line)
end

local function hide(playerNum)
    if not shown[playerNum] then return end
    shown[playerNum] = nil
    previewCall(previewFor(playerNum), "clear")
end

local function onPostRender()
    local playerObj = getPlayer()
    if not playerObj or failed then return end
    local playerNum = playerObj:getPlayerNum()
    local ran = vanillaRan[playerNum]
    vanillaRan[playerNum] = nil
    local drag = getCell():getDrag(playerNum)
    if ran or not drag or not JoypadState.players[playerNum + 1] or playerObj:isDead() then
        hide(playerNum)
        return
    end
    -- World Actions Fix runs the action cursors it claims (barricade, dismantle...) itself, with its own preview.
    local actions = LocalWorldActionsPreview
    if actions and type(actions.cursor) == "function" and actions.cursor() == drag then
        hide(playerNum)
        return
    end
    local api = previewFor(playerNum)
    replaying = true
    local ok, err
    if api then
        shown[playerNum] = true
        previewCall(api, "beginReplay", tostring(drag.Type or "unknown"))
        ok, err = pcall(captured, api, replay, playerNum, drag, playerObj, api)
        previewCall(api, "endReplay")
        logPreview(playerNum, drag, api)
    else
        ok, err = pcall(replay, playerNum, drag, playerObj, nil)
    end
    replaying = false
    lastReplay[playerNum] = getTimestampMs()
    if not ok then
        failed = true
        hide(playerNum)
        print("[ViewpointSplit] controller placing off for this session: " .. tostring(err))
    end
end

-- Camera-relative D-pad ---------------------------------------------------------------------------------------

local TURNS = { Up = 0, Right = math.pi / 2, Down = math.pi, Left = -math.pi / 2 }

local function stepFor(playerNum, dir)
    local placing = ViewpointSplit and ViewpointSplit.Placing
    if not placing then return nil end
    local ok, yaw = pcall(placing.yaw, playerNum)
    if not ok or type(yaw) ~= "number" or yaw ~= yaw then return nil end
    local a = yaw + TURNS[dir]
    local cx, cy = math.cos(a), math.sin(a)
    if math.abs(cx) >= math.abs(cy) then return cx > 0 and 1 or -1, 0 end
    return 0, cy > 0 and 1 or -1
end

-- The cursor this controller moves with the D-pad in the 3D view, or nil (the game's own D-pad handling then).
local function steeredDrag(controller)
    local joypadData = controller.joypad
    if not joypadData or joypadData.focus or joypadData.isDoingNavigation or joypadData.player == nil then return nil end
    local playerNum = joypadData.player
    local drag = getCell() and getCell():getDrag(playerNum)
    if not drag or drag.xJoypad == nil or not lastReplay[playerNum] then return nil end
    if getTimestampMs() - lastReplay[playerNum] > 500 then return nil end
    if drag.Type == "ISPlace3DItemCursor" and drag.joypadPositionActive then return nil end
    return drag, playerNum
end

local function wrapDpad()
    for dir in pairs(TURNS) do
        local name = "onPress" .. dir
        local original = JoypadControllerData[name]
        JoypadControllerData[name] = function(self, ...)
            local drag, playerNum = steeredDrag(self)
            if drag then
                local dx, dy = stepFor(playerNum, dir)
                if dx then
                    drag.xJoypad = drag.xJoypad + dx
                    drag.yJoypad = drag.yJoypad + dy
                    return
                end
            end
            return original(self, ...)
        end
    end
end

local function install()
    if ViewpointSplitPadPlacing or not Events.OnDoTileBuilding3 or not DoTileBuildingJoyPad then return end
    ViewpointSplitPadPlacing = true
    Events.OnDoTileBuilding3.Add(onDoTileBuilding3)
    Events.OnPostRender.Add(onPostRender)
    -- After Viewpoint's own controller wrappers (installed at load and OnGameBoot), so this one runs first.
    if JoypadControllerData then wrapDpad() end
end

Events.OnGameStart.Add(install)
