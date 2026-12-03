-- KEYS：2 列表 ZSet，3 元数据 Hash；ARGV：起始下标、结束下标
local listKey = KEYS[2]
local metadataKey = KEYS[3]
local expireAt = tonumber(redis.call('HGET', metadataKey, 'expire_at'))
local expectedCount = tonumber(redis.call('HGET', metadataKey, 'cached_count'))
local actualCount = redis.call('ZCARD', listKey)
local serverTime = redis.call('TIME')
local nowMillis = tonumber(serverTime[1]) * 1000 + math.floor(tonumber(serverTime[2]) / 1000)

-- 旧元数据或不完整列表同样视为未命中；正常空列表以 count=0 区分。
if not expireAt or expireAt <= nowMillis or not expectedCount or expectedCount ~= actualCount then
    redis.call('DEL', listKey, metadataKey)
    return {}
end

-- 第一个返回值是整份 ZSet 的成员数（不是本页条数），供关注列表当总数使用
local result = {actualCount}
local members = redis.call('ZREVRANGE', listKey, ARGV[1], ARGV[2], 'WITHSCORES')
for _, value in ipairs(members) do
    result[#result + 1] = value
end
return result
