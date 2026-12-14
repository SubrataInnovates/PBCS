
-- Redis key
local key = KEYS[1]

-- Rate limiting configuration
local capacity = tonumber(ARGV[1])
local refillRate = tonumber(ARGV[2])

-- Validate configuration
if not capacity or not refillRate
        or capacity < 1 or capacity > 10000
        or refillRate < 1 or refillRate > 10000
        or capacity ~= math.floor(capacity)
        or refillRate ~= math.floor(refillRate) then

    return redis.error_reply(
        "Invalid rate limit configuration"
    )
end

-- One token represents 60000 internal units
local scale = 60000
local maxTokens = capacity * scale
local requestCost = scale

-- Get current time from Redis in milliseconds
local redisTime = redis.call("TIME")

local now = tonumber(redisTime[1]) * 1000
        + math.floor(tonumber(redisTime[2]) / 1000)

-- Read existing bucket state
local bucket = redis.call(
    "HMGET",
    key,
    "tokens",
    "last_refill"
)

local tokens
local lastRefill

-- Initialize a new bucket
if bucket[1] == false and bucket[2] == false then

    tokens = maxTokens
    lastRefill = now

else

    tokens = tonumber(bucket[1])
    lastRefill = tonumber(bucket[2])

    if not tokens or not lastRefill
            or tokens < 0 or lastRefill < 0 then

        return redis.error_reply(
            "Invalid token bucket state"
        )
    end
end

-- Protect against backward clock movement
local effectiveNow = math.max(now, lastRefill)

-- Calculate elapsed time
local elapsed = effectiveNow - lastRefill

-- Refill tokens without exceeding capacity
local refilledTokens = elapsed * refillRate

tokens = math.min(
    maxTokens,
    tokens + refilledTokens
)

-- Default request outcome
local allowed = 0
local retryAfter = 0

-- Consume one token if available
if tokens >= requestCost then

    tokens = tokens - requestCost
    allowed = 1

else

    local missingTokens = requestCost - tokens

    local waitMillis =
        math.ceil(missingTokens / refillRate)

    -- Include any backward clock offset
    waitMillis = waitMillis + effectiveNow - now

    retryAfter = math.max(
        1,
        math.ceil(waitMillis / 1000)
    )
end

-- Calculate full bucket refill time
local fullRefillMillis =
    math.ceil(maxTokens / refillRate)

-- Remove inactive buckets automatically
local ttlMillis = math.max(
    60000,
    fullRefillMillis * 2
) + effectiveNow - now

-- Persist updated bucket state
redis.call(
    "HSET",
    key,
    "tokens",
    tokens,
    "last_refill",
    effectiveNow
)

redis.call(
    "PEXPIRE",
    key,
    ttlMillis
)

-- Return:
-- 1. Allowed or rejected
-- 2. Remaining complete tokens
-- 3. Retry-After seconds

return {
    allowed,
    math.floor(tokens / scale),
    retryAfter
}
