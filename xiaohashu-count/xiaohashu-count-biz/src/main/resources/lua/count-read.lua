-- KEYS：1 目标计数 Hash，2 已初始化标记。ARGV：按返回顺序排列的字段名称。
-- 返回 {'ok', 字段值...}；已初始化但 Hash 丢失时返回 {'missing'}，不能当作零计数。
-- 同一目标原子检查数据和去重记录，返回状态及各字段字符串。
local dataType = redis.call('TYPE', KEYS[1]).ok
local initializedType = redis.call('TYPE', KEYS[2]).ok
if dataType ~= 'none' and dataType ~= 'hash' then return redis.error_reply('invalid count type') end
if initializedType ~= 'none' and initializedType ~= 'string' then return redis.error_reply('invalid initialized type') end
if dataType == 'none' and initializedType ~= 'none' then return {'missing'} end
local result = {'ok'}
for _, field in ipairs(ARGV) do
    result[#result + 1] = redis.call('HGET', KEYS[1], field) or '0'
end
return result
