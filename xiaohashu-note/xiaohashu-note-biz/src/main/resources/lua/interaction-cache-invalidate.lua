-- KEYS：1 最近互动 ZSet，2 列表版本，3 当前笔记的 pending 状态。
-- ARGV：1 被拒绝的事件 ID，2 之前的 pending（不存在传空串），3 恢复 pending 的 TTL（秒）。
-- 返回 1 表示列表已失效；0 表示列表有后续修改，不能清理，但 pending 可能已经恢复。
-- 仅清除本次事件的短期状态，避免覆盖同一笔记的新操作。
local pending = redis.call('GET', KEYS[3])
if pending == ARGV[1] .. ':1' or pending == ARGV[1] .. ':0' then
    if ARGV[2] ~= '' then
        redis.call('SET', KEYS[3], ARGV[2], 'EX', tonumber(ARGV[3]))
    else
        redis.call('DEL', KEYS[3])
    end
end
-- 仅当整个列表没有后续修改时才失效列表。
if redis.call('GET', KEYS[2]) ~= ARGV[1] then return 0 end
redis.call('DEL', KEYS[1], KEYS[2])
return 1
