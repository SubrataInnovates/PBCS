
-- KEYS[1]: OTP challenge
-- KEYS[2]: Resend cooldown
-- KEYS[3]: Send counter
-- KEYS[4]: OTP lock

-- ARGV[1]: Owner user ID
-- ARGV[2]: Card reference
-- ARGV[3]: OTP purpose
-- ARGV[4]: Challenge ID
-- ARGV[5]: OTP HMAC


-- Reject requests during security lock

if redis.call('EXISTS', KEYS[4]) == 1 then
    return 4
end


-- Check maximum send limit

local count = tonumber(
    redis.call('GET', KEYS[3]) or '0'
)

if count >= 3 then
    return 3
end


-- Check resend cooldown

if redis.call('EXISTS', KEYS[2]) == 1 then
    return 2
end


-- Increment send counter

local newCount = redis.call('INCR', KEYS[3])

if newCount == 1 then
    redis.call('EXPIRE', KEYS[3], 900)
end


-- Remove previous challenge

redis.call('DEL', KEYS[1])


-- Store new challenge

redis.call(
    'HSET', KEYS[1],
    'ownerUserId', ARGV[1],
    'cardReference', ARGV[2],
    'purpose', ARGV[3],
    'challengeId', ARGV[4],
    'otpMac', ARGV[5]
)


-- Set OTP expiration

redis.call('EXPIRE', KEYS[1], 300)


-- Set resend cooldown

redis.call('SET', KEYS[2], '1', 'EX', 60)


return 1
