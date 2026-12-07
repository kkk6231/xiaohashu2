-- KEYS：1 最近互动 ZSet，2 列表版本，3 当前笔记的 pending 状态。
-- ARGV：1 笔记 ID，2 时间戳 score，3 容量，4 列表与版本 TTL（秒），
--       5 事件 ID，6 pending TTL（秒），7 读取到的旧 pending（不存在传空串）。
-- 返回 1 表示更新成功；0 表示 pending 已变化，调用方需重新读取后重试。
-- 数据库回源期间若另一个请求已修改同一条互动，放弃本次写入。
if (redis.call('GET', KEYS[3]) or '') ~= ARGV[7] then return 0 end
redis.call('SET', KEYS[2], ARGV[5], 'EX', tonumber(ARGV[4]))
-- 原子写入最近互动列表，超过容量时只移除最早的记录。
redis.call('ZADD', KEYS[1], ARGV[2], ARGV[1])
local size = redis.call('ZCARD', KEYS[1])
local limit = tonumber(ARGV[3])
if size > limit then
    redis.call('ZREMRANGEBYRANK', KEYS[1], 0, size - limit - 1)
end
redis.call('EXPIRE', KEYS[1], tonumber(ARGV[4]))
if redis.call('EXISTS', KEYS[4]) == 1 then
    redis.call('SET', KEYS[4], 'nonempty', 'EX', tonumber(ARGV[4]))
end
redis.call('SET', KEYS[3], ARGV[5] .. ':1', 'EX', tonumber(ARGV[6]))
return 1
