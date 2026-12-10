-- Behaviour: pushBall
--
-- 20260928 Humberto Martinez

local ball = chaos.getLpo(chaos.BALL_LPO)

-- PID-like controllers
local vlin = 0.75 * ball.rho + 10
local vrot = 0.9 * ball.theta
local vlat = 0
	
chaos.setScanType(chaos.SCAN_LOW)
chaos.setNeeded(chaos.BALL_LPO,1.0)
chaos.setVlin(vlin)
chaos.setVrot(vrot)
chaos.setVlat(vlat)

