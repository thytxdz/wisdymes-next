#!/usr/bin/env python3
"""
追溯验证数据（2026-11-29，追溯与报工报料专题讨论）。

用 ACC CV13 的批次 B261126001（订单 PO2611260001 的 4 个工单）生成一套完整的模拟生产数据，
验证"时间窗 + 谱系边"的追溯模型：

  正极：胶液罐 2 → 浆料罐 3（第 3 卷涂布卷在换罐过渡窗口，关联前后两罐，标"过渡"）+ 陶瓷浆料 1
        → 涂布卷 4（贴标：第 2 卷 42 m 空箔、第 4 卷 77.5 m 漏箔）
        → 辊压卷：1:1、断带 1→2（60 m + 40 m）、接带 2→1（辊压自己在第 1 卷 63 m 贴标膜高）
        → 模切卷（模切分切一体，1 分 2，单位 EA，2.5 m/EA）
  负极：胶液罐 1 → 浆料罐 2 → 涂布卷 4 → 辊压卷 4 → 模切卷 8
  卷绕：4 台卷绕机，各 60 个卷芯；WIND-04 模拟"设备报不了卷号"，换卷前后 3 个卷芯两卷都算，标"可能"；
        遇到贴标切断剔除（补上缺陷标记的剔除信息）；2 个卷芯卷绕 NG
  配对 A+B→A，SOFT 换成电芯码，注液；化成段到分选；1 个电芯 HIPOT NG、1 个 OCV2 报废，最后 20 个还在老化
  原材料：PVDF、NMP、铝箔、铜箔、隔膜、电解液按上料时间窗记在 production.material_load，库存流水（线边收料、上料、下料、消耗）记在 inventory
  过站参数按工序参数定义（按产品采集的产品特性、过程特性）生成，有工艺标准上下限的在范围内，NG 的第一个超限

全部数据的 ID 在 900000000000000000 ～ 900000000099999999 之间，删除用 delete_trace_poc.py。
默认只打印统计；加 --apply 才写入开发库（一个事务）。
"""
import json
import subprocess
import sys
import uuid
from datetime import datetime, timedelta, timezone

CONTAINER = "wisdymes-dev-postgres-1"
POC_EVENT = "c0de2911-0000-4000-8000-000000000001"
BATCH_CODE = "B261126001"
ORDER_PREFIX = "PO2611260001-"
TZ = timezone(timedelta(hours=1))  # 巴黎 11 月是 UTC+1
WAREHOUSE_LS = 119497460178487543  # 线边库 LS-M1-C（上料记录要有来源线边库）

_next = [900000000000000000]


def nid():
    _next[0] += 1
    return _next[0]


def psql(sql):
    out = subprocess.run(
        ["docker", "exec", "-i", CONTAINER, "sh", "-c",
         'psql -U "$POSTGRES_USER" -d "$POSTGRES_DB" -At -F "|" -v ON_ERROR_STOP=1'],
        input=sql, capture_output=True, text=True)
    if out.returncode != 0:
        sys.exit(out.stderr)
    return [line.split("|") for line in out.stdout.strip().splitlines() if line]


def t(day, hhmm, plus_min=0.0):
    h, m = map(int, hhmm.split(":"))
    return datetime(2026, 11, day, h, m, tzinfo=TZ) + timedelta(minutes=plus_min)


# ---------------------------------------------------------------- 主数据
def load_masterdata():
    md = {}
    rows = psql(f"""
        select w.code, w.id, w.material_id, s.id, s.operation_id, s.operation_code, s.output_material_id, s.seq,
               s.segment_no
          from planning.work_order w join planning.work_order_step s on s.work_order_id = w.id
         where w.code like '{ORDER_PREFIX}%' and s.segment_kind = 'SEGMENT'
         order by w.code, s.segment_no, s.seq""")
    md["wo"], md["step"] = {}, {}
    for wo, woid, mat, sid, opid, opcode, outmat, _, _ in rows:
        md["wo"][wo[-1]] = {"id": int(woid), "material": int(mat)}
        md["step"][opcode] = {"id": int(sid), "op": int(opid), "wo": wo[-1],
                              "out": int(outmat) if outmat else int(mat)}
    md["batch"] = int(psql(f"select id from planning.batch where code = '{BATCH_CODE}'")[0][0])
    md["station"] = {}
    for opcode, stid, line, eqs in psql("""
        select o.code, st.id, st.parent_id,
               coalesce((select string_agg(e.code || ':' || e.id, ',' order by e.code) from masterdata.equipment_station es
                          join masterdata.equipment e on e.id = es.equipment_id and not e.deleted where es.station_id = st.id), '')
          from masterdata.plant_unit st join masterdata.operation o on o.id = st.operation_id
         where st.kind = 'STATION' and not st.deleted order by st.code"""):
        eq = {}
        for pair in filter(None, eqs.split(",")):
            c, i = pair.split(":")
            eq[c] = int(i)
        md["station"].setdefault(opcode, []).append({"id": int(stid), "line": int(line), "eq": eq})
    md["shift"] = {c: int(i) for i, c in psql("select id, code from masterdata.work_shift where code in ('D','N')")}
    md["mat"] = {c: int(i) for i, c in psql("select id, code from masterdata.material where not deleted")}
    md["point"] = {}
    for pid, code, eqs in psql("""
        select fp.id, fp.code, coalesce(fp.equipment_id::text,
               (select string_agg(equipment_id::text, ',') from masterdata.feeding_point_equipment where point_id = fp.id))
          from masterdata.feeding_point fp where not fp.deleted"""):
        md["point"][code] = {"id": int(pid), "eq": [int(x) for x in eqs.split(",")] if eqs else []}
    md["params"] = {}
    for opcode, code, ptype, dtype, lo, hi in psql("""
        select o.code, p.code, p.param_type, p.data_type, i.lower_limit, i.upper_limit
          from masterdata.operation_param p join masterdata.operation o on o.id = p.operation_id
          left join masterdata.process_standard_item i on i.param_id = p.id
          left join masterdata.process_standard s on s.id = i.standard_id and s.status = 'ACTIVE'
         where p.collect_mode = 'PER_UNIT' order by o.code, p.sort_order, p.code"""):
        md["params"].setdefault(opcode, []).append(
            {"code": code, "type": ptype, "dtype": dtype, "lo": float(lo) if lo else None, "hi": float(hi) if hi else None})
    md["location"] = {int(fp): int(i) for i, fp in psql(
        "select id, feeding_point_id from inventory.warehouse where kind = 'FEEDING_POINT' and not deleted")}
    return md


# ---------------------------------------------------------------- 生成
class Gen:
    def __init__(self, md):
        self.md = md
        self.units, self.passes, self.edges, self.marks = [], [], [], []
        self.lots, self.loads, self.locations = [], [], []
        self.by_code = {}

    # 在制品
    def unit(self, code, opcode, born, qty, uom):
        s = self.md["step"][opcode]
        u = {"id": nid(), "code": code, "material": s["out"], "wo": self.md["wo"][s["wo"]]["id"], "qty": qty,
             "uom": uom, "created": born, "state": "WAITING", "last": None}
        self.units.append(u)
        self.by_code[code] = u
        return u

    def station(self, opcode, eqcode=None):
        st = self.md["station"][opcode][0]
        if eqcode:
            for cand in self.md["station"][opcode]:
                if eqcode in cand["eq"]:
                    st = cand
        eqid = st["eq"].get(eqcode) if eqcode else (next(iter(st["eq"].values())) if st["eq"] else 0)
        return st, eqid or 0

    def pass_(self, u, opcode, eqcode, tin, tout, qty=None, result="OK", ng=None, params=None, wo=None):
        s = self.md["step"][opcode]
        st, eqid = self.station(opcode, eqcode)
        local = tin.astimezone(TZ)
        hour = local.hour
        shift = "D" if 8 <= hour < 20 else "N"
        day = local.date() if hour >= 8 else (local - timedelta(days=1)).date()
        p = {"id": nid(), "in": tin, "out": tout, "unit": u, "wo": self.md["wo"][s["wo"]]["id"], "step": s["id"],
             "op": s["op"], "line": st["line"], "station": st["id"], "eq": eqid, "day": day,
             "shift": self.md["shift"][shift], "result": result, "ng": ng,
             "params": self.values(opcode, result, len(self.passes)) if tout else {},
             "qty": qty if qty is not None else (u["qty"] if u["uom"] != "EA" else 1), "uom": u["uom"]}
        self.passes.append(p)
        u["last"] = p
        u["wo"] = p["wo"]
        if result == "NG":
            u["state"] = "HOLD_NG"
        return p

    def values(self, opcode, result, seed):
        """按工序参数定义生成设备上报的值：有上下限的在范围内（NG 时第一个超限），没有的给一个看起来合理的数"""
        out, broke = {}, result != "NG"
        for i, p in enumerate(self.md["params"].get(opcode, [])):
            k = ((seed * 31 + i * 17) % 97) / 97.0
            if p["dtype"] == "TEXT":
                out[p["code"]] = "OK"
                continue
            lo, hi = p["lo"], p["hi"]
            if lo is not None and hi is not None:
                v = lo + (hi - lo) * (0.15 + 0.7 * k)
                if not broke:
                    v, broke = hi + (hi - lo) * 0.3, True
            elif hi is not None:
                v = hi * (0.3 + 0.5 * k)
                if not broke:
                    v, broke = hi * 1.4, True
            elif lo is not None:
                v = lo * (1.1 + 0.4 * k)
                if not broke:
                    v, broke = lo * 0.6, True
            else:
                v = 10 + 90 * k
            out[p["code"]] = f"{v:.3f}".rstrip("0").rstrip(".")
        return out

    def edge(self, parent, child, relation, opcode, at, certainty="CONFIRMED", qty=None, uom=None, eqcode=None):
        _, eqid = self.station(opcode, eqcode)
        self.edges.append({"id": nid(), "p": parent, "c": child, "rel": relation, "cert": certainty,
                           "op": self.md["step"][opcode]["op"], "eq": eqid or None, "qty": qty, "uom": uom, "at": at})

    def mark(self, u, opcode, eqcode, code, pos, length_mm, at):
        _, eqid = self.station(opcode, eqcode)
        m = {"id": nid(), "unit": u, "op": self.md["step"][opcode]["op"], "eq": eqid, "code": code, "pos": pos,
             "len": length_mm, "at": at, "removed": None}
        self.marks.append(m)
        return m

    def load(self, point_code, material_code, lot_no, qty, consumed, opcode, start, end):
        pt = self.md["point"][point_code]
        mat = self.md["mat"][material_code]
        lot = next((l for l in self.lots if l["no"] == lot_no and l["mat"] == mat), None)
        if lot is None:
            lot = {"id": nid(), "no": lot_no, "mat": mat}
            self.lots.append(lot)
        loc = self.md["location"].get(pt["id"])
        if loc is None:
            loc = nid()
            self.md["location"][pt["id"]] = loc
            self.locations.append({"id": loc, "code": "@" + point_code, "point": pt["id"]})
        s = self.md["step"][opcode]
        st, _ = self.station(opcode)
        self.loads.append({"id": nid(), "point": pt["id"], "pcode": point_code, "loc": loc, "eq": pt["eq"],
                           "line": st["line"], "op": s["op"], "lot": lot, "qty": qty, "consumed": consumed,
                           "wo": self.md["wo"][s["wo"]]["id"], "start": start, "end": end})

    # ------------------------------------------------------------ 电极段
    def electrode(self):
        D = 27
        # ---- 正极：胶液、浆料、陶瓷
        self.load("EQ001-PVDF", "MBD0074", "PVDF-1127-A", 50, 32, "C-GLUE", t(D, "00:00"), t(D, "12:00"))
        self.load("EQ001-NMP", "BASL000001", "NMP-1127-A", 1000, 1000, "C-GLUE", t(D, "00:00"), t(D, "05:00"))
        self.load("EQ001-NMP", "BASL000001", "NMP-1127-B", 1000, 620, "C-GLUE", t(D, "05:00"), t(D, "18:00"))
        cce = self.unit("CCE1127-01", "C-CERA", t(D, "00:00"), 200, "kg")
        self.pass_(cce, "C-CERA", "EQ001", t(D, "00:00"), t(D, "01:30"), params={"粘度(mPa·s)": "3200", "固含量(%)": "42.1"})
        g1 = self.unit("CGL1127-01", "C-GLUE", t(D, "00:30"), 400, "kg")
        self.pass_(g1, "C-GLUE", "EQ001", t(D, "00:30"), t(D, "02:00"), params={"粘度(mPa·s)": "5100"})
        g2 = self.unit("CGL1127-02", "C-GLUE", t(D, "05:30"), 400, "kg")
        self.pass_(g2, "C-GLUE", "EQ001", t(D, "05:30"), t(D, "07:00"), params={"粘度(mPa·s)": "4980"})
        sl = []
        for i, (a, b, glue) in enumerate([("02:00", "04:30", g1), ("04:30", "07:00", g1), ("07:00", "09:30", g2)], 1):
            s = self.unit(f"CSL1127-0{i}", "C-MIX", t(D, a), 900, "kg")
            self.pass_(s, "C-MIX", "EQ001", t(D, a), t(D, b),
                       params={"粘度(mPa·s)": str(6800 + 120 * i), "固含量(%)": f"{60.5 + 0.2 * i:.1f}", "细度(μm)": "15"})
            self.edge(glue, s, "CONSUME", "C-MIX", t(D, b), qty=200, uom="kg")
            sl.append(s)
        for u in [g1, g2, cce] + sl:
            u["state"] = "DONE"
        # ---- 正极涂布：4 卷，每卷 100 m
        self.load("EQ003-UA", "MAL0392", "AL-1127-01", 2000, 200, "C-COAT", t(D, "04:50"), t(D, "08:00"))
        self.load("EQ003-UB", "MAL0392", "AL-1127-02", 2000, 200, "C-COAT", t(D, "08:00"), t(D, "11:10"))
        cct = []
        times = [("05:00", "06:30"), ("06:30", "08:00"), ("08:00", "09:30"), ("09:30", "11:00")]
        for i, (a, b) in enumerate(times, 1):
            r = self.unit(f"CCT1127-0{i}", "C-COAT", t(D, a), 100, "m")
            self.pass_(r, "C-COAT", "EQ003", t(D, a), t(D, b), qty=100,
                       params={"面密度(mg/cm²)": f"{21.2 + 0.05 * i:.2f}", "涂布速度(m/min)": "45", "烘箱温度(℃)": "115"})
            self.edge(cce, r, "CONSUME", "C-COAT", t(D, b), qty=20, uom="kg")
            cct.append(r)
            r["state"] = "DONE"
        # 浆料：SL1 → 卷 1、2；8:00 换 SL2 → 卷 3 在过渡窗口（管道和罐底残料）；10:15 换 SL3 → 卷 4 用了 SL2 和 SL3
        self.edge(sl[0], cct[0], "CONSUME", "C-COAT", t(D, "06:30"), qty=180, uom="kg")
        self.edge(sl[0], cct[1], "CONSUME", "C-COAT", t(D, "08:00"), qty=180, uom="kg")
        self.edge(sl[1], cct[2], "CONSUME", "C-COAT", t(D, "09:30"), qty=180, uom="kg")
        self.edge(sl[0], cct[2], "CONSUME", "C-COAT", t(D, "09:30"), certainty="TRANSITION")
        self.edge(sl[1], cct[3], "CONSUME", "C-COAT", t(D, "11:00"), qty=90, uom="kg")
        self.edge(sl[2], cct[3], "CONSUME", "C-COAT", t(D, "11:00"), qty=90, uom="kg")
        m_c2 = self.mark(cct[1], "C-COAT", "EQ003", "空箔", 42.0, 20, t(D, "07:10"))
        m_c4 = self.mark(cct[3], "C-COAT", "EQ003", "漏箔", 77.5, 35, t(D, "10:40"))
        # ---- 正极辊压：1:1、断带 1→2、接带 2→1
        rs1 = self.unit("CRS1127-01", "C-RS", t(D, "06:40"), 100, "m")
        self.pass_(rs1, "C-RS", "EQ009", t(D, "06:40"), t(D, "07:40"), qty=100, params={"压实密度(g/cm³)": "2.45", "厚度(μm)": "142"})
        self.edge(cct[0], rs1, "CONSUME", "C-RS", t(D, "07:40"), qty=100, uom="m", eqcode="EQ009")
        m_r1 = self.mark(rs1, "C-RS", "EQ009", "膜高", 63.0, 15, t(D, "07:20"))
        rs2a = self.unit("CRS1127-02A", "C-RS", t(D, "08:10"), 60, "m")
        self.pass_(rs2a, "C-RS", "EQ009", t(D, "08:10"), t(D, "08:40"), qty=60, params={"压实密度(g/cm³)": "2.44", "厚度(μm)": "141"})
        rs2b = self.unit("CRS1127-02B", "C-RS", t(D, "08:45"), 40, "m")
        self.pass_(rs2b, "C-RS", "EQ009", t(D, "08:45"), t(D, "09:15"), qty=40, params={"压实密度(g/cm³)": "2.46", "厚度(μm)": "142"})
        self.edge(cct[1], rs2a, "SPLIT", "C-RS", t(D, "08:40"), qty=60, uom="m", eqcode="EQ009")
        self.edge(cct[1], rs2b, "SPLIT", "C-RS", t(D, "09:15"), qty=40, uom="m", eqcode="EQ009")
        rs3 = self.unit("CRS1127-03", "C-RS", t(D, "11:10"), 200, "m")
        self.pass_(rs3, "C-RS", "EQ011", t(D, "11:10"), t(D, "12:40"), qty=200, params={"压实密度(g/cm³)": "2.45", "厚度(μm)": "142"})
        self.edge(cct[2], rs3, "MERGE", "C-RS", t(D, "12:40"), qty=100, uom="m", eqcode="EQ011")
        self.edge(cct[3], rs3, "MERGE", "C-RS", t(D, "12:40"), qty=100, uom="m", eqcode="EQ011")
        for u in (rs1, rs2a, rs2b, rs3):
            u["state"] = "DONE"
        # ---- 正极模切（分切模切一体，1 分 2，2.5 m/EA）
        cdc = {}
        for rs, a, b in [(rs1, "08:00", "09:00"), (rs2a, "09:00", "09:30"), (rs2b, "09:30", "10:00"), (rs3, "13:00", "15:00")]:
            ea = int(rs["qty"] / 2.5)
            for lane in (1, 2):
                code = rs["code"].replace("CRS", "CDC") + f"-{lane}"
                d = self.unit(code, "C-DIE", t(D, a), ea, "EA")
                self.pass_(d, "C-DIE", "EQ013", t(D, a), t(D, b), qty=ea, params={"毛刺(μm)": "8", "极耳间距补偿": "ON"})
                self.edge(rs, d, "SPLIT", "C-DIE", t(D, b), qty=rs["qty"], uom="m")
                d["ea_len"] = 2.5
                cdc[code] = d
        # ---- 负极
        self.load("EQ004-UA", "MCU0744", "CU-1127-01", 3000, 440, "A-COAT", t(D, "04:20"), t(D, "11:00"))
        ag = self.unit("AGL1127-01", "A-GLUE", t(D, "00:00"), 500, "kg")
        self.pass_(ag, "A-GLUE", "EQ002", t(D, "00:00"), t(D, "01:30"), params={"粘度(mPa·s)": "2600"})
        asl = []
        for i, (a, b) in enumerate([("01:30", "04:00"), ("04:00", "06:30")], 1):
            s = self.unit(f"ASL1127-0{i}", "A-MIX", t(D, a), 900, "kg")
            self.pass_(s, "A-MIX", "EQ002", t(D, a), t(D, b), params={"粘度(mPa·s)": str(3500 + 80 * i), "固含量(%)": "48.5"})
            self.edge(ag, s, "CONSUME", "A-MIX", t(D, b), qty=250, uom="kg")
            asl.append(s)
        for u in [ag] + asl:
            u["state"] = "DONE"
        adc = {}
        for i, (a, b) in enumerate([("04:30", "06:00"), ("06:00", "07:30"), ("07:30", "09:00"), ("09:00", "10:30")], 1):
            r = self.unit(f"ACT1127-0{i}", "A-COAT", t(D, a), 110, "m")
            self.pass_(r, "A-COAT", "EQ004", t(D, a), t(D, b), qty=110, params={"面密度(mg/cm²)": "10.1", "涂布速度(m/min)": "50"})
            self.edge(asl[0] if i <= 2 else asl[1], r, "CONSUME", "A-COAT", t(D, b), qty=160, uom="kg")
            rr = self.unit(f"ARS1127-0{i}", "A-RS", t(D, b, 10), 110, "m")
            self.pass_(rr, "A-RS", "EQ010", t(D, b, 10), t(D, b, 70), qty=110, params={"压实密度(g/cm³)": "1.62"})
            self.edge(r, rr, "CONSUME", "A-RS", t(D, b, 70), qty=110, uom="m", eqcode="EQ010")
            for lane in (1, 2):
                d = self.unit(f"ADC1127-0{i}-{lane}", "A-DIE", t(D, b, 80), 44, "EA")
                self.pass_(d, "A-DIE", None, t(D, b, 80), t(D, b, 120), qty=44, params={"毛刺(μm)": "9"})
                self.edge(rr, d, "SPLIT", "A-DIE", t(D, b, 120), qty=110, uom="m")
                d["ea_len"] = 2.5
                adc[d["code"]] = d
            r["state"] = rr["state"] = "DONE"
        return cdc, adc, {"c2": m_c2, "c4": m_c4, "r1": m_r1}

    # ------------------------------------------------------------ 卷绕
    def winding(self, cdc, adc, marks):
        D = 27
        plan = [  # 卷绕机、正极模切卷顺序、负极模切卷顺序、是否报卷号
            ("EQ023", ["CDC1127-01-1", "CDC1127-02A-1"], ["ADC1127-01-1", "ADC1127-02-1"], True),
            ("EQ024", ["CDC1127-01-2", "CDC1127-02A-2"], ["ADC1127-01-2", "ADC1127-02-2"], True),
            ("EQ025", ["CDC1127-02B-1", "CDC1127-03-1"], ["ADC1127-03-1", "ADC1127-04-1"], True),
            ("EQ026", ["CDC1127-02B-2", "CDC1127-03-2"], ["ADC1127-03-2", "ADC1127-04-2"], False),
        ]
        # 贴标位置换算到模切卷上的第几个 EA（缺陷横跨整个宽度，两条都有）
        mark_ea = {"CDC1127-02A": (marks["c2"], int(42.0 / 2.5)), "CDC1127-01": (marks["r1"], int(63.0 / 2.5))}
        removed = {}
        jr_by_winder = {}
        seq = 0
        for w, (eq, cats, ans, reports) in enumerate(plan):
            jrs = []
            used = {"c": [cats[0], 0], "a": [ans[0], 0]}
            change_at = {}
            now = t(D, "16:00", w * 1.5)
            produced = 0
            while produced < 60:
                for side, rolls, pool in (("c", cats, cdc), ("a", ans, adc)):
                    code, n = used[side]
                    if n >= pool[code]["qty"]:
                        nxt = rolls[rolls.index(code) + 1]
                        pool[code]["state"] = "DONE"
                        used[side] = [nxt, 0]
                        change_at[side] = produced
                # 遇到贴标：切断剔除这一段，浪费 1 EA，重新开始
                ccode, cn = used["c"]
                base = ccode.rsplit("-", 1)[0]
                if base in mark_ea and cn == mark_ea[base][1] and (base, ccode) not in removed:
                    m = mark_ea[base][0]
                    removed[(base, ccode)] = True
                    if m["removed"] is None:
                        m["removed"] = {"at": now, "op": self.md["step"]["WIND"]["op"],
                                        "eq": self.station("WIND", eq)[1], "unit": ccode, "waste": 1}
                    else:
                        m["removed"]["unit"] += "," + ccode
                        m["removed"]["waste"] += 1
                    used["c"][1] += 1
                    used["a"][1] += 1
                    now += timedelta(minutes=3)
                    continue
                seq += 1
                jr = self.unit(f"JR1127{seq:05d}", "WIND", now, 1, "EA")
                ng = produced in (17,) and w in (1, 2)  # 2 个卷芯卷绕 NG（对齐度）
                self.pass_(jr, "WIND", eq, now, now + timedelta(minutes=5), result="NG" if ng else "OK",
                           ng="WIND-ALIGN" if ng else None,
                           params={"卷绕张力(N)": "1.8", "对齐度(mm)": "0.62" if ng else "0.18", "卷芯厚度(mm)": "12.4"})
                jr["c_roll"], jr["a_roll"], jr["idx"] = used["c"][0], used["a"][0], produced
                for side in ("c", "a"):
                    used[side][1] += 1
                jrs.append(jr)
                produced += 1
                now += timedelta(minutes=6)
            # 谱系边：卷芯 ← 正极模切卷、负极模切卷
            for jr in jrs:
                out = jr["last"]["out"]
                for side, rolls, pool in (("c", cats, cdc), ("a", ans, adc)):
                    roll = jr[f"{side}_roll"]
                    k = change_at.get(side)
                    boundary = k is not None and k - 3 <= jr["idx"] < k + 3
                    if reports or not boundary:
                        self.edge(pool[roll], jr, "CONSUME", "WIND", out, qty=1, uom="EA", eqcode=eq)
                    else:
                        # 设备没报卷号，换卷前后 3 个卷芯：两卷都算，标"可能"
                        for r in rolls[:2]:
                            self.edge(pool[r], jr, "CONSUME", "WIND", out, certainty="POSSIBLE", eqcode=eq)
            for side, pool in (("c", cdc), ("a", adc)):
                code, n = used[side]
                pool[code]["qty"] = pool[code]["qty"] - n  # 剩余 EA
                pool[code]["state"] = "WAITING" if pool[code]["qty"] > 0 else "DONE"
            # 隔膜：每台卷绕机两个放卷位；WIND-01 在 18:30 换了一卷隔膜
            sep_a = f"SEP-1127-0{1 if w < 2 else 2}"
            if w == 0:
                self.load(f"{eq}-S1", "MSP0415", sep_a, 2000, 1100, "WIND", t(D, "15:50"), t(D, "18:30"))
                self.load(f"{eq}-S1", "MSP0415", "SEP-1127-03", 2000, 900, "WIND", t(D, "18:30"), t(D, "23:30"))
            else:
                self.load(f"{eq}-S1", "MSP0415", sep_a, 2000, 1900, "WIND", t(D, "15:50"), t(D, "23:30"))
            self.load(f"{eq}-S2", "MSP0415", "SEP-1127-04", 2000, 1900, "WIND", t(D, "15:50"), t(D, "23:30"))
            jr_by_winder[eq] = jrs
        return jr_by_winder

    # ------------------------------------------------------------ 装配、化成
    def assembly(self, jr_by_winder):
        ok = {eq: [j for j in js if j["last"]["result"] == "OK"] for eq, js in jr_by_winder.items()}
        pairs = list(zip(ok["EQ023"], ok["EQ024"])) + list(zip(ok["EQ025"], ok["EQ026"]))
        pairs.sort(key=lambda p: p[0]["last"]["out"])
        self.load("DEMO-ELYTE-01", "MEL0067", "ELY-1127-01", 200000, 15000, "INJ1", t(27, "18:00"), t(28, "03:00"))
        self.load("DEMO-ELYTE-01", "MEL0067", "ELY-1128-02", 200000, 15000, "INJ1", t(28, "03:00"), t(28, "12:00"))
        cells = []
        for n, (a, b) in enumerate(pairs, 1):
            t0 = max(a["last"]["out"], b["last"]["out"]) + timedelta(minutes=10)
            for jr in (a, b):
                self.pass_(jr, "XRAY", "EQ035", t0, t0 + timedelta(minutes=1), params={"Overhang(mm)": "1.2"})
                self.pass_(jr, "HPRESS", "EQ037", t0 + timedelta(minutes=2), t0 + timedelta(minutes=4),
                           params={"压力(MPa)": "1.5", "温度(℃)": "85"})
            tp = t0 + timedelta(minutes=8)
            self.pass_(a, "PAIR", "EQ039", tp, tp + timedelta(minutes=1), params={"配对码": b["code"]})
            self.edge(b, a, "MERGE", "PAIR", tp + timedelta(minutes=1), qty=1, uom="EA", eqcode="EQ039")
            b["state"] = "DONE"
            self.pass_(a, "USW", "EQ041", tp + timedelta(minutes=3), tp + timedelta(minutes=4), params={"焊接能量(J)": "320"})
            ts = tp + timedelta(minutes=6)
            cell = self.unit(f"CV13A1127{n:05d}", "SOFT", ts, 1, "EA")
            self.pass_(cell, "SOFT", "EQ043", ts, ts + timedelta(minutes=2),
                       params={"焊接拉力(N)": "56", "刻码等级": "A", "卷芯码": a["code"]})
            self.edge(a, cell, "RENAME", "SOFT", ts + timedelta(minutes=2), qty=1, uom="EA", eqcode="EQ043")
            a["state"] = "DONE"
            tc = ts + timedelta(minutes=4)
            flow = [("MYLAR", "EQ045", 2, {}), ("CODE", "SIM-EQ-CODE", 1, {}), ("INSERT", "EQ047", 2, {}),
                    ("TOPW", "EQ049", 3, {"焊接功率(W)": "2800"}), ("HIPOT", "SIM-EQ-HIPOT", 1, {"绝缘电阻(MΩ)": "520"}),
                    ("HE1", "EQ051", 3, {"漏率(Pa·m³/s)": "2.1E-7"}), ("BAKE", "EQ054", 240, {"水分(ppm)": "180"}),
                    ("INJ1", "EQ058" if n % 2 else "EQ059", 3, {"注液量(g)": "251.2"})]
            stopped = False
            for op, eq, dur, prm in flow:
                ng = (op == "HIPOT" and n == 7)
                self.pass_(cell, op, eq, tc, tc + timedelta(minutes=dur), result="NG" if ng else "OK",
                           ng="HIPOT-LOW" if ng else None, params=dict(prm, **({"绝缘电阻(MΩ)": "35"} if ng else {})))
                tc += timedelta(minutes=dur + 2)
                if ng:
                    stopped = True
                    break
            cell["t"] = tc
            if not stopped:
                cells.append(cell)
        return cells

    def formation(self, cells):
        flow = [("SOAK", 240), ("PRECH", 90), ("OCV1", 2), ("INJ2", 3), ("PIN", 2), ("HE2", 3), ("AGING", 600),
                ("OCV2", 2), ("GRADE", 30), ("OCV3", 2), ("DCIR", 3), ("FILM", 2), ("SORT", 1)]
        for n, cell in enumerate(cells, 1):
            tc = cell["t"] + timedelta(minutes=30)
            last_op = "SORT" if n <= len(cells) - 20 else "AGING"
            for op, dur in flow:
                if op == "AGING" and last_op == "AGING":
                    p = self.pass_(cell, op, None, tc, None, params={})
                    p["result"] = None
                    cell["state"] = "IN_PROCESS"
                    break
                ng = (op == "OCV2" and n == 33)
                self.pass_(cell, op, None, tc, tc + timedelta(minutes=dur), result="NG" if ng else "OK",
                           ng="OCV2-K" if ng else None,
                           params={"电压(V)": "3.312" if op.startswith("OCV") else "", "K值(mV/d)": "0.08"}
                           if op.startswith("OCV") else {})
                tc += timedelta(minutes=dur + 5)
                if ng:
                    cell["state"] = "SCRAPPED"
                    break
            else:
                cell["state"] = "DONE"

    def run(self):
        cdc, adc, marks = self.electrode()
        jrs = self.winding(cdc, adc, marks)
        cells = self.assembly(jrs)
        self.formation(cells)
        # Marking（质量冻结单）：HIPOT NG 的电芯、漏箔还没剔除的涂布卷
        self.holds = [
            ("QH1127001", "INSPECTION_FAIL", "HIPOT 绝缘电阻 35 MΩ，低于下限", t(28, "01:30"), "CV13A112700007"),
            ("QH1127002", "PROCESS_ABNORMAL", "涂布 77.5 m 漏箔，下游卷绕前确认剔除", t(27, "11:20"), "CCT1127-04"),
        ]

    # ------------------------------------------------------------ SQL
    # 工单工艺快照：正极工单 -3 在 11-27 07:55 升到 v2（收紧 A 面面密度），之后的过站记 v2，其他都是 v1
    SPEC_V2_AT = datetime(2026, 11, 27, 7, 55, tzinfo=TZ)

    def spec_rev(self, p):
        return 2 if p["wo"] == self.md["wo"]["3"]["id"] and p["in"] >= self.SPEC_V2_AT else 1

    def spec_sql(self, q):
        wo = self.md["wo"]["3"]["id"]
        rid = nid()
        return [
            "update planning.work_order_spec_revision set status = 'SUPERSEDED' "
            f"where work_order_id = {wo} and revision = 1;",
            "insert into planning.work_order_spec_revision (id, work_order_id, revision, status, standard_id, "
            "standard_revision, reason, created_by, created_at) select "
            f"{rid}, work_order_id, 2, 'ACTIVE', standard_id, standard_revision, "
            "'客户要求收紧 A 面面密度（15.80～16.30）', 'trace-poc', "
            f"{q(self.SPEC_V2_AT)} from planning.work_order_spec_revision where work_order_id = {wo} and revision = 1;",
            "insert into planning.work_order_spec_item (id, revision_id, operation_id, kind, recipe_type, recipe_revision, "
            "equipment_model_code, equipment_recipe_code, param_id, param_code, param_names, unit, lower_limit, target, "
            "upper_limit, target_text, sort_order) select "
            f"{_next[0] + 1} + row_number() over (order by i.sort_order), {rid}, i.operation_id, i.kind, i.recipe_type, "
            "i.recipe_revision, i.equipment_model_code, i.equipment_recipe_code, i.param_id, i.param_code, i.param_names, "
            "i.unit, case when i.param_code = 'PC009' and i.kind = 'LIMIT' and i.operation_id = "
            f"{self.md['step']['C-COAT']['op']} then 15.80 else i.lower_limit end, i.target, "
            "case when i.param_code = 'PC009' and i.kind = 'LIMIT' and i.operation_id = "
            f"{self.md['step']['C-COAT']['op']} then 16.30 else i.upper_limit end, i.target_text, i.sort_order "
            "from planning.work_order_spec_item i join planning.work_order_spec_revision r on r.id = i.revision_id "
            f"where r.work_order_id = {wo} and r.revision = 1;",
        ]

    def sql(self):
        def q(v):
            if v is None:
                return "null"
            if isinstance(v, datetime):
                return "'" + v.isoformat() + "'"
            if isinstance(v, (int, float)):
                return str(v)
            return "'" + str(v).replace("'", "''") + "'"

        now = datetime.now(TZ)
        out = ["begin;"] + self.spec_sql(q)
        _next[0] += 5000  # 给 v2 的快照项留出 ID
        for loc in self.locations:
            out.append("insert into inventory.warehouse (id, code, name, kind, status, remark, created_by, created_at, "
                       f"updated_by, updated_at, feeding_point_id) values ({loc['id']}, {q(loc['code'])}, {q(loc['code'])}, "
                       f"'FEEDING_POINT', 'ACTIVE', 'TRACE_POC', 'trace-poc', {q(now)}, 'trace-poc', {q(now)}, {loc['point']});")
        for lot in self.lots:
            out.append("insert into inventory.material_lot (id, material_id, lot_no, quality_status, remark, created_by, "
                       f"created_at, updated_by, updated_at) values ({lot['id']}, {lot['mat']}, {q(lot['no'])}, 'RELEASED', "
                       f"'TRACE_POC', 'trace-poc', {q(now)}, 'trace-poc', {q(now)});")
        bal = {}  # (仓库, 批次) → 结存

        def move(kind, wh, ld, delta, at, ref):
            key = (wh, ld["lot"]["id"])
            bal[key] = bal.get(key, 0) + delta
            out.append("insert into inventory.stock_movement (id, movement_type, warehouse_id, lot_id, material_id, "
                       "qty_delta, qty_after, ref_doc_type, ref_doc_code, remark, created_by, created_at) values "
                       f"({nid()}, {q(kind)}, {wh}, {ld['lot']['id']}, {ld['lot']['mat']}, {delta}, {bal[key]}, "
                       f"{q(ref[0])}, {q(ref[1])}, 'TRACE_POC', 'trace-poc', {q(at)});")

        for ld in sorted(self.loads, key=lambda x: x["start"]):
            rest = ld["qty"] - ld["consumed"]
            move("RECEIPT_TO_LINE", WAREHOUSE_LS, ld, ld["qty"], ld["start"] - timedelta(hours=2),
                 ("MATERIAL_REQUEST", "MR" + ld["start"].strftime("%y%m%d%H%M")))
            move("LOAD_TO_POINT", WAREHOUSE_LS, ld, -ld["qty"], ld["start"], ("MATERIAL_LOAD", ld["pcode"]))
            move("LOAD_TO_POINT", ld["loc"], ld, ld["qty"], ld["start"], ("MATERIAL_LOAD", ld["pcode"]))
            if rest:
                move("UNLOAD_FROM_POINT", ld["loc"], ld, -rest, ld["end"], ("MATERIAL_LOAD", ld["pcode"]))
                move("UNLOAD_FROM_POINT", WAREHOUSE_LS, ld, rest, ld["end"], ("MATERIAL_LOAD", ld["pcode"]))
            move("CONSUME_UNLOAD", ld["loc"], ld, -ld["consumed"], ld["end"], ("MATERIAL_LOAD", ld["pcode"]))
        for (wh, lot), qty in bal.items():
            if wh == WAREHOUSE_LS and qty > 0:
                mat = next(l["mat"] for l in self.lots if l["id"] == lot)
                out.append("insert into inventory.stock (id, warehouse_id, lot_id, material_id, qty, updated_at) values "
                           f"({nid()}, {wh}, {lot}, {mat}, {qty}, {q(now)});")
        for ld in self.loads:
            eqs = json.dumps([str(e) for e in ld["eq"]])
            out.append("insert into production.material_load (id, feeding_point_id, point_code, location_id, equipment_ids, "
                       "line_id, operation_id, warehouse_id, lot_id, lot_no, material_id, loaded_qty, current_qty, "
                       "remaining_qty, consumed_qty, batch_id, batch_code, work_order_id, status, remark, loaded_by, "
                       "loaded_at, unloaded_by, unloaded_at) values "
                       f"({ld['id']}, {ld['point']}, {q(ld['pcode'])}, {ld['loc']}, {q(eqs)}::jsonb, {ld['line']}, {ld['op']}, "
                       f"{WAREHOUSE_LS}, {ld['lot']['id']}, {q(ld['lot']['no'])}, {ld['lot']['mat']}, {ld['qty']}, 0, "
                       f"{ld['qty'] - ld['consumed']}, {ld['consumed']}, {self.md['batch']}, {q(BATCH_CODE)}, {ld['wo']}, "
                       f"'UNLOADED', 'TRACE_POC', 'trace-poc', {q(ld['start'])}, 'trace-poc', {q(ld['end'])});")
        for u in self.units:
            p = u["last"]
            out.append("insert into execution.unit (id, code, material_id, batch_id, work_order_id, step_id, operation_id, "
                       "state, line_id, station_id, equipment_id, pass_id, pass_in_time, created_event, created_at, "
                       "updated_at, qty, uom) values "
                       f"({u['id']}, {q(u['code'])}, {u['material']}, {self.md['batch']}, {p['wo']}, {p['step']}, {p['op']}, "
                       f"{q(u['state'])}, {p['line']}, {p['station']}, {p['eq']}, {p['id']}, {q(p['in'])}, '{POC_EVENT}', "
                       f"{q(u['created'])}, {q(p['out'] or p['in'])}, {u['qty']}, {q(u['uom'])});")
        for p in self.passes:
            out.append("insert into execution.pass_record (id, in_time, unit_id, unit_code, work_order_id, batch_id, step_id, "
                       "operation_id, line_id, station_id, equipment_id, production_day, shift_id, out_time, result, "
                       "ng_code, params, in_event, out_event, out_qty, uom, spec_revision) values "
                       f"({p['id']}, {q(p['in'])}, {p['unit']['id']}, {q(p['unit']['code'])}, {p['wo']}, {self.md['batch']}, "
                       f"{p['step']}, {p['op']}, {p['line']}, {p['station']}, {p['eq']}, {q(str(p['day']))}, {p['shift']}, "
                       f"{q(p['out'])}, {q(p['result'])}, {q(p['ng'])}, {q(json.dumps(p['params'], ensure_ascii=False))}::jsonb, "
                       f"'{POC_EVENT}', {q(POC_EVENT if p['out'] else None)}, "
                       f"{q(p['qty'] if p['out'] else None)}, {q(p['uom'])}, {self.spec_rev(p)});")
        for e in self.edges:
            out.append("insert into execution.genealogy_edge (id, parent_unit_id, parent_code, child_unit_id, child_code, "
                       "relation, certainty, operation_id, equipment_id, qty, uom, occurred_at, created_event) values "
                       f"({e['id']}, {e['p']['id']}, {q(e['p']['code'])}, {e['c']['id']}, {q(e['c']['code'])}, {q(e['rel'])}, "
                       f"{q(e['cert'])}, {e['op']}, {q(e['eq'])}, {q(e['qty'])}, {q(e['uom'])}, {q(e['at'])}, '{POC_EVENT}');")
        for m in self.marks:
            r = m["removed"] or {}
            out.append("insert into execution.defect_mark (id, unit_id, unit_code, operation_id, equipment_id, defect_code, "
                       "position_m, length_mm, marked_at, removed_at, removed_operation_id, removed_equipment_id, "
                       "removed_unit_code, waste_qty, waste_uom, created_event) values "
                       f"({m['id']}, {m['unit']['id']}, {q(m['unit']['code'])}, {m['op']}, {q(m['eq'])}, {q(m['code'])}, "
                       f"{m['pos']}, {m['len']}, {q(m['at'])}, {q(r.get('at'))}, {q(r.get('op'))}, {q(r.get('eq'))}, "
                       f"{q(r.get('unit'))}, {q(r.get('waste'))}, {q('EA' if r else None)}, '{POC_EVENT}');")
        for code, reason, desc, at, target in getattr(self, "holds", []):
            u = self.by_code[target]
            hid = nid()
            out.append("insert into quality.hold (id, code, status, source, reason_code, description, created_by, "
                       f"created_at, updated_by, updated_at) values ({hid}, {q(code)}, 'OPEN', 'MANUAL', {q(reason)}, "
                       f"{q(desc)}, 'trace-poc', {q(at)}, 'trace-poc', {q(at)});")
            out.append("insert into quality.hold_item (id, hold_id, target_type, target_id, target_code, material_id, "
                       f"status) values ({nid()}, {hid}, 'UNIT', {u['id']}, {q(u['code'])}, {u['material']}, 'HELD');")
        out.append("commit;")
        return "\n".join(out) + "\n"


def main():
    exists = psql("select count(*) from execution.unit where id between 900000000000000000 and 900000000099999999")
    if int(exists[0][0]) > 0:
        sys.exit("开发库里已经有追溯验证数据，先运行 delete_trace_poc.py --apply 再生成")
    missing = psql(f"""select w.code from planning.work_order w where w.code like '{ORDER_PREFIX}%'
        and not exists (select 1 from planning.work_order_spec_revision r where r.work_order_id = w.id)""")
    if missing:
        sys.exit("这些工单还没有工艺快照 v1，先在页面上打开工单的工艺快照（或调接口 GET /api/planning/work-orders/{id}/spec-revisions）："
                 + ", ".join(m[0] for m in missing))
    g = Gen(load_masterdata())
    g.run()
    print(f"在制品 {len(g.units)}、过站记录 {len(g.passes)}、谱系边 {len(g.edges)}、缺陷标记 {len(g.marks)}、"
          f"原材料批次 {len(g.lots)}、上料记录 {len(g.loads)}、新建上料点库位 {len(g.locations)}")
    certs = {}
    for e in g.edges:
        certs[e["cert"]] = certs.get(e["cert"], 0) + 1
    print("谱系边确定程度：", certs)
    if "--apply" in sys.argv:
        psql(g.sql())
        print("已写入开发库")
    else:
        print("没有写入（加 --apply 才写入）")


if __name__ == "__main__":
    main()
