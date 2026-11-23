# 四级 BOM（2026-11-22 用户定）：正极卷、负极卷 → 装配电芯 → 成品电芯；各自的工艺流程、工艺标准；配方由 phase5 recipe/mixing 建（挂正负极卷）
import api, re, sys
from guide import G as GUIDE
api.login('admin','dev-admin-2026'); C=api.call
def zh(z,e=None): return {'zh-CN':z,'en-US':e or z}
def page(path, **p):
    r=C('GET',path,params={'size':500,**p}); return r['items'] if isinstance(r,dict) else r
MAT={m['code']:m['id'] for m in page('/api/masterdata/materials')}
OP={o['code']:o['id'] for o in C('GET','/api/masterdata/operations/options')}
U={u['code']:u['id'] for u in C('GET','/api/masterdata/plant-units')}
DATE='2026-11-22'
# 每个电芯用多少米极片卷：箔材用量 ÷ 箔材面密度 ÷ 分切后极片宽度（和按涂布面密度反算的结果一致，误差 <0.5%）
LC=53.848760408141/3.35e-3/20.7/100   # 正极 ≈ 7.765 m
LA=92.0886769385873/5.4e-3/21.1/100   # 负极 ≈ 8.082 m
sp_c=374.078241457826/96.5; sp_a=199.473280316861/96
nmp_cera=5.80847541788008*55.1470588235294/25; nmp_a=199.473280316861*3.64583333333333/350
rest=205.169507648904-nmp_cera-nmp_a; glue=118.430792005922*0.93; mix=63.4098198865038*2
def bom(product, rev, base, unit, rows, remark):
    items=[{'materialId':MAT[c],'quantity':round(q,6),'unit':u,'operationId':OP[o],'remark':r or None} for c,q,u,o,r in rows]
    C('POST','/api/masterdata/boms',{'materialId':MAT[product],'revision':rev,'usage':'STANDARD','baseQuantity':base,'baseUnit':unit,
        'effectiveDate':DATE,'items':items,'activate':True,'remark':remark})
    print('bom',product,len(items))
K=1000  # 极片卷 BOM 的基本数量：1000 m
per=lambda q,L: q/L*K
bom('CV13-C-ROLL','A',K,'m',[
  ('BACA000103',per(374.078241457826,LC),'g','C-MIX',''),('MCD0016',per(sp_c,LC),'g','C-MIX','电芯 BOM 的 SP 按配比拆给正极'),
  ('BACD000040',per(48.4557307587857,LC),'g','C-MIX',''),('MBD0074',per(7.75291692140571,LC),'g','C-GLUE','制成 PVDF 胶液'),
  ('BASL000001',per(rest*glue/(glue+mix),LC),'g','C-GLUE','NMP 按指导书投料量拆到 3 道工序'),('BASL000001',per(nmp_cera,LC),'g','C-CERA','同上'),
  ('BASL000001',per(rest*mix/(glue+mix),LC),'g','C-MIX','同上'),('ALAK004071',per(5.80847541788008,LC),'g','C-CERA',''),
  ('BABD000016',per(0.79206482971092,LC),'g','C-CERA',''),('MAL0392',per(53.848760408141,LC),'g','C-COAT','')],
  f'由 CV13 电芯 BOM 折算：每个电芯用正极卷 {LC:.3f} m（铝箔用量 ÷ 3.35 mg/cm² ÷ 207 mm）')
bom('CV13-A-ROLL','A',K,'m',[
  ('MAN0011',per(199.473280316861,LA),'g','A-MIX',''),('MCD0016',per(sp_a,LA),'g','A-MIX','电芯 BOM 的 SP 按配比拆给负极'),
  ('MBD0083',per(9.35031001485284,LA),'g','A-MIX',''),('BABD000052',per(2.49341600396076,LA),'g','A-GLUE','制成 CMC 胶液'),
  ('BASL000000',per(177.890251506409,LA),'g','A-GLUE',''),('BASL000001',per(nmp_a,LA),'g','A-MIX','NMP 按指导书投料量拆出负极部分'),
  ('MCU0744',per(92.0886769385873,LA),'g','A-COAT','')],
  f'由 CV13 电芯 BOM 折算：每个电芯用负极卷 {LA:.3f} m（铜箔用量 ÷ 5.4 mg/cm² ÷ 211 mm）')
bom('CV13-ASSY-CELL','A',1,'EA',[
  ('CV13-C-ROLL',LC,'m','WIND','按铝箔用量折算'),('CV13-A-ROLL',LA,'m','WIND','按铜箔用量折算'),('MSP0415',3.02602536570659,'m2','WIND',''),
  ('MMY0194',60,'cm2','WIND','工序待确认'),('MMY0192',128,'cm2','WIND','工序待确认'),('MMY0124',6.4,'cm2','USW','工序待确认'),
  ('MMY0288',26.4,'cm2','HPRESS','工序待确认'),('MMY0005',30,'cm2','SOFT','工序待确认'),('BAMY000030',13.2,'cm2','USW','工序待确认'),
  ('MMY0049',154,'cm2','PAIR','工序待确认'),('2101702XCV13A',1,'EA','SOFT',''),('2101710XCV13A',1,'EA','SOFT',''),('2101714XCE05A',1,'EA','SOFT',''),
  ('2101709XCV13A',1,'EA','MYLAR',''),('2101703XCV13A',1,'EA','INSERT',''),('2101721XCE05A',1,'EA','INSERT',''),
  ('MEL0067',250,'g','INJ1','电解液总量；二次注液补液量待确认，确认后拆一部分到成品电芯 BOM'),('2101704XCP01A',1,'EA','INJ1','')],
  '四级 BOM 第 2 级：卷绕到一次注液')
bom('2101700XCV13A','B',1,'EA',[
  ('CV13-ASSY-CELL',1,'EA','SOAK',''),('2101703XCP01A',1,'EA','PIN',''),('2101720XCE05A',1,'EA','FILM',''),('MMY0188',454.725,'cm2','FILM','工序待确认')],
  '四级 BOM 第 3 级（成品）：化成分容到分选；来自《CV13 量产 BOM（方形铝壳）》版本 B，虚拟总成和回收 NMP 不考虑')
# ---- 工艺流程
def s(op,unit,safe=None): return {'operationId':OP[op],'wipUnit':unit,**({'safeTransferMinutes':safe} if safe else {})}
def route(product, name, en, br, remark):
    C('POST','/api/masterdata/routes',{'productId':MAT[product],'revision':'A','names':zh(name,en),'branches':br,'activate':True,'remark':remark})
    print('route',product)
route('CV13-C-ROLL','CV13 正极卷工艺流程','CV13 Cathode Roll Route',[
  {'kind':'SEGMENT','lineIds':[U['M1-C']],'next':2,'outputMaterialId':MAT['CV13-C-SLURRY'],'steps':[s('C-GLUE','kg',48*60),s('C-MIX','kg',72*60)]},
  {'kind':'SEGMENT','lineIds':[U['M1-C']],'next':2,'outputMaterialId':MAT['CV13-CERA-SLURRY'],'steps':[s('C-CERA','kg',168*60)]},
  {'kind':'SEGMENT','lineIds':[U['M1-C']],'steps':[s('C-COAT','m',168*60),s('C-RS','m',48*60),s('C-DIE','m')]}],
  '正极浆料 + 陶瓷浆料 → 涂布、辊压分切、模切；安全流转时间来自指导书的存放时间')
route('CV13-A-ROLL','CV13 负极卷工艺流程','CV13 Anode Roll Route',[
  {'kind':'SEGMENT','lineIds':[U['M1-A']],'steps':[s('A-GLUE','kg',48*60),s('A-MIX','kg',48*60),s('A-COAT','m',168*60),s('A-RS','m',48*60),s('A-DIE','m')]}],
  '安全流转时间来自指导书的存放时间')
route('CV13-ASSY-CELL','CV13 装配电芯工艺流程','CV13 Cell Assembly Route',[
  {'kind':'SEGMENT','lineIds':[U['M1-ASSY']],'steps':[s(o,'EA') for o in ['WIND','XRAY','HPRESS','PAIR','USW','SOFT','MYLAR','CODE','INSERT','TOPW','HIPOT','HE1','BAKE','INJ1']]}],
  '卷绕到一次注液（一次注液是装配段最后一道工序）')
route('2101700XCV13A','CV13 成品电芯工艺流程','CV13 Finished Cell Route',[
  {'kind':'SEGMENT','lineIds':[U['M1-FORM']],'steps':[s(o,'EA') for o in ['SOAK','PRECH','OCV1','INJ2','PIN','HE2','AGING','OCV2','GRADE','OCV3','DCIR','FILM','SORT']]}],
  '高温浸润到分选')
# ---- 工艺标准：正极卷、负极卷
def params(op):
    return {(p['paramType'],p['names'].get('zh-CN')):p['id'] for p in C('GET',f'/api/masterdata/operations/{OP[op]}')['params']}
cache={}
for product,prefix in [('CV13-C-ROLL','C-'),('CV13-A-ROLL','A-')]:
    rows=[g for g in GUIDE if g[1]=='STD' and g[0].startswith(prefix)]
    its=[]
    for (op,use,name,unit,lo,tg,hi,rmk) in rows:
        if op not in cache: cache[op]=params(op)
        its.append({'paramId':cache[op][('PRODUCT',name)],'lowerLimit':lo,'target':tg,'upperLimit':hi,'remark':rmk or None})
    specials=[i['paramId'] for i,g in zip(its,rows) if re.search('CC|SC',g[7] or '')]
    C('POST','/api/masterdata/process-standards',{'materialId':MAT[product],'revision':'A','effectiveDate':DATE,'items':its,'specials':specials,'activate':True,
        'remark':'来自《CV13 工艺参数作业指导书-电极》DOC-A0'})
    print('standard',product,len(its),len(specials))
