-- Atomic Distributed Token Bucket Rate Limiter (O(1) memory per key, clock-skew free)
-- KEYS[1]: rate limit bucket key (e.g., rl:auth:ip:203.0.113.5 or rl:api:user:alice@example.com)
-- ARGV[1]: capacity (maximum burst tokens, >= 1)
-- ARGV[2]: refill_rate (tokens replenished per second, > 0)
-- ARGV[3]: requested (tokens consumed by this call, default 1)
-- Returns: { allowed (1 or 0), remaining_tokens_floor, retry_after_ms }

local capacity = tonumber(ARGV[1])
local refill_rate = tonumber(ARGV[2])
local requested = tonumber(ARGV[3]) or 1

-- Use Redis server TIME as single authoritative clock across all gateway replicas.
local now = redis.call('TIME')
local now_micros = tonumber(now[1]) * 1000000 + tonumber(now[2])

local state = redis.call('HMGET', KEYS[1], 'tokens', 'ts')
local tokens = tonumber(state[1])
local last_ts = tonumber(state[2])

if tokens == nil or last_ts == nil then
    tokens = capacity
    last_ts = now_micros
else
    local elapsed_micros = math.max(0, now_micros - last_ts)
    local replenished = (elapsed_micros / 1000000.0) * refill_rate
    tokens = math.min(capacity, tokens + replenished)
end

local allowed = 0
local retry_after_ms = 0

if tokens >= requested then
    tokens = tokens - requested
    allowed = 1
else
    local deficit = requested - tokens
    retry_after_ms = math.ceil((deficit / refill_rate) * 1000.0)
end

-- Auto-evict idle keys after 2x full-bucket refill duration (minimum 1s).
local ttl_ms = math.max(1000, math.ceil((capacity / refill_rate) * 2000.0))

-- Format with %.6f / %.0f to avoid Lua 5.1 default %.14g scientific rounding on microsecond timestamps.
redis.call('HSET', KEYS[1], 'tokens', string.format('%.6f', tokens), 'ts', string.format('%.0f', now_micros))
redis.call('PEXPIRE', KEYS[1], ttl_ms)

return { allowed, math.floor(tokens), retry_after_ms }
