-- The Climber AI: Night Shift: Rooftop
local Players = game:GetService("Players")
local RunService = game:GetService("RunService")
local Workspace = game:GetService("Workspace")

local CLIMBER_SPEED = 12
local LIGHT_SENSITIVITY_RANGE = 25
local AMBUSH_DISTANCE = 10

local Climber = {}
Climber.__index = Climber

function Climber.new()
    local self = setmetatable({}, Climber)
    self.part = Instance.new("Part")
    self.part.Name = "TheClimber"
    self.part.Size = Vector3.new(4, 4, 4)
    self.part.Shape = Enum.PartType.Ball
    self.part.Anchored = true
    self.part.CanCollide = false
    self.part.Material = Enum.Material.Neon
    self.part.Color = Color3.fromRGB(10, 10, 10) -- Black silhouette
    self.part.Transparency = 0.5
    self.part.Parent = workspace
    
    self.target = nil
    self.state = "Stalking"
    
    task.spawn(function()
        while self.part and self.part.Parent do
            self:update()
            task.wait(0.1)
        end
    end)
    
    return self
end

function Climber:update()
    -- Find nearest player
    local nearestPlr = nil
    local minDist = math.huge
    for _, plr in ipairs(Players:GetPlayers()) do
        if plr.Character and plr.Character:FindFirstChild("HumanoidRootPart") then
            local dist = (plr.Character.HumanoidRootPart.Position - self.part.Position).Magnitude
            if dist < minDist then
                minDist = dist
                nearestPlr = plr
            end
        end
    end
    
    if nearestPlr then
        self.target = nearestPlr.Character.HumanoidRootPart
        
        -- Light Sensitivity check
        local isLit = false
        for _, obj in ipairs(Workspace:GetDescendants()) do
            if obj:IsA("PointLight") or obj:IsA("SpotLight") then
                local dist = (obj.Parent.Position - self.part.Position).Magnitude
                if dist < obj.Range then
                    isLit = true
                    break
                end
            end
        end
        
        if isLit then
            self.state = "Frozen"
            self.part.Color = Color3.fromRGB(50, 0, 0) -- Dark red when frozen by light
        else
            self.state = "Stalking"
            self.part.Color = Color3.fromRGB(10, 10, 10)
            
            -- Move towards target slowly
            local dir = (self.target.Position - self.part.Position).Unit
            self.part.Position = self.part.Position + dir * (CLIMBER_SPEED * 0.1)
            
            -- Ledge behavior (stay below roof height if possible)
            if self.part.Position.Y > self.target.Position.Y - 2 then
                self.part.Position = Vector3.new(self.part.Position.X, self.target.Position.Y - 5, self.part.Position.Z)
            end
        end
    end
end

-- Initialize
task.wait(5)
local climber = Climber.new()
climber.part.Position = Vector3.new(0, -10, 60)
print("[TheClimberAI] The Climber has entered the rooftops.")
