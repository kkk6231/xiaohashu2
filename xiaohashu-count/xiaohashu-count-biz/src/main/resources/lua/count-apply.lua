-- KEYS：1 目标计数 Hash，2 已初始化标记，3 目标在事件日期分片内的去重 Set。
-- ARGV：1 事件 JSON 数组（每项含 id 和 deltas），2 去重 Set 的 TTL（秒）。
-- 返回本次新处理的事件数；全为重复事件时返回 0，非法类型或数值返回 Redis 错误。
-- 脚本出错不会自动撤销已经执行的 Redis 写入，因此先完成校验，再统一写入。
-- 先完成类型、字段和数值检查，再写入计数和事件记录。
local dataType = redis.call('TYPE', KEYS[1]).ok
local initializedType = redis.call('TYPE', KEYS[2]).ok
local seenType = redis.call('TYPE', KEYS[3]).ok
if dataType ~= 'none' and dataType ~= 'hash' then return redis.error_reply('invalid count type') end
if initializedType ~= 'none' and initializedType ~= 'string' then return redis.error_reply('invalid initialized type') end
if seenType ~= 'none' and seenType ~= 'set' then return redis.error_reply('invalid seen type') end
if dataType == 'none' and (initializedType ~= 'none' or seenType ~= 'none') then
    return redis.error_reply('count data missing')
end
local events = cjson.decode(ARGV[1])
local retentionSeconds = tonumber(ARGV[2])
if not retentionSeconds or retentionSeconds <= 0 or retentionSeconds ~= math.floor(retentionSeconds) then
    return redis.error_reply('invalid seen retention')
end
local ids, batchSeen, values = {}, {}, {}
-- Lua number 的安全整数上限，防止浮点舍入造成计数错误。
local limit = 9007199254740991
for _, event in ipairs(events) do
    if not batchSeen[event.id]
            and redis.call('SISMEMBER', KEYS[3], event.id) == 0 then
        batchSeen[event.id] = true
        table.insert(ids, event.id)
        for field, delta in pairs(event.deltas) do
            if values[field] == nil then
                local raw = redis.call('HGET', KEYS[1], field)
                if raw and not string.match(raw, '^%-?%d+$') then return redis.error_reply('invalid counter value') end
                values[field] = tonumber(raw or '0')
                if not values[field] or math.abs(values[field]) > limit then return redis.error_reply('invalid counter value') end
            end
            if type(delta) ~= 'number' or delta ~= math.floor(delta) or math.abs(delta) > limit or
                (delta > 0 and values[field] > limit - delta) or
                (delta < 0 and values[field] < -limit - delta) then
                return redis.error_reply('invalid counter delta')
            end
            values[field] = values[field] + delta
        end
    end
end
if #ids == 0 then return 0 end
-- 保留内部负数，以便乱序到达的相反增量抵消；展示时的非负处理由读路径负责。
for field, value in pairs(values) do
    redis.call('HSET', KEYS[1], field, string.format('%.0f', value))
end
redis.call('SET', KEYS[2], '1')
redis.call('SADD', KEYS[3], unpack(ids))
redis.call('EXPIRE', KEYS[3], retentionSeconds)
return #ids
