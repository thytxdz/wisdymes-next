import api, json, re, sys
from guide import G as GUIDE
api.login('admin','dev-admin-2026'); C=api.call
def zh(z,e=None): return {'zh-CN':z,'en-US':e or z}
def page(path, **p):
    r=C('GET',path,params={'size':500,**p}); return r['items'] if isinstance(r,dict) else r
MAT={m['code']:m['id'] for m in page('/api/masterdata/materials')}
OP={o['code']:o['id'] for o in C('GET','/api/masterdata/operations/options')}
U={u['code']:u['id'] for u in C('GET','/api/masterdata/plant-units')}
MOD={m['code']:m['id'] for m in page('/api/masterdata/equipment-models')}
PRODUCT=MAT['2101700XCV13A']
def OWNER(op): return MAT['CV13-C-ROLL'] if op.startswith('C-') else MAT['CV13-A-ROLL']
step=sys.argv[1]
# ---------------- BOM
if step=='bom':
    sp_c=374.078241457826/96.5; sp_a=199.473280316861/96
    nmp_cera=5.80847541788008*55.1470588235294/25; nmp_a=199.473280316861*3.64583333333333/350
    rest=205.169507648904-nmp_cera-nmp_a; glue=118.430792005922*0.93; mix=63.4098198865038*2
    I=[('BACA000103',374.078241457826,'C-MIX',''),('MCD0016',sp_c,'C-MIX','BOM 合计 5.9543 g，按配比拆到正负极匀浆'),('MCD0016',sp_a,'A-MIX','同上'),
       ('BACD000040',48.4557307587857,'C-MIX',''),('MBD0074',7.75291692140571,'C-GLUE','制成 PVDF 胶液'),
       ('BASL000001',rest*glue/(glue+mix),'C-GLUE','BOM 合计 205.1695 g，按指导书投料量拆到 4 道工序'),('BASL000001',nmp_cera,'C-CERA','同上'),
       ('BASL000001',rest*mix/(glue+mix),'C-MIX','同上'),('BASL000001',nmp_a,'A-MIX','同上'),
       ('ALAK004071',5.80847541788008,'C-CERA',''),('BABD000016',0.79206482971092,'C-CERA',''),('MAN0011',199.473280316861,'A-MIX',''),
       ('MBD0083',9.35031001485284,'A-MIX',''),('BABD000052',2.49341600396076,'A-GLUE','制成 CMC 胶液'),('BASL000000',177.890251506409,'A-GLUE',''),
       ('MCU0744',92.0886769385873,'A-COAT',''),('MAL0392',53.848760408141,'C-COAT',''),('MSP0415',3.02602536570659,'WIND',''),
       ('MEL0067',250,'INJ1','一次、二次注液的分配量待确认，先全放一次注液'),
       ('MMY0194',60,'WIND','工序待确认'),('MMY0192',128,'WIND','工序待确认'),('MMY0124',6.4,'USW','工序待确认'),('MMY0288',26.4,'HPRESS','工序待确认'),
       ('MMY0005',30,'SOFT','工序待确认'),('BAMY000030',13.2,'USW','工序待确认'),('MMY0049',154,'PAIR','工序待确认'),('MMY0188',454.725,'FILM','工序待确认'),
       ('2101702XCV13A',1,'SOFT','原属虚拟总成 2101713XCV13A'),('2101703XCV13A',1,'INSERT','原属虚拟总成'),('2101709XCV13A',1,'MYLAR','原属虚拟总成'),
       ('2101710XCV13A',1,'SOFT','原属虚拟总成'),('2101714XCE05A',1,'SOFT','原属虚拟总成'),('2101703XCP01A',1,'PIN','原属虚拟总成'),
       ('2101720XCE05A',1,'FILM','原属虚拟总成'),('2101721XCE05A',1,'INSERT','原属虚拟总成'),('2101704XCP01A',1,'INJ1','原属虚拟总成')]
    unit={'MSP0415':'m2'}
    items=[{'materialId':MAT[c],'quantity':round(q,6),'operationId':OP[o],'remark':r or None,
            'unit':unit.get(c,'cm2' if c.startswith(('MMY','BAMY')) else 'EA' if c.startswith('2101') else 'g')} for c,q,o,r in I]
    C('POST','/api/masterdata/boms',{'materialId':PRODUCT,'revision':'B','usage':'STANDARD','baseQuantity':1,'baseUnit':'EA','effectiveDate':'2026-11-22','items':items,'activate':True,
        'remark':'来自《CV13 量产 BOM（方形铝壳）》电解液 250 g；虚拟总成已展开；回收 NMP 暂不考虑'})
    print('bom ok', len(items))
# ---------------- 工艺流程
if step=='route':
    def s(op,unit,safe=None,**k):
        d={'operationId':OP[op],'wipUnit':unit}
        if safe: d['safeTransferMinutes']=safe
        d.update(k); return d
    br=[
     {'kind':'SEGMENT','lineIds':[U['M1-C']],'next':2,'outputMaterialId':MAT['CV13-C-SLURRY'],
      'steps':[s('C-GLUE','kg',48*60),s('C-MIX','kg',72*60)]},
     {'kind':'SEGMENT','lineIds':[U['M1-C']],'next':2,'outputMaterialId':MAT['CV13-CERA-SLURRY'],'steps':[s('C-CERA','kg',168*60)]},
     {'kind':'SEGMENT','lineIds':[U['M1-C']],'next':4,'outputMaterialId':MAT['CV13-C-ROLL'],
      'steps':[s('C-COAT','m',168*60),s('C-RS','m',48*60),s('C-DIE','m')]},
     {'kind':'SEGMENT','lineIds':[U['M1-A']],'next':4,'outputMaterialId':MAT['CV13-A-ROLL'],
      'steps':[s('A-GLUE','kg',48*60),s('A-MIX','kg',48*60),s('A-COAT','m',168*60),s('A-RS','m',48*60),s('A-DIE','m')]},
     {'kind':'SEGMENT','lineIds':[U['M1-ASSY']],'next':5,
      'steps':[s(o,'EA') for o in ['WIND','XRAY','HPRESS','PAIR','USW','SOFT','MYLAR','CODE','INSERT','TOPW','HIPOT','HE1','BAKE','INJ1']]},
     {'kind':'SEGMENT','lineIds':[U['M1-FORM']],
      'steps':[s(o,'EA') for o in ['SOAK','PRECH','OCV1','INJ2','PIN','HE2','AGING','OCV2','GRADE','OCV3','DCIR','FILM','SORT']]}]
    C('POST','/api/masterdata/routes',{'productId':PRODUCT,'revision':'A','names':zh('CV13 方形铝壳电芯工艺流程','CV13 Prismatic Cell Route'),
        'branches':br,'activate':True,'remark':'正极（制浆 + 陶瓷浆料）、负极 → 装配（到一次注液）→ 化成分容。安全流转时间来自工艺参数作业指导书的存放时间'})
    print('route ok')
# ---------------- 参数查找
def params(op):
    return {(p['paramType'],p['names'].get('zh-CN')):p['id'] for p in C('GET',f'/api/masterdata/operations/{OP[op]}')['params']}
def items(rows, ptype):
    out=[]; cache={}
    for (op,use,name,unit,lo,tg,hi,rmk) in rows:
        if op not in cache: cache[op]=params(op)
        pid=cache[op][(ptype,name)]
        out.append({'paramId':pid,'lowerLimit':lo,'target':tg,'upperLimit':hi,'remark':rmk or None})
    return out
if step=='standard':
    rows=[g for g in GUIDE if g[1]=='STD']
    its=items(rows,'PRODUCT')
    specials=[i['paramId'] for i,g in zip(its,rows) if re.search('CC|SC',g[7] or '')]
    C('POST','/api/masterdata/process-standards',{'materialId':PRODUCT,'revision':'A','effectiveDate':'2026-11-22','items':its,'specials':specials,'activate':True,
        'remark':'电极段，来自《CV13 工艺参数作业指导书-电极》DOC-A0；装配、化成段暂无标准'})
    print('standard ok',len(its),'specials',len(specials))
if step=='recipe':
    def setrows(op): return [g for g in GUIDE if g[0]==op and g[1]=='SET']
    for op,model in [('C-COAT','HN-COAT'),('A-COAT','HN-COAT'),('C-RS','HN-RS'),('A-RS','HN-RS')]:
        C('POST','/api/masterdata/recipes',{'materialId':OWNER(op),'operationId':OP[op],'equipmentModelId':MOD[model],'recipeType':'PARAMETER','revision':'A','effectiveDate':'2026-11-22',
            'params':items(setrows(op),'SETTING'),'activate':True,'remark':'来自工艺参数作业指导书'})
        print('recipe',op)
if step=='mixing':
    def F(m,pct,**k): return {'action':'FEED','materialId':MAT[m],'feedPercent':pct,**k}
    def FM(m,pct,rev,disp,mins,**k): return {'action':'FEED_MIX','materialId':MAT[m],'feedPercent':pct,'revolutionRpm':rev,'dispersionRpm':disp,'durationMin':mins,**k}
    def M(rev,disp,mins,**k): return {'action':'MIX','revolutionRpm':rev,'dispersionRpm':disp,'durationMin':mins,**k}
    V={'vacuumKpa':-95,'vacuumTol':5}
    NMP,H2O='BASL000001','BASL000000'
    R=[
     ('C-GLUE','HX-MIX',7,[('MBD0074','BINDER',100,None),(NMP,'SOLVENT',None,None)],
      [F(NMP,100),FM('MBD0074',100,20,600,5),M(25,900,190,remark='测粘度',**V),M(15,None,30,**V)]),
     ('C-CERA','HX-MIX',34,[('ALAK004071','ACTIVE',88,None),('BABD000016','BINDER',12,None),(NMP,'SOLVENT',None,None)],
      [F(NMP,100),F('BABD000016',100),M(25,1200,30,remark='此步结束刮料'),M(30,2000,150,**V),F('ALAK004071',100),
       M(25,1200,30,remark='此步结束刮料'),M(30,2000,120,remark='测粘度',**V),M(15,None,30,remark='慢搅',**V)]),
     ('C-MIX','HX-MIX',60,[('BACA000103','ACTIVE',96.5,None),('BACD000040','CONDUCTIVE',0.5,5),('MCD0016','CONDUCTIVE',1,None),
                           ('CV13-C-GLUE','GLUE',2,7),(NMP,'SOLVENT',None,None)],
      [F('CV13-C-GLUE',100),FM('BACD000040',100,20,300,5),M(25,700,20,remark='刮料',**V),FM('MCD0016',100,15,None,5),M(20,300,5),
       M(25,1000,40,remark='刮料',**V),F('BACA000103',50),FM(NMP,50,20,200,10),M(25,1000,40,remark='刮料',**V),F('BACA000103',50),
       FM(NMP,50,20,None,10,remark='刮料'),M(25,1100,120,**V),M(25,1000,30,remark='调粘：按实际粘度补加 NMP',**V),M(25,200,30,remark='测粘度',**V)]),
     ('A-GLUE','LQ-MIX',1.2,[('BABD000052','BINDER',100,None),(H2O,'SOLVENT',None,None)],
      [F(H2O,100),FM('BABD000052',100,5,280,5,temperatureC=50),M(15,900,30,temperatureC=50),
       M(25,1080,180,temperatureC=50,vacuumKpa=-85,vacuumTol=10),M(10,None,30,temperatureC=22,vacuumKpa=-85,vacuumTol=10,remark='结束后测粘度')]),
     ('A-MIX','LQ-MIX',50,[('MAN0011','ACTIVE',96,None),('MCD0016','CONDUCTIVE',1,None),('CV13-A-GLUE','GLUE',1.2,1.2214),
                           ('MBD0083','BINDER',1.8,48),(NMP,'SOLVENT',None,None)],
      [F('CV13-A-GLUE',65,temperatureC=40),FM('MCD0016',100,20,625,5,temperatureC=40,remark='刮料'),M(25,825,40,temperatureC=40),
       FM('MAN0011',55,20,200,10,temperatureC=40),FM('MAN0011',45,25,300,10,temperatureC=40,remark='刮料'),M(25,500,60,temperatureC=40,remark='刮料'),
       F('CV13-A-GLUE',35,temperatureC=40),FM(NMP,100,25,825,40,temperatureC=40),
       FM('MBD0083',100,25,825,20,temperatureC=40,vacuumKpa=-85,vacuumTol=10),
       M(25,500,20,temperatureC=40,vacuumKpa=-85,vacuumTol=10,remark='调粘：依据浆料实际粘度调整')])]
    def setrows(op): return [g for g in GUIDE if g[0]==op and g[1]=='SET']
    for op,model,target,mats,steps in R:
        C('POST','/api/masterdata/recipes',{'materialId':OWNER(op),'operationId':OP[op],'equipmentModelId':MOD[model],'recipeType':'MIXING','revision':'A',
            'effectiveDate':'2026-11-22','targetSolidContent':target,
            'materials':[{'materialId':MAT[m],'kind':k,'dryRatio':d,'solidContent':s} for m,k,d,s in mats],
            'mixingSteps':steps,'params':items(setrows(op),'SETTING'),'activate':True,'remark':'来自工艺参数作业指导书（DOC-A0）'})
        print('mixing',op)
