-- KEYS：1 最近互动 ZSet，2 列表版本，3 当前笔记的 pending 状态。
-- ARGV：1 笔记 ID，2 事件 ID，3 版本 TTL（秒），4 pending TTL（秒），
--       5 读取到的旧 pending（不存在传空串）。顺序与新增脚本不同。
-- 返回 1 表示更新成功；0 表示 pending 已变化，调用方需重新读取后重试。
-- 数据库回源期间若另一个请求已修改同一条互动，放弃本次写入。
if (redis.call('GET', KEYS[3]) or '') ~= ARGV[5] then return 0 end
redis.call('SET', KEYS[2], ARGV[2], 'EX', tonumber(ARGV[3]))
-- 原子删除互动记录并登记最近一次缓存修改。
redis.call('ZREM', KEYS[1], ARGV[1])
if redis.call('EXISTS', KEYS[4]) == 1 then
    redis.call('SET', KEYS[4], redis.call('ZCARD', KEYS[1]) == 0 and 'empty' or 'nonempty',
            'EX', tonumber(ARGV[3]))
end
redis.call('SET', KEYS[3], ARGV[2] .. ':0', 'EX', tonumber(ARGV[4]))
return 1
