#!/usr/bin/env python3
"""删除追溯验证数据（generate_trace_poc.py 生成的，ID 在 900000000000000000 ～ 900000000099999999）。
默认只统计；加 --apply 才删除（一个事务）。"""
import subprocess
import sys

CONTAINER = "wisdymes-dev-postgres-1"
RANGE = "between 900000000000000000 and 900000000099999999"
TABLES = ["planning.work_order_spec_item", "planning.work_order_spec_revision", "quality.hold_item", "quality.hold", "execution.genealogy_edge", "execution.defect_mark", "execution.pass_record", "execution.unit",
          "production.material_load", "inventory.stock_movement", "inventory.stock", "inventory.material_lot",
          "inventory.warehouse"]


def psql(sql):
    out = subprocess.run(["docker", "exec", "-i", CONTAINER, "sh", "-c",
                          'psql -U "$POSTGRES_USER" -d "$POSTGRES_DB" -At -v ON_ERROR_STOP=1'],
                         input=sql, capture_output=True, text=True)
    if out.returncode != 0:
        sys.exit(out.stderr)
    return out.stdout.strip().splitlines()


counts = {t: psql(f"select count(*) from {t} where id {RANGE};")[0] for t in TABLES}
for t, c in counts.items():
    print(f"{t}: {c}")
if "--apply" in sys.argv:
    # 库存流水有"只允许新增"的触发器（正式数据不能删）。这里只删验证数据自己的 ID 段，
    # 用 session_replication_role = replica 在本事务里跳过触发器（只在开发库用）
    psql("begin;\nset local session_replication_role = replica;\n"
         + "\n".join(f"delete from {t} where id {RANGE};" for t in TABLES)
         # 演示用的 v2 删掉以后，让 v1 重新生效
         + "\nupdate planning.work_order_spec_revision r set status = 'ACTIVE' where revision = 1 and status = 'SUPERSEDED'"
           " and not exists (select 1 from planning.work_order_spec_revision a where a.work_order_id = r.work_order_id"
           " and a.status = 'ACTIVE');"
         + "\ncommit;\n")
    print("已删除")
else:
    print("没有删除（加 --apply 才删除）")
