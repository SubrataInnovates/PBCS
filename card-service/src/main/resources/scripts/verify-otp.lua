
-- KEYS[1]: OTP challenge
-- KEYS[2]: Failed attempts
-- KEYS[3]: OTP lock

-- ARGV[1]: Owner user ID
-- ARGV[2]: Card reference
-- ARGV[3]: OTP purpose
-- ARGV[4]: Challenge ID
-- ARGV[5]: Calculated OTP HMAC


-- Check whether OTP verification is locked

if redis.call('EXISTS', KEYS[3]) == 1 then
    return 6
end


-- Retrieve stored challenge

local challenge = redis.call(
    'HMGET', KEYS[1],
    'ownerUserId',
    'cardReference',
    'purpose',
    'challengeId',
    'otpMac'
)


-- Challenge expired, consumed or not found

if not challenge[1] then
    return 3
end


-- Verify challenge context

if challenge[1] ~= ARGV[1]
    or challenge[2] ~= ARGV[2]
    or challenge[3] ~= ARGV[3]
    or challenge[4] ~= ARGV[4] then

    return 4
end


-- Validate stored HMAC format

local storedMac = challenge[5]

if not storedMac or #storedMac ~= 64 then
    return 7
end


-- Compare HMAC without exiting on first mismatch

local difference = 0

for i = 1, 64 do

    difference = bit.bor(
        difference,
        bit.bxor(
            string.byte(storedMac, i),
            string.byte(ARGV[5], i)
        )
    )

end


-- Correct OTP

if difference == 0 then

    -- Consume OTP
    redis.call('DEL', KEYS[1])

    -- Reset failed attempts
    redis.call('DEL', KEYS[2])

    return 1
end


-- Incorrect OTP

local attempts = redis.call('INCR', KEYS[2])

-- Refresh temporary failure counter expiration

redis.call('EXPIRE', KEYS[2], 86400)


-- Lock after three incorrect attempts

if attempts >= 3 then

    -- Lock OTP operations for 24 hours
    redis.call('SET', KEYS[3], '1', 'EX', 86400)

    -- Invalidate current challenge
    redis.call('DEL', KEYS[1])

    -- Remove temporary failure counter
    redis.call('DEL', KEYS[2])

    return 5
end


return 2
