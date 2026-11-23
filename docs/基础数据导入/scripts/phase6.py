# 第二轮（2026-11-22）：物料版本 + 单位换算、环境区粉尘颗粒度、虚构厂家补齐待定设备
import api
api.login('admin','dev-admin-2026'); C=api.call
def page(path, **p):
    r=C('GET',path,params={'size':500,**p}); return r['items'] if isinstance(r,dict) else r
U={u['code']:u['id'] for u in C('GET','/api/masterdata/plant-units')}
OP={o['code']:o['id'] for o in C('GET','/api/masterdata/operations/options')}
# ---- 1 物料版本 + 库存单位 / 包装换算（包装规格是行业常见值的假设，待采购确认）
REV={'BACA000103':'A','MCD0016':'A','BACD000040':'B','MBD0074':'A','BASL000001':'A','ALAK004071':'A','BABD000016':'A','MAN0011':'A','MBD0083':'A',
     'BABD000052':'A','BASL000000':'A','MCU0744':'A','MAL0392':'A','MSP0415':'A','MEL0067':'A','MMY0194':'A','MMY0192':'A','MMY0124':'A','MMY0288':'A',
     'MMY0005':'A','BAMY000030':'A','MMY0049':'A','MMY0188':'A','2101702XCV13A':'A','2101703XCV13A':'A','2101709XCV13A':'A','2101710XCV13A':'A',
     '2101714XCE05A':'A','2101703XCP01A':'B','2101720XCE05A':'A','2101721XCE05A':'A','2101704XCP01A':'B','2101700XCV13A':'B'}
def tape(w_cm, len_m): return w_cm*len_m*100
PACK={ # 编码: (库存单位, 1 个库存单位 = 多少基本单位, 说明)
 'BACA000103':('bag',500000,'吨袋 500 kg'),'MCD0016':('bag',10000,'袋 10 kg'),'BACD000040':('barrel',200000,'桶 200 kg'),
 'MBD0074':('bag',20000,'袋 20 kg'),'BASL000001':('barrel',200000,'桶 200 kg'),'ALAK004071':('bag',25000,'袋 25 kg'),
 'BABD000016':('bag',20000,'袋 20 kg'),'MAN0011':('bag',500000,'吨袋 500 kg'),'MBD0083':('barrel',200000,'桶 200 kg'),
 'BABD000052':('bag',25000,'袋 25 kg'),'MEL0067':('barrel',200000,'桶 200 kg'),
 'MCU0744':('roll',round(5.4e-3*63.3*800000),'卷 8000 m × 633 mm，按面密度 5.4 mg/cm² 折算'),
 'MAL0392':('roll',round(3.35e-3*62.1*800000),'卷 8000 m × 621 mm，按面密度 3.35 mg/cm² 折算'),
 'MSP0415':('roll',546,'卷 3000 m × 182 mm（宽度按 BOM 用量反推）'),
 'MMY0194':('roll',tape(2.5,300),'卷 25 mm × 300 m（规格自带）'),'MMY0192':('roll',tape(4,100),'卷 40 mm × 100 m'),
 'MMY0124':('roll',tape(2,100),'卷 20 mm × 100 m'),'MMY0288':('roll',tape(2,100),'卷 20 mm × 100 m'),'MMY0005':('roll',tape(3,100),'卷 30 mm × 100 m'),
 'BAMY000030':('roll',tape(1,100),'卷 10 mm × 100 m'),'MMY0049':('roll',tape(4.8,100),'卷 48 mm × 100 m'),'MMY0188':('roll',tape(19.7,100),'卷 197 mm × 100 m'),
 'CV13-C-ROLL':('roll',500,'卷 500 m（指导书：正极收卷长度 ≤500 m）'),'CV13-A-ROLL':('roll',2000,'卷 2000 m（指导书：负极收卷长度 ≤2000 m）'),
}
RENAME={'CV13-C-ROLL':('CV13 正极卷','模切后的正极卷，四级 BOM 第 1 级'),'CV13-A-ROLL':('CV13 负极卷','模切后的负极卷，四级 BOM 第 1 级')}
mats={m['code']:m for m in page('/api/masterdata/materials')}
for code,m in mats.items():
    full=C('GET',f"/api/masterdata/materials/{m['id']}")
    name,spec=full['name'],full['spec']
    remark=full['remark'] or ''
    stock,conv=full['stockUnit'],full['conversions'] or []
    if code in RENAME: name,spec=RENAME[code]
    if code in PACK:
        u,f,why=PACK[code]; stock=u; conv=[{'unit':u,'factor':f}]
        note=f'包装：{why}（假设值，待采购确认）'
        if '包装：' not in remark: remark=(remark+'；' if remark else '')+note
    rev=REV.get(code, full.get('revision'))
    if (rev,stock,name)==(full.get('revision'),full['stockUnit'],full['name']) and conv==(full['conversions'] or []): continue
    C('PUT',f"/api/masterdata/materials/{m['id']}",{'code':code,'name':name,'spec':spec,'revision':rev,'groupId':full['groupId'],'unit':full['unit'],
        'stockUnit':stock,'bomUnit':full['bomUnit'],'conversions':conv,'remark':remark[:500],'ext':full['ext'],'version':full['version']})
print('materials updated')
# 装配电芯
grp={g['code']:g['id'] for g in page('/api/masterdata/material-groups')}
if 'CV13-ASSY-CELL' not in mats:
    C('POST','/api/masterdata/materials',{'code':'CV13-ASSY-CELL','name':'CV13 装配电芯','spec':'一次注液后、化成前的电芯','unit':'EA','bomUnit':'EA','stockUnit':'EA',
        'groupId':grp['SFG'],'activate':True,'remark':'MES 自用物料（ERP 没有），四级 BOM 第 2 级'})
# ---- 2 环境区：粉尘颗粒度 ISO 8 级（≥0.5 μm ≤ 3,520,000 个/m³，即"10 万级"）
for z in C('GET','/api/masterdata/env-zones'):
    lim=dict(z['limits']); lim['particleMax']=3520000
    C('PUT',f"/api/masterdata/env-zones/{z['id']}",{'code':z['code'],'name':z['name'],'siteId':z['siteId'],'limits':lim,'remark':z['remark'],'ext':z.get('ext') or {},'version':z['version']})
print('zones updated')
# ---- 3 虚构设备厂家 + 型号，补齐 7 台待定设备
sup={s['code']:s['id'] for s in page('/api/masterdata/suppliers')}
if 'QIMING' not in sup:
    sup['QIMING']=C('POST','/api/masterdata/suppliers',{'code':'QIMING','name':'启明智能装备','shortName':'启明','country':'CN','supplierTypes':['EQUIPMENT'],
        'activate':True,'remark':'虚构厂家（设备清单里写"待定"的设备用），厂家确定后替换'})['id']
NEW=[('QM-HP','启明 热压机','HPRESS'),('QM-PAIR','启明 配对机','PAIR'),('QM-USW','启明 超声波焊接机','USW'),('QM-SOFT','启明 软连接焊接机','SOFT'),
     ('QM-MYLAR','启明 包Mylar机','MYLAR'),('QM-INS','启明 入壳机','INSERT'),('QM-TOPW','启明 顶盖激光焊接机','TOPW')]
mod={m['code']:m['id'] for m in page('/api/masterdata/equipment-models')}
for code,n,op in NEW:
    if code not in mod:
        mod[code]=C('POST','/api/masterdata/equipment-models',{'code':code,'name':n,'supplierId':sup['QIMING'],'operationIds':[OP[op]],'category':'PRODUCTION','activate':True,'remark':'虚构厂家的型号'})['id']
EQ={'EQ038':('QM-HP','HPRESS-02'),'EQ040':('QM-PAIR','PAIR-02'),'EQ042':('QM-USW','USW-02'),'EQ044':('QM-SOFT','SOFT-02'),
    'EQ046':('QM-MYLAR','MYLAR-02'),'EQ048':('QM-INS','INSERT-02'),'EQ050':('QM-TOPW','TOPW-02')}
for e in page('/api/masterdata/equipment'):
    if e['code'] not in EQ or e['status']!='DRAFT': continue
    full=C('GET',f"/api/masterdata/equipment/{e['id']}")
    m,st=EQ[e['code']]
    body={k:full.get(k) for k in ['code','name','assetNo','serialNo','grade','manufactureDate','arrivalDate','acceptanceDate','departmentId','responsibleUserId','envZoneId','ext','version']}
    body.update({'modelId':mod[m],'stationIds':[U[st]],'workshopId':None,'remark':full['remark'].split('；')[0]+'；厂家为虚构（启明），确定后替换'})
    C('PUT',f"/api/masterdata/equipment/{e['id']}",body)
    C('POST','/api/masterdata/equipment/activate',{'ids':[e['id']]})
print('equipment fixed', [ (e['code'],e['status']) for e in page('/api/masterdata/equipment') if e['code'] in EQ])
