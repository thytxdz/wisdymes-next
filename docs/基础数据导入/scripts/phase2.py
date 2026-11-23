import json, sys, collections
import api
api.login('admin','dev-admin-2026'); C=api.call
def zh(z,e=None): return {'zh-CN':z,'en-US':e or z}
U={u['code']:u for u in C('GET','/api/masterdata/plant-units')}
OP={o['code']:o for o in C('GET','/api/masterdata/operations/options')}
def opid(c): return OP[c]['id']
# ---- 工位
ST=[]  # (code,name,line,ws,op)
def add(line,wsc,op,name,n=1):
    for k in range(1,n+1):
        ST.append((f'{op}-{k:02d}', f'{name}{k}#' if n>1 else name, line, wsc, op))
for op,name,n in [('C-GLUE','正极制胶工位',1),('C-CERA','陶瓷匀浆工位',1),('C-MIX','正极匀浆工位',1),('C-COAT','正极涂布工位',1),('C-RS','正极辊分工位',1),('C-DIE','正极模切工位',10)]: add('M1-C','WS-ELEC',op,name,n)
for op,name,n in [('A-GLUE','负极制胶工位',1),('A-MIX','负极匀浆工位',1),('A-COAT','负极涂布工位',1),('A-RS','负极辊分工位',1),('A-DIE','负极模切工位',1)]: add('M1-A','WS-ELEC',op,name,n)
for op,name,n in [('WIND','卷绕工位',12),('XRAY','X-Ray工位',2),('HPRESS','热压工位',2),('PAIR','配对工位',2),('USW','超声波焊接工位',2),('SOFT','软连接焊接工位',2),('MYLAR','包Mylar工位',2),('CODE','激光刻码工位',1),('INSERT','入壳工位',2),('TOPW','顶盖焊接工位',2),('HIPOT','绝缘耐压测试工位',1),('HE1','一次氦检工位',3),('BAKE','电芯烘烤工位',1),('INJ1','一次注液工位',2)]: add('M1-ASSY','WS-ASSY',op,name,n)
for op,name,n in [('SOAK','高温浸润工位',1),('PRECH','预充工位',2),('OCV1','OCV1工位',1),('INJ2','二次注液工位',2),('PIN','密封钉焊接工位',2),('HE2','二次氦检工位',1),('AGING','常温静置工位',1),('OCV2','OCV2工位',1),('GRADE','分容工位',1),('OCV3','OCV3工位',3),('DCIR','DCIR测试工位',1),('FILM','包膜工位',1),('SORT','分选工位',1)]: add('M1-FORM','WS-FORM',op,name,n)
for i,(code,name,line,wsc,op) in enumerate(ST,1):
    if code not in U:
        C('POST','/api/masterdata/plant-units',{'kind':'STATION','code':code,'name':name,'parentId':U[line]['id'],'workshopId':U[wsc]['id'],'operationId':opid(op),'sortOrder':i,'activate':True})
U={u['code']:u for u in C('GET','/api/masterdata/plant-units')}
print('stations',sum(1 for u in U.values() if u['kind']=='STATION'))
# ---- 环境区
site=U['ACC-FR']['id']
ZONES=[('EZ-C-MIX','正极制浆区',{'temperatureMin':20,'temperatureMax':30,'humidityMax':15,'dewPointMax':-3},['C-GLUE-01','C-CERA-01','C-MIX-01']),
       ('EZ-C-CR','正极涂布辊压区',{'temperatureMin':20,'temperatureMax':30,'humidityMax':15,'dewPointMax':-3},['C-COAT-01','C-RS-01']),
       ('EZ-A-MIX','负极制浆区',{'temperatureMin':20,'temperatureMax':30,'humidityMax':60},['A-GLUE-01','A-MIX-01']),
       ('EZ-A-CR','负极涂布辊压区',{'temperatureMin':20,'temperatureMax':30,'humidityMax':20},['A-COAT-01','A-RS-01'])]
have={z['code'] for z in C('GET','/api/masterdata/env-zones')}
for code,name,lim,sts in ZONES:
    if code in have: continue
    z=C('POST','/api/masterdata/env-zones',{'code':code,'name':name,'siteId':site,'limits':lim,'activate':True,'remark':'来自工艺参数作业指导书（洁净度 ISO Class 8）'})
    C('POST',f"/api/masterdata/env-zones/{z['id']}/stations",{'stationIds':[U[s]['id'] for s in sts]})
print('zones ok')
