-- KEYS：1 最近点赞 ZSet，2 列表版本，3 初始化标记。
-- ARGV：1 读取数据库前的版本，2 TTL，之后每两个参数是一条数据库点赞的笔记 ID 和时间戳。
-- 版本变化时放弃旧快照，避免覆盖重建期间的新操作。
if (redis.call('GET', KEYS[2]) or '') ~= ARGV[1] then return 0 end
for i = 3, #ARGV, 2 do
    local pending = redis.call('GET', KEYS[1] .. ':pending:' .. ARGV[i])
    if pending and string.sub(pending, -2) == ':0' then
        redis.call('ZREM', KEYS[1], ARGV[i])
    else
        -- 保留请求链路先写入 ZSet 的较新时间戳。
        redis.call('ZADD', KEYS[1], 'NX', ARGV[i + 1], ARGV[i])
    end
end
local size = redis.call('ZCARD', KEYS[1])
if size > 200 then redis.call('ZREMRANGEBYRANK', KEYS[1], 0, size - 201) end
if redis.call('EXISTS', KEYS[1]) == 1 then redis.call('EXPIRE', KEYS[1], tonumber(ARGV[2])) end
redis.call('SET', KEYS[3], size == 0 and 'empty' or 'nonempty', 'EX', tonumber(ARGV[2]))
return 1
