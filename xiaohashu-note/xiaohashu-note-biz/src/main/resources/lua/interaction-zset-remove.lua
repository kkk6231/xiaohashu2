-- 数据库回源期间若另一个请求已修改同一条互动，放弃本次写入。
if (redis.call('GET', KEYS[3]) or '') ~= ARGV[5] then return 0 end
redis.call('SET', KEYS[2], ARGV[2], 'EX', tonumber(ARGV[3]))
-- 原子删除互动记录并登记最近一次缓存修改。
redis.call('ZREM', KEYS[1], ARGV[1])
redis.call('SET', KEYS[3], ARGV[2] .. ':0', 'EX', tonumber(ARGV[4]))
return 1
