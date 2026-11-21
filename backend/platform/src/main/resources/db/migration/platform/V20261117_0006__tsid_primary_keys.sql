-- 主键从自增（1、2、3…）改成 TSID（2026-11-17 决策）。
-- TSID 是 64 位整数，仍然存成 bigint：
--   高 42 位：从 2026-01-01（UTC）起的毫秒数，够用约 139 年，所以主键大致按时间递增，插入性能和自增接近；
--   中 10 位：节点号（0～1023），每个数据库一个。中心库是 0，产线边缘库各用不同的号，
--            断网时各自生成、恢复后合并也不会重复。节点号用 alter database ... set mes.node_id = N 设置；
--   低 12 位：序号，同一毫秒内最多 4096 个。
-- 已有的数据保留原来的小号，和新的 TSID 不会冲突。
-- 新建表的主键写法：id bigint primary key default platform.next_id()

create sequence platform.id_seq;

create function platform.next_id() returns bigint
    language plpgsql volatile
as
$$
declare
    epoch_ms constant bigint := 1767225600000; -- 2026-01-01T00:00:00Z
    node     int := coalesce(nullif(current_setting('mes.node_id', true), ''), '0')::int;
    ms       bigint := floor(extract(epoch from clock_timestamp()) * 1000)::bigint - epoch_ms;
begin
    if node < 0 or node > 1023 then
        raise exception 'mes.node_id 必须在 0 到 1023 之间，现在是 %', node;
    end if;
    return (ms << 22) | (node::bigint << 12) | (nextval('platform.id_seq') % 4096);
end
$$;

-- 把所有表的自增主键改成默认取 TSID
do
$$
declare
    t record;
begin
    for t in select table_schema, table_name, column_name
             from information_schema.columns
             where is_identity = 'YES' and table_schema in ('platform', 'masterdata')
        loop
            execute format('alter table %I.%I alter column %I drop identity', t.table_schema, t.table_name, t.column_name);
            execute format('alter table %I.%I alter column %I set default platform.next_id()',
                           t.table_schema, t.table_name, t.column_name);
        end loop;
end
$$;
