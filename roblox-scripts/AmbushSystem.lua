-- AmbushSystem: Night Shift: Rooftop
local Players = game:GetService("Players")
local Workspace = game:GetService("Workspace")

local AMBUSH_SOUNDS = {
    Cough = "rbxassetid://9114227096",
    FlashlightClick = "rbxassetid://156526131",
    Scrape = "rbxassetid://9118833930"
}

local function playAmbushSound(position, soundName)
    local soundPart = Instance.new("Part")
    soundPart.Name = "AmbushSoundPart"
    soundPart.Transparency = 1
    soundPart.Size = Vector3.new(1, 1, 1)
    soundPart.Position = position
    soundPart.Anchored = true
    soundPart.CanCollide = false
    soundPart.Parent = Workspace
    
    local sound = Instance.new("Sound")
    sound.SoundId = AMBUSH_SOUNDS[soundName]
    sound.Volume = 0.5
    sound.RollOffMaxDistance = 50
    sound.Parent = soundPart
    sound:Play()
    
    task.wait(sound.TimeLength + 1)
    soundPart:Destroy()
end

task.spawn(function()
    while true do
        task.wait(math.random(45, 90)) -- Random frequency
        
        -- Find a random player
        local players = Players:GetPlayers()
        if #players > 0 then
            local targetPlr = players[math.random(1, #players)]
            if targetPlr.Character and targetPlr.Character:FindFirstChild("HumanoidRootPart") then
                local hrp = targetPlr.Character.HumanoidRootPart
                -- Place sound near the edge of the roof
                local ambushPos = hrp.Position + Vector3.new(math.random(-20, 20), -5, math.random(-20, 20))
                
                local soundNames = {"Cough", "FlashlightClick", "Scrape"}
                local selectedSound = soundNames[math.random(1, #soundNames)]
                
                print("[AmbushSystem] Baiting player with " .. selectedSound)
                playAmbushSound(ambushPos, selectedSound)
            end
        end
    end
end)

print("[AmbushSystem] Ambush/Bait system initialized!")
