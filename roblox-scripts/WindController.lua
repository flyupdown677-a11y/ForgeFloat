-- WindController: Night Shift: Rooftop
local Players = game:GetService("Players")
local RunService = game:GetService("RunService")

local GUST_INTERVAL = 30
local GUST_DURATION = 5
local PUSH_FORCE = 3500

task.spawn(function()
    while true do
        task.wait(GUST_INTERVAL)
        print("[WindController] Strong gust approaching!")
        
        local gustDirection = Vector3.new(1, 0, 0)
        local endTime = tick() + GUST_DURATION
        
        while tick() < endTime do
            for _, player in ipairs(Players:GetPlayers()) do
                local char = player.Character
                if char and char:FindFirstChild("HumanoidRootPart") then
                    local hrp = char.HumanoidRootPart
                    local hum = char:FindFirstChildOfClass("Humanoid")
                    -- If player is not crouching/sitting, push them sideways
                    if hum and hum:GetState() ~= Enum.HumanoidStateType.PlatformStanding and hum.FloorMaterial ~= Enum.Material.Air then
                        hrp:ApplyImpulse(gustDirection * (PUSH_FORCE * 0.1))
                    end
                end
            end
            task.wait(0.1)
        end
        print("[WindController] Gust subsided.")
    end
end)
