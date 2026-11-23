# 把"设备采集参数汇总"清洗成 规范工序 -> 参数 / NG 代码
import openpyxl,collections,sys,json,re
SRC=sys.argv[1]; OUT=sys.argv[2]
# 规范工序：code, 中文名, 英文名, 极性, 工段, 原始工序名
OPS=[
 ('C-GLUE','正极制胶','Cathode Binder Mixing','CATHODE','CATH',['正极投料']),
 ('C-CERA','陶瓷匀浆','Ceramic Slurry Mixing','CATHODE','CATH',['陶瓷制胶','陶瓷匀浆']),
 ('C-MIX','正极匀浆','Cathode Slurry Mixing','CATHODE','CATH',['正极匀浆','中转罐*']),
 ('C-COAT','正极涂布','Cathode Coating','CATHODE','CATH',['正极涂布','正极单面涂布','正极双面涂布','正极涂布A','正极涂布B','涂布*','涂布CCD*','面密度*']),
 ('C-RS','正极辊压分切','Cathode Calendering & Slitting','CATHODE','CATH',['正极辊压预分切','正极辊分','正极辊压','正极二次分切','正极分切','辊压*','测厚*','分切*','分切CCD*']),
 ('C-DIE','正极模切','Cathode Notching','CATHODE','CATH',['正极模切','模切*','模切CCD*']),
 ('A-GLUE','负极制胶','Anode Binder Mixing','ANODE','ANOD',['负极投料','负极制胶']),
 ('A-MIX','负极匀浆','Anode Slurry Mixing','ANODE','ANOD',['负极匀浆','中转罐*']),
 ('A-COAT','负极涂布','Anode Coating','ANODE','ANOD',['负极涂布','负极涂布A','负极涂布B','涂布*','涂布CCD*','面密度*']),
 ('A-RS','负极辊压分切','Anode Calendering & Slitting','ANODE','ANOD',['负极辊压预分切','负极辊分','负极辊压','负极二次分切','负极分切','辊压*','测厚*','分切*','分切CCD*']),
 ('A-DIE','负极模切','Anode Notching','ANODE','ANOD',['负极模切','模切*','模切CCD*']),
 ('WIND','卷绕','Winding','NONE','ASSY',['卷绕']),
 ('XRAY','X-Ray检测','X-Ray Inspection','NONE','ASSY',['X-Ray检测']),
 ('HPRESS','热压','Hot Pressing','NONE','ASSY',['热压']),
 ('PAIR','配对','Jelly Roll Pairing','NONE','ASSY',['配对','配对机']),
 ('USW','极耳超声焊接','Tab Ultrasonic Welding','NONE','ASSY',['超焊极耳','超声波预焊','超声波终焊','正负极耳超声焊接','超声焊','预焊']),
 ('SOFT','软连接焊接','Connector Welding','NONE','ASSY',['软连接焊接','转接片一体机','转接片前段','转接片后段','转接片盖板激光焊接','软连接与顶盖激光焊接']),
 ('MYLAR','包Mylar','Mylar Wrapping','NONE','ASSY',['包Mylar']),
 ('CODE','盖板激光刻码','Cap Laser Marking','NONE','ASSY',['盖板激光刻码']),
 ('INSERT','入壳','Case Insertion','NONE','ASSY',['入壳','入壳点焊','入壳预焊']),
 ('TOPW','顶盖焊接','Top Cap Welding','NONE','ASSY',['顶盖焊接','顶盖预焊','满焊机','正负极盖板周边焊接','顶盖激光焊接','激光焊接']),
 ('HIPOT','绝缘耐压测试','Insulation & Hi-pot Test','NONE','ASSY',['绝缘测试','绝缘耐压测试']),
 ('HE1','一次氦检','Helium Leak Test 1','NONE','ASSY',['一次氦检','氦检']),
 ('BAKE','电芯烘烤','Cell Vacuum Baking','NONE','ASSY',['电芯烘烤','烘烤','高真空烘烤']),
 ('INJ1','一次注液','Electrolyte Filling 1','NONE','ASSY',['一次注液','一次注液返修','称重']),
 ('SOAK','高温浸润','High-temp Soaking','NONE','FORM',['高温浸润1','高温静置']),
 ('PRECH','预充','Pre-charge (Formation)','NONE','FORM',['预充1','预充','化成','化成1']),
 ('OCV1','OCV1','OCV Test 1','NONE','FORM',['OCV1']),
 ('INJ2','二次注液','Electrolyte Filling 2','NONE','FORM',['二次注液','二次注液返修']),
 ('PIN','密封钉焊接','Seal Pin Welding','NONE','FORM',['密封钉焊接','密封钉焊接返修','胶钉封口','激光封口','激光封口返修']),
 ('HE2','二次氦检','Helium Leak Test 2','NONE','FORM',['二次氦检']),
 ('AGING','常温静置','Room-temp Aging','NONE','FORM',['常温陈化1','常温陈化2','常温陈化3']),
 ('OCV2','OCV2','OCV Test 2','NONE','FORM',['OCV2']),
 ('GRADE','分容','Capacity Grading','NONE','FORM',['分容','调荷']),
 ('OCV3','OCV3','OCV Test 3','NONE','FORM',['OCV3','OCV4','OCV测试']),
 ('DCIR','DCIR测试','DCIR Test','NONE','FORM',['DCIR测试']),
 ('FILM','包膜','Cell Wrapping','NONE','FORM',['包膜','包膜返修','贴膜']),
 ('SORT','分选','Sorting','NONE','FORM',['分选','分选入库']),
]
DROPPED_OPS={'清洗','点胶','模组堆叠'}
# 不是工艺参数的接口字段、设备状态统计
DROP=set('产出在制品序号 产出数量 产出在制品关联载具 上位机软件编号 设备编码 上传时间 开始时间 结束时间 备注 操作员 生产班次 NG代码 NG数量 是否合格 电池条码 托盘条码 托盘编号 通道编号 通道号 库位号 工程名 流程名 电芯位置 正负极 涂布卷号 运行时间 待机时间 报警时间 总报警时间 报警停机时间 维护时间 工步号 工步状态 工步时间 工步名称 工步循环号'.split())
UNIT={'mm':'MM','%':'PCT','g':'G','mg/cm2':'MG_CM2','μm':'UM','V':'V','h':'H','gf':'GF','mΩ':'MOHM','Ah':'AH','min':'MIN','°C':'DEG_C','MPa':'MPA','s':'S','kPa':'KPA','J':'J','mV':'MV',
 'W':'W','m':'M','N':'N','m/s':'M_S','mm/s':'MM_S','°':'DEG','kgf':'KGF','Kgf':'KGF','L/min':'L_MIN','ms':'MS','Pa':'PA','r/min':'RPM','kg':'KG','psi':'PSI','A':'A','kW':'KW','kV':'KV','μA':'UA','mA':'MA','mV/h':'MV_H','Hz':'HZ','m/min':'M_MIN','t':'T','Pa*m3/s':'PA_M3_S','Pa·m3/s':'PA_M3_S'}
raw2ops=collections.defaultdict(list)
for o in OPS:
    for r in o[5]: raw2ops[r.rstrip('*')].append(o[0])
SHEET={'产品结果参数':'RES','产品过程参数':'PPROC','设备过程参数':'EPROC','设备设定参数':'SET','NG代码':'NG'}
PRODKW='面密度|厚度|宽度|留白|料区|错位|对齐|尺寸|电压|容量|内阻|IR|OCV|K值|档位|高度|拉力|偏移|绝缘|电阻|漏率|泄漏|外观|毛刺|涂布重量|长度|间距|位置度|平面度|注液量|重量|二维码|条码等级'
CONT={'C-GLUE','C-CERA','C-MIX','C-COAT','C-RS','A-GLUE','A-MIX','A-COAT','A-RS','SOAK','AGING','BAKE'}
wb=openpyxl.load_workbook(SRC,data_only=True,read_only=True)
res={o[0]:{'params':[], 'ngs':[], 'seen':set(),'ngseen':set()} for o in OPS}
stat=collections.Counter(); unmapped=collections.Counter(); badunit=collections.Counter()
for ws in wb.worksheets:
    kind=SHEET.get(ws.title)
    if not kind: continue
    for i,r in enumerate(ws.iter_rows(values_only=True)):
        if i<4 or not r[1]: continue
        raw,name=r[1],str(r[4]).strip()
        stat[kind,'raw']+=1
        if raw in DROPPED_OPS: stat[kind,'dropOp']+=1; continue
        if raw not in raw2ops: unmapped[raw]+=1; continue
        if name in DROP or name.startswith('工步'): stat[kind,'dropField']+=1; continue
        for op in raw2ops[raw]:
            R=res[op]
            if kind=='NG':
                if name in R['ngseen']: stat[kind,'dup']+=1; continue
                R['ngseen'].add(name)
                R['ngs'].append({'name':name,'origCode':r[14],'definition':r[18],'rawOp':raw}); stat[kind,'kept']+=1
                continue
            if kind=='RES': ptype,mode='PRODUCT','PER_UNIT'
            elif kind=='PPROC':
                if re.search(PRODKW,name) and '实时重量' not in name and '报警' not in name and '限位' not in name: ptype,mode='PRODUCT','SAMPLED' if op in CONT else 'PER_UNIT'
                else: ptype,mode='PROCESS','SAMPLED'
            elif kind=='EPROC': ptype,mode='PROCESS','PER_UNIT' if r[13]=='每次产出上传' else 'SAMPLED'
            else: ptype,mode='SETTING',None
            key=(ptype,name)
            if key in R['seen']: stat[kind,'dup']+=1; continue
            R['seen'].add(key)
            u=r[8]; uc=None; note=[]
            if u:
                uc=UNIT.get(u)
                if not uc: badunit[u]+=1; note.append(f'原单位：{u}')
            dt={'string':'TEXT','double':'NUMBER','int':'NUMBER'}.get(r[7])
            if dt is None: dt='NUMBER'; note.append('数据类型待确认')
            if dt=='TEXT': uc=None
            R['params'].append({'name':name,'type':ptype,'mode':mode,'dataType':dt,'unit':uc,'decimals':0 if r[7]=='int' else None,
                                'origCode':r[14],'freq':r[13],'rawOp':raw,'remark':'；'.join(note+([str(r[18])] if r[18] else []))[:450]})
            stat[kind,'kept']+=1
out={'ops':[{'code':o[0],'zh':o[1],'en':o[2],'polarity':o[3],'area':o[4],'raw':o[5],
             'params':res[o[0]]['params'],'ngs':res[o[0]]['ngs']} for o in OPS]}
json.dump(out,open(OUT,'w'),ensure_ascii=False,indent=1)
for k in sorted(stat): print(k,stat[k])
print('unmapped',dict(unmapped)); print('badunit',dict(badunit))
for o in out['ops']:
    c=collections.Counter(p['type'] for p in o['params'])
    print(o['code'],o['zh'],dict(c),'NG',len(o['ngs']))
print('total params',sum(len(o['params']) for o in out['ops']),'ngs',sum(len(o['ngs']) for o in out['ops']))
